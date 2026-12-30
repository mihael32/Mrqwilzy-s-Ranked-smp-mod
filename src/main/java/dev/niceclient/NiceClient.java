package dev.niceclient;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public class NiceClient implements ClientModInitializer {
    public static boolean esp;
    static boolean detect;
    static boolean light;
    static boolean hud = true;
    static boolean finder;
    private final Set<UUID> seen = new HashSet<>();

    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("niceclient", "main"));
        KeyMapping espKey = key("esp", GLFW.GLFW_KEY_J, category);
        KeyMapping detectKey = key("detect", GLFW.GLFW_KEY_K, category);
        KeyMapping lightKey = key("light", GLFW.GLFW_KEY_L, category);

        KeyMapping menuKey = key("menu", GLFW.GLFW_KEY_RIGHT_SHIFT, category);

        Hud.register();

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.player == null || mc.level == null || !mc.hasSingleplayerServer()) {
                esp = detect = light = finder = false;
                seen.clear();
                return;
            }
            while (menuKey.consumeClick()) mc.setScreen(new MenuScreen());
            while (espKey.consumeClick()) say(mc, "ESP", esp = !esp);
            while (detectKey.consumeClick()) {
                say(mc, "Player detect", detect = !detect);
                seen.clear();
            }
            while (lightKey.consumeClick()) {
                say(mc, "Light debug", light = !light);
                if (!light) mc.player.removeEffect(MobEffects.NIGHT_VISION);
            }

            if (light) {
                mc.player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 400, 0, false, false, false));
            }
            if (detect) detectPlayers(mc);
            Hud.scan(mc);
        });
    }

    private void detectPlayers(Minecraft mc) {
        Set<UUID> now = new HashSet<>();
        for (Player p : mc.level.players()) {
            if (p == mc.player) continue;
            now.add(p.getUUID());
            if (!seen.contains(p.getUUID())) {
                mc.player.displayClientMessage(Component.literal(String.format(
                        "[Detect] %s, %.0f blocks away at %d %d %d",
                        p.getName().getString(), mc.player.distanceTo(p),
                        p.getBlockX(), p.getBlockY(), p.getBlockZ())), false);
            }
        }
        seen.clear();
        seen.addAll(now);
    }

    private static KeyMapping key(String name, int code, KeyMapping.Category category) {
        return KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.niceclient." + name, InputConstants.Type.KEYSYM, code, category));
    }

    private static void say(Minecraft mc, String name, boolean on) {
        mc.player.displayClientMessage(Component.literal(name + (on ? ": ON" : ": OFF")), true);
    }
}
