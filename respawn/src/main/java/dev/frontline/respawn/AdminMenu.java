package dev.frontline.respawn;

import dev.frontline.CapPoint;
import dev.frontline.Game;
import dev.frontline.Team;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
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
import net.minecraft.world.level.ItemLike;

import java.util.ArrayList;
import java.util.List;

/** Operator hub (chest GUI): observation point, spawn points, classes and settings. */
public final class AdminMenu extends ChestMenu {
	private enum Page { HUB, SPAWNS, CLASSES, CLASS_EDIT, SETTINGS }

	private static final int[] DELAYS = {0, 3, 5, 10, 15, 20, 30};
	private static final int[] PROTECT = {0, 1, 2, 3, 5, 10};
	private static final int SECTORS_FIRST = 18;
	private static final int SECTORS_MAX = 27;
	private static final int CLASSES_FIRST = 9;
	private static final int CLASSES_MAX = 36;

	private final ServerPlayer viewer;
	private final Container container;
	private Page page;
	private Team team;
	private String editing;

	private AdminMenu(int id, Inventory inv, Container container, ServerPlayer viewer, Page page, String editing) {
		super(MenuType.GENERIC_9x6, id, inv, container, 6);
		this.container = container;
		this.viewer = viewer;
		this.page = page;
		this.editing = editing;
		List<Team> teams = Game.INSTANCE.data.activeTeams();
		this.team = teams.isEmpty() ? Team.RED : teams.get(0);
		refresh();
	}

	public static boolean canUse(ServerPlayer p) {
		return Commands.hasPermission(Commands.LEVEL_GAMEMASTERS).test(p.createCommandSourceStack());
	}

	public static void open(ServerPlayer p) {
		show(p, Page.HUB, null);
	}

	private static void show(ServerPlayer p, Page page, String editing) {
		String lang = RLang.of(p);
		p.openMenu(new SimpleMenuProvider(
				(id, inv, player) -> new AdminMenu(id, inv, new SimpleContainer(54), p, page, editing),
				RLang.comp(lang, "admin.title")));
	}

	private static RData data() {
		return Deploy.INSTANCE.data;
	}

	private static ItemLike banner(Team t) {
		if (t == Team.RED) return Items.BANNER.red();
		if (t == Team.BLUE) return Items.BANNER.blue();
		if (t == Team.YELLOW) return Items.BANNER.yellow();
		if (t == Team.GREEN) return Items.BANNER.green();
		return Items.BANNER.white();
	}

	private String t(String key, Object... args) {
		return RLang.str(RLang.of(viewer), key, args);
	}

	private static int cycle(int[] values, int current, boolean forward) {
		int best = 0;
		for (int i = 0; i < values.length; i++) if (Math.abs(values[i] - current) < Math.abs(values[best] - current)) best = i;
		int n = values.length;
		return values[(best + (forward ? 1 : n - 1)) % n];
	}

	// ------------------------------------------------------------------ drawing

	private void refresh() {
		for (int i = 0; i < container.getContainerSize(); i++) container.setItem(i, Ui.filler());
		switch (page) {
			case HUB -> drawHub();
			case SPAWNS -> drawSpawns();
			case CLASSES -> drawClasses();
			case CLASS_EDIT -> drawClassEdit();
			case SETTINGS -> drawSettings();
		}
		if (page != Page.HUB) container.setItem(49, Ui.item(Items.ARROW, t("admin.back"), ChatFormatting.YELLOW));
	}

	private void drawHub() {
		RData d = data();
		container.setItem(19, Ui.item(Items.ENDER_EYE, t("admin.observer"), ChatFormatting.AQUA,
				d.observer == null ? t("admin.notSet") : d.observer.text(),
				"", t("admin.observer.set"), t("admin.observer.tp"), t("admin.observer.clear")));
		container.setItem(21, Ui.item(Items.BEACON, t("admin.spawns"), ChatFormatting.GOLD, t("admin.spawns.lore")));
		container.setItem(23, Ui.item(Items.BOOK, t("admin.classes"), ChatFormatting.GREEN, t("admin.classes.count", d.classes.size())));
		container.setItem(25, Ui.item(Items.COMPARATOR, t("admin.settings"), ChatFormatting.LIGHT_PURPLE, t("admin.settings.lore")));
		container.setItem(49, Ui.item(Items.BARRIER, t("admin.close"), ChatFormatting.RED));
	}

