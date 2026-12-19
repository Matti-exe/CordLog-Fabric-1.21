package net.mongomatto.cordlog.log;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The WAT ("Where are they?") log format, so the files can be opened with the
 * Player Tracker Decoder app (https://github.com/AIP21/TrackerDecoderApp).
 * <p>
 * File name: {@code <world>-<dimension>-log-<yyyy-MM-dd>.txt}<br>
 * Line: {@code HH:mm:ss; <player>; (<x>, <y>, <z>);}
 * <p>
 * The decoder takes everything before the first {@code -} of the file name as the world name and
 * reads the date from the end of the name, so the world part must not contain {@code -}.
 */
public final class LogFormat {
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);
	private static final Pattern FILE_DATE = Pattern.compile("-log-(\\d{4}-\\d{2}-\\d{2})\\.txt$");

	private LogFormat() {
	}

	public static String line(PositionSample sample) {
		return String.format(Locale.ROOT, "%s; %s; (%d, %d, %d);",
				sample.time().format(TIME), sample.playerName(), sample.x(), sample.y(), sample.z());
	}

	public static String fileName(String world, String dimension, LocalDate date) {
		return sanitize(world) + "-" + sanitize(dimension) + "-log-" + date + ".txt";
	}

	/** Replaces everything except letters, digits and {@code _}, so names stay safe for the decoder. */
	public static String sanitize(String name) {
		String cleaned = name.replaceAll("[^A-Za-z0-9_]", "_");
		return cleaned.isEmpty() ? "world" : cleaned;
	}

	/** The date in a log file's name, if it is one of our log files. */
	public static Optional<LocalDate> dateOf(String fileName) {
		Matcher matcher = FILE_DATE.matcher(fileName);
		if (!matcher.find()) {
			return Optional.empty();
		}
		try {
			return Optional.of(LocalDate.parse(matcher.group(1)));
		} catch (RuntimeException e) {
			return Optional.empty();
		}
	}
}
