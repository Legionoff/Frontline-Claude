package dev.frontline.respawn;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.frontline.Lang;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Server-side translations (en/ru/de/uk); the language is the one Frontline picks from the player's client. */
public final class RLang {
	private static final Map<String, String> FILES = Map.of("en", "en_us", "ru", "ru_ru", "de", "de_de", "uk", "uk_ua");
	private static final Map<String, Map<String, String>> TABLES = new HashMap<>();

	private RLang() {}

	public static void load() {
		for (Map.Entry<String, String> f : FILES.entrySet()) {
			Map<String, String> table = new HashMap<>();
			String path = "/assets/frontline_respawn/lang/" + f.getValue() + ".json";
			try (InputStream in = RLang.class.getResourceAsStream(path)) {
				if (in != null) {
					JsonObject obj = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
					for (Map.Entry<String, JsonElement> e : obj.entrySet()) table.put(e.getKey(), e.getValue().getAsString());
				}
			} catch (Exception ex) {
				RespawnMod.LOGGER.error("Failed to load language {}", f.getKey(), ex);
			}
			TABLES.put(f.getKey(), table);
		}
	}

	public static String of(ServerPlayer p) {
		return Lang.of(p);
	}

	public static String raw(String lang, String key) {
		Map<String, String> t = TABLES.get(lang);
		String v = t == null ? null : t.get(key);
		if (v == null) {
			Map<String, String> en = TABLES.get("en");
			v = en == null ? null : en.get(key);
		}
		return v == null ? key : v;
	}

	/** Replaces each %s with the next argument (Components keep their style). */
	public static MutableComponent comp(String lang, String key, Object... args) {
		String pattern = raw(lang, key);
		MutableComponent out = Component.empty();
		int from = 0;
		int arg = 0;
		while (true) {
			int i = pattern.indexOf("%s", from);
			if (i < 0) break;
			if (i > from) out.append(Component.literal(pattern.substring(from, i)));
			Object a = arg < args.length ? args[arg++] : "";
			out.append(a instanceof Component c ? c : Component.literal(String.valueOf(a)));
			from = i + 2;
		}
		if (from < pattern.length()) out.append(Component.literal(pattern.substring(from)));
		return out;
	}

	public static String str(String lang, String key, Object... args) {
		return comp(lang, key, args).getString();
	}
}
