package dev.frontline;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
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
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.ItemLike;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Chest-GUI (works for vanilla clients).
 * Operators get a hub with sub-pages (round, points, teams, settings); everybody else only gets a small
 * menu for choosing their own team. Permissions are re-checked on every click.
 */
public final class FrontlineMenu extends ChestMenu {
	private enum Page { HUB, ROUND, SETTINGS, POINTS, POINT_EDIT, SIDES, TEAMS, PLAYER }

	private static final String PRESET = "default";
	private static final int POINTS_FIRST = 9;
	private static final int POINT_MAX = 27;
	private static final int PLAYERS_PER_PAGE = 36;

	private final ServerPlayer viewer;
	private final Container container;
	private Page page;
	private int editing = -1;
	private int teamPage = 0;

	private FrontlineMenu(int id, Inventory inv, Container container, ServerPlayer viewer, Page page, int editing) {
		super(page == Page.PLAYER ? MenuType.GENERIC_9x3 : MenuType.GENERIC_9x6, id, inv, container, page == Page.PLAYER ? 3 : 6);
		this.container = container;
		this.viewer = viewer;
		this.page = page;
		this.editing = editing;
		refresh();
	}

	// ------------------------------------------------------------------ opening

	public static boolean canUse(ServerPlayer p) {
		return Commands.hasPermission(Commands.LEVEL_GAMEMASTERS).test(p.createCommandSourceStack());
	}

	/** Operators: full hub. Everybody else: the small team menu. */
	public static void open(ServerPlayer p) {
		if (canUse(p)) show(p, Page.HUB, -1);
		else show(p, Page.PLAYER, -1);
	}

	public static void openEditing(ServerPlayer p, int editing) {
		if (canUse(p)) show(p, Page.POINT_EDIT, editing);
		else show(p, Page.PLAYER, -1);
	}

	private static void show(ServerPlayer p, Page page, int editing) {
		String lang = Lang.of(p);
		int size = page == Page.PLAYER ? 27 : 54;
		p.openMenu(new SimpleMenuProvider(
				(id, inv, player) -> new FrontlineMenu(id, inv, new SimpleContainer(size), p, page, editing),
				Lang.comp(lang, page == Page.PLAYER ? "menu.titlePlayer" : "menu.title")));
	}

	// ------------------------------------------------------------------ item helpers

	private static ItemStack item(ItemLike it, String name, ChatFormatting color, String... lore) {
		ItemStack s = new ItemStack(it);
		s.set(DataComponents.CUSTOM_NAME, Component.literal(name).setStyle(Style.EMPTY.withItalic(false).withColor(color)));
		if (lore.length > 0) {
			List<Component> l = new ArrayList<>();
			for (String line : lore) l.add(Component.literal(line).setStyle(Style.EMPTY.withItalic(false).withColor(ChatFormatting.GRAY)));
			s.set(DataComponents.LORE, new ItemLore(l));
		}
		return s;
	}

	private static ItemStack filler() {
		return item(Items.STAINED_GLASS_PANE.gray(), " ", ChatFormatting.DARK_GRAY);
	}

	private static String fmt(double v) {
		return (v == Math.floor(v) ? String.valueOf((int) v) : String.valueOf(v)) + "X";
	}

	/** steps through lo/2 .. hi/2 in 0.5 increments (lo and hi in half-steps), wrapping around */
	private static double cycle(double v, boolean forward, int lo, int hi) {
		int i = Math.min(hi, Math.max(lo, (int) Math.round(v * 2))) + (forward ? 1 : -1);
		if (i > hi) i = lo;
		if (i < lo) i = hi;
		return i / 2.0;
	}

	private static final int[] OUTLINE_STEPS = {0, 1, 2, 3, 4, 5, 8, 10, 16, 32};

	private static final int[] TIME_LIMITS = {0, 5, 10, 15, 20, 30, 45, 60, 90};

	private static final double[] DECAY_VALUES = {0.25, 0.5, 1, 1.5, 2, 2.5};

	private static double cycleDecay(double v, boolean forward) {
		int best = 0;
		for (int i = 0; i < DECAY_VALUES.length; i++) {
			if (Math.abs(DECAY_VALUES[i] - v) < Math.abs(DECAY_VALUES[best] - v)) best = i;
		}
		int n = DECAY_VALUES.length;
		return DECAY_VALUES[(best + (forward ? 1 : n - 1)) % n];
	}

