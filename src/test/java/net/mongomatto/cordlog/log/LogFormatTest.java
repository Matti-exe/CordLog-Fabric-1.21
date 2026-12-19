package net.mongomatto.cordlog.log;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LogFormatTest {
	@Test
	void lineMatchesWatFormat() {
		PositionSample sample = new PositionSample("world", "overworld",
				LocalDateTime.of(2026, 12, 19, 9, 5, 0), "Steve", -120, 64, 3500);
		// Seconds are always written, also when they are :00 (WAT drops them there).
		assertEquals("09:05:00; Steve; (-120, 64, 3500);", LogFormat.line(sample));
	}

	@Test
	void fileNameHasNoDashInWorldPart() {
		assertEquals("my_world_2-nether-log-2026-12-19.txt",
				LogFormat.fileName("my-world.2", "nether", LocalDate.of(2026, 12, 19)));
	}

	@Test
	void readsDateFromFileName() {
		assertEquals(Optional.of(LocalDate.of(2026, 1, 2)), LogFormat.dateOf("world-overworld-log-2026-01-02.txt"));
		assertEquals(Optional.empty(), LogFormat.dateOf("notes.txt"));
		assertEquals(Optional.empty(), LogFormat.dateOf("world-overworld-log-2026-13-45.txt"));
	}
}
