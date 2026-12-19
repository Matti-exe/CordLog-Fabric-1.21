package net.mongomatto.cordlog.log;

import java.time.LocalDateTime;

/**
 * One player position at one moment, ready to be written to a log file.
 *
 * @param world      prefix of the log file, normally the world's folder name
 * @param dimension  {@code overworld}, {@code nether}, {@code end} or {@code custom}
 * @param time       when the position was taken
 * @param playerName the player's name
 */
public record PositionSample(String world, String dimension, LocalDateTime time, String playerName, int x, int y, int z) {
}
