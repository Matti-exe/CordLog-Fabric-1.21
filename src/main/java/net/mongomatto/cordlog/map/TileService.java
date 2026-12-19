package net.mongomatto.cordlog.map;

import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.nio.file.attribute.FileTime;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

/**
 * Decides which tiles get rendered and when. Renders run one after another on two background
 * threads, so a busy map page can never ask the server to load thousands of chunks at once.
 */
public final class TileService {
	/** Zoom levels up to this one render missing tiles on request; further out only shows what exists. */
	public static final int RENDER_ON_REQUEST_MAX_ZOOM = 1;
	private static final long RENDER_TIMEOUT_SECONDS = 90;

	private final Plugin plugin;
	private final TileStore store;
	private final TileRenderer renderer;
	private final long maxAgeMillis;
	private final ExecutorService queue;
	private final ExecutorService worker;
	private final Map<String, CompletableFuture<Void>> pending = new ConcurrentHashMap<>();
	private final AtomicInteger renderedTiles = new AtomicInteger();

	public TileService(Plugin plugin, TileStore store, int maxAgeMinutes) {
		this.plugin = plugin;
		this.store = store;
		this.maxAgeMillis = TimeUnit.MINUTES.toMillis(Math.max(1, maxAgeMinutes));
		// One tile at a time: each one loads up to 256 chunks, so this keeps the load on the server even.
		this.queue = Executors.newSingleThreadExecutor(daemon("CordLog tile queue"));
		this.worker = Executors.newFixedThreadPool(2, daemon("CordLog tile renderer"));
		this.renderer = new TileRenderer(plugin, worker);
	}

	private static java.util.concurrent.ThreadFactory daemon(String name) {
		return runnable -> {
			Thread thread = new Thread(runnable, name);
			thread.setDaemon(true);
			thread.setPriority(Thread.MIN_PRIORITY);
			return thread;
		};
	}

	public TileStore store() {
		return store;
	}

	public int renderedTiles() {
		return renderedTiles.get();
	}

	public int queuedTiles() {
		return pending.size();
	}

	/**
	 * Renders a zoom 0 tile if it is missing, or also if it is older than the configured age when
	 * {@code refreshIfOld} is set. Returns right away if nothing needs to be done.
	 */
	public CompletableFuture<Void> request(String world, int x, int z, boolean refreshIfOld) {
		Optional<FileTime> renderedAt = store.renderedAt(world, x, z);
		if (renderedAt.isPresent()) {
			boolean old = System.currentTimeMillis() - renderedAt.get().toMillis() > maxAgeMillis;
			if (!refreshIfOld || !old) {
				return CompletableFuture.completedFuture(null);
			}
		}
		String key = world + "/" + x + "/" + z;
		CompletableFuture<Void> created = new CompletableFuture<>();
		CompletableFuture<Void> existing = pending.putIfAbsent(key, created);
		if (existing != null) {
			return existing;
		}
		try {
			queue.execute(() -> {
				if (created.isDone()) {
					return;
				}
				try {
					TileData tile = renderer.render(world, x, z).get(RENDER_TIMEOUT_SECONDS, TimeUnit.SECONDS);
					store.saveBase(world, x, z, tile);
					renderedTiles.incrementAndGet();
					created.complete(null);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					created.completeExceptionally(e);
				} catch (Exception e) {
					plugin.getLogger().log(Level.FINE, "Could not render tile " + key, e);
					created.completeExceptionally(e);
				} finally {
					pending.remove(key, created);
				}
			});
		} catch (RuntimeException e) {
			pending.remove(key, created);
			created.completeExceptionally(e);
		}
		return created;
	}

	/**
	 * Makes sure a tile requested by the map can be shown: renders the zoom 0 tiles under it if
	 * they are missing (only for close zoom levels) and waits up to {@code waitSeconds} for them.
	 * Old tiles are served as they are and refreshed in the background.
	 */
	public void prepare(String world, int zoom, int x, int z, int waitSeconds) {
		if (zoom > RENDER_ON_REQUEST_MAX_ZOOM) {
			return;
		}
		int span = 1 << zoom;
		CompletableFuture<?>[] waits = new CompletableFuture<?>[span * span];
		int i = 0;
		for (int dz = 0; dz < span; dz++) {
			for (int dx = 0; dx < span; dx++) {
				int baseX = x * span + dx;
				int baseZ = z * span + dz;
				boolean missing = store.renderedAt(world, baseX, baseZ).isEmpty();
				CompletableFuture<Void> render = request(world, baseX, baseZ, true);
				waits[i++] = missing ? render : CompletableFuture.completedFuture(null);
			}
		}
		try {
			CompletableFuture.allOf(waits).get(waitSeconds, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (Exception e) {
			// Serve whatever is there; the rest shows up on the next request.
		}
	}

	/** Queues every zoom 0 tile within {@code radius} blocks of a position. Returns how many were queued. */
	public int requestArea(String world, int blockX, int blockZ, int radius, boolean refreshIfOld) {
		int minX = Math.floorDiv(blockX - radius, TileData.SIZE);
		int maxX = Math.floorDiv(blockX + radius, TileData.SIZE);
		int minZ = Math.floorDiv(blockZ - radius, TileData.SIZE);
		int maxZ = Math.floorDiv(blockZ + radius, TileData.SIZE);
		int queued = 0;
		for (int z = minZ; z <= maxZ; z++) {
			for (int x = minX; x <= maxX; x++) {
				if (!request(world, x, z, refreshIfOld).isDone()) {
					queued++;
				}
			}
		}
		return queued;
	}

	public byte[] colorPng(String world, int zoom, int x, int z) throws IOException {
		return store.colorPng(world, zoom, x, z);
	}

	public byte[] heightBytes(String world, int zoom, int x, int z) throws IOException {
		return store.heightBytes(world, zoom, x, z);
	}

	/** Drops every tile that is waiting to be rendered. Returns how many were dropped. */
	public int cancelQueued() {
		int dropped = 0;
		for (Map.Entry<String, CompletableFuture<Void>> entry : pending.entrySet()) {
			if (entry.getValue().cancel(false)) {
				dropped++;
			}
			pending.remove(entry.getKey(), entry.getValue());
		}
		return dropped;
	}

	public void shutdown() {
		queue.shutdownNow();
		worker.shutdownNow();
		pending.values().forEach(future -> future.cancel(true));
		pending.clear();
	}
}
