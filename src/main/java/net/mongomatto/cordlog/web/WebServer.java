package net.mongomatto.cordlog.web;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPOutputStream;

/**
 * Small built-in web server for the map, based on the JDK's own HTTP server, so no extra
 * software is needed. Serves the web app from the plugin jar and a JSON / tile API.
 */
public final class WebServer {
	private static final Pattern TILE = Pattern.compile("^/api/(tiles|heights)/([^/]+)/(-?\\d+)/(-?\\d+)/(-?\\d+)\\.(png|bin)$");
	private static final Pattern STATIC_PATH = Pattern.compile("^/[A-Za-z0-9_\\-./]*$");
	private static final Map<String, String> TYPES = Map.of(
			"html", "text/html; charset=utf-8",
			"js", "text/javascript; charset=utf-8",
			"css", "text/css; charset=utf-8",
			"png", "image/png",
			"svg", "image/svg+xml",
			"txt", "text/plain; charset=utf-8",
			"json", "application/json; charset=utf-8");

	private final MapBackend backend;
	private final Logger logger;
	private final String password;
	private final ClassLoader resources;
	private HttpServer server;
	private ExecutorService executor;

	public WebServer(MapBackend backend, Logger logger, String password) {
		this.backend = backend;
		this.logger = logger;
		this.password = password == null ? "" : password;
		this.resources = WebServer.class.getClassLoader();
	}

	public void start(String bindAddress, int port) throws IOException {
		InetSocketAddress address = bindAddress == null || bindAddress.isBlank()
				? new InetSocketAddress(port)
				: new InetSocketAddress(bindAddress, port);
		server = HttpServer.create(address, 32);
		executor = Executors.newFixedThreadPool(8, runnable -> {
			Thread thread = new Thread(runnable, "CordLog web");
			thread.setDaemon(true);
			return thread;
		});
		server.setExecutor(executor);
		server.createContext("/", this::handle);
		server.start();
	}

	public int port() {
		return server.getAddress().getPort();
	}

	public void stop() {
		if (server != null) {
			server.stop(0);
			server = null;
		}
		if (executor != null) {
			executor.shutdownNow();
			executor = null;
		}
	}

	private void handle(HttpExchange exchange) throws IOException {
		try (exchange) {
			if (!"GET".equals(exchange.getRequestMethod()) && !"HEAD".equals(exchange.getRequestMethod())) {
				send(exchange, 405, "text/plain; charset=utf-8", "Method not allowed".getBytes(StandardCharsets.UTF_8), false);
				return;
			}
			if (!authorized(exchange)) {
				exchange.getResponseHeaders().set("WWW-Authenticate", "Basic realm=\"CordLog map\", charset=\"UTF-8\"");
				send(exchange, 401, "text/plain; charset=utf-8", "Password required".getBytes(StandardCharsets.UTF_8), false);
				return;
			}
			String path = exchange.getRequestURI().getRawPath();
			if (path.startsWith("/api/")) {
				handleApi(exchange, path);
			} else {
				handleStatic(exchange, path);
			}
		} catch (ClientGoneException e) {
			// The browser cancelled the request, e.g. a tile that scrolled out of view. Nothing to do.
		} catch (Exception e) {
			logger.log(Level.WARNING, "Web map request failed: " + exchange.getRequestURI(), e);
			try {
				send(exchange, 500, "text/plain; charset=utf-8", "Internal error".getBytes(StandardCharsets.UTF_8), false);
			} catch (IOException ignored) {
				// The connection is gone.
			}
		}
	}

