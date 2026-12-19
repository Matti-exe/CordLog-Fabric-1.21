package net.mongomatto.cordlog;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the plugin on MockBukkit's fake server and checks what ends up in the log files.
 */
class CordLogPluginTest {
	private ServerMock server;
	private CordLogPlugin plugin;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		plugin = MockBukkit.load(CordLogPlugin.class);
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private Path logFile(String world, String dimension) {
		return plugin.getDataFolder().toPath().resolve("logs")
				.resolve(world + "-" + dimension + "-log-" + LocalDate.now() + ".txt");
	}

	/** Advances the server past one logging interval and waits for the writer thread. */
	private void logOnce() {
		server.getScheduler().performTicks(plugin.settings().intervalTicks());
		plugin.reload(); // stop() waits for pending writes, then tracking starts again
	}

	private List<String> playerLines(Path file) throws IOException {
		return Files.exists(file) ? Files.readAllLines(file) : List.of();
	}

	@Test
	void logsEveryPlayerInEveryDimension() throws IOException {
		World overworld = server.addSimpleWorld("world");
		WorldMock nether = server.addSimpleWorld("world_nether");
		nether.setEnvironment(World.Environment.NETHER);

		PlayerMock alex = server.addPlayer("Alex");
		alex.teleport(new Location(overworld, 10.7, 64, -20.2));
		PlayerMock steve = server.addPlayer("Steve");
		steve.teleport(new Location(nether, -3.5, 40, 7));

		logOnce();

		List<String> overworldLines = playerLines(logFile("world", "overworld"));
		assertEquals(1, overworldLines.size());
		assertTrue(overworldLines.get(0).matches("\\d{2}:\\d{2}:\\d{2}; Alex; \\(10, 64, -21\\);"), overworldLines.get(0));

		List<String> netherLines = playerLines(logFile("world_nether", "nether"));
		assertEquals(1, netherLines.size());
		assertTrue(netherLines.get(0).endsWith("; Steve; (-4, 40, 7);"), netherLines.get(0));
	}

	@Test
	void skipsExemptPlayersAndSpectatorsWhenConfigured() throws IOException {
		plugin.setAndReload("log-spectators", false);
		World world = server.addSimpleWorld("world");
		PlayerMock exempt = server.addPlayer("Hidden");
		exempt.teleport(world.getSpawnLocation());
		exempt.addAttachment(plugin, PositionTracker.EXEMPT_PERMISSION, true);
		PlayerMock spectator = server.addPlayer("Ghost");
		spectator.teleport(world.getSpawnLocation());
		spectator.setGameMode(GameMode.SPECTATOR);
		PlayerMock normal = server.addPlayer("Alex");
		normal.teleport(world.getSpawnLocation());

		logOnce();

		List<String> lines = playerLines(logFile("world", "overworld"));
		assertEquals(1, lines.size(), lines.toString());
		assertTrue(lines.get(0).contains("; Alex; "));
	}

	@Test
	void onlyWhenMovedSkipsPlayersStandingStill() throws IOException {
		plugin.setAndReload("only-when-moved", true);
		World world = server.addSimpleWorld("world");
		PlayerMock alex = server.addPlayer("Alex");
		alex.teleport(new Location(world, 0, 64, 0));

		server.getScheduler().performTicks(plugin.settings().intervalTicks() * 2L);
		alex.teleport(new Location(world, 5, 64, 0));
		server.getScheduler().performTicks(plugin.settings().intervalTicks());
		plugin.reload();

		List<String> lines = playerLines(logFile("world", "overworld"));
		assertEquals(2, lines.size(), lines.toString());
	}

	@Test
	void commandsChangeTheConfig() {
		PlayerMock admin = server.addPlayer("Admin");
		admin.setOp(true);

		admin.performCommand("cordlog interval 40");
		assertEquals(40, plugin.settings().intervalTicks());
		assertEquals(40, plugin.getConfig().getInt("interval-ticks"));

		admin.performCommand("cordlog interval 5");
		assertEquals(40, plugin.settings().intervalTicks());

		admin.performCommand("wat off");
		assertFalse(plugin.tracker().running());
		admin.performCommand("cordlog on");
		assertTrue(plugin.tracker().running());
	}

	@Test
	void commandNeedsPermission() {
		PlayerMock player = server.addPlayer("Player");
		player.performCommand("cordlog off");
		assertTrue(plugin.tracker().running());
	}

	@Test
	void writesNothingWhenNobodyIsOnline() throws IOException {
		logOnce();
		Path folder = plugin.getDataFolder().toPath().resolve("logs");
		if (Files.exists(folder)) {
			try (Stream<Path> files = Files.list(folder)) {
				assertEquals(0, files.count());
			}
		}
	}
}
