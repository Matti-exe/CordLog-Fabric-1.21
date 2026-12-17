package net.mongomatto.cordlog.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.HoverEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Util;
import net.mongomatto.cordlog.CordLog;
import net.mongomatto.cordlog.CordLogClient;
import net.mongomatto.cordlog.CordText;
import net.mongomatto.cordlog.config.CordLogConfig;
import net.mongomatto.cordlog.data.CordEntry;
import net.mongomatto.cordlog.data.CordStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

/**
 * The client-side {@code /cordlog} command.
 */
public final class CordLogCommand {
	private static final int PAGE_SIZE = 8;
	private static final int SUCCESS = 1;
	private static final int FAILURE = 0;

	private static final SuggestionProvider<FabricClientCommandSource> ENTRY_IDS = (context, builder) -> {
		CordStore store = CordLogClient.store();
		if (store != null) {
			for (CordEntry entry : store.entries()) {
				builder.suggest(entry.id, Text.literal(entry.name));
			}
		}
		return builder.buildFuture();
	};

	private CordLogCommand() {
	}

	public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
		dispatcher.register(literal("cordlog")
				.executes(ctx -> help())
				.then(literal("help").executes(ctx -> help()))
				.then(literal("save")
						.executes(ctx -> save(null))
						.then(argument("name", StringArgumentType.greedyString())
								.executes(ctx -> save(StringArgumentType.getString(ctx, "name")))))
				.then(literal("list")
						.executes(ctx -> sendList(1))
						.then(argument("page", IntegerArgumentType.integer(1))
								.executes(ctx -> sendList(IntegerArgumentType.getInteger(ctx, "page")))))
				.then(literal("remove")
						.then(argument("id", IntegerArgumentType.integer(1)).suggests(ENTRY_IDS)
								.executes(ctx -> remove(IntegerArgumentType.getInteger(ctx, "id")))))
				.then(literal("rename")
						.then(argument("id", IntegerArgumentType.integer(1)).suggests(ENTRY_IDS)
								.then(argument("name", StringArgumentType.greedyString())
										.executes(ctx -> rename(
												IntegerArgumentType.getInteger(ctx, "id"),
												StringArgumentType.getString(ctx, "name"))))))
				.then(literal("clear")
						.executes(ctx -> askClear())
						.then(literal("confirm").executes(ctx -> clear())))
				.then(literal("hud").executes(ctx -> {
					CordLogClient.toggleHud();
					return SUCCESS;
				}))
				.then(literal("deaths").executes(ctx -> toggleDeaths()))
				.then(literal("folder").executes(ctx -> openFolder())));
	}

	private static CordStore requireStore() {
		CordStore store = CordLogClient.store();
		if (store == null) {
			CordText.chat(Text.translatable("cordlog.error.no_world").formatted(Formatting.RED));
		}
		return store;
	}

	private static int help() {
		CordText.chat(Text.translatable("cordlog.help.title").formatted(Formatting.YELLOW));
		helpLine("/cordlog save [name]", "cordlog.help.save");
		helpLine("/cordlog list [page]", "cordlog.help.list");
		helpLine("/cordlog remove <id>", "cordlog.help.remove");
		helpLine("/cordlog rename <id> <name>", "cordlog.help.rename");
		helpLine("/cordlog clear", "cordlog.help.clear");
		helpLine("/cordlog hud", "cordlog.help.hud");
		helpLine("/cordlog deaths", "cordlog.help.deaths");
		helpLine("/cordlog folder", "cordlog.help.folder");
		return SUCCESS;
	}

	private static void helpLine(String usage, String descriptionKey) {
		String suggestion = usage.split(" [\\[<]")[0] + " ";
		MinecraftClient.getInstance().inGameHud.getChatHud().addMessage(Text.empty()
				.append(Text.literal(usage).formatted(Formatting.AQUA).styled(style -> style
						.withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, suggestion))))
				.append(Text.literal(" - ").formatted(Formatting.DARK_GRAY))
				.append(Text.translatable(descriptionKey).formatted(Formatting.GRAY)));
	}

	private static int save(String name) {
		if (requireStore() == null) {
			return FAILURE;
		}
		return CordLogClient.logCurrentPosition(name) != null ? SUCCESS : FAILURE;
	}

	public static int sendList(int page) {
		CordStore store = requireStore();
		if (store == null) {
			return FAILURE;
		}
		List<CordEntry> entries = store.entries();
		if (entries.isEmpty()) {
			CordText.chat(Text.translatable("cordlog.list.empty").formatted(Formatting.GRAY));
			return SUCCESS;
		}

		int pages = (entries.size() + PAGE_SIZE - 1) / PAGE_SIZE;
		int current = Math.min(page, pages);
		CordText.chat(Text.translatable("cordlog.list.title", store.worldName(), current, pages).formatted(Formatting.YELLOW));

		// Newest entries first.
		int from = entries.size() - 1 - (current - 1) * PAGE_SIZE;
		int to = Math.max(from - PAGE_SIZE, -1);
		MinecraftClient client = MinecraftClient.getInstance();
		for (int i = from; i > to; i--) {
			client.inGameHud.getChatHud().addMessage(CordText.entryLine(entries.get(i), client.player));
		}

		if (pages > 1) {
			MutableText nav = Text.empty();
			if (current > 1) {
				nav.append(pageButton("cordlog.list.previous", current - 1));
			}
			if (current > 1 && current < pages) {
				nav.append(Text.literal("  "));
			}
			if (current < pages) {
				nav.append(pageButton("cordlog.list.next", current + 1));
			}
			client.inGameHud.getChatHud().addMessage(nav);
		}
		return SUCCESS;
	}

	private static Text pageButton(String key, int page) {
		String command = "/cordlog list " + page;
		return Text.translatable(key).formatted(Formatting.AQUA, Formatting.UNDERLINE).styled(style -> style
				.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))
				.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Text.literal(command))));
	}

	private static int remove(int id) {
		CordStore store = requireStore();
		if (store == null) {
			return FAILURE;
		}
		if (!store.remove(id)) {
			CordText.chat(Text.translatable("cordlog.error.no_entry", id).formatted(Formatting.RED));
			return FAILURE;
		}
		CordText.chat(Text.translatable("cordlog.removed", id).formatted(Formatting.GREEN));
		return SUCCESS;
	}

	private static int rename(int id, String name) {
		CordStore store = requireStore();
		if (store == null) {
			return FAILURE;
		}
		if (!store.rename(id, name.trim())) {
			CordText.chat(Text.translatable("cordlog.error.no_entry", id).formatted(Formatting.RED));
			return FAILURE;
		}
		CordText.chat(Text.translatable("cordlog.renamed", id, name.trim()).formatted(Formatting.GREEN));
		return SUCCESS;
	}

	private static int askClear() {
		CordStore store = requireStore();
		if (store == null) {
			return FAILURE;
		}
		CordText.chat(Text.translatable("cordlog.clear.confirm", store.entries().size())
				.formatted(Formatting.RED)
				.append(" ")
				.append(Text.translatable("cordlog.clear.button").formatted(Formatting.DARK_RED, Formatting.UNDERLINE)
						.styled(style -> style.withClickEvent(
								new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/cordlog clear confirm")))));
		return SUCCESS;
	}

	private static int clear() {
		CordStore store = requireStore();
		if (store == null) {
			return FAILURE;
		}
		int count = store.clear();
		CordText.chat(Text.translatable("cordlog.cleared", count).formatted(Formatting.GREEN));
		return SUCCESS;
	}

	private static int toggleDeaths() {
		CordLogConfig config = CordLogClient.config();
		config.logDeaths = !config.logDeaths;
		config.save();
		CordText.chat(Text.translatable(config.logDeaths ? "cordlog.deaths.enabled" : "cordlog.deaths.disabled"));
		return SUCCESS;
	}

	private static int openFolder() {
		Path folder = CordStore.directory();
		try {
			Files.createDirectories(folder);
		} catch (IOException e) {
			CordLog.LOGGER.error("Could not create {}", folder, e);
		}
		Util.getOperatingSystem().open(folder.toFile());
		return SUCCESS;
	}
}
