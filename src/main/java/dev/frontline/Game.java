package dev.frontline;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class Game {
	public static final Game INSTANCE = new Game();

	public enum Phase { STOPPED, RUNNING, PAUSED }

	public MinecraftServer server;
	public Data data = new Data();
	public Phase phase = Phase.STOPPED;

	// state of the active point
	public int activeIdx;
	public Team capTeam;    // team whose progress is on the bar (null = neutral)
	public double capTicks; // 0..cap; at cap the point is captured and the hold bar runs
	public double holdTicks;
	public boolean contested;

	/** Hook for add-on mods: players for which this returns true never count as present on a point (e.g. players in a deploy screen). */
	public java.util.function.Predicate<ServerPlayer> ignoredPlayers = p -> false;

	/** Ticks of the running round (Breakthrough time limit). */
	public long roundTicks;

	private final Map<String, ServerBossEvent> bars = new HashMap<>();
	private int tickCounter;

	/** player UUID -> index of the point whose new name they are about to type in chat */
	public final Map<java.util.UUID, String> pendingRename = new HashMap<>();
	/** construction aid (corner markers, edges, point numbers) for all points at once; switched off when a round starts */
	public boolean preview = true;

	/** @return null if renamed, otherwise the translation key of the error */
	public String rename(CapPoint p, String newName) {
		if (newName.isBlank()) return "cmd.rename.empty";
		CapPoint other = data.find(newName);
		if (other != null && other != p) return "cmd.exists";
		boolean wasCenter = data.center != null && data.center.equalsIgnoreCase(p.name);
		p.name = newName;
		if (wasCenter) data.center = newName;
		save();
		return null;
	}

	private Game() {}

	// ------------------------------------------------------------------ lifecycle

	public void onStart(MinecraftServer s) {
		this.server = s;
		this.data = Storage.load();
		if (Storage.loadWorld(s, data)) FrontlineMod.LOGGER.info("Loaded {} capture point(s) from the world folder", data.points.size());
		else if (!data.points.isEmpty()) Storage.saveWorld(s, data); // first start in this world: copy points into it
		for (String code : Lang.CODES) {
			ServerBossEvent b = new ServerBossEvent(java.util.UUID.randomUUID(), Component.literal(""), BossEvent.BossBarColor.WHITE, BossEvent.BossBarOverlay.PROGRESS);
			b.setVisible(true);
			bars.put(code, b);
		}
	}

	public void onStop() {
		Storage.save(data);
		hideBars();
		phase = Phase.STOPPED;
	}

	public void save() {
		Storage.save(data);
		if (server != null) Storage.saveWorld(server, data);
	}

	/** Re-reads frontline_points.json from the world folder (after replacing the file by hand). */
	public boolean reloadWorld() {
		if (server == null || !Storage.loadWorld(server, data)) return false;
		stop();
		Storage.save(data);
		return true;
	}

	// ------------------------------------------------------------------ teams

	public Team teamOf(ServerPlayer p) {
		Team t = Team.parse(data.teams.get(p.getUUID().toString()));
		return data.isActive(t) ? t : null;
	}

	public void setTeam(ServerPlayer p, Team t) {
		if (t == null) data.teams.remove(p.getUUID().toString());
		else data.teams.put(p.getUUID().toString(), t.name());
		save();
	}

	public int count(Team t) {
		int n = 0;
		for (ServerPlayer p : server.getPlayerList().getPlayers()) if (teamOf(p) == t) n++;
		return n;
	}

	public void clearTeams() {
		data.teams.clear();
		save();
	}

	public int autoBalance() {
		List<ServerPlayer> players = new ArrayList<>(server.getPlayerList().getPlayers());
		Collections.shuffle(players);
		List<Team> teams = data.activeTeams();
		int i = 0;
		for (ServerPlayer p : players) {
			data.teams.put(p.getUUID().toString(), teams.get(i++ % teams.size()).name());
		}
		save();
		return players.size();
	}

	/** Sets how many teams play (2..4); players of the teams that drop out are removed from their team. */
	public void setTeamCount(int n) {
		data.teamCount = Math.max(2, Math.min(4, n));
		data.teams.values().removeIf(name -> !data.isActive(Team.parse(name)));
		save();
	}

	// ------------------------------------------------------------------ round control

	/** @return null on success, otherwise {key, arg} describing the problem */
	public String[] start() {
		if (data.points.isEmpty()) return new String[]{"cmd.start.noPoints", ""};
		for (CapPoint p : data.points) {
			if (!p.complete()) return new String[]{"cmd.start.incomplete", p.name};
		}
		activeIdx = data.breakthrough() ? 0 : data.centerIndex();
		roundTicks = 0;
		resetPoint();
		phase = Phase.RUNNING;
		preview = false;
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			String lang = Lang.of(p);
			if (data.breakthrough()) {
				p.sendSystemMessage(Lang.comp(lang, "chat.btStart", data.attackerTeam().display(lang),
						data.defenderTeam().display(lang), pointName(data.points.get(activeIdx).name)));
			} else {
				p.sendSystemMessage(Lang.comp(lang, "chat.roundStart", pointName(data.points.get(activeIdx).name)));
			}
		}
		return null;
	}

	/** Switches between Frontline and Breakthrough; a running round is stopped. */
	public void setMode(boolean breakthrough) {
		stop();
		data.mode = breakthrough ? "BREAKTHROUGH" : "FRONTLINE";
		activeIdx = 0;
		resetPoint();
		save();
	}

	public void setAttacker(Team t) {
		stop();
		data.attacker = (t == Team.BLUE ? Team.BLUE : Team.RED).name();
		save();
	}

	public void setTimeLimit(int minutes) {
		data.breakthroughMinutes = Math.max(0, Math.min(180, minutes));
		save();
	}

	public void stop() {
		if (phase == Phase.STOPPED) return;
		phase = Phase.STOPPED;
		hideBars();
		broadcast("chat.roundStop");
	}

	public void pause() {
		if (phase != Phase.RUNNING) return;
		phase = Phase.PAUSED;
		broadcast("chat.roundPause");
	}

	public void resume() {
		if (phase != Phase.PAUSED) return;
		phase = Phase.RUNNING;
		broadcast("chat.roundResume");
	}

	private void resetPoint() {
		capTeam = null;
		capTicks = 0;
		holdTicks = 0;
		contested = false;
	}

	private void broadcast(String key, Object... args) {
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			p.sendSystemMessage(Lang.comp(Lang.of(p), key, args));
		}
	}

	private void broadcastTeam(Team t, String key, String pointName) {
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			String lang = Lang.of(p);
			p.sendSystemMessage(Lang.comp(lang, key, t.display(lang), pointName(pointName)));
		}
	}

	// ------------------------------------------------------------------ tick

	public void tick() {
		if (server == null) return;
		if (phase != Phase.STOPPED) {
			CapPoint pt = data.points.isEmpty() ? null : data.points.get(Math.min(activeIdx, data.points.size() - 1));
			if (pt != null && pt.complete()) {
				if (phase == Phase.RUNNING) {
					logic(pt);
					if (phase == Phase.RUNNING && data.breakthrough()) {
						roundTicks++;
						if (data.breakthroughMinutes > 0 && roundTicks >= data.breakthroughMinutes * 1200L) {
							finish(data.defenderTeam(), "chat.btTimeout");
						}
					}
				}
				if (phase != Phase.STOPPED) updateBars(pt); // if the round ended in this tick the bar stays hidden
			}
		}
		// outlines are drawn always (also between rounds), so points can be checked while setting them up
		if (++tickCounter % 10 == 0) {
			drawBorders();
			drawPreview();
			updateLabels();
		}
	}

	private int capLimit() {
		return Math.max(1, data.captureSeconds * 20);
	}

	private int holdLimit() {
		return Math.max(1, data.holdSeconds * 20);
	}

	/** Team that has fully captured the point (and is holding it), or null. */
	private Team owner() {
		return capTeam != null && capTicks >= capLimit() ? capTeam : null;
	}

	private void logic(CapPoint pt) {
		int[] count = new int[Team.values().length];
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			if (p.isSpectator() || !p.isAlive() || ignoredPlayers.test(p)) continue;
			Team t = teamOf(p);
			if (t == null) continue;
			String dim = p.level().dimension().toString();
			if (!pt.contains(dim, p.getX(), p.getY(), p.getZ())) continue;
			count[t.ordinal()]++;
		}
		// the team with the most players on the point has the superiority; a tie for the lead pauses everything
		int max = 0;
		for (int v : count) max = Math.max(max, v);
		Team sup = null;
		int leaders = 0;
		if (max > 0) {
			for (Team t : Team.values()) {
				if (count[t.ordinal()] == max) {
					leaders++;
					sup = t;
				}
			}
		}
		contested = leaders > 1;
		if (contested) return;
		if (leaders == 0) sup = null;
		int cap = capLimit();
		int hold = holdLimit();

		if (sup == null) {
			// empty point: the hold bar rolls back; a finished capture stays (save point), an unfinished one rolls back
			rollback(data.captureDecay, data.holdDecay, false);
			return;
		}

		// Breakthrough: the defenders already own the point, they can only stop the attackers
		if (data.breakthrough() && sup == data.defenderTeam() && capTeam == null) return;

		if (capTeam == null || capTeam == sup) {
			if (capTeam == null) {
				capTeam = sup;
				capTicks = 0;
				holdTicks = 0;
				broadcastTeam(sup, "chat.capStart", pt.name);
			}
			if (capTicks < cap) {
				capTicks++;
				if (capTicks >= cap) {
					capTicks = cap;
					holdTicks = 0;
					broadcastTeam(sup, "chat.holdStart", pt.name);
				}
			} else {
				holdTicks++;
				checkHold(hold, pt);
			}
		} else {
			// the enemy has the progress: their presence speeds the rollback up
			double accel = Math.max(1.0, data.rollbackAccel);
			rollback(data.captureDecay * accel, data.holdDecay * accel, true);
		}
	}

	/** @param eatCapture false: a finished capture is a save point and is kept (only the hold bar rolls back) */
	private void rollback(double capRate, double holdRate, boolean eatCapture) {
		if (capTeam == null) return;
		if (holdTicks > 0) {
			holdTicks = Math.max(0, holdTicks - holdRate);
		} else if (capTicks > 0 && (eatCapture || capTicks < capLimit())) {
			capTicks -= capRate;
			if (capTicks <= 0) {
				capTicks = 0;
				capTeam = null;
			}
		}
	}

	private void checkHold(int hold, CapPoint pt) {
		Team winner = owner();
		if (holdTicks < hold || winner == null) return;
		boolean up = data.atStart(winner);
		int next = activeIdx + (up ? 1 : -1);
		if (next < 0 || next >= data.points.size()) {
			finish(winner);
			return;
		}
		String nextName = data.points.get(next).name;
		activeIdx = next;
		resetPoint();
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			String lang = Lang.of(p);
			if (data.breakthrough()) {
				p.sendSystemMessage(Lang.comp(lang, "chat.btAdvance", winner.display(lang), pointName(pt.name), pointName(nextName)));
			} else {
				p.sendSystemMessage(Lang.comp(lang, "chat.advance", winner.display(lang), pointName(pt.name), pointName(nextName)));
			}
		}
	}

	private static net.minecraft.network.chat.MutableComponent pointName(String name) {
		return Component.literal(name).withStyle(net.minecraft.ChatFormatting.GOLD);
	}

	private void finish(Team winner) {
		finish(winner, data.breakthrough() ? "chat.btFinal" : "chat.final");
	}

	private void finish(Team winner, String chatKey) {
		phase = Phase.STOPPED;
		hideBars();
		resetPoint();
		activeIdx = data.breakthrough() ? 0 : data.centerIndex();
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			String lang = Lang.of(p);
			Team mine = teamOf(p);
			p.sendSystemMessage(Lang.comp(lang, chatKey, winner.display(lang)));
			net.minecraft.network.chat.MutableComponent title;
			if (mine == winner) {
				title = Lang.comp(lang, "title.victory").withStyle(net.minecraft.ChatFormatting.GREEN, net.minecraft.ChatFormatting.BOLD);
			} else if (mine != null) {
				title = Lang.comp(lang, "title.defeat").withStyle(net.minecraft.ChatFormatting.RED, net.minecraft.ChatFormatting.BOLD);
			} else {
				title = Lang.comp(lang, "title.over").withStyle(net.minecraft.ChatFormatting.GOLD, net.minecraft.ChatFormatting.BOLD);
			}
			p.connection.send(new ClientboundSetTitlesAnimationPacket(10, 80, 20));
			p.connection.send(new ClientboundSetSubtitleTextPacket(Lang.comp(lang, "title.winner", winner.display(lang))));
			p.connection.send(new ClientboundSetTitleTextPacket(title));
		}
	}

	// ------------------------------------------------------------------ boss bar

	private void hideBars() {
		for (ServerBossEvent b : bars.values()) b.removeAllPlayers();
	}

	private void updateBars(CapPoint pt) {
		int n = data.points.size();
		int cap = capLimit();
		int hold = holdLimit();
		Team owner = owner();

		BossEvent.BossBarColor color = BossEvent.BossBarColor.WHITE;
		BossEvent.BossBarOverlay overlay = BossEvent.BossBarOverlay.PROGRESS;
		float progress = 1f;
		String key = "bar.neutral";
		Team shown = null;

		if (phase == Phase.PAUSED) {
			key = "bar.roundPaused";
			progress = barProgress(cap, hold);
		} else if (contested) {
			key = "bar.contested";
			progress = barProgress(cap, hold);
		} else if (capTeam != null && owner == null) {
			key = "bar.capturing";
			shown = capTeam;
			color = capTeam.barColor;
			overlay = BossEvent.BossBarOverlay.NOTCHED_10;
			progress = Math.min(1f, (float) (capTicks / cap));
		} else if (owner != null) {
			key = "bar.holding";
			shown = owner;
			color = owner.barColor;
			progress = Math.min(1f, (float) (holdTicks / hold));
		} else if (data.breakthrough()) {
			// nobody is attacking yet: the point is held by the defenders
			key = "bar.defended";
			shown = data.defenderTeam();
			color = shown.barColor;
		}

		String timeLeft = "";
		if (data.breakthrough() && data.breakthroughMinutes > 0) {
			long left = Math.max(0, data.breakthroughMinutes * 1200L - roundTicks) / 20;
			timeLeft = String.format(" [%d:%02d]", left / 60, left % 60);
		}

		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			String lang = Lang.of(p);
			for (Map.Entry<String, ServerBossEvent> e : bars.entrySet()) {
				if (e.getKey().equals(lang)) e.getValue().addPlayer(p);
				else e.getValue().removePlayer(p);
			}
		}
		for (Map.Entry<String, ServerBossEvent> e : bars.entrySet()) {
			String lang = e.getKey();
			ServerBossEvent b = e.getValue();
			Object[] args = shown == null
					? new Object[]{pt.name}
					: new Object[]{pt.name, shown.display(lang)};
			net.minecraft.network.chat.MutableComponent title = Lang.comp(lang, key, args);
			if (!timeLeft.isEmpty()) title.append(Component.literal(timeLeft));
			b.setName(title);
			b.setColor(color);
			b.setOverlay(overlay);
			b.setProgress(progress);
		}
	}

	private float barProgress(int cap, int hold) {
		if (capTeam == null) return 1f;
		if (owner() != null) return Math.min(1f, (float) (holdTicks / hold));
		return Math.min(1f, (float) (capTicks / cap));
	}

	public void removePlayerFromBars(ServerPlayer p) {
		for (ServerBossEvent b : bars.values()) b.removePlayer(p);
	}

	// ------------------------------------------------------------------ borders

	private static final double DRAW_RANGE = 48.0;

	private void drawBorders() {
		for (int i = 0; i < data.points.size(); i++) {
			CapPoint pt = data.points.get(i);
			if (!pt.complete()) continue;
			ServerLevel level = findLevel(pt.dim);
			if (level == null || level.players().isEmpty()) continue;
			int rgb;
			if (phase == Phase.STOPPED) {
				rgb = 0xDDDDDD;
			} else if (data.breakthrough() && i != activeIdx) {
				rgb = i < activeIdx ? data.attackerTeam().fullRgb : data.defenderTeam().fullRgb; // taken / still defended
			} else if (i != activeIdx) {
				rgb = 0x9A9A9A;
			} else if (contested || phase == Phase.PAUSED) {
				rgb = 0x888888;
			} else if (owner() != null) {
				rgb = owner().fullRgb;
			} else if (capTeam != null) {
				rgb = capTeam.paleRgb;
			} else if (data.breakthrough()) {
				rgb = data.defenderTeam().fullRgb;
			} else {
				rgb = 0xDDDDDD;
			}
			drawRect(level, pt, rgb);
		}
	}

	/**
	 * Construction aid for polygon points: every corner gets a vertical marker (first = green, last = orange, others white),
	 * neighbouring corners are connected by blue lines and the line that closes the sector (last -> first) is dashed magenta.
	 * Only operators see it, each of them can switch it off.
	 */
	private void drawPreview() {
		if (!preview) return;
		DustParticleOptions first = new DustParticleOptions(0x33FF33, 1.2f);
		DustParticleOptions last = new DustParticleOptions(0xFF9900, 1.2f);
		DustParticleOptions mid = new DustParticleOptions(0xFFFFFF, 1.0f);
		DustParticleOptions edge = new DustParticleOptions(0x33CCFF, 1.0f);
		DustParticleOptions close = new DustParticleOptions(0xFF33FF, 1.2f);
		for (CapPoint pt : data.points) {
			if (!pt.polygon() || pt.verts == null || pt.verts.isEmpty()) continue;
			ServerLevel level = findLevel(pt.dim);
			if (level == null) continue;
			int n = pt.verts.size();
			for (ServerPlayer p : level.players()) {
				if (!FrontlineMenu.canUse(p)) continue;
				for (int i = 0; i < n; i++) {
					int[] v = pt.verts.get(i);
					double x = v[0] + 0.5, y = v[1] + 0.15, z = v[2] + 0.5;
					line(level, p, i == 0 ? first : (i == n - 1 ? last : mid), x, y, z, x, y + 2.5, z, 0.5);
					if (i + 1 < n) {
						int[] w = pt.verts.get(i + 1);
						line(level, p, edge, x, y, z, w[0] + 0.5, w[1] + 0.15, w[2] + 0.5, 1.0);
					}
				}
				if (n >= 3) {
					int[] a = pt.verts.get(n - 1), b = pt.verts.get(0);
					double ax = a[0] + 0.5, ay = a[1] + 0.15, az = a[2] + 0.5, bx = b[0] + 0.5, by = b[1] + 0.15, bz = b[2] + 0.5;
					double len = Math.sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay) + (bz - az) * (bz - az));
					int segs = Math.max(2, (int) Math.ceil(len / 1.5));
					for (int s = 0; s < segs; s += 2) {
						double t0 = s / (double) segs, t1 = (s + 1) / (double) segs;
						line(level, p, close, ax + (bx - ax) * t0, ay + (by - ay) * t0, az + (bz - az) * t0,
								ax + (bx - ax) * t1, ay + (by - ay) * t1, az + (bz - az) * t1, 0.5);
					}
				}
			}
		}
	}

	// ------------------------------------------------------------------ corner numbers
	// The number of every corner of a polygon point floats above its marker as a name tag (an invisible armor stand that only
	// exists on the client of the operator, sent by packets, so nothing is saved in the world and other players never see it).

	private static final class Label {
		int id;
		String text;
		net.minecraft.ChatFormatting color;
		double x, y, z;
	}

	private final Map<java.util.UUID, Map<Integer, Label>> labels = new HashMap<>();
	private final Map<java.util.UUID, String> labelDim = new HashMap<>();

	private void sendLabel(ServerPlayer p, Label l) {
		net.minecraft.world.entity.decoration.ArmorStand stand = new net.minecraft.world.entity.decoration.ArmorStand(p.level(), l.x, l.y, l.z);
		stand.setInvisible(true);
		stand.setNoGravity(true);
		stand.setCustomName(Component.literal(l.text).withStyle(l.color, net.minecraft.ChatFormatting.BOLD));
		stand.setCustomNameVisible(true);
		l.id = stand.getId();
		p.connection.send(new net.minecraft.network.protocol.game.ClientboundAddEntityPacket(stand.getId(), stand.getUUID(), l.x, l.y, l.z,
				0f, 0f, stand.getType(), 0, net.minecraft.world.phys.Vec3.ZERO, 0.0));
		java.util.List<net.minecraft.network.syncher.SynchedEntityData.DataValue<?>> data = stand.getEntityData().getNonDefaultValues();
		if (data != null) p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket(stand.getId(), data));
	}

	private void removeLabel(ServerPlayer p, Label l) {
		if (p != null) p.connection.send(new net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket(l.id));
	}

	private void clearLabels(java.util.UUID id, ServerPlayer p) {
		Map<Integer, Label> m = labels.remove(id);
		labelDim.remove(id);
		if (m != null) for (Label l : m.values()) removeLabel(p, l);
	}

	private void updateLabels() {
		List<ServerPlayer> players = server.getPlayerList().getPlayers();
		for (java.util.UUID id : new ArrayList<>(labels.keySet())) {
			boolean online = false;
			for (ServerPlayer p : players) if (p.getUUID().equals(id)) online = true;
			if (!online) clearLabels(id, null);
		}
		for (ServerPlayer p : players) {
			if (!preview || !FrontlineMenu.canUse(p)) {
				if (labels.containsKey(p.getUUID())) clearLabels(p.getUUID(), p);
				continue;
			}
			String dim = p.level().dimension().toString();
			Map<Integer, Label> m = labels.computeIfAbsent(p.getUUID(), k -> new HashMap<>());
			if (!dim.equals(labelDim.get(p.getUUID()))) {
				m.clear(); // the old dimension's entities are gone on the client
				labelDim.put(p.getUUID(), dim);
			}
			java.util.Set<Integer> keep = new java.util.HashSet<>();
			for (int i = 0; i < data.points.size(); i++) {
				CapPoint pt = data.points.get(i);
				if (!pt.polygon() || pt.verts == null || !dim.equals(pt.dim)) continue;
				int n = pt.verts.size();
				for (int j = 0; j < n; j++) {
					int[] v = pt.verts.get(j);
					int key = i * 1000 + j;
					keep.add(key);
					String text = String.valueOf(j + 1);
					net.minecraft.ChatFormatting color = j == 0 ? net.minecraft.ChatFormatting.GREEN
							: (j == n - 1 ? net.minecraft.ChatFormatting.GOLD : net.minecraft.ChatFormatting.WHITE);
					double x = v[0] + 0.5, y = v[1] + 2.9, z = v[2] + 0.5;
					Label old = m.get(key);
					if (old != null && old.text.equals(text) && old.color == color && old.x == x && old.y == y && old.z == z) continue;
					if (old != null) removeLabel(p, old);
					Label l = new Label();
					l.text = text;
					l.color = color;
					l.x = x;
					l.y = y;
					l.z = z;
					sendLabel(p, l);
					m.put(key, l);
				}
			}
			for (java.util.Iterator<Map.Entry<Integer, Label>> it = m.entrySet().iterator(); it.hasNext(); ) {
				Map.Entry<Integer, Label> e = it.next();
				if (!keep.contains(e.getKey())) {
					removeLabel(p, e.getValue());
					it.remove();
				}
			}
		}
	}

	private ServerLevel findLevel(String dim) {
		for (ServerLevel l : server.getAllLevels()) {
			if (l.dimension().toString().equals(dim)) return l;
		}
		return null;
	}

	/**
	 * Draws the bottom edge of the point. Particles are sent per player and only near that player.
	 */
	private void drawRect(ServerLevel level, CapPoint pt, int rgb) {
		DustParticleOptions opt = new DustParticleOptions(rgb, 1.4f);
		double x0 = pt.minX(), x1 = pt.maxX(), z0 = pt.minZ(), z1 = pt.maxZ();
		java.util.List<double[]> loop = pt.outline();
		java.util.List<Double> levels = pt.levelHeights();
		for (ServerPlayer p : level.players()) {
			double dx = Math.max(Math.max(x0 - p.getX(), 0), p.getX() - x1);
			double dz = Math.max(Math.max(z0 - p.getZ(), 0), p.getZ() - z1);
			if (dx * dx + dz * dz > DRAW_RANGE * DRAW_RANGE) continue;
			for (double y : levels) {
				for (int i = 0; i < loop.size(); i++) {
					double[] a = loop.get(i), b = loop.get((i + 1) % loop.size());
					line(level, p, opt, a[0], y, a[1], b[0], y, b[1], 1.0);
				}
			}
		}
	}

	private void line(ServerLevel level, ServerPlayer p, DustParticleOptions opt,
			double ax, double ay, double az, double bx, double by, double bz, double step) {
		double len = Math.max(Math.abs(bx - ax), Math.max(Math.abs(by - ay), Math.abs(bz - az)));
		int n = Math.max(1, (int) Math.ceil(len / step));
		double r2 = DRAW_RANGE * DRAW_RANGE;
		for (int i = 0; i <= n; i++) {
			double t = i / (double) n;
			double x = ax + (bx - ax) * t, y = ay + (by - ay) * t, z = az + (bz - az) * t;
			double ddx = x - p.getX(), ddy = y - p.getY(), ddz = z - p.getZ();
			if (ddx * ddx + ddy * ddy + ddz * ddz > r2) continue;
			// override the 32-block limit and ignore the "minimal particles" setting
			level.sendParticles(p, opt, true, true, x, y, z, 1, 0, 0, 0, 0);
		}
	}

	// ------------------------------------------------------------------ helpers for editing

	public void swapSides() {
		if (data.breakthrough()) {
			setAttacker(data.defenderTeam());
			return;
		}
		for (Team t : Team.values()) data.setStart(t, !data.atStart(t));
		save();
	}

	public void movePoint(int idx, int delta) {
		int to = idx + delta;
		if (idx < 0 || idx >= data.points.size() || to < 0 || to >= data.points.size()) return;
		CapPoint p = data.points.remove(idx);
		data.points.add(to, p);
		save();
	}

}
