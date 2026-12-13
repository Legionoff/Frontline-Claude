package dev.frontline.respawn;

import dev.frontline.CapPoint;
import dev.frontline.Game;
import dev.frontline.Team;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Operator control center (chest GUI, one menu per page so every page has its own title):
 * hub -> observation point / spawn points (team -> sector -> points) / classes (class page -> loadout editor) / settings.
 * Only operators can open or use it; permission is re-checked on every click.
 */
public final class AdminMenu extends ChestMenu {
	public enum Page { HUB, OBSERVER, SPAWNS, SPAWN_LIST, CLASSES, CLASS, SETTINGS, SET_DEPLOY, SET_ACTIVE, SET_DATA }

	/** what an operator is currently looking at (kept between pages) */
	static final class Ctx {
		Team team;
		String sector;
		String cls;
	}

	private static final Map<UUID, Ctx> CTX = new HashMap<>();
	/** operator -> class that is waiting for a new name typed in chat */
	public static final Map<UUID, String> PENDING_RENAME = new HashMap<>();

	private static final int[] DELAYS = {0, 3, 5, 10, 15, 20, 30, 45, 60};
	private static final int[] PROTECT = {0, 1, 2, 3, 4, 5, 6, 7, 8};
	private static final int[] WINDOWS = {0, 5, 10, 15, 20, 30, 45, 60, 90, 120};
	private static final int NAV_BACK = 45;
	private static final int NAV_HOME = 53;
	private static final int SECTORS_FIRST = 18;
	private static final int SECTORS_MAX = 27;
	private static final int POINTS_FIRST = 9;
	private static final int POINTS_MAX = 27;
	private static final int CLASSES_FIRST = 9;
	private static final int CLASSES_MAX = 36;

	private final ServerPlayer viewer;
	private final Container container;
	private final Page page;
	private boolean moved;

	private AdminMenu(int id, Inventory inv, Container container, ServerPlayer viewer, Page page) {
		super(MenuType.GENERIC_9x6, id, inv, container, 6);
		this.container = container;
		this.viewer = viewer;
		this.page = page;
		refresh();
	}

	// ------------------------------------------------------------------ opening

	public static boolean canUse(ServerPlayer p) {
		return Commands.hasPermission(Commands.LEVEL_GAMEMASTERS).test(p.createCommandSourceStack());
	}

	static Ctx ctx(ServerPlayer p) {
		Ctx c = CTX.computeIfAbsent(p.getUUID(), k -> new Ctx());
		List<Team> teams = Game.INSTANCE.data.activeTeams();
		if (c.team == null || !teams.contains(c.team)) c.team = teams.isEmpty() ? Team.RED : teams.get(0);
		return c;
	}

	public static void open(ServerPlayer p) {
		show(p, Page.HUB);
	}

	public static void show(ServerPlayer p, Page page) {
		if (!canUse(p)) return;
		String lang = RLang.of(p);
		Ctx c = ctx(p);
		Component title = switch (page) {
			case HUB -> RLang.comp(lang, "title.hub");
			case OBSERVER -> RLang.comp(lang, "title.observer");
			case SPAWNS -> RLang.comp(lang, "title.spawns");
			case SPAWN_LIST -> RLang.comp(lang, "title.spawnList", c.team.display(lang).getString(), String.valueOf(c.sector));
			case CLASSES -> RLang.comp(lang, "title.classes");
			case CLASS -> RLang.comp(lang, "title.class", String.valueOf(c.cls));
			case SETTINGS -> RLang.comp(lang, "title.settings");
			case SET_DEPLOY -> RLang.comp(lang, "title.setDeploy");
			case SET_ACTIVE -> RLang.comp(lang, "title.setActive");
			case SET_DATA -> RLang.comp(lang, "title.setData");
		};
		p.openMenu(new SimpleMenuProvider((id, inv, player) -> new AdminMenu(id, inv, new SimpleContainer(54), p, page), title));
	}

