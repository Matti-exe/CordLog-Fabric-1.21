package net.mongomatto.cordlog;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;

import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * {@code /cordlog} (alias {@code /wat}): status, on, off, interval &lt;ticks&gt;, reload.
 */
public final class CordLogCommand implements BasicCommand {
	private static final List<String> SUBCOMMANDS = List.of("status", "on", "off", "interval", "reload");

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
			case "reload" -> {
				plugin.reload();
				reply(sender, "Config reloaded.", NamedTextColor.GREEN);
			}
			default -> reply(sender, "Usage: /cordlog <status|on|off|interval <ticks>|reload>", NamedTextColor.RED);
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
		return List.of();
	}

	@Override
	public String permission() {
		return "cordlog.admin";
	}
}
