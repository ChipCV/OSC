package dev.osc;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.JsonOps;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** Player-skinned NPCs built on the vanilla mannequin, moved and made to attack by this mod. */
public final class Npcs {
    private static final String TAG = "osc_npc";
    private static final String NEW = "osc_npc_new";
    private static UUID target;

    private static List<LivingEntity> all(MinecraftServer server, String tag) {
        List<LivingEntity> found = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            found.addAll(level.getEntities(EntityTypes.MANNEQUIN, npc -> npc.isAlive() && npc.entityTags().contains(tag)));
        }
        return found;
    }

    static void register() {
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> target = null);
        ServerTickEvents.END_SERVER_TICK.register(Npcs::tick);
    }

    private static void tick(MinecraftServer server) {
        if (target == null) return;
        LivingEntity victim = null;
        for (ServerLevel level : server.getAllLevels()) {
            if (level.getEntity(target) instanceof LivingEntity found && found.isAlive()) victim = found;
        }
        if (victim == null) {
            target = null;
            return;
        }
        for (LivingEntity npc : all(server, TAG)) {
            if (npc == victim || npc.level() != victim.level()) continue;
            ServerLevel level = (ServerLevel) npc.level();
            Vec3 to = victim.position().subtract(npc.position());
            float yaw = (float) Math.toDegrees(Math.atan2(-to.x, to.z));
            npc.setYRot(yaw);
            npc.setYHeadRot(yaw);
            npc.setYBodyRot(yaw);
            double flat = Math.sqrt(to.x * to.x + to.z * to.z);
            if (flat > 2) {
                double y = npc.horizontalCollision && npc.onGround() ? 0.42 : npc.getDeltaMovement().y;
                npc.setDeltaMovement(to.x / flat * 0.28, y, to.z / flat * 0.28);
            }
            if (to.lengthSqr() <= 9 && level.getGameTime() % 12 == 0) {
                npc.swing(InteractionHand.MAIN_HAND);
                victim.hurtServer(level, level.damageSources().mobAttack(npc), damage(npc.getMainHandItem()));
            }
        }
    }

    /** Base weapon damage. Enchantments are not counted. */
    private static float damage(ItemStack stack) {
        Item item = stack.getItem();
        if (item == Items.NETHERITE_AXE) return 10;
        if (item == Items.DIAMOND_AXE || item == Items.IRON_AXE || item == Items.STONE_AXE) return 9;
        if (item == Items.NETHERITE_SWORD || item == Items.MACE) return 8;
        if (item == Items.DIAMOND_SWORD) return 7;
        if (item == Items.IRON_SWORD) return 6;
        if (item == Items.STONE_SWORD) return 5;
        if (item == Items.WOODEN_SWORD || item == Items.GOLDEN_SWORD) return 4;
        return 1;
    }

    /** Dresses an NPC in the chosen /kit. */
    private static void equip(MinecraftServer server, LivingEntity npc) {
        List<Data.KitSlot> kit = OscMod.data.kits.get(OscMod.data.npcKit);
        if (kit == null) return;
        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND}) {
            npc.setItemSlot(slot, ItemStack.EMPTY);
        }
        ItemStack first = ItemStack.EMPTY;
        ItemStack weapon = ItemStack.EMPTY;
        for (Data.KitSlot saved : kit) {
            ItemStack stack = ItemStack.CODEC.parse(ops, saved.item()).result().orElse(ItemStack.EMPTY);
            if (stack.isEmpty()) continue;
            // Player inventory numbering: 36 feet, 37 legs, 38 chest, 39 head, 40 offhand, 0-8 hotbar.
            switch (saved.slot()) {
                case 36 -> npc.setItemSlot(EquipmentSlot.FEET, stack);
                case 37 -> npc.setItemSlot(EquipmentSlot.LEGS, stack);
                case 38 -> npc.setItemSlot(EquipmentSlot.CHEST, stack);
                case 39 -> npc.setItemSlot(EquipmentSlot.HEAD, stack);
                case 40 -> npc.setItemSlot(EquipmentSlot.OFFHAND, stack);
                default -> {
                    if (saved.slot() > 8) continue;
                    if (first.isEmpty()) first = stack;
                    if (damage(stack) > damage(weapon)) weapon = stack;
                }
            }
        }
        npc.setItemSlot(EquipmentSlot.MAINHAND, weapon.isEmpty() ? first : weapon);
    }

    /** The name must already be checked: it is put straight into a summon command. */
    private static void spawn(CommandSourceStack source, String name, int amount) {
        MinecraftServer server = source.getServer();
        Vec3 at = source.getPosition();
        for (int i = 0; i < amount; i++) {
            double x = at.x + (i % 10) * 1.5 - (Math.min(amount, 10) - 1) * 0.75;
            double z = at.z + 2 + (i / 10) * 1.5;
            server.getCommands().performPrefixedCommand(source.withSuppressedOutput(),
                    "summon minecraft:mannequin " + x + " " + at.y + " " + z
                            + " {profile:{name:\"" + name + "\"},CustomName:\"" + name + "\",CustomNameVisible:1b,"
                            + "hide_description:1b,Tags:[\"" + TAG + "\",\"" + NEW + "\"]}");
        }
        // The summon commands run after this one finishes, so dress them on the next tick.
        Scheduler.later(2, () -> {
            for (LivingEntity npc : all(server, NEW)) {
                equip(server, npc);
                npc.removeTag(NEW);
            }
        });
    }

    static void commands(CommandDispatcher<CommandSourceStack> d) {
        var npc = literal("npc").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS));

        npc.then(literal("kit").then(argument("name", StringArgumentType.word())
                .suggests((c, builder) -> SharedSuggestionProvider.suggest(OscMod.data.kits.keySet(), builder))
                .executes(c -> {
                    String name = StringArgumentType.getString(c, "name");
                    if (!OscMod.data.kits.containsKey(name)) {
                        return OscCommands.fail(c.getSource(), "No such kit. Make one with /kit save <name>");
                    }
                    OscMod.data.npcKit = name;
                    OscMod.data.save(c.getSource().getServer());
                    for (LivingEntity existing : all(c.getSource().getServer(), TAG)) {
                        equip(c.getSource().getServer(), existing);
                    }
                    return OscCommands.say(c.getSource(), "NPC kit: " + name);
                })));

        npc.then(literal("spawn").then(argument("username", StringArgumentType.word()).executes(c -> {
            String name = StringArgumentType.getString(c, "username");
            if (!name.matches("[A-Za-z0-9_]{1,16}")) return OscCommands.fail(c.getSource(), "Not a valid username");
            OscMod.data.npcName = name;
            OscMod.data.save(c.getSource().getServer());
            spawn(c.getSource(), name, 1);
            return OscCommands.say(c.getSource(), "Spawned " + name);
        })));

        npc.then(literal("army").then(argument("amount", IntegerArgumentType.integer(1, 100)).executes(c -> {
            ServerPlayer p = c.getSource().getPlayerOrException();
            String name = OscMod.data.npcName != null ? OscMod.data.npcName : p.getName().getString();
            if (!name.matches("[A-Za-z0-9_]{1,16}")) return OscCommands.fail(c.getSource(), "Use /npc spawn first");
            int amount = IntegerArgumentType.getInteger(c, "amount");
            spawn(c.getSource(), name, amount);
            return OscCommands.say(c.getSource(), "Spawned an army of " + amount);
        })));

        npc.then(literal("attack").then(argument("entity", EntityArgument.entity()).executes(c -> attack(
                c.getSource(), EntityArgument.getEntity(c, "entity")))));

        npc.then(literal("stop").executes(c -> {
            target = null;
            return OscCommands.say(c.getSource(), "NPCs stopped");
        }));

        npc.then(literal("remove").executes(c -> {
            target = null;
            all(c.getSource().getServer(), TAG).forEach(Entity::discard);
            return OscCommands.say(c.getSource(), "NPCs removed");
        }));

        d.register(npc);
    }

    private static int attack(CommandSourceStack source, Entity entity) throws CommandSyntaxException {
        if (!(entity instanceof LivingEntity)) return OscCommands.fail(source, "NPCs can only attack living things");
        target = entity.getUUID();
        return OscCommands.say(source, "NPCs attacking");
    }
}