	private static String coords(int[] p, String lang) {
		return p == null ? Lang.str(lang, "item.notSet") : p[0] + " " + p[1] + " " + p[2];
	}

	private static ItemLike banner(Team t) {
		if (t == Team.RED) return Items.BANNER.red();
		if (t == Team.BLUE) return Items.BANNER.blue();
		if (t == Team.YELLOW) return Items.BANNER.yellow();
		if (t == Team.GREEN) return Items.BANNER.green();
		return Items.BANNER.white();
	}

	private static ChatFormatting color(Team t) {
		return t == null ? ChatFormatting.WHITE : t.fmt;
	}

	private static String teamName(String lang, Team t) {
		return t == null ? Lang.str(lang, "team.none") : Lang.str(lang, t.key);
	}

	private static String stateText(String lang) {
		return Lang.str(lang, switch (Game.INSTANCE.phase) {
			case STOPPED -> "menu.state.stopped";
			case RUNNING -> "menu.state.running";
			case PAUSED -> "menu.state.paused";
		});
	}

	private static void back(ContainerSetter c, String lang, int slot) {
		c.set(slot, item(Items.OAK_DOOR, Lang.str(lang, "item.back"), ChatFormatting.YELLOW));
	}

	private interface ContainerSetter {
		void set(int slot, ItemStack s);
	}

	// ------------------------------------------------------------------ rendering

	private void refresh() {
		String lang = Lang.of(viewer);
		for (int i = 0; i < container.getContainerSize(); i++) container.setItem(i, filler());
		ContainerSetter c = container::setItem;
		switch (page) {
			case HUB -> renderHub(c, lang);
			case ROUND -> renderRound(c, lang);
			case SETTINGS -> renderSettings(c, lang);
			case POINTS -> renderPoints(c, lang);
			case POINT_EDIT -> renderPointEdit(c, lang);
			case SIDES -> renderSides(c, lang);
			case TEAMS -> renderTeams(c, lang);
			case PLAYER -> renderPlayer(c, lang);
		}
	}

	private void renderHub(ContainerSetter c, String lang) {
		Team mine = Game.INSTANCE.teamOf(viewer);
		c.set(4, item(Items.NETHER_STAR, Lang.str(lang, "menu.title"), ChatFormatting.GOLD,
				stateText(lang), Lang.str(lang, "menu.yourTeam", teamName(lang, mine))));
		boolean bt = Game.INSTANCE.data.breakthrough();
		c.set(13, item(Items.LEVER, Lang.str(lang, "menu.mode", Lang.str(lang, bt ? "mode.breakthrough" : "mode.frontline")),
				ChatFormatting.GOLD, Lang.str(lang, bt ? "mode.breakthrough.lore" : "mode.frontline.lore"), Lang.str(lang, "mode.switch")));
		c.set(19, item(Items.CLOCK, Lang.str(lang, "menu.hub.round"), ChatFormatting.GREEN, Lang.str(lang, "menu.hub.round.lore")));
		c.set(21, item(Items.BEACON, Lang.str(lang, "menu.hub.points"), ChatFormatting.GOLD, Lang.str(lang, "menu.hub.points.lore")));
		c.set(23, item(banner(null), Lang.str(lang, "menu.hub.teams"), ChatFormatting.AQUA, Lang.str(lang, "menu.hub.teams.lore")));
		c.set(25, item(Items.COMPARATOR, Lang.str(lang, "menu.hub.settings"), ChatFormatting.LIGHT_PURPLE, Lang.str(lang, "menu.hub.settings.lore")));
		List<Team> teams = Game.INSTANCE.data.activeTeams();
		for (int i = 0; i < teams.size(); i++) {
			Team t = teams.get(i);
			c.set(37 + i, item(banner(t), Lang.str(lang, t.joinKey()), t.fmt));
		}
		c.set(43, item(banner(null), Lang.str(lang, "item.leave"), ChatFormatting.WHITE));
	}

