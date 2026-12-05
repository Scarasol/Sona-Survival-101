package com.scarasol.sona.stealth;

import com.scarasol.sona.util.CamouflageScore;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

/** Samples per-viewer detection without choosing targets or defining a stealth mechanic. */
public class DetectionWarning {
    public static final int LOCKED = 255;
    public static final int MAX_PROGRESS = 254;
    public static final int NOTICING = 256;
    public static final int MAX_NOTICING_PROGRESS = 240;
    public static final int MAX_MARKERS = 48;
    private static final double SCAN_RANGE = 80;

    public record Marker(int entityId, int state) {}

    public static List<Marker> collect(ServerPlayer player) {
        return collect(player, mob -> CamouflageDetection.canAcquire(mob, player),
                mob -> CamouflageScore.detectionRange(mob, player));
    }

    public static List<Marker> collect(ServerPlayer player, Predicate<Mob> canAcquire, ToDoubleFunction<Mob> detectionRange) {
        var mobs = player.level().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(SCAN_RANGE),
                mob -> mob.isAlive() && !mob.isInvisibleTo(player) && (mob.getTarget() == player || canAcquire.test(mob)));
        mobs.sort(Comparator.comparing((Mob mob) -> mob.getTarget() != player).thenComparingDouble(player::distanceToSqr));
        var markers = new ArrayList<Marker>();
        for (Mob mob : mobs) {
            double distance = player.distanceTo(mob);
            if (distance > SCAN_RANGE) continue;
            int state;
            if (mob.getTarget() == player) {
                state = LOCKED;
            } else {
                state = progress(distance, detectionRange.applyAsDouble(mob));
                if (state < 0 || !mob.hasLineOfSight(player)) continue;
                int noticing = CamouflageDetection.warningProgress(mob, player);
                if (noticing >= 0) state = noticing;
            }
            if (!player.hasLineOfSight(mob)) continue;
            markers.add(new Marker(mob.getId(), state));
            if (markers.size() == MAX_MARKERS) break;
        }
        return markers;
    }

    public static int progress(double distance, double range) {
        if (!Double.isFinite(range) || range <= 0) return -1;
        double margin = Mth.clamp(range * 0.35, 2, 6);
        if (distance > range + margin) return -1;
        return (int) Math.round(MAX_PROGRESS * Mth.clamp((range + margin - distance) / margin, 0, 1));
    }
}
