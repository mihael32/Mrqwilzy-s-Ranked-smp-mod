package dev.niceclient;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class Hud {
    private static final int RADIUS = 6;
    private static List<String> found = List.of();
    private static int ticks;

    static void register() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("niceclient", "hud"),
                (graphics, delta) -> render(graphics));
    }

    static void scan(Minecraft mc) {
        if (!NiceClient.finder) {
            found = List.of();
            return;
        }
        if (ticks++ % 20 != 0) return;
        List<BlockEntity> hits = new ArrayList<>();
        int cx = mc.player.chunkPosition().x;
        int cz = mc.player.chunkPosition().z;
        for (int x = cx - RADIUS; x <= cx + RADIUS; x++) {
            for (int z = cz - RADIUS; z <= cz + RADIUS; z++) {
                if (!mc.level.hasChunk(x, z)) continue;
                for (BlockEntity be : mc.level.getChunk(x, z).getBlockEntities().values()) {
                    if (be instanceof ChestBlockEntity || be instanceof SpawnerBlockEntity) hits.add(be);
                }
            }
        }
        BlockPos me = mc.player.blockPosition();
        hits.sort(Comparator.comparingDouble(be -> be.getBlockPos().distSqr(me)));
        found = hits.stream().limit(5).map(be -> {
            BlockPos p = be.getBlockPos();
            String type = be instanceof SpawnerBlockEntity ? "Spawner" : "Chest";
            return type + " " + p.getX() + " " + p.getY() + " " + p.getZ();
        }).toList();
    }

    private static void render(GuiGraphics graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (!NiceClient.hud || mc.player == null || !mc.hasSingleplayerServer()) return;

        List<String> lines = new ArrayList<>();
        BlockPos p = mc.player.blockPosition();
        lines.add("niceclient | " + mc.getFps() + " FPS");
        lines.add("XYZ " + p.getX() + " " + p.getY() + " " + p.getZ() + " " + mc.player.getDirection().getName());

        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack item = mc.player.getItemBySlot(slot);
            if (item.isDamageableItem()) {
                lines.add(item.getHoverName().getString() + " " + (item.getMaxDamage() - item.getDamageValue()));
            }
        }

        if (NiceClient.esp) lines.add("[Player ESP]");
        if (NiceClient.detect) lines.add("[Player detect]");
        if (NiceClient.light) lines.add("[Light debug]");
        if (NiceClient.finder) {
            lines.add("[Block finder]");
            lines.addAll(found);
        }

        int y = 4;
        for (String line : lines) {
            graphics.drawString(mc.font, line, 4, y, 0xFF55FFAA);
            y += 10;
        }
    }
}
