package com.flintclient.client.control.rshift;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.feature.FlintPlayers;
import com.flintclient.client.platform.Images;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Pixels;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * The nine real badge marks (the owner's 10 × 16 pictures in {@code textures/font/tag_*.png}, the same files the badge font,
 * Flint Admin and the Creator portal use), drawn only at whole multiples of their pixels (1×, 2×, 3×…), nearest, never blurred
 * and never scaled to a fraction. There is no larger art: a bigger badge is a bigger whole multiple.
 * <p>
 * Each mark also gives its own colour ({@link #tint}) and its name and one line on who has it ({@link #name},
 * {@link #description}). On a light theme a mark's cream core is drawn in the theme's ink, as the Flint logo's is (owner 12-20:
 * the real mark, never a hollow chevron); on the nametag's dark plate ({@link #paintAsIs}) it keeps its cream.
 * <p>
 * The Flint badge ({@link FlintPlayers.Tag#DEFAULT}) is the Flint logo itself, so it is never the 10 × 16 picture: it is the real
 * three-facet mark ({@link Canvas#mark}, the kit's brand mark) in the player's theme colours (Mint, Cherry, Ice Cream's ink core
 * and the rest), in the same box.
 */
public final class BadgeArt {
	/** The marks' size in pixels. */
	public static final int W = 10;
	public static final int H = 16;

	private static final Map<FlintPlayers.Tag, Art> ART = new EnumMap<>(FlintPlayers.Tag.class);

	private BadgeArt() {
	}

	/**
	 * {@code tag}'s mark at {@code scale} × its pixels (at least 1), its top-left corner at ({@code x}, {@code y}) in window pixels:
	 * on a light theme its core in the theme's ink.
	 */
	public static void paint(Canvas c, FlintPlayers.Tag tag, int x, int y, int scale, int argb) {
		if (brandMark(tag)) {
			brand(c, x, y, scale, argb);
			return;
		}
		Art art = ART.computeIfAbsent(tag, Art::new);
		Texture t = com.flintclient.client.ui.kit.ds.DsTheme.light() ? art.inked(com.flintclient.client.ui.kit.ds.DsTheme.TEXT) : art.texture();
		draw(c, t, x, y, scale, argb);
	}

	/** {@code tag}'s mark as it is (its cream core), for a dark plate whatever the theme: the nametag. */
	public static void paintAsIs(Canvas c, FlintPlayers.Tag tag, int x, int y, int scale) {
		if (brandMark(tag)) {
			brand(c, x, y, scale, 0xFFFFFFFF);
			return;
		}
		draw(c, texture(tag), x, y, scale, 0xFFFFFFFF);
	}

	/** Whether {@code tag}'s mark is the Flint logo (the real mark in the theme's colours, never a picture). Pure. */
	static boolean brandMark(FlintPlayers.Tag tag) {
		return tag == FlintPlayers.Tag.DEFAULT;
	}

	/** The real Flint mark in a mark's box ({@link #W} × {@link #H} at {@code scale}): as tall as the box, centred across it. */
	private static void brand(Canvas c, int x, int y, int scale, int argb) {
		int s = Math.max(1, scale);
		int h = H * s;
		int markW = com.flintclient.client.render.MaskAtlas.markWidth(h);
		c.mark(x + (W * s - markW) / 2, y, h, (argb >>> 24) / 255.0F);
	}

	private static void draw(Canvas c, @Nullable Texture t, int x, int y, int scale, int argb) {
		if (t == null) {
			return;
		}
		int s = Math.max(1, scale);
		c.texture(t, x, y, W * s, H * s, W, H, argb);
	}

	/** {@code tag}'s mark at {@code scale} ×, centred on ({@code cx}, {@code cy}) in window pixels. */
	public static void paintCentered(Canvas c, FlintPlayers.Tag tag, int cx, int cy, int scale, int argb) {
		int s = Math.max(1, scale);
		paint(c, tag, cx - W * s / 2, cy - H * s / 2, s, argb);
	}

	/** The largest whole multiple of the mark that fits {@code heightPx} window pixels tall (at least 1). */
	public static int scaleFor(int heightPx) {
		return Math.max(1, heightPx / H);
	}

	/**
	 * A badge card's picture: the mark alone, centred in the {@code size} square at the largest whole multiple that leaves room
	 * around it, on whatever plain surface is under it (owner 12-20: no tinted well, no glow). Units, as the kit's.
	 */
	public static void mark(Canvas c, FlintPlayers.Tag tag, float x, float y, float size) {
		int cx = c.px(x + size / 2);
		int cy = c.px(y + size / 2);
		int inner = c.px(x + size) - c.px(x);
		paintCentered(c, tag, cx, cy, scaleFor(Math.round(inner * 0.84F)), 0xFFFFFFFF);
	}

	/** The mark's own colour (its main fill), opaque. */
	public static int tint(FlintPlayers.Tag tag) {
		return switch (tag) {
			case DEFAULT -> com.flintclient.client.ui.kit.ds.DsTheme.ACCENT | 0xFF000000; // the Flint logo: the theme's own colour
			case OWNER -> 0xFFCA8A04;
			case CO_OWNER -> 0xFF3B82F6;
			case DEVELOPER -> 0xFFA855F7;
			case STAFF -> 0xFF22C55E;
			case CONTENT_CREATOR -> 0xFFEF4444;
			case TRIAL_CREATOR -> 0xFFB45A5A;
			case VIP -> 0xFF22D3EE;
			case SPECIAL -> 0xFFE58EA0;
		};
	}

	/** The badge's name, as the Flint app writes it. */
	public static String name(FlintPlayers.Tag tag) {
		return switch (tag) {
			case DEFAULT -> "Flint";
			case OWNER -> "Owner";
			case CO_OWNER -> "Co-Owner";
			case DEVELOPER -> "Developer";
			case STAFF -> "Staff";
			case CONTENT_CREATOR -> "Content Creator";
			case TRIAL_CREATOR -> "Trial Creator";
			case VIP -> "VIP";
			case SPECIAL -> "Special";
		};
	}

	/** One line on who has the badge. */
	public static String description(FlintPlayers.Tag tag) {
		return switch (tag) {
			case DEFAULT -> "Everyone who plays on Flint";
			case OWNER -> "Flint's owner";
			case CO_OWNER -> "Runs Flint with the owner";
			case DEVELOPER -> "Builds Flint";
			case STAFF -> "Part of the Flint team";
			case CONTENT_CREATOR -> "Makes videos with Flint";
			case TRIAL_CREATOR -> "New in the Flint Creator Program";
			case VIP -> "A friend of Flint";
			case SPECIAL -> "A thank-you from Flint";
		};
	}

	private static @Nullable Texture texture(FlintPlayers.Tag tag) {
		return ART.computeIfAbsent(tag, Art::new).texture();
	}

	/** Whether a mark's pixel is its cream core (light and nearly grey): the part a light theme draws in ink. Pure. */
	static boolean core(int argb) {
		if ((argb >>> 24) < 0x80) {
			return false;
		}
		int r = (argb >> 16) & 0xFF;
		int g = (argb >> 8) & 0xFF;
		int b = argb & 0xFF;
		return Math.min(r, Math.min(g, b)) >= 0xC8 && Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) <= 0x30;
	}

	/** One mark: read once, uploaded once at its own size (nearest); its inked copy made once per ink. */
	private static final class Art {
		private final String path;
		private boolean read;
		private @Nullable Texture texture;
		private int @Nullable [] pixels;
		private int width;
		private int height;
		private @Nullable Texture inked;
		private int inkedWith;

		Art(FlintPlayers.Tag tag) {
			path = "textures/font/tag_" + tag.name().toLowerCase(Locale.ROOT) + ".png";
		}

		@Nullable Texture texture() {
			if (!read) {
				read = true;
				try {
					Pixels p = Images.read(path);
					if (p != null) {
						pixels = p.argb();
						width = p.width();
						height = p.height();
						texture = Texture.upload("badge/" + path, width, height, pixels, false);
					}
				} catch (java.io.IOException | RuntimeException e) {
					FlintLog.LOGGER.warn("Flint: couldn't read the badge picture " + path, e);
				}
			}
			return texture;
		}

		/** The mark with its cream core in {@code ink} (opaque), for a light theme; the mark as it is when it can't be made. */
		@Nullable Texture inked(int ink) {
			Texture base = texture();
			int[] px = pixels;
			if (px == null) {
				return base;
			}
			Texture t = inked;
			if (t == null || inkedWith != ink) {
				int[] out = px.clone();
				for (int i = 0; i < out.length; i++) {
					if (core(out[i])) {
						out[i] = (out[i] & 0xFF000000) | (ink & 0x00FFFFFF);
					}
				}
				if (t != null) {
					t.release();
				}
				t = Texture.upload("badge/ink/" + path, width, height, out, false);
				inked = t;
				inkedWith = ink;
			}
			return t;
		}
	}
}