	private void drawSpawns() {
		RData d = data();
		List<Team> teams = Game.INSTANCE.data.activeTeams();
		for (int i = 0; i < teams.size(); i++) {
			Team tm = teams.get(i);
			container.setItem(1 + i, Ui.decorate(new ItemStack(banner(tm)), tm.display(RLang.of(viewer)).getString(), tm.fmt, tm == team, List.of()));
		}
		container.setItem(8, Ui.item(Items.BOOK, t("admin.spawns.help"), ChatFormatting.GRAY,
				t("admin.spawns.help1"), t("admin.spawns.help2"), t("admin.spawns.help3")));
		List<CapPoint> pts = Game.INSTANCE.data.points;
		for (int i = 0; i < pts.size() && i < SECTORS_MAX; i++) {
			List<Pos> l = d.spawnList(team.name(), pts.get(i).name, false);
			int n = l == null ? 0 : l.size();
			ItemStack s = Ui.decorate(new ItemStack(Items.PAPER), (i + 1) + ". " + pts.get(i).name, n > 0 ? ChatFormatting.GREEN : ChatFormatting.GRAY, n > 0,
					List.of(t("admin.spawns.count", n)));
			container.setItem(SECTORS_FIRST + i, s);
		}
		if (pts.isEmpty()) container.setItem(31, Ui.item(Items.BARRIER, t("admin.spawns.noSectors"), ChatFormatting.RED));
	}

	private void drawClasses() {
		RData d = data();
		for (int i = 0; i < d.classes.size() && i < CLASSES_MAX; i++) {
			ClassDef c = d.classes.get(i);
			ItemStack icon = ItemIO.icon(Deploy.INSTANCE.server, c);
			if (icon.isEmpty()) icon = new ItemStack(Items.PAPER);
			List<String> lore = new ArrayList<>(Ui.contents(Deploy.INSTANCE.server, c, 8));
			lore.add("");
			lore.add(c.teams.isEmpty() ? t("admin.class.allTeams") : String.join(", ", c.teams));
			container.setItem(CLASSES_FIRST + i, Ui.decorate(icon, c.name, ChatFormatting.WHITE, false, lore));
		}
		container.setItem(47, Ui.item(Items.WRITABLE_BOOK, t("admin.class.new"), ChatFormatting.GREEN, t("admin.class.newLore")));
	}

	private void drawClassEdit() {
		ClassDef c = data().findClass(editing);
		if (c == null) {
			page = Page.CLASSES;
			refresh();
			return;
		}
		ItemStack icon = ItemIO.icon(Deploy.INSTANCE.server, c);
		if (icon.isEmpty()) icon = new ItemStack(Items.PAPER);
		container.setItem(4, Ui.decorate(icon, c.name, ChatFormatting.GREEN, true, Ui.contents(Deploy.INSTANCE.server, c, 12)));
		container.setItem(20, Ui.item(Items.WRITABLE_BOOK, t("admin.class.capture"), ChatFormatting.GREEN, t("admin.class.captureLore")));
		container.setItem(22, Ui.item(Items.ENDER_PEARL, t("admin.class.load"), ChatFormatting.AQUA, t("admin.class.loadLore")));
		container.setItem(24, Ui.item(Items.NAME_TAG, t("admin.class.icon"), ChatFormatting.GOLD, t("admin.class.iconLore"), "", t("admin.class.renameHint")));
		List<Team> teams = Game.INSTANCE.data.activeTeams();
		for (int i = 0; i < teams.size(); i++) {
			Team tm = teams.get(i);
			boolean on = c.teams.contains(tm.name());
			container.setItem(36 + i, Ui.decorate(new ItemStack(banner(tm)), tm.display(RLang.of(viewer)).getString(), tm.fmt, on,
					List.of(t(on ? "admin.class.teamOn" : "admin.class.teamOff"))));
		}
		container.setItem(41, Ui.item(Items.NETHER_STAR, t("admin.class.allTeams"), ChatFormatting.YELLOW, t("admin.class.allTeamsLore")));
		container.setItem(43, Ui.item(Items.BARRIER, t("admin.class.delete"), ChatFormatting.RED, t("admin.class.deleteLore")));
	}

