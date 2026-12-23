package com.flintclient.client.module.social;

import com.flintclient.client.module.social.FriendsClient.Notice;
import java.util.function.Predicate;

/**
 * The one place a Friends notice is let through to the screen, on every line (the toasts' {@code Mc263FriendNotices}, 1.8.9's
 * {@code FriendNotices189}): a message only with Message notifications on (off by default), a friend request, an accepted
 * request or a friend coming online only with Friend request notifications on, and then only if {@link #gate} lets it. A
 * Streamer Mode (or anything else that must keep notices off the screen) sets {@link #gate}; nothing here knows about it.
 * Platform-free.
 */
public final class SocialNotices {
	/** Whether a notice the settings allow may show now; true unless something holds notices back. */
	private static volatile Predicate<Notice> gate = notice -> true;

	private SocialNotices() {
	}

	/** Sets what holds notices back (null: nothing). */
	public static void setGate(@org.jspecify.annotations.Nullable Predicate<Notice> value) {
		gate = value == null ? notice -> true : value;
	}

	/** Whether the settings want {@code kind}: messages (a friend's or a group's) with {@code messages} on, the rest with {@code friends} on. */
	public static boolean wanted(Notice.Kind kind, boolean friends, boolean messages) {
		return kind == Notice.Kind.MESSAGE || kind == Notice.Kind.GROUP_MESSAGE ? messages : friends;
	}

	/** Whether Flint needs to ask the app about Friends while playing: either switch on. */
	public static boolean anyOn(boolean friends, boolean messages) {
		return friends || messages;
	}

	/**
	 * Until when the menu key answers a friend request (milliseconds, {@code System.currentTimeMillis}): while a request's toast
	 * is on screen ("Press Right Shift to answer") the key opens Friends on its Requests, not the HUD page. 0: it doesn't.
	 */
	private static volatile long answerUntil;

	/** A friend request's toast shows for {@code millis} from now: the menu key answers it meanwhile. */
	public static void requestShown(long millis) {
		answerUntil = System.currentTimeMillis() + Math.max(0, millis);
	}

	/** The friend request's card left the screen (its time up, or cleared away): the menu key no longer answers it. */
	public static void requestGone() {
		answerUntil = 0;
	}

	/** Whether the menu key, pressed now, opens Friends on its Requests (a request's toast is up); the answer is taken once. */
	public static boolean takeAnswer() {
		boolean due = System.currentTimeMillis() < answerUntil;
		answerUntil = 0;
		return due;
	}

	/** Whether {@code notice} shows: the settings want it and nothing holds it back. */
	public static boolean shows(Notice notice, boolean friends, boolean messages) {
		if (!wanted(notice.kind(), friends, messages)) {
			return false;
		}
		try {
			return gate.test(notice);
		} catch (RuntimeException e) {
			// A gate that fails keeps the notice off the screen (a stream never shows what it meant to hide).
			return false;
		}
	}
}