	private void renderRound(ContainerSetter c, String lang) {
		Game g = Game.INSTANCE;
		c.set(4, item(Items.CLOCK, Lang.str(lang, "menu.hub.round"), ChatFormatting.GREEN, stateText(lang)));
		c.set(20, item(Items.CONCRETE.lime(), Lang.str(lang, "item.start"), ChatFormatting.GREEN));
		c.set(22, item(Items.CONCRETE.yellow(), Lang.str(lang, g.phase == Game.Phase.PAUSED ? "item.resume" : "item.pause"), ChatFormatting.YELLOW));
		c.set(24, item(Items.CONCRETE.red(), Lang.str(lang, "item.stop"), ChatFormatting.RED));
		back(c, lang, 49);
	}

	private void renderSettings(ContainerSetter c, String lang) {
		Data d = Game.INSTANCE.data;
		c.set(4, item(Items.COMPARATOR, Lang.str(lang, "menu.hub.settings"), ChatFormatting.LIGHT_PURPLE));
		c.set(10, item(Items.STAINED_GLASS_PANE.red(), "-10", ChatFormatting.RED));
		c.set(11, item(Items.CLOCK, Lang.str(lang, "item.capTime", d.captureSeconds), ChatFormatting.WHITE));
		c.set(12, item(Items.STAINED_GLASS_PANE.lime(), "+10", ChatFormatting.GREEN));
		c.set(14, item(Items.STAINED_GLASS_PANE.red(), "-10", ChatFormatting.RED));
		c.set(15, item(Items.CLOCK, Lang.str(lang, "item.holdTime", d.holdSeconds), ChatFormatting.WHITE));
		c.set(16, item(Items.STAINED_GLASS_PANE.lime(), "+10", ChatFormatting.GREEN));
		String l1 = Lang.str(lang, "item.cycle.lore1"), l2 = Lang.str(lang, "item.cycle.lore2");
		c.set(29, item(Items.REPEATER, Lang.str(lang, "item.capDecay", fmt(d.captureDecay)), ChatFormatting.WHITE, Lang.str(lang, "item.capDecay.lore"), l1, l2));
		c.set(31, item(Items.COMPARATOR, Lang.str(lang, "item.holdDecay", fmt(d.holdDecay)), ChatFormatting.WHITE, Lang.str(lang, "item.holdDecay.lore"), l1, l2));
		c.set(33, item(Items.SUGAR, Lang.str(lang, "item.rollbackAccel", fmt(d.rollbackAccel)), ChatFormatting.AQUA, Lang.str(lang, "item.rollbackAccel.lore"), l1, l2));
		c.set(20, item(Items.LADDER, Lang.str(lang, "item.outlineLevels", d.outlineLevels), ChatFormatting.AQUA,
				Lang.str(lang, "item.outlineLevels.lore"), Lang.str(lang, "item.cycle.lore1"), Lang.str(lang, "item.cycle.lore2")));
		c.set(24, item(Items.STICK, Lang.str(lang, "item.outlineStep", Cmds.stepText(lang, d.outlineStep)), ChatFormatting.AQUA,
				Lang.str(lang, "item.outlineStep.lore"), Lang.str(lang, "item.cycle.lore1"), Lang.str(lang, "item.cycle.lore2")));
		if (d.breakthrough()) {
			c.set(22, item(Items.CLOCK, Lang.str(lang, "item.timeLimit", Cmds.timeText(lang, d.breakthroughMinutes)), ChatFormatting.AQUA,
					Lang.str(lang, "item.timeLimit.lore"), l1, l2));
		} else {
			c.set(22, item(banner(null), Lang.str(lang, "item.teamCount", d.teamCount), ChatFormatting.AQUA,
					Lang.str(lang, "item.teamCount.lore"), l1, l2));
		}
		c.set(38, item(Items.WRITABLE_BOOK, Lang.str(lang, "item.savePreset", PRESET), ChatFormatting.GOLD));
		c.set(42, item(Items.BOOK, Lang.str(lang, "item.loadPreset", PRESET), ChatFormatting.GOLD));
		back(c, lang, 49);
	}

