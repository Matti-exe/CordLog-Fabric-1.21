package net.mongomatto.cordlog.map;

import java.util.Arrays;

/**
 * One 256 x 256 map tile: a color per pixel and the terrain height under it.
 * At zoom 0 one pixel is one block; at zoom {@code s} one pixel covers {@code 2^s} blocks.
 *
 * @param argb    colors, row by row ({@code index = z * SIZE + x}); alpha 0 means "nothing rendered here"
 * @param heights surface Y per pixel, {@link #NO_HEIGHT} where nothing is rendered
 */
public record TileData(int[] argb, short[] heights) {
	public static final int SIZE = 256;
	public static final short NO_HEIGHT = Short.MIN_VALUE;

	public static TileData empty() {
		short[] heights = new short[SIZE * SIZE];
		Arrays.fill(heights, NO_HEIGHT);
		return new TileData(new int[SIZE * SIZE], heights);
	}

	public boolean isEmpty() {
		for (int color : argb) {
			if (color >>> 24 != 0) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Builds a tile of the next zoom level out of four tiles ({@code null} = missing):
	 * {@code [0]} north-west, {@code [1]} north-east, {@code [2]} south-west, {@code [3]} south-east.
	 * Colors are averaged, heights take the highest point so hills stay visible.
	 */
	public static TileData downsample(TileData[] children) {
		TileData out = empty();
		int half = SIZE / 2;
		for (int quadrant = 0; quadrant < 4; quadrant++) {
			TileData child = children[quadrant];
			if (child == null) {
				continue;
			}
			int offsetX = (quadrant % 2) * half;
			int offsetZ = (quadrant / 2) * half;
			for (int z = 0; z < half; z++) {
				for (int x = 0; x < half; x++) {
					int r = 0, g = 0, b = 0, count = 0;
					short height = NO_HEIGHT;
					for (int dz = 0; dz < 2; dz++) {
						for (int dx = 0; dx < 2; dx++) {
							int index = (z * 2 + dz) * SIZE + (x * 2 + dx);
							int color = child.argb[index];
							if (color >>> 24 != 0) {
								r += (color >> 16) & 0xFF;
								g += (color >> 8) & 0xFF;
								b += color & 0xFF;
								count++;
							}
							height = (short) Math.max(height, child.heights[index]);
						}
					}
					int target = (offsetZ + z) * SIZE + offsetX + x;
					if (count > 0) {
						out.argb[target] = 0xFF000000 | (r / count) << 16 | (g / count) << 8 | (b / count);
					}
					out.heights[target] = height;
				}
			}
		}
		return out;
	}
}
