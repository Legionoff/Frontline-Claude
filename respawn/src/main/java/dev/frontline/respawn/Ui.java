package dev.frontline.respawn;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.ItemLike;

import java.util.ArrayList;
import java.util.List;

/** Small helpers to build named menu items. */
public final class Ui {
	private Ui() {}

	public static ItemStack item(ItemLike it, String name, ChatFormatting color, List<String> lore) {
		return decorate(new ItemStack(it), name, color, false, lore);
	}

	public static ItemStack item(ItemLike it, String name, ChatFormatting color, String... lore) {
		return item(it, name, color, List.of(lore));
	}

	/** Gives an existing stack (for example a class icon) a menu name, lore and optionally the enchant glow. */
	public static ItemStack decorate(ItemStack s, String name, ChatFormatting color, boolean glow, List<String> lore) {
		s.set(DataComponents.CUSTOM_NAME, Component.literal(name).setStyle(Style.EMPTY.withItalic(false).withColor(color)));
		if (!lore.isEmpty()) {
			List<Component> l = new ArrayList<>();
			for (String line : lore) l.add(Component.literal(line).setStyle(Style.EMPTY.withItalic(false).withColor(ChatFormatting.GRAY)));
			s.set(DataComponents.LORE, new ItemLore(l));
		}
		if (glow) s.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
		return s;
	}

	public static ItemStack filler() {
		return item(Items.STAINED_GLASS_PANE.gray(), " ", ChatFormatting.DARK_GRAY);
	}

	/** "3x Iron Sword" style lines describing what a class contains (at most {@code max} lines). */
	public static List<String> contents(net.minecraft.server.MinecraftServer server, ClassDef def, int max) {
		List<String> lines = new ArrayList<>();
		int total = 0;
		for (java.util.Map.Entry<Integer, com.google.gson.JsonElement> e : def.items.entrySet()) {
			ItemStack st = ItemIO.decode(server, e.getValue());
			if (st.isEmpty()) continue;
			total++;
			if (lines.size() < max) lines.add((st.getCount() > 1 ? st.getCount() + "x " : "") + st.getHoverName().getString());
		}
		if (total > max) lines.add("+" + (total - max) + " ...");
		return lines;
	}
}
