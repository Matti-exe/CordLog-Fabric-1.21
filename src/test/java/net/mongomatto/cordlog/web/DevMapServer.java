package net.mongomatto.cordlog.web;

import net.mongomatto.cordlog.log.PositionLogWriter;
import net.mongomatto.cordlog.log.PositionSample;
import net.mongomatto.cordlog.log.TrackReader;
import net.mongomatto.cordlog.map.TerrainShading;
import net.mongomatto.cordlog.map.TileData;
import net.mongomatto.cordlog.map.TileStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.logging.Logger;
import java.util.stream.IntStream;

/**
 * Runs the web map without a Minecraft server, with made-up terrain and made-up player logs, to
 * work on the web app: {@code ./gradlew runDevMap}, then open http://localhost:8150.
 */
public final class DevMapServer implements MapBackend {
	private static final int SEA = 62;
	private static final int TILE_RADIUS = 8;

	private final Path logs;
	private final TileStore store;
	private final ZoneId zone = ZoneId.systemDefault();

	DevMapServer(Path folder) {
		this.logs = folder.resolve("logs");
		this.store = new TileStore(folder.resolve("tiles"));
	}

	public static void main(String[] args) throws Exception {
		int port = args.length > 0 ? Integer.parseInt(args[0]) : 8150;
		Path folder = Files.createTempDirectory("cordlog-dev");
		DevMapServer backend = new DevMapServer(folder);
		backend.renderTerrain();
		backend.writeLogs();
		WebServer server = new WebServer(backend, Logger.getLogger("dev"), args.length > 1 ? args[1] : "");
		server.start("127.0.0.1", port);
		System.out.println("Dev map running at http://localhost:" + server.port() + " (data in " + folder + ")");
		Thread.currentThread().join();
	}

	// ------------------------------------------------------------ made-up terrain

	private static double hashNoise(int x, int z, int seed) {
		long h = x * 374761393L + z * 668265263L + seed * 982451653L;
		h = (h ^ (h >>> 13)) * 1274126177L;
		h ^= h >>> 16;
		return (h & 0xFFFFFF) / (double) 0xFFFFFF;
	}

	private static double valueNoise(double x, double z, int seed) {
		int x0 = (int) Math.floor(x);
		int z0 = (int) Math.floor(z);
		double fx = x - x0;
		double fz = z - z0;
		fx = fx * fx * (3 - 2 * fx);
		fz = fz * fz * (3 - 2 * fz);
		double a = hashNoise(x0, z0, seed);
		double b = hashNoise(x0 + 1, z0, seed);
		double c = hashNoise(x0, z0 + 1, seed);
		double d = hashNoise(x0 + 1, z0 + 1, seed);
		return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fz;
	}

	static int height(int x, int z) {
		double n = valueNoise(x / 420.0, z / 420.0, 1) * 0.6 + valueNoise(x / 130.0, z / 130.0, 2) * 0.3
				+ valueNoise(x / 31.0, z / 31.0, 3) * 0.1;
		double mountains = Math.max(0, valueNoise(x / 600.0, z / 600.0, 4) - 0.55) * 260;
		return (int) Math.round(38 + n * 55 + mountains);
	}

	private static TileData terrainTile(int tileX, int tileZ) {
		int size = TileData.SIZE;
		int[] rgb = new int[size * size];
		short[] heights = new short[size * size];
		int[] depth = new int[size * size];
		for (int z = 0; z < size; z++) {
			for (int x = 0; x < size; x++) {
				int bx = tileX * size + x;
				int bz = tileZ * size + z;
				int h = height(bx, bz);
				int i = z * size + x;
				if (h < SEA) {
					rgb[i] = 0x4040FF;
					heights[i] = SEA;
					depth[i] = SEA - h;
				} else {
					heights[i] = (short) h;
					boolean tree = hashNoise(bx, bz, 9) > 0.93 && h < 110;
					rgb[i] = h < SEA + 2 ? 0xF7E9A3 : h > 150 ? 0xFFFFFF : h > 115 ? 0x707070 : tree ? 0x007C00 : 0x7FB238;
				}
			}
		}
		return TerrainShading.shade(rgb, heights, depth);
	}

	private void renderTerrain() throws IOException {
		System.out.println("Rendering made-up terrain...");
		List<int[]> tiles = new ArrayList<>();
		for (int z = -TILE_RADIUS; z < TILE_RADIUS; z++) {
			for (int x = -TILE_RADIUS; x < TILE_RADIUS; x++) {
				tiles.add(new int[] {x, z});
			}
		}
		IntStream.range(0, tiles.size()).parallel().forEach(i -> {
			int[] t = tiles.get(i);
			try {
				store.saveBase("world", t[0], t[1], terrainTile(t[0], t[1]));
			} catch (IOException e) {
				throw new RuntimeException(e);
			}
		});
	}

