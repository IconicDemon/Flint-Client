package com.flintclient.client.control.rshift;

import org.jspecify.annotations.Nullable;

/**
 * What the in-game chat's rows are made from, as a handful of numbers ({@link FriendsChat}). The chat steps every frame;
 * while these are unchanged its merged message list and change key aren't made again (they were a few hundred short-lived
 * objects a frame with a long chat open). Flint's chat is compared by identity: every sync that changes it is a new one.
 */
final class ChatInputs {
	private @Nullable Object chat;
	private long @Nullable [] last;

	/** Whether anything changed since the last call (true the first time and after {@link #reset}). */
	boolean changed(@Nullable Object chat, long... numbers) {
		if (last != null && chat == this.chat && java.util.Arrays.equals(numbers, last)) {
			return false;
		}
		this.chat = chat;
		last = numbers.clone();
		return true;
	}

	void reset() {
		chat = null;
		last = null;
	}
}
