package net.mongomatto.cordlog;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.mongomatto.cordlog.command.CordLogCommand;
import net.mongomatto.cordlog.config.CordLogConfig;
import net.mongomatto.cordlog.data.CordEntry;
import net.mongomatto.cordlog.data.CordStore;
import net.mongomatto.cordlog.hud.CoordinateHud;
import org.lwjgl.glfw.GLFW;

/**
 * Client entrypoint: registers key bindings, the {@code /cordlog} command, the HUD and
 * the world join/leave handling.
 */
public class CordLogClient implements ClientModInitializer {
	private static final String KEY_CATEGORY = "key.category.cord-log";

	private static CordLogConfig config;
	private static CordStore store;

	private static KeyBinding logKey;
	private static KeyBinding hudKey;
	private static KeyBinding listKey;

	private boolean wasDead;

	@Override
	public void onInitializeClient() {
		config = CordLogConfig.load();

		logKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.cord-log.log", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, KEY_CATEGORY));
		hudKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.cord-log.toggle_hud", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_H, KEY_CATEGORY));
		listKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.cord-log.list", InputUtil.Type.KEYSYM, InputUtil.UNKNOWN_KEY.getCode(), KEY_CATEGORY));

		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			store = CordStore.openForCurrentWorld(client);
			wasDead = false;
			CordLog.LOGGER.info("Using coordinate log {}", store.file());
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> store = null);

		ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
		HudRenderCallback.EVENT.register(CoordinateHud::render);
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> CordLogCommand.register(dispatcher));

		CordLog.LOGGER.info("Cord Log loaded");
	}

	private void onTick(MinecraftClient client) {
		ClientPlayerEntity player = client.player;

		while (logKey.wasPressed()) {
			if (player != null) {
				logCurrentPosition(null);
			}
		}
		while (hudKey.wasPressed()) {
			toggleHud();
		}
		while (listKey.wasPressed()) {
			if (player != null) {
				CordLogCommand.sendList(1);
			}
		}

		if (player == null) {
			wasDead = false;
			return;
		}

		boolean dead = player.isDead();
		if (dead && !wasDead && config.logDeaths) {
			logDeath(player);
		}
		wasDead = dead;
	}

	private static void logDeath(ClientPlayerEntity player) {
		if (store == null) {
			return;
		}
		BlockPos pos = player.getBlockPos();
		String dimension = player.getWorld().getRegistryKey().getValue().toString();
		// Re-joining a world while on the death screen should not log the same death again.
		boolean duplicate = store.latest()
				.filter(e -> e.isDeath() && e.samePlace(dimension, pos.getX(), pos.getY(), pos.getZ()))
				.isPresent();
		if (duplicate) {
			return;
		}
		CordEntry entry = store.add(new CordEntry(
				Text.translatable("cordlog.default_name.death").getString(),
				dimension, pos.getX(), pos.getY(), pos.getZ(), CordEntry.TYPE_DEATH));
		CordText.chat(Text.translatable("cordlog.death_logged").formatted(Formatting.RED)
				.append(" ")
				.append(CordText.entryLine(entry, null)));
	}

	/**
	 * Logs the player's current position. Returns the new entry, or {@code null} if not in a world.
	 */
	public static CordEntry logCurrentPosition(String name) {
		MinecraftClient client = MinecraftClient.getInstance();
		ClientPlayerEntity player = client.player;
		if (player == null || store == null) {
			return null;
		}
		BlockPos pos = player.getBlockPos();
		String dimension = player.getWorld().getRegistryKey().getValue().toString();
		String entryName = (name == null || name.isBlank())
				? Text.translatable("cordlog.default_name.manual", store.nextId()).getString()
				: name.trim();

		CordEntry entry = store.add(new CordEntry(entryName, dimension, pos.getX(), pos.getY(), pos.getZ(), CordEntry.TYPE_MANUAL));
		CordText.chat(Text.translatable("cordlog.saved").formatted(Formatting.GREEN)
				.append(" ")
				.append(CordText.entryLine(entry, player)));
		client.inGameHud.setOverlayMessage(
				Text.translatable("cordlog.saved_overlay", entry.x, entry.y, entry.z).formatted(Formatting.GREEN), false);
		return entry;
	}

	public static void toggleHud() {
		config.hudEnabled = !config.hudEnabled;
		config.save();
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.player != null) {
			client.inGameHud.setOverlayMessage(Text.translatable(
					config.hudEnabled ? "cordlog.hud.enabled" : "cordlog.hud.disabled"), false);
		}
	}

	public static CordLogConfig config() {
		return config;
	}

	/** The coordinate log of the current world, or {@code null} when not in a world. */
	public static CordStore store() {
		return store;
	}
}
