package dev.frontline.respawn;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Locale;

/** A position with rotation inside a dimension (the dimension is stored the same way Frontline stores it). */
public final class Pos {
	public String dim;
	public double x, y, z;
	public float yaw, pitch;

	public Pos() {}

	public Pos(String dim, double x, double y, double z, float yaw, float pitch) {
		this.dim = dim;
		this.x = x;
		this.y = y;
		this.z = z;
		this.yaw = yaw;
		this.pitch = pitch;
	}

	public static Pos of(ServerPlayer p) {
		return new Pos(p.level().dimension().toString(), p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot());
	}

	public ServerLevel level(MinecraftServer server) {
		for (ServerLevel l : server.getAllLevels()) {
			if (l.dimension().toString().equals(dim)) return l;
		}
		return null;
	}

	public String text() {
		return String.format(Locale.ROOT, "%.1f %.1f %.1f", x, y, z);
	}
}