	private boolean authorized(HttpExchange exchange) {
		if (password.isEmpty()) {
			return true;
		}
		String header = exchange.getRequestHeaders().getFirst("Authorization");
		if (header == null || !header.startsWith("Basic ")) {
			return false;
		}
		try {
			String decoded = new String(Base64.getDecoder().decode(header.substring(6).trim()), StandardCharsets.UTF_8);
			String given = decoded.substring(decoded.indexOf(':') + 1);
			return MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), password.getBytes(StandardCharsets.UTF_8));
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	private void handleApi(HttpExchange exchange, String path) throws IOException {
		Map<String, String> query = query(exchange.getRequestURI().getRawQuery());
		switch (path) {
			case "/api/info" -> json(exchange, backend.infoJson());
			case "/api/live" -> json(exchange, backend.liveJson());
			case "/api/tracks" -> {
				LocalDate from;
				LocalDate to;
				try {
					from = LocalDate.parse(query.getOrDefault("from", ""));
					to = LocalDate.parse(query.getOrDefault("to", query.getOrDefault("from", "")));
				} catch (DateTimeParseException e) {
					send(exchange, 400, "text/plain; charset=utf-8", "Use from=yyyy-MM-dd&to=yyyy-MM-dd".getBytes(StandardCharsets.UTF_8), false);
					return;
				}
				String result = backend.tracksJson(query.getOrDefault("world", ""), from, to);
				if (result == null) {
					notFound(exchange);
				} else {
					json(exchange, result);
				}
			}
			default -> {
				Matcher tile = TILE.matcher(path);
				if (!tile.matches()) {
					notFound(exchange);
					return;
				}
				String world = URLDecoder.decode(tile.group(2), StandardCharsets.UTF_8);
				int zoom;
				int x;
				int z;
				try {
					zoom = Integer.parseInt(tile.group(3));
					x = Integer.parseInt(tile.group(4));
					z = Integer.parseInt(tile.group(5));
				} catch (NumberFormatException e) {
					notFound(exchange);
					return;
				}
				boolean colors = tile.group(1).equals("tiles");
				if (colors != tile.group(6).equals("png")) {
					notFound(exchange);
					return;
				}
				byte[] data = colors ? backend.tilePng(world, zoom, x, z) : backend.tileHeights(world, zoom, x, z);
				if (data == null) {
					exchange.getResponseHeaders().set("Cache-Control", "no-store");
					send(exchange, 204, "text/plain", new byte[0], false);
					return;
				}
				exchange.getResponseHeaders().set("Cache-Control", "no-cache");
				send(exchange, 200, colors ? "image/png" : "application/octet-stream", data, !colors);
			}
		}
	}

	private void handleStatic(HttpExchange exchange, String path) throws IOException {
		if (path.equals("/")) {
			path = "/index.html";
		}
		if (!STATIC_PATH.matcher(path).matches() || path.contains("..")) {
			notFound(exchange);
			return;
		}
		byte[] data;
		try (InputStream in = resources.getResourceAsStream("web" + path)) {
			if (in == null) {
				notFound(exchange);
				return;
			}
			data = in.readAllBytes();
		}
		String extension = path.substring(path.lastIndexOf('.') + 1);
		String type = TYPES.getOrDefault(extension, "application/octet-stream");
		exchange.getResponseHeaders().set("Cache-Control", path.startsWith("/vendor/") ? "max-age=86400" : "no-cache");
		send(exchange, 200, type, data, !extension.equals("png"));
	}

	private void json(HttpExchange exchange, String body) throws IOException {
		exchange.getResponseHeaders().set("Cache-Control", "no-store");
		send(exchange, 200, "application/json; charset=utf-8", body.getBytes(StandardCharsets.UTF_8), true);
	}

	private void notFound(HttpExchange exchange) throws IOException {
		send(exchange, 404, "text/plain; charset=utf-8", "Not found".getBytes(StandardCharsets.UTF_8), false);
	}

	private static void send(HttpExchange exchange, int status, String type, byte[] body, boolean compressible) throws IOException {
		Headers headers = exchange.getResponseHeaders();
		headers.set("Content-Type", type);
		headers.set("X-Content-Type-Options", "nosniff");
		String accept = exchange.getRequestHeaders().getFirst("Accept-Encoding");
		if (compressible && body.length > 1024 && accept != null && accept.contains("gzip")) {
			ByteArrayOutputStream buffer = new ByteArrayOutputStream(body.length / 3);
			try (GZIPOutputStream gzip = new GZIPOutputStream(buffer)) {
				gzip.write(body);
			}
			body = buffer.toByteArray();
			headers.set("Content-Encoding", "gzip");
		}
		boolean head = "HEAD".equals(exchange.getRequestMethod());
		try {
			if (status == 204 || status == 304) {
				exchange.sendResponseHeaders(status, -1);
				return;
			}
			exchange.sendResponseHeaders(status, head ? -1 : body.length);
			if (!head) {
				try (OutputStream out = exchange.getResponseBody()) {
					out.write(body);
				}
			}
		} catch (IOException e) {
			throw new ClientGoneException(e);
		}
	}

	/** Writing the answer failed because the browser closed the connection. */
	private static final class ClientGoneException extends IOException {
		ClientGoneException(IOException cause) {
			super(cause);
		}
	}

	private static Map<String, String> query(String raw) {
		Map<String, String> result = new HashMap<>();
		if (raw == null || raw.isEmpty()) {
			return result;
		}
		for (String pair : raw.split("&")) {
			int eq = pair.indexOf('=');
			String key = URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), StandardCharsets.UTF_8);
			String value = eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
			result.put(key, value);
		}
		return result;
	}
}
