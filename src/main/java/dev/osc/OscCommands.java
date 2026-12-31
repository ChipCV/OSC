package dev.osc;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.Vec3;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class OscCommands {
    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> osc = literal("osc")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS));

        osc.then(literal("craftable").then(argument("value", BoolArgumentType.bool()).executes(c -> {
            OscMod.data.craftable = BoolArgumentType.getBool(c, "value");
            OscMod.data.save(c.getSource().getServer());
            return say(c.getSource(), "OSC crafting " + (OscMod.data.craftable ? "enabled" : "disabled"));
        })));
        osc.then(literal("singleuse").then(argument("value", BoolArgumentType.bool()).executes(c -> {
            OscMod.data.singleUse = BoolArgumentType.getBool(c, "value");
            OscMod.data.save(c.getSource().getServer());
            return say(c.getSource(), "Single-use rods: " + OscMod.data.singleUse);
        })));
        osc.then(literal("oponly").then(argument("value", BoolArgumentType.bool()).executes(c -> {
            OscMod.data.rodsOpOnly = BoolArgumentType.getBool(c, "value");
            OscMod.data.save(c.getSource().getServer());
            return say(c.getSource(), "Rods usable by operators only: " + OscMod.data.rodsOpOnly);
        })));

        // Items with no settings: /osc <name>
        for (Weapon w : new Weapon[] {Weapon.STAB, Weapon.RAILGUN, Weapon.ARROW_STAB, Weapon.VOLLEY,
                Weapon.WITHER, Weapon.LIGHTNING}) {
            osc.then(literal(w.id).executes(c -> give(c.getSource(), w, null)));
        }

        osc.then(literal("stasis").then(argument("pos", Vec3Argument.vec3())
                .executes(c -> give(c.getSource(), Weapon.STASIS, Vec3Argument.getVec3(c, "pos")))));
        osc.then(literal("totemstasis").then(argument("pos", Vec3Argument.vec3())
                .executes(c -> give(c.getSource(), Weapon.TOTEM, Vec3Argument.getVec3(c, "pos")))));

        for (Weapon w : new Weapon[] {Weapon.PEARL, Weapon.PEARL_NUKE}) {
            osc.then(literal(w.id).then(argument("pos", Vec3Argument.vec3())
                    .then(argument("target", EntityArgument.entity()).executes(c -> {
                        CompoundTag extra = new CompoundTag();
                        extra.putString("target", EntityArgument.getEntity(c, "target").getUUID().toString());
                        return give(c.getSource(), w, Vec3Argument.getVec3(c, "pos"), extra);
                    }))));
        }

        osc.then(literal("voidrod").then(argument("player", EntityArgument.player()).executes(c -> {
            CompoundTag extra = new CompoundTag();
            extra.putString("target", EntityArgument.getPlayer(c, "player").getUUID().toString());
            return give(c.getSource(), Weapon.VOID_ROD, null, extra);
        })));

        osc.then(literal("wolf").then(argument("count", IntegerArgumentType.integer(1, 200))
                .then(argument("armor", BoolArgumentType.bool()).executes(c -> {
                    CompoundTag extra = new CompoundTag();
                    extra.putInt("count", IntegerArgumentType.getInteger(c, "count"));
                    extra.putInt("armor", BoolArgumentType.getBool(c, "armor") ? 1 : 0);
                    return give(c.getSource(), Weapon.WOLF, null, extra);
                }))));

        osc.then(literal("nuke").executes(c -> give(c.getSource(), Weapon.NUKE, null))
                .then(argument("rings", IntegerArgumentType.integer(1, 20))
                .then(argument("additionalTNT", IntegerArgumentType.integer(0, 500)).executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    Vec3 target = Strikes.aim(p, 256);
                    if (target == null) return fail(c.getSource(), "Look at a block within 256 blocks");
                    Strikes.nuke(p.level(), target, IntegerArgumentType.getInteger(c, "rings"),
                            IntegerArgumentType.getInteger(c, "additionalTNT"));
                    return say(c.getSource(), "Nuke launched");
                }))));

        osc.then(literal("rain").executes(c -> give(c.getSource(), Weapon.RAIN, null))
                .then(argument("duration", IntegerArgumentType.integer(1, 3600)).executes(c -> {
                    Strikes.rain(c.getSource().getServer(), IntegerArgumentType.getInteger(c, "duration"));
                    return say(c.getSource(), "Rain started");
                })));

        osc.then(literal("mob").then(argument("entity", IdentifierArgument.id())
                .suggests((c, builder) -> SharedSuggestionProvider.suggestResource(
                        BuiltInRegistries.ENTITY_TYPE.keySet(), builder))
                .then(argument("amount", IntegerArgumentType.integer(1, 200)).executes(c -> {
                    var id = IdentifierArgument.getId(c, "entity");
                    if (!BuiltInRegistries.ENTITY_TYPE.containsKey(id)) return fail(c.getSource(), "Unknown entity");
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    Vec3 hit = Strikes.aim(p, 128);
                    Vec3 at = hit != null ? hit.add(0, 1, 0) : p.position();
                    int amount = IntegerArgumentType.getInteger(c, "amount");
                    // Vanilla /summon, so mobs get their normal gear (skeletons have bows).
                    for (int i = 0; i < amount; i++) {
                        c.getSource().getServer().getCommands().performPrefixedCommand(
                                c.getSource().withSuppressedOutput(),
                                "summon " + id + " " + at.x + " " + at.y + " " + at.z);
                    }
                    return say(c.getSource(), "Summoning " + amount + " " + id);
                }))));

        dispatcher.register(osc);
    }

    private static int give(CommandSourceStack source, Weapon weapon, Vec3 bind) throws CommandSyntaxException {
        return give(source, weapon, bind, new CompoundTag());
    }

    /** Gives the item with a saved position (bind) and any extra settings. */
    private static int give(CommandSourceStack source, Weapon weapon, Vec3 bind, CompoundTag extra)
            throws CommandSyntaxException {
        ServerPlayer p = source.getPlayerOrException();
        ItemStack stack = weapon.stack();
        CompoundTag tag = Weapon.tag(stack);
        tag.merge(extra);
        if (bind != null) {
            tag.putString("dim", p.level().dimension().identifier().toString());
            tag.putDouble("x", bind.x);
            tag.putDouble("y", bind.y);
            tag.putDouble("z", bind.z);
        }
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        p.getInventory().placeItemBackInInventory(stack);
        return say(source, "Gave " + weapon.title);
    }

    static int say(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    static int fail(CommandSourceStack source, String text) {
        source.sendFailure(Component.literal(text));
        return 0;
    }
}
