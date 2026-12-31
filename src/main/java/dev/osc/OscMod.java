package dev.osc;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class OscMod implements ModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("osc");
    public static Data data = new Data();
    private static final Map<UUID, Integer> COOLDOWN = new HashMap<>();

    @Override
    public void onInitialize() {
        // Essentials goes first so frozen players are blocked before a rod can fire.
        Essentials.register();
        Npcs.register();

        ServerLifecycleEvents.SERVER_STARTED.register(server -> data = Data.load(server));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            data.save(server);
            Scheduler.clear();
            COOLDOWN.clear();
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            Scheduler.tick();
            COOLDOWN.replaceAll((id, t) -> t - 1);
            COOLDOWN.values().removeIf(t -> t <= 0);
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            OscCommands.register(dispatcher);
            Essentials.commands(dispatcher);
            Npcs.commands(dispatcher);
        });

        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!(player instanceof ServerPlayer p)) return InteractionResult.PASS;
            ItemStack stack = p.getItemInHand(hand);
            Weapon weapon = Weapon.of(stack);
            // The totem works on death, not on right-click.
            if (weapon == null || weapon == Weapon.TOTEM) return InteractionResult.PASS;
            if (data.rodsOpOnly && !Commands.LEVEL_GAMEMASTERS.check(p.permissions())) {
                p.sendOverlayMessage(Component.literal("Only operators can use OSC rods"));
                return InteractionResult.FAIL;
            }
            if (COOLDOWN.containsKey(p.getUUID())) return InteractionResult.FAIL;

            boolean fired = weapon == Weapon.STASIS ? recall(p, stack) : Strikes.fire(p, weapon, stack);
            if (!fired) {
                p.sendOverlayMessage(Component.literal("No target (the chosen player or mob may be offline or unloaded)"));
                return InteractionResult.FAIL;
            }
            COOLDOWN.put(p.getUUID(), 20);
            if (data.singleUse && !p.isCreative()) stack.shrink(1);
            return InteractionResult.SUCCESS_SERVER;
        });

        // Totem stasis: runs before the vanilla totem check.
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (!(entity instanceof ServerPlayer p)) return true;
            for (InteractionHand hand : InteractionHand.values()) {
                ItemStack stack = p.getItemInHand(hand);
                if (Weapon.of(stack) == Weapon.TOTEM) {
                    p.setHealth(8);
                    p.removeAllEffects();
                    p.clearFire();
                    p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 900, 1));
                    p.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 100, 4));
                    recall(p, stack);
                    stack.shrink(1);
                    return false;
                }
            }
            return true;
        });
    }

    /** Teleport to the location stored on a stasis item. */
    private static boolean recall(ServerPlayer p, ItemStack stack) {
        CompoundTag tag = Weapon.tag(stack);
        String dim = tag.getStringOr("dim", "");
        if (dim.isEmpty()) return false;
        ServerLevel level = p.level().getServer().getLevel(
                ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim)));
        if (level == null) return false;
        p.fallDistance = 0;
        p.teleportTo(level, tag.getDoubleOr("x", 0), tag.getDoubleOr("y", 0), tag.getDoubleOr("z", 0),
                Set.of(), p.getYRot(), p.getXRot(), true);
        return true;
    }
}