	private void renderPoints(ContainerSetter c, String lang) {
		Data d = Game.INSTANCE.data;
		c.set(4, item(Items.BEACON, Lang.str(lang, "menu.hub.points"), ChatFormatting.GOLD));
		int center = d.centerIndex();
		for (int i = 0; i < d.points.size() && i < POINT_MAX; i++) {
			CapPoint p = d.points.get(i);
			String title = (i + 1) + ". " + p.name + (i == center ? " " + Lang.str(lang, "cmd.list.center") : "")
					+ (p.complete() ? "" : " " + Lang.str(lang, "cmd.list.incomplete"));
			c.set(POINTS_FIRST + i, item(i == center ? Items.BEACON : Items.CONCRETE.white(), title,
					i == center ? ChatFormatting.GOLD : ChatFormatting.WHITE,
					Lang.str(lang, "item.point.lore1"), Lang.str(lang, "item.point.lore2"), Lang.str(lang, "item.point.lore3")));
		}
		back(c, lang, 49);
		if (d.breakthrough()) {
			c.set(48, item(banner(d.attackerTeam()), Lang.str(lang, "menu.attacker", Lang.str(lang, d.attackerTeam().key)),
					d.attackerTeam().fmt, Lang.str(lang, "menu.attacker.lore")));
		} else {
			c.set(48, item(Items.COMPASS, Lang.str(lang, "menu.sides"), ChatFormatting.AQUA, Lang.str(lang, "menu.sides.lore")));
		}
		c.set(50, item(Items.NETHER_STAR, Lang.str(lang, "item.createPoint"), ChatFormatting.GOLD));
	}

	private void renderPointEdit(ContainerSetter c, String lang) {
		Data d = Game.INSTANCE.data;
		if (editing < 0 || editing >= d.points.size()) {
			page = Page.POINTS;
			renderPoints(c, lang);
			return;
		}
		CapPoint p = d.points.get(editing);
		c.set(4, item(Items.BEACON, Lang.str(lang, "item.pointInfo", p.name, editing + 1, d.points.size()), ChatFormatting.GOLD,
				editing == d.centerIndex() ? Lang.str(lang, "cmd.list.center") : "-"));
		if (p.polygon()) {
			int n = p.verts == null ? 0 : p.verts.size();
			c.set(10, item(Items.DYE.lime(), Lang.str(lang, "item.addVertex"), ChatFormatting.GREEN, Lang.str(lang, "item.addVertex.lore", n)));
			c.set(11, item(Items.DYE.red(), Lang.str(lang, "item.removeVertex"), ChatFormatting.RED));
			c.set(12, item(Items.TNT, Lang.str(lang, "item.clearVertices"), ChatFormatting.RED));
			String range = p.complete() ? (int) p.minY() + " .. " + ((int) p.maxY() - 1) : "-";
			c.set(19, item(Items.DYE.orange(), Lang.str(lang, "item.setBottom"), ChatFormatting.GOLD, Lang.str(lang, "item.heightRange", range)));
			c.set(20, item(Items.DYE.magenta(), Lang.str(lang, "item.setTop"), ChatFormatting.GOLD, Lang.str(lang, "item.heightRange", range)));
		} else {
			c.set(10, item(Items.DYE.lime(), Lang.str(lang, "item.setPos1"), ChatFormatting.GREEN, coords(p.p1, lang)));
			c.set(12, item(Items.DYE.cyan(), Lang.str(lang, "item.setPos2"), ChatFormatting.AQUA, coords(p.p2, lang)));
		}
		c.set(32, item(Items.PAINTING, Lang.str(lang, "item.shape", Lang.str(lang, p.polygon() ? "shape.polygon" : "shape.box")),
				ChatFormatting.AQUA, Lang.str(lang, "item.shape.lore")));
		c.set(14, item(Items.NETHER_STAR, Lang.str(lang, "item.setCenter"), ChatFormatting.GOLD));
		c.set(16, item(Items.BARRIER, Lang.str(lang, "item.delete"), ChatFormatting.RED));
		c.set(22, item(Items.NAME_TAG, Lang.str(lang, "item.rename"), ChatFormatting.YELLOW, p.name));
		c.set(28, item(Items.ARROW, Lang.str(lang, "item.moveEarlier"), ChatFormatting.WHITE));
		c.set(30, item(Items.SPECTRAL_ARROW, Lang.str(lang, "item.moveLater"), ChatFormatting.WHITE));
		back(c, lang, 49);
	}

	private static int sideRow(int teamIndex) {
		return (2 + teamIndex) * 9;
	}