	// ------------------------------------------------------------ made-up players

	private void writeLogs() throws IOException {
		LocalDate today = LocalDate.now(zone);
		Random random = new Random(42);
		List<PositionSample> samples = new ArrayList<>();
		for (int day = 2; day >= 0; day--) {
			LocalDate date = today.minusDays(day);
			walker(samples, random, date, "MangoMattto", LocalTime.of(14, 0), 0, 0, 1800, true);
			walker(samples, random, date, "Steve_Builder", LocalTime.of(9, 30), 420, -310, 2400, false);
			if (day != 1) {
				walker(samples, random, date, "AlexTheExplorer", LocalTime.of(16, 15), -600, 500, 1500, true);
			}
		}
		try (PositionLogWriter writer = new PositionLogWriter(logs)) {
			writer.write(samples);
		}
	}

	private static void walker(List<PositionSample> out, Random random, LocalDate date, String name, LocalTime start,
			double x, double z, int steps, boolean adventurous) {
		double heading = random.nextDouble() * Math.PI * 2;
		LocalDateTime time = date.atTime(start);
		double homeX = x;
		double homeZ = z;
		int mode = 0;
		for (int i = 0; i < steps; i++) {
			time = time.plusSeconds(5);
			if (i % 400 == 399 && adventurous) {
				mode = random.nextInt(3);
			}
			if (i == steps / 2) {
				time = time.plusMinutes(40); // offline for a while
			}
			double speed;
			double y;
			heading += (random.nextDouble() - 0.5) * 0.6;
			if (!adventurous) {
				// A builder stays around their base.
				double dx = homeX - x;
				double dz = homeZ - z;
				if (Math.hypot(dx, dz) > 60) {
					heading = Math.atan2(dz, dx);
				}
				speed = random.nextDouble() * 6;
			} else {
				speed = mode == 1 ? 45 : 11;
			}
			x += Math.cos(heading) * speed;
			z += Math.sin(heading) * speed;
			int ground = Math.max(SEA, height((int) Math.floor(x), (int) Math.floor(z)));
			if (mode == 1) {
				y = Math.max(ground + 20, 190 + Math.sin(i / 20.0) * 30); // elytra flight
			} else if (mode == 2) {
				y = Math.max(-58, ground - 20 - (i % 400) * 0.25); // caving
				speed = 3;
			} else {
				y = ground + 1;
			}
			if (adventurous && i == steps / 3) {
				x = 0; // teleport home
				z = 0;
			}
			out.add(new PositionSample("world", "overworld", time, name,
					(int) Math.floor(x), (int) Math.round(y), (int) Math.floor(z)));
		}
	}

	// ------------------------------------------------------------ MapBackend

	@Override
	public String infoJson() throws IOException {
		List<MapJson.WorldInfo> worlds = List.of(
				new MapJson.WorldInfo("world", "overworld", -64, 320, SEA, 0, height(0, 0) + 1, 0,
						TrackReader.availableDates(logs, "world")),
				new MapJson.WorldInfo("world_nether", "nether", 0, 256, 32, 0, 64, 0,
						TrackReader.availableDates(logs, "world_nether")));
		MapJson.ServerInfo server = new MapJson.ServerInfo("dev", zone.getId(), LocalDate.now(zone),
				Instant.now().getEpochSecond(), 5, true, true, true, 1, TileStore.MAX_ZOOM, 256, 0);
		return MapJson.info(server, worlds);
	}

	@Override
	public String tracksJson(String world, LocalDate from, LocalDate to) throws IOException {
		return MapJson.tracks(world, from, to, TrackReader.read(logs, world, from, to, zone));
	}

	@Override
	public String liveJson() {
		double t = System.currentTimeMillis() / 1000.0;
		double x = Math.cos(t / 20) * 120;
		double z = Math.sin(t / 20) * 120;
		return MapJson.live((long) t, List.of(
				new MapJson.LivePlayer("MangoMattto", "00000000-0000-0000-0000-000000000001", "world",
						x, height((int) x, (int) z) + 1, z, (float) (t * 10 % 360), "survival", 20),
				new MapJson.LivePlayer("NewPlayer", "00000000-0000-0000-0000-000000000002", "world",
						-200, height(-200, 150) + 1, 150, 0, "creative", 20)));
	}

	@Override
	public byte[] tilePng(String world, int zoom, int x, int z) throws IOException {
		return world.equals("world") ? store.colorPng(world, zoom, x, z) : null;
	}

	@Override
	public byte[] tileHeights(String world, int zoom, int x, int z) throws IOException {
		return world.equals("world") ? store.heightBytes(world, zoom, x, z) : null;
	}
}
