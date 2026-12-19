package net.mongomatto.cordlog.log;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PositionLogWriterTest {
	private static final LocalDateTime NOON = LocalDateTime.of(2026, 12, 19, 12, 0, 5);

	@TempDir
	Path dir;

	@Test
	void writesOneFilePerWorldAndDimension() throws IOException {
		try (PositionLogWriter writer = new PositionLogWriter(dir.resolve("logs"))) {
			writer.write(List.of(
					new PositionSample("world", "overworld", NOON, "Alex", 1, 70, 2),
					new PositionSample("world_nether", "nether", NOON, "Steve", -5, 40, 9),
					new PositionSample("world", "overworld", NOON.plusSeconds(5), "Alex", 3, 70, 2)));
			assertEquals(3, writer.linesWritten());
		}
		assertEquals(List.of("12:00:05; Alex; (1, 70, 2);", "12:00:10; Alex; (3, 70, 2);"),
				Files.readAllLines(dir.resolve("logs/world-overworld-log-2026-12-19.txt")));
		assertEquals(List.of("12:00:05; Steve; (-5, 40, 9);"),
				Files.readAllLines(dir.resolve("logs/world_nether-nether-log-2026-12-19.txt")));
	}

	@Test
	void appendsAcrossRestarts() throws IOException {
		for (int i = 0; i < 2; i++) {
			try (PositionLogWriter writer = new PositionLogWriter(dir)) {
				writer.write(List.of(new PositionSample("world", "end", NOON, "Alex", i, 50, 0)));
			}
		}
		assertEquals(2, Files.readAllLines(dir.resolve("world-end-log-2026-12-19.txt")).size());
	}

	@Test
	void startsNewFileAtMidnight() throws IOException {
		LocalDateTime beforeMidnight = LocalDateTime.of(2026, 12, 19, 23, 59, 59);
		try (PositionLogWriter writer = new PositionLogWriter(dir)) {
			writer.write(List.of(new PositionSample("world", "overworld", beforeMidnight, "Alex", 0, 64, 0)));
			writer.write(List.of(new PositionSample("world", "overworld", beforeMidnight.plusSeconds(2), "Alex", 1, 64, 0)));
		}
		assertEquals(List.of("23:59:59; Alex; (0, 64, 0);"), Files.readAllLines(dir.resolve("world-overworld-log-2026-12-19.txt")));
		assertEquals(List.of("00:00:01; Alex; (1, 64, 0);"), Files.readAllLines(dir.resolve("world-overworld-log-2026-12-20.txt")));
	}

	@Test
	void deletesOnlyOldLogFiles() throws IOException {
		Files.writeString(dir.resolve("world-overworld-log-2026-12-01.txt"), "x");
		Files.writeString(dir.resolve("world-overworld-log-2026-12-15.txt"), "x");
		Files.writeString(dir.resolve("readme.txt"), "keep me");
		try (PositionLogWriter writer = new PositionLogWriter(dir)) {
			assertEquals(1, writer.deleteOlderThan(LocalDate.of(2026, 12, 10)));
		}
		assertFalse(Files.exists(dir.resolve("world-overworld-log-2026-12-01.txt")));
		assertTrue(Files.exists(dir.resolve("world-overworld-log-2026-12-15.txt")));
		assertTrue(Files.exists(dir.resolve("readme.txt")));
	}

	/**
	 * Reads the output the same way the Player Tracker Decoder app does: the date from the end of
	 * the file name, the world from before the first '-', and each line split on ';'.
	 */
	@Test
	void outputCanBeReadLikeTheDecoderApp() throws IOException {
		try (PositionLogWriter writer = new PositionLogWriter(dir)) {
			writer.write(List.of(
					new PositionSample("world", "overworld", NOON, "Alex", -1234, -59, 5678),
					new PositionSample("world", "overworld", NOON, "Steve_2", 7, 320, -8)));
		}
		try (Stream<Path> files = Files.list(dir)) {
			Path file = files.findFirst().orElseThrow();
			String name = file.getFileName().toString();
			String fileDate = name.substring(name.lastIndexOf('-') - 7, name.lastIndexOf('-') + 3);
			assertEquals(LocalDate.of(2026, 12, 19), LocalDate.parse(fileDate, DateTimeFormatter.ofPattern("yyyy-MM-dd")));
			assertEquals("world", name.substring(0, name.indexOf('-')));

			List<String> lines = Files.readAllLines(file);
			String[] items = lines.get(0).split(";");
			assertEquals(NOON, LocalDateTime.parse(fileDate + ";" + items[0], DateTimeFormatter.ofPattern("yyyy-MM-dd;HH:mm:ss")));
			assertEquals("Alex", items[1].trim());
			String[] xyz = items[2].replace(" (", "").replace(")", "").split(", ");
			assertEquals(-1234, Integer.parseInt(xyz[0]));
			assertEquals(-59, Integer.parseInt(xyz[1]));
			assertEquals(5678, Integer.parseInt(xyz[2]));
			assertEquals(" Steve_2", lines.get(1).split(";")[1]);
		}
	}
}