	/** Which teams are responsible for the start / the end of the line of points. */
	private void renderSides(ContainerSetter c, String lang) {
		Data d = Game.INSTANCE.data;
		c.set(4, item(Items.COMPASS, Lang.str(lang, "menu.sides"), ChatFormatting.AQUA, Lang.str(lang, "menu.sides.lore")));
		c.set(11, item(Items.CONCRETE.lime(), Lang.str(lang, "side.start"), ChatFormatting.GREEN, Lang.str(lang, "side.start.lore")));
		c.set(15, item(Items.CONCRETE.red(), Lang.str(lang, "side.end"), ChatFormatting.RED, Lang.str(lang, "side.end.lore")));
		List<Team> teams = d.activeTeams();
		for (int i = 0; i < teams.size(); i++) {
			Team t = teams.get(i);
			ItemStack s = item(banner(t), Lang.str(lang, t.key), t.fmt, Lang.str(lang, "side.move"));
			c.set(sideRow(i) + (d.atStart(t) ? 2 : 6), s);
		}
		c.set(45, item(Items.ENDER_PEARL, Lang.str(lang, "item.swap"), ChatFormatting.AQUA));
		back(c, lang, 49);
	}

	private void clickSides(ServerPlayer sp, int slot, String lang) {
		Game g = Game.INSTANCE;
		Data d = g.data;
		if (slot == 49) {
			page = Page.POINTS;
			return;
		}
		if (slot == 45) {
			g.swapSides();
			return;
		}
		List<Team> teams = d.activeTeams();
		for (int i = 0; i < teams.size(); i++) {
			if (slot == sideRow(i) + 2 || slot == sideRow(i) + 6) {
				d.setStart(teams.get(i), !d.atStart(teams.get(i)));
				g.save();
				return;
			}
		}
	}

	private List<ServerPlayer> sortedPlayers() {
		List<ServerPlayer> l = new ArrayList<>(Game.INSTANCE.server.getPlayerList().getPlayers());
		l.sort(Comparator.comparing(p -> p.getGameProfile().name().toLowerCase()));
		return l;
	}

	private void renderTeams(ContainerSetter c, String lang) {
		Game g = Game.INSTANCE;
		List<ServerPlayer> players = sortedPlayers();
		int maxPage = Math.max(0, (players.size() - 1) / PLAYERS_PER_PAGE);
		teamPage = Math.min(teamPage, maxPage);
		for (int i = 0; i < PLAYERS_PER_PAGE; i++) {
			int idx = teamPage * PLAYERS_PER_PAGE + i;
			if (idx >= players.size()) break;
			ServerPlayer p = players.get(idx);
			Team t = g.teamOf(p);
			c.set(i, item(banner(t), p.getGameProfile().name(), color(t), Lang.str(lang, "menu.team", teamName(lang, t)),
					Lang.str(lang, "menu.players.lore1"), Lang.str(lang, "menu.players.lore2"), Lang.str(lang, "menu.players.lore3")));
		}
		if (teamPage > 0) c.set(45, item(Items.ARROW, Lang.str(lang, "item.page.prev"), ChatFormatting.YELLOW));
		if (teamPage < maxPage) c.set(53, item(Items.ARROW, Lang.str(lang, "item.page.next"), ChatFormatting.YELLOW));
		List<String> lines = new ArrayList<>();
		for (Team t : g.data.activeTeams()) lines.add(Lang.str(lang, "menu.countLine", teamName(lang, t), g.count(t)));
		lines.add(Lang.str(lang, "menu.countLine", teamName(lang, null), g.count(null)));
		c.set(46, item(Items.PAPER, Lang.str(lang, "menu.countsTitle"), ChatFormatting.WHITE, lines.toArray(new String[0])));
		c.set(47, item(Items.ENDER_EYE, Lang.str(lang, "item.auto"), ChatFormatting.LIGHT_PURPLE));
		c.set(48, item(Items.BARRIER, Lang.str(lang, "item.clearTeams"), ChatFormatting.RED));
		back(c, lang, 49);
	}

	/** Slots of the team buttons in the small player menu (3 rows) for the given number of teams. */
	private static int[] playerSlots(int n) {
		return switch (n) {
			case 2 -> new int[]{11, 15};
			case 3 -> new int[]{11, 13, 15};
			default -> new int[]{10, 12, 14, 16};
		};
	}

