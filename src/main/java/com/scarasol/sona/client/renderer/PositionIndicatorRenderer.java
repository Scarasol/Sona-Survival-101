package com.scarasol.sona.client.renderer;

import com.scarasol.sona.configuration.HudLayoutConfig;
import net.minecraft.client.AttackIndicatorStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.HumanoidArm;

public final class PositionIndicatorRenderer {
    private PositionIndicatorRenderer() {}

    public static void renderGuiIndicators(GuiGraphics gui, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui || mc.player.isSpectator()
                || mc.screen instanceof HudLayoutScreen) return;
        var player = mc.player;
        double now = mc.level.getGameTime() + (double)partialTick;
        var signals = PositionIndicatorManager.SIGNALS;
        if (!signals.sample(player.getX(), player.getY(), player.getZ(), mc.gameRenderer.getMainCamera().getYRot(), now)) return;
        var pos = HudLayoutConfig.BEARING;
        draw(gui, HudLayoutConfig.pixel(pos.x().get(), gui.guiWidth()-BearingGlyph.SIZE, baseX(gui.guiWidth())),
                HudLayoutConfig.pixel(pos.y().get(), gui.guiHeight()-BearingGlyph.SIZE, gui.guiHeight()-BearingGlyph.SIZE), signals, now);
    }

    static int baseX(int width) {
        Minecraft mc = Minecraft.getInstance();
        boolean offhandSide = mc.player != null && mc.player.getMainArm() == HumanoidArm.LEFT;
        int clearance = offhandSide && !mc.player.getOffhandItem().isEmpty() ? 29
                : !offhandSide && mc.options.attackIndicator().get() == AttackIndicatorStatus.HOTBAR ? 20 : 0;
        int gap = 95 + clearance;
        return width / 2 + gap;
    }

    static void draw(GuiGraphics gui, int x, int y, BearingSignals signals, double now) {
        BearingGlyph.draw((a,b,c,d,color) -> gui.fill(x+a,y+b,x+c,y+d,color), signals, now);
    }
}
