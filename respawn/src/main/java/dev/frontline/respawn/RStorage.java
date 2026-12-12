package dev.frontline.respawn;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Everything lives in the world folder, so copying the world to a server brings the setup along. */
public final class RStorage {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private RStorage() {}

	private static Path file(MinecraftServer s) {
		return s.getWorldPath(LevelResource.ROOT).resolve("frontline_respawn.json");
	}

	public static RData load(MinecraftServer s) {
		Path f = file(s);
		try {
			if (Files.exists(f)) {
				RData d = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), RData.class);
				if (d != null) return d;
			}
		} catch (Exception e) {
			RespawnMod.LOGGER.error("Could not read frontline_respawn.json", e);
		}
		return new RData();
	}

	public static void save(MinecraftServer s, RData d) {
		try {
			Files.writeString(file(s), GSON.toJson(d), StandardCharsets.UTF_8);
		} catch (Exception e) {
			RespawnMod.LOGGER.error("Could not write frontline_respawn.json", e);
		}
	}
}
