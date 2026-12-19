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
		String notifyMessage,
		Web web) {

	public static final int MIN_INTERVAL_TICKS = 20;

	/** The {@code web:} section: the built-in map website. */
	public record Web(
			boolean enabled,
			int port,
			String bindAddress,
			String password,
			boolean showLivePlayers,
			boolean renderOnRequest,
			boolean renderAroundPlayers,
			int renderRadius,
			int tileMaxAgeMinutes) {

		/** Settings that need the web server to be restarted when they change. */
		boolean sameServer(Web other) {
			return other != null && enabled == other.enabled && port == other.port
					&& bindAddress.equals(other.bindAddress) && password.equals(other.password)
					&& tileMaxAgeMinutes == other.tileMaxAgeMinutes;
		}
	}

	public static Settings from(FileConfiguration config) {
		Web web = new Web(
				config.getBoolean("web.enabled", true),
				clamp(config.getInt("web.port", 8150), 1, 65535),
				config.getString("web.bind-address", "").trim(),
				config.getString("web.password", ""),
				config.getBoolean("web.show-live-players", true),
				config.getBoolean("web.render.on-request", true),
				config.getBoolean("web.render.around-players", true),
				clamp(config.getInt("web.render.radius", 256), 0, 2048),
				clamp(config.getInt("web.render.refresh-after-minutes", 30), 1, 60 * 24 * 365));
		return new Settings(
				config.getBoolean("enabled", true),
				Math.max(MIN_INTERVAL_TICKS, config.getInt("interval-ticks", 100)),
				config.getString("log-folder", "logs"),
				config.getBoolean("only-when-moved", false),
				config.getBoolean("log-spectators", true),
				Math.max(0, config.getInt("delete-after-days", 0)),
				config.getBoolean("notify-players.enabled", false),
				config.getString("notify-players.message", ""),
				web);
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}
}