	private void renderPlayer(ContainerSetter c, String lang) {
		Game g = Game.INSTANCE;
		Team mine = g.teamOf(viewer);
		c.set(4, item(Items.NETHER_STAR, Lang.str(lang, "menu.titlePlayer"), ChatFormatting.GOLD,
				Lang.str(lang, "menu.yourTeam", teamName(lang, mine)), stateText(lang)));
		List<Team> teams = g.data.activeTeams();
		int[] slots = playerSlots(teams.size());
		for (int i = 0; i < teams.size(); i++) {
			Team t = teams.get(i);
			c.set(slots[i], item(banner(t), Lang.str(lang, t.joinKey()), t.fmt, Lang.str(lang, "menu.playersCount", g.count(t))));
		}
		c.set(22, item(banner(null), Lang.str(lang, "item.leave"), ChatFormatting.WHITE));
	}

	// ------------------------------------------------------------------ interaction

	private void join(ServerPlayer p, Team t) {
		Game.INSTANCE.setTeam(p, t);
		String lang = Lang.of(p);
		p.sendSystemMessage(t == null ? Lang.comp(lang, "cmd.left") : Lang.comp(lang, "cmd.joined", t.display(lang)));
	}

	@Override
	public void clicked(int slotId, int button, ContainerInput input, Player player) {
		if (!(player instanceof ServerPlayer sp)) return;
		if (slotId < 0 || slotId >= container.getContainerSize()) return;
		String lang = Lang.of(sp);

		if (page == Page.PLAYER) {
			List<Team> teams = Game.INSTANCE.data.activeTeams();
			int[] slots = playerSlots(teams.size());
			if (slotId == 22) join(sp, null);
			else for (int i = 0; i < slots.length; i++) if (slots[i] == slotId) join(sp, teams.get(i));
			refresh();
			broadcastChanges();
			return;
		}

		if (!canUse(sp)) { // permission was taken away while the menu was open
			sp.sendSystemMessage(Lang.comp(lang, "cmd.noPermission"));
			open(sp);
			return;
		}

		switch (page) {
			case HUB -> clickHub(sp, slotId);
			case ROUND -> clickRound(sp, slotId, lang);
			case SETTINGS -> clickSettings(sp, slotId, button, lang);
			case POINTS -> clickPoints(sp, slotId, button, input, lang);
			case POINT_EDIT -> clickPointEdit(sp, slotId, lang);
			case SIDES -> clickSides(sp, slotId, lang);
			case TEAMS -> clickTeams(sp, slotId, button, input);
			default -> { }
		}
		refresh();
		broadcastChanges();
	}

	private static Game g0() {
		return Game.INSTANCE;
	}

	private void clickHub(ServerPlayer sp, int slot) {
		switch (slot) {
			case 13 -> g0().setMode(!g0().data.breakthrough());
			case 19 -> page = Page.ROUND;
			case 21 -> page = Page.POINTS;
			case 23 -> { page = Page.TEAMS; teamPage = 0; }
			case 25 -> page = Page.SETTINGS;
			case 43 -> join(sp, null);
			default -> {
				List<Team> teams = Game.INSTANCE.data.activeTeams();
				int i = slot - 37;
				if (i >= 0 && i < teams.size()) join(sp, teams.get(i));
			}
		}
	}

	private void clickRound(ServerPlayer sp, int slot, String lang) {
		Game g = Game.INSTANCE;
		switch (slot) {
			case 20 -> {
				String[] err = g.start();
				if (err != null) sp.sendSystemMessage(Lang.comp(lang, err[0], err[1]));
			}
			case 22 -> {
				if (g.phase == Game.Phase.PAUSED) g.resume();
				else g.pause();
			}
			case 24 -> g.stop();
			case 49 -> page = Page.HUB;
			default -> { }
		}
	}

