package net.mongomatto.cordlog.log;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

/**
 * Reads the WAT-format log files back, for the web map.
 */
public final class TrackReader {
	/** Never read more than this many days at once, so one request cannot load years of data. */
	public static final int MAX_DAYS = 62;

	/** One logged position. */
	public record Point(long epochSecond, int x, int y, int z) {
	}

	/** Parsed line of a log file. */
	public record Line(LocalTime time, String player, int x, int y, int z) {
	}

	private TrackReader() {
	}

	/**
	 * All positions logged in {@code world} between {@code from} and {@code to} (both inclusive),
	 * grouped by player and sorted by time.
	 */
	public static Map<String, List<Point>> read(Path folder, String world, LocalDate from, LocalDate to, ZoneId zone)
			throws IOException {
		if (to.isBefore(from)) {
			LocalDate swap = from;
			from = to;
			to = swap;
		}
		if (from.plusDays(MAX_DAYS).isBefore(to)) {
			from = to.minusDays(MAX_DAYS);
		}
		Map<String, List<Point>> players = new LinkedHashMap<>();
		if (!Files.isDirectory(folder)) {
			return players;
		}
		for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
			for (Path file : filesFor(folder, world, date)) {
				try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
					String raw;
					while ((raw = reader.readLine()) != null) {
						Optional<Line> line = parse(raw);
						if (line.isEmpty()) {
							continue;
						}
						Line l = line.get();
						long epoch = date.atTime(l.time()).atZone(zone).toEpochSecond();
						players.computeIfAbsent(l.player(), k -> new ArrayList<>()).add(new Point(epoch, l.x(), l.y(), l.z()));
					}
				}
			}
		}
		for (List<Point> points : players.values()) {
			points.sort((a, b) -> Long.compare(a.epochSecond(), b.epochSecond()));
		}
		return players;
	}

	/** Dates for which {@code world} has at least one log file, oldest first. */
	public static List<LocalDate> availableDates(Path folder, String world) throws IOException {
		TreeSet<LocalDate> dates = new TreeSet<>();
		if (!Files.isDirectory(folder)) {
			return List.of();
		}
		String prefix = LogFormat.sanitize(world) + "-";
		try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.txt")) {
			for (Path file : files) {
				String name = file.getFileName().toString();
				int logPart = name.lastIndexOf("-log-");
				// <world>-<dimension>-log-<date>.txt, where the dimension never contains '-'.
				if (name.startsWith(prefix) && logPart > prefix.length()
						&& !name.substring(prefix.length(), logPart).contains("-")) {
					LogFormat.dateOf(name).ifPresent(dates::add);
				}
			}
		}
		return new ArrayList<>(dates);
	}

	private static List<Path> filesFor(Path folder, String world, LocalDate date) throws IOException {
		String prefix = LogFormat.sanitize(world) + "-";
		String suffix = "-log-" + date + ".txt";
		List<Path> result = new ArrayList<>();
		try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, prefix + "*" + suffix)) {
			for (Path file : files) {
				String middle = file.getFileName().toString();
				middle = middle.substring(prefix.length(), middle.length() - suffix.length());
				// The part between the world and "-log-" is the dimension, which never contains '-'.
				if (!middle.contains("-")) {
					result.add(file);
				}
			}
		}
		return result;
	}

	/**
	 * Parses {@code HH:mm:ss; name; (x, y, z);}. Also accepts {@code HH:mm} times, which the original
	 * WAT mod writes when the seconds are zero.
	 */
	public static Optional<Line> parse(String raw) {
		String[] items = raw.split(";");
		if (items.length < 3) {
			return Optional.empty();
		}
		try {
			LocalTime time = LocalTime.parse(items[0].trim());
			String player = items[1].trim();
			String coords = items[2].trim();
			if (player.isEmpty() || !coords.startsWith("(") || !coords.endsWith(")")) {
				return Optional.empty();
			}
			String[] xyz = coords.substring(1, coords.length() - 1).split(",");
			if (xyz.length != 3) {
				return Optional.empty();
			}
			return Optional.of(new Line(time, player,
					Integer.parseInt(xyz[0].trim()), Integer.parseInt(xyz[1].trim()), Integer.parseInt(xyz[2].trim())));
		} catch (DateTimeParseException | NumberFormatException e) {
			return Optional.empty();
		}
	}
}
