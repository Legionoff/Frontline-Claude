package dev.frontline.respawn;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class RespawnMod implements ModInitializer {
	public static final String MOD_ID = "frontline_respawn";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		RLang.load();

		// the (rebindable) client key: operators get the control center, players on the deploy screen their class menu
		PayloadTypeRegistry.serverboundPlay().register(OpenMenuPayload.TYPE, OpenMenuPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(OpenMenuPayload.TYPE, (payload, context) -> {
			ServerPlayer p = context.player();
			if (AdminMenu.canUse(p)) AdminMenu.open(p);
			else if (Deploy.INSTANCE.isDeploying(p)) DeployMenu.open(p);
			else p.sendSystemMessage(RLang.comp(RLang.of(p), "menu.noAccess"));
		});

		// rename prompt of the class page
		ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) ->
				!AdminMenu.onChat(sender, message.signedContent()));

		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> RCmds.register(dispatcher));

		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			Deploy.INSTANCE.onStart(server);
			// self test of the item (de)serialization used for classes
			ItemStack test = new ItemStack(Items.APPLE, 3);
			ItemStack back = ItemIO.decode(server, ItemIO.encode(server, test));
			LOGGER.info("Item codec self test: {}", back.getItem() == Items.APPLE && back.getCount() == 3 ? "ok" : "FAILED");
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> Deploy.INSTANCE.onStop());
		ServerTickEvents.END_SERVER_TICK.register(server -> Deploy.INSTANCE.tick());

		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
			if (!alive) Deploy.INSTANCE.onRespawn(newPlayer);
		});
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> Deploy.INSTANCE.onJoin(handler.getPlayer()));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> Deploy.INSTANCE.onDisconnect(handler.getPlayer()));

		// the compass / nether star on the deploy screen stand in for the menu and the DEPLOY button
		UseItemCallback.EVENT.register((player, level, hand) -> {
			if (player instanceof ServerPlayer sp && Deploy.INSTANCE.onUse(sp, player.getItemInHand(hand))) {
				return InteractionResult.SUCCESS;
			}
			return InteractionResult.PASS;
		});

		LOGGER.info("Frontline Respawn loaded");
	}
}
