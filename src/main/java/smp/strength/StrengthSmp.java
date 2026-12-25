package smp.strength;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.storage.LevelResource;

import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.ItemTags;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.ChatFormatting;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public class StrengthSmp implements ModInitializer {
    /** Highest strength level a player can reach. */
    private static final int MAX_LEVEL = 5;
    private static final int MIN_LEVEL = 1;
    private static final int ULT_LEVEL = 3;
    private static final int ULT_COOLDOWN_TICKS = 20 * 120;
    private static final String[] WEAPONS = {"sword", "axe", "trident", "mace", "bow", "crossbow"};

    private final Map<UUID, Integer> hits = new HashMap<>();
    private final Map<UUID, Integer> readyAt = new HashMap<>();
    private final Map<UUID, Integer> stormUntil = new HashMap<>();

    private final Properties levels = new Properties();
    private Path file;

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(this::load);

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity instanceof ServerPlayer victim)) return;
            if (!(source.getEntity() instanceof ServerPlayer killer) || killer == victim) return;

            int victimLevel = get(victim);
            // A victim with nothing to lose gives nothing, so alts can't be farmed.
            if (victimLevel <= MIN_LEVEL) return;
            set(victim, victimLevel - 1);
            if (get(killer) < MAX_LEVEL) set(killer, get(killer) + 1);
        });

        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (blocked || !(source.getEntity() instanceof ServerPlayer attacker) || attacker == entity) return;
            onHit(attacker, entity, source);
        });

        UseItemCallback.EVENT.register((user, world, hand) -> {
            if (!(user instanceof ServerPlayer player)) return InteractionResult.PASS;
            ItemStack stack = player.getItemInHand(hand);
            CustomData data = stack.get(DataComponents.CUSTOM_DATA);
            if (data == null) return InteractionResult.PASS;
            if (data.copyTag().contains("strength_reroll")) {
                stack.shrink(1);
                reroll(player);
                return InteractionResult.SUCCESS;
            }
            if (data.copyTag().contains("strength_shard")) {
                if (get(player) >= MAX_LEVEL) {
                    tell(player, "You are already at max strength.");
                } else {
                    stack.shrink(1);
                    set(player, get(player) + 1);
                }
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });

        // Once a second, give the effect back after respawning, joining or drinking milk.
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 20 != 0) return;
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (player.isAlive()) apply(player);
            }
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            dispatcher.register(Commands.literal("strength")
                .executes(context -> {
                    showStrength(context.getSource().getPlayerOrException());
                    return 1;
                })
                .then(Commands.literal("withdraw")
                    .then(Commands.argument("amount", IntegerArgumentType.integer(1, MAX_LEVEL - MIN_LEVEL))
                        .executes(context -> {
                            withdraw(context.getSource().getPlayerOrException(),
                                    IntegerArgumentType.getInteger(context, "amount"));
                            return 1;
                        }))));
            dispatcher.register(Commands.literal("ability").executes(context -> {
                ultimate(context.getSource().getPlayerOrException());
                return 1;
            }));
            dispatcher.register(Commands.literal("withdraw").executes(context -> {
                withdraw(context.getSource().getPlayerOrException(), 1);
                return 1;
            }));
        });
    }

    private void tell(ServerPlayer player, String text) {
        player.sendSystemMessage(Component.literal(text));
    }

    private void showStrength(ServerPlayer player) {
        int level = get(player);
        String weapon = weapon(player);
        int wait = readyAt.getOrDefault(player.getUUID(), 0) - now(player);
        String ability = level < ULT_LEVEL ? "Locked (needs strength " + ULT_LEVEL + ")"
                : wait > 0 ? "Ready in " + (wait + 19) / 20 + "s" : "Ready";

        line(player, "------ Strength ------", ChatFormatting.GOLD);
        line(player, "Strength: " + "\u25A0".repeat(level) + "\u25A1".repeat(MAX_LEVEL - level)
                + " " + level + "/" + MAX_LEVEL, ChatFormatting.RED);
        String[] effects = {"None", "Strength I", "Strength II", "Strength III"};
        line(player, "Effect: " + effects[Math.max(0, level - 2)], ChatFormatting.LIGHT_PURPLE);
        line(player, "Weapon: " + Character.toUpperCase(weapon.charAt(0)) + weapon.substring(1), ChatFormatting.AQUA);
        line(player, "Ability: " + ability, ChatFormatting.GREEN);
        line(player, "/strength withdraw <amount>", ChatFormatting.GRAY);
    }

    private void line(ServerPlayer player, String text, ChatFormatting color) {
        player.sendSystemMessage(Component.literal(text).withStyle(color));
    }

    // A random weapon is assigned the first time it is needed.
    private String weapon(ServerPlayer player) {
        if (levels.getProperty(player.getStringUUID() + ".weapon") == null) reroll(player);
        return levels.getProperty(player.getStringUUID() + ".weapon");
    }

    private void reroll(ServerPlayer player) {
        String key = player.getStringUUID() + ".weapon";
        String old = levels.getProperty(key);
        String next;
        do {
            next = WEAPONS[player.getRandom().nextInt(WEAPONS.length)];
        } while (next.equals(old));
        levels.setProperty(key, next);
        hits.remove(player.getUUID());
        stormUntil.remove(player.getUUID());
        save();
        tell(player, "Your weapon is now: " + next);
    }

    private boolean holds(ServerPlayer player, String weapon) {
        ItemStack stack = player.getMainHandItem();
        return switch (weapon) {
            case "sword" -> stack.is(ItemTags.SWORDS);
            case "axe" -> stack.is(ItemTags.AXES);
            case "trident" -> stack.is(Items.TRIDENT);
            case "mace" -> stack.is(Items.MACE);
            case "bow" -> stack.is(Items.BOW);
            case "crossbow" -> stack.is(Items.CROSSBOW);
            default -> false;
        };
    }

    private void onHit(ServerPlayer attacker, LivingEntity target, DamageSource source) {
        String weapon = weapon(attacker);
        boolean ranged = weapon.equals("bow") || weapon.equals("crossbow");
        boolean thrown = weapon.equals("trident") && source.getDirectEntity() instanceof ThrownTrident;
        // Arrows count for bows, melee hits for everything else.
        if (ranged ? !(source.getDirectEntity() instanceof AbstractArrow) : source.getDirectEntity() != attacker && !thrown) return;
        if (!thrown && !holds(attacker, weapon)) return;

        if (weapon.equals("trident") && stormUntil.getOrDefault(attacker.getUUID(), 0) > now(attacker)) {
            LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(attacker.level(), EntitySpawnReason.TRIGGERED);
            if (bolt != null) {
                bolt.setPos(target.getX(), target.getY(), target.getZ());
                attacker.level().addFreshEntity(bolt);
            }
        }

        int count = hits.merge(attacker.getUUID(), 1, Integer::sum);
        switch (weapon) {
            case "sword" -> { if (count % 3 == 0) effect(target, MobEffects.WEAKNESS, 3, 0); }
            case "axe" -> { if (count % 5 == 0) effect(target, MobEffects.SLOWNESS, 1, 5); }
            case "trident" -> { if (count % 4 == 0) effect(target, MobEffects.SLOWNESS, 3, 1); }
            case "mace" -> effect(attacker, MobEffects.SPEED, 3, 0);
            case "bow" -> {
                if (count % 3 == 0) {
                    int roll = attacker.getRandom().nextInt(3);
                    effect(target, roll == 0 ? MobEffects.POISON : roll == 1 ? MobEffects.SLOWNESS : MobEffects.WEAKNESS, 10, 0);
                }
            }
            case "crossbow" -> { if (attacker.getRandom().nextInt(10) < 3) effect(target, MobEffects.GLOWING, 5, 0); }
            default -> { }
        }
    }

    private void ultimate(ServerPlayer player) {
        String weapon = weapon(player);
        if (get(player) < ULT_LEVEL) {
            tell(player, "You need strength " + ULT_LEVEL + " to use your ability.");
            return;
        }
        int wait = readyAt.getOrDefault(player.getUUID(), 0) - now(player);
        if (wait > 0) {
            tell(player, "Ready in " + (wait + 19) / 20 + " seconds.");
            return;
        }
        readyAt.put(player.getUUID(), now(player) + ULT_COOLDOWN_TICKS);
        switch (weapon) {
            case "sword" -> effect(player, MobEffects.HASTE, 15, 2);
            case "axe" -> effect(player, MobEffects.STRENGTH, 7, 3);
            case "trident" -> stormUntil.put(player.getUUID(), now(player) + 200);
            case "mace" -> {
                effect(player, MobEffects.JUMP_BOOST, 30, 3);
                effect(player, MobEffects.SLOW_FALLING, 30, 0);
            }
            case "bow" -> effect(player, MobEffects.RESISTANCE, 10, 1);
            case "crossbow" -> effect(player, MobEffects.SPEED, 15, 2);
            default -> { }
        }
        tell(player, "Ability activated: " + weapon);
    }

    private void withdraw(ServerPlayer player, int amount) {
        if (get(player) - amount < MIN_LEVEL) {
            tell(player, "You cannot go below strength " + MIN_LEVEL + ".");
            return;
        }
        if (player.getInventory().getFreeSlot() < 0) {
            tell(player, "Your inventory is full.");
            return;
        }
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("strength_shard", true);
        ItemStack shard = new ItemStack(Items.NETHER_STAR, amount);
        shard.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        shard.set(DataComponents.ITEM_NAME, Component.literal("Strength Shard"));
        shard.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("strength_smp", "strength_shard"));
        shard.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        set(player, get(player) - amount);
        player.getInventory().add(shard);
    }

    private void effect(LivingEntity entity, Holder<MobEffect> type, int seconds, int amplifier) {
        entity.addEffect(new MobEffectInstance(type, seconds * 20, amplifier));
    }

    private int now(ServerPlayer player) {
        return player.level().getServer().getTickCount();
    }

    // Everyone starts at 2.
    private int get(ServerPlayer player) {
        int level = Integer.parseInt(levels.getProperty(player.getStringUUID(), "2"));
        return Math.max(MIN_LEVEL, Math.min(MAX_LEVEL, level));
    }

    private void set(ServerPlayer player, int level) {
        levels.setProperty(player.getStringUUID(), Integer.toString(level));
        save();
        MobEffectInstance current = player.getEffect(MobEffects.STRENGTH);
        if (current != null && current.isInfiniteDuration()) player.removeEffect(MobEffects.STRENGTH);
        player.sendSystemMessage(Component.literal("Your strength is now " + level + "/" + MAX_LEVEL));
    }

    private void apply(ServerPlayer player) {
        // Level 3 gives Strength I, 4 gives II, 5 gives III. Levels 1 and 2 give nothing.
        int level = get(player) - 2;
        if (level <= 0) return;
        MobEffectInstance current = player.getEffect(MobEffects.STRENGTH);
        if (current == null || current.getAmplifier() < level - 1) {
            player.addEffect(new MobEffectInstance(MobEffects.STRENGTH,
                    MobEffectInstance.INFINITE_DURATION, level - 1, false, false, true));
        }
    }

    private void load(MinecraftServer server) {
        file = server.getWorldPath(LevelResource.ROOT).resolve("strength.properties");
        levels.clear();
        hits.clear();
        readyAt.clear();
        stormUntil.clear();
        if (!Files.exists(file)) return;
        try (Reader reader = Files.newBufferedReader(file)) {
            levels.load(reader);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + file, e);
        }
    }

    private void save() {
        try (Writer writer = Files.newBufferedWriter(file)) {
            levels.store(writer, "Strength levels by player UUID");
        } catch (IOException e) {
            System.err.println("Could not save strength levels: " + e);
        }
    }
}
