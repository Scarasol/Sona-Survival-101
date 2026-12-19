package com.scarasol.sona.client.renderer;

import com.scarasol.sona.network.PositionIndicatorPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import static com.scarasol.sona.client.renderer.BearingSignals.CENTER;
import static org.junit.jupiter.api.Assertions.*;

class BearingHudTest {
    private final BearingSignals state = new BearingSignals();

    private void send(int id, int tier, long tick) {
        state.put(new UUID(0,id), 0,0,8,16,tier,tick,14);
    }
    private void frame(double time) { state.sample(0,0,0,0,time); }

    @Test void cardinalTilesAndWavesShareTheGlyphAxis() {
        send(1,3,0);
        for (int yaw : new int[]{0,90,180,270}) {
            for (int tick : new int[]{0,6,13}) {
                state.sample(0,0,0,yaw,tick);
                boolean[] drewAmber = {false};
                BearingGlyph.draw((x,y,u,v,color) -> {
                    if ((color & 0xFFFFFF) != 0xFFE1A4) return;
                    drewAmber[0] = true;
                    assertEquals(BearingGlyph.SIZE, yaw % 180 == 0 ? x+u : y+v);
                },state,tick);
                assertTrue(drewAmber[0]);
            }
        }
    }

    private int[][] amber(double time) {
        return amberAt(0,0,0,time);
    }

    private int[][] amberAt(double px, double pz, double yaw, double time) {
        state.sample(px,0,pz,yaw,time);
        int[][] pixels = new int[BearingGlyph.SIZE][BearingGlyph.SIZE];
        BearingGlyph.draw((x,y,u,v,color) -> {
            assertTrue(0 <= x && x < u && u <= pixels.length);
            assertTrue(0 <= y && y < v && v <= pixels.length);
            if ((color & 0xFFFFFF) != 0xFFE1A4) return;
            for (int row = y; row < v; row++)
                for (int col = x; col < u; col++)
                    pixels[row][col] = color >>> 24;
        }, state, time);
        return pixels;
    }

    @Test void sustainedTiersBreatheBounceAndEchoOnOneClock() {
        state.put(new UUID(0,1),8,0,0,16,1,0,80);
        state.put(new UUID(0,2),0,0,8,16,2,4,80);
        state.put(new UUID(0,3),0,0,-8,16,3,6,80);
        int[][] rest = amber(20);
        int[][] peak = amber(23.5);
        int[][] echo = amber(31);
        assertTrue(rest[11][3] < echo[11][3]);
        assertTrue(rest[3][11] > 0 && rest[20][11] > 0);
        assertTrue(peak[3][11] == 0 && peak[4][11] > 0);
        assertTrue(peak[19][11] == 0 && peak[18][11] > 0);
        assertTrue(echo[3][11] > 0 && echo[20][11] == 0 && echo[19][11] > 0);
        assertArrayEquals(peak, amber(43.5));
    }

    @Test void wavesTravelOnlyOnEntryAndPromotionAndLeaveNoNotches() {
        send(1,2,0);
        int[][] entry = amber(0);
        assertTrue(entry[4][11] > 0 && entry[5][11] == 0 && entry[6][11] == 0 && entry[7][11] > 0);
        assertTrue(amber(2)[8][11] > 0);
        assertEquals(0,amber(8)[7][11]);
        send(1,3,10);
        int[][] waves = amber(15);
        assertTrue(waves[7][11] > 0 && waves[8][11] == 0 && waves[9][11] > 0);
        send(1,3,20);
        send(1,3,30);
        int[][] rest = amber(36);
        for (int y = 3; y <= 4; y++) assertTrue(rest[y][11] > 0);
        for (int y = 5; y <= 10; y++) assertEquals(0,rest[y][11]);
    }

    @Test void everyTierKeepsTwoPixelEdgesAndCornerArmsThroughoutBounce() {
        for (int tier = 1; tier <= 3; tier++) {
            state.clear();
            state.put(new UUID(0,1),0,0,8,16,tier,0,60);
            state.put(new UUID(0,2),-8,0,8,16,tier,0,60);
            for (double t = 20; t < 40; t += .5) {
                int[][] pixels = amber(t);
                int outer = 3;
                while (outer < 5 && pixels[outer][11] == 0) outer++;
                for (int i = 3; i < 8; i++) {
                    boolean lit = i == outer || i == outer + 1;
                    assertEquals(lit, pixels[i][11] > 0);
                    assertEquals(lit, pixels[i][16] > 0);
                    assertEquals(lit, pixels[7][23-i] > 0);
                }
                assertTrue(pixels[outer][11] > pixels[outer+1][11]);
            }
        }
    }

