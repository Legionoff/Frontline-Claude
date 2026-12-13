package dev.frontline.respawn;

import dev.frontline.CapPoint;
import dev.frontline.Game;
import dev.frontline.Team;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * The deploy flow: a dead player is moved to the observation point, sees the battlefield and picks a class;
 * the DEPLOY button then teleports him to a spawn point of his team (chosen by the active Frontline sector)
 * and hands out the class.
 */
public final class Deploy {
	public static final Deploy INSTANCE = new Deploy();

	/** hotbar slots of the two items that stand in for the menu while the player looks at the map */
	private static final int SLOT_CLASS = 3;
	private static final int SLOT_SPAWN = 5;

	public MinecraftServer server;
	public RData data = new RData();

	private final Map<UUID, State> states = new HashMap<>();
	/** players who are taking part in the current round (spawned / put on the deploy screen) */
	private final Map<UUID, Live> live = new HashMap<>();
	private final java.util.Set<UUID> askedTeam = new java.util.HashSet<>();
	private final Random random = new Random();
	private Game.Phase lastPhase = Game.Phase.STOPPED;

	static final class Live {
		int spawnTick;
		/** class that is equipped right now (null = none yet) */
		String active;
	}

	static final class State {
		int since;
		int openAt;
		boolean menuShown;
		String selected;
	}

	private Deploy() {}

	// ------------------------------------------------------------------ lifecycle

	public void onStart(MinecraftServer s) {
		server = s;
		data = RStorage.load(s);
		states.clear();
		live.clear();
		askedTeam.clear();
		lastPhase = Game.INSTANCE.phase;
		Game.INSTANCE.ignoredPlayers = p -> data.ignoreInCapture && states.containsKey(p.getUUID());
	}

	public void onStop() {
		if (server != null) RStorage.save(server, data);
		Game.INSTANCE.ignoredPlayers = p -> false;
		states.clear();
	}

	public void save() {
		if (server != null) RStorage.save(server, data);
	}

	public void reload() {
		for (ServerPlayer p : new ArrayList<>(server.getPlayerList().getPlayers())) {
			if (states.containsKey(p.getUUID())) release(p);
		}
		data = RStorage.load(server);
	}

	/** Takes everybody off the deploy screen. @return how many players were released */
	public int releaseAll() {
		int n = 0;
		for (ServerPlayer p : new ArrayList<>(server.getPlayerList().getPlayers())) {
			if (states.containsKey(p.getUUID())) {
				release(p);
				n++;
			}
		}
		return n;
	}

	public boolean isDeploying(ServerPlayer p) {
		return states.containsKey(p.getUUID());
	}

	public String selectedOf(ServerPlayer p) {
		State st = states.get(p.getUUID());
		return st == null ? null : st.selected;
	}

	public void select(ServerPlayer p, String className) {
		State st = states.get(p.getUUID());
		if (st != null) st.selected = className;
	}

	public boolean roundActive() {
		return !data.onlyInRound || Game.INSTANCE.phase != Game.Phase.STOPPED;
	}

	public List<ClassDef> classesFor(Team t) {
		List<ClassDef> out = new ArrayList<>();
		for (ClassDef c : data.classes) if (c.allows(t)) out.add(c);
		return out;
	}

	// ------------------------------------------------------------------ helpers

	private void cmd(ServerLevel level, String command) {
		CommandSourceStack src = server.createCommandSourceStack().withSuppressedOutput();
		if (level != null) src = src.withLevel(level);
		server.getCommands().performPrefixedCommand(src, command);
	}

	private void teleport(ServerPlayer p, Pos pos, boolean withRotation) {
		ServerLevel lvl = pos.level(server);
		if (lvl == null) return;
		String u = p.getUUID().toString();
		String c = withRotation
				? String.format(Locale.ROOT, "tp %s %.3f %.3f %.3f %.2f %.2f", u, pos.x, pos.y, pos.z, pos.yaw, pos.pitch)
				: String.format(Locale.ROOT, "tp %s %.3f %.3f %.3f", u, pos.x, pos.y, pos.z);
		cmd(lvl, c);
	}

	/** Teleports an operator (used by the admin menu and commands). */
	public void teleportAdmin(ServerPlayer p, Pos pos) {
		teleport(p, pos, true);
	}

	private void giveUi(ServerPlayer p) {
		String lang = RLang.of(p);
		Inventory inv = p.getInventory();
		if (!inv.getItem(SLOT_CLASS).is(Items.COMPASS)) {
			inv.setItem(SLOT_CLASS, Ui.item(Items.COMPASS, RLang.str(lang, "deploy.ui.class"), ChatFormatting.AQUA,
					RLang.str(lang, "deploy.ui.classLore")));
		}
		if (!inv.getItem(SLOT_SPAWN).is(Items.NETHER_STAR)) {
			inv.setItem(SLOT_SPAWN, Ui.item(Items.NETHER_STAR, RLang.str(lang, "deploy.ui.spawn"), ChatFormatting.GREEN,
					RLang.str(lang, "deploy.ui.spawnLore")));
		}
	}