	private void drawSettings() {
		RData d = data();
		container.setItem(20, Ui.item(Items.CLOCK, t("admin.set.delay"), ChatFormatting.AQUA, t("admin.set.seconds", d.deploySeconds), t("admin.set.cycle")));
		container.setItem(22, Ui.item(Items.SPECTRAL_ARROW, t("admin.set.protect"), ChatFormatting.GOLD, t("admin.set.seconds", d.protectSeconds), t("admin.set.cycle")));
		container.setItem(24, toggle(d.onlyInRound, t("admin.set.onlyRound"), t("admin.set.onlyRoundLore")));
		container.setItem(31, toggle(d.deployAtRoundStart, t("admin.set.roundStart"), t("admin.set.roundStartLore")));
	}

	private ItemStack toggle(boolean on, String name, String lore) {
		return Ui.item(on ? Items.CONCRETE.lime() : Items.CONCRETE.red(), name, on ? ChatFormatting.GREEN : ChatFormatting.RED,
				t(on ? "admin.on" : "admin.off"), lore);
	}

	// ------------------------------------------------------------------ clicking

	@Override
	public void clicked(int slotId, int button, ContainerInput input, Player player) {
		if (!(player instanceof ServerPlayer sp)) return;
		if (slotId < 0 || slotId >= container.getContainerSize()) return;
		if (!canUse(sp)) {
			sp.closeContainer();
			return;
		}
		if (page != Page.HUB && slotId == 49) {
			page = page == Page.CLASS_EDIT ? Page.CLASSES : Page.HUB;
			refresh();
			broadcastChanges();
			return;
		}
		switch (page) {
			case HUB -> clickHub(sp, slotId, button, input);
			case SPAWNS -> clickSpawns(sp, slotId, button, input);
			case CLASSES -> clickClasses(sp, slotId);
			case CLASS_EDIT -> clickClassEdit(sp, slotId, input);
			case SETTINGS -> clickSettings(slotId, button);
		}
		refresh();
		broadcastChanges();
	}

	private void clickHub(ServerPlayer sp, int slot, int button, ContainerInput input) {
		RData d = data();
		switch (slot) {
			case 19 -> {
				if (input == ContainerInput.QUICK_MOVE) {
					d.observer = null;
					Deploy.INSTANCE.save();
				} else if (button == 1) {
					if (d.observer != null) Deploy.INSTANCE.teleportAdmin(sp, d.observer);
				} else {
					d.observer = Pos.of(sp);
					Deploy.INSTANCE.save();
					sp.sendSystemMessage(RLang.comp(RLang.of(sp), "cmd.observerSet", d.observer.text()));
				}
			}
			case 21 -> page = Page.SPAWNS;
			case 23 -> page = Page.CLASSES;
			case 25 -> page = Page.SETTINGS;
			case 49 -> sp.closeContainer();
			default -> { }
		}
	}

