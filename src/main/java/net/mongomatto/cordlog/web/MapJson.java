package net.mongomatto.cordlog.web;

import net.mongomatto.cordlog.log.TrackReader;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Builds the JSON the web map reads. Written by hand because the track lists can hold hundreds
 * of thousands of numbers, and plain string building is the fastest way to write those.
 */
public final class MapJson {
	/** A world as the map shows it. */
	public record WorldInfo(String name, String dimension, int minY, int maxY, int seaLevel,
			int spawnX, int spawnY, int spawnZ, List<LocalDate> dates) {
	}

	/** A player online right now. */
	public record LivePlayer(String name, String uuid, String world, double x, double y, double z,
			float yaw, String gameMode, double health) {
	}

	/** General server facts for the map. */
	public record ServerInfo(String version, String zone, LocalDate today, long now, double intervalSeconds,
			boolean logging, boolean live, boolean renderOnRequest, int renderOnRequestMaxZoom, int maxZoom,
			int renderedTiles, int queuedTiles) {
	}

	private MapJson() {
	}

	public static String info(ServerInfo server, List<WorldInfo> worlds) {
		StringBuilder out = new StringBuilder(512);
		out.append("{\"version\":").append(string(server.version()))
				.append(",\"zone\":").append(string(server.zone()))
				.append(",\"today\":").append(string(server.today().toString()))
				.append(",\"now\":").append(server.now())
				.append(",\"intervalSeconds\":").append(number(server.intervalSeconds()))
				.append(",\"logging\":").append(server.logging())
				.append(",\"live\":").append(server.live())
				.append(",\"renderOnRequest\":").append(server.renderOnRequest())
				.append(",\"renderOnRequestMaxZoom\":").append(server.renderOnRequestMaxZoom())
				.append(",\"maxZoom\":").append(server.maxZoom())
				.append(",\"renderedTiles\":").append(server.renderedTiles())
				.append(",\"queuedTiles\":").append(server.queuedTiles())
				.append(",\"worlds\":[");
		for (int i = 0; i < worlds.size(); i++) {
			WorldInfo world = worlds.get(i);
			if (i > 0) {
				out.append(',');
			}
			out.append("{\"name\":").append(string(world.name()))
					.append(",\"dimension\":").append(string(world.dimension()))
					.append(",\"minY\":").append(world.minY())
					.append(",\"maxY\":").append(world.maxY())
					.append(",\"seaLevel\":").append(world.seaLevel())
					.append(",\"spawn\":[").append(world.spawnX()).append(',').append(world.spawnY()).append(',').append(world.spawnZ())
					.append("],\"dates\":[");
			for (int d = 0; d < world.dates().size(); d++) {
				if (d > 0) {
					out.append(',');
				}
				out.append(string(world.dates().get(d).toString()));
			}
			out.append("]}");
		}
		return out.append("]}").toString();
	}

	/**
	 * Positions per player. To keep the response small, every player has a start time and a flat
	 * list {@code [seconds after start, x, y, z, ...]}.
	 */
	public static String tracks(String world, LocalDate from, LocalDate to, Map<String, List<TrackReader.Point>> players) {
		int total = players.values().stream().mapToInt(List::size).sum();
		StringBuilder out = new StringBuilder(128 + total * 24);
		out.append("{\"world\":").append(string(world))
				.append(",\"from\":").append(string(from.toString()))
				.append(",\"to\":").append(string(to.toString()))
				.append(",\"players\":[");
		boolean first = true;
		for (Map.Entry<String, List<TrackReader.Point>> entry : players.entrySet()) {
			List<TrackReader.Point> points = entry.getValue();
			if (points.isEmpty()) {
				continue;
			}
			if (!first) {
				out.append(',');
			}
			first = false;
			long start = points.get(0).epochSecond();
			out.append("{\"name\":").append(string(entry.getKey()))
					.append(",\"start\":").append(start)
					.append(",\"points\":[");
			for (int i = 0; i < points.size(); i++) {
				TrackReader.Point p = points.get(i);
				if (i > 0) {
					out.append(',');
				}
				out.append(p.epochSecond() - start).append(',').append(p.x()).append(',').append(p.y()).append(',').append(p.z());
			}
			out.append("]}");
		}
		return out.append("]}").toString();
	}

	public static String live(long now, List<LivePlayer> players) {
		StringBuilder out = new StringBuilder(64 + players.size() * 160);
		out.append("{\"now\":").append(now).append(",\"players\":[");
		for (int i = 0; i < players.size(); i++) {
			LivePlayer p = players.get(i);
			if (i > 0) {
				out.append(',');
			}
			out.append("{\"name\":").append(string(p.name()))
					.append(",\"uuid\":").append(string(p.uuid()))
					.append(",\"world\":").append(string(p.world()))
					.append(",\"x\":").append(number(p.x()))
					.append(",\"y\":").append(number(p.y()))
					.append(",\"z\":").append(number(p.z()))
					.append(",\"yaw\":").append(number(p.yaw()))
					.append(",\"gameMode\":").append(string(p.gameMode()))
					.append(",\"health\":").append(number(p.health()))
					.append('}');
		}
		return out.append("]}").toString();
	}

	static String number(double value) {
		if (!Double.isFinite(value)) {
			return "0";
		}
		double rounded = Math.round(value * 10) / 10.0;
		return rounded == Math.rint(rounded) ? Long.toString((long) rounded) : String.format(Locale.ROOT, "%.1f", rounded);
	}

	static String string(String value) {
		StringBuilder out = new StringBuilder(value.length() + 2).append('"');
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			switch (c) {
				case '"' -> out.append("\\\"");
				case '\\' -> out.append("\\\\");
				case '\n' -> out.append("\\n");
				case '\r' -> out.append("\\r");
				case '\t' -> out.append("\\t");
				case '<' -> out.append("\\u003c");
				default -> {
					if (c < 0x20 || c == 0x2028 || c == 0x2029) {
						out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
					} else {
						out.append(c);
					}
				}
			}
		}
		return out.append('"').toString();
	}
}
