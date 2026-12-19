package net.mongomatto.cordlog.log;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrackReaderTest {
	@TempDir
	Path folder;

	@Test
	void parsesWatLines() {
		TrackReader.Line line = TrackReader.parse("14:03:27; Steve; (12, 64, -30);").orElseThrow();
		assertEquals("Steve", line.player());
		assertEquals(12, line.x());
		assertEquals(64, line.y());
		assertEquals(-30, line.z());
		assertEquals(14 * 3600 + 3 * 60 + 27, line.time().toSecondOfDay());
		// The original mod drops the seconds when they are zero.
		assertTrue(TrackReader.parse("14:03; Steve; (1, 2, 3);").isPresent());
		assertTrue(TrackReader.parse("garbage").isEmpty());
		assertTrue(TrackReader.parse("14:03:27; Steve; 1, 2, 3;").isEmpty());
	}

	@Test
	void readsWhatTheWriterWrote() throws IOException {
		LocalDate day = LocalDate.of(2026, 12, 18);
		try (PositionLogWriter writer = new PositionLogWriter(folder)) {
			writer.write(List.of(
					new PositionSample("world", "overworld", day.atTime(10, 0, 5), "Alex", 1, 70, 2),
					new PositionSample("world", "overworld", day.atTime(10, 0, 0), "Alex", 0, 70, 0),
					new PositionSample("world", "overworld", day.plusDays(1).atTime(9, 0), "Steve", 5, 60, 5),
					new PositionSample("world_nether", "nether", day.atTime(10, 0), "Alex", 9, 40, 9)));
		}
		Map<String, List<TrackReader.Point>> tracks = TrackReader.read(folder, "world", day, day.plusDays(1), ZoneOffset.UTC);
		assertEquals(2, tracks.size());
		List<TrackReader.Point> alex = tracks.get("Alex");
		assertEquals(2, alex.size());
		// Sorted by time, and the nether file of the same day is not mixed in.
		assertEquals(0, alex.get(0).x());
		assertEquals(LocalDateTime.of(day, java.time.LocalTime.of(10, 0)).toEpochSecond(ZoneOffset.UTC), alex.get(0).epochSecond());
		assertEquals(1, tracks.get("Steve").size());

		assertEquals(List.of(day, day.plusDays(1)), TrackReader.availableDates(folder, "world"));
		assertEquals(List.of(day), TrackReader.availableDates(folder, "world_nether"));
	}

	@Test
	void worldNamesThatStartWithAnotherWorldNameAreKeptApart() throws IOException {
		LocalDate day = LocalDate.of(2026, 12, 19);
		Files.writeString(folder.resolve("world-overworld-log-2026-12-19.txt"), "10:00:00; A; (1, 2, 3);\n");
		Files.writeString(folder.resolve("world-two-overworld-log-2026-12-19.txt"), "10:00:00; B; (1, 2, 3);\n");
		assertEquals(List.of("A"), List.copyOf(TrackReader.read(folder, "world", day, day, ZoneOffset.UTC).keySet()));
	}

	@Test
	void missingFolderGivesNoTracks() throws IOException {
		Path missing = folder.resolve("nothing");
		assertTrue(TrackReader.read(missing, "world", LocalDate.now(), LocalDate.now(), ZoneOffset.UTC).isEmpty());
		assertTrue(TrackReader.availableDates(missing, "world").isEmpty());
	}
}
