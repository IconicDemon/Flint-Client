package com.flintclient.client.control.feature;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chat's message timestamps as text: the time in one of the Timestamp brackets choices ({@code [14:05]}, {@code (14:05)} or
 * a bare {@code 14:05}), and finding one again at the start of a line (copying a message, telling a whisper). Platform-free,
 * the same on every line.
 */
public final class ChatStamps {
	/** Timestamp brackets: square (the default), round, none. */
	public static final int SQUARE = 0;
	public static final int ROUND = 1;
	public static final int NONE = 2;

	private static final String TIME = "[0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?(?: [AP]M)?";
	private static final Pattern[] LEADING = {
		Pattern.compile("^\\[" + TIME + "\\] "),
		Pattern.compile("^\\(" + TIME + "\\) "),
		Pattern.compile("^" + TIME + " ")
	};
	/** Any of the three at the start of a line. */
	private static final Pattern ANY = Pattern.compile("^(?:\\[" + TIME + "\\]|\\(" + TIME + "\\)|" + TIME + ") ", Pattern.CASE_INSENSITIVE);

	private ChatStamps() {
	}

	/** {@code time} ("14:05") in the brackets chosen ({@link #SQUARE} for an unknown choice). */
	public static String wrap(String time, int brackets) {
		return switch (brackets) {
			case ROUND -> "(" + time + ")";
			case NONE -> time;
			default -> "[" + time + "]";
		};
	}

	/** {@code line} without the timestamp (and its space) Flint put first in the brackets chosen; as it is when it has none. */
	public static String strip(String line, int brackets) {
		Pattern p = LEADING[brackets >= 0 && brackets < LEADING.length ? brackets : SQUARE];
		return p.matcher(line).replaceFirst("");
	}

	/** Session markers: the line put in chat on joining a world or a server, at {@code time} ("14:05"). */
	public static String sessionLine(String time) {
		return "----- Session started at " + time + " -----";
	}

	/** Where a line's own text starts after a leading timestamp of any style: 0 when it has none. */
	public static int after(String line) {
		Matcher m = ANY.matcher(line);
		return m.find() ? m.end() : 0;
	}
}