	private void clickSpawns(ServerPlayer sp, int slot, int button, ContainerInput input) {
		List<Team> teams = Game.INSTANCE.data.activeTeams();
		if (slot >= 1 && slot < 1 + teams.size()) {
			team = teams.get(slot - 1);
			return;
		}
		int i = slot - SECTORS_FIRST;
		List<CapPoint> pts = Game.INSTANCE.data.points;
		if (i < 0 || i >= pts.size() || i >= SECTORS_MAX) return;
		String sector = pts.get(i).name;
		RData d = data();
		if (input == ContainerInput.QUICK_MOVE) {
			List<Pos> l = d.spawnList(team.name(), sector, false);
			if (l != null) l.clear();
			Deploy.INSTANCE.save();
			sp.sendSystemMessage(RLang.comp(RLang.of(sp), "cmd.spawnCleared", team.display(RLang.of(sp)), sector));
		} else if (button == 1) {
			List<Pos> l = d.spawnList(team.name(), sector, false);
			if (l != null && !l.isEmpty()) Deploy.INSTANCE.teleportAdmin(sp, l.get(0));
		} else {
			List<Pos> l = d.spawnList(team.name(), sector, true);
			l.add(Pos.of(sp));
			Deploy.INSTANCE.save();
			sp.sendSystemMessage(RLang.comp(RLang.of(sp), "cmd.spawnAdded", team.display(RLang.of(sp)), sector, l.size()));
		}
	}

	private void clickClasses(ServerPlayer sp, int slot) {
		RData d = data();
		if (slot == 47) {
			String name = freeName(d);
			ClassDef c = new ClassDef(name);
			ItemIO.capture(Deploy.INSTANCE.server, sp.getInventory(), c);
			d.classes.add(c);
			Deploy.INSTANCE.save();
			editing = name;
			page = Page.CLASS_EDIT;
			return;
		}
		int i = slot - CLASSES_FIRST;
		if (i >= 0 && i < d.classes.size() && i < CLASSES_MAX) {
			editing = d.classes.get(i).name;
			page = Page.CLASS_EDIT;
		}
	}

	private static String freeName(RData d) {
		int n = d.classes.size() + 1;
		while (d.findClass("Class " + n) != null) n++;
		return "Class " + n;
	}

	private void clickClassEdit(ServerPlayer sp, int slot, ContainerInput input) {
		RData d = data();
		ClassDef c = d.findClass(editing);
		if (c == null) return;
		String lang = RLang.of(sp);
		switch (slot) {
			case 20 -> {
				ItemIO.capture(Deploy.INSTANCE.server, sp.getInventory(), c);
				Deploy.INSTANCE.save();
				sp.sendSystemMessage(RLang.comp(lang, "cmd.classSaved", c.name, c.items.size()));
			}
			case 22 -> {
				ItemIO.apply(Deploy.INSTANCE.server, sp.getInventory(), c);
				sp.sendSystemMessage(RLang.comp(lang, "cmd.classGiven", c.name));
			}
			case 24 -> {
				ItemStack held = sp.getMainHandItem();
				c.icon = held.isEmpty() ? null : ItemIO.encode(Deploy.INSTANCE.server, held);
				Deploy.INSTANCE.save();
			}
			case 41 -> {
				c.teams.clear();
				Deploy.INSTANCE.save();
			}
			case 43 -> {
				if (input == ContainerInput.QUICK_MOVE) {
					d.classes.remove(c);
					Deploy.INSTANCE.save();
					page = Page.CLASSES;
				}
			}
			default -> {
				List<Team> teams = Game.INSTANCE.data.activeTeams();
				int i = slot - 36;
				if (i >= 0 && i < teams.size()) {
					String n = teams.get(i).name();
					if (!c.teams.remove(n)) c.teams.add(n);
					Deploy.INSTANCE.save();
				}
			}
		}
	}

	private void clickSettings(int slot, int button) {
		RData d = data();
		boolean fwd = button != 1;
		switch (slot) {
			case 20 -> d.deploySeconds = cycle(DELAYS, d.deploySeconds, fwd);
			case 22 -> d.protectSeconds = cycle(PROTECT, d.protectSeconds, fwd);
			case 24 -> d.onlyInRound = !d.onlyInRound;
			case 31 -> d.deployAtRoundStart = !d.deployAtRoundStart;
			default -> { return; }
		}
		Deploy.INSTANCE.save();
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