    @Test void allEightDirectionsStayClearOfCenterThroughoutBeatAndFade() {
        for (int k = 0; k < 8; k++) {
            double angle = Math.PI * k / 4;
            state.put(new UUID(0,k),-10*Math.sin(angle),0,10*Math.cos(angle),16,3,0,40);
        }
        for (double t = 0; t < 45; t += .5) {
            int[][] pixels = amber(t);
            for (int y = 10; y < 14; y++)
                for (int x = 10; x < 14; x++) assertEquals(0,pixels[y][x]);
        }
        frame(45);
        BearingGlyph.draw((x,y,u,v,c) -> fail("Expired HUD should be hidden"),state,45);
    }

    @Test void independentSourcesPromoteButRefreshDoesNotReplay() {
        send(1,1,0); frame(0); assertEquals(1,state.tier(0));
        send(1,1,10); frame(10); assertEquals(1,state.tier(0)); assertEquals(10,state.pulseAge(0,10));
        send(2,1,11); frame(11); assertEquals(2,state.tier(0)); assertEquals(0,state.pulseAge(0,11));
        send(3,1,12); frame(12); assertEquals(2,state.tier(0)); assertEquals(1,state.pulseAge(0,12));
        send(4,1,13); frame(13); assertEquals(3,state.tier(0)); assertEquals(0,state.pulseAge(0,13));
    }

    @Test void strongIsImmediateAndUpgradeOfSameSourceIsOneEvent() {
        send(1,1,0); frame(0);
        send(1,3,2); frame(2); assertEquals(3,state.tier(0)); assertEquals(0,state.pulseAge(0,2));
        send(1,3,3); frame(3); assertEquals(1,state.pulseAge(0,3));
    }

    @Test void turningDoesNotReplayAndIndependentSectorsDoNotSum() {
        send(1,2,0);
        state.put(new UUID(0,2),-8,0,-8,16,1,0,14); frame(0);
        assertEquals(2,state.tier(0)); assertEquals(1,state.tier(3));
        state.sample(0,0,0,90,4);
        assertEquals(2,state.tier(6)); assertEquals(1,state.tier(1)); assertEquals(4,state.pulseAge(6,4));
    }

    @Test void rangeVerticalFadeAndReentry() {
        send(1,1,0);
        assertFalse(state.sample(0,0,-9,0,0));
        assertFalse(state.sample(0,6,8,0,0));
        assertTrue(state.sample(0,1,8,0,1));
        assertEquals(1,state.tier(CENTER));
        frame(16); assertEquals(.6,state.opacity(0),.001);
        assertFalse(state.sample(0,0,0,0,19));
        send(1,1,24); frame(24); assertEquals(0,state.pulseAge(0,24));
        state.clear(); assertFalse(state.sample(0,0,0,0,25));
    }

    @Test void crossingTheSourceKeepsCenterUntilBeyondFiveBlocks() {
        send(1,2,0);
        frame(0);
        state.sample(0,0,3.99,0,1);
        assertEquals(2,state.tier(0));
        state.sample(0,0,4,0,2);
        assertEquals(0,state.tier(0));
        assertEquals(2,state.tier(CENTER));
        assertEquals(0,state.arrival(0));
        state.sample(0,0,3.5,90,3);
        assertEquals(2,state.tier(CENTER));
        assertEquals(.2,state.arrival(0),.001);
        assertTrue(state.sample(0,0,8,180,7));
        assertEquals(2,state.tier(CENTER));
        assertEquals(-1,state.arrival(0));
        state.sample(0,0,13,0,8);
        assertEquals(2,state.tier(CENTER));
        state.sample(0,0,13.01,0,9);
        assertEquals(0,state.tier(CENTER));
        assertEquals(2,state.tier(4));
        assertEquals(9,state.pulseAge(4,9));
        state.sample(0,0,12.5,0,10);
        assertEquals(2,state.tier(4));
    }

    @Test void centerMergesNearbySourcesWithoutStealingDistantBearings() {
        send(1,1,0);
        state.put(new UUID(0,2),0,0,11,16,1,0,40);
        state.put(new UUID(0,3),8,0,8,16,2,0,40);
        frame(0);
        state.sample(0,0,4,0,1);
        assertEquals(1,state.tier(CENTER));
        assertEquals(1,state.tier(0));
        state.sample(0,0,7,0,6);
        assertEquals(2,state.tier(CENTER));
        assertEquals(1,state.centerReveal());
        assertEquals(0,state.tier(0));
        assertEquals(2,state.tier(6));
        state.sample(0,0,8,0,19);
        assertEquals(1,state.tier(CENTER));
        assertEquals(2,state.tier(6));
        assertFalse(state.sample(0,0,8,0,45));
    }

