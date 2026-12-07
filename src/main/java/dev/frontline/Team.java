package dev.frontline;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.BossEvent;

public enum Team {
	RED(ChatFormatting.RED, BossEvent.BossBarColor.RED, 0xFF3030, 0xFF9090, "team.red"),
	BLUE(ChatFormatting.BLUE, BossEvent.BossBarColor.BLUE, 0x3050FF, 0x90B0FF, "team.blue"),
	YELLOW(ChatFormatting.YELLOW, BossEvent.BossBarColor.YELLOW, 0xFFD020, 0xFFE890, "team.yellow"),
	GREEN(ChatFormatting.GREEN, BossEvent.BossBarColor.GREEN, 0x30C030, 0x90E090, "team.green");

	public final ChatFormatting fmt;
	public final BossEvent.BossBarColor barColor;
	public final int fullRgb;
	public final int paleRgb;
	public final String key;

	Team(ChatFormatting fmt, BossEvent.BossBarColor barColor, int fullRgb, int paleRgb, String key) {
		this.fmt = fmt;
		this.barColor = barColor;
		this.fullRgb = fullRgb;
		this.paleRgb = paleRgb;
		this.key = key;
	}

	/** Translation key of the "join this team" button. */
	public String joinKey() {
		String n = name();
		return "item.join" + n.charAt(0) + n.substring(1).toLowerCase();
	}

	/**
	 * Direction in which this team pushes the front. Red and Yellow share a direction, Blue and Green the opposite one;
	 * {@code redUp} says whether the Red/Yellow side pushes toward the last point.
	 */
	public boolean pushesUp(boolean redUp) {
		return (this == RED || this == YELLOW) == redUp;
	}

	public MutableComponent display(String lang) {
		return Lang.comp(lang, key).withStyle(fmt);
	}

	public static Team parse(String s) {
		if (s == null) return null;
		for (Team t : values()) if (t.name().equalsIgnoreCase(s)) return t;
		return null;
	}
}
