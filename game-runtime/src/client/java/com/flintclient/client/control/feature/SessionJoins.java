package com.flintclient.client.control.feature;

import java.util.concurrent.TimeUnit;

/**
 * When this game last joined through Mojang's session server ({@code session/minecraft/join}) for someone other than Flint:
 * Minecraft joining a server, or another mod proving the account to its own service. The service that a join names asks
 * Mojang about it moments later ({@code hasJoined}), and Mojang answers for the account's latest join only: a join of
 * Flint's in between makes that check fail ("Failed to verify username", or a mod that can't confirm the account). So
 * Flint's own proof of the account ({@link FlintPresence}) waits {@link #QUIET_NANOS} after any other join.
 *
 * <p>Minecraft's joins go through authlib's session service, which {@code AuthlibJoinRetryMixin} wraps: it calls
 * {@link #joined} before and after each. A mod with its own HTTP client isn't seen here; {@link FlintPresence} also waits
 * {@link #QUIET_NANOS} after the account first shows (the first moments of a game, when such mods sign in). Pure Java.
 */
public final class SessionJoins {
	/** Long enough for the other join's check: a join that Mojang keeps refusing is tried for up to 16 s (JoinRetry). */
	public static final long QUIET_NANOS = TimeUnit.SECONDS.toNanos(30);

	private static volatile long last;
	private static volatile boolean seen;

	private SessionJoins() {
	}

	/** Another join is starting or just ended (any thread). */
	public static void joined() {
		joined(System.nanoTime());
	}

	static void joined(long now) {
		last = now;
		seen = true;
	}

	/** Whether no other join happened in the last {@link #QUIET_NANOS} ({@code now} from {@link System#nanoTime}). */
	public static boolean quiet(long now) {
		return !seen || now - last >= QUIET_NANOS;
	}

	/** Tests: as if no join had happened. */
	static void forget() {
		seen = false;
	}
}
