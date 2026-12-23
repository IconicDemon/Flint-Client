package com.flintclient.client.backdrop;

import com.flintclient.client.control.model.MenuBackground;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.season.Season;
import com.flintclient.client.season.SeasonScene;
import com.flintclient.client.ui.FlintFrame;

/**
 * Appearance > Menu background on Minecraft's own menu screens (the world list, the server list, options, joining), drawn where
 * they would draw their panorama (their dirt on 1.19 and 1.8.9), as Flint's own screens draw it: Flint Live, or the season's
 * Village with Winter while a season is on. Classic, or nothing ready yet, leaves the screen its own background. Each line
 * hooks {@link #paint} where its screens draw their background. On 1.19 and 1.8.9 a list covers its part of the screen with
 * dirt of its own (and its header and footer bars, which hide the rows scrolled past them): there the list's dirt is left out
 * and {@link #paintPart} draws the same background in each of those rectangles instead, so it reads as one picture behind the
 * rows. Platform-free (every line, 1.8.9 included). Render thread.
 */
public final class BehindMinecraft {
	/** The veil's colour on Minecraft's screens (their text is always light): Flint's darkest background. */
	private static final int VEIL = 0xFF0A0B0E;

	private BehindMinecraft() {
	}

	/**
	 * Whether the menu background takes the place of Minecraft's own on its menus now: Flint Live, or Winter while a season is
	 * on. Cheap, for every frame; picking another background than Flint Live drops its pictures here.
	 */
	public static boolean wanted() {
		MenuBackground pick = LiveBackdrop.pick();
		if (pick != MenuBackground.LIVE) {
			LiveBackdrop.rest();
		}
		return pick == MenuBackground.LIVE || pick == MenuBackground.WINTER && Season.on();
	}

	/**
	 * A Minecraft screen of {@code widthGui} × {@code heightGui} GUI units is about to draw its background: true when the menu
	 * background was drawn instead (the screen leaves its own out). {@code veil}: the dim over it (0 where Minecraft blurs and
	 * shades it itself).
	 */
	public static boolean paint(Frame frame, int widthGui, int heightGui, float veil) {
		return paint(frame, widthGui, heightGui, veil, false, 0, 0, 0, 0);
	}

	/**
	 * The menu background in one rectangle of the screen only ({@code x0, y0, x1, y1}, GUI units), as it shows on the whole
	 * screen: where a list (1.19, 1.8.9) would draw its dirt. True when drawn (the list leaves its dirt out).
	 */
	public static boolean paintPart(Frame frame, int widthGui, int heightGui, float veil, int x0, int y0, int x1, int y1) {
		return x1 > x0 && y1 > y0 && paint(frame, widthGui, heightGui, veil, true, x0, y0, x1, y1);
	}

	/**
	 * Right after a Minecraft screen drew its own background, where {@link #paint} returned false at its start (Live not ready
	 * yet, or fading in): Live fades in over that background in 250 ms, as it does over the artwork on Flint's screens, instead
	 * of appearing at once; otherwise this notes that the screen's own background showed. Each line calls it at the end of the
	 * method it hooks {@link #paint} at.
	 */
	public static void over(Frame frame, int widthGui, int heightGui) {
		if (!LiveBackdrop.on()) {
			return;
		}
		FlintFrame.begin(frame.target());
		Canvas c = Canvas.begin(frame);
		try {
			if (LiveBackdrop.paintOver(c, c.px(widthGui + 1), c.px(heightGui + 1))) {
				c.frame().nextLayer();
			}
		} finally {
			c.end();
		}
	}

	private static boolean paint(Frame frame, int widthGui, int heightGui, float veil, boolean part, int x0, int y0, int x1, int y1) {
		if (!wanted()) {
			return false;
		}
		FlintFrame.begin(frame.target());
		Canvas c = Canvas.begin(frame);
		try {
			if (part) {
				c.pushClip(c.px(x0), c.px(y0), c.px(x1), c.px(y1));
			}
			// One unit past each edge, as Flint's own screens draw it (a screen's size in units is the window's rounded down).
			int w = c.px(widthGui + 1);
			int h = c.px(heightGui + 1);
			// Flint Live (its still from disk until the scene is built), else the season's Village, as on Flint's screens.
			boolean live = LiveBackdrop.on();
			boolean drawn = live && LiveBackdrop.paint(c, w, h, veil, VEIL);
			if (live && (drawn || part)) {
				// Live drew (noted), or a list's part: on 1.8.9 its dirt is already down there, and Live fades in over it.
				LiveBackdrop.paintOver(c, w, h);
			}
			if (!drawn && LiveBackdrop.pick() == MenuBackground.WINTER) {
				drawn = SeasonScene.paintBackdrop(c, w, h, veil, VEIL);
			}
			if (part) {
				c.popClip();
			}
			if (drawn) {
				// The whole background (the season's snow too) stays under the screen's rows and buttons.
				c.frame().nextLayer();
			}
			return drawn;
		} finally {
			c.end();
		}
	}
}
