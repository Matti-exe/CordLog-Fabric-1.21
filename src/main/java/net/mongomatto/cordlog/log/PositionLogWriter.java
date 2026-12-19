package net.mongomatto.cordlog.log;

import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Appends position samples to the daily log files. Keeps the files of the current day open and
 * switches to new files when the date changes. Not tied to Bukkit, so it can be tested on its own.
 * <p>
 * All methods are synchronized; the plugin calls them from a single background thread.
 */
public final class PositionLogWriter implements Closeable {
	private final Path folder;
	private final Map<Path, BufferedWriter> openFiles = new HashMap<>();
	private LocalDate openDate;
	private long linesWritten;

	public PositionLogWriter(Path folder) {
		this.folder = folder;
	}

	public Path folder() {
		return folder;
	}

	/** Lines written since this writer was created. */
	public synchronized long linesWritten() {
		return linesWritten;
	}

	/**
	 * Writes the samples and flushes them to disk.
	 */
	public synchronized void write(List<PositionSample> samples) throws IOException {
		if (samples.isEmpty()) {
			return;
		}
		Files.createDirectories(folder);
		for (PositionSample sample : samples) {
			LocalDate date = sample.time().toLocalDate();
			if (!date.equals(openDate)) {
				closeOpenFiles();
				openDate = date;
			}
			Path file = folder.resolve(LogFormat.fileName(sample.world(), sample.dimension(), date));
			BufferedWriter writer = openFiles.get(file);
			if (writer == null) {
				writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
						StandardOpenOption.CREATE, StandardOpenOption.APPEND, StandardOpenOption.WRITE);
				openFiles.put(file, writer);
			}
			writer.write(LogFormat.line(sample));
			writer.write('\n');
			linesWritten++;
		}
		for (BufferedWriter writer : openFiles.values()) {
			writer.flush();
		}
	}

	/**
	 * Deletes log files whose date is before {@code cutoff}. Files of the current day are never touched.
	 *
	 * @return how many files were deleted
	 */
	public synchronized int deleteOlderThan(LocalDate cutoff) throws IOException {
		if (!Files.isDirectory(folder)) {
			return 0;
		}
		int deleted = 0;
		try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.txt")) {
			for (Path file : files) {
				Optional<LocalDate> date = LogFormat.dateOf(file.getFileName().toString());
				if (date.isPresent() && date.get().isBefore(cutoff) && !openFiles.containsKey(file)) {
					Files.delete(file);
					deleted++;
				}
			}
		}
		return deleted;
	}

	private void closeOpenFiles() throws IOException {
		IOException failure = null;
		for (BufferedWriter writer : openFiles.values()) {
			try {
				writer.close();
			} catch (IOException e) {
				failure = e;
			}
		}
		openFiles.clear();
		if (failure != null) {
			throw failure;
		}
	}

	@Override
	public synchronized void close() throws IOException {
		closeOpenFiles();
		openDate = null;
	}
}
