package net.mongomatto.cordlog;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.mongomatto.cordlog.map.TileService;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;

import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * {@code /cordlog} (alias {@code /wat}): status, on, off, interval &lt;ticks&gt;, render, reload.
 */
public final class CordLogCommand implements BasicCommand {
	private static final List<String> SUBCOMMANDS = List.of("status", "on", "off", "interval", "render", "reload");
	private static final int MAX_RENDER_RADIUS = 4096;

	private final CordLogPlugin plugin;

	public CordLogCommand(CordLogPlugin plugin) {
		this.plugin = plugin;
	}

	@Override
	public void execute(CommandSourceStack source, String[] args) {
		CommandSender sender = source.getSender();
		String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
		switch (sub) {
			case "status" -> status(sender);
			case "on" -> {
				plugin.setAndReload("enabled", true);
				reply(sender, "Position logging enabled.", NamedTextColor.GREEN);
			}
			case "off" -> {
				plugin.setAndReload("enabled", false);
				reply(sender, "Position logging disabled.", NamedTextColor.YELLOW);
			}
			case "interval" -> interval(sender, args);
			case "render" -> render(source, args);
			case "reload" -> {
				plugin.reload();
				reply(sender, "Config reloaded.", NamedTextColor.GREEN);
			}
			default -> reply(sender, "Usage: /cordlog <status|on|off|interval <ticks>|render [radius|cancel]|reload>", NamedTextColor.RED);
		}
	}

	private void status(CommandSender sender) {
		Settings settings = plugin.settings();
		PositionTracker tracker = plugin.tracker();
		reply(sender, "CordLog " + plugin.getPluginMeta().getVersion(), NamedTextColor.GOLD);
		line(sender, "Logging", tracker.running() ? "on" : "off");
		line(sender, "Interval", settings.intervalTicks() + " ticks (" + settings.intervalTicks() / 20.0 + " s)");
		line(sender, "Players in last sample", String.valueOf(tracker.lastSampleSize()));
		line(sender, "Lines written since start", String.valueOf(tracker.writer().linesWritten()));
		line(sender, "Only when moved", String.valueOf(settings.onlyWhenMoved()));
		line(sender, "Delete after", settings.deleteAfterDays() == 0 ? "never" : settings.deleteAfterDays() + " days");
		line(sender, "Folder", tracker.writer().folder().toString());
		String address = plugin.webAddress();
		line(sender, "Web map", address == null ? "off" : address);
		TileService tiles = plugin.tiles();
		if (tiles != null) {
			line(sender, "Map tiles", tiles.renderedTiles() + " rendered since start, " + tiles.queuedTiles() + " waiting");
		}
	}

	private void render(CommandSourceStack source, String[] args) {
		CommandSender sender = source.getSender();
		TileService tiles = plugin.tiles();
		if (tiles == null) {
			reply(sender, "The web map is off. Turn it on with web.enabled in config.yml.", NamedTextColor.RED);
			return;
		}
		if (args.length >= 2 && args[1].equalsIgnoreCase("cancel")) {
			reply(sender, "Dropped " + tiles.cancelQueued() + " waiting map tiles.", NamedTextColor.YELLOW);
			return;
		}
		int radius = plugin.settings().web().renderRadius();
		if (args.length >= 2) {
			try {
				radius = Integer.parseInt(args[1]);
			} catch (NumberFormatException e) {
				reply(sender, "Usage: /cordlog render [radius in blocks|cancel]", NamedTextColor.RED);
				return;
			}
		}
		if (radius < 0 || radius > MAX_RENDER_RADIUS) {
			reply(sender, "The radius must be between 0 and " + MAX_RENDER_RADIUS + " blocks.", NamedTextColor.RED);
			return;
		}
		Entity executor = source.getExecutor();
		Location center = executor != null ? executor.getLocation() : source.getLocation();
		if (center.getWorld() == null) {
			center = plugin.getServer().getWorlds().get(0).getSpawnLocation();
		}
		String world = center.getWorld().getName();
		int x = center.getBlockX();
		int z = center.getBlockZ();
		int finalRadius = radius;
		plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
			int queued = tiles.requestArea(world, x, z, finalRadius, true);
			reply(sender, "Rendering " + queued + " map tiles around " + x + ", " + z + " in " + world
					+ ". Existing chunks only; nothing new is generated.", NamedTextColor.GREEN);
		});
	}

	private void interval(CommandSender sender, String[] args) {
		if (args.length < 2) {
			reply(sender, "Usage: /cordlog interval <ticks>  (20 ticks = 1 second, minimum "
					+ Settings.MIN_INTERVAL_TICKS + ")", NamedTextColor.RED);
			return;
		}
		int ticks;
		try {
			ticks = Integer.parseInt(args[1]);
		} catch (NumberFormatException e) {
			reply(sender, "'" + args[1] + "' is not a number.", NamedTextColor.RED);
			return;
		}
		if (ticks < Settings.MIN_INTERVAL_TICKS) {
			reply(sender, "The interval must be at least " + Settings.MIN_INTERVAL_TICKS + " ticks.", NamedTextColor.RED);
			return;
		}
		plugin.setAndReload("interval-ticks", ticks);
		reply(sender, "Positions are now logged every " + ticks + " ticks.", NamedTextColor.GREEN);
	}

	private static void line(CommandSender sender, String key, String value) {
		sender.sendMessage(Component.text(key + ": ", NamedTextColor.GRAY).append(Component.text(value, NamedTextColor.WHITE)));
	}

	private static void reply(CommandSender sender, String message, NamedTextColor color) {
		sender.sendMessage(Component.text(message, color));
	}

	@Override
	public Collection<String> suggest(CommandSourceStack source, String[] args) {
		if (args.length <= 1) {
			String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
			return SUBCOMMANDS.stream().filter(s -> s.startsWith(prefix)).toList();
		}
		if (args.length == 2 && args[0].equalsIgnoreCase("interval")) {
			return List.of("20", "100", "200", "1200");
		}
		if (args.length == 2 && args[0].equalsIgnoreCase("render")) {
			return List.of("256", "512", "1024", "cancel");
		}
		return List.of();
	}

	@Override
	public String permission() {
		return "cordlog.admin";
	}
}
