package com.scarasol.sona.client.renderer;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Aggregates live sources; a refresh moves a source rather than adding another vote. */
final class BearingSignals {
    static final int FADE_TICKS = 5;
    static final int DIRECTIONS = 8;
    static final int CENTER = DIRECTIONS;
    private static final int SLOTS = DIRECTIONS + 1;
    private static final int ENTER_SQR = 4 * 4, EXIT_SQR = 5 * 5;
    private static final int ARRIVAL_TICKS = 5;
    private final Map<UUID, Source> sources = new HashMap<>();
    private long nextSweep;
    private final int[] score = new int[SLOTS], previous = new int[SLOTS], pulseTier = new int[SLOTS];
    private final double[] changed = new double[SLOTS], pulse = new double[SLOTS], opacity = new double[SLOTS];
    private final double[] arrival = new double[DIRECTIONS];
    private double centerReveal;

    private static class Source {
        double x, y, z, range, changed, pulse = Double.NEGATIVE_INFINITY;
        long expires;
        int tier, previous, sector = -1, pulseTier;
        int from = -1;
        double entered;
    }

    void put(UUID id, double x, double y, double z, double range, int tier, long now, int duration) {
        // F1, layout editing and spectator mode can suppress rendering for an entire session.
        if (now >= nextSweep) {
            sources.values().removeIf(s -> now >= s.expires + FADE_TICKS);
            nextSweep = now + 20;
        }
        Source s = sources.computeIfAbsent(id, ignored -> new Source());
        if (s.tier == 0 || now >= s.expires + FADE_TICKS) {
            s.previous = 0;
            s.sector = -1;
            s.from = -1;
            s.pulse = Double.NEGATIVE_INFINITY;
            s.pulseTier = 0;
            s.changed = now;
        } else if (tier > s.tier) {
            s.changed = now;
        }
        s.x = x; s.y = y; s.z = z; s.range = range; s.tier = tier; s.expires = now + duration;
    }

    boolean sample(double x, double y, double z, double yaw, double now) {
        Arrays.fill(score, 0); Arrays.fill(previous, 0); Arrays.fill(opacity, 0);
        Arrays.fill(pulseTier, 0);
        Arrays.fill(changed, Double.NEGATIVE_INFINITY); Arrays.fill(pulse, Double.NEGATIVE_INFINITY);
        Arrays.fill(arrival, -1);
        centerReveal = 0;
        boolean visible = false;
        var iterator = sources.values().iterator();
        while (iterator.hasNext()) {
            Source s = iterator.next();
            if (now >= s.expires + FADE_TICKS) { iterator.remove(); continue; }
            double dx = s.x - x, dz = s.z - z, dy = s.y - y;
            double horizontal = dx * dx + dz * dz;
            double distanceSqr = horizontal + dy * dy;
            if (distanceSqr > s.range * s.range) {
                s.sector = -1;
                continue;
            }
            // Keep each source in its current slot in the 4-5 block buffer.
            if (distanceSqr <= (s.sector == CENTER ? EXIT_SQR : ENTER_SQR)) {
                if (s.sector != CENTER) {
                    s.from = s.sector;
                    s.entered = now;
                    s.sector = CENTER;
                }
                double progress = s.from < 0 ? 1 : Math.min(1, (now - s.entered) / ARRIVAL_TICKS);
                if (progress < 1) arrival[s.from] = Math.max(arrival[s.from], progress);
                centerReveal = Math.max(centerReveal, progress);
            } else if (horizontal < 0.0001) {
                s.sector = -1;
                continue;
            } else {
                // Positive Minecraft yaw turns from +Z towards -X (the camera's right).
                double bearing = Math.toDegrees(Math.atan2(-dx, dz)) - yaw;
                if (s.sector < 0 || s.sector == CENTER || Math.abs(Math.IEEEremainder(bearing - s.sector * 45, 360)) > 25) {
                    s.sector = Math.floorMod((int)Math.floor(bearing / 45 + 0.5), DIRECTIONS);
                }
            }
            int k = s.sector;
            score[k] += 1 << (s.tier - 1);
            previous[k] = Math.max(previous[k], s.previous);
            changed[k] = Math.max(changed[k], s.changed);
            if (s.pulse > pulse[k] || (s.pulse == pulse[k] && s.pulseTier > pulseTier[k])) {
                pulse[k] = s.pulse; pulseTier[k] = s.pulseTier;
            }
            opacity[k] = Math.max(opacity[k], Math.min(1, (s.expires + FADE_TICKS - now) / FADE_TICKS));
            visible = true;
        }
        for (int k = 0; k < SLOTS; k++) {
            if (tier(k) > previous[k] && Double.isFinite(changed[k])) {
                pulse[k] = changed[k];
                pulseTier[k] = tier(k);
            }
        }
        for (Source s : sources.values()) {
            if (s.sector < 0) continue;
            // Carry history with the source: turning the camera must not replay its entry.
            s.previous = tier(s.sector);
            s.changed = Double.NEGATIVE_INFINITY;
            s.pulse = pulse[s.sector]; s.pulseTier = pulseTier[s.sector];
        }
        return visible;
    }

    int tier(int k) { return score[k] >= 4 ? 3 : score[k] >= 2 ? 2 : score[k]; }
    double opacity(int k) { return opacity[k]; }
    double arrival(int direction) { return arrival[direction]; }
    double centerReveal() { return centerReveal; }
    double pulseAge(int k, double now) { return pulseTier[k] == tier(k) ? now - pulse[k] : Double.POSITIVE_INFINITY; }
    void clear() { sources.clear(); nextSweep = 0; }
}
