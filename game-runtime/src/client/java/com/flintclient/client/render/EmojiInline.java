package com.flintclient.client.render;

import com.flintclient.client.module.social.chat.EmojiText;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Chat text with colour emoji in it: the text runs drawn as {@link TextLine}s, each emoji as its Noto picture
 * ({@link EmojiAtlas}), a little larger than the text's em and sitting on its baseline. Anything the atlas has no picture of
 * stays text. Each text's runs and lines are kept (the 256 most recently drawn), so drawing a chat every frame allocates
 * nothing. Use it where a bubble drew {@code canvas.text(new TextLine(face, body), …)}. Render thread.
 */
public final class EmojiInline {
	private static final int MAX_CACHED = 256;
	/** An emoji's side to the text's em. */
	static final float EMOJI_EM = 1.15F;
	/** Per face (a handful), each text's layout: looked up by the text itself, so a frame that draws known text allocates nothing. */
	private static final Map<FontFace, Map<String, Layout>> CACHE = new IdentityHashMap<>();
	private static final Map<WrapKey, List<String>> WRAPS = new LinkedHashMap<>(64, 0.75F, true);

	private EmojiInline() {
	}

	private record WrapKey(FontFace face, String text, int widthPx, int scale) {
	}

	/** One text's pieces: a TextLine for each text run (null for an emoji) and each emoji's cell. */
	private static final class Layout {
		final List<EmojiText.Run> runs;
		final TextLine[] lines;

		Layout(FontFace face, String text) {
			runs = EmojiText.runs(text);
			lines = new TextLine[runs.size()];
			for (int i = 0; i < runs.size(); i++) {
				if (!runs.get(i).emoji()) {
					lines[i] = new TextLine(face, runs.get(i).text());
				}
			}
		}

		boolean hasEmoji() {
			for (EmojiText.Run run : runs) {
				if (run.emoji()) {
					return true;
				}
			}
			return false;
		}
	}

	private static Layout layout(FontFace face, String text) {
		Map<String, Layout> byText = CACHE.get(face);
		if (byText == null) {
			byText = new LinkedHashMap<>(64, 0.75F, true);
			CACHE.put(face, byText);
		}
		Layout layout = byText.get(text);
		if (layout == null) {
			layout = new Layout(face, text);
			byText.put(text, layout);
			Iterator<Layout> it = byText.values().iterator();
			while (byText.size() > MAX_CACHED && it.hasNext()) {
				it.next();
				it.remove();
			}
		}
		return layout;
	}

	/** An emoji's side in pixels for {@code face} on this canvas ({@code scale} {@code big}: 1-3 emoji alone, drawn larger). */
	public static int emojiPx(Canvas canvas, FontFace face) {
		return Math.max(8, Math.round(face.size() * canvas.unitScale() * EMOJI_EM));
	}

	/** The space after an emoji, in pixels. */
	private static int gapPx(int emojiPx) {
		return Math.max(1, emojiPx / 10);
	}

	/** Whether {@code text} has any emoji the atlas draws. */
	public static boolean hasEmoji(FontFace face, String text) {
		return layout(face, text).hasEmoji();
	}

	/** Its width in pixels. */
	public static int width(Canvas canvas, FontFace face, String text) {
		Layout layout = layout(face, text);
		int emoji = emojiPx(canvas, face);
		int w = 0;
		for (int i = 0; i < layout.runs.size(); i++) {
			w += layout.lines[i] != null ? canvas.width(layout.lines[i]) : emoji + gapPx(emoji);
		}
		return w;
	}

	/** Draws {@code text} with its baseline at {@code baselinePx}, at most {@code maxPx} wide (text shortened, emoji left out). */
	public static void draw(Canvas canvas, FontFace face, String text, int x, int baselinePx, int argb, int maxPx) {
		draw(canvas, face, text, x, baselinePx, argb, maxPx, emojiPx(canvas, face));
	}

	/** {@link #draw} with the emoji {@code emojiPx} big (a message of only emoji draws them at about twice the size). */
	public static void draw(Canvas canvas, FontFace face, String text, int x, int baselinePx, int argb, int maxPx, int emojiPx) {
		draw(canvas, layout(face, text), x, baselinePx, argb, maxPx, emojiPx);
	}

	private static void draw(Canvas canvas, Layout layout, int x, int baselinePx, int argb, int maxPx, int emojiPx) {
		int cx = x;
		int end = x + maxPx;
		int alpha = argb >>> 24;
		for (int i = 0; i < layout.runs.size(); i++) {
			TextLine line = layout.lines[i];
			if (line != null) {
				int room = end - cx;
				if (room <= 0) {
					return;
				}
				int w = canvas.width(line);
				if (w > room) {
					canvas.text(line, cx, baselinePx, argb, room);
					return;
				}
				canvas.text(line, cx, baselinePx, argb);
				cx += w;
			} else {
				if (cx + emojiPx > end) {
					return;
				}
				// On the baseline, its lower part below it as a letter's descender is.
				int top = baselinePx - Math.round(emojiPx * 0.82F);
				EmojiAtlas.draw(canvas, layout.runs.get(i).cell(), cx, top, emojiPx, alpha);
				cx += emojiPx + gapPx(emojiPx);
			}
		}
	}