	private void clean(ServerPlayer p) {
		cmd(null, "effect clear " + p.getUUID());
		p.setNoGravity(false);
	}

	// ------------------------------------------------------------------ enter / leave

	/** Puts the player on the deploy screen. @return false if the setup is incomplete (no observation point or no classes) */
	public boolean enter(ServerPlayer p) {
		Pos obs = data.observer;
		if (obs == null || obs.level(server) == null || data.classes.isEmpty()) return false;
		String id = p.getUUID().toString();
		int now = server.getTickCount();
		State st = states.get(p.getUUID());
		if (st == null) {
			st = new State();
			st.since = now;
			states.put(p.getUUID(), st);
		}
		st.openAt = now + 10;
		st.menuShown = false;
		Team team = Game.INSTANCE.teamOf(p);
		ClassDef last = data.findClass(data.lastClass.get(id));
		if (data.rememberClass && st.selected == null && last != null && last.allows(team)) st.selected = last.name;
		if (!data.deploying.containsKey(id)) {
			data.deploying.put(id, Pos.of(p));
			save();
		}

		String u = p.getUUID().toString();
		cmd(null, "gamemode adventure " + u);
		cmd(null, "effect clear " + u);
		cmd(null, "effect give " + u + " minecraft:invisibility infinite 0 true");
		cmd(null, "effect give " + u + " minecraft:slowness infinite 9 true");
		cmd(null, "effect give " + u + " minecraft:resistance infinite 4 true"); // immune to damage while watching the map
		p.setNoGravity(true);
		p.setHealth(p.getMaxHealth());
		p.clearFire();
		teleport(p, obs, true);
		p.getInventory().clearContent();
		giveUi(p);
		return true;
	}

	/** Takes the player off the deploy screen without spawning him (round over, admin command). */
	public void release(ServerPlayer p) {
		String id = p.getUUID().toString();
		states.remove(p.getUUID());
		Pos back = data.deploying.remove(id);
		save();
		clean(p);
		cmd(null, "gamemode survival " + p.getUUID());
		p.getInventory().clearContent();
		p.closeContainer();
		if (back != null) teleport(p, back, true);
	}

	/** @return null on success, otherwise {translation key, argument} */
	public String[] trySpawn(ServerPlayer p) {
		State st = states.get(p.getUUID());
		if (st == null) return new String[]{"deploy.err.notDeploying", ""};
		Team team = Game.INSTANCE.teamOf(p);
		ClassDef def = data.findClass(st.selected);
		if (team == null || def == null || !def.allows(team)) return new String[]{"deploy.err.noClass", ""};
		int wait = st.since + data.deploySeconds * 20 - server.getTickCount();
		if (wait > 0) return new String[]{"deploy.err.wait", String.valueOf((wait + 19) / 20)};
		String sector = findSector(team);
		Pos spot = null;
		if (sector != null) {
			List<Pos> l = data.spawnList(team.name(), sector, false);
			spot = l.get(random.nextInt(l.size()));
		}
		if (spot == null || spot.level(server) == null) return new String[]{"deploy.err.noSpawn", ""};

		String id = p.getUUID().toString();
		states.remove(p.getUUID());
		data.deploying.remove(id);
		if (data.rememberClass) data.lastClass.put(id, def.name);
		save();

		String u = p.getUUID().toString();
		clean(p);
		cmd(null, "gamemode survival " + u);
		teleport(p, spot, true);
		ItemIO.apply(server, p.getInventory(), def);
		p.setHealth(p.getMaxHealth());
		p.getFoodData().setFoodLevel(20);
		p.clearFire();
		if (data.protectSeconds > 0) cmd(null, "effect give " + u + " minecraft:resistance " + data.protectSeconds + " 4 true");
		p.closeContainer();
		p.sendSystemMessage(RLang.comp(RLang.of(p), "deploy.done", def.name));
		return null;
	}

	// ------------------------------------------------------------------ spawn choice

