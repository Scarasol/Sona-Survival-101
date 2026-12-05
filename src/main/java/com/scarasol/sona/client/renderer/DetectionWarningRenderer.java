package com.scarasol.sona.client.renderer;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.scarasol.sona.stealth.DetectionWarning;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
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
    private static final long FLASH_TIME = 350;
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
        pose.scale(scale, scale, scale);
        var vertices = event.getMultiBufferSource().getBuffer(RenderType.debugQuads());
        draw(vertices, pose.last().pose(), marker, now, fade);
        pose.popPose();
    }

    private static void draw(VertexConsumer vertices, Matrix4f pose, Marker marker, long now, float fade) {
        boolean locked = marker.state == DetectionWarning.LOCKED;
        float flash = locked ? 1 - Mth.clamp((now - marker.lockedAt) / (float) FLASH_TIME, 0, 1) : 0;
        int color = locked ? 0xFF3939 + (Math.round(flash * 130) << 8) + Math.round(flash * 130) : 0xFFD351;
        float fill = locked ? 1 : marker.fill(now);
        part(vertices, pose, -1.6f, 3.5f, 1.6f, 12, 12 * fill, color, fade);
        part(vertices, pose, -1.6f, 0, 1.6f, 2.5f, 12 * fill, color, fade);
    }

    private static void part(VertexConsumer out, Matrix4f pose, float left, float bottom, float right, float top,
                             float filledTo, int color, float fade) {
        int outline = 0x201B18;
        int border = 0xFFE7AF;
        quad(out, pose, left - 0.3f, bottom, left, top, outline, fade);
        quad(out, pose, right, bottom, right + 0.3f, top, outline, fade);
        quad(out, pose, left - 0.3f, bottom - 0.3f, right + 0.3f, bottom, outline, fade);
        quad(out, pose, left - 0.3f, top, right + 0.3f, top + 0.3f, outline, fade);

        float innerLeft = left + 0.48f;
        float innerRight = right - 0.48f;
        float fill = Mth.clamp(filledTo, bottom, top);
        quad(out, pose, left, bottom, right, fill, color, fade);
        quad(out, pose, left, fill, innerLeft, top, border, fade);
        quad(out, pose, innerRight, fill, right, top, border, fade);
        quad(out, pose, innerLeft, fill, innerRight, bottom + 0.48f, border, fade);
        quad(out, pose, innerLeft, Math.max(fill, bottom + 0.48f), innerRight, top - 0.48f, outline, fade);
        quad(out, pose, innerLeft, Math.max(fill, top - 0.48f), innerRight, top, border, fade);
    }

    private static void quad(VertexConsumer out, Matrix4f pose, float left, float bottom, float right, float top,
                             int rgb, float alpha) {
        if (top <= bottom) return;
        vertex(out, pose, left, bottom, rgb, alpha);
        vertex(out, pose, right, bottom, rgb, alpha);
        vertex(out, pose, right, top, rgb, alpha);
        vertex(out, pose, left, top, rgb, alpha);
    }

    private static void vertex(VertexConsumer out, Matrix4f pose, float x, float y, int rgb, float alpha) {
        out.vertex(pose, x, y, 0).color(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, Math.round(255 * alpha)).endVertex();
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
        private long lockedAt;
        private long removedAt = -1;
        private boolean missing;

        private void update(int next, long now) {
            missing = false;
            removedAt = -1;
            if (state == next) return;
            startFill = fill(now);
            if (next == DetectionWarning.LOCKED) lockedAt = now;
            state = next;
            updatedAt = now;
        }

        private float fill(long now) {
            float t = Mth.clamp((now - updatedAt) / (float) FILL_TIME, 0, 1);
            return Mth.lerp(t, startFill, Math.min(state, DetectionWarning.MAX_PROGRESS) / (float) DetectionWarning.MAX_PROGRESS);
        }
    }
}
