package com.flintclient.client.ui.widget;

import com.flintclient.client.control.feature.FlintPlayers;
import com.flintclient.client.control.rshift.BadgeArt;
import com.flintclient.client.control.rshift.WornLook;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import org.jspecify.annotations.Nullable;

/**
 * The top of the main menu's account card (design 52): the account's player as a real 3D render on a studio well (its own
 * skin and the Flint cape it wears, seen from behind at three quarters, on a flat well: no coloured light and no soft
 * shadow, owner rule and review 12-20), and beside it the badge mark at 2x and the name, the kind of account and the cape. The card puts its Cosmetics and Skin layers buttons under the words ({@link #BUTTONS_Y}). Units are GUI
 * units, from the studio's top left.
 */
public final class AccountProfile {
	/** The studio: 150 x 204 px at GUI 2. */
	public static final float STUDIO_W = 75.0F;
	public static final float STUDIO_H = 102.0F;
	/** Where the words start, right of the studio's left edge. */
	public static final float INFO_X = 84.0F;
	/** The buttons' top, below the studio's top. */
	public static final float BUTTONS_Y = 71.5F;
	private static final float NAME_Y = 24.0F;
	private static final float KIND_Y = 40.0F;
	private static final float CAPE_Y = 52.0F;
	/**
	 * Seen from the front at three quarters, in the newer lines' turn (the wardrobe's front is 20, its back 160); it goes through
	 * {@link MenuHost#storeYaw}, so every line, 1.8.9 too, shows the same view.
	 */
	private static final float YAW = -35.0F;
	private static final float CAPE_LEAN = 6.0F;

	private final TextLine name = new TextLine(DsType.TITLE, "");
	private final TextLine kind = new TextLine(DsType.BODY, "");
	private final TextLine cape = new TextLine(DsType.BODY, "");
	private boolean previewFailed;

	/**
	 * Draws the profile with the studio's top left at ({@code x}, {@code y}) and the words ending by {@code right}.
	 * {@code player}: the 3D player is drawn (false while the card grows or fades, which Minecraft's renderer can't follow).
	 */
	public void paint(Canvas c, float x, float y, float right, String account, boolean offline, String kindText,
		@Nullable String capeText, boolean player) {
		paintStudio(c, x, y, player);
		float ix = x + INFO_X;
		int room = Math.max(0, c.px(right) - c.px(ix));
		// The badge mark at 2x (Minecraft's pixels at whole multiples), then the name.
		int markScale = Math.max(1, Math.round(c.unitScale()));
		int markW = BadgeArt.W * markScale;
		int markH = BadgeArt.H * markScale;
		int nameCY = c.px(y + NAME_Y);
		FlintPlayers.Tag worn = FlintPlayers.worn();
		if (worn == FlintPlayers.Tag.DEFAULT) {
			// The plain Flint badge is the Flint logo: the real three-facet mark in the theme's own colours (ink core on a light
			// theme, the theme's facets; rule A1), drawn one texel a pixel at the badge's height. Other badges keep their art.
			markW = com.flintclient.client.render.MaskAtlas.markWidth(markH);
			c.mark(c.px(ix), nameCY - markH / 2, markH, 1.0F);
		} else {
			BadgeArt.paint(c, worn, c.px(ix), nameCY - markH / 2, markScale, 0xFFFFFFFF);
		}
		int nameX = c.px(ix) + markW + c.px(4.0F);
		name.set(account);
		c.text(name, nameX, c.baselineFor(name, nameCY), DsTheme.TEXT, Math.max(0, c.px(right) - nameX));
		// "Playing now" is said once, on the account's own row below (review 12-20: no second status, no live dot).
		// The kind of account: Microsoft's own logo before its words; an offline account in words only.
		int kindCY = c.px(y + KIND_Y);
		int markPx = c.px(7.0F);
		int kindX = c.px(ix);
		if (!offline) {
			CardRow.microsoftLogo(c, c.px(ix), kindCY, markPx, 1.0F);
			kindX = c.px(ix + 10.5F);
		}
		kind.set(kindText);
		c.text(kind, kindX, c.baselineFor(kind, kindCY), DsTheme.TEXT_2, Math.max(0, c.px(right) - kindX));
		if (capeText != null) {
			cape.set(capeText);
			c.text(cape, c.px(ix), c.baselineFor(cape, c.px(y + CAPE_Y)), DsTheme.TEXT_2, room);
		}
	}

	/** The studio well: a flat dark surface, the player, a plain neutral shadow at its feet, a fine line (no light: owner rule 12-20). */
	private void paintStudio(Canvas c, float x, float y, boolean player) {
		int x0 = c.px(x);
		int y0 = c.px(y);
		int x1 = c.px(x + STUDIO_W);
		int y1 = c.px(y + STUDIO_H);
		int w = x1 - x0;
		int h = y1 - y0;
		int r = c.px(5.0F);
		boolean light = DsTheme.light();
		c.roundRect(x0, y0, w, h, r, DsTheme.WELL);
		float cx = (x0 + x1) / 2.0F;
		c.pushClip(x0, y0, x1, y1);
		// The player: 80 % of the well tall, the feet at 88 % (2.1 blocks in its box, the feet 0.95 under the box's middle).
		float playerH = h * 0.80F;
		float feetY = y0 + h * 0.885F;
		int boxH = Math.round(playerH / 0.857F);
		int boxY = Math.round(feetY - boxH * 0.952F);
		int boxW = Math.min(w, Math.round(boxH * 0.75F));
		int boxX = Math.round(cx - boxW / 2.0F);
		if (player && !previewFailed) {
			try {
				float unitPixels = boxH / 2.1F / 16.0F * 0.9375F;
				Texture capeTexture = WornLook.texture(unitPixels);
				MenuHost.previewPlayer(c.frame(), null, false, capeTexture, boxX, boxY, boxW, boxH, MenuHost.storeYaw(YAW), CAPE_LEAN);
			} catch (RuntimeException | LinkageError e) {
				previewFailed = true;
				com.flintclient.client.FlintLog.LOGGER.warn("Flint: the account card's player preview failed", e);
			}
		}
		c.popClip();
		c.ring(x0, y0, w, h, r, Math.max(1, Math.round(c.scale() / 4.0F)), DsTheme.alpha(DsTheme.LINE, light ? 1.0F : 0.7F));
	}
}
