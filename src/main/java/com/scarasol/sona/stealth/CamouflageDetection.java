package com.scarasol.sona.stealth;

import com.scarasol.sona.configuration.CommonConfig;
import com.scarasol.sona.event.SonaEventHooks;
import com.scarasol.sona.init.SonaMobEffects;
import com.scarasol.sona.util.CamouflageScore;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.WeakHashMap;

public final class CamouflageDetection {
    private static final double FOV_COSINE = Math.cos(Math.toRadians(75));
    private static final Map<ServerPlayer, Map<Mob, Notice>> FIRST_NOTICED = new WeakHashMap<>();

    private record Notice(long startedAt, int targetId) {}

    private CamouflageDetection() {}

    public static boolean warningsEnabled(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && !player.isCreative()
                && (CommonConfig.ALWAYS_SHOW_DETECTION_WARNING.get() || hasCamouflage(player));
    }

    static boolean canAcquire(Mob mob, ServerPlayer player) {
        return mob.isAlive() && mob instanceof Enemy && !(mob instanceof NeutralMob) && !mob.isNoAi()
                && mob.getTarget() != player
                && mob.canAttack(player) && mob.canAttackType(player.getType()) && !mob.isAlliedTo(player)
                && !SonaEventHooks.shouldCheckNeutrality(mob, player)
                && CamouflageScore.canAcquire(mob, player);
    }

    public static boolean allowAcquisition(Mob mob, ServerPlayer player) {
        if (!delaysDetection(mob, player) || !canAcquire(mob, player) || !isInBlindSpot(mob, player)) {
            return true;
        }
        long now = player.level().getGameTime();
        int targetId = currentTargetId(mob);
        Notice notice = FIRST_NOTICED.computeIfAbsent(player, ignored -> new WeakHashMap<>())
                .compute(mob, (ignored, previous) -> previous != null && previous.targetId() == targetId
                        ? previous : new Notice(now, targetId));
        return now - notice.startedAt() >= noticeTicks();
    }

    public static void tick(ServerPlayer player) {
        Map<Mob, Notice> notices = FIRST_NOTICED.get(player);
        if (notices == null) return;
        notices.entrySet().removeIf(entry -> {
            Mob mob = entry.getKey();
            return mob.level() != player.level() || entry.getValue().targetId() != currentTargetId(mob)
                    || !delaysDetection(mob, player) || !canAcquire(mob, player) || !isInBlindSpot(mob, player);
        });
        if (notices.isEmpty()) FIRST_NOTICED.remove(player);
    }

    static int warningProgress(Mob mob, ServerPlayer player) {
        Map<Mob, Notice> notices = FIRST_NOTICED.get(player);
        Notice notice = notices == null ? null : notices.get(mob);
        if (notice == null || notice.targetId() != currentTargetId(mob)) return -1;
        int duration = noticeTicks();
        long elapsed = Math.max(0, Math.min(player.level().getGameTime() - notice.startedAt(), duration));
        return DetectionWarning.NOTICING + (int) (elapsed * DetectionWarning.MAX_NOTICING_PROGRESS / duration);
    }

    private static int currentTargetId(Mob mob) {
        LivingEntity target = mob.getTarget();
        return target != null && target.isAlive() ? target.getId() : -1;
    }

    private static int noticeTicks() {
        return (int) Math.round(CommonConfig.BLIND_SPOT_DETECTION_SECONDS.get() * 20);
    }

    private static boolean delaysDetection(Mob mob, ServerPlayer player) {
        return CommonConfig.ENHANCED_CAMOUFLAGE.get() && player.isAlive()
                && !player.isCreative() && !player.isSpectator() && isCamouflaged(mob, player);
    }

    private static boolean isCamouflaged(Mob mob, ServerPlayer player) {
        return !player.hasEffect(SonaMobEffects.EXPOSURE.get())
                && CamouflageScore.getEffectiveScore(mob, player) > 0;
    }

    private static boolean hasCamouflage(ServerPlayer player) {
        if (player.hasEffect(SonaMobEffects.EXPOSURE.get())) return false;
        if (CamouflageScore.getEffectiveScore(player) > 0) return true;
        return !player.level().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(80),
                mob -> CamouflageScore.getEffectiveScore(mob, player) > 0).isEmpty();
    }

    private static boolean isInBlindSpot(Mob mob, ServerPlayer player) {
        Vec3 offset = player.position().subtract(mob.position());
        double yaw = Math.toRadians(mob.getYHeadRot());
        if (isInView(yaw, offset.x, offset.z)) return false;
        double range = CamouflageScore.camouflageRange(mob, player);
        return offset.lengthSqr() <= range * range && mob.getSensing().hasLineOfSight(player);
    }

    static boolean isInView(double yaw, double offsetX, double offsetZ) {
        double distance = Math.hypot(offsetX, offsetZ);
        if (distance < 1.0E-6) return true;
        double dot = -Math.sin(yaw) * offsetX + Math.cos(yaw) * offsetZ;
        return dot >= distance * FOV_COSINE;
    }
}
