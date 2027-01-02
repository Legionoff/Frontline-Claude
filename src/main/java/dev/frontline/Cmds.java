package dev.frontline;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collection;
import java.util.stream.Stream;

public final class Cmds {
	private Cmds() {}

	private static final SuggestionProvider<CommandSourceStack> POINTS = (ctx, b) ->
			SharedSuggestionProvider.suggest(Game.INSTANCE.data.points.stream().map(p -> quote(p.name)), b);
	private static final SuggestionProvider<CommandSourceStack> PRESETS = (ctx, b) ->
			SharedSuggestionProvider.suggest(Storage.listPresets().stream(), b);

	private static String quote(String s) {
		return s.matches("[A-Za-z0-9_.+\\-]+") ? s : "\"" + s + "\"";
	}

	private static RequiredArgumentBuilder<CommandSourceStack, String> pointArg() {
		return Commands.argument("name", StringArgumentType.string()).suggests(POINTS);
	}

	private static void ok(CommandContext<CommandSourceStack> c, String key, Object... args) {
		String lang = Lang.of(c.getSource());
		Component msg = Lang.comp(lang, key, args);
		c.getSource().sendSuccess(() -> msg, false);
	}

	private static int fail(CommandContext<CommandSourceStack> c, String key, Object... args) {
		c.getSource().sendFailure(Lang.comp(Lang.of(c.getSource()), key, args));
		return 0;
	}

	private static Data data() {
		return Game.INSTANCE.data;
	}

