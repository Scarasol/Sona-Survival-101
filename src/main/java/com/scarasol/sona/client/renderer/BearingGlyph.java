package com.scarasol.sona.client.renderer;

final class BearingGlyph {
    static final int SIZE = 24;
    private static final int AMBER = 0xFFE1A4;
    private static final int DARK = 0x121A1C;
    private static final int BEAT_TICKS = 20;
    private static final int WAVE_TICKS = 8;
    private static final int ECHO_DELAY = 5;

    @FunctionalInterface
    interface Ink { void fill(int x1, int y1, int x2, int y2, int argb); }

    static void draw(Ink ink, BearingSignals signals, double now) {
        int center = signals.tier(BearingSignals.CENTER);
        double nearAlpha = signals.opacity(BearingSignals.CENTER);
        double alpha = nearAlpha;
        for (int i = 0; i < BearingSignals.DIRECTIONS; i++) alpha = Math.max(alpha, signals.opacity(i));
        if (alpha <= 0) return;
        plate(ink, alpha);
        // The world clock keeps all bearings in step, even when the camera turns.
        double phase = now % BEAT_TICKS / BEAT_TICKS;
        double breath = .825 - .175 * Math.cos(phase * 2 * Math.PI);
        for (int i = 0; i < BearingSignals.DIRECTIONS; i++) {
            double travel = signals.arrival(i);
            if (travel >= 0) mark(ink, i, (int)Math.round(7 * travel), nearAlpha * (1 - travel * travel));
            int tier = signals.tier(i);
            if (tier == 0) {
                if (travel >= 0) continue;
                if ((i & 1) == 0) rect(ink, i/2, 11, 3, 13, 4, color(0xCBDAD4, alpha * .44));
                else rect(ink, i/2, 19, 4, 20, 5, color(0xCBDAD4, alpha * .38));
                continue;
            }
            double a = signals.opacity(i);
            double age = signals.pulseAge(i, now);
            if (tier == 1) {
                mark(ink, i, 0, a * breath * Math.min(1, .45 + age * .18));
            } else if (age < WAVE_TICKS + (tier == 3 ? ECHO_DELAY : 0)) {
                // Leave the inner part of the tile clear until the last wave passes.
                mark(ink, i, 0, a);
                wave(ink, i, age, a, tier == 3 ? 2 : 1);
                if (tier == 3) wave(ink, i, age - ECHO_DELAY, a * .8, 1);
            } else {
                double push = beat(tier, phase);
                mark(ink, i, (int)Math.round(push), a * (.86 + .14 * Math.min(push, 1)));
            }
        }
        if (center == 0) {
            pointer(ink, alpha);
        } else {
            double push = beat(center, phase);
            double light = center == 1 ? breath : .86 + .14 * Math.min(push, 1);
            diamond(ink, 2 + (int)Math.round(push), nearAlpha * light * signals.centerReveal());
        }
    }

    private static double beat(int tier, double phase) {
        return switch (tier) {
            case 2 -> bump(phase, .46);
            case 3 -> 2 * bump(phase, .35) + bump(phase - .42, .25);
            default -> 0;
        };
    }

    private static double bump(double phase, double duration) {
        return phase <= 0 || phase >= duration ? 0 : Math.sin(Math.PI * phase / duration);
    }

    private static void plate(Ink ink, double alpha) {
        int plate = color(DARK, alpha * .34);
        ink.fill(2, 5, 22, 19, plate);
        for (int i = 0; i < 3; i++) {
            ink.fill(5-i, 2+i, 19+i, 3+i, plate);
            ink.fill(5-i, 21-i, 19+i, 22-i, plate);
        }
    }

    private static void pointer(Ink ink, double alpha) {
        int center = color(0xCDD7D2, alpha * .77);
        int shade = color(DARK, alpha * .7);
        ink.fill(11, 11, 13, 12, center);
        ink.fill(11, 12, 13, 13, shade);
        for (int x = 10; x <= 13; x += 3) {
            ink.fill(x, 12, x+1, 13, center);
            ink.fill(x, 13, x+1, 14, shade);
        }
    }

    private static void diamond(Ink ink, int radius, double alpha) {
        int c = SIZE / 2;
        int shade = color(DARK, alpha * .77);
        int amber = color(AMBER, alpha);
        for (int row = -radius; row < radius; row++) {
            int half = radius - (row < 0 ? -row - 1 : row);
            int y = c + row;
            ink.fill(c-half-1, y, c+half+1, y+1, shade);
            ink.fill(c-half, y, c+half, y+1, amber);
        }
    }

    // Draw the top edge / top-right corner and rotate in integer pixels.
    private static void mark(Ink ink, int sector, int push, double alpha) {
        int q = sector / 2;
        int y = 3 + push;
        int rim = color(AMBER, alpha);
        int mid = color(AMBER, alpha * .89);
        int shade = color(DARK, alpha * .77);
        if ((sector & 1) == 0) {
            // The normal beat moves at most two pixels; only arrivals contract.
            int inset = push / 3;
            rect(ink, q, 8+inset, y-1, 16-inset, y+3, shade);
            rect(ink, q, 9+inset, y, 15-inset, y+1, rim);
            rect(ink, q, 9+inset, y+1, 15-inset, y+2, mid);
        } else {
            int end = SIZE - y;
            int start = Math.min(16, end - 3);
            int stop = SIZE - start;
            rect(ink, q, start-1, y-1, end+1, y+2, shade);
            rect(ink, q, end-3, y+2, end+1, stop+1, shade);
            rect(ink, q, start, y, end-1, y+1, rim);
            rect(ink, q, end-1, y+1, end, stop, rim);
            rect(ink, q, start, y+1, end-1, y+2, mid);
            rect(ink, q, end-2, y+2, end-1, stop, mid);
        }
    }

    private static void wave(Ink ink, int sector, double age, double alpha, int width) {
        if (age < 0 || age >= WAVE_TICKS) return;
        double p = age / WAVE_TICKS;
        int c = color(AMBER, alpha * (1-p));
        if ((sector & 1) == 0) {
            int y = 7 + Math.min(2, (int)(p * 4));
            rect(ink, sector/2, 10, y, 14, Math.min(10, y+width), c);
        } else {
            int y = 6 + (int)(p * 4);
            int end = SIZE - y;
            int length = Math.min(3, 10-y);
            int depth = Math.min(length, width);
            rect(ink, sector/2, end-length, y, end, y+depth, c);
            if (depth < length) rect(ink, sector/2, end-depth, y+depth, end, y+length, c);
        }
    }

    private static void rect(Ink ink, int quarter, int x, int y, int u, int v, int c) {
        switch (quarter) {
            case 0 -> ink.fill(x,y,u,v,c);
            case 1 -> ink.fill(SIZE-v,x,SIZE-y,u,c);
            case 2 -> ink.fill(SIZE-u,SIZE-v,SIZE-x,SIZE-y,c);
            default -> ink.fill(y,SIZE-u,v,SIZE-x,c);
        }
    }

    private static int color(int rgb, double alpha) { return ((int)(alpha * 255) << 24) | rgb; }
}
