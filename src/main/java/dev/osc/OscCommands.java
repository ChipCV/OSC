package dev.osc;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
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

        osc.then(literal("pearl").then(argument("pos", Vec3Argument.vec3())
                .then(argument("target", EntityArgument.entity()).executes(c -> {
                    CompoundTag extra = new CompoundTag();
                    extra.putString("target", EntityArgument.getEntity(c, "target").getUUID().toString());
                    return give(c.getSource(), Weapon.PEARL, Vec3Argument.getVec3(c, "pos"), extra);
                }))));

        osc.then(literal("pearlnuke").then(argument("amount", IntegerArgumentType.integer(1, 1000))
                .then(argument("kit", StringArgumentType.word())
                        .suggests((c, builder) -> SharedSuggestionProvider.suggest(OscMod.data.kits.keySet(), builder))
                        .executes(c -> pearlNuke(c, "pearl"))
                        .then(argument("team", StringArgumentType.word())
                                .executes(c -> pearlNuke(c, StringArgumentType.getString(c, "team")))))));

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
                    CompoundTag extra = new CompoundTag();
                    extra.putInt("rings", IntegerArgumentType.getInteger(c, "rings"));
                    extra.putInt("extra", IntegerArgumentType.getInteger(c, "additionalTNT"));
                    return give(c.getSource(), Weapon.NUKE, null, extra);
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
                    CompoundTag extra = new CompoundTag();
                    extra.putString("mob", id.toString());
                    extra.putInt("count", IntegerArgumentType.getInteger(c, "amount"));
                    return give(c.getSource(), Weapon.MOB, null, extra);
                }))));

        dispatcher.register(osc);
    }

    private static int pearlNuke(CommandContext<CommandSourceStack> c, String team) throws CommandSyntaxException {
        String kit = StringArgumentType.getString(c, "kit");
        if (!OscMod.data.kits.containsKey(kit)) return fail(c.getSource(), "No such kit. Use /kit save <name>");
        CompoundTag extra = new CompoundTag();
        extra.putInt("count", IntegerArgumentType.getInteger(c, "amount"));
        extra.putString("kit", kit);
        extra.putString("team", team);
        return give(c.getSource(), Weapon.PEARL_NUKE, null, extra);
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