	private static LiteralArgumentBuilder<CommandSourceStack> adminLit(String name) {
		return Commands.literal(name).requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS));
	}

	public static String timeText(String lang, int minutes) {
		return minutes <= 0 ? Lang.str(lang, "value.off") : Lang.str(lang, "value.minutes", minutes);
	}

	public static String stepText(String lang, int step) {
		return step <= 0 ? Lang.str(lang, "value.auto") : Lang.str(lang, "value.blocks", step);
	}

	private static int setMode(CommandContext<CommandSourceStack> c, boolean breakthrough) {
		Game.INSTANCE.setMode(breakthrough);
		String lang = Lang.of(c.getSource());
		ok(c, "cmd.mode", Lang.str(lang, breakthrough ? "mode.breakthrough" : "mode.frontline"));
		return 1;
	}

	private static int setAttacker(CommandContext<CommandSourceStack> c, Team t) {
		Game.INSTANCE.setAttacker(t);
		String lang = Lang.of(c.getSource());
		ok(c, "cmd.attacker", data().attackerTeam().display(lang), data().defenderTeam().display(lang));
		return 1;
	}

	private static void sidesInfo(CommandContext<CommandSourceStack> c) {
		String lang = Lang.of(c.getSource());
		java.util.List<String> start = new java.util.ArrayList<>(), end = new java.util.ArrayList<>();
		for (Team t : data().activeTeams()) (data().atStart(t) ? start : end).add(Lang.str(lang, t.key));
		String none = Lang.str(lang, "team.none");
		ok(c, "cmd.sides", start.isEmpty() ? none : String.join(", ", start), end.isEmpty() ? none : String.join(", ", end));
	}

	private static int setSide(CommandContext<CommandSourceStack> c, Team t, boolean start) {
		if (data().breakthrough()) return fail(c, "cmd.btSides");
		data().setStart(t, start);
		Game.INSTANCE.save();
		sidesInfo(c);
		return 1;
	}

	private static int join(CommandContext<CommandSourceStack> c, Team t) {
		ServerPlayer p = c.getSource().getPlayer();
		if (p == null) return fail(c, "cmd.notPlayer");
		if (t != null && !data().isActive(t)) return fail(c, "cmd.team.disabled", Lang.str(Lang.of(p), t.key));
		Game.INSTANCE.setTeam(p, t);
		String lang = Lang.of(p);
		p.sendSystemMessage(t == null ? Lang.comp(lang, "cmd.left") : Lang.comp(lang, "cmd.joined", t.display(lang)));
		return 1;
	}

	public static void register(CommandDispatcher<CommandSourceStack> d) {
		LiteralArgumentBuilder<CommandSourceStack> cap = Commands.literal("cappoint")
				.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS));

		cap.then(Commands.literal("create").then(Commands.argument("name", StringArgumentType.string()).executes(Cmds::create)));
		cap.then(Commands.literal("remove").then(pointArg().executes(Cmds::remove)));
		cap.then(Commands.literal("list").executes(Cmds::list));
		cap.then(Commands.literal("rename").then(pointArg().then(Commands.argument("new", StringArgumentType.string()).executes(Cmds::rename))));
		cap.then(Commands.literal("center").then(pointArg().executes(Cmds::center)));
		cap.then(Commands.literal("move").then(pointArg()
				.then(Commands.literal("earlier").executes(c -> move(c, -1)))
				.then(Commands.literal("later").executes(c -> move(c, 1)))));
		cap.then(Commands.literal("edge").then(pointArg()
				.then(Commands.literal("pos1").executes(c -> edge(c, 1, null))
						.then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(c -> edge(c, 1, BlockPosArgument.getBlockPos(c, "pos")))))
				.then(Commands.literal("pos2").executes(c -> edge(c, 2, null))
						.then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(c -> edge(c, 2, BlockPosArgument.getBlockPos(c, "pos")))))));
		cap.then(Commands.literal("shape").then(pointArg()
				.then(Commands.literal("box").executes(x -> shape(x, false)))
				.then(Commands.literal("polygon").executes(x -> shape(x, true)))));
		cap.then(Commands.literal("vertex").then(pointArg()
				.then(Commands.literal("add").executes(x -> vertexAdd(x, null))
						.then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(x -> vertexAdd(x, BlockPosArgument.getBlockPos(x, "pos")))))
				.then(Commands.literal("remove").then(Commands.argument("index", IntegerArgumentType.integer(1)).executes(x -> vertexRemove(x, IntegerArgumentType.getInteger(x, "index") - 1))))
				.then(Commands.literal("list").executes(x -> vertexList(x)))
				.then(Commands.literal("clear").executes(x -> vertexClear(x)))));
		cap.then(Commands.literal("preview").executes(Cmds::preview));
		cap.then(Commands.literal("outline").then(pointArg()
				.then(Commands.literal("add").executes(x -> outlineAdd(x, null))
						.then(Commands.argument("y", IntegerArgumentType.integer(-2048, 4096)).executes(x -> outlineAdd(x, IntegerArgumentType.getInteger(x, "y")))))
				.then(Commands.literal("remove").executes(x -> outlineRemove(x, null))
						.then(Commands.argument("y", IntegerArgumentType.integer(-2048, 4096)).executes(x -> outlineRemove(x, IntegerArgumentType.getInteger(x, "y")))))
				.then(Commands.literal("clear").executes(x -> outlineClear(x)))
				.then(Commands.literal("list").executes(x -> outlineList(x)))));
		cap.then(Commands.literal("height").then(pointArg()
				.then(Commands.argument("min", IntegerArgumentType.integer(-2048, 2048))
						.then(Commands.argument("max", IntegerArgumentType.integer(-2048, 2048)).executes(Cmds::height)))));
		d.register(cap);

		// /frontline itself is open to everybody (menu, join); every other subcommand needs operator rights
		LiteralArgumentBuilder<CommandSourceStack> fl = Commands.literal("frontline");

		fl.then(Commands.literal("join")
				.then(Commands.literal("red").executes(x -> join(x, Team.RED)))
				.then(Commands.literal("blue").executes(x -> join(x, Team.BLUE)))
				.then(Commands.literal("yellow").executes(x -> join(x, Team.YELLOW)))
				.then(Commands.literal("green").executes(x -> join(x, Team.GREEN)))
				.then(Commands.literal("leave").executes(x -> join(x, null))));
		fl.then(adminLit("reload").executes(c -> {
			if (!Game.INSTANCE.reloadWorld()) return fail(c, "cmd.reload.missing");
			ok(c, "cmd.reload.done", data().points.size());
			return 1;
		}));
		fl.then(adminLit("teamcount").then(Commands.argument("count", IntegerArgumentType.integer(2, 4)).executes(x -> {
			Game.INSTANCE.setTeamCount(IntegerArgumentType.getInteger(x, "count"));
			ok(x, "cmd.teamCount", data().teamCount);
			return 1;
		})));
		fl.then(adminLit("start").executes(Cmds::start));
		fl.then(adminLit("stop").executes(c -> { Game.INSTANCE.stop(); return 1; }));
		fl.then(adminLit("pause").executes(c -> { Game.INSTANCE.pause(); return 1; }));
		fl.then(adminLit("resume").executes(c -> { Game.INSTANCE.resume(); return 1; }));
		fl.then(Commands.literal("menu").executes(c -> {
			ServerPlayer p = c.getSource().getPlayer();
			if (p == null) return fail(c, "cmd.notPlayer");
			FrontlineMenu.open(p);
			return 1;
		}));
		fl.then(adminLit("swap").executes(c -> {
			Game.INSTANCE.swapSides();
			sidesInfo(c);
			return 1;
		}));
		fl.then(adminLit("mode")
				.then(Commands.literal("frontline").executes(x -> setMode(x, false)))
				.then(Commands.literal("breakthrough").executes(x -> setMode(x, true))));
		fl.then(adminLit("attacker")
				.then(Commands.literal("red").executes(x -> setAttacker(x, Team.RED)))
				.then(Commands.literal("blue").executes(x -> setAttacker(x, Team.BLUE))));
		fl.then(adminLit("timelimit").then(Commands.argument("minutes", IntegerArgumentType.integer(0, 180)).executes(x -> {
			Game.INSTANCE.setTimeLimit(IntegerArgumentType.getInteger(x, "minutes"));
			ok(x, "cmd.timelimit", timeText(Lang.of(x.getSource()), data().breakthroughMinutes));
			return 1;
		})));
		LiteralArgumentBuilder<CommandSourceStack> side = adminLit("side");
		for (Team t : Team.values()) {
			side.then(Commands.literal(t.name().toLowerCase())
					.then(Commands.literal("start").executes(c -> setSide(c, t, true)))
					.then(Commands.literal("end").executes(c -> setSide(c, t, false))));
		}
		fl.then(side);
		fl.then(adminLit("time")
				.then(Commands.literal("capture").then(Commands.argument("seconds", IntegerArgumentType.integer(1, 3600)).executes(c -> {
					data().captureSeconds = IntegerArgumentType.getInteger(c, "seconds");
					Game.INSTANCE.save();
					ok(c, "cmd.time", "capture", data().captureSeconds);
					return 1;
				})))
				.then(Commands.literal("hold").then(Commands.argument("seconds", IntegerArgumentType.integer(1, 3600)).executes(c -> {
					data().holdSeconds = IntegerArgumentType.getInteger(c, "seconds");
					Game.INSTANCE.save();
					ok(c, "cmd.time", "hold", data().holdSeconds);
					return 1;
				}))));
		fl.then(adminLit("team")
				.then(Commands.literal("red").then(Commands.argument("targets", EntityArgument.players()).executes(c -> team(c, Team.RED))))
				.then(Commands.literal("blue").then(Commands.argument("targets", EntityArgument.players()).executes(c -> team(c, Team.BLUE))))
				.then(Commands.literal("yellow").then(Commands.argument("targets", EntityArgument.players()).executes(c -> team(c, Team.YELLOW))))
				.then(Commands.literal("green").then(Commands.argument("targets", EntityArgument.players()).executes(c -> team(c, Team.GREEN))))
				.then(Commands.literal("none").then(Commands.argument("targets", EntityArgument.players()).executes(c -> team(c, null))))
				.then(Commands.literal("auto").executes(c -> {
					int n = Game.INSTANCE.autoBalance();
					ok(c, "cmd.teamAuto", n);
					return n;
				})));
		fl.then(adminLit("preset")
				.then(Commands.literal("save").then(Commands.argument("preset", StringArgumentType.word()).executes(c -> {
					String n = StringArgumentType.getString(c, "preset");
					if (!Storage.savePreset(data(), n)) return fail(c, "cmd.preset.error");
					ok(c, "cmd.preset.saved", n);
					return 1;
				})))
				.then(Commands.literal("load").then(Commands.argument("preset", StringArgumentType.word()).suggests(PRESETS).executes(c -> {
					String n = StringArgumentType.getString(c, "preset");
					if (!loadPreset(n)) return fail(c, "cmd.preset.missing", n);
					ok(c, "cmd.preset.loaded", n);
					return 1;
				})))
				.then(Commands.literal("delete").then(Commands.argument("preset", StringArgumentType.word()).suggests(PRESETS).executes(c -> {
					String n = StringArgumentType.getString(c, "preset");
					if (!Storage.deletePreset(n)) return fail(c, "cmd.preset.missing", n);
					ok(c, "cmd.preset.deleted", n);
					return 1;
				})))
				.then(Commands.literal("list").executes(c -> {
					ok(c, "cmd.preset.list", String.join(", ", Storage.listPresets()));
					return 1;
				})));
		d.register(fl);
	}

	public static boolean loadPreset(String name) {
		Data p = Storage.loadPreset(name);
		if (p == null) return false;
		Game.INSTANCE.stop();
		Game.INSTANCE.data.copySetupFrom(p);
		Game.INSTANCE.save();
		return true;
	}

	private static int create(CommandContext<CommandSourceStack> c) {
		String name = StringArgumentType.getString(c, "name");
		if (data().find(name) != null) return fail(c, "cmd.exists", name);
		data().points.add(new CapPoint(name));
		if (data().center == null) data().center = name;
		Game.INSTANCE.save();
		ok(c, "cmd.created", name);
		return 1;
	}

	private static int remove(CommandContext<CommandSourceStack> c) {
		String name = StringArgumentType.getString(c, "name");
		CapPoint p = data().find(name);
		if (p == null) return fail(c, "cmd.unknown", name);
		Game.INSTANCE.stop();
		data().points.remove(p);
		if (data().center != null && data().center.equalsIgnoreCase(p.name)) data().center = null;
		Game.INSTANCE.save();
		ok(c, "cmd.removed", p.name);
		return 1;
	}

	private static int list(CommandContext<CommandSourceStack> c) {
		String lang = Lang.of(c.getSource());
		Data d = data();
		ok(c, "cmd.list.header", d.points.size());
		int center = d.centerIndex();
		for (int i = 0; i < d.points.size(); i++) {
			CapPoint p = d.points.get(i);
			String mark = i == center ? Lang.str(lang, "cmd.list.center") : "";
			String state = p.complete() ? "" : Lang.str(lang, "cmd.list.incomplete");
			ok(c, "cmd.list.entry", i + 1, p.name, mark, state);
		}
		return d.points.size();
	}

	private static int rename(CommandContext<CommandSourceStack> c) {
		String name = StringArgumentType.getString(c, "name");
		String nn = StringArgumentType.getString(c, "new");
		CapPoint p = data().find(name);
		if (p == null) return fail(c, "cmd.unknown", name);
		String old = p.name;
		String err = Game.INSTANCE.rename(p, nn);
		if (err != null) return fail(c, err, nn);
		ok(c, "cmd.rename", old, nn);
		return 1;
	}

	private static int center(CommandContext<CommandSourceStack> c) {
		String name = StringArgumentType.getString(c, "name");
		CapPoint p = data().find(name);
		if (p == null) return fail(c, "cmd.unknown", name);
		data().center = p.name;
		Game.INSTANCE.save();
		ok(c, "cmd.center", p.name);
		return 1;
	}

	private static int move(CommandContext<CommandSourceStack> c, int delta) {
		String name = StringArgumentType.getString(c, "name");
		CapPoint p = data().find(name);
		if (p == null) return fail(c, "cmd.unknown", name);
		Game.INSTANCE.movePoint(data().points.indexOf(p), delta);
		ok(c, "cmd.moved", p.name, data().points.indexOf(p) + 1);
		return 1;
	}

	private static CapPoint pointOf(CommandContext<CommandSourceStack> c) {
		return data().find(StringArgumentType.getString(c, "name"));
	}

	private static int shape(CommandContext<CommandSourceStack> c, boolean polygon) {
		CapPoint p = pointOf(c);
		if (p == null) return fail(c, "cmd.unknown", StringArgumentType.getString(c, "name"));
		Game.INSTANCE.stop();
		p.setShape(polygon);
		Game.INSTANCE.save();
		ok(c, "cmd.shape", p.name, Lang.str(Lang.of(c.getSource()), polygon ? "shape.polygon" : "shape.box"));
		return 1;
	}

	private static int vertexAdd(CommandContext<CommandSourceStack> c, BlockPos pos) {
		CapPoint p = pointOf(c);
		if (p == null) return fail(c, "cmd.unknown", StringArgumentType.getString(c, "name"));
		if (!p.polygon()) p.setShape(true);
		BlockPos bp = pos != null ? pos : BlockPos.containing(c.getSource().getPosition());
		p.addVertex(bp.getX(), bp.getY(), bp.getZ(), c.getSource().getLevel().dimension().toString());
		Game.INSTANCE.save();
		ok(c, "cmd.vertex.added", p.name, p.verts.size(), bp.getX() + " " + bp.getY() + " " + bp.getZ());
		return 1;
	}

	private static int vertexRemove(CommandContext<CommandSourceStack> c, int index) {
		CapPoint p = pointOf(c);
		if (p == null) return fail(c, "cmd.unknown", StringArgumentType.getString(c, "name"));
		if (!p.removeVertex(index)) return fail(c, "cmd.vertex.missing", index + 1);
		Game.INSTANCE.save();
		ok(c, "cmd.vertex.removed", p.name, index + 1);
		return 1;
	}

	private static int vertexList(CommandContext<CommandSourceStack> c) {
		CapPoint p = pointOf(c);
		if (p == null) return fail(c, "cmd.unknown", StringArgumentType.getString(c, "name"));
		if (!p.polygon() || p.verts == null || p.verts.isEmpty()) return fail(c, "cmd.vertex.empty", p.name);
		ok(c, "cmd.vertex.list", p.name, p.verts.size());
		for (int i = 0; i < p.verts.size(); i++) {
			int[] v = p.verts.get(i);
			ok(c, "cmd.vertex.list.item", i + 1, v[0] + " " + v[1] + " " + v[2]);
		}
		return 1;
	}

	private static int preview(CommandContext<CommandSourceStack> c) {
		if (!(c.getSource().getEntity() instanceof net.minecraft.server.level.ServerPlayer sp)) return fail(c, "cmd.playerOnly");
		java.util.Set<java.util.UUID> off = Game.INSTANCE.previewOff;
		boolean on = off.remove(sp.getUUID());
		if (!on) off.add(sp.getUUID());
		ok(c, "cmd.preview", Lang.str(Lang.of(c.getSource()), on ? "value.on" : "value.off"));
		return 1;
	}

	private static int vertexClear(CommandContext<CommandSourceStack> c) {
		CapPoint p = pointOf(c);
		if (p == null) return fail(c, "cmd.unknown", StringArgumentType.getString(c, "name"));
		p.clearVertices();
		Game.INSTANCE.save();
		ok(c, "cmd.vertex.cleared", p.name);
		return 1;
	}

	private static String outlineText(CapPoint p) {
		if (p.outlineYs == null || p.outlineYs.isEmpty()) return "-";
		StringBuilder b = new StringBuilder();
		for (int y : p.outlineYs) b.append(b.length() == 0 ? "" : ", ").append(y);
		return b.toString();
	}

	private static int outlineAdd(CommandContext<CommandSourceStack> c, Integer y) {
		CapPoint p = pointOf(c);
		if (p == null) return fail(c, "cmd.unknown", StringArgumentType.getString(c, "name"));
		int yy = y != null ? y : BlockPos.containing(c.getSource().getPosition()).getY();
		if (!p.addOutlineLevel(yy)) return fail(c, "cmd.outline.exists", p.name, yy);
		Game.INSTANCE.save();
		ok(c, "cmd.outline.added", p.name, yy, outlineText(p));
		return 1;
	}

	private static int outlineRemove(CommandContext<CommandSourceStack> c, Integer y) {
		CapPoint p = pointOf(c);
		if (p == null) return fail(c, "cmd.unknown", StringArgumentType.getString(c, "name"));
		if (!p.removeOutlineLevel(y)) return fail(c, "cmd.outline.none", p.name);
		Game.INSTANCE.save();
		ok(c, "cmd.outline.removed", p.name, outlineText(p));
		return 1;
	}

	private static int outlineClear(CommandContext<CommandSourceStack> c) {
		CapPoint p = pointOf(c);
		if (p == null) return fail(c, "cmd.unknown", StringArgumentType.getString(c, "name"));
		p.outlineYs = null;
		Game.INSTANCE.save();
		ok(c, "cmd.outline.cleared", p.name);
		return 1;
	}

	private static int outlineList(CommandContext<CommandSourceStack> c) {
		CapPoint p = pointOf(c);
		if (p == null) return fail(c, "cmd.unknown", StringArgumentType.getString(c, "name"));
		ok(c, "cmd.outline.list", p.name, outlineText(p));
		return 1;
	}

	private static int height(CommandContext<CommandSourceStack> c) {
		CapPoint p = pointOf(c);
		if (p == null) return fail(c, "cmd.unknown", StringArgumentType.getString(c, "name"));
		if (!p.polygon()) return fail(c, "cmd.height.box", p.name);
		int a = IntegerArgumentType.getInteger(c, "min"), b = IntegerArgumentType.getInteger(c, "max");
		p.yMin = Math.min(a, b);
		p.yMax = Math.max(a, b);
		Game.INSTANCE.save();
		ok(c, "cmd.height", p.name, p.yMin, p.yMax);
		return 1;
	}

	private static int edge(CommandContext<CommandSourceStack> c, int which, BlockPos pos) {
		String name = StringArgumentType.getString(c, "name");
		CapPoint p = data().find(name);
		if (p == null) return fail(c, "cmd.unknown", name);
		if (p.polygon()) return fail(c, "cmd.edge.polygon", p.name);
		BlockPos bp = pos != null ? pos : BlockPos.containing(c.getSource().getPosition());
		int[] v = new int[]{bp.getX(), bp.getY(), bp.getZ()};
		if (which == 1) p.p1 = v;
		else p.p2 = v;
		p.dim = c.getSource().getLevel().dimension().toString();
		Game.INSTANCE.save();
		ok(c, "cmd.edge", p.name, which, bp.getX() + " " + bp.getY() + " " + bp.getZ());
		return 1;
	}

	private static int start(CommandContext<CommandSourceStack> c) {
		String[] err = Game.INSTANCE.start();
		if (err != null) return fail(c, err[0], err[1]);
		return 1;
	}

	private static int team(CommandContext<CommandSourceStack> c, Team t) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
		Collection<ServerPlayer> players = EntityArgument.getPlayers(c, "targets");
		String lang = Lang.of(c.getSource());
		if (t != null && !data().isActive(t)) return fail(c, "cmd.team.disabled", Lang.str(lang, t.key));
		for (ServerPlayer p : players) Game.INSTANCE.setTeam(p, t);
		Component tn = t == null ? Component.literal(Lang.str(lang, "team.none")) : t.display(lang);
		ok(c, "cmd.team", players.size(), tn);
		return players.size();
	}
}
