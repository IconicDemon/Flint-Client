package com.flintclient.client.ui.widget;

import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.function.IntSupplier;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * One of the title screen's small square buttons (owner 12-20, as vanilla's row of squares): the title button's face with a
 * Flint pixel icon on it ({@code textures/gui/navicons/<name>.png}, the icon builder's 16 px art: Friends, Mods, Screenshots, Library),
 * or, with no icon named, the player's own face (their skin's 8 × 8 face and hat). Drawn at a whole multiple of 16 screen pixels per
 * picture, so every art pixel is crisp; never a Minecraft item. Its name is its tooltip; a count (friend requests) sits on its
 * corner when above 0.
 */
public final class TitleSquare extends FlintButton implements TopBarItem {
	/** {@code null}: the player's own face. */
	private final @Nullable String icon;
	private final IntSupplier count;
	private final TextLine countText = DsType.line(DsType.CAPTION, "");
	private int shownCount;
	/** A small accent dot at the top right while this is true (Utilities: this version's What's new unread). */
	private java.util.function.BooleanSupplier dot = () -> false;

	public TitleSquare(Component name, @Nullable String icon, IntSupplier count, Runnable action) {
		super(name, action);
		this.icon = icon;
		this.count = count;
	}

	/** In the stack (r6), on the title buttons' face; in the top bar, the icon alone. */
	private boolean faced;

	/** Draws the square on the title buttons' face (the stack's row of squares, r6). */
	public TitleSquare faced(boolean faced) {
		this.faced = faced;
		return this;
	}

	/** Shows the accent dot while {@code unseen} is true. */
	public TitleSquare dot(java.util.function.BooleanSupplier unseen) {
		this.dot = unseen;
		return this;
	}

	/** As the title's buttons: hover and press ease in about 90 ms. */
	@Override
	protected float hoverMillis() {
		return TitleSkin.HOVER_MILLIS;
	}

	@Override
	protected void paint(Canvas c) {
		float x = getX();
		float y = getY();
		float w = getWidth();
		float h = getHeight();
		// In the top bar (lead 12-20): the icon alone at rest; hover lays a quiet wash under it, keyboard focus an accent hairline.
		float wash = Math.max(hover, press);
		if (faced) {
			TitleSkin.tile(c, x, y, w, h, hover, press, focus, active, false);
		} else if (wash > 0.01F || focus > 0.01F) {
			int px0 = c.px(x);
			int py0 = c.px(y);
			c.panel(px0, py0, c.px(x + w) - px0, c.px(y + h) - py0, Math.max(2, c.px(x + 3.0F) - px0), focus > 0.01F ? 1 : 0,
				com.flintclient.client.render.Palette.withAlpha(com.flintclient.client.ui.kit.ds.DsTheme.ACCENT, focus),
				com.flintclient.client.render.Palette.withAlpha(com.flintclient.client.ui.kit.ds.DsTheme.TEXT, 0.10F * hover + 0.06F * press));
		}
		float cy = TitleSkin.titleTextY(y, h, press);
		// A whole multiple of 16 px: in the stack about 60 % of the face (32 px in 40 at 1080p), in the top bar as large as fits
		// with three units to spare each side.
		int size = faced ? Math.max(16, Math.round(c.px(h) * 0.6F / 16.0F) * 16) : Math.max(16, c.px(h - 6) / 16 * 16);
		int px = c.px(x + w / 2) - size / 2;
		int py = c.px(cy) - size / 2;
		if (icon == null) {
			if (c.opacity() >= 0.5F) {
				// The game draws faces at full strength whatever the fade: while the menu fades away it goes once half gone.
				com.flintclient.client.platform.Faces.own(c.frame(), px, py, size);
			}
		} else {
			Texture t = icon(icon);
			if (t != null) {
				c.texture(t, px, py, size, size, 16, 16, active ? 0xFFFFFFFF : 0x80FFFFFF);
			}
		}
		if (active && dot.getAsBoolean()) {
			// In the top bar, on the square's corner, clear of the glyph's box (it sat on the grid's top-right square).
			if (faced) {
				TitleSkin.dot(c, x + w - Ds.S4 - 1, y + Ds.S4 + 1);
			} else {
				TitleSkin.dot(c, x + w - 1, y + 1);
			}
		}
		int n = count.getAsInt();
		if (n > 0) {
			if (n != shownCount) {
				shownCount = n;
				countText.set(n > 99 ? "99+" : Integer.toString(n));
			}
			float ph = Ds.S12;
			float pw = Math.max(ph, TitleSkin.width(c, countText) + Ds.S4 + 2);
			float bx = x + w - pw + Ds.S4;
			float by = y - Ds.S4;
			com.flintclient.client.ui.kit.ds.DsPaint.surface(c, bx, by, pw, ph, Ds.PILL, com.flintclient.client.ui.kit.ds.DsTheme.DANGER, 0);
			com.flintclient.client.ui.kit.ds.DsPaint.textCentered(c, countText, bx + pw / 2, by + ph / 2, 0, 0xFFFFFFFF);
		}
	}

	/**
	 * The pixel icon {@code name} from Flint's jar ({@code textures/gui/navicons}), read and uploaded the first time (nearest
	 * sampling); null when missing. Shared with the pause screen's icon tiles.
	 */
	public static @Nullable Texture icon(String name) {
		return com.flintclient.client.render.NavIcons.get(name);
	}

	/** In the title's top bar (lead 12-20): a square the bar's height. */
	@Override
	public int preferredWidth(Canvas c, int square) {
		return square;
	}
}
