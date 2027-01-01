package dev.frontline;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class Data {
	public int captureSeconds = 60;
	public int holdSeconds = 60;
	/** true: red starts at point #1 and pushes toward the last point, blue the opposite way. */
	public boolean redPushesUp = true; // legacy, only used once to migrate old files to startTeams
	/** Teams whose base is at the START of the line (first point): they push toward the last point. Others push toward the first. */
	public List<String> startTeams;
	/** rollback speed of an abandoned capture / hold bar, relative to the fill speed */
	public double captureDecay = 0.5;
	public double holdDecay = 0.5;
	/** extra multiplier for the rollback while the enemy has the numerical superiority */
	public double rollbackAccel = 2.0;
	/** how many teams take part (2..4): Red, Blue, then Yellow, Green */
	public int teamCount = 2;
	/** outline: how many lines are drawn above each other (1 = bottom only) and the spacing in blocks (0 = spread evenly up to the top) */
	public int outlineLevels = 1;
	public int outlineStep = 0;
	/** FRONTLINE (tug-of-war) or BREAKTHROUGH (attackers take the defenders' points one by one, Red vs Blue only) */
	public String mode = "FRONTLINE";
	/** Breakthrough: the attacking team (RED or BLUE); the attackers' base is at the start of the line. */
	public String attacker = "RED";
	/** Breakthrough: defenders win when this many minutes pass (0 = no limit) */
	public int breakthroughMinutes = 0;
	public String center;
	public List<CapPoint> points = new ArrayList<>();
	/** player UUID -> team name */
	public Map<String, String> teams = new HashMap<>();

	/** Copies everything that describes the map setup (not the teams). */
	public void copySetupFrom(Data p) {
		points = p.points;
		center = p.center;
		captureSeconds = p.captureSeconds;
		holdSeconds = p.holdSeconds;
		redPushesUp = p.redPushesUp;
		startTeams = p.startTeams == null ? null : new ArrayList<>(p.startTeams);
		captureDecay = p.captureDecay;
		holdDecay = p.holdDecay;
		rollbackAccel = p.rollbackAccel;
		teamCount = Math.max(2, Math.min(4, p.teamCount));
		outlineLevels = Math.max(1, Math.min(8, p.outlineLevels));
		outlineStep = Math.max(0, Math.min(32, p.outlineStep));
		mode = p.mode == null ? "FRONTLINE" : p.mode;
		attacker = p.attacker == null ? "RED" : p.attacker;
		breakthroughMinutes = Math.max(0, p.breakthroughMinutes);
	}

	public boolean breakthrough() {
		return "BREAKTHROUGH".equalsIgnoreCase(mode);
	}

	public Team attackerTeam() {
		return Team.parse(attacker) == Team.BLUE ? Team.BLUE : Team.RED;
	}

	public Team defenderTeam() {
		return attackerTeam() == Team.RED ? Team.BLUE : Team.RED;
	}

	private void ensureSides() {
		if (startTeams != null) return;
		startTeams = new ArrayList<>();
		startTeams.add((redPushesUp ? Team.RED : Team.BLUE).name());
		startTeams.add((redPushesUp ? Team.YELLOW : Team.GREEN).name());
	}

	/** true: the team's base is at the first point and it pushes toward the last point. */
	public boolean atStart(Team t) {
		if (breakthrough()) return t == attackerTeam(); // attackers always start at the first point
		ensureSides();
		return startTeams.contains(t.name());
	}

	public void setStart(Team t, boolean start) {
		ensureSides();
		startTeams.remove(t.name());
		if (start) startTeams.add(t.name());
	}

	public boolean isActive(Team t) {
		if (t == null) return false;
		if (breakthrough()) return t == Team.RED || t == Team.BLUE; // Breakthrough is always Red vs Blue
		return t.ordinal() < Math.max(2, Math.min(4, teamCount));
	}

	public List<Team> activeTeams() {
		List<Team> l = new ArrayList<>();
		for (Team t : Team.values()) if (isActive(t)) l.add(t);
		return l;
	}

	public CapPoint find(String name) {
		for (CapPoint p : points) if (p.name.equalsIgnoreCase(name)) return p;
		return null;
	}

	public int centerIndex() {
		if (center != null) {
			for (int i = 0; i < points.size(); i++) if (points.get(i).name.equalsIgnoreCase(center)) return i;
		}
		return points.isEmpty() ? 0 : points.size() / 2;
	}
}
