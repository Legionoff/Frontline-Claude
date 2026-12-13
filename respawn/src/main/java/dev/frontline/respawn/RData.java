package dev.frontline.respawn;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class RData {
	public static final String INSTANT = "INSTANT";
	public static final String OBSERVER = "OBSERVER";

	/** INSTANT: respawn straight at the team spawn with the chosen class; OBSERVER: observation point + deploy screen after death */
	public String respawnMode = INSTANT;
	/** seconds after spawning in which a newly chosen class is applied at once (later it counts after the next death) */
	public int changeWindowSeconds = 15;
	/** true: players without a team get the team menu while a round runs */
	public boolean askTeam = true;

	public boolean instant() {
		return !OBSERVER.equalsIgnoreCase(respawnMode);
	}

	/** where dead players watch the battlefield from (observation mode) */
	public Pos observer;
	/** team name (RED..) -> sector name -> spawn points */
	public Map<String, Map<String, List<Pos>>> spawns = new LinkedHashMap<>();
	public List<ClassDef> classes = new ArrayList<>();

	/** seconds a player has to stay on the deploy screen before the DEPLOY button works */
	public int deploySeconds = 0;
	/** seconds of full damage immunity after deploying */
	public int protectSeconds = 3;
	/** true: only while a Frontline round is running or paused */
	public boolean onlyInRound = true;
	/** true: everybody who has a team goes to the deploy screen when a round starts */
	public boolean deployAtRoundStart = true;
	/** true: the class a player used last is preselected on the deploy screen */
	public boolean rememberClass = true;
	/** true: players on the deploy screen do not count on capture points */
	public boolean ignoreInCapture = true;

	/** player UUID -> class name last used */
	public Map<String, String> lastClass = new HashMap<>();
	/** players that are on the deploy screen (survives restarts) -> where to put them back if the round ends meanwhile */
	public Map<String, Pos> deploying = new HashMap<>();

	public ClassDef findClass(String name) {
		if (name == null) return null;
		for (ClassDef c : classes) if (c.name.equalsIgnoreCase(name)) return c;
		return null;
	}

	public List<Pos> spawnList(String team, String sector, boolean create) {
		Map<String, List<Pos>> m = spawns.get(team);
		if (m == null) {
			if (!create) return null;
			m = new LinkedHashMap<>();
			spawns.put(team, m);
		}
		for (Map.Entry<String, List<Pos>> e : m.entrySet()) {
			if (e.getKey().equalsIgnoreCase(sector)) return e.getValue();
		}
		if (!create) return null;
		List<Pos> l = new ArrayList<>();
		m.put(sector, l);
		return l;
	}
}
