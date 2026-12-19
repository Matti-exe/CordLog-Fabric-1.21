package net.mongomatto.cordlog.map;

import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Renders one zoom 0 tile (256 x 256 blocks = 16 x 16 chunks) of a world.
 * <p>
 * Only chunks that already exist are loaded (nothing new is generated), through Paper's async
 * chunk loading. The snapshots are taken on the main thread; reading them and building the
 * image happens on the given background executor.
 */
public final class TileRenderer {
	private static final int CHUNKS = TileData.SIZE / 16;

	private final Plugin plugin;
	private final Executor worker;

	public TileRenderer(Plugin plugin, Executor worker) {
		this.plugin = plugin;
		this.worker = worker;
	}

	public CompletableFuture<TileData> render(String worldName, int tileX, int tileZ) {
		CompletableFuture<List<CompletableFuture<ChunkSnapshot>>> requested = new CompletableFuture<>();
		plugin.getServer().getScheduler().runTask(plugin, () -> {
			try {
				World world = plugin.getServer().getWorld(worldName);
				if (world == null) {
					requested.completeExceptionally(new IllegalArgumentException("Unknown world " + worldName));
					return;
				}
				List<CompletableFuture<ChunkSnapshot>> chunks = new ArrayList<>();
				for (int cz = 0; cz < CHUNKS; cz++) {
					for (int cx = 0; cx < CHUNKS; cx++) {
						int chunkX = tileX * CHUNKS + cx;
						int chunkZ = tileZ * CHUNKS + cz;
						// Never ask isChunkGenerated here: it reads the region file on the main thread
						// and froze the server. With generate = false, Paper loads the chunk in the
						// background and gives null if it was never generated.
						chunks.add(world.getChunkAtAsync(chunkX, chunkZ, false)
								.thenApply(TileRenderer::snapshot)
								.exceptionally(error -> null));
					}
				}
				requested.complete(chunks);
			} catch (RuntimeException e) {
				requested.completeExceptionally(e);
			}
		});

		return requested.thenCompose(chunks -> CompletableFuture.allOf(chunks.toArray(CompletableFuture[]::new))
				.thenApplyAsync(done -> {
					World world = plugin.getServer().getWorld(worldName);
					WorldShape shape = world == null
							? new WorldShape(-64, 320, false, 320)
							: new WorldShape(world.getMinHeight(), world.getMaxHeight(),
									world.getEnvironment() == World.Environment.NETHER, world.getLogicalHeight());
					return build(chunks, shape);
				}, worker));
	}

	private static ChunkSnapshot snapshot(Chunk chunk) {
		return chunk == null ? null : chunk.getChunkSnapshot(true, false, false);
	}

	private record WorldShape(int minY, int maxY, boolean hasCeiling, int logicalHeight) {
	}

	private static TileData build(List<CompletableFuture<ChunkSnapshot>> chunks, WorldShape shape) {
		int size = TileData.SIZE;
		int[] rgb = new int[size * size];
		short[] heights = new short[size * size];
		int[] waterDepth = new int[size * size];
		Arrays.fill(heights, TileData.NO_HEIGHT);

		for (int c = 0; c < chunks.size(); c++) {
			ChunkSnapshot snapshot = chunks.get(c).join();
			if (snapshot == null) {
				continue;
			}
			int offsetX = (c % CHUNKS) * 16;
			int offsetZ = (c / CHUNKS) * 16;
			for (int lz = 0; lz < 16; lz++) {
				for (int lx = 0; lx < 16; lx++) {
					int index = (offsetZ + lz) * size + offsetX + lx;
					scanColumn(snapshot, lx, lz, shape, index, rgb, heights, waterDepth);
				}
			}
		}
		return TerrainShading.shade(rgb, heights, waterDepth);
	}

	private static void scanColumn(ChunkSnapshot snapshot, int x, int z, WorldShape shape, int index,
			int[] rgb, short[] heights, int[] waterDepth) {
		int y = Math.min(snapshot.getHighestBlockYAt(x, z), shape.maxY() - 1);
		if (shape.hasCeiling()) {
			// Start below the bedrock roof: skip the air above it, the roof itself, then the air under it.
			y = Math.min(shape.logicalHeight() - 1, shape.maxY() - 1);
			while (y > shape.minY() && snapshot.getBlockType(x, y, z).isAir()) {
				y--;
			}
			while (y > shape.minY() && !snapshot.getBlockType(x, y, z).isAir()) {
				y--;
			}
			while (y > shape.minY() && snapshot.getBlockType(x, y, z).isAir()) {
				y--;
			}
		}
		BlockData block = null;
		int color = 0;
		while (y >= shape.minY()) {
			Material type = snapshot.getBlockType(x, y, z);
			if (!type.isAir()) {
				block = snapshot.getBlockData(x, y, z);
				color = block.getMapColor().asRGB();
				if (color != 0) {
					break;
				}
			}
			y--;
		}
		if (block == null || color == 0) {
			return;
		}
		int depth = 0;
		if (isWater(block.getMaterial())) {
			int below = y;
			while (below >= shape.minY() && isWater(snapshot.getBlockType(x, below, z))) {
				below--;
			}
			depth = Math.max(1, y - below);
		}
		rgb[index] = color;
		heights[index] = (short) y;
		waterDepth[index] = depth;
	}

	private static boolean isWater(Material material) {
		return material == Material.WATER || material == Material.BUBBLE_COLUMN || material == Material.KELP
				|| material == Material.KELP_PLANT || material == Material.SEAGRASS || material == Material.TALL_SEAGRASS;
	}
}
