package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.d;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.hud.render.HudRenderer;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;

/**
 * Fight Review's and Lag Source's live preview, kept in view at the top of their pages while the settings scroll: the card as
 * the HUD draws it after a fight or a hitch (its sample, the same view and look), at the game's GUI scale when it fits, over a
 * Minecraft day. Both only show after something happens, so this is where a change to them is seen. Redrawn every frame.
 */
final class TrainingPreview extends Node {
	private final String moduleId;
	private final float height;
	private final PreviewBackdrop.Stage scene;

	TrainingPreview(String moduleId, float height) {
		this.moduleId = moduleId;
		this.height = height;
		scene = new PreviewBackdrop.Stage("training_preview_scene_" + moduleId);
	}

	@Override
	public float prefHeight(float width) {
		return d(height) + d(16);
	}

	@Override
	protected void paint(Canvas c) {
		float bh = d(height);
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
			HudRenderer.drawSample(c, ControlState.layout(), moduleId, x0, y0, pw, ph, gs);
		} finally {
			c.popClip();
		}
		int radius = c.px(Ds.rControl());
		c.roundCorners(x0, y0, pw, ph, radius, DsTheme.SURFACE_1);
		c.ring(x0, y0, pw, ph, radius, 1, DsTheme.LINE);
	}
}