	/**
	 * Chat hook for the rename prompt. @return true if the message was consumed (and must not be broadcast)
	 */
	public static boolean onChat(ServerPlayer sender, String text) {
		String cls = PENDING_RENAME.remove(sender.getUUID());
		if (cls == null) return false;
		if (!canUse(sender)) return true;
		RData d = data();
		ClassDef def = d.findClass(cls);
		String lang = RLang.of(sender);
		text = text.trim();
		if (def != null && !text.isEmpty() && !text.equalsIgnoreCase("cancel") && !text.equalsIgnoreCase("отмена") && !text.equalsIgnoreCase("скасувати")) {
			ClassDef other = d.findClass(text);
			if (other != null && other != def) {
				sender.sendSystemMessage(RLang.comp(lang, "cmd.classExists", text));
			} else {
				String old = def.name;
				def.name = text;
				d.lastClass.replaceAll((k, v) -> v.equalsIgnoreCase(old) ? def.name : v);
				ctx(sender).cls = def.name;
				Deploy.INSTANCE.save();
				sender.sendSystemMessage(RLang.comp(lang, "cmd.classRenamed", old, text));
			}
		}
		show(sender, Page.CLASS);
		return true;
	}

	// ------------------------------------------------------------------ helpers

	private static RData data() {
		return Deploy.INSTANCE.data;
	}

