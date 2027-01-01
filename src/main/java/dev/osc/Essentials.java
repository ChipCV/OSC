package dev.osc;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.JsonOps;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** Server tools modelled on ScriptedEssentials. */
public final class Essentials {
    private record Spot(ServerLevel level, Vec3 pos, float yaw, float pitch) {}

    private static final Map<UUID, Spot> FROZEN = new HashMap<>();
    private static final Map<UUID, Float> HALF_HEART = new HashMap<>();
    private static boolean chatMuted;
    private static boolean recording;

    private static boolean isOp(ServerPlayer p) {
        return Commands.LEVEL_GAMEMASTERS.check(p.permissions());
    }

    private static boolean frozen(Player p) {
        return FROZEN.containsKey(p.getUUID());
    }

    private static InteractionResult gate(Player p) {
        return frozen(p) ? InteractionResult.FAIL : InteractionResult.PASS;
    }

    static void register() {
        UseItemCallback.EVENT.register((p, level, hand) -> gate(p));
        UseBlockCallback.EVENT.register((p, level, hand, hit) -> gate(p));
        UseEntityCallback.EVENT.register((p, level, hand, entity, hit) -> gate(p));
        AttackEntityCallback.EVENT.register((p, level, hand, entity, hit) -> gate(p));
        AttackBlockCallback.EVENT.register((p, level, hand, pos, dir) -> gate(p));
        PlayerBlockBreakEvents.BEFORE.register((level, p, pos, state, be) -> !frozen(p));

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                Spot s = FROZEN.get(p.getUUID());
                if (s != null && (p.level() != s.level() || p.position().distanceToSqr(s.pos()) > 0.01)) {
                    p.teleportTo(s.level(), s.pos().x, s.pos().y, s.pos().z, Set.of(), s.yaw(), s.pitch(), false);
                }
            }
        });

        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                OscMod.data.pvp || !(entity instanceof ServerPlayer)
                        || !(source.getEntity() instanceof ServerPlayer other) || other == entity);

        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            Float min = HALF_HEART.get(entity.getUUID());
            if (min == null) return true;
            entity.setHealth(min);
            return false;
        });

        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) ->
                isOp(sender) || (!chatMuted && !recording));

        ServerPlayConnectionEvents.JOIN.register((listener, sender, server) -> {
            if (recording && !isOp(listener.player)) {
                listener.disconnect(Component.literal("A recording session is active"));
            }
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            FROZEN.clear();
            HALF_HEART.clear();
            chatMuted = false;
            recording = false;
        });
    }

    private interface PlayerAction {
        void run(ServerPlayer p) throws CommandSyntaxException;
    }

    /** /name [targets] */
    private static void onPlayers(CommandDispatcher<CommandSourceStack> d, String name, Consumer<ServerPlayer> action) {
        d.register(literal(name).requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> {
                    action.accept(c.getSource().getPlayerOrException());
                    return OscCommands.say(c.getSource(), name + " done");
                })
                .then(argument("targets", EntityArgument.players()).executes(c -> {
                    for (ServerPlayer p : EntityArgument.getPlayers(c, "targets")) action.accept(p);
                    return OscCommands.say(c.getSource(), name + " done");
                })));
    }

    private static void self(CommandDispatcher<CommandSourceStack> d, String name, PlayerAction action) {
        d.register(literal(name).requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(c -> {
            action.run(c.getSource().getPlayerOrException());
            return OscCommands.say(c.getSource(), name + " done");
        }));
    }

    static void commands(CommandDispatcher<CommandSourceStack> d) {
        onPlayers(d, "gmc", p -> p.setGameMode(GameType.CREATIVE));
        onPlayers(d, "gms", p -> p.setGameMode(GameType.SURVIVAL));
        onPlayers(d, "gma", p -> p.setGameMode(GameType.ADVENTURE));
        onPlayers(d, "gmsp", p -> p.setGameMode(GameType.SPECTATOR));
        onPlayers(d, "feed", p -> {
            p.getFoodData().setFoodLevel(20);
            p.getFoodData().setSaturation(20);
        });
        onPlayers(d, "heal", p -> {
            p.setHealth(p.getMaxHealth());
            p.getFoodData().setFoodLevel(20);
            p.clearFire();
            p.removeAllEffects();
        });
        onPlayers(d, "freeze", p -> FROZEN.put(p.getUUID(),
                new Spot(p.level(), p.position(), p.getYRot(), p.getXRot())));
        onPlayers(d, "unfreeze", p -> FROZEN.remove(p.getUUID()));
        Consumer<ServerPlayer> immortal = p -> {
            boolean on = HALF_HEART.remove(p.getUUID()) == null;
            if (on) HALF_HEART.put(p.getUUID(), 1.0f);
            p.sendOverlayMessage(Component.literal(on ? "Immortal: on" : "Immortal: off"));
        };
        onPlayers(d, "immortal", immortal);
        // Toggles max health between 1 heart (2 points) and the normal 10 hearts.
        onPlayers(d, "halfheart", p -> {
            var max = p.getAttribute(Attributes.MAX_HEALTH);
            boolean on = max.getBaseValue() > 2;
            max.setBaseValue(on ? 2 : 20);
            if (on) p.setHealth(Math.min(p.getHealth(), 2));
            p.sendOverlayMessage(Component.literal(on ? "Max health: 1 heart" : "Max health: 10 hearts"));
        });
        onPlayers(d, "totem", p -> p.getInventory().placeItemBackInInventory(new ItemStack(Items.TOTEM_OF_UNDYING)));

        self(d, "repair", p -> p.getMainHandItem().setDamageValue(0));
        self(d, "top", p -> {
            int y = p.level().getHeight(Heightmap.Types.MOTION_BLOCKING, p.getBlockX(), p.getBlockZ());
            p.teleportTo(p.level(), p.getX(), y, p.getZ(), Set.of(), p.getYRot(), p.getXRot(), true);
        });

        d.register(literal("hunger").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(argument("level", IntegerArgumentType.integer(0, 20)).executes(c -> {
                    c.getSource().getPlayerOrException().getFoodData()
                            .setFoodLevel(IntegerArgumentType.getInteger(c, "level"));
                    return OscCommands.say(c.getSource(), "Hunger set");
                })));
        d.register(literal("durability").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(argument("percent", IntegerArgumentType.integer(1, 100)).executes(c -> {
                    ItemStack held = c.getSource().getPlayerOrException().getMainHandItem();
                    int max = held.getMaxDamage();
                    if (max <= 0) return OscCommands.fail(c.getSource(), "That item has no durability");
                    held.setDamageValue(Math.min(max - 1, max - max * IntegerArgumentType.getInteger(c, "percent") / 100));
                    return OscCommands.say(c.getSource(), "Durability set");
                })));
        d.register(literal("endersee").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(argument("target", EntityArgument.player()).executes(c -> {
                    ServerPlayer viewer = c.getSource().getPlayerOrException();
                    ServerPlayer target = EntityArgument.getPlayer(c, "target");
                    viewer.openMenu(new SimpleMenuProvider(
                            (id, inv, p) -> ChestMenu.threeRows(id, inv, target.getEnderChestInventory()),
                            target.getDisplayName()));
                    return 1;
                })));

        d.register(literal("pvp").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(c -> {
            OscMod.data.pvp = !OscMod.data.pvp;
            OscMod.data.save(c.getSource().getServer());
            return OscCommands.say(c.getSource(), "PvP " + (OscMod.data.pvp ? "on" : "off"));
        }));
        d.register(literal("mutechat").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(c -> {
            chatMuted = !chatMuted;
            return OscCommands.say(c.getSource(), chatMuted ? "Chat muted" : "Chat unmuted");
        }));
        d.register(literal("clearchat").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(c -> {
            for (ServerPlayer p : c.getSource().getServer().getPlayerList().getPlayers()) {
                for (int i = 0; i < 100; i++) p.sendSystemMessage(Component.literal(" "));
                p.sendSystemMessage(Component.literal("Chat has been cleared by an administrator."));
            }
            return 1;
        }));
        d.register(literal("recording").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(c -> {
            recording = !recording;
            return OscCommands.say(c.getSource(), recording
                    ? "Recording on: non-op joins and chat are blocked" : "Recording off");
        }));

        warps(d);
        kits(d);
    }

    private static void warps(CommandDispatcher<CommandSourceStack> d) {
        d.register(literal("setwarp").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(argument("name", StringArgumentType.word()).executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    OscMod.data.warps.put(StringArgumentType.getString(c, "name"), new Data.Warp(
                            p.level().dimension().identifier().toString(),
                            p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot()));
                    OscMod.data.save(c.getSource().getServer());
                    return OscCommands.say(c.getSource(), "Warp saved");
                })));
        d.register(literal("delwarp").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(argument("name", StringArgumentType.word()).executes(c -> {
                    OscMod.data.warps.remove(StringArgumentType.getString(c, "name"));
                    OscMod.data.save(c.getSource().getServer());
                    return OscCommands.say(c.getSource(), "Warp removed");
                })));
        d.register(literal("warp")
                .executes(c -> OscCommands.say(c.getSource(), "Warps: " + String.join(", ", OscMod.data.warps.keySet())))
                .then(argument("name", StringArgumentType.word()).executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    Data.Warp w = OscMod.data.warps.get(StringArgumentType.getString(c, "name"));
                    if (w == null) return OscCommands.fail(c.getSource(), "No such warp");
                    for (ServerLevel level : c.getSource().getServer().getAllLevels()) {
                        if (level.dimension().identifier().toString().equals(w.dimension())) {
                            p.teleportTo(level, w.x(), w.y(), w.z(), Set.of(), w.yaw(), w.pitch(), true);
                            return 1;
                        }
                    }
                    return OscCommands.fail(c.getSource(), "That dimension is not loaded");
                })));
    }

    private static void kits(CommandDispatcher<CommandSourceStack> d) {
        d.register(literal("kit").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(literal("save").then(argument("name", StringArgumentType.word()).executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    var ops = c.getSource().getServer().registryAccess().createSerializationContext(JsonOps.INSTANCE);
                    List<Data.KitSlot> slots = new ArrayList<>();
                    for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                        ItemStack stack = p.getInventory().getItem(i);
                        if (stack.isEmpty()) continue;
                        final int slot = i;
                        ItemStack.CODEC.encodeStart(ops, stack).result()
                                .ifPresent(json -> slots.add(new Data.KitSlot(slot, json)));
                    }
                    OscMod.data.kits.put(StringArgumentType.getString(c, "name"), slots);
                    OscMod.data.save(c.getSource().getServer());
                    return OscCommands.say(c.getSource(), "Kit saved");
                })))
                .then(literal("load").then(argument("name", StringArgumentType.word()).executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    return loadKit(c.getSource(), StringArgumentType.getString(c, "name"), List.of(p));
                }).then(argument("targets", EntityArgument.players()).executes(c ->
                        loadKit(c.getSource(), StringArgumentType.getString(c, "name"),
                                EntityArgument.getPlayers(c, "targets")))))));
    }

    /** Replaces each target's inventory with the kit. */
    private static int loadKit(CommandSourceStack source, String name, Iterable<ServerPlayer> targets) {
        List<Data.KitSlot> slots = OscMod.data.kits.get(name);
        if (slots == null) return OscCommands.fail(source, "No such kit");
        var ops = source.getServer().registryAccess().createSerializationContext(JsonOps.INSTANCE);
        for (ServerPlayer p : targets) {
            p.getInventory().clearContent();
            for (Data.KitSlot slot : slots) {
                ItemStack.CODEC.parse(ops, slot.item()).result()
                        .ifPresent(stack -> p.getInventory().setItem(slot.slot(), stack));
            }
        }
        return OscCommands.say(source, "Kit loaded");
    }
}
