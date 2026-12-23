package com.flintclient.client.host;

import com.flintclient.client.FlintLog;
import com.flintclient.client.module.account.LauncherLink;
import com.flintclient.client.module.social.InstantSwap;
import com.flintclient.client.platform.HostScreen;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.platform.World;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * World invites reaching this game, and the joins the Flint app hands it (invite-message.md; the launcher's {@code invite.rs}).
 *
 * <p>One daemon thread asks the app {@code inviteWait} (a long poll, at most 25 s) for as long as the game runs with the game
 * link: its answer carries a join (Join pressed on an invite in the app, or on this game's own toast) and the invites and
 * closed notes friends sent since the last answer. Invites become a toast on the HUD ({@link InviteCard}); a closed note turns
 * the toast for that world into "This world is closed".
 *
 * <p>A join is taken on the render thread ({@link #tick}): out of a world Minecraft connects at once (its own connection
 * screen, errors and timeouts); in a world (or on a server) the player is asked first ({@link #confirmScreen}), and Join there
 * leaves the world as the pause menu's Save and Quit does, then connects. Nothing here touches Minecraft: platform-free, so it
 * runs on every line, 1.8.9 included. Fault-isolated: a failure stops the invites for the session, never the game.
 */
public final class InviteInbox {
	/** An invite a friend sent: who (Flint's id, 32 hex digits, and name), the message it came in, and the world. */
	public record Invite(String from, String fromName, long messageId, String id, String world, String address, String mc, long expires,
		boolean friendsOnly) {
		/** Whether it is still open at {@code nowMillis} (its own expiry; a closed note is told apart). */
		public boolean open(long nowMillis) {
			return expires * 1000L > nowMillis;
		}

		/** The key a closed note names it by. */
		public String key() {
			return InviteInbox.key(from, id);
		}
	}

	/**
	 * A join for this game: Minecraft's address and what to call it. {@code partner}: a partnered server from Discover (its
	 * Play), not a friend's invite; only the log line differs.
	 */
	public record Join(String address, String world, String mc, String fromName, boolean partner) {
		public Join(String address, String world, String mc, String fromName) {
			this(address, world, mc, fromName, false);
		}

		/** The server list's name for it ("Skyblock (Alex)"). */
		public String serverName() {
			return fromName.isEmpty() ? world : world + " (" + fromName + ")";
		}
	}

	/** How long one ask may wait for news (the app answers within 25 s). */
	static final int WAIT_MILLIS = 25_000;
	/** An ask answered sooner than this with nothing waits this long before the next (the app had no free wait for it). */
	static final long QUICK_MILLIS = 1_000;
	static final long PAUSE_MILLIS = 2_000;
	/** After a failure the next ask waits 2 s, doubling to at most a minute. */
	static final long MAX_BACKOFF_MILLIS = 60_000;
	/** A leave that hasn't finished in this long gives up its join. */
	static final long LEAVE_MILLIS = 30_000;

	private static final ConcurrentLinkedQueue<Invite> ARRIVED = new ConcurrentLinkedQueue<>();
	private static final ConcurrentLinkedQueue<String> CLOSED = new ConcurrentLinkedQueue<>();
	private static final AtomicReference<@Nullable Join> JOIN = new AtomicReference<>();
	/** Join once the world has been left (render thread). */
	private static @Nullable Join afterLeave;
	private static long leftAt;
	private static boolean started;
	private static boolean failed;
	/** How the in-world question is shown (the confirm screen); set by the platform side, null in tests. */
	private static volatile @Nullable Consumer<Join> confirmScreen;

	private InviteInbox() {
	}

	/** Sets what asks the player before leaving a world for a join (the control layer's confirm screen). */
	public static void setConfirmScreen(@Nullable Consumer<Join> show) {
		confirmScreen = show;
	}

	static String key(String from, String id) {
		return from.replace("-", "").toLowerCase(Locale.ROOT) + "/" + id;
	}

	/** Every client tick (render thread): starts the listener once, hands news to the toast, takes a join. */
	public static void tick() {
		if (failed) {
			return;
		}
		try {
			if (!started) {
				started = true;
				start();
			}
			for (Invite invite; (invite = ARRIVED.poll()) != null;) {
				InviteCard.offer(invite);
			}
			for (String key; (key = CLOSED.poll()) != null;) {
				InviteCard.closed(key);
			}
			Join join = JOIN.getAndSet(null);
			if (join != null) {
				take(join);
			}
			Join pending = afterLeave;
			if (pending != null) {
				if (!inWorld()) {
					afterLeave = null;
					connect(pending);
				} else if (System.currentTimeMillis() - leftAt > LEAVE_MILLIS) {
					afterLeave = null;
					FlintLog.LOGGER.warn("Flint invites: the world didn't close in time; the join was dropped");
				}
			}
		} catch (RuntimeException | LinkageError e) {
			failed = true;
			FlintLog.LOGGER.warn("Flint invites: off for this session", e);
		}
	}

	private static boolean inWorld() {
		return World.dimension() != null;
	}

	/** A join from the app: at once out of a world, else after the player says so. */
	static void take(Join join) {
		HostSession host = HostSession.get();
		String own = host.address();
		if (host.active() && own != null && own.equalsIgnoreCase(join.address())) {
			FlintLog.LOGGER.info("Flint invites: a join for this game's own world was ignored");
			return;
		}
		if (!inWorld()) {
			connect(join);
			return;
		}
		Consumer<Join> ask = confirmScreen;
		if (ask != null) {
			ask.accept(join);
		} else {
			FlintLog.LOGGER.warn("Flint invites: no way to ask before leaving the world; the join was dropped");
		}
	}

	/**
	 * The player said Join in a world: leave it as Save and Quit does, then connect once it has closed. False when it can't
	 * be left here (nothing changed).
	 */
	public static boolean leaveAndJoin(Join join) {
		if (!inWorld()) {
			connect(join);
			return true;
		}
		if (!InstantSwap.leaveWorld()) {
			FlintLog.LOGGER.warn("Flint invites: this line can't leave its world for a join");
			return false;
		}
		afterLeave = join;
		leftAt = System.currentTimeMillis();
		return true;
	}

	private static void connect(Join join) {
		Object parent = HostScreen.current();
		if (parent == null) {
			// Between screens: try again next tick.
			afterLeave = join;
			leftAt = System.currentTimeMillis();
			return;
		}
		if (join.partner()) {
			FlintLog.LOGGER.info("Flint Discover: joining a partner server on Minecraft {}", join.mc());
		} else {
			FlintLog.LOGGER.info("Flint invites: joining a friend's world on Minecraft {}", join.mc());
		}
		MenuHost.joinServer(parent, join.serverName(), join.address());
	}

	// ---------- the listener ----------

	private static void start() {
		if (confirmScreen == null) {
			confirmScreen = join -> MenuHost.show(new com.flintclient.client.control.rshift.InviteConfirmScreen(join));
		}
		if (LauncherLink.get() == null) {
			return;
		}
		Thread t = new Thread(InviteInbox::listen, "Flint invites");
		t.setDaemon(true);
		t.start();
	}

	private static void listen() {
		long seq = -1;
		long backoff = 0;
		while (true) {
			LauncherLink link = LauncherLink.get();
			if (link == null) {
				return;
			}
			JsonObject fields = new JsonObject();
			fields.addProperty("waitMs", WAIT_MILLIS);
			if (seq >= 0) {
				fields.addProperty("since", seq);
			}
			long asked = System.currentTimeMillis();
			boolean news = false;
			try {
				JsonObject reply = link.request("inviteWait", fields, WAIT_MILLIS + 5_000, 64 * 1024);
				backoff = 0;
				Answer answer = read(reply);
				if (answer.seq() >= 0) {
					seq = answer.seq();
				}
				if (answer.join() != null) {
					JOIN.set(answer.join());
					news = true;
				}
				for (Invite invite : answer.invites()) {
					ARRIVED.add(invite);
					news = true;
				}
				for (String key : answer.closed()) {
					CLOSED.add(key);
					news = true;
				}
			} catch (LauncherLink.LinkException | RuntimeException e) {
				backoff = backoff == 0 ? PAUSE_MILLIS : Math.min(MAX_BACKOFF_MILLIS, backoff * 2);
				FlintLog.LOGGER.debug("Flint invites: ask failed ({}), next in {} ms", e.getMessage(), backoff);
			}
			long pause = backoff > 0 ? backoff : !news && System.currentTimeMillis() - asked < QUICK_MILLIS ? PAUSE_MILLIS : 0;
			if (pause > 0) {
				try {
					Thread.sleep(pause);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					return;
				}
			}
		}
	}

	/** One {@code inviteWait} answer, read. */
	record Answer(@Nullable Join join, java.util.List<Invite> invites, java.util.List<String> closed, long seq) {
	}

	/** Reads an {@code inviteWait} answer; anything malformed is left out (never thrown). */
	static Answer read(JsonObject reply) {
		Join join = null;
		JsonElement j = reply.get("join");
		if (j != null && j.isJsonObject()) {
			JsonObject o = j.getAsJsonObject();
			String address = text(o, "address");
			if (address != null && !address.isBlank()) {
				join = new Join(address, orEmpty(text(o, "world")), orEmpty(text(o, "mc")), orEmpty(text(o, "fromName")));
			}
		}
		java.util.List<Invite> invites = new java.util.ArrayList<>();
		java.util.List<String> closed = new java.util.ArrayList<>();
		JsonElement list = reply.get("invites");
		if (list != null && list.isJsonArray()) {
			for (JsonElement e : list.getAsJsonArray()) {
				if (!e.isJsonObject()) {
					continue;
				}
				JsonObject o = e.getAsJsonObject();
				String kind = text(o, "kind");
				String from = text(o, "from");
				String id = text(o, "id");
				if (from == null || id == null) {
					continue;
				}
				if ("closed".equals(kind)) {
					closed.add(key(from, id));
				} else if ("invite".equals(kind)) {
					String address = text(o, "address");
					String mc = text(o, "mc");
					if (address == null || mc == null) {
						continue;
					}
					invites.add(new Invite(from, orEmpty(text(o, "fromName")), number(o, "messageId"), id, orEmpty(text(o, "world")), address, mc,
						number(o, "expires"), o.has("friendsOnly") && o.get("friendsOnly").isJsonPrimitive() && o.get("friendsOnly").getAsBoolean()));
				}
			}
		}
		long seq = reply.has("seq") && reply.get("seq").isJsonPrimitive() ? number(reply, "seq") : -1;
		return new Answer(join, invites, closed, seq);
	}

	// ---------- answering a toast's Join ----------

	/** What the app said to Join on a toast. */
	public enum Outcome {
		/** This game takes the join (it comes back as a join here). */
		HERE,
		/** Flint starts Minecraft {@code mc} to join. */
		STARTING,
		CLOSED,
		GONE,
		BLOCKED,
		NO_PROFILE,
		SIGNED_OUT,
		NO_LINK,
		FAILED
	}

	/** Asks the app to join {@code invite} (as its own card's Join does), off the render thread; {@code done} on that thread. */
	public static void answer(Invite invite, Consumer<Outcome> done) {
		Thread t = new Thread(() -> done.accept(ask(invite)), "Flint invite join");
		t.setDaemon(true);
		t.start();
	}

	private static Outcome ask(Invite invite) {
		LauncherLink link = LauncherLink.get();
		if (link == null) {
			return Outcome.NO_LINK;
		}
		JsonObject fields = new JsonObject();
		fields.addProperty("from", invite.from());
		fields.addProperty("messageId", invite.messageId());
		try {
			JsonObject reply = link.request("inviteJoin", fields, 20_000, 16 * 1024);
			return "launch".equals(text(reply, "via")) ? Outcome.STARTING : Outcome.HERE;
		} catch (LauncherLink.LinkException e) {
			return e.unreachable() ? Outcome.NO_LINK : outcome(e.getMessage());
		} catch (RuntimeException e) {
			return Outcome.FAILED;
		}
	}

	/** The app's refusal code as an outcome. */
	static Outcome outcome(@Nullable String code) {
		if (code == null) {
			return Outcome.FAILED;
		}
		return switch (code) {
			case "closed" -> Outcome.CLOSED;
			case "not_found" -> Outcome.GONE;
			case "private", "invalid" -> Outcome.BLOCKED;
			case "no_profile" -> Outcome.NO_PROFILE;
			case "signed_out", "account" -> Outcome.SIGNED_OUT;
			default -> Outcome.FAILED;
		};
	}

	private static @Nullable String text(JsonObject o, String key) {
		JsonElement e = o.get(key);
		return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
	}

	private static String orEmpty(@Nullable String s) {
		return s == null ? "" : s;
	}

	private static long number(JsonObject o, String key) {
		JsonElement e = o.get(key);
		try {
			return e != null && e.isJsonPrimitive() ? e.getAsLong() : 0;
		} catch (NumberFormatException ex) {
			return 0;
		}
	}
}
