package dev.frontline.respawn;

import com.google.gson.JsonElement;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Visual loadout editor: the top of the chest mirrors a player inventory (3 rows of inventory, the hotbar,
 * then helmet, chestplate, leggings, boots and off hand). Items are put in and taken out like in any chest, using the
 * operator's own inventory below. Closing the editor (or going back) saves the class.
 */
public final class LoadoutEditor extends ChestMenu {
	/** container slot -> inventory slot of the class (36 boots, 37 legs, 38 chest, 39 head, 40 off hand) */
	private static final int[] MAP = new int[41];
	private static final int EDIT_SLOTS = 41; // container slots 0..40 are editable
	private static final int SLOT_BACK = 45;
	private static final int SLOT_CLEAR = 47;
	private static final int SLOT_COPY = 48;
	private static final int SLOT_HELP = 49;

	static {
		for (int i = 0; i < 27; i++) MAP[i] = 9 + i;      // inventory rows
		for (int i = 0; i < 9; i++) MAP[27 + i] = i;      // hotbar
		MAP[36] = 39;                                     // helmet
		MAP[37] = 38;                                     // chestplate
		MAP[38] = 37;                                     // leggings
		MAP[39] = 36;                                     // boots
		MAP[40] = 40;                                     // off hand
	}

	private final ServerPlayer viewer;
	private final Container container;
	private final String className;
	private boolean wipeOnClose;

	private LoadoutEditor(int id, Inventory inv, Container container, ServerPlayer viewer, String className) {
		super(MenuType.GENERIC_9x6, id, inv, container, 6);
		this.container = container;
		this.viewer = viewer;
		this.className = className;
		load();
		drawControls();
	}

	public static void open(ServerPlayer p, String className) {
		if (!AdminMenu.canUse(p) || Deploy.INSTANCE.data.findClass(className) == null) return;
		String lang = RLang.of(p);
		p.openMenu(new SimpleMenuProvider(
				(id, inv, player) -> new LoadoutEditor(id, inv, new SimpleContainer(54), p, className),
				RLang.comp(lang, "title.editor", className)));
	}

	private static boolean editable(int slot) {
		return slot >= 0 && slot < EDIT_SLOTS;
	}

	private String t(String key, Object... args) {
		return RLang.str(RLang.of(viewer), key, args);
	}

	private void drawControls() {
		for (int i = EDIT_SLOTS; i < container.getContainerSize(); i++) container.setItem(i, Ui.filler());
		container.setItem(SLOT_BACK, Ui.item(Items.ARROW, t("editor.back"), ChatFormatting.YELLOW, t("editor.backLore")));
		container.setItem(SLOT_CLEAR, Ui.item(Items.BARRIER, t("editor.clear"), ChatFormatting.RED, t("admin.confirm")));
		container.setItem(SLOT_COPY, Ui.item(Items.WRITABLE_BOOK, t("editor.copy"), ChatFormatting.GREEN, t("editor.copyLore")));
		container.setItem(SLOT_HELP, Ui.item(Items.BOOK, t("editor.help"), ChatFormatting.AQUA,
				t("editor.help1"), t("editor.help2"), t("editor.help3"), t("editor.help4")));
	}

	/** class -> container */
	private void load() {
		ClassDef def = Deploy.INSTANCE.data.findClass(className);
		for (int i = 0; i < EDIT_SLOTS; i++) container.setItem(i, ItemStack.EMPTY);
		if (def == null) return;
		for (int i = 0; i < EDIT_SLOTS; i++) {
			JsonElement e = def.items.get(MAP[i]);
			if (e != null) container.setItem(i, ItemIO.decode(Deploy.INSTANCE.server, e));
		}
	}

	/** container -> class */
	private void save() {
		ClassDef def = Deploy.INSTANCE.data.findClass(className);
		if (def == null) return;
		def.items.clear();
		for (int i = 0; i < EDIT_SLOTS; i++) {
			JsonElement e = ItemIO.encode(Deploy.INSTANCE.server, container.getItem(i));
			if (e != null) def.items.put(MAP[i], e);
		}
		Deploy.INSTANCE.save();
	}

	@Override
	public void clicked(int slotId, int button, ContainerInput input, Player player) {
		if (!(player instanceof ServerPlayer sp)) return;
		if (!AdminMenu.canUse(sp)) {
			wipeOnClose = true; // permission was taken away: do not save
			sp.closeContainer();
			return;
		}
		int size = container.getContainerSize();
		if (slotId >= 0 && slotId < size) {
			if (editable(slotId)) {
				if (input == ContainerInput.THROW) return; // no dropping out of the editor
				super.clicked(slotId, button, input, player);
				return;
			}
			buttons(sp, slotId, input);
			return;
		}
		if (slotId >= size && input == ContainerInput.QUICK_MOVE) {
			shiftIntoEditor(slotId);
			return;
		}
		super.clicked(slotId, button, input, player);
	}

	private void buttons(ServerPlayer sp, int slot, ContainerInput input) {
		switch (slot) {
			case SLOT_BACK -> AdminMenu.show(sp, AdminMenu.Page.CLASS); // opening the next menu closes this one, which saves
			case SLOT_CLEAR -> {
				if (input == ContainerInput.QUICK_MOVE) {
					for (int i = 0; i < EDIT_SLOTS; i++) container.setItem(i, ItemStack.EMPTY);
					broadcastChanges();
				}
			}
			case SLOT_COPY -> {
				for (int i = 0; i < EDIT_SLOTS; i++) container.setItem(i, sp.getInventory().getItem(MAP[i]).copy());
				broadcastChanges();
			}
			default -> { }
		}
	}

	/** Shift click on one of the operator's own items: move it into the first free hotbar / inventory slot of the editor. */
	private void shiftIntoEditor(int slotId) {
		Slot from = this.slots.get(slotId);
		ItemStack st = from.getItem();
		if (st.isEmpty()) return;
		int[] order = {27, 28, 29, 30, 31, 32, 33, 34, 35, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26};
		for (int i : order) {
			if (container.getItem(i).isEmpty()) {
				container.setItem(i, st.copy());
				from.set(ItemStack.EMPTY);
				broadcastChanges();
				return;
			}
		}
	}

	@Override
	public boolean canDragTo(Slot slot) {
		if (slot.container == container && !editable(slot.getContainerSlot())) return false;
		return super.canDragTo(slot);
	}

	@Override
	public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
		if (slot.container == container && !editable(slot.getContainerSlot())) return false;
		return super.canTakeItemForPickAll(stack, slot);
	}

	@Override
	public void removed(Player player) {
		if (!wipeOnClose && player instanceof ServerPlayer sp && AdminMenu.canUse(sp)) save();
		super.removed(player);
	}

	@Override
	public ItemStack quickMoveStack(Player player, int index) {
		return ItemStack.EMPTY;
	}

	@Override
	public boolean stillValid(Player player) {
		return true;
	}
}
