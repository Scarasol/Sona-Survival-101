package com.scarasol.sona.client.gui;

import com.scarasol.sona.accessor.mixin.ILivingEntityAccessor;
import com.scarasol.sona.configuration.CommonConfig;
import com.scarasol.sona.manager.InjuryManager;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public class InjuryOverlay {
    private static final ResourceLocation[] BLOOD = java.util.stream.IntStream.range(0,6)
            .mapToObj(i -> new ResourceLocation("sona","textures/screens/blood"+i+".png")).toArray(ResourceLocation[]::new);

    @SubscribeEvent
    public static void register(RegisterGuiOverlaysEvent event) {
        event.registerAbove(VanillaGuiOverlay.AIR_LEVEL.id(), "injury", InjuryOverlay::render);
    }

    private static void render(ForgeGui forge, GuiGraphics gui, float partialTick, int w, int h) {
        var mc = forge.getMinecraft();
        if (mc.options.hideGui || !CommonConfig.INJURY_OPEN.get() || !forge.shouldDrawSurvivalElements()
                || !(mc.player instanceof ILivingEntityAccessor player)) return;
        int y = h - forge.rightHeight;
        forge.rightHeight += 10;
        forge.setupOverlayRenderState(true, false);
        double blood = InjuryManager.getInjury(player), total = blood + InjuryManager.getBandage(player);
        for (int i = 0; i < 10; i++) {
            int j = (9-i)*10, x = w/2 + 10 + i*8;
            gui.blit(BLOOD[0],x,y,0,0,9,9,9,9);
            int fill = blood > j+5 ? 1 : blood > j ? (total > j+5 ? 5 : 2)
                    : total > j+5 ? 3 : total > j ? 4 : 0;
            if (fill != 0) gui.blit(BLOOD[fill],x,y,0,0,9,9,9,9);
        }
    }
}
