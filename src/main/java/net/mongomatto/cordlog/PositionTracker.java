package net.mongomatto.cordlog;

import net.mongomatto.cordlog.log.PositionLogWriter;
import net.mongomatto.cordlog.log.PositionSample;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Takes the position of every online player on the main thread at a fixed interval and hands
 * the samples to a background thread that writes them to disk, so file IO never lags the server.
 */
public final class PositionTracker {
	public static final String EXEMPT_PERMISSION = "cordlog.exempt";

	private final CordLogPlugin plugin;
	private final Settings settings;
	private final PositionLogWriter writer;
	private final ExecutorService ioThread;
	private final Map<UUID, LastPosition> lastPositions = new HashMap<>();
	private BukkitTask task;
	private LocalDate lastCleanup;
	private volatile int lastSampleSize;

	public PositionTracker(CordLogPlugin plugin, Settings settings) {
		this.plugin = plugin;
		this.settings = settings;
		this.writer = new PositionLogWriter(plugin.getDataFolder().toPath().resolve(settings.logFolder()));
		this.ioThread = Executors.newSingleThreadExecutor(runnable -> {
			Thread thread = new Thread(runnable, "CordLog writer");
			thread.setDaemon(true);
			return thread;
		});
	}

	public void start() {
		if (settings.enabled()) {
			task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::sample, settings.intervalTicks(), settings.intervalTicks());
		}
		ioThread.execute(this::cleanupIfNewDay);
	}

	/** Stops sampling and waits for all pending lines to be written. */
	public void stop() {
		if (task != null) {
			task.cancel();
			task = null;
		}
		ioThread.execute(() -> {
			try {
				writer.close();
			} catch (IOException e) {
				plugin.getLogger().log(Level.WARNING, "Could not close log files", e);
			}
		});
		ioThread.shutdown();
		try {
			if (!ioThread.awaitTermination(10, TimeUnit.SECONDS)) {
				plugin.getLogger().warning("Timed out while writing the last positions to disk");
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	public boolean running() {
		return task != null;
	}

	public PositionLogWriter writer() {
		return writer;
	}

	public int lastSampleSize() {
		return lastSampleSize;
	}

	public void forget(UUID player) {
		lastPositions.remove(player);
	}

	private void sample() {
		LocalDateTime now = LocalDateTime.now();
		List<PositionSample> samples = new ArrayList<>();
		for (Player player : plugin.getServer().getOnlinePlayers()) {
			if (player.hasPermission(EXEMPT_PERMISSION)) {
				continue;
			}
			if (!settings.logSpectators() && player.getGameMode() == GameMode.SPECTATOR) {
				continue;
			}
			Location location = player.getLocation();
			World world = location.getWorld();
			LastPosition position = new LastPosition(world.getUID(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
			if (settings.onlyWhenMoved() && Objects.equals(lastPositions.put(player.getUniqueId(), position), position)) {
				continue;
			}
			samples.add(new PositionSample(world.getName(), dimensionOf(world), now, player.getName(),
					position.x(), position.y(), position.z()));
		}
		lastSampleSize = samples.size();
		if (!samples.isEmpty()) {
			ioThread.execute(() -> write(samples));
		}
	}

	private void write(List<PositionSample> samples) {
		cleanupIfNewDay();
		try {
			writer.write(samples);
		} catch (IOException e) {
			plugin.getLogger().log(Level.SEVERE, "Could not write player positions to " + writer.folder(), e);
			try {
				writer.close();
			} catch (IOException ignored) {
				// Already reported the original problem.
			}
		}
	}

	private void cleanupIfNewDay() {
		LocalDate today = LocalDate.now();
		if (settings.deleteAfterDays() <= 0 || today.equals(lastCleanup)) {
			return;
		}
		lastCleanup = today;
		try {
			int deleted = writer.deleteOlderThan(today.minusDays(settings.deleteAfterDays()));
			if (deleted > 0) {
				plugin.getLogger().info("Deleted " + deleted + " log files older than " + settings.deleteAfterDays() + " days");
			}
		} catch (IOException e) {
			plugin.getLogger().log(Level.WARNING, "Could not delete old log files", e);
		}
	}

	public static String dimensionOf(World world) {
		return switch (world.getEnvironment()) {
			case NORMAL -> "overworld";
			case NETHER -> "nether";
			case THE_END -> "end";
			default -> "custom";
		};
	}

	private record LastPosition(UUID world, int x, int y, int z) {
	}
}
