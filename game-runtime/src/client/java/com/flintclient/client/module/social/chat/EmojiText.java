package com.flintclient.client.module.social.chat;

import java.util.ArrayList;
import java.util.List;

/**
 * Chat text with emoji: split into plain text and emoji runs ({@link #runs}: each emoji its Noto atlas cell), with anything
 * not in the atlas left as text (the font draws it as it can). Also the composer's helpers: {@code :shortcode:} to emoji, the
 * "only emoji" check that draws 1-3 emoji big, and the 1000-character limit counted in code points (as the server counts).
 * Platform-free.
 */
public final class EmojiText {
	/** The server's limit: 1-1000 characters, counted in Unicode code points. */
	public static final int MAX_POINTS = 1000;
	private static final char ZWJ = '\u200D';

	private EmojiText() {
	}

	/** A piece of a line: text ({@code cell} -1) or one emoji (its atlas cell; {@code text} is the emoji as typed). */
	public record Run(String text, int cell) {
		public boolean emoji() {
			return cell >= 0;
		}
	}

	public static List<Run> runs(String text) {
		return runs(text, EmojiData.get());
	}

	/**
	 * {@code text} as runs, the longest emoji sequence at each place first (a family before its people, a toned hand before
	 * the hand). A single character that is text by default (©, ™, ↔, ❤ without VS16) stays text unless VS16 follows it, as
	 * other chats show it.
	 */
	public static List<Run> runs(String text, EmojiData data) {
		List<Run> out = new ArrayList<>();
		int textStart = 0;
		int i = 0;
		int n = text.length();
		StringBuilder key = new StringBuilder(32);
		while (i < n) {
			int cp = text.codePointAt(i);
			int end = -1;
			int cell = -1;
			if (data.mayStart(cp)) {
				key.setLength(0);
				int j = i;
				int points = 0;
				boolean selector = false;
				while (j < n && points < EmojiData.MAX_POINTS) {
					int p = text.codePointAt(j);
					j += Character.charCount(p);
					if (p == EmojiData.VS16) {
						selector = true;
						// A VS16 right after a match belongs to it.
						if (end == j - 1) {
							end = j;
						}
						continue;
					}
					key.appendCodePoint(p);
					points++;
					Integer c = data.cellOfKey(key.toString());
					if (c != null) {
						boolean single = points == 1;
						boolean selected = j < n && text.charAt(j) == EmojiData.VS16;
						if (!single || emojiByDefault(cp) || selected) {
							end = j;
							cell = c;
						}
					}
					// A sequence can only go on through a joiner, a tone, a keycap, a regional indicator or a tag.
					if (j >= n) {
						break;
					}
					int next = text.codePointAt(j);
					if (!(next == ZWJ || p == ZWJ || next == EmojiData.VS16 || next == 0x20E3 || (next >= 0x1F3FB && next <= 0x1F3FF)
						|| (next >= 0x1F1E6 && next <= 0x1F1FF && points == 1 && cp >= 0x1F1E6 && cp <= 0x1F1FF) || (next >= 0xE0020 && next <= 0xE007F))) {
						break;
					}
				}
				if (!selector && end > 0 && end < n && text.charAt(end) == EmojiData.VS16) {
					end++;
				}
			}
			if (end > i && cell >= 0) {
				if (textStart < i) {
					out.add(new Run(text.substring(textStart, i), -1));
				}
				out.add(new Run(text.substring(i, end), cell));
				i = end;
				textStart = end;
			} else {
				i += Character.charCount(cp);
			}
		}
		if (textStart < n) {
			out.add(new Run(text.substring(textStart), -1));
		}
		return out;
	}

	/**
	 * Characters drawn as emoji even without VS16 (Unicode's Emoji_Presentation below U+1F000, and everything from U+1F000 up
	 * except the regional indicators' and tags' parts handled with their sequences).
	 */
	static boolean emojiByDefault(int cp) {
		if (cp >= 0x1F000) {
			return true;
		}
		return switch (cp) {
			case 0x231A, 0x231B, 0x23E9, 0x23EA, 0x23EB, 0x23EC, 0x23F0, 0x23F3, 0x25FD, 0x25FE, 0x2614, 0x2615, 0x267F, 0x2693, 0x26A1, 0x26AA,
				0x26AB, 0x26BD, 0x26BE, 0x26C4, 0x26C5, 0x26CE, 0x26D4, 0x26EA, 0x26F2, 0x26F3, 0x26F5, 0x26FA, 0x26FD, 0x2705, 0x270A, 0x270B,
				0x2728, 0x274C, 0x274E, 0x2753, 0x2754, 0x2755, 0x2757, 0x2795, 0x2796, 0x2797, 0x27B0, 0x27BF, 0x2B1B, 0x2B1C, 0x2B50, 0x2B55 -> true;
			default -> cp >= 0x2648 && cp <= 0x2653;
		};
	}

	/** A message of only 1 to {@code max} emoji (spaces aside) shows them big; 0 for any other message. */
	public static int emojiOnly(String text, int max) {
		int count = 0;
		for (Run run : runs(text)) {
			if (run.emoji()) {
				if (++count > max) {
					return 0;
				}
			} else if (!run.text().isBlank()) {
				return 0;
			}
		}
		return count;
	}

	public static int emojiOnly(String text) {
		return emojiOnly(text, 3);
	}

	/** The length the server counts: code points (a family emoji is 7). */
	public static int codePoints(String text) {
		return text.codePointCount(0, text.length());
	}

	/** Whether {@code text} fits the server's limit (and isn't empty after trimming). */
	public static boolean fits(String text) {
		String t = text.strip();
		return !t.isEmpty() && codePoints(t) <= MAX_POINTS;
	}

	/**
	 * {@code typed} with every {@code :shortcode:} of a known emoji turned into it, in the player's {@code tone} (0 none):
	 * ":thumbs_up: ok" -> "👍 ok". Unknown ones stay as typed.
	 */
	public static String shortcodes(String typed, int tone) {
		int colon = typed.indexOf(':');
		if (colon < 0) {
			return typed;
		}
		EmojiData data = EmojiData.get();
		StringBuilder out = new StringBuilder(typed.length());
		int i = 0;
		while (i < typed.length()) {
			int open = typed.indexOf(':', i);
			if (open < 0) {
				break;
			}
			int close = typed.indexOf(':', open + 1);
			if (close < 0) {
				break;
			}
			String name = typed.substring(open + 1, close);
			EmojiData.Emoji e = !name.isEmpty() && name.length() <= 64 && name.indexOf(' ') < 0 ? data.byName(name) : null;
			if (e != null) {
				out.append(typed, i, open).append(EmojiData.shown(e, tone));
				i = close + 1;
			} else {
				out.append(typed, i, close);
				i = close;
			}
		}
		out.append(typed, i, typed.length());
		return out.toString();
	}

	public static String shortcodes(String typed) {
		return shortcodes(typed, EmojiPrefs.tone());
	}
}