	private void clickSettings(ServerPlayer sp, int slot, int button, String lang) {
		Game g = Game.INSTANCE;
		Data d = g.data;
		switch (slot) {
			case 10 -> d.captureSeconds = Math.max(1, d.captureSeconds - 10);
			case 12 -> d.captureSeconds = Math.min(3600, d.captureSeconds + 10);
			case 14 -> d.holdSeconds = Math.max(1, d.holdSeconds - 10);
			case 16 -> d.holdSeconds = Math.min(3600, d.holdSeconds + 10);
			case 29 -> d.captureDecay = cycleDecay(d.captureDecay, button != 1);
			case 31 -> d.holdDecay = cycleDecay(d.holdDecay, button != 1);
			case 33 -> d.rollbackAccel = cycle(d.rollbackAccel, button != 1, 2, 10);
			case 20 -> {
				int n = d.outlineLevels + (button == 1 ? -1 : 1);
				d.outlineLevels = n > 8 ? 1 : (n < 1 ? 8 : n);
			}
			case 24 -> {
				int best = 0;
				for (int i = 0; i < OUTLINE_STEPS.length; i++) {
					if (Math.abs(OUTLINE_STEPS[i] - d.outlineStep) < Math.abs(OUTLINE_STEPS[best] - d.outlineStep)) best = i;
				}
				int n = OUTLINE_STEPS.length;
				d.outlineStep = OUTLINE_STEPS[(best + (button == 1 ? n - 1 : 1)) % n];
			}
			case 22 -> {
				if (d.breakthrough()) {
					int cur = d.breakthroughMinutes;
					int best = 0;
					for (int i = 0; i < TIME_LIMITS.length; i++) {
						if (Math.abs(TIME_LIMITS[i] - cur) < Math.abs(TIME_LIMITS[best] - cur)) best = i;
					}
					int n = TIME_LIMITS.length;
					g.setTimeLimit(TIME_LIMITS[(best + (button == 1 ? n - 1 : 1)) % n]);
				} else {
					int n = d.teamCount + (button == 1 ? -1 : 1);
					g.setTeamCount(n > 4 ? 2 : (n < 2 ? 4 : n));
				}
			}
			case 38 -> {
				Storage.savePreset(d, PRESET);
				sp.sendSystemMessage(Lang.comp(lang, "cmd.preset.saved", PRESET));
			}
			case 42 -> {
				if (Cmds.loadPreset(PRESET)) sp.sendSystemMessage(Lang.comp(lang, "cmd.preset.loaded", PRESET));
				else sp.sendSystemMessage(Lang.comp(lang, "cmd.preset.missing", PRESET));
			}
			case 49 -> page = Page.HUB;
			default -> { }
		}
		g.save();
	}

	private void clickPoints(ServerPlayer sp, int slot, int button, ContainerInput input, String lang) {
		Game g = Game.INSTANCE;
		Data d = g.data;
		if (slot == 49) {
			page = Page.HUB;
			return;
		}
		if (slot == 48) {
			if (d.breakthrough()) g.setAttacker(d.defenderTeam()); // swap attackers and defenders
			else page = Page.SIDES;
			return;
		}
		if (slot == 50) {
			if (d.points.size() < POINT_MAX) {
				int n = d.points.size() + 1;
				String name;
				do name = Lang.str(lang, "point.defaultName") + " " + n++; while (d.find(name) != null);
				d.points.add(new CapPoint(name));
				if (d.center == null) d.center = name;
				g.save();
				editing = d.points.size() - 1;
				page = Page.POINT_EDIT;
			}
			return;
		}
		int idx = slot - POINTS_FIRST;
		if (idx < 0 || idx >= d.points.size()) return;
		if (button == 1 && input == ContainerInput.QUICK_MOVE) g.movePoint(idx, 1);   // shift + right click: later
		else if (button == 1) g.movePoint(idx, -1);                                   // right click: earlier
		else { editing = idx; page = Page.POINT_EDIT; }                               // left click: settings
	}

	/** Corner editing of a polygon point. @return true if the slot was one of its buttons */
	private boolean clickPolygonTools(ServerPlayer sp, CapPoint p, int slot, String lang) {
		Game g = Game.INSTANCE;
		int x = sp.blockPosition().getX(), y = sp.blockPosition().getY(), z = sp.blockPosition().getZ();
		switch (slot) {
			case 10 -> {
				g.stop();
				p.addVertex(x, y, z, sp.level().dimension().toString());
				sp.sendSystemMessage(Lang.comp(lang, "cmd.vertex.added", p.name, p.verts.size(), x + " " + y + " " + z));
			}
			case 11 -> {
				g.stop();
				if (p.removeVertex(-1)) sp.sendSystemMessage(Lang.comp(lang, "cmd.vertex.removed", p.name, (p.verts == null ? 0 : p.verts.size()) + 1));
			}
			case 12 -> {
				g.stop();
				p.clearVertices();
				sp.sendSystemMessage(Lang.comp(lang, "cmd.vertex.cleared", p.name));
			}
			case 19 -> {
				p.yMin = y;
				if (p.yMax == null) p.yMax = (int) p.maxY() - 1;
			}
			case 20 -> {
				p.yMax = y;
				if (p.yMin == null) p.yMin = (int) p.minY();
			}
			default -> {
				return false;
			}
		}
		g.save();
		return true;
	}