	/**
	 * The sector whose spawn points the team uses now: the active Frontline sector, otherwise the nearest one
	 * (first toward the team's own base, then toward the enemy) that has spawn points for the team.
	 */
	public String findSector(Team t) {
		List<CapPoint> pts = Game.INSTANCE.data.points;
		int n = pts.size();
		if (n > 0) {
			int a = Math.max(0, Math.min(Game.INSTANCE.activeIdx, n - 1));
			int base = Game.INSTANCE.data.atStart(t) ? -1 : 1;
			if (hasSpawn(t, pts.get(a).name)) return pts.get(a).name;
			for (int d = 1; d < n; d++) {
				int i = a + base * d;
				if (i < 0 || i >= n) break;
				if (hasSpawn(t, pts.get(i).name)) return pts.get(i).name;
			}
			for (int d = 1; d < n; d++) {
				int i = a - base * d;
				if (i < 0 || i >= n) break;
				if (hasSpawn(t, pts.get(i).name)) return pts.get(i).name;
			}
		}
		// sectors renamed or removed: use anything the team has
		Map<String, List<Pos>> m = data.spawns.get(t.name());
		if (m != null) for (Map.Entry<String, List<Pos>> e : m.entrySet()) if (!e.getValue().isEmpty()) return e.getKey();
		return null;
	}

	private boolean hasSpawn(Team t, String sector) {
		List<Pos> l = data.spawnList(t.name(), sector, false);
		return l != null && !l.isEmpty();
	}

	// ------------------------------------------------------------------ events

	/** A player came back to life after dying. */
	public void onRespawn(ServerPlayer p) {
		if (server == null || !roundActive() || Game.INSTANCE.teamOf(p) == null) return;
		if (data.instant()) spawnInstant(p, false);
		else enter(p);
	}

	public void onJoin(ServerPlayer p) {
		if (server == null) return;
		if (!data.deploying.containsKey(p.getUUID().toString())) return;
		if (!data.instant() && roundActive() && Game.INSTANCE.teamOf(p) != null && enter(p)) return;
		release(p);
	}

	public void onDisconnect(ServerPlayer p) {
		states.remove(p.getUUID());
		live.remove(p.getUUID());
	}

	/** Right click with an item. @return true if the click was one of the deploy items */
	public boolean onUse(ServerPlayer p, ItemStack stack) {
		if (!states.containsKey(p.getUUID())) return false;
		if (stack.is(Items.COMPASS)) {
			DeployMenu.open(p);
			return true;
		}
		if (stack.is(Items.NETHER_STAR)) {
			String[] err = trySpawn(p);
			if (err != null) {
				String lang = RLang.of(p);
				p.sendSystemMessage(RLang.comp(lang, err[0], err[1]));
				if (err[0].equals("deploy.err.noClass")) DeployMenu.open(p);
			}
			return true;
		}
		return false;
	}

	// ------------------------------------------------------------------ tick

	public void tick() {
		if (server == null) return;
		Game.Phase ph = Game.INSTANCE.phase;
		boolean active = roundActive();
		int now = server.getTickCount();
		if (lastPhase == Game.Phase.STOPPED && ph == Game.Phase.RUNNING) {
			// a new round: everybody is introduced again (teleported to the spawn / put on the deploy screen)
			live.clear();
			askedTeam.clear();
			if (!data.rememberClass) data.lastClass.clear();
			if (!data.instant() && !data.deployAtRoundStart) markAllLive(now);
		}
		lastPhase = ph;
		if (!active) {
			live.clear();
			askedTeam.clear();
		} else {
			for (ServerPlayer p : new ArrayList<>(server.getPlayerList().getPlayers())) {
				if (states.containsKey(p.getUUID())) continue;
				Team t = Game.INSTANCE.teamOf(p);
				if (t == null) {
					live.remove(p.getUUID());
					// players without a team choose one first
					if (data.askTeam && !Game.INSTANCE.data.activeTeams().isEmpty() && askedTeam.add(p.getUUID())) TeamMenu.open(p);
				} else if (!live.containsKey(p.getUUID())) {
					if (data.instant()) {
						spawnInstant(p, true);
					} else if (enter(p)) {
						Live lv = new Live();
						lv.spawnTick = now;
						live.put(p.getUUID(), lv);
					}
				}
			}
		}
		if (states.isEmpty()) return;

		for (ServerPlayer p : new ArrayList<>(server.getPlayerList().getPlayers())) {
			State st = states.get(p.getUUID());
			if (st == null) continue;
			if (!active || Game.INSTANCE.teamOf(p) == null) {
				release(p);
				continue;
			}
			freeze(p);
			if (!st.menuShown && now >= st.openAt) {
				st.menuShown = true;
				DeployMenu.open(p);
			}
			if (now % 20 == 0) {
				giveUi(p);
				actionBar(p, st, now);
			}
		}
	}

