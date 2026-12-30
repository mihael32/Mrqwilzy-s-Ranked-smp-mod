package dev.niceclient;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffects;

import java.util.function.BooleanSupplier;

public class MenuScreen extends Screen {
    public MenuScreen() {
        super(Component.literal("niceclient"));
    }

    @Override
    protected void init() {
        int y = height / 2 - 34;
        toggle(y, "Player ESP", () -> NiceClient.esp, () -> NiceClient.esp = !NiceClient.esp);
        toggle(y + 24, "Player detect", () -> NiceClient.detect, () -> NiceClient.detect = !NiceClient.detect);
        toggle(y + 48, "Light debug", () -> NiceClient.light, () -> {
            NiceClient.light = !NiceClient.light;
            if (!NiceClient.light && minecraft.player != null) {
                minecraft.player.removeEffect(MobEffects.NIGHT_VISION);
            }
        });
        toggle(y + 72, "HUD", () -> NiceClient.hud, () -> NiceClient.hud = !NiceClient.hud);
        toggle(y + 96, "Block finder", () -> NiceClient.finder, () -> NiceClient.finder = !NiceClient.finder);
    }

    private void toggle(int y, String name, BooleanSupplier state, Runnable flip) {
        addRenderableWidget(Button.builder(label(name, state), button -> {
            flip.run();
            button.setMessage(label(name, state));
        }).bounds(width / 2 - 75, y, 150, 20).build());
    }

    private static Component label(String name, BooleanSupplier state) {
        return Component.literal(name + (state.getAsBoolean() ? ": ON" : ": OFF"));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(width / 2 - 90, height / 2 - 64, width / 2 + 90, height / 2 + 92, 0xCC101820);
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, title, width / 2, height / 2 - 52, 0xFF55FFAA);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
