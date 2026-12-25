package com.flintclient.client.ui.widget;

import com.flintclient.client.module.news.WhatsNew;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.FlintFonts;
import com.flintclient.client.render.Palette;
import com.flintclient.client.render.PixelFace;
import com.flintclient.client.render.TextLine;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/**
 * The small "What's new" card: the bundled notes for this Flint version, named by the version itself ("Flint 1.0.2"), with the
 * release's title under it (its summary when it has none). Opens the full notes.
 */
public final class NewsCardOld extends FlintButton {
	public static final float PAD_X = 6.8F;

	private final TextLine heading;
	private final TextLine title;
	private final TextLine summary;
	/** The summary's second line (owner round 5: two lines, wrapped at a word, the second shortened if it must be). */
	private final TextLine summary2;
	/**
	 * The summary's two lines a size up, for Minecraft's font: its small size rounds down to one pixel per font pixel on a
	 * 1920x1080 menu while the title above it is drawn at two (the body read as fine print). Smaller menus draw both alike.
	 */
	private final TextLine summaryUp;
	private final TextLine summary2Up;
	private String fullTitle = "";
	private String fullSummary = "";
	private int fittedFor = -1;

	public NewsCardOld(WhatsNew.Note note, Runnable action) {
		super(Component.translatable("flintclient.news.open", "Flint " + note.version()), action);
		this.heading = new TextLine(FlintFonts.CAPS, Component.translatable("flintclient.news.heading").getString().toUpperCase(Locale.ROOT), 0.22F);
		this.fullTitle = "Flint " + note.version();
		String summary = note.summary().isEmpty() && !note.points().isEmpty() ? note.points().getFirst() : note.summary();
		this.fullSummary = note.title().isEmpty() ? summary : note.title();
		this.title = new TextLine(FlintFonts.STRONG, fullTitle);
		this.summary = new TextLine(FlintFonts.SMALL, fullSummary);
		this.summary2 = new TextLine(FlintFonts.SMALL, "");
		this.summaryUp = new TextLine(FlintFonts.LABEL, fullSummary);
		this.summary2Up = new TextLine(FlintFonts.LABEL, "");
	}

	@Override
	protected void paint(Canvas c) {
		int x = c.px(getX());
		int y = c.px(getY());
		int w = c.px(getWidth());
		int h = c.px(getHeight());
		int borderPx = Math.max(1, Math.round(c.scale() / 4.0F));
		int fill = Palette.lerp(Palette.SURFACE, Palette.SURFACE_HOVER, hover * 0.7F);
		int border = Palette.lerp(Palette.lerp(Palette.BORDER, Palette.BORDER_HOVER, hover), Palette.ACCENT, focus * 0.85F);
		c.panel(x, y, w, h, c.px(3.2F), borderPx + (focus > 0.5F ? borderPx : 0), border, fill);

		int inner = w - 2 * c.px(PAD_X);
		boolean up = PixelFace.everywhere() != PixelFace.OFF;
		TextLine body = up ? summaryUp : summary;
		TextLine body2 = up ? summary2Up : summary2;
		int key = (w * 31 + Float.floatToIntBits(c.unitScale())) * 31 + PixelFace.everywhere();
		if (fittedFor != key) {
			fittedFor = key;
			fit(c, title, fullTitle, inner);
			String rest = wrap(c, body, fullSummary, inner);
			fit(c, body2, rest, inner);
		}
		int left = x + c.px(PAD_X);
		c.text(heading, left, y + c.px(8.6F), Palette.ACCENT_TEXT);
		c.text(title, left, y + c.px(16.6F), Palette.TEXT);
		int ink = Palette.lerp(Palette.MUTED, Palette.TEXT_DIM, hover);
		c.text(body, left, y + c.px(24.4F), ink);
		if (!body2.text().isEmpty()) {
			c.text(body2, left, y + c.px(31.6F), ink);
		}
	}

	/** Puts on {@code line} as many of {@code full}'s words as fit {@code maxPx} (at least the first) and returns the rest. */
	private static String wrap(Canvas c, TextLine line, String full, int maxPx) {
		line.set(full);
		if (c.width(line) <= maxPx) {
			return "";
		}
		String[] words = full.split(" ");
		StringBuilder fits = new StringBuilder(words[0]);
		int used = 1;
		for (int i = 1; i < words.length; i++) {
			line.set(fits + " " + words[i]);
			if (c.width(line) > maxPx) {
				break;
			}
			fits.append(' ').append(words[i]);
			used = i + 1;
		}
		line.set(fits.toString());
		if (c.width(line) > maxPx) {
			fit(c, line, fits.toString(), maxPx);
		}
		return String.join(" ", java.util.Arrays.copyOfRange(words, used, words.length));
	}

	/** Shortens text that doesn't fit with an ellipsis, so long titles never overflow the card. */
	private static void fit(Canvas c, TextLine line, String full, int maxPx) {
		line.set(full);
		if (c.width(line) <= maxPx) {
			return;
		}
		String text = full;
		while (text.length() > 1) {
			text = text.substring(0, text.length() - 1).stripTrailing();
			line.set(text + "…");
			if (c.width(line) <= maxPx) {
				return;
			}
		}
	}
}