	private void markAllLive(int now) {
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			if (Game.INSTANCE.teamOf(p) == null) continue;
			Live lv = new Live();
			lv.spawnTick = now;
			live.put(p.getUUID(), lv);
		}
	}

	/** The respawn mode was switched by an operator: leave the observation screen, keep everybody where he is. */
	public void onModeChanged() {
		if (server == null) return;
		releaseAll();
		markAllLive(server.getTickCount());
	}

	// ------------------------------------------------------------------ instant mode

	/** The class that will be used at the next spawn (checked against the team), or null. */
	public ClassDef chosenClass(ServerPlayer p) {
		ClassDef def = data.findClass(data.lastClass.get(p.getUUID().toString()));
		Team t = Game.INSTANCE.teamOf(p);
		return def != null && (t == null || def.allows(t)) ? def : null;
	}

	/** What the menu highlights: the observation screen's selection, otherwise the class of the next spawn. */
	public String chosenOf(ServerPlayer p) {
		if (!data.instant()) return selectedOf(p);
		ClassDef def = chosenClass(p);
		return def == null ? null : def.name;
	}

	public String activeOf(ServerPlayer p) {
		Live lv = live.get(p.getUUID());
		return lv == null ? null : lv.active;
	}

	/** Seconds in which a class choice is applied at once; 0 if the window is closed or the player is not in the round. */
	public int windowLeft(ServerPlayer p) {
		Live lv = live.get(p.getUUID());
		if (lv == null || !roundActive()) return 0;
		int left = lv.spawnTick + data.changeWindowSeconds * 20 - server.getTickCount();
		return left <= 0 ? 0 : (left + 19) / 20;
	}

	public boolean inRound(ServerPlayer p) {
		return live.containsKey(p.getUUID()) && roundActive();
	}

	/** Teleports the player to the spawn point of his team, hands out the chosen class and gives spawn protection. */
	public void spawnInstant(ServerPlayer p, boolean openMenu) {
		Team team = Game.INSTANCE.teamOf(p);
		if (team == null) return;
		String u = p.getUUID().toString();
		int now = server.getTickCount();
		cmd(null, "gamemode survival " + u);
		cmd(null, "effect clear " + u);
		String sector = findSector(team);
		Pos spot = null;
		if (sector != null) {
			List<Pos> l = data.spawnList(team.name(), sector, false);
			spot = l.get(random.nextInt(l.size()));
		}
		if (spot != null && spot.level(server) != null) teleport(p, spot, true);
		else p.sendSystemMessage(RLang.comp(RLang.of(p), "deploy.err.noSpawn"));
		ClassDef def = chosenClass(p);
		if (def != null) ItemIO.apply(server, p.getInventory(), def);
		else p.getInventory().clearContent();
		p.setHealth(p.getMaxHealth());
		p.getFoodData().setFoodLevel(20);
		p.clearFire();
		if (data.protectSeconds > 0) cmd(null, "effect give " + u + " minecraft:resistance " + data.protectSeconds + " 4 true");
		Live lv = new Live();
		lv.spawnTick = now;
		lv.active = def == null ? null : def.name;
		live.put(p.getUUID(), lv);
		if (openMenu && !data.classes.isEmpty()) DeployMenu.open(p);
	}

	/**
	 * A player picked a class in the menu. Instant mode: applied at once while nothing is equipped yet or inside the
	 * change window, otherwise it is kept for the next spawn.
	 */
	public void chooseClass(ServerPlayer p, ClassDef def) {
		String lang = RLang.of(p);
		if (!data.instant()) {
			select(p, def.name);
			return;
		}
		data.lastClass.put(p.getUUID().toString(), def.name);
		save();
		Live lv = live.get(p.getUUID());
		if (lv == null || !roundActive()) {
			p.sendSystemMessage(RLang.comp(lang, "deploy.classStored", def.name));
		} else if (lv.active == null || windowLeft(p) > 0) {
			ItemIO.apply(server, p.getInventory(), def);
			lv.active = def.name;
			p.sendSystemMessage(RLang.comp(lang, "deploy.classNow", def.name));
		} else {
			p.sendSystemMessage(RLang.comp(lang, "deploy.classLater", def.name));
		}
	}

	private void freeze(ServerPlayer p) {
		Pos o = data.observer;
		if (o == null) return;
		double dx = p.getX() - o.x, dy = p.getY() - o.y, dz = p.getZ() - o.z;
		boolean sameDim = p.level().dimension().toString().equals(o.dim);
		if (!sameDim || dx * dx + dy * dy + dz * dz > 0.04) {
			teleport(p, o, false);
			p.setDeltaMovement(0, 0, 0);
		}
	}

	private void actionBar(ServerPlayer p, State st, int now) {
		String lang = RLang.of(p);
		ClassDef def = data.findClass(st.selected);
		int wait = st.since + data.deploySeconds * 20 - now;
		net.minecraft.network.chat.Component msg;
		if (wait > 0) msg = RLang.comp(lang, "deploy.bar.wait", (wait + 19) / 20);
		else if (def == null) msg = RLang.comp(lang, "deploy.bar.none");
		else msg = RLang.comp(lang, "deploy.bar.ready", def.name);
		p.sendSystemMessage(msg, true);
	}
}
