package net.mongomatto.cordlog;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Shared constants for Cord Log.
 * <p>
 * Cord Log is a client-side mod: all of the actual setup happens in {@link CordLogClient}.
 */
public final class CordLog {
	public static final String MOD_ID = "cord-log";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private CordLog() {
	}
}