	private Ctx c() {
		return ctx(viewer);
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

	private String teamName(Team tm) {
		return tm.display(RLang.of(viewer)).getString();
	}

	private static int cycle(int[] values, int current, boolean forward) {
		int best = 0;
		for (int i = 0; i < values.length; i++) if (Math.abs(values[i] - current) < Math.abs(values[best] - current)) best = i;
		int n = values.length;
		return values[(best + (forward ? 1 : n - 1)) % n];
	}

	private void go(Page p) {
		moved = true;
		show(viewer, p);
	}

	private ItemStack toggle(boolean on, String name, String lore) {
		return Ui.item(on ? Items.CONCRETE.lime() : Items.CONCRETE.red(), name, on ? ChatFormatting.GREEN : ChatFormatting.RED,
				t(on ? "admin.on" : "admin.off"), lore, "", t("admin.set.toggle"));
	}

	private ItemStack value(ItemLike icon, String name, ChatFormatting color, int seconds, String lore) {
		return Ui.item(icon, name, color, t("admin.set.seconds", seconds), lore, "", t("admin.set.cycle"));
	}

	private Page parent() {
		return switch (page) {
			case OBSERVER, SPAWNS, CLASSES, SETTINGS -> Page.HUB;
			case SPAWN_LIST -> Page.SPAWNS;
			case CLASS -> Page.CLASSES;
			case SET_DEPLOY, SET_ACTIVE, SET_DATA -> Page.SETTINGS;
			default -> Page.HUB;
		};
	}

	// ------------------------------------------------------------------ drawing

	private void refresh() {
		for (int i = 0; i < container.getContainerSize(); i++) container.setItem(i, Ui.filler());
		switch (page) {
			case HUB -> drawHub();
			case OBSERVER -> drawObserver();
			case SPAWNS -> drawSpawns();
			case SPAWN_LIST -> drawSpawnList();
			case CLASSES -> drawClasses();
			case CLASS -> drawClass();
			case SETTINGS -> drawSettings();
			case SET_DEPLOY -> drawSetDeploy();
			case SET_ACTIVE -> drawSetActive();
			case SET_DATA -> drawSetData();
		}
		if (page == Page.HUB) {
			container.setItem(49, Ui.item(Items.BARRIER, t("admin.close"), ChatFormatting.RED));
		} else {
			container.setItem(NAV_BACK, Ui.item(Items.ARROW, t("admin.back"), ChatFormatting.YELLOW));
			if (parent() != Page.HUB) container.setItem(NAV_HOME, Ui.item(Items.OAK_DOOR, t("admin.home"), ChatFormatting.YELLOW));
		}
	}

	private void drawHub() {
		RData d = data();
		container.setItem(10, Ui.item(Items.ENDER_EYE, t("admin.observer"), ChatFormatting.AQUA,
				d.observer == null ? t("admin.notSet") : d.observer.text(), "", t("admin.observer.lore")));
		container.setItem(12, Ui.item(Items.BEACON, t("admin.spawns"), ChatFormatting.GOLD, t("admin.spawns.lore")));
		container.setItem(14, Ui.item(Items.BOOK, t("admin.classes"), ChatFormatting.GREEN, t("admin.classes.count", d.classes.size()), "", t("admin.classes.lore")));
		container.setItem(16, Ui.item(Items.COMPARATOR, t("admin.settings"), ChatFormatting.LIGHT_PURPLE, t("admin.settings.lore")));

		List<String> check = new ArrayList<>();
		check.add(mark(d.instant() || d.observer != null) + t(d.instant() ? "admin.check.modeInstant" : "admin.check.observer"));
		check.add(mark(!d.classes.isEmpty()) + t("admin.check.classes", d.classes.size()));
		List<CapPoint> pts = Game.INSTANCE.data.points;
		for (Team tm : Game.INSTANCE.data.activeTeams()) {
			int have = 0;
			for (CapPoint p : pts) {
				List<Pos> l = d.spawnList(tm.name(), p.name, false);
				if (l != null && !l.isEmpty()) have++;
			}
			check.add(mark(!pts.isEmpty() && have == pts.size()) + t("admin.check.spawns", teamName(tm), have, pts.size()));
		}
		boolean ready = (d.instant() || d.observer != null) && !d.classes.isEmpty();
		container.setItem(31, Ui.item(ready ? Items.NETHER_STAR : Items.BARRIER, t("admin.check"), ready ? ChatFormatting.GREEN : ChatFormatting.RED, check));
		container.setItem(40, Ui.item(Items.ENDER_PEARL, t("admin.preview"), ChatFormatting.AQUA, t("admin.preview.lore")));
	}

	private static String mark(boolean ok) {
		return ok ? "✔ " : "✘ ";
	}

	private void drawObserver() {
		RData d = data();
		container.setItem(4, Ui.item(Items.ENDER_EYE, t("admin.observer"), ChatFormatting.AQUA,
				d.observer == null ? t("admin.notSet") : d.observer.text(), t("admin.observer.info")));
		container.setItem(20, Ui.item(Items.CONCRETE.lime(), t("admin.observer.set"), ChatFormatting.GREEN, t("admin.observer.setLore")));
		container.setItem(22, Ui.item(Items.ENDER_PEARL, t("admin.observer.tp"), ChatFormatting.AQUA));
		container.setItem(24, Ui.item(Items.CONCRETE.red(), t("admin.observer.clear"), ChatFormatting.RED));
	}

	private void drawSpawns() {
		RData d = data();
		Ctx c = c();
		List<Team> teams = Game.INSTANCE.data.activeTeams();
		for (int i = 0; i < teams.size(); i++) {
			Team tm = teams.get(i);
			container.setItem(1 + i, Ui.decorate(new ItemStack(banner(tm)), teamName(tm), tm.fmt, tm == c.team, List.of(t("admin.spawns.pickTeam"))));
		}
		container.setItem(8, Ui.item(Items.BOOK, t("admin.spawns.help"), ChatFormatting.GRAY,
				t("admin.spawns.help1"), t("admin.spawns.help2"), t("admin.spawns.help3")));
		List<CapPoint> pts = Game.INSTANCE.data.points;
		for (int i = 0; i < pts.size() && i < SECTORS_MAX; i++) {
			List<Pos> l = d.spawnList(c.team.name(), pts.get(i).name, false);
			int n = l == null ? 0 : l.size();
			container.setItem(SECTORS_FIRST + i, Ui.decorate(new ItemStack(Items.PAPER), (i + 1) + ". " + pts.get(i).name,
					n > 0 ? ChatFormatting.GREEN : ChatFormatting.RED, n > 0, List.of(t("admin.spawns.count", n), "", t("admin.spawns.open"))));
		}
		if (pts.isEmpty()) container.setItem(31, Ui.item(Items.BARRIER, t("admin.spawns.noSectors"), ChatFormatting.RED));
	}

	private void drawSpawnList() {
		Ctx c = c();
		List<Pos> l = data().spawnList(c.team.name(), String.valueOf(c.sector), false);
		container.setItem(4, Ui.decorate(new ItemStack(banner(c.team)), teamName(c.team) + " - " + c.sector, c.team.fmt, true, List.of(t("admin.list.help"))));
		if (l != null) {
			for (int i = 0; i < l.size() && i < POINTS_MAX; i++) {
				Pos p = l.get(i);
				container.setItem(POINTS_FIRST + i, Ui.item(Items.COMPASS, t("admin.list.point", i + 1), ChatFormatting.GOLD,
						p.text(), "", t("admin.list.tp"), t("admin.list.delete")));
			}
		}
		container.setItem(47, Ui.item(Items.CONCRETE.lime(), t("admin.list.add"), ChatFormatting.GREEN, t("admin.list.addLore")));
		container.setItem(51, Ui.item(Items.BARRIER, t("admin.list.clear"), ChatFormatting.RED, t("admin.confirm")));
	}

	private void drawClasses() {
		RData d = data();
		for (int i = 0; i < d.classes.size() && i < CLASSES_MAX; i++) {
			ClassDef def = d.classes.get(i);
			ItemStack icon = ItemIO.icon(Deploy.INSTANCE.server, def);
			if (icon.isEmpty()) icon = new ItemStack(Items.PAPER);
			List<String> lore = new ArrayList<>(Ui.contents(Deploy.INSTANCE.server, def, 8));
			lore.add("");
			lore.add(def.teams.isEmpty() ? t("admin.class.allTeams") : String.join(", ", def.teams));
			lore.add(t("admin.classes.open"));
			container.setItem(CLASSES_FIRST + i, Ui.decorate(icon, def.name, ChatFormatting.WHITE, false, lore));
		}
		if (d.classes.isEmpty()) container.setItem(22, Ui.item(Items.BARRIER, t("admin.classes.none"), ChatFormatting.RED));
		container.setItem(47, Ui.item(Items.WRITABLE_BOOK, t("admin.class.newEmpty"), ChatFormatting.GREEN, t("admin.class.newEmptyLore")));
		container.setItem(48, Ui.item(Items.NETHER_STAR, t("admin.class.newInv"), ChatFormatting.GREEN, t("admin.class.newInvLore")));
	}

	private ClassDef current() {
		return data().findClass(c().cls);
	}

	private void drawClass() {
		ClassDef def = current();
		if (def == null) return;
		ItemStack icon = ItemIO.icon(Deploy.INSTANCE.server, def);
		if (icon.isEmpty()) icon = new ItemStack(Items.PAPER);
		container.setItem(4, Ui.decorate(icon, def.name, ChatFormatting.GREEN, true, Ui.contents(Deploy.INSTANCE.server, def, 12)));
		container.setItem(19, Ui.item(Items.WRITABLE_BOOK, t("admin.class.edit"), ChatFormatting.GREEN, t("admin.class.editLore")));
		container.setItem(21, Ui.item(Items.NAME_TAG, t("admin.class.rename"), ChatFormatting.GOLD, t("admin.class.renameLore")));
		container.setItem(23, Ui.item(Items.BOOK, t("admin.class.icon"), ChatFormatting.AQUA, t("admin.class.iconLore"), t("admin.class.iconReset")));
		container.setItem(25, Ui.item(Items.PAPER, t("admin.class.duplicate"), ChatFormatting.YELLOW));
		List<Team> teams = Game.INSTANCE.data.activeTeams();
		for (int i = 0; i < teams.size() && i < 4; i++) {
			Team tm = teams.get(i);
			boolean on = def.teams.contains(tm.name());
			container.setItem(28 + i, Ui.decorate(new ItemStack(banner(tm)), teamName(tm), tm.fmt, on,
					List.of(t(on ? "admin.class.teamOn" : "admin.class.teamOff"), t("admin.class.teamHint"))));
		}
		container.setItem(33, Ui.item(Items.NETHER_STAR, t("admin.class.allTeams"), def.teams.isEmpty() ? ChatFormatting.GREEN : ChatFormatting.YELLOW, t("admin.class.allTeamsLore")));
		container.setItem(38, Ui.item(Items.ENDER_PEARL, t("admin.class.load"), ChatFormatting.AQUA, t("admin.class.loadLore")));
		container.setItem(40, Ui.item(Items.ENDER_EYE, t("admin.class.capture"), ChatFormatting.GREEN, t("admin.class.captureLore"), "", t("admin.confirm")));
		container.setItem(42, Ui.item(Items.BARRIER, t("admin.class.delete"), ChatFormatting.RED, t("admin.confirm")));
	}

	private void drawSettings() {
		container.setItem(20, Ui.item(Items.CLOCK, t("admin.set.deployment"), ChatFormatting.AQUA, t("admin.set.deploymentLore")));
		container.setItem(22, Ui.item(Items.REPEATER, t("admin.set.activation"), ChatFormatting.GOLD, t("admin.set.activationLore")));
		container.setItem(24, Ui.item(Items.BOOK, t("admin.set.data"), ChatFormatting.RED, t("admin.set.dataLore")));
		container.setItem(31, Ui.item(Items.NAME_TAG, t("admin.set.key"), ChatFormatting.GREEN, t("admin.set.key1"), t("admin.set.key2"), t("admin.set.key3")));
	}

	private void drawSetDeploy() {
		RData d = data();
		boolean inst = d.instant();
		container.setItem(19, Ui.item(inst ? Items.CONCRETE.lime() : Items.COMPASS, t("admin.set.mode"), ChatFormatting.AQUA,
				t(inst ? "admin.set.mode.instant" : "admin.set.mode.observer"), t(inst ? "admin.set.mode.instantLore" : "admin.set.mode.observerLore"), "", t("admin.set.toggle")));
		container.setItem(21, value(Items.SPECTRAL_ARROW, t("admin.set.protect"), ChatFormatting.GOLD, d.protectSeconds, t("admin.set.protectLore")));
		container.setItem(23, value(Items.CLOCK, t("admin.set.window"), ChatFormatting.AQUA, d.changeWindowSeconds, t("admin.set.windowLore")));
		container.setItem(25, toggle(d.rememberClass, t("admin.set.remember"), t("admin.set.rememberLore")));
		container.setItem(31, value(Items.REPEATER, t("admin.set.delay"), ChatFormatting.GRAY, d.deploySeconds, t("admin.set.delayLore")));
	}

	private void drawSetActive() {
		RData d = data();
		container.setItem(19, toggle(d.onlyInRound, t("admin.set.onlyRound"), t("admin.set.onlyRoundLore")));
		container.setItem(21, toggle(d.askTeam, t("admin.set.askTeam"), t("admin.set.askTeamLore")));
		container.setItem(23, toggle(d.ignoreInCapture, t("admin.set.ignoreCapture"), t("admin.set.ignoreCaptureLore")));
		container.setItem(25, toggle(d.deployAtRoundStart, t("admin.set.roundStart"), t("admin.set.roundStartLore")));
	}

	private void drawSetData() {
		container.setItem(20, Ui.item(Items.BOOK, t("admin.data.reload"), ChatFormatting.AQUA, t("admin.data.reloadLore")));
		container.setItem(22, Ui.item(Items.OAK_DOOR, t("admin.data.release"), ChatFormatting.YELLOW, t("admin.data.releaseLore")));
		container.setItem(29, Ui.item(Items.BARRIER, t("admin.data.clearSpawns"), ChatFormatting.RED, t("admin.confirm")));
		container.setItem(31, Ui.item(Items.BARRIER, t("admin.data.clearClasses"), ChatFormatting.RED, t("admin.confirm")));
		container.setItem(33, Ui.item(Items.BARRIER, t("admin.data.clearObserver"), ChatFormatting.RED, t("admin.confirm")));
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
		if (page == Page.HUB && slotId == 49) {
			sp.closeContainer();
			return;
		}
		if (page != Page.HUB && slotId == NAV_BACK) {
			go(parent());
			return;
		}
		if (page != Page.HUB && parent() != Page.HUB && slotId == NAV_HOME) {
			go(Page.HUB);
			return;
		}
		boolean shift = input == ContainerInput.QUICK_MOVE;
		switch (page) {
			case HUB -> clickHub(sp, slotId);
			case OBSERVER -> clickObserver(sp, slotId);
			case SPAWNS -> clickSpawns(slotId);
			case SPAWN_LIST -> clickSpawnList(sp, slotId, shift);
			case CLASSES -> clickClasses(sp, slotId);
			case CLASS -> clickClass(sp, slotId, shift);
			case SETTINGS -> clickSettings(slotId);
			case SET_DEPLOY -> clickSetDeploy(slotId, button);
			case SET_ACTIVE -> clickSetActive(slotId);
			case SET_DATA -> clickSetData(sp, slotId, shift);
		}
		if (moved) return;
		refresh();
		broadcastChanges();
	}

	private void clickHub(ServerPlayer sp, int slot) {
		switch (slot) {
			case 10 -> go(Page.OBSERVER);
			case 12 -> go(Page.SPAWNS);
			case 14 -> go(Page.CLASSES);
			case 16 -> go(Page.SETTINGS);
			case 40 -> {
				moved = true;
				DeployMenu.openPreview(sp);
			}
			default -> { }
		}
	}

	private void clickObserver(ServerPlayer sp, int slot) {
		RData d = data();
		String lang = RLang.of(sp);
		switch (slot) {
			case 20 -> {
				d.observer = Pos.of(sp);
				Deploy.INSTANCE.save();
				sp.sendSystemMessage(RLang.comp(lang, "cmd.observerSet", d.observer.text()));
			}
			case 22 -> {
				if (d.observer != null) Deploy.INSTANCE.teleportAdmin(sp, d.observer);
			}
			case 24 -> {
				d.observer = null;
				Deploy.INSTANCE.save();
			}
			default -> { }
		}
	}

	private void clickSpawns(int slot) {
		Ctx c = c();
		List<Team> teams = Game.INSTANCE.data.activeTeams();
		if (slot >= 1 && slot < 1 + teams.size()) {
			c.team = teams.get(slot - 1);
			return;
		}
		int i = slot - SECTORS_FIRST;
		List<CapPoint> pts = Game.INSTANCE.data.points;
		if (i >= 0 && i < pts.size() && i < SECTORS_MAX) {
			c.sector = pts.get(i).name;
			go(Page.SPAWN_LIST);
		}
	}

	private void clickSpawnList(ServerPlayer sp, int slot, boolean shift) {
		Ctx c = c();
		String lang = RLang.of(sp);
		if (slot == 47) {
			List<Pos> l = data().spawnList(c.team.name(), c.sector, true);
			if (l.size() < POINTS_MAX) {
				l.add(Pos.of(sp));
				Deploy.INSTANCE.save();
				sp.sendSystemMessage(RLang.comp(lang, "cmd.spawnAdded", c.team.display(lang), c.sector, l.size()));
			}
			return;
		}
		List<Pos> l = data().spawnList(c.team.name(), c.sector, false);
		if (l == null) return;
		if (slot == 51) {
			if (shift) {
				l.clear();
				Deploy.INSTANCE.save();
			}
			return;
		}
		int i = slot - POINTS_FIRST;
		if (i < 0 || i >= l.size() || i >= POINTS_MAX) return;
		if (shift) {
			l.remove(i);
			Deploy.INSTANCE.save();
		} else {
			Deploy.INSTANCE.teleportAdmin(sp, l.get(i));
		}
	}

	private static String freeName(RData d, String base) {
		int n = d.classes.size() + 1;
		if (base != null && d.findClass(base) == null) return base;
		String name = base == null ? "Class " + n : base + " (2)";
		while (d.findClass(name) != null) name = base == null ? "Class " + (++n) : name + "+";
		return name;
	}

	private void clickClasses(ServerPlayer sp, int slot) {
		RData d = data();
		if (slot == 47 || slot == 48) {
			ClassDef def = new ClassDef(freeName(d, null));
			if (slot == 48) ItemIO.capture(Deploy.INSTANCE.server, sp.getInventory(), def);
			d.classes.add(def);
			Deploy.INSTANCE.save();
			c().cls = def.name;
			go(Page.CLASS);
			return;
		}
		int i = slot - CLASSES_FIRST;
		if (i >= 0 && i < d.classes.size() && i < CLASSES_MAX) {
			c().cls = d.classes.get(i).name;
			go(Page.CLASS);
		}
	}

	private void clickClass(ServerPlayer sp, int slot, boolean shift) {
		RData d = data();
		ClassDef def = current();
		if (def == null) {
			go(Page.CLASSES);
			return;
		}
		String lang = RLang.of(sp);
		switch (slot) {
			case 19 -> {
				moved = true;
				LoadoutEditor.open(sp, def.name);
			}
			case 21 -> {
				moved = true;
				PENDING_RENAME.put(sp.getUUID(), def.name);
				sp.closeContainer();
				sp.sendSystemMessage(RLang.comp(lang, "admin.class.renamePrompt", def.name));
			}
			case 23 -> {
				ItemStack carried = getCarried();
				def.icon = carried.isEmpty() ? null : ItemIO.encode(Deploy.INSTANCE.server, carried);
				Deploy.INSTANCE.save();
			}
			case 25 -> {
				ClassDef copy = def.copy(freeName(d, def.name));
				d.classes.add(d.classes.indexOf(def) + 1, copy);
				Deploy.INSTANCE.save();
				c().cls = copy.name;
				go(Page.CLASS);
			}
			case 33 -> {
				def.teams.clear();
				Deploy.INSTANCE.save();
			}
			case 38 -> {
				ItemIO.apply(Deploy.INSTANCE.server, sp.getInventory(), def);
				sp.sendSystemMessage(RLang.comp(lang, "cmd.classGiven", def.name));
			}
			case 40 -> {
				if (shift) {
					ItemIO.capture(Deploy.INSTANCE.server, sp.getInventory(), def);
					Deploy.INSTANCE.save();
					sp.sendSystemMessage(RLang.comp(lang, "cmd.classSaved", def.name, def.items.size()));
				}
			}
			case 42 -> {
				if (shift) {
					d.classes.remove(def);
					Deploy.INSTANCE.save();
					go(Page.CLASSES);
				}
			}
			default -> {
				List<Team> teams = Game.INSTANCE.data.activeTeams();
				int i = slot - 28;
				if (i >= 0 && i < teams.size() && i < 4) {
					String n = teams.get(i).name();
					if (!def.teams.remove(n)) def.teams.add(n);
					Deploy.INSTANCE.save();
				}
			}
		}
	}

	private void clickSettings(int slot) {
		switch (slot) {
			case 20 -> go(Page.SET_DEPLOY);
			case 22 -> go(Page.SET_ACTIVE);
			case 24 -> go(Page.SET_DATA);
			default -> { }
		}
	}

	private void clickSetDeploy(int slot, int button) {
		RData d = data();
		boolean fwd = button != 1;
		switch (slot) {
			case 19 -> {
				d.respawnMode = d.instant() ? RData.OBSERVER : RData.INSTANT;
				Deploy.INSTANCE.save();
				Deploy.INSTANCE.onModeChanged();
				return;
			}
			case 21 -> d.protectSeconds = cycle(PROTECT, d.protectSeconds, fwd);
			case 23 -> d.changeWindowSeconds = cycle(WINDOWS, d.changeWindowSeconds, fwd);
			case 25 -> d.rememberClass = !d.rememberClass;
			case 31 -> d.deploySeconds = cycle(DELAYS, d.deploySeconds, fwd);
			default -> { return; }
		}
		Deploy.INSTANCE.save();
	}

	private void clickSetActive(int slot) {
		RData d = data();
		switch (slot) {
			case 19 -> d.onlyInRound = !d.onlyInRound;
			case 21 -> d.askTeam = !d.askTeam;
			case 23 -> d.ignoreInCapture = !d.ignoreInCapture;
			case 25 -> d.deployAtRoundStart = !d.deployAtRoundStart;
			default -> { return; }
		}
		Deploy.INSTANCE.save();
	}

	private void clickSetData(ServerPlayer sp, int slot, boolean shift) {
		RData d = data();
		String lang = RLang.of(sp);
		switch (slot) {
			case 20 -> {
				Deploy.INSTANCE.reload();
				sp.sendSystemMessage(RLang.comp(lang, "cmd.reloaded", Deploy.INSTANCE.data.classes.size()));
			}
			case 22 -> sp.sendSystemMessage(RLang.comp(lang, "cmd.releasedAll", Deploy.INSTANCE.releaseAll()));
			case 29 -> {
				if (shift) {
					d.spawns.clear();
					Deploy.INSTANCE.save();
				}
			}
			case 31 -> {
				if (shift) {
					d.classes.clear();
					d.lastClass.clear();
					Deploy.INSTANCE.save();
				}
			}
			case 33 -> {
				if (shift) {
					d.observer = null;
					Deploy.INSTANCE.save();
				}
			}
			default -> { }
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
