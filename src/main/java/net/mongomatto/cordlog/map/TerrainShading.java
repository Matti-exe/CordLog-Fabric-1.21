package net.mongomatto.cordlog.map;

/**
 * Turns plain block colors into a shaded map image: slopes facing north-west get lighter, the
 * other side darker, and deep water gets darker, similar to Minecraft's own maps.
 */
public final class TerrainShading {
	private TerrainShading() {
	}

	/**
	 * @param rgb        block color per pixel (alpha ignored)
	 * @param heights    surface height per pixel, {@link TileData#NO_HEIGHT} = nothing there
	 * @param waterDepth how many water blocks deep the column is (0 = land)
	 */
	public static TileData shade(int[] rgb, short[] heights, int[] waterDepth) {
		int size = TileData.SIZE;
		int[] argb = new int[size * size];
		for (int z = 0; z < size; z++) {
			for (int x = 0; x < size; x++) {
				int i = z * size + x;
				short h = heights[i];
				if (h == TileData.NO_HEIGHT) {
					continue;
				}
				double factor;
				if (waterDepth[i] > 0) {
					factor = clamp(1.08 - waterDepth[i] * 0.035, 0.62, 1.08);
				} else {
					int north = z > 0 ? heights[i - size] : h;
					int west = x > 0 ? heights[i - 1] : h;
					if (north == TileData.NO_HEIGHT) {
						north = h;
					}
					if (west == TileData.NO_HEIGHT) {
						west = h;
					}
					int slope = (h - north) + (h - west);
					factor = clamp(1.0 + slope * 0.06, 0.7, 1.22);
				}
				argb[i] = 0xFF000000 | scale(rgb[i], factor);
			}
		}
		return new TileData(argb, heights);
	}

	private static int scale(int rgb, double factor) {
		int r = (int) Math.min(255, ((rgb >> 16) & 0xFF) * factor);
		int g = (int) Math.min(255, ((rgb >> 8) & 0xFF) * factor);
		int b = (int) Math.min(255, (rgb & 0xFF) * factor);
		return r << 16 | g << 8 | b;
	}

	private static double clamp(double value, double min, double max) {
		return Math.max(min, Math.min(max, value));
	}
}
