package dev.osc;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.JsonOps;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** Player-skinned NPCs built on the vanilla mannequin. This mod does their movement and fighting. */
public final class Npcs {
    private static final String TAG = "osc_npc";
    private static final String TEAM = "osc_team_";
    private static final int PER_TICK = 50;

    private enum Mode { IDLE, HOLD, ATTACK, FIGHT, FOLLOW, LOOK, MOVE }

    private static final class Brain {
        Mode mode = Mode.IDLE;
        UUID focus;
        String enemy;
        Vec3 dest;
        LivingEntity target;
        int retarget, strafe, strafeTime, attackTime, pause, wander;
        float wanderYaw;
    }

    private static final class Pearl {
        final Entity entity;
        final ServerLevel level;
        final String team;
        final List<Data.KitSlot> kit;
        Vec3 last;
        int age;

        Pearl(Entity entity, ServerLevel level, String team, List<Data.KitSlot> kit) {
            this.entity = entity;
            this.level = level;
            this.team = team;
            this.kit = kit;
            this.last = entity.position();
        }
    }

    private static final Map<UUID, Brain> BRAINS = new HashMap<>();
    private static final List<Pearl> PEARLS = new ArrayList<>();
    private static int batches;
    private static int lastNoise = -100;

    /** True while NPCs should move unpredictably, like real players. */
    private static boolean sporadic() {
        return OscMod.data.npcSporadic;
    }

    private static final String[] FIRST = {"Pixel", "Frost", "Ember", "Shadow", "Lunar", "Turbo", "Mossy", "Void",
            "Copper", "Silent", "Rusty", "Nova", "Storm", "Cocoa", "Blaze", "Misty"};
    private static final String[] LAST = {"Fox", "Wolf", "Miner", "Panda", "Knight", "Otter", "Raven", "Creeper",
            "Toast", "Ninja", "Byte", "Badger", "Golem", "Pickle", "Comet", "Yeti"};

    private static ThreadLocalRandom random() {
        return ThreadLocalRandom.current();
    }

