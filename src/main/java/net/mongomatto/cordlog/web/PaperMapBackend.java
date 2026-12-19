package net.mongomatto.cordlog.web;

import net.mongomatto.cordlog.CordLogPlugin;
import net.mongomatto.cordlog.PositionTracker;
import net.mongomatto.cordlog.Settings;
import net.mongomatto.cordlog.log.LogFormat;
import net.mongomatto.cordlog.log.TrackReader;
import net.mongomatto.cordlog.map.TileService;
import net.mongomatto.cordlog.map.TileStore;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Connects the web map to the running server. Everything that needs the Bukkit API is copied on the
 * main thread once a second, so web requests never touch the server's state directly.
 */
public final class PaperMapBackend implements MapBackend {
	private static final long SNAPSHOT_TICKS = 20;
	private static final long BACKGROUND_RENDER_TICKS = 20 * 120;

	private final CordLogPlugin plugin;
	private final TileService tiles;
	private final ZoneId zone = ZoneId.systemDefault();
	private final List<BukkitTask> tasks = new ArrayList<>();
	private volatile Settings settings;
	private volatile List<WorldShape> worlds = List.of();
	private volatile String liveJson = MapJson.live(0, List.of());

	private record WorldShape(String name, String dimension, int minY, int maxY, int seaLevel, int spawnX, int spawnY, int spawnZ) {
	}

	public PaperMapBackend(CordLogPlugin plugin, TileService tiles, Settings settings) {
		this.plugin = plugin;
		this.tiles = tiles;
		this.settings = settings;
	}

	public void start() {
		snapshot();
		tasks.add(plugin.getServer().getScheduler().runTaskTimer(plugin, this::snapshot, SNAPSHOT_TICKS, SNAPSHOT_TICKS));
		tasks.add(plugin.getServer().getScheduler().runTaskTimer(plugin, this::renderAroundPlayers, 40, BACKGROUND_RENDER_TICKS));
	}

	public void stop() {
		tasks.forEach(BukkitTask::cancel);
		tasks.clear();
	}

	/** Takes over changed settings that do not need a web server restart. */
	public void update(Settings settings) {
		this.settings = settings;
	}

	public TileService tiles() {
		return tiles;
	}

	private void snapshot() {
		List<WorldShape> shapes = new ArrayList<>();
		for (World world : plugin.getServer().getWorlds()) {
			Location spawn = world.getSpawnLocation();
			shapes.add(new WorldShape(world.getName(), PositionTracker.dimensionOf(world), world.getMinHeight(),
					world.getMaxHeight(), world.getSeaLevel(), spawn.getBlockX(), spawn.getBlockY(), spawn.getBlockZ()));
		}
		worlds = List.copyOf(shapes);

		List<MapJson.LivePlayer> live = new ArrayList<>();
		if (settings.web().showLivePlayers()) {
			for (Player player : plugin.getServer().getOnlinePlayers()) {
				if (player.hasPermission(PositionTracker.EXEMPT_PERMISSION)) {
					continue;
				}
				Location location = player.getLocation();
				live.add(new MapJson.LivePlayer(player.getName(), player.getUniqueId().toString(), location.getWorld().getName(),
						location.getX(), location.getY(), location.getZ(), location.getYaw(),
						player.getGameMode().name().toLowerCase(java.util.Locale.ROOT), player.getHealth()));
			}
		}
		liveJson = MapJson.live(Instant.now().getEpochSecond(), live);
	}

	/** Queues the terrain around every online player and the world spawns for rendering. */
	private void renderAroundPlayers() {
		Settings.Web web = settings.web();
		if (!web.renderAroundPlayers() || web.renderRadius() <= 0) {
			return;
		}
		record Spot(String world, int x, int z) {
		}
		List<Spot> spots = new ArrayList<>();
		for (World world : plugin.getServer().getWorlds()) {
			Location spawn = world.getSpawnLocation();
			spots.add(new Spot(world.getName(), spawn.getBlockX(), spawn.getBlockZ()));
		}
		for (Player player : plugin.getServer().getOnlinePlayers()) {
			if (!player.hasPermission(PositionTracker.EXEMPT_PERMISSION)) {
				Location location = player.getLocation();
				spots.add(new Spot(location.getWorld().getName(), location.getBlockX(), location.getBlockZ()));
			}
		}
		int radius = web.renderRadius();
		plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
			for (Spot spot : spots) {
				tiles.requestArea(spot.world(), spot.x(), spot.z(), radius, true);
			}
		});
	}

	private Optional<WorldShape> world(String name) {
		return worlds.stream().filter(w -> w.name().equals(name)).findFirst();
	}

	private Path logFolder() {
		return plugin.getDataFolder().toPath().resolve(settings.logFolder());
	}

	@Override
	public String infoJson() throws IOException {
		Settings current = settings;
		List<MapJson.WorldInfo> infos = new ArrayList<>();
		for (WorldShape w : worlds) {
			infos.add(new MapJson.WorldInfo(w.name(), w.dimension(), w.minY(), w.maxY(), w.seaLevel(),
					w.spawnX(), w.spawnY(), w.spawnZ(), TrackReader.availableDates(logFolder(), w.name())));
		}
		PositionTracker tracker = plugin.tracker();
		MapJson.ServerInfo server = new MapJson.ServerInfo(plugin.getPluginMeta().getVersion(), zone.getId(),
				LocalDate.now(zone), Instant.now().getEpochSecond(), current.intervalTicks() / 20.0,
				tracker != null && tracker.running(), current.web().showLivePlayers(), current.web().renderOnRequest(),
				TileService.RENDER_ON_REQUEST_MAX_ZOOM, TileStore.MAX_ZOOM, tiles.renderedTiles(), tiles.queuedTiles());
		return MapJson.info(server, infos);
	}

	@Override
	public String tracksJson(String world, LocalDate from, LocalDate to) throws IOException {
		// Logs of worlds that are not loaded any more can still be shown, as long as the files exist.
		if (world.isEmpty() || !world.equals(world.strip()) || LogFormat.sanitize(world).isEmpty()) {
			return null;
		}
		return MapJson.tracks(world, from, to, TrackReader.read(logFolder(), world, from, to, zone));
	}

	@Override
	public String liveJson() {
		return liveJson;
	}

	@Override
	public byte[] tilePng(String world, int zoom, int x, int z) throws IOException {
		if (world(world).isEmpty()) {
			return null;
		}
		if (settings.web().renderOnRequest()) {
			tiles.prepare(world, zoom, x, z, 10);
		}
		return tiles.colorPng(world, zoom, x, z);
	}

	@Override
	public byte[] tileHeights(String world, int zoom, int x, int z) throws IOException {
		if (world(world).isEmpty()) {
			return null;
		}
		if (settings.web().renderOnRequest()) {
			tiles.prepare(world, zoom, x, z, 10);
		}
		return tiles.heightBytes(world, zoom, x, z);
	}
}
