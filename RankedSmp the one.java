package smp.ranked;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;

public class RankedSmp implements ModInitializer {
    private static final int RANKS = 20;
    // Perk table points; ranks in between are interpolated.
    private static final int[] AT = {1, 2, 3, 5, 10, 15, 20};
    private static final double[] POTION = {2.0, 1.95, 1.90, 1.81, 1.57, 1.33, 1.05};
    private static final double[] XP = {3.0, 2.90, 2.81, 2.62, 2.15, 1.67, 1.1};
    private static final double[] SLOTS = {54, 54, 50, 40, 15, 0, 0};

    private static final Properties ranks = new Properties();
    private final Map<UUID, SimpleContainer> openBags = new HashMap<>();
    private final Map<UUID, Integer> dashReady = new HashMap<>();
    private final Map<UUID, Integer> smashes = new HashMap<>();
    private boolean verdictRunning;
    private final Map<UUID, Integer> hitReady = new HashMap<>();
    private final Map<UUID, Roll> rolls = new HashMap<>();

    // Rank roll animation. Positions 1 to 20 are ranks, 21 is Unranked.
    private static final class Roll {
        int step = 0;
        int wait = 0;
        final int last;

        Roll(int rank) {
            int position = rank == 0 ? RANKS + 1 : rank;
            // Two full laps, then stop on the player's rank.
            last = 2 * (RANKS + 1) + position - 1;
        }
    }
    private Path dir;

    /** 0 means unranked. */
    public static int rank(ServerPlayer player) {
        return Integer.parseInt(ranks.getProperty(player.getStringUUID(), "0"));
    }

    private static double perk(int rank, double[] values) {
        int i = 1;
        while (AT[i] < rank) i++;
        double t = (rank - AT[i - 1]) / (double) (AT[i] - AT[i - 1]);
        return values[i - 1] + t * (values[i] - values[i - 1]);
    }

