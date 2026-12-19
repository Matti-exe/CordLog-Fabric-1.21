package net.mongomatto.cordlog.map;

import net.mongomatto.cordlog.log.LogFormat;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.Optional;

/**
 * Keeps rendered tiles on disk: {@code <root>/<world>/<zoom>/<x>_<z>.png} for the colors and
 * {@code .bin} next to it for the heights (256 x 256 little-endian shorts).
 * <p>
 * Zoom 0 tiles are rendered from the world. Higher zoom levels are built from the four tiles below
 * them and cached; saving a zoom 0 tile deletes the cached tiles above it so they get rebuilt.
 * A zero-byte {@code .png} marks a zoomed-out tile with nothing rendered in it yet.
 */
public final class TileStore {
	public static final int MAX_ZOOM = 6;
	private static final int HEIGHT_BYTES = TileData.SIZE * TileData.SIZE * 2;

	private final Path root;

	public TileStore(Path root) {
		this.root = root;
	}

	public Path root() {
		return root;
	}

	private Path base(String world, int zoom, int x, int z) {
		return root.resolve(LogFormat.sanitize(world)).resolve(String.valueOf(zoom)).resolve(x + "_" + z);
	}

	private Path colorFile(String world, int zoom, int x, int z) {
		Path base = base(world, zoom, x, z);
		return base.resolveSibling(base.getFileName() + ".png");
	}

	private Path heightFile(String world, int zoom, int x, int z) {
		Path base = base(world, zoom, x, z);
		return base.resolveSibling(base.getFileName() + ".bin");
	}

	/** When the zoom 0 tile was last rendered, if it ever was. */
	public Optional<FileTime> renderedAt(String world, int x, int z) {
		try {
			Path file = colorFile(world, 0, x, z);
			return Files.exists(file) ? Optional.of(Files.getLastModifiedTime(file)) : Optional.empty();
		} catch (IOException e) {
			return Optional.empty();
		}
	}

	/** Stores a freshly rendered zoom 0 tile and drops the zoomed-out tiles built from the old one. */
	public synchronized void saveBase(String world, int x, int z, TileData tile) throws IOException {
		write(world, 0, x, z, tile);
		int px = x;
		int pz = z;
		for (int zoom = 1; zoom <= MAX_ZOOM; zoom++) {
			px = Math.floorDiv(px, 2);
			pz = Math.floorDiv(pz, 2);
			Files.deleteIfExists(colorFile(world, zoom, px, pz));
			Files.deleteIfExists(heightFile(world, zoom, px, pz));
		}
	}

	/** The PNG of a tile, or {@code null} if nothing has been rendered there yet. */
	public synchronized byte[] colorPng(String world, int zoom, int x, int z) throws IOException {
		if (!ensureComposite(world, zoom, x, z)) {
			return null;
		}
		return Files.readAllBytes(colorFile(world, zoom, x, z));
	}

	/** The heights of a tile, or {@code null} if nothing has been rendered there yet. */
	public synchronized byte[] heightBytes(String world, int zoom, int x, int z) throws IOException {
		if (!ensureComposite(world, zoom, x, z)) {
			return null;
		}
		return Files.readAllBytes(heightFile(world, zoom, x, z));
	}

	/** Loads a tile, building zoomed-out ones as needed. {@code null} if nothing is rendered there. */
	public synchronized TileData load(String world, int zoom, int x, int z) throws IOException {
		if (!ensureComposite(world, zoom, x, z)) {
			return null;
		}
		return read(world, zoom, x, z);
	}

	/**
	 * Makes sure the files of a tile exist. Returns {@code false} if the tile has no content.
	 */
	private synchronized boolean ensureComposite(String world, int zoom, int x, int z) throws IOException {
		if (zoom < 0 || zoom > MAX_ZOOM) {
			return false;
		}
		Path color = colorFile(world, zoom, x, z);
		if (Files.exists(color)) {
			return Files.size(color) > 0 && Files.exists(heightFile(world, zoom, x, z));
		}
		if (zoom == 0) {
			return false;
		}
		TileData[] children = new TileData[4];
		boolean any = false;
		for (int i = 0; i < 4; i++) {
			int cx = x * 2 + i % 2;
			int cz = z * 2 + i / 2;
			if (ensureComposite(world, zoom - 1, cx, cz)) {
				children[i] = read(world, zoom - 1, cx, cz);
				any = true;
			}
		}
		if (!any) {
			Files.createDirectories(color.getParent());
			Files.write(color, new byte[0]);
			return false;
		}
		write(world, zoom, x, z, TileData.downsample(children));
		return true;
	}

	private TileData read(String world, int zoom, int x, int z) throws IOException {
		BufferedImage image = ImageIO.read(new ByteArrayInputStream(Files.readAllBytes(colorFile(world, zoom, x, z))));
		if (image == null || image.getWidth() != TileData.SIZE || image.getHeight() != TileData.SIZE) {
			throw new IOException("Broken tile image " + colorFile(world, zoom, x, z));
		}
		int[] argb = image.getRGB(0, 0, TileData.SIZE, TileData.SIZE, null, 0, TileData.SIZE);
		byte[] raw = Files.readAllBytes(heightFile(world, zoom, x, z));
		if (raw.length != HEIGHT_BYTES) {
			throw new IOException("Broken height file " + heightFile(world, zoom, x, z));
		}
		short[] heights = new short[TileData.SIZE * TileData.SIZE];
		ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(heights);
		return new TileData(argb, heights);
	}

	private void write(String world, int zoom, int x, int z, TileData tile) throws IOException {
		Path color = colorFile(world, zoom, x, z);
		Files.createDirectories(color.getParent());
		writeAtomically(heightFile(world, zoom, x, z), encodeHeights(tile.heights()));
		writeAtomically(color, encodePng(tile.argb()));
	}

	public static byte[] encodePng(int[] argb) {
		BufferedImage image = new BufferedImage(TileData.SIZE, TileData.SIZE, BufferedImage.TYPE_INT_ARGB);
		image.setRGB(0, 0, TileData.SIZE, TileData.SIZE, argb, 0, TileData.SIZE);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try {
			ImageIO.write(image, "png", out);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return out.toByteArray();
	}

	public static byte[] encodeHeights(short[] heights) {
		ByteBuffer buffer = ByteBuffer.allocate(HEIGHT_BYTES).order(ByteOrder.LITTLE_ENDIAN);
		buffer.asShortBuffer().put(heights);
		return buffer.array();
	}

	private static void writeAtomically(Path file, byte[] data) throws IOException {
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		Files.write(tmp, data);
		try {
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException e) {
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
		}
	}
}
