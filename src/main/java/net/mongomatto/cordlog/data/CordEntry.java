package net.mongomatto.cordlog.data;

/**
 * One logged position. Plain fields so Gson can (de)serialize it directly.
 */
public final class CordEntry {
	public static final String TYPE_MANUAL = "manual";
	public static final String TYPE_DEATH = "death";

	public int id;
	public String name;
	/** Dimension id, e.g. {@code minecraft:overworld}. */
	public String dimension;
	public int x;
	public int y;
	public int z;
	/** Creation time in epoch milliseconds. */
	public long timestamp;
	/** {@link #TYPE_MANUAL} or {@link #TYPE_DEATH}. */
	public String type;

	public CordEntry() {
	}

	public CordEntry(String name, String dimension, int x, int y, int z, String type) {
		this.name = name;
		this.dimension = dimension;
		this.x = x;
		this.y = y;
		this.z = z;
		this.type = type;
		this.timestamp = System.currentTimeMillis();
	}

	public boolean isDeath() {
		return TYPE_DEATH.equals(type);
	}

	public boolean samePlace(String dimension, int x, int y, int z) {
		return this.x == x && this.y == y && this.z == z && this.dimension != null && this.dimension.equals(dimension);
	}
}