    public static double potionMultiplier(ServerPlayer p) { return rank(p) == 0 ? 1 : perk(rank(p), POTION); }
    public static double xpMultiplier(ServerPlayer p) { return rank(p) == 0 ? 1 : perk(rank(p), XP); }

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(this::load);

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 20 != 0) return;
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (rolls.containsKey(player.getUUID())) continue; // hearts would spoil the roll
                int rank = rank(player);
                double health = rank == 0 ? 20 : 41 - rank; // #1 = 20 hearts, #20 = 10.5
                AttributeInstance max = player.getAttribute(Attributes.MAX_HEALTH);
                if (max == null || max.getBaseValue() == health) continue;
                max.setBaseValue(health);
                if (player.getHealth() > health) player.setHealth((float) health);
            }
        });

        // The first crafted hammer becomes the real one. Later crafts are refunded.
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                var inventory = player.getInventory();
                for (int i = 0; i < inventory.getContainerSize(); i++) {
                    CustomData data = inventory.getItem(i).get(DataComponents.CUSTOM_DATA);
                    if (data == null || !data.copyTag().contains("rank_hammer_new")) continue;
                    if (ranks.containsKey("mace_given")) {
                        inventory.setItem(i, ItemStack.EMPTY);
                        inventory.placeItemBackInInventory(new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, 2));
                        inventory.placeItemBackInInventory(new ItemStack(Items.NETHERITE_INGOT, 2));
                        inventory.placeItemBackInInventory(new ItemStack(Items.HEAVY_CORE));
                        inventory.placeItemBackInInventory(new ItemStack(Items.ECHO_SHARD, 4));
                        player.sendSystemMessage(Component.literal("The hammer already exists. Your items were returned."));
                    } else {
                        inventory.setItem(i, hammer());
                        ranks.setProperty("mace_given", "true");
                        save();
                        server.getPlayerList().broadcastSystemMessage(Component.literal(
                                player.getScoreboardName() + " crafted the Hierarchy Hammer!"), false);
                    }
                }
            }
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            var windBurst = server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.WIND_BURST);
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                // The hammer can never go above Wind Burst I. Other enchantments are untouched.
                var inventory = player.getInventory();
                for (int i = 0; i < inventory.getContainerSize(); i++) {
                    ItemStack stack = inventory.getItem(i);
                    if (isHammer(stack) && stack.getEnchantments().getLevel(windBurst) > 1) {
                        EnchantmentHelper.updateEnchantments(stack, enchantments -> enchantments.set(windBurst, 1));
                    }
                }
                tickRoll(player);
            }
        });

        // Kill someone ranked above you to take their spot.
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity instanceof ServerPlayer victim)) return;
            if (!(source.getEntity() instanceof ServerPlayer killer) || killer == victim) return;
            int lost = rank(victim);
            int old = rank(killer);
            if (lost == 0 || (old != 0 && old < lost)) return;
            setRank(killer, lost);
            setRank(victim, old);
        });

        UseItemCallback.EVENT.register((user, world, hand) -> {
            if (!(user instanceof ServerPlayer player) || !isHammer(player.getItemInHand(hand))) return InteractionResult.PASS;
            int now = player.level().getServer().getTickCount();
            if (now < dashReady.getOrDefault(player.getUUID(), 0)) return InteractionResult.PASS;
            dashReady.put(player.getUUID(), now + 400);
            player.getCooldowns().addCooldown(player.getItemInHand(hand), 400);
            Vec3 look = player.getLookAngle();
            player.push(look.x * 1.6, look.y * 0.8 + 0.3, look.z * 1.6);
            player.hurtMarked = true;
            return InteractionResult.SUCCESS;
        });

        // The hammer can hit once every 10 seconds.
        AttackEntityCallback.EVENT.register((user, world, hand, target, hit) -> {
            if (!(user instanceof ServerPlayer player) || !(target instanceof LivingEntity)) return InteractionResult.PASS;
            if (!isHammer(player.getItemInHand(hand))) return InteractionResult.PASS;
            int now = player.level().getServer().getTickCount();
            int wait = hitReady.getOrDefault(player.getUUID(), 0) - now;
            if (wait > 0) {
                player.sendSystemMessage(Component.literal("Hammer hit ready in " + (wait + 19) / 20 + "s"), true);
                return InteractionResult.FAIL;
            }
            hitReady.put(player.getUUID(), now + 200);
            return InteractionResult.PASS;
        });

        // Verdict: every fourth smash attack in a row deals double damage.
        ServerLivingEntityEvents.AFTER_DAMAGE.register((target, source, base, taken, blocked) -> {
            if (verdictRunning || !(source.getDirectEntity() instanceof ServerPlayer attacker)) return;
            if (!isHammer(attacker.getMainHandItem())) return;
            if (blocked || !MaceItem.canSmashAttack(attacker)) {
                smashes.remove(attacker.getUUID());
                return;
            }
            if (smashes.merge(attacker.getUUID(), 1, Integer::sum) < 4) return;
            smashes.remove(attacker.getUUID());
            verdict(attacker, target, taken);
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            dispatcher.register(Commands.literal("rank").executes(c -> {
                ServerPlayer p = c.getSource().getPlayerOrException();
                p.sendSystemMessage(Component.literal(rank(p) == 0 ? "You are unranked." : "You are rank #" + rank(p)));
                return 1;
            }));
            dispatcher.register(Commands.literal("extrainventory").executes(c -> {
                openBag(c.getSource().getPlayerOrException());
                return 1;
            }));
            dispatcher.register(Commands.literal("rankedsmp")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("start").executes(c -> {
                    start(c.getSource().getServer());
                    return 1;
                }))
                .then(Commands.literal("set")
                    .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("rank", IntegerArgumentType.integer(0, RANKS)).executes(c -> {
                            ServerPlayer target = EntityArgument.getPlayer(c, "player");
                            int rank = IntegerArgumentType.getInteger(c, "rank");
                            // Two players never share a rank.
                            if (rank != 0) ranks.values().removeIf(v -> v.equals(Integer.toString(rank)));
                            setRank(target, rank);
                            return 1;
                        }))))
                .then(Commands.literal("mace").executes(c -> {
                    ServerPlayer player = c.getSource().getPlayerOrException();
                    if (ranks.containsKey("mace_given")) {
                        player.sendSystemMessage(Component.literal("The hammer already exists. Use /rankedsmp resetmace if it was destroyed."));
                        return 0;
                    }
                    if (!player.getInventory().add(hammer())) {
                        player.sendSystemMessage(Component.literal("Your inventory is full."));
                        return 0;
                    }
                    ranks.setProperty("mace_given", "true");
                    save();
                    return 1;
                }))
                .then(Commands.literal("resetmace").executes(c -> {
                    ranks.remove("mace_given");
                    save();
                    return 1;
                })));
        });
    }

    private void setRank(ServerPlayer player, int rank) {
        if (openBags.containsKey(player.getUUID())) player.closeContainer();
        openBags.remove(player.getUUID());
        if (rank == 0) ranks.remove(player.getStringUUID());
        else ranks.setProperty(player.getStringUUID(), Integer.toString(rank));
        save();
        player.sendSystemMessage(Component.literal(rank == 0 ? "You are now unranked." : "You are now rank #" + rank));
    }

    private void start(MinecraftServer server) {
        List<ServerPlayer> players = new ArrayList<>(server.getPlayerList().getPlayers());
        Collections.shuffle(players);
        boolean maceGiven = ranks.containsKey("mace_given");
        ranks.clear();
        if (maceGiven) ranks.setProperty("mace_given", "true");
        rolls.clear();
        for (int i = 0; i < players.size(); i++) {
            ServerPlayer player = players.get(i);
            int rank = i < RANKS ? i + 1 : 0;
            if (openBags.remove(player.getUUID()) != null) player.closeContainer();
            // Saved right away, so leaving during the roll does not lose the rank.
            if (rank != 0) ranks.setProperty(player.getStringUUID(), Integer.toString(rank));
            player.connection.send(new ClientboundSetTitlesAnimationPacket(0, 30, 10));
            rolls.put(player.getUUID(), new Roll(rank));
        }
        save();
    }

    private void tickRoll(ServerPlayer player) {
        Roll roll = rolls.get(player.getUUID());
        if (roll == null || roll.wait-- > 0) return;
        int position = roll.step % (RANKS + 1) + 1;
        String name = position > RANKS ? "Unranked" : "#" + position;
        int left = roll.last - roll.step;
        player.connection.send(new ClientboundSetSubtitleTextPacket(
                Component.literal(left == 0 ? "Your rank!" : "Rolling your rank...")));
        player.connection.send(new ClientboundSetTitleTextPacket(Component.literal(name)));
        // A tick for each number, rising in pitch. A chime when it lands.
        if (left == 0) {
            sound(player, SoundEvents.NOTE_BLOCK_BELL, 1.0f);
            sound(player, SoundEvents.NOTE_BLOCK_PLING, 2.0f);
        } else {
            sound(player, SoundEvents.NOTE_BLOCK_HAT, 0.8f + 1.2f * roll.step / roll.last);
        }
        if (left == 0) {
            playSound(player, "entity.player.levelup", 1.0f);
            rolls.remove(player.getUUID());
            player.sendSystemMessage(Component.literal(position > RANKS ? "You are unranked." : "You are rank #" + position));
            return;
        }
        // A click for every number, getting lower as the roll slows down.
        playSound(player, "block.wooden_button.click_on", left <= 10 ? 0.8f + left * 0.08f : 1.6f);
        roll.step++;
        // Slow down over the last ten numbers.
        roll.wait = left <= 10 ? (11 - left) / 2 + 1 : 1;
    }

    // Only the player who is rolling hears it.
    private void sound(ServerPlayer player, Holder<SoundEvent> sound, float pitch) {
        player.connection.send(new ClientboundSoundPacket(sound, SoundSource.MASTER,
                player.getX(), player.getY(), player.getZ(), 1.0f, pitch, player.getRandom().nextLong()));
    }

    // Only the player who is rolling hears it.
    private void playSound(ServerPlayer player, String name, float pitch) {
        SoundEvent sound = SoundEvent.createVariableRangeEvent(Identifier.withDefaultNamespace(name));
        player.connection.send(new ClientboundSoundPacket(Holder.direct(sound), SoundSource.MASTER,
                player.getX(), player.getY(), player.getZ(), 1.0f, pitch, player.getRandom().nextLong()));
    }

    private ItemStack hammer() {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("rank_hammer", true);
        ItemStack stack = new ItemStack(Items.MACE);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.ITEM_NAME, Component.literal("Hierarchy Hammer"));
        stack.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("ranked_smp", "hierarchy_hammer"));
        return stack;
    }

    private boolean isHammer(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().contains("rank_hammer");
    }

    private void verdict(ServerPlayer attacker, LivingEntity target, float damage) {
        verdictRunning = true;
        target.invulnerableTime = 0;
        target.hurtServer(attacker.level(), attacker.damageSources().playerAttack(attacker), damage);
        verdictRunning = false;
        attacker.sendSystemMessage(Component.literal("Verdict!"));
    }

    // Extra inventory. All 54 slots are stored, so losing rank hides items but never deletes them.
    private void openBag(ServerPlayer player) {
        int rows = rank(player) == 0 ? 0 : (int) perk(rank(player), SLOTS) / 9;
        if (rows == 0) {
            player.sendSystemMessage(Component.literal("Your rank has no extra inventory."));
            return;
        }
        Path file = dir.resolve(player.getStringUUID() + ".dat");
        var ops = player.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        List<ItemStack> all = new ArrayList<>(Collections.nCopies(54, ItemStack.EMPTY));
        try {
            if (Files.exists(file)) {
                CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
                List<ItemStack> saved = ItemStack.OPTIONAL_CODEC.listOf().parse(ops, root.get("items")).getOrThrow();
                for (int i = 0; i < saved.size() && i < 54; i++) all.set(i, saved.get(i));
            }
        } catch (IOException | IllegalStateException e) {
            // Do not open an empty bag over items that failed to load.
            player.sendSystemMessage(Component.literal("Could not load your extra inventory."));
            System.err.println("Could not load " + file + ": " + e);
            return;
        }

        SimpleContainer bag = new SimpleContainer(rows * 9) {
            private boolean loading = true;

            {
                for (int i = 0; i < getContainerSize(); i++) setItem(i, all.get(i));
                loading = false;
            }

            @Override
            public void setChanged() {
                super.setChanged();
                if (loading) return;
                for (int i = 0; i < getContainerSize(); i++) all.set(i, getItem(i));
                try {
                    CompoundTag root = new CompoundTag();
                    root.put("items", ItemStack.OPTIONAL_CODEC.listOf().encodeStart(ops, all).getOrThrow());
                    Path temp = file.resolveSibling(file.getFileName() + ".tmp");
                    NbtIo.writeCompressed(root, temp);
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e) {
                    System.err.println("Could not save " + file + ": " + e);
                }
            }
        };
        openBags.put(player.getUUID(), bag);
        List<MenuType<ChestMenu>> types = List.of(MenuType.GENERIC_9x1, MenuType.GENERIC_9x2, MenuType.GENERIC_9x3,
                MenuType.GENERIC_9x4, MenuType.GENERIC_9x5, MenuType.GENERIC_9x6);
        player.openMenu(new SimpleMenuProvider(
                (id, inventory, p) -> new ChestMenu(types.get(rows - 1), id, inventory, bag, rows),
                Component.literal("Extra Inventory")));
    }

    private void load(MinecraftServer server) {
        dir = server.getWorldPath(LevelResource.ROOT).resolve("rankedsmp");
        ranks.clear();
        openBags.clear();
        dashReady.clear();
        smashes.clear();
        hitReady.clear();
        rolls.clear();
        try {
            Files.createDirectories(dir);
            Path file = dir.resolve("ranks.properties");
            if (!Files.exists(file)) return;
            try (Reader reader = Files.newBufferedReader(file)) {
                ranks.load(reader);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Could not load ranks", e);
        }
    }

    private void save() {
        try (Writer writer = Files.newBufferedWriter(dir.resolve("ranks.properties"))) {
            ranks.store(writer, "Ranks by player UUID");
        } catch (IOException e) {
            System.err.println("Could not save ranks: " + e);
        }
    }
}