	/**
	 * A message body kept by its bubble: its lines at the bubble's width (worked out again only when the width or the GUI scale
	 * changes) and each line's layout, so drawing it every frame allocates nothing. Render thread.
	 */
	public static final class Block {
		private final FontFace face;
		private String text;
		private int wrapW = -1;
		private int wrapScale = -1;
		private List<String> lines = List.of();
		private Layout[] layouts = new Layout[0];

		public Block(FontFace face, String text) {
			this.face = face;
			this.text = text;
		}

		public String text() {
			return text;
		}

		/** A new text (an edited or replaced message). */
		public void set(String value) {
			if (!value.equals(text)) {
				text = value;
				wrapW = -1;
			}
		}

		/** Its lines at most {@code widthPx} wide. */
		public List<String> lines(Canvas canvas, int widthPx) {
			if (widthPx != wrapW || canvas.scale() != wrapScale) {
				wrapW = widthPx;
				wrapScale = canvas.scale();
				lines = wrap(canvas, face, text, widthPx);
				layouts = new Layout[lines.size()];
				for (int i = 0; i < lines.size(); i++) {
					layouts[i] = new Layout(face, lines.get(i));
				}
			}
			return lines;
		}

		/** The widest of its lines at {@code widthPx}, in pixels (a bubble's own width). */
		public int width(Canvas canvas, int widthPx) {
			lines(canvas, widthPx);
			int widest = 0;
			for (String line : lines) {
				widest = Math.max(widest, EmojiInline.width(canvas, face, line));
			}
			return widest;
		}

		/** Draws its lines, the first baseline at {@code baselinePx}, {@code lineHeightPx} apart; {@code emojiPx} 0: the text's size. */
		public void draw(Canvas canvas, int x, int baselinePx, int lineHeightPx, int argb, int widthPx, int emojiPx) {
			lines(canvas, widthPx);
			int size = emojiPx > 0 ? emojiPx : emojiPx(canvas, face);
			for (int i = 0; i < layouts.length; i++) {
				EmojiInline.draw(canvas, layouts[i], x, baselinePx + i * lineHeightPx, argb, widthPx, size);
			}
		}
	}

	/**
	 * {@code text} broken into lines at most {@code widthPx} wide (at spaces; a word longer than a line is cut where it must),
	 * newlines kept. Kept per text and width. Draw each with {@link #draw}.
	 */
	public static List<String> wrap(Canvas canvas, FontFace face, String text, int widthPx) {
		WrapKey key = new WrapKey(face, text, widthPx, canvas.scale());
		List<String> known = WRAPS.get(key);
		if (known != null) {
			return known;
		}
		List<String> out = new ArrayList<>();
		for (String paragraph : text.split("\n", -1)) {
			wrapParagraph(canvas, face, paragraph, Math.max(1, widthPx), out);
		}
		List<String> made = List.copyOf(out);
		WRAPS.put(key, made);
		Iterator<List<String>> it = WRAPS.values().iterator();
		while (WRAPS.size() > MAX_CACHED && it.hasNext()) {
			it.next();
			it.remove();
		}
		return made;
	}

	private static void wrapParagraph(Canvas canvas, FontFace face, String paragraph, int widthPx, List<String> out) {
		if (width(canvas, face, paragraph) <= widthPx) {
			out.add(paragraph);
			return;
		}
		String[] words = paragraph.split(" ", -1);
		StringBuilder line = new StringBuilder();
		for (String word : words) {
			String tried = line.length() == 0 ? word : line + " " + word;
			if (width(canvas, face, tried) <= widthPx) {
				line.setLength(0);
				line.append(tried);
				continue;
			}
			if (line.length() > 0) {
				out.add(line.toString());
				line.setLength(0);
			}
			// A word wider than a line: cut it by code points (never inside an emoji's surrogate pair).
			String rest = word;
			while (width(canvas, face, rest) > widthPx && rest.length() > 1) {
				int cut = rest.length();
				while (cut > 1 && width(canvas, face, rest.substring(0, cut)) > widthPx) {
					cut = rest.offsetByCodePoints(cut, -1);
				}
				if (cut <= 0) {
					cut = rest.offsetByCodePoints(0, 1);
				}
				out.add(rest.substring(0, cut));
				rest = rest.substring(cut);
			}
			line.append(rest);
		}
		out.add(line.toString());
	}
}
