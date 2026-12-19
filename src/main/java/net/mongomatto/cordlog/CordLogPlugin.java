package net.mongomatto.cordlog;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.mongomatto.cordlog.map.TileService;
import net.mongomatto.cordlog.map.TileStore;
import net.mongomatto.cordlog.web.PaperMapBackend;
import net.mongomatto.cordlog.web.WebServer;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.List;
import java.util.logging.Level;

/**
 * CordLog: logs the position of every online player to daily text files in the WAT format, and
 * shows them on a web map of the world served by a small built-in web server.
 */
public class CordLogPlugin extends JavaPlugin implements Listener {
	private Settings settings;
	private PositionTracker tracker;
	private TileService tiles;
	private PaperMapBackend mapBackend;
	private WebServer webServer;

	@Override
	public void onEnable() {
		saveDefaultConfig();
		startTracking();
		startWeb();
		getServer().getPluginManager().registerEvents(this, this);
		getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> event.registrar().register(
				"cordlog", "Show or change the player position logger", List.of("wat"), new CordLogCommand(this)));
	}

	@Override
	public void onDisable() {
		stopWeb();
		if (tracker != null) {
			tracker.stop();
			tracker = null;
		}
	}

	/** Re-reads config.yml and restarts tracking with the new values. */
	public void reload() {
		Settings.Web oldWeb = settings == null ? null : settings.web();
		reloadConfig();
		if (tracker != null) {
			tracker.stop();
		}
		startTracking();
		if (mapBackend != null && settings.web().sameServer(oldWeb)) {
			mapBackend.update(settings);
		} else {
			stopWeb();
			startWeb();
		}
	}

	private void startWeb() {
		Settings.Web web = settings.web();
		if (!web.enabled()) {
			getLogger().info("The web map is disabled in config.yml");
			return;
		}
		tiles = new TileService(this, new TileStore(getDataFolder().toPath().resolve("tiles")), web.tileMaxAgeMinutes());
		mapBackend = new PaperMapBackend(this, tiles, settings);
		WebServer server = new WebServer(mapBackend, getLogger(), web.password());
		try {
			server.start(web.bindAddress(), web.port());
		} catch (IOException | RuntimeException e) {
			getLogger().log(Level.SEVERE, "Could not start the web map on port " + web.port()
					+ ". Is another program (or another plugin) already using it? Change web.port in config.yml.", e);
			tiles.shutdown();
			tiles = null;
			mapBackend = null;
			return;
		}
		webServer = server;
		mapBackend.start();
		String address = webAddress();
		getLogger().info("Web map running at " + address + (address.contains("<server-ip>")
				? " (replace <server-ip> with your server's address, or use localhost on this computer)" : ""));
	}

	private void stopWeb() {
		if (mapBackend != null) {
			mapBackend.stop();
			mapBackend = null;
		}
		if (webServer != null) {
			webServer.stop();
			webServer = null;
		}
		if (tiles != null) {
			tiles.shutdown();
			tiles = null;
		}
	}

	/** Where the web map can be opened, or {@code null} if it is not running. */
	public String webAddress() {
		if (webServer == null) {
			return null;
		}
		String host = settings.web().bindAddress();
		if (host.isEmpty() || host.equals("0.0.0.0") || host.equals("::")) {
			host = getServer().getIp().isBlank() ? "<server-ip>" : getServer().getIp();
		}
		if (host.contains(":")) {
			host = "[" + host + "]";
		}
		return "http://" + host + ":" + webServer.port();
	}

	/** The terrain renderer of the web map, or {@code null} if the web map is off. */
	public TileService tiles() {
		return tiles;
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
