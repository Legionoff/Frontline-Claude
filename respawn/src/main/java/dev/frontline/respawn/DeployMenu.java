package dev.frontline.respawn;

import dev.frontline.Game;
import dev.frontline.Team;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/** The class selection screen (a chest GUI, so vanilla clients can use it). */
public final class DeployMenu extends ChestMenu {
	private static final int[] CLASS_SLOTS = {
			10, 11, 12, 13, 14, 15, 16,
			19, 20, 21, 22, 23, 24, 25,
			28, 29, 30, 31, 32, 33, 34,
			37, 38, 39, 40, 41, 42, 43};
	private static final int SLOT_SELECTED = 4;
	private static final int SLOT_MAP = 45;
	private static final int SLOT_DEPLOY = 49;

	private final ServerPlayer viewer;
	private final boolean preview;
	private String previewSelected;
	private final Container container;
	private final List<ClassDef> classes;
	private final List<ItemStack> icons = new ArrayList<>();
	private final List<List<String>> lores = new ArrayList<>();

	private DeployMenu(int id, Inventory inv, Container container, ServerPlayer viewer, boolean preview) {
		super(MenuType.GENERIC_9x6, id, inv, container, 6);
		this.container = container;
		this.viewer = viewer;
		this.preview = preview;
		this.classes = preview ? new ArrayList<>(Deploy.INSTANCE.data.classes) : Deploy.INSTANCE.classesFor(Game.INSTANCE.teamOf(viewer));
		for (ClassDef c : classes) {
			icons.add(ItemIO.icon(Deploy.INSTANCE.server, c));
			lores.add(Ui.contents(Deploy.INSTANCE.server, c, 12));
		}
		refresh();
	}

	public static void open(ServerPlayer p) {
		String lang = RLang.of(p);
		p.openMenu(new SimpleMenuProvider(
				(id, inv, player) -> new DeployMenu(id, inv, new SimpleContainer(54), p, false),
				RLang.comp(lang, "deploy.title")));
	}

	/** Operators can look at (and click through) the deploy screen without being put on it. */
	public static void openPreview(ServerPlayer p) {
		String lang = RLang.of(p);
		p.openMenu(new SimpleMenuProvider(
				(id, inv, player) -> new DeployMenu(id, inv, new SimpleContainer(54), p, true),
				RLang.comp(lang, "deploy.titlePreview")));
	}

	private void refresh() {
		String lang = RLang.of(viewer);
		Deploy d = Deploy.INSTANCE;
		String selected = preview ? previewSelected : d.selectedOf(viewer);
		Team team = Game.INSTANCE.teamOf(viewer);
		for (int i = 0; i < container.getContainerSize(); i++) container.setItem(i, Ui.filler());
		for (int i : CLASS_SLOTS) container.setItem(i, ItemStack.EMPTY);

		ClassDef sel = null;
		for (int i = 0; i < classes.size() && i < CLASS_SLOTS.length; i++) {
			ClassDef c = classes.get(i);
			boolean on = c.name.equalsIgnoreCase(selected);
			if (on) sel = c;
			ItemStack icon = icons.get(i).isEmpty() ? new ItemStack(Items.PAPER) : icons.get(i).copy();
			List<String> lore = new ArrayList<>(lores.get(i));
			lore.add("");
			lore.add(RLang.str(lang, on ? "deploy.class.selected" : "deploy.class.click"));
			container.setItem(CLASS_SLOTS[i], Ui.decorate(icon, (on ? "> " : "") + c.name, on ? ChatFormatting.GREEN : ChatFormatting.WHITE, on, lore));
		}

		if (sel != null) {
			ItemStack top = icons.get(classes.indexOf(sel)).isEmpty() ? new ItemStack(Items.PAPER) : icons.get(classes.indexOf(sel)).copy();
			container.setItem(SLOT_SELECTED, Ui.decorate(top, RLang.str(lang, "deploy.yourClass", sel.name), ChatFormatting.GREEN, true, List.of()));
		} else {
			container.setItem(SLOT_SELECTED, Ui.item(Items.BARRIER, RLang.str(lang, "deploy.noClassYet"), ChatFormatting.RED));
		}

		container.setItem(SLOT_MAP, Ui.item(Items.ENDER_EYE, RLang.str(lang, "deploy.btn.map"), ChatFormatting.AQUA,
				RLang.str(lang, "deploy.btn.mapLore")));

		List<String> lore = new ArrayList<>();
		boolean ready = sel != null;
		String sector = team == null ? null : d.findSector(team);
		if (sel == null) lore.add(RLang.str(lang, "deploy.err.noClass"));
		if (sector == null) {
			lore.add(RLang.str(lang, "deploy.err.noSpawn"));
			ready = false;
		} else {
			lore.add(RLang.str(lang, "deploy.spawnAt", sector));
		}
		container.setItem(SLOT_DEPLOY, ready
				? Ui.item(Items.CONCRETE.lime(), RLang.str(lang, "deploy.btn.spawn"), ChatFormatting.GREEN, lore)
				: Ui.item(Items.CONCRETE.red(), RLang.str(lang, "deploy.btn.spawn"), ChatFormatting.RED, lore));
	}

	@Override
	public void clicked(int slotId, int button, ContainerInput input, Player player) {
		if (!(player instanceof ServerPlayer sp)) return;
		if (slotId < 0 || slotId >= container.getContainerSize()) return;
		Deploy d = Deploy.INSTANCE;
		if (!preview && !d.isDeploying(sp)) {
			sp.closeContainer();
			return;
		}
		String lang = RLang.of(sp);
		if (slotId == SLOT_MAP) {
			sp.closeContainer();
			return;
		}
		if (slotId == SLOT_DEPLOY) {
			if (preview) {
				sp.sendSystemMessage(RLang.comp(lang, "deploy.previewOnly"));
				return;
			}
			String[] err = d.trySpawn(sp);
			if (err != null) {
				sp.sendSystemMessage(RLang.comp(lang, err[0], err[1]));
				refresh();
				broadcastChanges();
			}
			return;
		}
		for (int i = 0; i < classes.size() && i < CLASS_SLOTS.length; i++) {
			if (CLASS_SLOTS[i] == slotId) {
				if (preview) previewSelected = classes.get(i).name;
				else d.select(sp, classes.get(i).name);
				refresh();
				broadcastChanges();
				return;
			}
		}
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
