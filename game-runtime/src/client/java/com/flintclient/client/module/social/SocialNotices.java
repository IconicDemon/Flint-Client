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

	/** Whether the settings want {@code kind}: messages with {@code messages} on, the rest with {@code friends} on. */
	public static boolean wanted(Notice.Kind kind, boolean friends, boolean messages) {
		return kind == Notice.Kind.MESSAGE ? messages : friends;
	}

	/** Whether Flint needs to ask the app about Friends while playing: either switch on. */
	public static boolean anyOn(boolean friends, boolean messages) {
		return friends || messages;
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
