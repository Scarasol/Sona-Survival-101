package com.scarasol.sona.client.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.scarasol.sona.accessor.mixin.ILivingEntityAccessor;
import com.scarasol.sona.client.renderer.HudLayoutScreen;
import com.scarasol.sona.configuration.CommonConfig;
import com.scarasol.sona.configuration.HudLayoutConfig;
import com.scarasol.sona.manager.InfectionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(value = Dist.CLIENT)
public class InfectionOverlay {
    public static final int SIZE = 32;
    private static final ResourceLocation[] STAGES = java.util.stream.Stream.of("n1", "g2", "g3", "g4", "g5")
            .map(id -> new ResourceLocation("sona", "textures/screens/" + id + ".png")).toArray(ResourceLocation[]::new);

    @SubscribeEvent
    public static void render(RenderGuiEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.screen instanceof HudLayoutScreen || !CommonConfig.INFECTION_OPEN.get()
                || !(mc.player instanceof ILivingEntityAccessor player) || mc.player.isCreative() || mc.player.isSpectator()) return;
        var gui = event.getGuiGraphics();
        var pos = HudLayoutConfig.INFECTION;
        draw(gui, HudLayoutConfig.pixel(pos.x().get(), gui.guiWidth()-SIZE, 0),
                HudLayoutConfig.pixel(pos.y().get(), gui.guiHeight()-SIZE, gui.guiHeight()-SIZE),
                InfectionManager.getInfection(player));
    }

    public static void draw(GuiGraphics gui, int x, int y, float infection) {
        int stage = infection <= 40 ? 0 : infection <= 70 ? 1 : infection <= 90 ? 2 : infection < 100 ? 3 : 4;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        gui.blit(STAGES[stage], x, y, 0, 0, SIZE, SIZE, SIZE, SIZE);
        RenderSystem.disableBlend();
    }
}