	private void clickPointEdit(ServerPlayer sp, int slot, String lang) {
		Game g = Game.INSTANCE;
		Data d = g.data;
		if (editing < 0 || editing >= d.points.size()) {
			page = Page.POINTS;
			return;
		}
		CapPoint p = d.points.get(editing);
		if (p.polygon() && clickPolygonTools(sp, p, slot, lang)) return;
		switch (slot) {
			case 32 -> {
				g.stop();
				p.setShape(!p.polygon());
				g.save();
			}
			case 10, 12 -> {
				int[] v = new int[]{sp.blockPosition().getX(), sp.blockPosition().getY(), sp.blockPosition().getZ()};
				if (slot == 10) p.p1 = v;
				else p.p2 = v;
				p.dim = sp.level().dimension().toString();
				g.save();
				sp.sendSystemMessage(Lang.comp(lang, "cmd.edge", p.name, slot == 10 ? 1 : 2, v[0] + " " + v[1] + " " + v[2]));
			}
			case 14 -> {
				d.center = p.name;
				g.save();
			}
			case 16 -> {
				g.stop();
				d.points.remove(p);
				if (d.center != null && d.center.equalsIgnoreCase(p.name)) d.center = null;
				g.save();
				sp.sendSystemMessage(Lang.comp(lang, "cmd.removed", p.name));
				editing = -1;
				page = Page.POINTS;
			}
			case 22 -> {
				g.pendingRename.put(sp.getUUID(), p.name);
				sp.sendSystemMessage(Lang.comp(lang, "item.renamePrompt", p.name));
				sp.closeContainer();
			}
			case 28 -> {
				g.movePoint(editing, -1);
				editing = d.points.indexOf(p);
			}
			case 30 -> {
				g.movePoint(editing, 1);
				editing = d.points.indexOf(p);
			}
			case 49 -> page = Page.POINTS;
			default -> { }
		}
	}

	/** none -> Red -> Blue -> ... -> none (forward) or the reverse way. */
	private static Team cycleTeam(Team cur, boolean forward) {
		List<Team> teams = Game.INSTANCE.data.activeTeams();
		int n = teams.size() + 1;                       // index 0 is "no team"
		int i = cur == null ? 0 : teams.indexOf(cur) + 1;
		i = (i + (forward ? 1 : n - 1)) % n;
		return i == 0 ? null : teams.get(i - 1);
	}

	private void clickTeams(ServerPlayer sp, int slot, int button, ContainerInput input) {
		Game g = Game.INSTANCE;
		String lang = Lang.of(sp);
		if (slot < PLAYERS_PER_PAGE) {
			List<ServerPlayer> players = sortedPlayers();
			int idx = teamPage * PLAYERS_PER_PAGE + slot;
			if (idx >= players.size()) return;
			ServerPlayer target = players.get(idx);
			Team t;
			if (input == ContainerInput.QUICK_MOVE) t = null;                    // shift + click: no team
			else t = cycleTeam(g.teamOf(target), button != 1);                   // left: next team, right: previous
			if (target == sp) join(sp, t);
			else {
				g.setTeam(target, t);
				String tl = Lang.of(target);
				target.sendSystemMessage(t == null ? Lang.comp(tl, "cmd.left") : Lang.comp(tl, "cmd.joined", t.display(tl)));
			}
			return;
		}
		switch (slot) {
			case 45 -> teamPage = Math.max(0, teamPage - 1);
			case 53 -> teamPage++;
			case 47 -> {
				int n = g.autoBalance();
				sp.sendSystemMessage(Lang.comp(lang, "cmd.teamAuto", n));
			}
			case 48 -> {
				g.clearTeams();
				sp.sendSystemMessage(Lang.comp(lang, "cmd.teamsCleared"));
			}
			case 49 -> page = Page.HUB;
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
