package dev.frontline.respawn;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import dev.frontline.Game;
import dev.frontline.Team;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * /frespawn ... (operators) and /deploy (everybody).
 * Every command that takes a position also accepts "x y z [yaw pitch]", so the setup can be scripted from the console.
 */
public final class RCmds {
	private RCmds() {}

	private static final SuggestionProvider<CommandSourceStack> TEAMS = (ctx, b) ->
			SharedSuggestionProvider.suggest(Stream.of(Team.values()).map(t -> t.name().toLowerCase()), b);
	private static final SuggestionProvider<CommandSourceStack> SECTORS = (ctx, b) ->
			SharedSuggestionProvider.suggest(Game.INSTANCE.data.points.stream().map(p -> quote(p.name)), b);
	private static final SuggestionProvider<CommandSourceStack> CLASSES = (ctx, b) ->
			SharedSuggestionProvider.suggest(Deploy.INSTANCE.data.classes.stream().map(c -> quote(c.name)), b);

	private interface PosAction {
		int run(CommandContext<CommandSourceStack> c, Pos p) throws CommandSyntaxException;
	}

	private static String quote(String s) {
		return s.matches("[A-Za-z0-9_.+\\-]+") ? s : "\"" + s + "\"";
	}

	private static RData data() {
		return Deploy.INSTANCE.data;
	}

	private static void ok(CommandContext<CommandSourceStack> c, String key, Object... args) {
		Component msg = RLang.comp(dev.frontline.Lang.of(c.getSource()), key, args);
		c.getSource().sendSuccess(() -> msg, false);
	}

	private static int fail(CommandContext<CommandSourceStack> c, String key, Object... args) {
		c.getSource().sendFailure(RLang.comp(dev.frontline.Lang.of(c.getSource()), key, args));
		return 0;
	}

	private static String lang(CommandContext<CommandSourceStack> c) {
		return dev.frontline.Lang.of(c.getSource());
	}

	private static RequiredArgumentBuilder<CommandSourceStack, String> classArg() {
		return Commands.argument("class", StringArgumentType.string()).suggests(CLASSES);
	}

	private static Team team(CommandContext<CommandSourceStack> c) {
		return Team.parse(StringArgumentType.getString(c, "team"));
	}

	// ------------------------------------------------------------------ positions

	private static Pos here(CommandContext<CommandSourceStack> c) {
		ServerPlayer p = c.getSource().getPlayer();
		return p == null ? null : Pos.of(p);
	}

	private static Pos coords(CommandContext<CommandSourceStack> c, boolean rotation) {
		double x = DoubleArgumentType.getDouble(c, "x");
		double y = DoubleArgumentType.getDouble(c, "y");
		double z = DoubleArgumentType.getDouble(c, "z");
		float yaw = rotation ? FloatArgumentType.getFloat(c, "yaw") : 0f;
		float pitch = rotation ? FloatArgumentType.getFloat(c, "pitch") : 0f;
		return new Pos(c.getSource().getLevel().dimension().toString(), x, y, z, yaw, pitch);
	}

	/** Adds "run here" and "x y z [yaw pitch]" variants to a command node. */
	private static <T extends ArgumentBuilder<CommandSourceStack, T>> T withPos(T node, PosAction action) {
		node.executes(c -> {
			Pos p = here(c);
			if (p == null) return fail(c, "cmd.needPos");
			return action.run(c, p);
		});
		node.then(Commands.argument("x", DoubleArgumentType.doubleArg())
				.then(Commands.argument("y", DoubleArgumentType.doubleArg())
						.then(Commands.argument("z", DoubleArgumentType.doubleArg())
								.executes(c -> action.run(c, coords(c, false)))
								.then(Commands.argument("yaw", FloatArgumentType.floatArg())
										.then(Commands.argument("pitch", FloatArgumentType.floatArg())
												.executes(c -> action.run(c, coords(c, true))))))));
		return node;
	}

	// ------------------------------------------------------------------ registration

