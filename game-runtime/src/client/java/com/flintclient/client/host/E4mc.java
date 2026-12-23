package com.flintclient.client.host;

import com.flintclient.client.FlintLog;
import java.lang.reflect.Field;
import java.util.Locale;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Host with friends over e4mc (e4mc.link, MIT, by Skye): the real e4mc mod, installed into the profile from Modrinth the first
 * time the player hosts on a Minecraft version e4mc supports. e4mc starts its own relay session whenever the world opens to
 * LAN and announces the public address in chat; that announcement is the only place the address exists, so its line is read
 * on the way into chat ({@code control.platform.E4mcChat}, or 1.8.9's own hook), handed here, and kept out of chat while
 * Flint's Host screen shows it. The session itself (state, stop) is e4mc's public static {@code E4mcClient.session}, read by
 * reflection so nothing here needs e4mc to compile or run. Platform-free: it compiles into every line, 1.8.9 included.
 */
public final class E4mc {
	/** The Host screen's credit line. */
	public static final String CREDIT = "Internet hosting by e4mc (e4mc.link) by Skye, MIT licence.";
	private static final String CLIENT = "link.e4mc.E4mcClient";
	/** What e4mc hands out: words and dots under its relay's domain, nothing else. */
	private static final Pattern DOMAIN = Pattern.compile("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+");

	private static volatile @Nullable String domain;
	private static volatile @Nullable String failure;
	private static volatile @Nullable Boolean present;

	private E4mc() {
	}

	/** Whether e4mc is loaded in this game (installed into the profile before it started). */
	public static boolean available() {
		Boolean known = present;
		if (known == null) {
			boolean found;
			try {
				Class.forName(CLIENT, false, E4mc.class.getClassLoader());
				found = true;
			} catch (ClassNotFoundException | LinkageError e) {
				found = false;
			}
			present = known = found;
			FlintLog.LOGGER.info("Flint host: e4mc {}", found ? "is loaded: hosting goes through its relay" : "isn't installed in this profile");
		}
		return known;
	}

	/** e4mc's session state (STARTING, STARTED, UNHEALTHY, STOPPING, STOPPED), or null without e4mc or before its first session. */
	public static @Nullable String state() {
		Object session = session();
		if (session == null) {
			return null;
		}
		try {
			Field f = session.getClass().getField("state");
			Object state = f.get(session);
			return state instanceof Enum<?> e ? e.name() : state == null ? null : state.toString();
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			return null;
		}
	}

	private static @Nullable Object session() {
		if (!available()) {
			return null;
		}
		try {
			return Class.forName(CLIENT, false, E4mc.class.getClassLoader()).getField("session").get(null);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			return null;
		}
	}

	/** Ends e4mc's relay session (the address stops working at once); the world stays open on the LAN until it closes too. */
	public static void stop() {
		Object session = session();
		domain = null;
		if (session == null) {
			return;
		}
		try {
			String s = state();
			if (!"STOPPED".equals(s) && !"STOPPING".equals(s)) {
				session.getClass().getMethod("stop").invoke(session);
				FlintLog.LOGGER.info("Flint host: e4mc's relay session stopped");
			}
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint host: couldn't stop e4mc's relay session", e);
		}
	}

	/** Forgets the last address and failure: a fresh LAN open is about to start a new e4mc session. */
	static void reset() {
		domain = null;
		failure = null;
	}

	/** The address e4mc's current session announced, or null. */
	static @Nullable String domain() {
		String d = domain;
		String s = state();
		return d != null && ("STARTED".equals(s) || "STARTING".equals(s)) ? d : null;
	}

	/** Why e4mc's session failed, or null. */
	static @Nullable String failure() {
		String f = failure;
		if (f != null) {
			return f;
		}
		return "UNHEALTHY".equals(state()) ? "e4mc couldn't reach its relay. Your network may block it (UDP port 25575)." : null;
	}

	/** e4mc announced its address (any thread). Only taken while e4mc's own session is running, so no server can plant one. */
	public static void domainAssigned(String announced) {
		String d = announced == null ? "" : announced.strip().toLowerCase(Locale.ROOT);
		if (d.startsWith("[") && d.endsWith("]")) {
			d = d.substring(1, d.length() - 1);
		}
		String s = state();
		if (d.length() > 253 || !DOMAIN.matcher(d).matches() || !("STARTED".equals(s) || "STARTING".equals(s))) {
			FlintLog.LOGGER.info("Flint host: an e4mc address line was ignored (state {})", s);
			return;
		}
		domain = d;
		failure = null;
		FlintLog.LOGGER.info("Flint host: e4mc gave the address {}", d);
	}

	/** e4mc reported a failure (any thread). */
	public static void problem(String reason) {
		failure = reason == null || reason.isBlank() ? "e4mc couldn't reach its relay." : reason;
		FlintLog.LOGGER.info("Flint host: e4mc reported a problem: {}", failure);
	}

	/** Whether e4mc's own chat lines stay out of chat: while Flint's Host screen shows the address instead. */
	public static boolean hideChat() {
		return HostSession.get().active();
	}
}
