package net.mongomatto.cordlog.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;
import net.mongomatto.cordlog.CordLog;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Small JSON config stored at {@code config/cord-log.json}.
 */
public final class CordLogConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve(CordLog.MOD_ID + ".json");

	/** Show the coordinate overlay in the top-left corner. */
	public boolean hudEnabled = true;
	/** Automatically log the position where the player dies. */
	public boolean logDeaths = true;

	public static CordLogConfig load() {
		if (Files.exists(FILE)) {
			try (Reader reader = Files.newBufferedReader(FILE)) {
				CordLogConfig config = GSON.fromJson(reader, CordLogConfig.class);
				if (config != null) {
					return config;
				}
			} catch (IOException | JsonParseException e) {
				CordLog.LOGGER.error("Could not read {}, using defaults", FILE, e);
			}
		}
		CordLogConfig config = new CordLogConfig();
		config.save();
		return config;
	}

	public void save() {
		try {
			Files.createDirectories(FILE.getParent());
			try (Writer writer = Files.newBufferedWriter(FILE)) {
				GSON.toJson(this, writer);
			}
		} catch (IOException e) {
			CordLog.LOGGER.error("Could not save {}", FILE, e);
		}
	}
}
