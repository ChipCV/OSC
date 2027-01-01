package dev.osc;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.hurtingprojectile.WitherSkull;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/** What each weapon does. */
public final class Strikes {
    private static final double RANGE = 256;

    private static <T extends Entity> T spawn(ServerLevel level, EntityType<T> type, Vec3 pos, Consumer<T> setup) {
        T entity = type.create(level, EntitySpawnReason.COMMAND);
        if (entity == null) return null;
        entity.setPos(pos.x, pos.y, pos.z);
        setup.accept(entity);
        level.addFreshEntity(entity);
        return entity;
    }

    private static void tnt(ServerLevel level, Vec3 pos, int fuse) {
        spawn(level, EntityTypes.TNT, pos, (PrimedTnt t) -> t.setFuse(fuse));
    }

    private static double rand(double spread) {
        return (ThreadLocalRandom.current().nextDouble() - 0.5) * 2 * spread;
    }

    /** Point on the block the player is looking at, or null if nothing is in range. */
    public static Vec3 aim(ServerPlayer player, double range) {
        Vec3 from = player.getEyePosition();
        Vec3 to = from.add(player.getLookAngle().scale(range));
        HitResult hit = player.level().clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, player));
        return hit.getType() == HitResult.Type.MISS ? null : hit.getLocation();
    }

    /** First living entity along the player's line of sight. */
    private static LivingEntity aimEntity(ServerPlayer player, double range) {
        Vec3 from = player.getEyePosition();
        Vec3 wall = aim(player, range);
        Vec3 to = wall != null ? wall : from.add(player.getLookAngle().scale(range));
        LivingEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (LivingEntity e : player.level().getEntitiesOfClass(LivingEntity.class, new AABB(from, to).inflate(2),
                other -> other != player && other.isAlive() && !other.isSpectator())) {
            var hit = e.getBoundingBox().inflate(0.75).clip(from, to);
            if (hit.isPresent() && from.distanceToSqr(hit.get()) < bestDist) {
                best = e;
                bestDist = from.distanceToSqr(hit.get());
            }
        }
        return best;
    }

    public static void nuke(ServerLevel level, Vec3 target, int rings, int extra) {
        Vec3 sky = target.add(0, 24, 0);
        for (int r = 1; r <= rings; r++) {
            final double radius = r * 5.0;
            final int count = (int) (2 * Math.PI * radius / 3.0);
            Scheduler.later(r * 2, () -> {
                for (int i = 0; i < count; i++) {
                    double a = 2 * Math.PI * i / count;
                    tnt(level, sky.add(Math.cos(a) * radius, 0, Math.sin(a) * radius), 70);
                }
            });
        }
        for (int i = 0; i <= extra; i++) {
            tnt(level, sky.add(rand(3), rand(2), rand(3)), 70);
        }
    }

    public static void stab(ServerLevel level, Vec3 target) {
        for (double y = target.y; y > level.getMinY(); y -= 2) {
            tnt(level, new Vec3(target.x, y, target.z), 10);
        }
    }

    /** Real weather, exactly like /weather rain. */
    public static void rain(MinecraftServer server, int seconds) {
        server.getCommands().performPrefixedCommand(
                server.createCommandSourceStack().withSuppressedOutput(), "weather rain " + seconds + "s");
    }

    public static void wolves(ServerPlayer owner, Vec3 at, int count, boolean armor, LivingEntity enemy) {
        ServerLevel level = owner.level();
        for (int i = 0; i < count; i++) {
            spawn(level, EntityTypes.WOLF, at.add(rand(4), 1, rand(4)), wolf -> {
                if (wolf instanceof TamableAnimal tame) tame.tame(owner);
                if (armor) wolf.setItemSlot(EquipmentSlot.BODY, new ItemStack(Items.WOLF_ARMOR));
                // Amplifier 1 is level II.
                wolf.addEffect(new MobEffectInstance(MobEffects.SPEED, 12000, 1));
                wolf.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 12000, 1));
                wolf.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 12000, 0));
                if (enemy != null) wolf.setTarget(enemy);
            });
        }
    }

    /** Evenly spread directions over a whole sphere. */
    private static Vec3 sphere(int i, int count) {
        double y = 1 - 2 * (i + 0.5) / count;
        double r = Math.sqrt(1 - y * y);
        double a = i * Math.PI * (3 - Math.sqrt(5));
        return new Vec3(Math.cos(a) * r, y, Math.sin(a) * r);
    }

    /**
     * Three 360-degree waves, spaced so each one gets past damage immunity. On a targeted entity the
     * wave starts around it and flies inward, then carries on outward.
     */
    private static void burst(ServerPlayer p, boolean skulls) {
        ServerLevel level = p.level();
        LivingEntity victim = aimEntity(p, RANGE);
        Vec3 hit = victim != null ? null : aim(p, RANGE);
        if (victim == null && hit == null) hit = p.position().add(p.getLookAngle().scale(20));
        final Vec3 fixed = hit;
        final int count = skulls ? 400 : 1500;
        for (int wave = 0; wave < 3; wave++) {
            Scheduler.later(1 + wave * 11, () -> {
                Vec3 centre = victim != null ? victim.getBoundingBox().getCenter() : fixed.add(0, 1.5, 0);
                for (int i = 0; i < count; i++) {
                    Vec3 dir = sphere(i, count);
                    Vec3 start = centre.add(dir.scale(victim != null ? 4 : 0.5));
                    Vec3 velocity = dir.scale(victim != null ? -1 : 1);
                    if (skulls) {
                        Entity skull = spawn(level, EntityTypes.WITHER_SKULL, start, (WitherSkull s) -> {
                            s.setOwner(p);
                            // Blue skulls can break obsidian.
                            s.setDangerous(true);
                            s.setDeltaMovement(velocity.scale(4));
                        });
                        if (skull != null) Scheduler.later(200, skull::discard);
                    } else {
                        arrow(level, start, velocity.scale(15));
                    }
                }
            });
        }
    }

    /** The entity saved on a pearl or void rod, or null if it is offline, dead or unloaded. */
    private static Entity bound(ServerPlayer p, CompoundTag tag) {
        String id = tag.getStringOr("target", "");
        if (id.isEmpty()) return null;
        for (ServerLevel level : p.level().getServer().getAllLevels()) {
            Entity e = level.getEntity(UUID.fromString(id));
            if (e != null && e.isAlive()) return e;
        }
        return null;
    }

    /** Makes the chosen player or mob appear at the saved coordinates. */
    private static boolean summonTo(ServerPlayer p, CompoundTag tag) {
        Entity who = bound(p, tag);
        String dim = tag.getStringOr("dim", "");
        if (who == null || dim.isEmpty()) return false;
        ServerLevel level = p.level().getServer().getLevel(
                ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim)));
        if (level == null) return false;
        Vec3 at = new Vec3(tag.getDoubleOr("x", 0), tag.getDoubleOr("y", 0), tag.getDoubleOr("z", 0));
        if (who instanceof ServerPlayer owner) {
            Entity pearl = spawn(level, EntityTypes.ENDER_PEARL, at.add(0, 1, 0), e -> {
                if (e instanceof Projectile proj) proj.setOwner(owner);
                e.setDeltaMovement(new Vec3(0, -0.1, 0));
            });
            // A pearl in a chunk that is not ticking never lands, so finish the teleport ourselves.
            Scheduler.later(40, () -> {
                if (pearl != null && !pearl.isRemoved()) {
                    pearl.discard();
                    owner.teleportTo(level, at.x, at.y, at.z, Set.of(), owner.getYRot(), owner.getXRot(), true);
                }
            });
            return true;
        }
        who.teleportTo(level, at.x, at.y, at.z, Set.of(), who.getYRot(), who.getXRot(), true);
        spawn(level, EntityTypes.ENDER_PEARL, at.add(0, 2, 0), e -> e.setDeltaMovement(new Vec3(0, 0.3, 0)));
        return true;
    }

    private static void arrow(ServerLevel level, Vec3 pos, Vec3 velocity) {
        Entity arrow = spawn(level, EntityTypes.ARROW, pos, a -> a.setDeltaMovement(velocity));
        if (arrow != null) Scheduler.later(60, arrow::discard);
    }

    private static Vec3 muzzle(ServerPlayer p) {
        return p.getEyePosition().add(p.getLookAngle().scale(1.5));
    }

    /** Returns false if the shot had no target, so the item is not used up. */
    static boolean fire(ServerPlayer p, Weapon weapon, ItemStack stack) {
        ServerLevel level = p.level();
        CompoundTag tag = Weapon.tag(stack);
        switch (weapon) {
            case RAIN -> {
                rain(level.getServer(), 60);
                return true;
            }
            case WOLF -> {
                wolves(p, p.position(), tag.getIntOr("count", 40), tag.getIntOr("armor", 0) == 1,
                        aimEntity(p, RANGE));
                return true;
            }
            case RAILGUN -> {
                Vec3 look = p.getLookAngle();
                for (int i = 0; i < 150; i++) {
                    arrow(level, muzzle(p).add(rand(0.3), rand(0.3), rand(0.3)), look.scale(15));
                }
                return true;
            }
            case VOLLEY -> {
                burst(p, false);
                return true;
            }
            case WITHER -> {
                burst(p, true);
                return true;
            }
            case PEARL -> {
                return summonTo(p, tag);
            }
            case PEARL_NUKE -> {
                // The team name goes into a command, so only allow what the command argument allows.
                String team = tag.getStringOr("team", "pearl");
                if (!team.matches("[0-9A-Za-z_.+-]+")) team = "pearl";
                return Npcs.pearlDrop(p, Math.min(tag.getIntOr("count", 20), 1000), tag.getStringOr("kit", ""), team);
            }
            case VOID_ROD -> {
                Entity victim = bound(p, tag);
                if (victim == null) return false;
                ServerLevel there = (ServerLevel) victim.level();
                victim.teleportTo(there, victim.getX(), there.getMinY() - 70, victim.getZ(), Set.of(),
                        victim.getYRot(), victim.getXRot(), false);
                return true;
            }
            default -> {
            }
        }

        Vec3 target = aim(p, RANGE);
        if (target == null) return false;
        switch (weapon) {
            case STAB -> stab(level, target);
            case NUKE -> nuke(level, target, tag.getIntOr("rings", 8), tag.getIntOr("extra", 20));
            case MOB -> {
                // Vanilla /summon, so mobs get their normal gear (skeletons have bows).
                Identifier id = Identifier.parse(tag.getStringOr("mob", "minecraft:zombie"));
                MinecraftServer server = level.getServer();
                for (int i = 0; i < Math.min(tag.getIntOr("count", 1), 200); i++) {
                    server.getCommands().performPrefixedCommand(
                            server.createCommandSourceStack().withLevel(level).withSuppressedOutput(),
                            "summon " + id + " " + target.x + " " + (target.y + 1) + " " + target.z);
                }
            }
            case ARROW_STAB -> {
                for (int i = 0; i < 300; i++) {
                    arrow(level, target.add(rand(0.6), 15 + rand(5), rand(0.6)), new Vec3(0, -10, 0));
                }
            }
            case LIGHTNING -> {
                for (int i = 0; i < 8; i++) {
                    Scheduler.later(1 + i * 3, () -> spawn(level, EntityTypes.LIGHTNING_BOLT,
                            target.add(rand(2), 0, rand(2)), b -> { }));
                }
            }
            default -> {
                return false;
            }
        }
        return true;
    }
}
