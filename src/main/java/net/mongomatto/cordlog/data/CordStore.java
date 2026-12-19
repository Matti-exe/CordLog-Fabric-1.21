package net.mongomatto.cordlog.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.util.WorldSavePath;
import net.mongomatto.cordlog.CordLog;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * All logged positions for one world or server, saved as
 * {@code .minecraft/cordlog/<world>.json}.
 */
public final class CordStore {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private final Path file;
	private final String worldName;
	private Data data = new Data();

	private CordStore(Path file, String worldName) {
		this.file = file;
		this.worldName = worldName;
	}

	public static Path directory() {
		return FabricLoader.getInstance().getGameDir().resolve("cordlog");
	}

	/**
	 * Opens the store for whatever world/server the client is currently connected to.
	 */
	public static CordStore openForCurrentWorld(MinecraftClient client) {
		String key;
		String display;
		IntegratedServer server = client.getServer();
		ServerInfo serverInfo = client.getCurrentServerEntry();
		if (server != null) {
			// Use the save folder name, it is unique (the level name is not).
			Path root = server.getSavePath(WorldSavePath.ROOT).toAbsolutePath().normalize();
			Path folder = root.getFileName();
			display = folder != null ? folder.toString() : server.getSaveProperties().getLevelName();
			key = "singleplayer_" + display;
		} else if (serverInfo != null) {
			if (serverInfo.isRealm()) {
				display = serverInfo.name;
				key = "realms_" + serverInfo.name;
			} else {
				display = serverInfo.address;
				key = "multiplayer_" + serverInfo.address;
			}
		} else {
			display = "unknown";
			key = "unknown";
		}

		CordStore store = new CordStore(directory().resolve(sanitize(key) + ".json"), display);
		store.load();
		return store;
	}

	private static String sanitize(String name) {
		String cleaned = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
		return cleaned.isEmpty() ? "unnamed" : cleaned;
	}

	public String worldName() {
		return worldName;
	}

	public Path file() {
		return file;
	}

	public List<CordEntry> entries() {
		return Collections.unmodifiableList(data.entries);
	}

	/** The id the next added entry will get. */
	public int nextId() {
		return data.nextId;
	}

	public Optional<CordEntry> get(int id) {
		return data.entries.stream().filter(e -> e.id == id).findFirst();
	}

	public Optional<CordEntry> latest() {
		return data.entries.isEmpty() ? Optional.empty() : Optional.of(data.entries.get(data.entries.size() - 1));
	}

	public CordEntry add(CordEntry entry) {
		entry.id = data.nextId++;
		data.entries.add(entry);
		save();
		return entry;
	}

	public boolean remove(int id) {
		boolean removed = data.entries.removeIf(e -> e.id == id);
		if (removed) {
			save();
		}
		return removed;
	}

	public boolean rename(int id, String name) {
		Optional<CordEntry> entry = get(id);
		entry.ifPresent(e -> {
			e.name = name;
			save();
		});
		return entry.isPresent();
	}

	public int clear() {
		int count = data.entries.size();
		data.entries.clear();
		data.nextId = 1;
		save();
		return count;
	}

	private void load() {
		if (!Files.exists(file)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(file)) {
			Data loaded = GSON.fromJson(reader, Data.class);
			if (loaded != null) {
				if (loaded.entries == null) {
					loaded.entries = new ArrayList<>();
				}
				loaded.entries.removeIf(e -> e == null);
				// Make sure ids never collide, even if the file was edited by hand.
				int maxId = loaded.entries.stream().mapToInt(e -> e.id).max().orElse(0);
				loaded.nextId = Math.max(loaded.nextId, maxId + 1);
				data = loaded;
			}
		} catch (IOException | JsonParseException e) {
			CordLog.LOGGER.error("Could not read {}", file, e);
			backupBrokenFile();
		}
	}

	private void backupBrokenFile() {
		try {
			Path backup = file.resolveSibling(file.getFileName() + ".broken-" + System.currentTimeMillis());
			Files.move(file, backup);
			CordLog.LOGGER.warn("Moved unreadable coordinate log to {}", backup);
		} catch (IOException e) {
			CordLog.LOGGER.error("Could not back up {}", file, e);
		}
	}

	private void save() {
		try {
			Files.createDirectories(file.getParent());
			Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
			try (Writer writer = Files.newBufferedWriter(tmp)) {
				GSON.toJson(data, writer);
			}
			try {
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException e) {
			CordLog.LOGGER.error("Could not save {}", file, e);
		}
	}

	/** On-disk layout. */
	private static final class Data {
		int nextId = 1;
		List<CordEntry> entries = new ArrayList<>();
	}
}
