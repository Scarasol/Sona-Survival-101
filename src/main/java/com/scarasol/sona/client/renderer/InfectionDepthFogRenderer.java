package com.scarasol.sona.client.renderer;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.scarasol.sona.compat.ShaderCompatUtil;
import com.scarasol.sona.init.SonaShaders;
import com.scarasol.sona.manager.InfectionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

@Mod.EventBusSubscriber(value = Dist.CLIENT)
public class InfectionDepthFogRenderer {
    private static TextureTarget sceneCopy;

    @SubscribeEvent
    public static void onRenderWorld(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        ShaderInstance shader = SonaShaders.infectionDepthFogShader;
        if (level == null || shader == null || !InfectionManager.canChunkInfection(level)
                || event.getCamera().getFluidInCamera() != FogType.NONE
                || (ModList.get().isLoaded("oculus") && ShaderCompatUtil.isShaderActive())) {
            return;
        }

        Vec3 camera = event.getCamera().getPosition();
        float weight = InfectionFogRenderer.getCurrentInfectionFogWeight(level, camera);
        if (weight <= 0.001F) {
            return;
        }

        RenderTarget mainTarget = minecraft.getMainRenderTarget();
        if (mainTarget.width <= 0 || mainTarget.height <= 0) {
            return;
        }
        ensureSceneCopy(mainTarget);
        sceneCopy.copyDepthFrom(mainTarget);
        GlStateManager._glBindFramebuffer(36008, mainTarget.frameBufferId);
        GlStateManager._bindTexture(sceneCopy.getColorTextureId());
        GlStateManager._glCopyTexSubImage2D(3553, 0, 0, 0, 0, 0, sceneCopy.width, sceneCopy.height);
        GlStateManager._bindTexture(0);
        GlStateManager._glBindFramebuffer(36008, 0);
        mainTarget.bindWrite(true);

        Matrix4f inverseProjection = new Matrix4f(event.getProjectionMatrix()).invert();
        Matrix4f inverseViewRotation = new Matrix4f().set(RenderSystem.getInverseViewRotationMatrix());
        float[] fogColor = RenderSystem.getShaderFogColor();

        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableBlend();
        RenderSystem.backupProjectionMatrix();
        PoseStack modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        modelView.setIdentity();
        modelView.translate(0.0F, 0.0F, -2000.0F);
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(
                0.0F, mainTarget.viewWidth, mainTarget.viewHeight, 0.0F, 1000.0F, 3000.0F
        ), VertexSorting.ORTHOGRAPHIC_Z);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

        shader.setSampler("SceneColor", sceneCopy.getColorTextureId());
        shader.setSampler("SceneDepth", sceneCopy.getDepthTextureId());
        setMatrix(shader.getUniform("InverseProjection"), inverseProjection);
        setMatrix(shader.getUniform("InverseViewRotation"), inverseViewRotation);
        setMatrix(shader.MODEL_VIEW_MATRIX, RenderSystem.getModelViewMatrix());
        setMatrix(shader.PROJECTION_MATRIX, RenderSystem.getProjectionMatrix());
        setVector(shader.getUniform("CameraPosition"), (float) camera.x, (float) camera.y, (float) camera.z);
        setVector(shader.getUniform("FogColor"), fogColor[0], fogColor[1], fogColor[2]);
        setFloat(shader.getUniform("FogWeight"), weight);
        setFloat(shader.getUniform("FogDistance"), Math.max(48.0F, Math.min(minecraft.gameRenderer.getRenderDistance(), 160.0F)));
        setFloat(shader.getUniform("SeaLevel"), level.getSeaLevel());
        setFloat(shader.getUniform("Time"), level.getGameTime() + event.getPartialTick());
        shader.apply();
        drawFullscreenQuad(mainTarget.viewWidth, mainTarget.viewHeight);
        shader.clear();

        modelView.popPose();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.restoreProjectionMatrix();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        mainTarget.bindWrite(true);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        releaseSceneCopy();
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel) {
            releaseSceneCopy();
        }
    }

    private static void ensureSceneCopy(RenderTarget mainTarget) {
        boolean stencil = mainTarget.isStencilEnabled();
        if (sceneCopy != null && sceneCopy.width == mainTarget.width && sceneCopy.height == mainTarget.height
                && sceneCopy.isStencilEnabled() == stencil) {
            return;
        }
        releaseSceneCopy();
        sceneCopy = new TextureTarget(mainTarget.width, mainTarget.height, true, Minecraft.ON_OSX);
        if (stencil) {
            sceneCopy.enableStencil();
        }
        sceneCopy.setFilterMode(9728);
    }

    private static void releaseSceneCopy() {
        TextureTarget target = sceneCopy;
        sceneCopy = null;
        if (target != null) {
            if (RenderSystem.isOnRenderThreadOrInit()) {
                target.destroyBuffers();
            } else {
                RenderSystem.recordRenderCall(target::destroyBuffers);
            }
        }
    }

    private static void drawFullscreenQuad(int width, int height) {
        BufferBuilder builder = Tesselator.getInstance().getBuilder();
        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        builder.vertex(0.0D, height, 0.0D).uv(0.0F, 0.0F).color(255, 255, 255, 255).endVertex();
        builder.vertex(width, height, 0.0D).uv(1.0F, 0.0F).color(255, 255, 255, 255).endVertex();
        builder.vertex(width, 0.0D, 0.0D).uv(1.0F, 1.0F).color(255, 255, 255, 255).endVertex();
        builder.vertex(0.0D, 0.0D, 0.0D).uv(0.0F, 1.0F).color(255, 255, 255, 255).endVertex();
        BufferUploader.draw(builder.end());
    }

    private static void setFloat(Uniform uniform, float value) {
        if (uniform != null) {
            uniform.set(value);
        }
    }

    private static void setVector(Uniform uniform, float x, float y, float z) {
        if (uniform != null) {
            uniform.set(x, y, z);
        }
    }

    private static void setMatrix(Uniform uniform, Matrix4f value) {
        if (uniform != null) {
            uniform.set(value);
        }
    }
}
