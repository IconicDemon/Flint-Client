package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.d;

import com.flintclient.client.render.Palette;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Pressable;

/**
 * A small square button with one icon over the live game (the pause screen's top-right icons, the Right Shift quick row): the
 * menu's block, so it reads over any world, its glyph lifting to the accent under the pointer, the way the shortcut tiles do;
 * its name is its tooltip. Smaller than a shortcut tile and without a name under it.
 */
final class IconTile extends Pressable {
	private final Glyph glyph;
	/** A Flint pixel icon ({@code textures/gui/navicons/<nav>.png}) drawn instead of the glyph; its {@code <nav>_accent} pixels take the accent. */
	private final @org.jspecify.annotations.Nullable String nav;

	IconTile(Glyph glyph, String name, Runnable action) {
		this(glyph, null, name, action);
	}

	/** With Flint's pixel icon {@code nav} (Partnered Servers' nav_partners); {@code glyph} stands in if it can't be read. */
	IconTile(Glyph glyph, @org.jspecify.annotations.Nullable String nav, String name, Runnable action) {
		super(action);
		this.glyph = glyph;
		this.nav = nav;
		name(name);
		tooltip(name);
	}

	@Override
	public String narration() {
		return withReason(accessibleName() + ", button");
	}

	@Override
	protected void paint(Canvas c) {
		float rad = MenuStyle.radius();
		// No lift or shadow: the pointer lightens the tile toward white, as every block.
		float top = y;
		MenuStyle.block(c, x, top, w, h, rad, hover, 0);
		MenuStyle.pressed(c, x, top, w, h, rad, press);
		int rest = Palette.lerp(MenuStyle.NEUTRAL, MenuStyle.TEXT, 0.7F);
		com.flintclient.client.platform.Texture art = nav == null ? null : com.flintclient.client.render.NavIcons.get(nav);
		if (art != null) {
			// Whole multiples of 16 px (32 at 1080p), nearest; the accent pixels in the theme's accent, as the mod icons.
			int tile = c.px(top + h) - c.px(top);
			int size = Math.max(16, (tile - 2 * Math.round(tile * 0.12F)) / 16 * 16);
			int px = c.px(x + w / 2) - size / 2;
			int py = c.px(top + h / 2) - size / 2;
			c.texture(art, px, py, size, size, 16, 16, 0xFFFFFFFF);
			com.flintclient.client.platform.Texture accent = com.flintclient.client.render.NavIcons.get(nav + "_accent");
			if (accent != null) {
				c.texture(accent, px, py, size, size, 16, 16, com.flintclient.client.ui.kit.ds.DsTheme.ACCENT);
			}
		} else {
			glyph.draw(c, x + w / 2, top + h / 2, h * 0.46F, Palette.lerp(rest, MenuStyle.TEXT, Math.max(hover, focus)));
		}
		MenuStyle.focusRing(c, x, top, w, h, rad, focus);
	}
}
