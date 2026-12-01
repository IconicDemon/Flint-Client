package com.flintclient.client.control.feature;

/**
 * Chat's "Keep unsent text": what you typed and didn't send waits for the next time chat opens. Sending it clears it, and so
 * does a second Escape straight after the one that closed chat. A command keeps its "/", and comes back only when chat opens
 * the plain way (T) or as a command ("/"); chat opened with text of its own (a clicked suggestion) is left as it is. Times are
 * in milliseconds. Platform-free; render thread only.
 */
public final class ChatDrafts {
	/** How soon after the Escape that closed chat a second one discards the text. */
	public static final long SECOND_ESCAPE_MS = 500;
	/** An Escape this close before chat closed is what closed it. */
	static final long ESCAPE_CLOSE_MS = 250;
	private static final long NEVER = Long.MIN_VALUE / 2;

	private String draft = "";
	private String sent = "";
	private long escapeAt = NEVER;
	private long armedAt = NEVER;

	/** The text waiting, or "". */
	public String draft() {
		return draft;
	}

	/**
	 * Chat opened with {@code initial} in its box: what to put there instead (the draft, which is taken), or null to leave the
	 * box as it is.
	 */
	public String restore(String initial) {
		if (draft.isEmpty()) {
			return null;
		}
		if (initial.isEmpty() || initial.equals("/") && draft.startsWith("/")) {
			String text = draft;
			draft = "";
			armedAt = NEVER;
			return text;
		}
		return null;
	}

	/** Escape was pressed in chat at {@code now}. */
	public void escape(long now) {
		escapeAt = now;
	}

	/** {@code line} was sent from chat (or worked out by the calculator): it isn't kept when chat closes. */
	public void sent(String line) {
		sent = line;
		draft = "";
		armedAt = NEVER;
	}

	/** Chat closed at {@code now} with {@code text} in its box: kept, unless it is empty or what was just sent. */
	public void closed(String text, long now) {
		boolean justSent = !sent.isEmpty() && text.strip().equals(sent.strip());
		sent = "";
		String kept = text.strip();
		if (justSent || kept.isEmpty() || kept.equals("/")) {
			draft = "";
			armedAt = NEVER;
			return;
		}
		draft = text;
		armedAt = now - escapeAt <= ESCAPE_CLOSE_MS && now >= escapeAt ? now : NEVER;
		escapeAt = NEVER;
	}

	/**
	 * Escape pressed in the game at {@code now}: true when it is the second Escape, just after the one that closed chat with
	 * text kept. The text is then discarded (and the key is used up).
	 */
	public boolean secondEscape(long now) {
		if (draft.isEmpty() || armedAt == NEVER || now < armedAt || now - armedAt > SECOND_ESCAPE_MS) {
			return false;
		}
		draft = "";
		armedAt = NEVER;
		return true;
	}

	/** Forgets everything (the setting was switched off). */
	public void clear() {
		draft = "";
		sent = "";
		escapeAt = NEVER;
		armedAt = NEVER;
	}
}