    private static List<LivingEntity> all(MinecraftServer server, String tag) {
        List<LivingEntity> found = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            found.addAll(level.getEntities(EntityTypes.MANNEQUIN, npc -> npc.isAlive() && npc.entityTags().contains(tag)));
        }
        return found;
    }

    private static String team(LivingEntity npc) {
        for (String tag : npc.entityTags()) {
            if (tag.startsWith(TEAM)) return tag.substring(TEAM.length());
        }
        return "solo";
    }

    private static Brain brain(LivingEntity npc) {
        return BRAINS.computeIfAbsent(npc.getUUID(), id -> new Brain());
    }

    static void register() {
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            BRAINS.clear();
            PEARLS.clear();
            lastNoise = -100;
        });
        ServerTickEvents.END_SERVER_TICK.register(Npcs::tick);
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!entity.entityTags().contains(TAG)) return;
            BRAINS.remove(entity.getUUID());
            var players = entity.level().getServer().getPlayerList();
            players.broadcastSystemMessage(source.getLocalizedDeathMessage(entity), false);
            players.broadcastSystemMessage(Component.translatable("multiplayer.player.left", entity.getDisplayName())
                    .withColor(0xFFFF55), false);
            deathNoise(entity.level().getServer());
        });
    }

    /** The wither spawn sound for everyone, at most twice a second so a big battle is not deafening. */
    private static void deathNoise(MinecraftServer server) {
        if (!OscMod.data.npcDeathNoise || server.getTickCount() - lastNoise < 10) return;
        lastNoise = server.getTickCount();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
                "execute as @a at @s run playsound minecraft:entity.wither.spawn master @s ~ ~ ~ 1 1");
    }

    private static void tick(MinecraftServer server) {
        landPearls();
        List<LivingEntity> npcs = all(server, TAG);
        if (npcs.isEmpty()) return;
        Map<String, List<LivingEntity>> teams = new HashMap<>();
        for (LivingEntity npc : npcs) teams.computeIfAbsent(team(npc), t -> new ArrayList<>()).add(npc);
        for (LivingEntity npc : npcs) think(server, npc, brain(npc), teams);
    }

    private static LivingEntity living(MinecraftServer server, UUID id) {
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (player != null) return player.isAlive() ? player : null;
        for (ServerLevel level : server.getAllLevels()) {
            if (level.getEntity(id) instanceof LivingEntity found && found.isAlive()) return found;
        }
        return null;
    }

    private static void think(MinecraftServer server, LivingEntity npc, Brain b, Map<String, List<LivingEntity>> teams) {
        switch (b.mode) {
            case ATTACK -> {
                LivingEntity victim = living(server, b.focus);
                if (victim == null) b.mode = Mode.HOLD;
                else fight(npc, b, victim);
            }
            case FIGHT -> {
                List<LivingEntity> enemies = teams.get(b.enemy);
                if (enemies == null) {
                    b.mode = Mode.HOLD;
                    return;
                }
                if (b.target == null || !b.target.isAlive() || --b.retarget <= 0) {
                    b.retarget = 10 + random().nextInt(30);
                    b.target = null;
                    double best = Double.MAX_VALUE;
                    for (LivingEntity other : enemies) {
                        // Some randomness so they do not all pile onto the same enemy.
                        double d = npc.distanceToSqr(other) * (0.6 + random().nextDouble());
                        if (other.level() == npc.level() && d < best) {
                            best = d;
                            b.target = other;
                        }
                    }
                }
                if (b.target != null) fight(npc, b, b.target);
            }
            case FOLLOW, LOOK -> {
                LivingEntity leader = living(server, b.focus);
                if (leader == null || leader.level() != npc.level()) return;
                Vec3 to = leader.position().subtract(npc.position());
                face(npc, to, b.mode == Mode.FOLLOW && sporadic() ? 8 : 0);
                if (b.mode == Mode.FOLLOW && flat(to) > 3 + Math.abs(npc.getId() % 4)) run(npc, b, to, flat(to) > 7);
            }
            case MOVE -> {
                Vec3 to = b.dest.subtract(npc.position());
                if (flat(to) < 1) {
                    b.mode = Mode.HOLD;
                    return;
                }
                face(npc, to, sporadic() ? 6 : 0);
                run(npc, b, to, true);
            }
            case IDLE -> {
                if (sporadic()) idle(npc, b);
            }
            case HOLD -> {
            }
        }
    }

    private static double flat(Vec3 v) {
        return Math.sqrt(v.x * v.x + v.z * v.z);
    }

    private static void look(LivingEntity npc, float yaw, float pitch) {
        npc.setYRot(yaw);
        npc.setYHeadRot(yaw);
        npc.setYBodyRot(yaw);
        npc.setXRot(pitch);
    }

    private static void face(LivingEntity npc, Vec3 to, float jitter) {
        float yaw = (float) Math.toDegrees(Math.atan2(-to.x, to.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(to.y, flat(to)));
        look(npc, yaw + (random().nextFloat() - 0.5f) * 2 * jitter, pitch + (random().nextFloat() - 0.5f) * jitter);
    }

    private static void jump(LivingEntity npc) {
        if (!npc.onGround()) return;
        Vec3 v = npc.getDeltaMovement();
        npc.setDeltaMovement(v.x, 0.42, v.z);
    }

    /** Walks or sprints along a direction, with the odd hesitation and sprint-jump. */
    private static void run(LivingEntity npc, Brain b, Vec3 to, boolean sprint) {
        // Leave knockback alone while the NPC is reacting to a hit.
        if (npc.hurtTime > 0) return;
        if (sporadic() && b.pause > 0) {
            b.pause--;
            return;
        }
        if (sporadic() && random().nextInt(120) == 0) b.pause = 3 + random().nextInt(8);
        double length = flat(to);
        if (length < 0.001) return;
        double speed = (sprint ? 0.28 : 0.2) * (sporadic() ? 0.85 + random().nextDouble() * 0.3 : 1);
        npc.setDeltaMovement(to.x / length * speed, npc.getDeltaMovement().y, to.z / length * speed);
        if (npc.horizontalCollision || (sporadic() && sprint && random().nextInt(14) == 0)) jump(npc);
    }

    /** Chases, circle-strafes, hops for crits and swings at uneven intervals. */
    private static void fight(LivingEntity npc, Brain b, LivingEntity victim) {
        if (npc == victim || npc.level() != victim.level()) return;
        ServerLevel level = (ServerLevel) npc.level();
        Vec3 to = victim.position().subtract(npc.position());
        face(npc, to, sporadic() ? 10 : 0);
        double distance = flat(to);
        if (distance > 4) {
            run(npc, b, to, true);
        } else if (npc.hurtTime == 0 && distance > 0.001) {
            if (--b.strafeTime <= 0) {
                b.strafe = sporadic() ? random().nextInt(3) - 1 : 0;
                b.strafeTime = 3 + random().nextInt(14);
            }
            // Positive closes in, negative steps back to reset the combo.
            double forward = distance > 2.6 ? 0.22 : distance < 1.8 || (sporadic() && random().nextInt(8) == 0) ? -0.18 : 0.04;
            double side = b.strafe * 0.22;
            double fx = to.x / distance;
            double fz = to.z / distance;
            npc.setDeltaMovement(fx * forward - fz * side, npc.getDeltaMovement().y, fz * forward + fx * side);
            if ((sporadic() && random().nextInt(9) == 0) || npc.horizontalCollision) jump(npc);
        }
        if (to.lengthSqr() <= 10 && --b.attackTime <= 0) {
            b.attackTime = sporadic() ? 6 + random().nextInt(10) : 12;
            npc.swing(InteractionHand.MAIN_HAND);
            // One swing in ten misses.
            if (sporadic() && random().nextInt(10) == 0) return;
            float amount = damage(npc.getMainHandItem());
            if (!npc.onGround() && npc.getDeltaMovement().y < 0) amount *= 1.5f;
            victim.hurtServer(level, level.damageSources().mobAttack(npc), amount);
        }
    }

    private static void idle(LivingEntity npc, Brain b) {
        if (random().nextInt(30) == 0) {
            look(npc, npc.getYRot() + random().nextFloat() * 120 - 60, random().nextFloat() * 30 - 15);
        }
        if (random().nextInt(160) == 0) {
            b.wander = 8 + random().nextInt(20);
            b.wanderYaw = random().nextFloat() * 360;
        }
        if (random().nextInt(300) == 0) jump(npc);
        if (random().nextInt(250) == 0) npc.swing(InteractionHand.MAIN_HAND);
        if (b.wander > 0 && npc.hurtTime == 0) {
            b.wander--;
            double a = Math.toRadians(b.wanderYaw);
            look(npc, b.wanderYaw, 0);
            npc.setDeltaMovement(-Math.sin(a) * 0.14, npc.getDeltaMovement().y, Math.cos(a) * 0.14);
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
    private static void equip(MinecraftServer server, LivingEntity npc, List<Data.KitSlot> kit) {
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

    private static String randomName() {
        String name = FIRST[random().nextInt(FIRST.length)] + LAST[random().nextInt(LAST.length)]
                + random().nextInt(100);
        return name.length() > 16 ? name.substring(0, 16) : name;
    }

    private static boolean valid(String name) {
        return name != null && name.matches("[A-Za-z0-9_]{1,16}");
    }

    private static String randomSkin(String fallback) {
        List<String> skins = OscMod.data.npcPool == null ? List.of()
                : OscMod.data.npcPool.stream().filter(Npcs::valid).toList();
        return skins.isEmpty() ? fallback : skins.get(random().nextInt(skins.size()));
    }

    /** A copy, so later changes to the kit leave NPCs that already exist alone. */
    private static List<Data.KitSlot> kit(String name) {
        List<Data.KitSlot> saved = name == null ? null : OscMod.data.kits.get(name);
        return saved == null ? null : List.copyOf(saved);
    }

    /** name, skin and team go straight into a command, so they must already be safe. */
    private static void summon(ServerLevel level, Vec3 at, String name, String skin, String team, String batch) {
        MinecraftServer server = level.getServer();
        server.getCommands().performPrefixedCommand(
                server.createCommandSourceStack().withLevel(level).withSuppressedOutput(),
                "summon minecraft:mannequin " + at.x + " " + at.y + " " + at.z
                        + " {profile:{name:\"" + skin + "\"},CustomName:\"" + name + "\",CustomNameVisible:1b,"
                        + "hide_description:1b,Tags:[\"" + TAG + "\",\"" + TEAM + team + "\",\"" + batch + "\"]}");
    }

    private static void dress(MinecraftServer server, String batch, List<Data.KitSlot> kit) {
        Scheduler.later(2, () -> {
            for (LivingEntity npc : all(server, batch)) {
                equip(server, npc, kit);
                npc.removeTag(batch);
            }
        });
    }

    /** Spawns a square block of NPCs a few per tick, to avoid one huge lag spike. */
    private static void army(ServerLevel level, Vec3 origin, int amount, String team) {
        List<Data.KitSlot> kit = kit(OscMod.data.npcKit);
        int width = (int) Math.ceil(Math.sqrt(amount));
        Set<String> used = new HashSet<>();
        for (int start = 0; start < amount; start += PER_TICK) {
            final int first = start;
            String batch = "osc_batch_" + batches++;
            Scheduler.later(1 + start / PER_TICK * 2, () -> {
                for (int i = first; i < Math.min(first + PER_TICK, amount); i++) {
                    String name = randomName();
                    while (!used.add(name)) name = randomName();
                    Vec3 at = origin.add((i % width - (width - 1) / 2.0) * 1.5, 0, 2 + (i / width) * 1.5);
                    summon(level, at, name, randomSkin(name), team, batch);
                }
                dress(level.getServer(), batch, kit);
            });
        }
    }

    /** Pearl Nuke: pearls rain from above the player and each one leaves an NPC where it hits. */
    static boolean pearlDrop(ServerPlayer p, int amount, String kitName, String team) {
        List<Data.KitSlot> kit = kit(kitName);
        if (kit == null) return false;
        ServerLevel level = p.level();
        Vec3 above = p.position().add(0, 12, 0);
        double spread = 0.15 + Math.sqrt(amount) * 0.02;
        for (int start = 0; start < amount; start += PER_TICK) {
            final int first = start;
            Scheduler.later(1 + start / PER_TICK * 2, () -> {
                for (int i = first; i < Math.min(first + PER_TICK, amount); i++) {
                    Entity pearl = EntityTypes.ENDER_PEARL.create(level, EntitySpawnReason.COMMAND);
                    if (pearl == null) continue;
                    pearl.setPos(above.x, above.y, above.z);
                    double angle = random().nextDouble() * Math.PI * 2;
                    double speed = Math.sqrt(random().nextDouble()) * spread;
                    pearl.setDeltaMovement(Math.cos(angle) * speed, 0.3, Math.sin(angle) * speed);
                    level.addFreshEntity(pearl);
                    PEARLS.add(new Pearl(pearl, level, team, kit));
                }
            });
        }
        return true;
    }

    private static void landPearls() {
        for (Iterator<Pearl> it = PEARLS.iterator(); it.hasNext(); ) {
            Pearl pearl = it.next();
            if (pearl.entity.isRemoved()) {
                it.remove();
                String batch = "osc_batch_" + batches++;
                String name = randomName();
                summon(pearl.level, pearl.last, name, randomSkin(name), pearl.team, batch);
                dress(pearl.level.getServer(), batch, pearl.kit);
            } else if (++pearl.age > 300) {
                it.remove();
                pearl.entity.discard();
            } else {
                pearl.last = pearl.entity.position();
            }
        }
    }

    /** "all", a team name, or one NPC's name. */
    private static List<LivingEntity> select(MinecraftServer server, String who) {
        List<LivingEntity> every = all(server, TAG);
        if (who.equals("all")) return every;
        List<LivingEntity> found = every.stream().filter(n -> team(n).equals(who)).toList();
        if (!found.isEmpty()) return found;
        return every.stream().filter(n -> n.getName().getString().equals(who)).toList();
    }

    private static List<String> teamNames(MinecraftServer server) {
        return all(server, TAG).stream().map(Npcs::team).distinct().toList();
    }

    private static List<String> npcNames(MinecraftServer server) {
        return all(server, TAG).stream().map(n -> n.getName().getString()).distinct().toList();
    }

    private interface Order {
        void apply(CommandContext<CommandSourceStack> c, LivingEntity npc) throws CommandSyntaxException;
    }

    private static int order(CommandContext<CommandSourceStack> c, String who, Order order) throws CommandSyntaxException {
        List<LivingEntity> found = select(c.getSource().getServer(), who);
        if (found.isEmpty()) return OscCommands.fail(c.getSource(), "No NPCs match " + who);
        for (LivingEntity npc : found) order.apply(c, npc);
        return OscCommands.say(c.getSource(), found.size() + " NPC(s) updated");
    }

    /** Adds "[who]" to the end of a command. */
    private static <T extends com.mojang.brigadier.builder.ArgumentBuilder<CommandSourceStack, T>> T withWho(T node, Order action) {
        return node.executes(c -> order(c, "all", action))
                .then(argument("who", StringArgumentType.word())
                        .suggests((c, builder) -> {
                            List<String> options = new ArrayList<>(teamNames(c.getSource().getServer()));
                            options.addAll(npcNames(c.getSource().getServer()));
                            options.add("all");
                            return SharedSuggestionProvider.suggest(options, builder);
                        })
                        .executes(c -> order(c, StringArgumentType.getString(c, "who"), action)));
    }

    private static void set(LivingEntity npc, Mode mode, UUID focus) {
        Brain b = brain(npc);
        b.mode = mode;
        b.focus = focus;
        b.target = null;
    }

    static void commands(CommandDispatcher<CommandSourceStack> d) {
        LiteralArgumentBuilder<CommandSourceStack> npc = literal("npc")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS));

        npc.then(literal("kit").then(argument("name", StringArgumentType.word())
                .suggests((c, builder) -> SharedSuggestionProvider.suggest(OscMod.data.kits.keySet(), builder))
                .executes(c -> {
                    String name = StringArgumentType.getString(c, "name");
                    if (!OscMod.data.kits.containsKey(name)) {
                        return OscCommands.fail(c.getSource(), "No such kit. Make one with /kit save <name>");
                    }
                    OscMod.data.npcKit = name;
                    OscMod.data.save(c.getSource().getServer());
                    return OscCommands.say(c.getSource(), "New NPCs will use kit " + name);
                })));

        npc.then(literal("toggle")
                .then(literal("sporadic").executes(c -> {
                    OscMod.data.npcSporadic = !OscMod.data.npcSporadic;
                    OscMod.data.save(c.getSource().getServer());
                    return OscCommands.say(c.getSource(),
                            "Sporadic movement " + (OscMod.data.npcSporadic ? "on" : "off"));
                }))
                .then(literal("deathnoise").executes(c -> {
                    OscMod.data.npcDeathNoise = !OscMod.data.npcDeathNoise;
                    OscMod.data.save(c.getSource().getServer());
                    return OscCommands.say(c.getSource(), "Death noise " + (OscMod.data.npcDeathNoise ? "on" : "off"));
                })));

        npc.then(literal("spawn").then(argument("username", StringArgumentType.word())
                .executes(c -> spawnOne(c, "solo"))
                .then(argument("team", StringArgumentType.word())
                        .executes(c -> spawnOne(c, StringArgumentType.getString(c, "team"))))));

        npc.then(literal("army").then(argument("amount", IntegerArgumentType.integer(1, 1000))
                .then(argument("team", StringArgumentType.word()).executes(c -> {
                    int amount = IntegerArgumentType.getInteger(c, "amount");
                    String team = StringArgumentType.getString(c, "team");
                    army(c.getSource().getLevel(), c.getSource().getPosition(), amount, team);
                    return OscCommands.say(c.getSource(), "Spawning " + amount + " NPCs for team " + team);
                }))));

        npc.then(literal("fight").then(argument("team1", StringArgumentType.word())
                .suggests((c, builder) -> SharedSuggestionProvider.suggest(teamNames(c.getSource().getServer()), builder))
                .then(argument("team2", StringArgumentType.word())
                        .suggests((c, builder) -> SharedSuggestionProvider.suggest(
                                teamNames(c.getSource().getServer()), builder))
                        .executes(c -> {
                            String one = StringArgumentType.getString(c, "team1");
                            String two = StringArgumentType.getString(c, "team2");
                            MinecraftServer server = c.getSource().getServer();
                            List<String> teams = teamNames(server);
                            if (one.equals(two) || !teams.contains(one) || !teams.contains(two)) {
                                return OscCommands.fail(c.getSource(), "Give two different teams that have NPCs");
                            }
                            for (LivingEntity n : all(server, TAG)) {
                                String mine = team(n);
                                if (!mine.equals(one) && !mine.equals(two)) continue;
                                set(n, Mode.FIGHT, null);
                                brain(n).enemy = mine.equals(one) ? two : one;
                            }
                            return OscCommands.say(c.getSource(), one + " vs " + two);
                        }))));

        npc.then(literal("attack").then(withWho(argument("entity", EntityArgument.entity()), (c, n) -> {
            Entity victim = EntityArgument.getEntity(c, "entity");
            if (victim instanceof LivingEntity) set(n, Mode.ATTACK, victim.getUUID());
        })));

        npc.then(withWho(literal("stop"), (c, n) -> set(n, Mode.HOLD, null)));
        npc.then(withWho(literal("follow"), (c, n) ->
                set(n, Mode.FOLLOW, c.getSource().getPlayerOrException().getUUID())));
        npc.then(withWho(literal("look"), (c, n) ->
                set(n, Mode.LOOK, c.getSource().getPlayerOrException().getUUID())));
        npc.then(withWho(literal("face"), (c, n) -> {
            set(n, Mode.HOLD, null);
            look(n, Math.round(n.getYRot() / 90.0f) * 90.0f, 0);
        }));

        LiteralArgumentBuilder<CommandSourceStack> move = literal("move");
        var distance = argument("distance", IntegerArgumentType.integer(1, 500));
        for (String direction : new String[] {"north", "south", "east", "west", "forward", "back", "left", "right"}) {
            distance.then(withWho(literal(direction), (c, n) -> {
                Vec3 step = direction(c.getSource(), direction)
                        .scale(IntegerArgumentType.getInteger(c, "distance"));
                set(n, Mode.MOVE, null);
                brain(n).dest = n.position().add(step);
            }));
        }
        npc.then(move.then(distance));

        npc.then(literal("tp")
                .then(withWho(literal("here"), (c, n) -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    n.teleportTo(p.level(), p.getX() + random().nextDouble() * 4 - 2, p.getY(),
                            p.getZ() + random().nextDouble() * 4 - 2, Set.of(), n.getYRot(), 0, false);
                }))
                .then(literal("to").then(argument("who", StringArgumentType.word())
                        .suggests((c, builder) -> SharedSuggestionProvider.suggest(
                                npcNames(c.getSource().getServer()), builder))
                        .executes(c -> {
                            ServerPlayer p = c.getSource().getPlayerOrException();
                            List<LivingEntity> found = select(c.getSource().getServer(),
                                    StringArgumentType.getString(c, "who"));
                            if (found.isEmpty()) return OscCommands.fail(c.getSource(), "No NPC or team by that name");
                            LivingEntity n = found.get(0);
                            p.teleportTo((ServerLevel) n.level(), n.getX(), n.getY(), n.getZ(), Set.of(),
                                    p.getYRot(), p.getXRot(), true);
                            return 1;
                        }))));

        npc.then(literal("remove")
                .then(literal("all").executes(c -> remove(c.getSource(), all(c.getSource().getServer(), TAG))))
                .then(literal("team").then(argument("team", StringArgumentType.word())
                        .suggests((c, builder) -> SharedSuggestionProvider.suggest(
                                teamNames(c.getSource().getServer()), builder))
                        .executes(c -> {
                            String name = StringArgumentType.getString(c, "team");
                            return remove(c.getSource(), all(c.getSource().getServer(), TAG).stream()
                                    .filter(n -> team(n).equals(name)).toList());
                        })))
                .then(literal("npc").then(argument("name", StringArgumentType.word())
                        .suggests((c, builder) -> SharedSuggestionProvider.suggest(
                                npcNames(c.getSource().getServer()), builder))
                        .executes(c -> {
                            String name = StringArgumentType.getString(c, "name");
                            return remove(c.getSource(), all(c.getSource().getServer(), TAG).stream()
                                    .filter(n -> n.getName().getString().equals(name)).limit(1).toList());
                        }))));

        d.register(npc);
    }

    private static int spawnOne(CommandContext<CommandSourceStack> c, String team) {
        String name = StringArgumentType.getString(c, "username");
        if (!valid(name)) return OscCommands.fail(c.getSource(), "Not a valid username");
        String batch = "osc_batch_" + batches++;
        summon(c.getSource().getLevel(), c.getSource().getPosition().add(0, 0, 2), name, name, team, batch);
        dress(c.getSource().getServer(), batch, kit(OscMod.data.npcKit));
        return OscCommands.say(c.getSource(), "Spawned " + name);
    }

    private static int remove(CommandSourceStack source, List<LivingEntity> npcs) {
        for (LivingEntity n : npcs) {
            BRAINS.remove(n.getUUID());
            n.discard();
        }
        return OscCommands.say(source, "Removed " + npcs.size() + " NPC(s)");
    }

    private static Vec3 direction(CommandSourceStack source, String name) {
        // "forward" and friends follow the way you face, snapped to a straight line.
        int facing = Math.floorMod(Math.round(source.getRotation().y / 90.0f), 4);
        int turn = switch (name) {
            case "south" -> 0;
            case "west" -> 1;
            case "north" -> 2;
            case "east" -> 3;
            case "right" -> facing + 1;
            case "back" -> facing + 2;
            case "left" -> facing + 3;
            default -> facing;
        };
        return switch (turn % 4) {
            case 0 -> new Vec3(0, 0, 1);
            case 1 -> new Vec3(-1, 0, 0);
            case 2 -> new Vec3(0, 0, -1);
            default -> new Vec3(1, 0, 0);
        };
    }
}
