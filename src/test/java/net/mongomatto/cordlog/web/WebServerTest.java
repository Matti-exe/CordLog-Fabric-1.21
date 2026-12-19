package net.mongomatto.cordlog.web;

import net.mongomatto.cordlog.log.TrackReader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebServerTest {
	private final HttpClient client = HttpClient.newHttpClient();
	private WebServer server;

	private static final class FakeBackend implements MapBackend {
		@Override
		public String infoJson() {
			return "{\"ok\":true}";
		}

		@Override
		public String tracksJson(String world, LocalDate from, LocalDate to) {
			Map<String, List<TrackReader.Point>> players = new LinkedHashMap<>();
			players.put("Al\"ex", List.of(new TrackReader.Point(100, 1, 2, 3), new TrackReader.Point(105, 4, 5, 6)));
			return MapJson.tracks(world, from, to, players);
		}

		@Override
		public String liveJson() {
			return MapJson.live(1, List.of());
		}

		@Override
		public byte[] tilePng(String world, int zoom, int x, int z) {
			return x == 1 ? new byte[] {1, 2, 3} : null;
		}

		@Override
		public byte[] tileHeights(String world, int zoom, int x, int z) {
			return null;
		}
	}

	private int start(String password) throws IOException {
		server = new WebServer(new FakeBackend(), Logger.getLogger("test"), password);
		server.start("127.0.0.1", 0);
		return server.port();
	}

	@AfterEach
	void stop() {
		if (server != null) {
			server.stop();
		}
	}

	private HttpResponse<String> get(int port, String path, String... headers) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
		if (headers.length > 0) {
			request.headers(headers);
		}
		return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	@Test
	void servesTheWebAppAndTheApi() throws Exception {
		int port = start("");
		HttpResponse<String> page = get(port, "/");
		assertEquals(200, page.statusCode());
		assertTrue(page.body().contains("CordLog"));
		assertTrue(page.headers().firstValue("Content-Type").orElse("").startsWith("text/html"));
		assertEquals(200, get(port, "/vendor/leaflet.js").statusCode());

		assertEquals("{\"ok\":true}", get(port, "/api/info").body());
		HttpResponse<String> tracks = get(port, "/api/tracks?world=world&from=2026-12-18&to=2026-12-19");
		assertEquals("{\"world\":\"world\",\"from\":\"2026-12-18\",\"to\":\"2026-12-19\",\"players\":"
				+ "[{\"name\":\"Al\\\"ex\",\"start\":100,\"points\":[0,1,2,3,5,4,5,6]}]}", tracks.body());
		assertEquals(400, get(port, "/api/tracks?world=world&from=yesterday").statusCode());

		assertEquals(200, get(port, "/api/tiles/world/0/1/-5.png").statusCode());
		assertEquals(204, get(port, "/api/tiles/world/0/2/-5.png").statusCode());
		assertEquals(204, get(port, "/api/heights/world/0/1/-5.bin").statusCode());
		assertEquals(404, get(port, "/api/tiles/world/0/1/-5.bin").statusCode());
	}

	@Test
	void doesNotServeFilesOutsideTheWebFolder() throws Exception {
		int port = start("");
		assertEquals(404, get(port, "/../plugin.yml").statusCode());
		assertEquals(404, get(port, "/%2e%2e/plugin.yml").statusCode());
		assertEquals(404, get(port, "/vendor/../../config.yml").statusCode());
		assertEquals(404, get(port, "/nope.html").statusCode());
	}

	@Test
	void compressesBigResponses() throws Exception {
		int port = start("");
		HttpResponse<String> response = get(port, "/app.js", "Accept-Encoding", "gzip");
		assertEquals("gzip", response.headers().firstValue("Content-Encoding").orElse(""));
	}

	@Test
	void asksForThePasswordWhenOneIsSet() throws Exception {
		int port = start("secret");
		assertEquals(401, get(port, "/api/info").statusCode());
		String wrong = Base64.getEncoder().encodeToString("x:nope".getBytes(StandardCharsets.UTF_8));
		assertEquals(401, get(port, "/api/info", "Authorization", "Basic " + wrong).statusCode());
		String right = Base64.getEncoder().encodeToString("anyone:secret".getBytes(StandardCharsets.UTF_8));
		assertEquals(200, get(port, "/api/info", "Authorization", "Basic " + right).statusCode());
	}

	@Test
	void jsonStringsAreEscaped() {
		assertEquals("\"a\\\"b\\\\c\\n\\u003c/script>\"", MapJson.string("a\"b\\c\n</script>"));
		assertEquals("2.5", MapJson.number(2.5));
		assertEquals("3", MapJson.number(3.0));
		assertEquals("0", MapJson.number(Double.NaN));
	}
}
