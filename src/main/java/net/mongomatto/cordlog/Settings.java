package net.mongomatto.cordlog;

import org.bukkit.configuration.file.FileConfiguration;

/**
 * Values from {@code config.yml}, read once on startup and on {@code /cordlog reload}.
 */
public record Settings(
		boolean enabled,
		int intervalTicks,
		String logFolder,
		boolean onlyWhenMoved,
		boolean logSpectators,
		int deleteAfterDays,
		boolean notifyPlayers,
		String notifyMessage) {

	public static final int MIN_INTERVAL_TICKS = 20;

	public static Settings from(FileConfiguration config) {
		return new Settings(
				config.getBoolean("enabled", true),
				Math.max(MIN_INTERVAL_TICKS, config.getInt("interval-ticks", 100)),
				config.getString("log-folder", "logs"),
				config.getBoolean("only-when-moved", false),
				config.getBoolean("log-spectators", true),
				Math.max(0, config.getInt("delete-after-days", 0)),
				config.getBoolean("notify-players.enabled", false),
				config.getString("notify-players.message", ""));
	}
}