    @Test void allBearingsContractThenLeaveOnlyTheDiamond() {
        for (int sector = 0; sector < 8; sector++) {
            state.clear();
            send(1,1,0);
            int yaw = -45 * sector;
            amberAt(0,0,yaw,0);
            for (double t = 1; t < 6; t += .25) {
                int[][] pixels = amberAt(0,4,yaw,t);
                assertEquals((t-1)/5,state.arrival(sector),.001);
                if (t == 1 && sector == 0) assertTrue(pixels[3][11] > 0);
                if (t == 3.5 && sector == 0) {
                    assertEquals(0,pixels[3][11]);
                    assertTrue(pixels[7][11] > 0);
                }
            }
            int[][] settled = amberAt(0,8,yaw,6);
            for (int y = 0; y < 24; y++) {
                for (int x = 0; x < 24; x++) {
                    boolean inside = Math.abs(x-11.5) + Math.abs(y-11.5) <= 2;
                    assertEquals(inside,settled[y][x] > 0);
                }
            }
        }
    }

    @Test void diamondBreathesBouncesAndDoubleBeatsThenFades() {
        for (int tier = 1; tier <= 3; tier++) {
            state.clear();
            state.put(new UUID(0,1),0,0,8,16,tier,0,60);
            int[][] rest = amberAt(0,8,0,20);
            int[][] peak = amberAt(0,8,0,23.5);
            int[][] echo = amberAt(0,8,0,31);
            assertTrue(rest[10][11] > 0 && rest[9][11] == 0);
            if (tier == 1) assertTrue(rest[11][11] < echo[11][11]);
            assertEquals(tier >= 2,peak[9][11] > 0);
            assertEquals(tier == 3,peak[8][11] > 0);
            assertEquals(tier == 3,echo[9][11] > 0);
            assertEquals(0,echo[8][11]);
            int fullAlpha = amberAt(0,8,90,42)[11][11];
            assertArrayEquals(peak,amberAt(0,8,90,43.5));
            assertEquals(.6 * fullAlpha,amberAt(0,8,90,62)[11][11],1);
            assertFalse(state.sample(0,0,8,0,65));
        }
    }

    @Test void minimumDistanceIsCheckedAtReceiptNotWhileMoving() {
        var dimension = new ResourceLocation("minecraft:overworld");
        var near = new PositionIndicatorPacket(dimension,new UUID(0,1),1,0,0,7.99,16,14);
        var boundary = new PositionIndicatorPacket(dimension,new UUID(0,2),1,0,0,8,16,14);
        var signals = PositionIndicatorManager.SIGNALS;
        PositionIndicatorManager.clear();
        try {
            PositionIndicatorManager.addIndicator(near,7.99 * 7.99,0);
            assertFalse(signals.sample(0,0,-1,0,1)); // Moved away before the first frame.
            PositionIndicatorManager.addIndicator(boundary,8 * 8,2);
            assertTrue(signals.sample(0,0,1,0,3)); // Now only seven blocks away.
            assertTrue(signals.sample(0,0,8,0,3.5));
            assertEquals(1,signals.tier(CENTER));
            assertTrue(signals.sample(0,0,-1,0,4));
            assertEquals(1,signals.tier(0)); // The rejected report cannot promote this one.
            assertFalse(signals.sample(0,0,-9,0,5));
            assertTrue(signals.sample(0,0,0,0,6));
            assertFalse(signals.sample(0,0,0,0,21));
        } finally {
            PositionIndicatorManager.clear();
        }
    }

    @Test void savedDragCoordinatesStayInViewportAfterResize() {
        var mid = com.scarasol.sona.configuration.HudLayoutConfig.fraction(80,160);
        assertEquals(160,com.scarasol.sona.configuration.HudLayoutConfig.pixel(mid,320,0));
        assertEquals(72,com.scarasol.sona.configuration.HudLayoutConfig.pixel(-1,200,72));
        assertEquals(1,com.scarasol.sona.configuration.HudLayoutConfig.fraction(201,200));
        assertEquals(0,com.scarasol.sona.configuration.HudLayoutConfig.pixel(-1,-1,72));
    }

    @Test void movingRefreshDoesNotLeavePhantomCopy() {
        send(1,2,0); frame(0);
        state.put(new UUID(0,1),8,0,0,16,2,10,14); frame(10);
        assertEquals(0,state.tier(0)); assertEquals(2,state.tier(6)); assertEquals(10,state.pulseAge(6,10));
    }

    @Test void packetRoundTrip() {
        var packet = new PositionIndicatorPacket(new ResourceLocation("minecraft:overworld"),new UUID(3,4),3,5,6,7,48,14);
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            PositionIndicatorPacket.encode(packet,buf);
            assertEquals(packet,PositionIndicatorPacket.decode(buf)); assertFalse(buf.isReadable());
        } finally { buf.release(); }
    }
}
