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

	IconTile(Glyph glyph, String name, Runnable action) {
		super(action);
		this.glyph = glyph;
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
		float lift = d(2) * hover * (1 - press);
		float top = y - lift;
		if (hover > 0.01F) {
			MenuStyle.box(c, x + d(1), y + d(2), w - d(2), h, rad, Palette.withAlpha(0xFF000000, 0.30F * hover));
		}
		MenuStyle.block(c, x, top, w, h, rad, hover, 0);
		MenuStyle.pressed(c, x, top, w, h, rad, press);
		int rest = Palette.lerp(MenuStyle.NEUTRAL, MenuStyle.TEXT, 0.7F);
		glyph.draw(c, x + w / 2, top + h / 2, h * 0.46F, Palette.lerp(rest, MenuStyle.ACCENT, Math.max(hover, focus)));
		MenuStyle.focusRing(c, x, top, w, h, rad, focus);
	}
}
