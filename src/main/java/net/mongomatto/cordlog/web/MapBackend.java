package net.mongomatto.cordlog.web;

import java.io.IOException;
import java.time.LocalDate;

/**
 * Everything the web map needs from the server. The plugin implements it with the real worlds;
 * tests use a fake one.
 */
public interface MapBackend {
	/** JSON: server info, worlds and the days that have logs. */
	String infoJson() throws IOException;

	/** JSON: the logged positions of every player in one world, or {@code null} if the world is unknown. */
	String tracksJson(String world, LocalDate from, LocalDate to) throws IOException;

	/** JSON: players online right now. */
	String liveJson();

	/** PNG of a map tile, or {@code null} if nothing is rendered there (yet). */
	byte[] tilePng(String world, int zoom, int x, int z) throws IOException;

	/** Terrain heights of a map tile (256 x 256 little-endian shorts), or {@code null}. */
	byte[] tileHeights(String world, int zoom, int x, int z) throws IOException;
}
