package net.mongomatto.cordlog.map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TileStoreTest {
	@TempDir
	Path root;

	private static TileData solid(int rgb, int height) {
		int[] argb = new int[TileData.SIZE * TileData.SIZE];
		short[] heights = new short[TileData.SIZE * TileData.SIZE];
		Arrays.fill(argb, 0xFF000000 | rgb);
		Arrays.fill(heights, (short) height);
		return new TileData(argb, heights);
	}

	@Test
	void savedTilesReadBack() throws IOException {
		TileStore store = new TileStore(root);
		assertNull(store.colorPng("world", 0, 3, -2));
		assertTrue(store.renderedAt("world", 3, -2).isEmpty());
		store.saveBase("world", 3, -2, solid(0x336699, 70));
		assertNotNull(store.colorPng("world", 0, 3, -2));
		assertTrue(store.renderedAt("world", 3, -2).isPresent());
		TileData loaded = store.load("world", 0, 3, -2);
		assertEquals(0xFF336699, loaded.argb()[123]);
		assertEquals(70, loaded.heights()[456]);
		byte[] heights = store.heightBytes("world", 0, 3, -2);
		assertEquals(TileData.SIZE * TileData.SIZE * 2, heights.length);
		assertEquals(70, ByteBuffer.wrap(heights).order(ByteOrder.LITTLE_ENDIAN).getShort(0));
	}

	@Test
	void zoomedOutTilesAreBuiltFromTheTilesBelow() throws IOException {
		TileStore store = new TileStore(root);
		// Tiles (-2, -2) and (-1, -1) both fall into zoom 1 tile (-1, -1).
		store.saveBase("world", -2, -2, solid(0xFF0000, 60));
		store.saveBase("world", -1, -1, solid(0x0000FF, 90));
		TileData parent = store.load("world", 1, -1, -1);
		assertNotNull(parent);
		int half = TileData.SIZE / 2;
		assertEquals(0xFFFF0000, parent.argb()[0]); // north-west quarter
		assertEquals(0xFF0000FF, parent.argb()[half * TileData.SIZE + half]); // south-east quarter
		assertEquals(0, parent.argb()[half]); // north-east quarter is empty
		assertEquals(TileData.NO_HEIGHT, parent.heights()[half]);
		assertEquals(90, parent.heights()[(TileData.SIZE - 1) * TileData.SIZE + TileData.SIZE - 1]);
		// Further out the tile still exists and empty areas stay empty.
		assertNotNull(store.colorPng("world", TileStore.MAX_ZOOM, -1, -1));
		assertNull(store.colorPng("world", 1, 5, 5));
	}

	@Test
	void savingATileRebuildsTheZoomedOutTiles() throws IOException {
		TileStore store = new TileStore(root);
		assertNull(store.colorPng("world", 2, 0, 0)); // remembered as empty
		store.saveBase("world", 1, 1, solid(0x00FF00, 64));
		assertNotNull(store.colorPng("world", 2, 0, 0));
		store.saveBase("world", 1, 1, solid(0xFFFFFF, 64));
		TileData parent = store.load("world", 1, 0, 0);
		assertEquals(0xFFFFFFFF, parent.argb()[(TileData.SIZE - 1) * TileData.SIZE + TileData.SIZE - 1]);
	}

	@Test
	void downsampleAveragesColorsAndKeepsTheHighestPoint() {
		TileData child = TileData.empty();
		child.argb()[0] = 0xFF000000;
		child.argb()[1] = 0xFF646464;
		child.heights()[0] = 10;
		child.heights()[TileData.SIZE + 1] = 99;
		TileData out = TileData.downsample(new TileData[] {child, null, null, null});
		assertEquals(0xFF323232, out.argb()[0]);
		assertEquals(99, out.heights()[0]);
		assertTrue(TileData.empty().isEmpty());
	}

	@Test
	void shadingLightensSlopesFacingNorthWestAndDarkensDeepWater() {
		int size = TileData.SIZE;
		int[] rgb = new int[size * size];
		short[] heights = new short[size * size];
		int[] depth = new int[size * size];
		Arrays.fill(rgb, 0x808080);
		Arrays.fill(heights, (short) 64);
		heights[size + 1] = 70; // a bump
		depth[5 * size + 5] = 20;
		TileData shaded = TerrainShading.shade(rgb, heights, depth);
		int flat = shaded.argb()[3 * size + 3] & 0xFF;
		int bump = shaded.argb()[size + 1] & 0xFF;
		int deep = shaded.argb()[5 * size + 5] & 0xFF;
		assertTrue(bump > flat, "the top of a bump is lit");
		assertTrue(deep < flat, "deep water is darker");
		assertArrayEquals(heights, shaded.heights());
	}
}
