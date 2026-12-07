package dev.frontline;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class Data {
	public int captureSeconds = 60;
	public int holdSeconds = 60;
	/** true: red starts at point #1 and pushes toward the last point, blue the opposite way. */
	public boolean redPushesUp = true;
	/** rollback speed of an abandoned capture / hold bar, relative to the fill speed */
	public double captureDecay = 0.5;
	public double holdDecay = 0.5;
	/** extra multiplier for the rollback while the enemy has the numerical superiority */
	public double rollbackAccel = 2.0;
	/** how many teams take part (2..4): Red, Blue, then Yellow, Green */
	public int teamCount = 2;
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
		captureDecay = p.captureDecay;
		holdDecay = p.holdDecay;
		rollbackAccel = p.rollbackAccel;
		teamCount = Math.max(2, Math.min(4, p.teamCount));
	}

	public boolean isActive(Team t) {
		return t != null && t.ordinal() < Math.max(2, Math.min(4, teamCount));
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
