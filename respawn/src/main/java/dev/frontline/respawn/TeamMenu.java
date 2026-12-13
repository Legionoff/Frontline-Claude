package dev.frontline.respawn;

import dev.frontline.Game;
import dev.frontline.Team;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.item.Items;

import java.util.List;

/** Team choice for players: shown at the start of a round to everybody who has no team yet (and via the menu key). */
public final class TeamMenu extends ChestMenu {
	private final ServerPlayer viewer;
	private final Container container;

	private TeamMenu(int id, Inventory inv, Container container, ServerPlayer viewer) {
		super(MenuType.GENERIC_9x3, id, inv, container, 3);
		this.container = container;
		this.viewer = viewer;
		refresh();
	}

	public static void open(ServerPlayer p) {
		String lang = RLang.of(p);
		p.openMenu(new SimpleMenuProvider(
				(id, inv, player) -> new TeamMenu(id, inv, new SimpleContainer(27), p),
				RLang.comp(lang, "title.teamPick")));
	}

	private static ItemLike banner(Team t) {
		if (t == Team.RED) return Items.BANNER.red();
		if (t == Team.BLUE) return Items.BANNER.blue();
		if (t == Team.YELLOW) return Items.BANNER.yellow();
		if (t == Team.GREEN) return Items.BANNER.green();
		return Items.BANNER.white();
	}

	/** slots for 2, 3 or 4 teams */
	private static int[] slots(int n) {
		return switch (n) {
			case 2 -> new int[]{11, 15};
			case 3 -> new int[]{10, 13, 16};
			default -> new int[]{10, 12, 14, 16};
		};
	}

	private void refresh() {
		String lang = RLang.of(viewer);
		for (int i = 0; i < container.getContainerSize(); i++) container.setItem(i, Ui.filler());
		List<Team> teams = Game.INSTANCE.data.activeTeams();
		Team mine = Game.INSTANCE.teamOf(viewer);
		int[] s = slots(teams.size());
		for (int i = 0; i < teams.size() && i < s.length; i++) {
			Team t = teams.get(i);
			boolean on = t == mine;
			container.setItem(s[i], Ui.decorate(new ItemStack(banner(t)), t.display(lang).getString(), t.fmt, on,
					List.of(RLang.str(lang, "team.players", Game.INSTANCE.count(t)), "",
							RLang.str(lang, on ? "team.current" : "team.click"))));
		}
	}

	@Override
	public void clicked(int slotId, int button, ContainerInput input, Player player) {
		if (!(player instanceof ServerPlayer sp)) return;
		if (slotId < 0 || slotId >= container.getContainerSize()) return;
		List<Team> teams = Game.INSTANCE.data.activeTeams();
		int[] s = slots(teams.size());
		for (int i = 0; i < teams.size() && i < s.length; i++) {
			if (s[i] != slotId) continue;
			String lang = RLang.of(sp);
			Team t = teams.get(i);
			Team cur = Game.INSTANCE.teamOf(sp);
			if (cur == t) {
				sp.closeContainer();
			} else if (cur != null && Game.INSTANCE.phase != Game.Phase.STOPPED) {
				sp.sendSystemMessage(RLang.comp(lang, "team.locked"));
			} else {
				Game.INSTANCE.setTeam(sp, t);
				sp.sendSystemMessage(RLang.comp(lang, "team.joined", t.display(lang)));
				sp.closeContainer();
			}
			return;
		}
	}

	@Override
	public ItemStack quickMoveStack(Player player, int index) {
		return ItemStack.EMPTY;
	}

	@Override
	public boolean stillValid(Player player) {
		return true;
	}
}
