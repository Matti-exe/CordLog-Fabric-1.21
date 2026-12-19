package net.mongomatto.cordlog;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

/**
 * CordLog: logs the position of every online player to daily text files in the WAT format,
 * which the Player Tracker Decoder app can visualize.
 */
public class CordLogPlugin extends JavaPlugin implements Listener {
	private Settings settings;
	private PositionTracker tracker;

	@Override
	public void onEnable() {
		saveDefaultConfig();
		startTracking();
		getServer().getPluginManager().registerEvents(this, this);
		getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> event.registrar().register(
				"cordlog", "Show or change the player position logger", List.of("wat"), new CordLogCommand(this)));
	}

	@Override
	public void onDisable() {
		if (tracker != null) {
			tracker.stop();
			tracker = null;
		}
	}

	/** Re-reads config.yml and restarts tracking with the new values. */
	public void reload() {
		reloadConfig();
		if (tracker != null) {
			tracker.stop();
		}
		startTracking();
	}

	/** Changes one config value, saves config.yml and applies it. */
	public void setAndReload(String path, Object value) {
		getConfig().set(path, value);
		saveConfig();
		reload();
	}

	private void startTracking() {
		settings = Settings.from(getConfig());
		tracker = new PositionTracker(this, settings);
		tracker.start();
		getLogger().info(settings.enabled()
				? "Logging player positions every " + settings.intervalTicks() + " ticks to " + tracker.writer().folder()
				: "Position logging is disabled in config.yml");
	}

	public Settings settings() {
		return settings;
	}

	public PositionTracker tracker() {
		return tracker;
	}

	@EventHandler
	public void onJoin(PlayerJoinEvent event) {
		if (settings.notifyPlayers() && !settings.notifyMessage().isBlank()) {
			event.getPlayer().sendMessage(MiniMessage.miniMessage().deserialize(settings.notifyMessage()));
		}
	}

	@EventHandler
	public void onQuit(PlayerQuitEvent event) {
		tracker.forget(event.getPlayer().getUniqueId());
	}
}
