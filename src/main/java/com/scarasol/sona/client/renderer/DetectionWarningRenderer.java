package com.scarasol.sona.client.renderer;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.scarasol.sona.stealth.DetectionWarning;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderNameTagEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Mod.EventBusSubscriber(value = Dist.CLIENT)
public class DetectionWarningRenderer {
    private static final long FADE_TIME = 220;
    private static final long FILL_TIME = 150;
    private static final ResourceLocation GLYPHS = new ResourceLocation("sona", "textures/gui/detection_warning.png");
    private static final float ART_HEIGHT = 88;
    private static final int FRAME_MS = 40;
    private static final int NOTICE_FIRST = 51;
    private static final int NOTICE_SETTLED = 70;
    private static final int LOCK_FIRST = 150;
    private static final int LOCK_PERIOD = 36;
    private static final Map<Integer, Marker> MARKERS = new HashMap<>();
    private static ClientLevel level;

    public static void update(ResourceLocation dimension, List<DetectionWarning.Marker> snapshot) {
        Minecraft minecraft = Minecraft.getInstance();
        checkLevel(minecraft.level);
        if (level == null || !level.dimension().location().equals(dimension)) return;
        long now = Util.getMillis();
        MARKERS.values().removeIf(marker -> marker.removedAt >= 0 && now - marker.removedAt >= FADE_TIME);
        MARKERS.values().forEach(marker -> marker.missing = true);
        for (var sample : snapshot) {
            MARKERS.computeIfAbsent(sample.entityId(), ignored -> new Marker()).update(sample.state(), now);
        }
        for (var marker : MARKERS.values()) {
            if (marker.missing && marker.removedAt < 0) marker.removedAt = now;
        }
    }

    @SubscribeEvent
    public static void render(RenderNameTagEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        checkLevel(minecraft.level);
        if (minecraft.player == null || minecraft.options.hideGui) return;
        var entity = event.getEntity();
        var marker = MARKERS.get(entity.getId());
        if (marker == null || !entity.isAlive() || entity.isInvisibleTo(minecraft.player)
                || !minecraft.player.hasLineOfSight(entity)) return;
        long now = Util.getMillis();
        float fade = marker.removedAt < 0 ? 1 : 1 - Mth.clamp((now - marker.removedAt) / (float) FADE_TIME, 0, 1);
        if (fade <= 0) return;

        var pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(0, entity.getBbHeight() + (entity.hasCustomName() ? 0.9 : 0.35), 0);
        pose.mulPose(minecraft.getEntityRenderDispatcher().cameraOrientation());
        double distance = minecraft.getEntityRenderDispatcher().distanceToSqr(entity);
        float scale = Mth.clamp(0.026f + 0.0014f * (float) Math.sqrt(distance), 0.026f, 0.12f);
        float artScale = scale * 12 / ART_HEIGHT;
        pose.scale(artScale, artScale, artScale);
        VertexConsumer vertices = event.getMultiBufferSource().getBuffer(RenderType.text(GLYPHS));
        draw(vertices, pose.last().pose(), marker, now, fade);
        pose.popPose();
    }

    private static void draw(VertexConsumer vertices, Matrix4f pose, Marker marker, long now, float fade) {
        if (marker.state == DetectionWarning.LOCKED) {
            int frame = LOCK_FIRST + (int) ((now - marker.lockedAt) / FRAME_MS % LOCK_PERIOD);
            drawSlice(vertices, pose, frame, true, -13, 99, fade);
            return;
        }
        int frame = 0;
        float progress = marker.fill(now);
        if (marker.state >= DetectionWarning.NOTICING) {
            long elapsed = now - marker.noticingSince;
            int entry = (int) Math.min(elapsed / FRAME_MS, NOTICE_SETTLED - NOTICE_FIRST);
            frame = entry < NOTICE_SETTLED - NOTICE_FIRST ? NOTICE_FIRST + entry
                    : NOTICE_SETTLED + Math.round(progress * (LOCK_FIRST - 1 - NOTICE_SETTLED));
            progress = elapsed < 200 ? 0 : Math.min(progress, 0.94f);
        }
        float edge = ART_HEIGHT * (1 - progress);
        drawSlice(vertices, pose, frame, false, -13, edge, fade);
        drawSlice(vertices, pose, frame, true, edge, 99, fade);
    }

    private static void drawSlice(VertexConsumer vertices, Matrix4f pose, int frame, boolean solid,
                                  float top, float bottom, float fade) {
        // The two atlas banks share the motion, so a moving glyph can be filled from the live game state.
        float u = (frame % 16) / 16f;
        float v = (frame / 16 + (solid ? 12 : 0)) / 24f;
        float vTop = v + (top + 13) / (112 * 24f);
        float vBottom = v + (bottom + 13) / (112 * 24f);
        vertex(vertices, pose, -36, bottom, u, vBottom, fade);
        vertex(vertices, pose, 48, bottom, u + 1 / 16f, vBottom, fade);
        vertex(vertices, pose, 48, top, u + 1 / 16f, vTop, fade);
        vertex(vertices, pose, -36, top, u, vTop, fade);
    }

    private static void vertex(VertexConsumer out, Matrix4f pose, float x, float y, float u, float v,
                               float alpha) {
        out.vertex(pose, -x, ART_HEIGHT - y, 0).color(255, 255, 255, Math.round(255 * alpha))
                .uv(u, v).uv2(LightTexture.FULL_BRIGHT).endVertex();
    }

    private static void checkLevel(ClientLevel current) {
        if (level == current) return;
        MARKERS.clear();
        level = current;
    }

    private static class Marker {
        private int state;
        private float startFill;
        private long updatedAt;
        private long noticingSince;
        private long lockedAt;
        private long removedAt = -1;
        private boolean missing;

        private void update(int next, long now) {
            boolean noticing = next >= DetectionWarning.NOTICING;
            boolean wasNoticing = state >= DetectionWarning.NOTICING;
            boolean newNotice = noticing && (!wasNoticing || next < state || removedAt >= 0);
            missing = false;
            boolean reappeared = removedAt >= 0;
            removedAt = -1;
            if (state == next && !newNotice && !reappeared) return;
            startFill = noticing == wasNoticing && !newNotice && !reappeared && state != DetectionWarning.LOCKED
                    ? fill(now) : 0;
            if (newNotice) noticingSince = now;
            if (next == DetectionWarning.LOCKED) lockedAt = now;
            state = next;
            updatedAt = now;
        }

        private float fill(long now) {
            boolean noticing = state >= DetectionWarning.NOTICING;
            float t = Mth.clamp((now - updatedAt) / (float) FILL_TIME, 0, 1);
            int progress = noticing ? state - DetectionWarning.NOTICING
                    : Math.min(state, DetectionWarning.MAX_PROGRESS);
            int maximum = noticing ? DetectionWarning.MAX_NOTICING_PROGRESS : DetectionWarning.MAX_PROGRESS;
            return Mth.lerp(t, startFill, progress / (float) maximum);
        }
    }
}