	public static void register(CommandDispatcher<CommandSourceStack> d) {
		LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("frespawn")
				.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS));

		root.then(Commands.literal("menu").executes(c -> {
			ServerPlayer p = c.getSource().getPlayer();
			if (p == null) return fail(c, "cmd.needPlayer");
			AdminMenu.open(p);
			return 1;
		}));

		root.then(Commands.literal("observer")
				.then(withPos(Commands.literal("set"), (c, p) -> {
					data().observer = p;
					Deploy.INSTANCE.save();
					ok(c, "cmd.observerSet", p.text());
					return 1;
				}))
				.then(Commands.literal("clear").executes(c -> {
					data().observer = null;
					Deploy.INSTANCE.save();
					ok(c, "cmd.observerCleared");
					return 1;
				}))
				.then(Commands.literal("tp").executes(c -> {
					ServerPlayer p = c.getSource().getPlayer();
					if (p == null) return fail(c, "cmd.needPlayer");
					if (data().observer == null) return fail(c, "cmd.observerMissing");
					Deploy.INSTANCE.teleportAdmin(p, data().observer);
					return 1;
				})));

		root.then(Commands.literal("spawn")
				.then(Commands.literal("add").then(Commands.argument("team", StringArgumentType.word()).suggests(TEAMS)
						.then(withPos(Commands.argument("sector", StringArgumentType.string()).suggests(SECTORS), RCmds::spawnAdd))))
				.then(Commands.literal("clear").then(Commands.argument("team", StringArgumentType.word()).suggests(TEAMS)
						.then(Commands.argument("sector", StringArgumentType.string()).suggests(SECTORS).executes(RCmds::spawnClear))))
				.then(Commands.literal("tp").then(Commands.argument("team", StringArgumentType.word()).suggests(TEAMS)
						.then(Commands.argument("sector", StringArgumentType.string()).suggests(SECTORS).executes(RCmds::spawnTp))))
				.then(Commands.literal("list").executes(RCmds::spawnList)));

		root.then(Commands.literal("class")
				.then(Commands.literal("save").then(classArg().executes(c -> classSave(c, c.getSource().getPlayer()))
						.then(Commands.argument("player", EntityArgument.player()).executes(c -> classSave(c, EntityArgument.getPlayer(c, "player"))))))
				.then(Commands.literal("give").then(classArg().executes(c -> classGive(c, c.getSource().getPlayer()))
						.then(Commands.argument("player", EntityArgument.player()).executes(c -> classGive(c, EntityArgument.getPlayer(c, "player"))))))
				.then(Commands.literal("icon").then(classArg().executes(RCmds::classIcon)))
				.then(Commands.literal("remove").then(classArg().executes(RCmds::classRemove)))
				.then(Commands.literal("rename").then(classArg().then(Commands.argument("new", StringArgumentType.string()).executes(RCmds::classRename))))
				.then(Commands.literal("team").then(classArg()
						.then(Commands.literal("all").executes(c -> classTeam(c, null)))
						.then(Commands.argument("team", StringArgumentType.word()).suggests(TEAMS).executes(c -> classTeam(c, team(c))))))
				.then(Commands.literal("list").executes(RCmds::classList)));

		root.then(Commands.literal("set")
				.then(Commands.literal("delay").then(Commands.argument("seconds", IntegerArgumentType.integer(0, 120)).executes(c -> {
					data().deploySeconds = IntegerArgumentType.getInteger(c, "seconds");
					Deploy.INSTANCE.save();
					ok(c, "cmd.set", "delay", data().deploySeconds);
					return 1;
				})))
				.then(Commands.literal("mode")
						.then(Commands.literal("instant").executes(c -> setMode(c, RData.INSTANT)))
						.then(Commands.literal("observer").executes(c -> setMode(c, RData.OBSERVER))))
				.then(Commands.literal("window").then(Commands.argument("seconds", IntegerArgumentType.integer(0, 600)).executes(c -> {
					data().changeWindowSeconds = IntegerArgumentType.getInteger(c, "seconds");
					Deploy.INSTANCE.save();
					ok(c, "cmd.set", "window", data().changeWindowSeconds);
					return 1;
				})))
				.then(Commands.literal("askteam").then(Commands.argument("value", BoolArgumentType.bool()).executes(c -> {
					data().askTeam = BoolArgumentType.getBool(c, "value");
					Deploy.INSTANCE.save();
					ok(c, "cmd.set", "askteam", data().askTeam);
					return 1;
				})))
				.then(Commands.literal("protect").then(Commands.argument("seconds", IntegerArgumentType.integer(0, 60)).executes(c -> {
					data().protectSeconds = IntegerArgumentType.getInteger(c, "seconds");
					Deploy.INSTANCE.save();
					ok(c, "cmd.set", "protect", data().protectSeconds);
					return 1;
				})))
				.then(Commands.literal("onlyround").then(Commands.argument("value", BoolArgumentType.bool()).executes(c -> {
					data().onlyInRound = BoolArgumentType.getBool(c, "value");
					Deploy.INSTANCE.save();
					ok(c, "cmd.set", "onlyround", data().onlyInRound);
					return 1;
				})))
				.then(Commands.literal("roundstart").then(Commands.argument("value", BoolArgumentType.bool()).executes(c -> {
					data().deployAtRoundStart = BoolArgumentType.getBool(c, "value");
					Deploy.INSTANCE.save();
					ok(c, "cmd.set", "roundstart", data().deployAtRoundStart);
					return 1;
				}))));

		root.then(Commands.literal("force").then(Commands.argument("player", EntityArgument.player()).executes(c -> {
			ServerPlayer p = EntityArgument.getPlayer(c, "player");
			if (!Deploy.INSTANCE.enter(p)) return fail(c, "deploy.err.setup");
			ok(c, "cmd.forced", p.getName().getString());
			return 1;
		})));
		root.then(Commands.literal("release").then(Commands.argument("player", EntityArgument.player()).executes(c -> {
			ServerPlayer p = EntityArgument.getPlayer(c, "player");
			Deploy.INSTANCE.release(p);
			ok(c, "cmd.released", p.getName().getString());
			return 1;
		})));
		root.then(Commands.literal("reload").executes(c -> {
			Deploy.INSTANCE.reload();
			ok(c, "cmd.reloaded", data().classes.size());
			return 1;
		}));
		root.then(Commands.literal("status").executes(RCmds::status));
		d.register(root);

		// players: reopen the class menu / deploy right away
		LiteralArgumentBuilder<CommandSourceStack> dep = Commands.literal("deploy");
		dep.executes(c -> {
			ServerPlayer p = c.getSource().getPlayer();
			if (p == null) return fail(c, "cmd.needPlayer");
			if (dev.frontline.Game.INSTANCE.teamOf(p) == null) {
				TeamMenu.open(p);
				return 1;
			}
			if (!Deploy.INSTANCE.data.instant() && !Deploy.INSTANCE.isDeploying(p)) return fail(c, "deploy.err.notDeploying");
			DeployMenu.open(p);
			return 1;
		});
		dep.then(Commands.literal("team").executes(c -> {
			ServerPlayer p = c.getSource().getPlayer();
			if (p == null) return fail(c, "cmd.needPlayer");
			TeamMenu.open(p);
			return 1;
		}));
		dep.then(Commands.literal("now").executes(c -> {
			ServerPlayer p = c.getSource().getPlayer();
			if (p == null) return fail(c, "cmd.needPlayer");
			String[] err = Deploy.INSTANCE.trySpawn(p);
			if (err != null) return fail(c, err[0], err[1]);
			return 1;
		}));
		d.register(dep);
	}

	private static int setMode(CommandContext<CommandSourceStack> c, String mode) {
		data().respawnMode = mode;
		Deploy.INSTANCE.save();
		Deploy.INSTANCE.onModeChanged();
		ok(c, "cmd.set", "mode", mode.toLowerCase());
		return 1;
	}

	// ------------------------------------------------------------------ spawn points

	private static int spawnAdd(CommandContext<CommandSourceStack> c, Pos p) {
		Team t = team(c);
		if (t == null) return fail(c, "cmd.badTeam");
		String sector = StringArgumentType.getString(c, "sector");
		List<Pos> l = data().spawnList(t.name(), sector, true);
		l.add(p);
		Deploy.INSTANCE.save();
		ok(c, "cmd.spawnAdded", t.display(lang(c)), sector, l.size());
		return 1;
	}

	private static int spawnClear(CommandContext<CommandSourceStack> c) {
		Team t = team(c);
		if (t == null) return fail(c, "cmd.badTeam");
		String sector = StringArgumentType.getString(c, "sector");
		List<Pos> l = data().spawnList(t.name(), sector, false);
		if (l != null) l.clear();
		Deploy.INSTANCE.save();
		ok(c, "cmd.spawnCleared", t.display(lang(c)), sector);
		return 1;
	}

	private static int spawnTp(CommandContext<CommandSourceStack> c) {
		ServerPlayer p = c.getSource().getPlayer();
		if (p == null) return fail(c, "cmd.needPlayer");
		Team t = team(c);
		if (t == null) return fail(c, "cmd.badTeam");
		String sector = StringArgumentType.getString(c, "sector");
		List<Pos> l = data().spawnList(t.name(), sector, false);
		if (l == null || l.isEmpty()) return fail(c, "cmd.spawnNone", t.display(lang(c)), sector);
		Deploy.INSTANCE.teleportAdmin(p, l.get(0));
		return 1;
	}

	private static int spawnList(CommandContext<CommandSourceStack> c) {
		int total = 0;
		for (Team t : Team.values()) {
			java.util.Map<String, List<Pos>> m = data().spawns.get(t.name());
			if (m == null) continue;
			for (java.util.Map.Entry<String, List<Pos>> e : m.entrySet()) {
				if (e.getValue().isEmpty()) continue;
				List<String> pts = new ArrayList<>();
				for (Pos p : e.getValue()) pts.add(p.text());
				ok(c, "cmd.spawnLine", t.display(lang(c)), e.getKey(), String.join(" | ", pts));
				total++;
			}
		}
		if (total == 0) ok(c, "cmd.spawnEmpty");
		return total;
	}

	// ------------------------------------------------------------------ classes

	private static int classSave(CommandContext<CommandSourceStack> c, ServerPlayer from) {
		if (from == null) return fail(c, "cmd.needPlayer");
		String name = StringArgumentType.getString(c, "class");
		ClassDef def = data().findClass(name);
		if (def == null) {
			def = new ClassDef(name);
			data().classes.add(def);
		}
		ItemIO.capture(Deploy.INSTANCE.server, from.getInventory(), def);
		Deploy.INSTANCE.save();
		ok(c, "cmd.classSaved", def.name, def.items.size());
		return 1;
	}

	private static int classGive(CommandContext<CommandSourceStack> c, ServerPlayer to) {
		if (to == null) return fail(c, "cmd.needPlayer");
		ClassDef def = data().findClass(StringArgumentType.getString(c, "class"));
		if (def == null) return fail(c, "cmd.classUnknown", StringArgumentType.getString(c, "class"));
		ItemIO.apply(Deploy.INSTANCE.server, to.getInventory(), def);
		ok(c, "cmd.classGiven", def.name);
		return 1;
	}

	private static int classIcon(CommandContext<CommandSourceStack> c) {
		ServerPlayer p = c.getSource().getPlayer();
		if (p == null) return fail(c, "cmd.needPlayer");
		ClassDef def = data().findClass(StringArgumentType.getString(c, "class"));
		if (def == null) return fail(c, "cmd.classUnknown", StringArgumentType.getString(c, "class"));
		ItemStack held = p.getMainHandItem();
		def.icon = held.isEmpty() ? null : ItemIO.encode(Deploy.INSTANCE.server, held);
		Deploy.INSTANCE.save();
		ok(c, "cmd.classIcon", def.name);
		return 1;
	}

	private static int classRemove(CommandContext<CommandSourceStack> c) {
		ClassDef def = data().findClass(StringArgumentType.getString(c, "class"));
		if (def == null) return fail(c, "cmd.classUnknown", StringArgumentType.getString(c, "class"));
		data().classes.remove(def);
		Deploy.INSTANCE.save();
		ok(c, "cmd.classRemoved", def.name);
		return 1;
	}

	private static int classRename(CommandContext<CommandSourceStack> c) {
		ClassDef def = data().findClass(StringArgumentType.getString(c, "class"));
		if (def == null) return fail(c, "cmd.classUnknown", StringArgumentType.getString(c, "class"));
		String n = StringArgumentType.getString(c, "new");
		ClassDef other = data().findClass(n);
		if (other != null && other != def) return fail(c, "cmd.classExists", n);
		String old = def.name;
		def.name = n;
		Deploy.INSTANCE.save();
		ok(c, "cmd.classRenamed", old, n);
		return 1;
	}

	private static int classTeam(CommandContext<CommandSourceStack> c, Team t) {
		ClassDef def = data().findClass(StringArgumentType.getString(c, "class"));
		if (def == null) return fail(c, "cmd.classUnknown", StringArgumentType.getString(c, "class"));
		if (t == null) {
			def.teams.clear();
		} else if (!def.teams.remove(t.name())) {
			def.teams.add(t.name());
		}
		Deploy.INSTANCE.save();
		ok(c, "cmd.classTeams", def.name, def.teams.isEmpty() ? RLang.str(lang(c), "admin.class.allTeams") : String.join(", ", def.teams));
		return 1;
	}

	private static int classList(CommandContext<CommandSourceStack> c) {
		if (data().classes.isEmpty()) {
			ok(c, "cmd.classEmpty");
			return 0;
		}
		for (ClassDef def : data().classes) {
			ok(c, "cmd.classLine", def.name, def.items.size(),
					def.teams.isEmpty() ? RLang.str(lang(c), "admin.class.allTeams") : String.join(", ", def.teams));
		}
		return data().classes.size();
	}

	private static int status(CommandContext<CommandSourceStack> c) {
		RData d = data();
		ok(c, "cmd.status", d.observer == null ? RLang.str(lang(c), "admin.notSet") : d.observer.text(),
				d.classes.size(), d.deploySeconds, d.protectSeconds);
		return 1;
	}
}
