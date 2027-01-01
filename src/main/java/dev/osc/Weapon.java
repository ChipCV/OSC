package dev.osc;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

/** Every OSC item. The id is stored in the item's custom data, so renaming in an anvil changes nothing. */
public enum Weapon {
    STAB("stab", "Stabshot"),
    NUKE("nuke", "Nuke Shot"),
    RAIN("rain", "Rain"),
    VOID_ROD("voidrod", "Void Rod"),
    WOLF("wolf", "Wolf Shot"),
    STASIS("stasis", "Stasis Rod"),
    TOTEM("totemstasis", "Totem of Undying"),
    WITHER("wither", "Wither Cannon"),
    RAILGUN("railgun", "Arrow Railgun"),
    ARROW_STAB("arrowstab", "Arrow Stabshot"),
    VOLLEY("volley", "Arrow Volley"),
    LIGHTNING("lightning", "Lightning Shot"),
    PEARL("pearl", "Pearl Shot"),
    PEARL_NUKE("pearlnuke", "Pearl Nuke"),
    MOB("mob", "Mob Shot");

    public final String id;
    public final String title;

    Weapon(String id, String title) {
        this.id = id;
        this.title = title;
    }

    public ItemStack stack() {
        ItemStack stack = new ItemStack(this == TOTEM ? Items.TOTEM_OF_UNDYING : Items.FISHING_ROD);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(title));
        // Show the rod as nearly broken. Cosmetic: firing never damages it.
        if (this != TOTEM) stack.setDamageValue(stack.getMaxDamage() - 1);
        CompoundTag tag = new CompoundTag();
        tag.putString("osc", id);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    public static CompoundTag tag(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? new CompoundTag() : data.copyTag();
    }

    public static Weapon of(ItemStack stack) {
        String id = tag(stack).getStringOr("osc", "");
        for (Weapon w : values()) {
            if (w.id.equals(id)) return w;
        }
        return null;
    }
}
