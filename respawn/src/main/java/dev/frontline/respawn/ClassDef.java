package dev.frontline.respawn;

import com.google.gson.JsonElement;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** A selectable class: a full inventory snapshot (slots 0-35 inventory, 36-39 boots..helmet, 40 off hand). */
public final class ClassDef {
	public String name;
	/** item shown in the menu; null = first item of the hotbar */
	public JsonElement icon;
	/** inventory slot -> serialized item stack */
	public Map<Integer, JsonElement> items = new TreeMap<>();
	/** names of the teams that may use the class; empty = every team */
	public List<String> teams = new ArrayList<>();

	public ClassDef() {}

	public ClassDef(String name) {
		this.name = name;
	}

	public ClassDef copy(String newName) {
		ClassDef c = new ClassDef(newName);
		c.icon = icon == null ? null : icon.deepCopy();
		for (Map.Entry<Integer, JsonElement> e : items.entrySet()) c.items.put(e.getKey(), e.getValue().deepCopy());
		c.teams = new ArrayList<>(teams);
		return c;
	}

	public boolean allows(dev.frontline.Team t) {
		return teams == null || teams.isEmpty() || (t != null && teams.contains(t.name()));
	}
}
