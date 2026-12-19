package com.scarasol.sona.client.renderer;

import com.scarasol.sona.client.gui.InfectionOverlay;
import com.scarasol.sona.configuration.HudLayoutConfig;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.ConfigScreenHandler.ConfigScreenFactory;
import net.minecraftforge.fml.ModLoadingContext;

import java.util.UUID;

public final class HudLayoutScreen extends Screen {
    private static final ResourceLocation WIDGETS = new ResourceLocation("minecraft","textures/gui/widgets.png");
    private final Screen parent;
    private final BearingSignals sample = new BearingSignals();
    private final Item infection = new Item(InfectionOverlay.SIZE, HudLayoutConfig.INFECTION);
    private final Item bearing = new Item(BearingGlyph.SIZE, HudLayoutConfig.BEARING);
    private Item dragging;
    private int grabX, grabY;

    private static class Item {
        final int size;
        final HudLayoutConfig.Position saved;
        double x, y;
        Item(int size, HudLayoutConfig.Position saved) {
            this.size = size; this.saved = saved;
            x = saved.x().get(); y = saved.y().get();
        }
        void save() { saved.x().set(x); saved.y().set(y); }
    }

    public static void registerFactory() {
        ModLoadingContext.get().registerExtensionPoint(ConfigScreenFactory.class, () -> new ConfigScreenFactory(HudLayoutScreen::new));
    }

    private HudLayoutScreen(Screen parent) {
        super(Component.translatable("sona.hud.layout"));
        this.parent = parent;
        sample.put(new UUID(0,0), -8,0,-8,16,3,0,100);
        sample.put(new UUID(0,1), 0,0,8,16,2,0,100);
        sample.put(new UUID(0,2), 8,0,0,16,1,0,100);
        sample.sample(0,0,0,0,20);
    }

    @Override protected void init() {
        addRenderableWidget(Button.builder(Component.translatable("controls.reset"), b -> {
            infection.x = infection.y = bearing.x = bearing.y = -1;
        }).bounds(width/2-79,25,76,20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> {
            infection.save(); bearing.save(); HudLayoutConfig.SPEC.save(); onClose();
        }).bounds(width/2+3,25,76,20).build());
    }

    private int x(Item i) { return HudLayoutConfig.pixel(i.x, width-i.size, i == bearing ? PositionIndicatorRenderer.baseX(width) : 0); }
    private int y(Item i) { return HudLayoutConfig.pixel(i.y, height-i.size, height-i.size); }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        if (minecraft.level == null) {
            renderBackground(g);
            g.blit(WIDGETS,width/2-91,height-22,0,0,182,22);
        }
        g.drawCenteredString(font,title,width/2,10,0xffffff);
        InfectionOverlay.draw(g,x(infection),y(infection),60);
        PositionIndicatorRenderer.draw(g,x(bearing),y(bearing),sample,20 + Util.getMillis() % 1000 / 50.0);
        super.render(g,mx,my,partial);
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx,my,button)) return true;
        if (button != 0) return false;
        for (Item i : new Item[]{bearing,infection}) {
            int px=x(i), py=y(i);
            if (mx>=px && mx<px+i.size && my>=py && my<py+i.size) {
                dragging=i; grabX=(int)mx-px; grabY=(int)my-py; return true;
            }
        }
        return false;
    }
    @Override public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (dragging == null || button != 0) return super.mouseDragged(mx,my,button,dx,dy);
        dragging.x=HudLayoutConfig.fraction((int)mx-grabX,width-dragging.size);
        dragging.y=HudLayoutConfig.fraction((int)my-grabY,height-dragging.size);
        return true;
    }
    @Override public boolean mouseReleased(double mx, double my, int button) {
        dragging=null; return super.mouseReleased(mx,my,button);
    }
    @Override public void onClose() { minecraft.setScreen(parent); }
}
