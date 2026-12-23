package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.d;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.hud.render.HudRenderer;
import com.flintclient.client.control.model.mods.MusicMods.MusicPlayer;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;

/**
 * Music Player's live preview, kept in view at the top of its page while the settings scroll: the card as the HUD draws it (its
 * sample song, the same view and look), at the game's GUI scale when it fits, over a Minecraft day so the background colour and
 * its transparency read as they will in game. Redrawn every frame, so each change shows at once. The menu otherwise covers and
 * blurs the HUD behind it, so this is where the card is judged.
 */
final class MusicPreview extends Node {
	private static final float HEIGHT = 196;
	private final PreviewBackdrop.Stage scene = new PreviewBackdrop.Stage("music_preview_scene");

	@Override
	public float prefHeight(float width) {
		return d(HEIGHT) + d(16);
	}

	@Override
	protected void paint(Canvas c) {
		float bh = d(HEIGHT);
		// The same card surface as the other mods' previews.
		DsPaint.surface(c, x, y, w, bh, Ds.rCard(), DsTheme.SURFACE_1, DsTheme.LINE);
		float inset = d(8);
		int x0 = c.px(x + inset);
		int y0 = c.px(y + inset);
		int pw = c.px(x + w - inset) - x0;
		int ph = c.px(y + bh - inset) - y0;
		if (pw <= 8 || ph <= 8) {
			return;
		}
		int gs = Frame.windowGuiScale();
		c.pushClip(x0, y0, x0 + pw, y0 + ph);
		try {
			scene.draw(c, x0, y0, pw, ph);
			HudRenderer.drawSample(c, ControlState.layout(), MusicPlayer.ID, x0, y0, pw, ph, gs);
		} finally {
			c.popClip();
		}
		int radius = c.px(Ds.rControl());
		c.roundCorners(x0, y0, pw, ph, radius, DsTheme.SURFACE_1);
		c.ring(x0, y0, pw, ph, radius, 1, DsTheme.LINE);
	}
}
