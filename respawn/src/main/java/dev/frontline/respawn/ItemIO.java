package dev.frontline.respawn;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.Map;

/** Item stacks <-> JSON (the vanilla item codec, so components, enchantments and so on survive). */
public final class ItemIO {
	private ItemIO() {}

	private static RegistryOps<JsonElement> ops(MinecraftServer s) {
		return RegistryOps.create(JsonOps.INSTANCE, s.registryAccess());
	}

	public static JsonElement encode(MinecraftServer s, ItemStack stack) {
		if (stack == null || stack.isEmpty()) return null;
		return ItemStack.CODEC.encodeStart(ops(s), stack).result().orElse(null);
	}

	public static ItemStack decode(MinecraftServer s, JsonElement e) {
		if (e == null) return ItemStack.EMPTY;
		return ItemStack.CODEC.parse(ops(s), e).result().orElse(ItemStack.EMPTY);
	}

	/** Copies the whole inventory (items, armor, off hand) of a player into the class. */
	public static void capture(MinecraftServer s, Inventory inv, ClassDef def) {
		def.items.clear();
		int n = Math.min(41, inv.getContainerSize());
		for (int i = 0; i < n; i++) {
			JsonElement e = encode(s, inv.getItem(i));
			if (e != null) def.items.put(i, e);
		}
	}

	/** Replaces the inventory with the content of the class. */
	public static void apply(MinecraftServer s, Inventory inv, ClassDef def) {
		inv.clearContent();
		int n = Math.min(41, inv.getContainerSize());
		for (Map.Entry<Integer, JsonElement> e : def.items.entrySet()) {
			int slot = e.getKey();
			if (slot < 0 || slot >= n) continue;
			ItemStack st = decode(s, e.getValue());
			if (!st.isEmpty()) inv.setItem(slot, st);
		}
	}

	/** The item shown for the class in menus. */
	public static ItemStack icon(MinecraftServer s, ClassDef def) {
		ItemStack st = decode(s, def.icon);
		if (!st.isEmpty()) return st;
		for (int i = 0; i < 9; i++) {
			JsonElement e = def.items.get(i);
			if (e != null) {
				st = decode(s, e);
				if (!st.isEmpty()) return st;
			}
		}
		for (JsonElement e : def.items.values()) {
			st = decode(s, e);
			if (!st.isEmpty()) return st;
		}
		return ItemStack.EMPTY;
	}
}
