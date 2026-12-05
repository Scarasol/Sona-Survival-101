package com.scarasol.sona.stealth;

import com.scarasol.sona.configuration.CommonConfig;
import com.scarasol.sona.event.SonaEventHooks;
import com.scarasol.sona.init.SonaMobEffects;
import com.scarasol.sona.util.CamouflageScore;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enemy;

import java.util.Map;
import java.util.WeakHashMap;

public final class CamouflageDetection {
    private static final double FOV_COSINE = Math.cos(Math.toRadians(75));
    private static final Map<ServerPlayer, Map<Mob, Long>> FIRST_NOTICED = new WeakHashMap<>();

    private CamouflageDetection() {}

    public static boolean warningsEnabled(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && !player.isCreative()
                && (CommonConfig.ALWAYS_SHOW_DETECTION_WARNING.get() || isCamouflaged(player));
    }

    static boolean canAcquire(Mob mob, ServerPlayer player) {
        return mob.isAlive() && mob instanceof Enemy && !(mob instanceof NeutralMob) && !mob.isNoAi()
                && (mob.getTarget() == null || !mob.getTarget().isAlive())
                && mob.canAttack(player) && mob.canAttackType(player.getType()) && !mob.isAlliedTo(player)
                && !SonaEventHooks.shouldCheckNeutrality(mob, player)
                && CamouflageScore.canAcquire(mob, player);
    }

    public static boolean allowAcquisition(Mob mob, ServerPlayer player) {
        if (!delaysDetection(player) || !canAcquire(mob, player) || !isInBlindSpot(mob, player)) {
            return true;
        }
        long now = player.level().getGameTime();
        long start = FIRST_NOTICED.computeIfAbsent(player, ignored -> new WeakHashMap<>())
                .computeIfAbsent(mob, ignored -> now);
        return now - start >= noticeTicks();
    }

    public static void tick(ServerPlayer player) {
        var notices = FIRST_NOTICED.get(player);
        if (notices == null) return;
        if (!delaysDetection(player)) {
            FIRST_NOTICED.remove(player);
            return;
        }
        notices.keySet().removeIf(mob -> mob.level() != player.level() || !canAcquire(mob, player)
                || !isInBlindSpot(mob, player));
        if (notices.isEmpty()) FIRST_NOTICED.remove(player);
    }

    static int warningProgress(Mob mob, ServerPlayer player) {
        var notices = FIRST_NOTICED.get(player);
        Long start = notices == null ? null : notices.get(mob);
        if (start == null) return -1;
        int duration = noticeTicks();
        long elapsed = Math.max(0, Math.min(player.level().getGameTime() - start, duration));
        return DetectionWarning.NOTICING + (int) (elapsed * DetectionWarning.MAX_NOTICING_PROGRESS / duration);
    }

    private static int noticeTicks() {
        return (int) Math.round(CommonConfig.BLIND_SPOT_DETECTION_SECONDS.get() * 20);
    }

    private static boolean delaysDetection(ServerPlayer player) {
        return CommonConfig.ENHANCED_CAMOUFLAGE.get() && player.isAlive()
                && !player.isCreative() && !player.isSpectator() && isCamouflaged(player);
    }

    private static boolean isCamouflaged(ServerPlayer player) {
        return !player.hasEffect(SonaMobEffects.EXPOSURE.get()) && CamouflageScore.getEffectiveScore(player) > 0;
    }

    private static boolean isInBlindSpot(Mob mob, ServerPlayer player) {
        var offset = player.position().subtract(mob.position());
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
