package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.d;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.feature.CrosshairPicture;
import com.flintclient.client.control.hud.render.HudRenderer;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Node;
import org.jspecify.annotations.Nullable;

/**
 * Fight Review's and Lag Source's live preview, kept in view at the top of their pages while the settings scroll: the card as
 * the HUD draws it after a fight or a hitch (its sample, the same view and look), at the game's GUI scale when it fits, over a
 * Minecraft day. Both only show after something happens, so this is where a change to them is seen. Redrawn every frame.
 */
final class TrainingPreview extends Node {
	private final String moduleId;
	private final float height;
	private @Nullable Texture scene;
	private int sceneW;
	private int sceneH;
	private int sceneScale;

	TrainingPreview(String moduleId, float height) {
		this.moduleId = moduleId;
		this.height = height;
	}

	@Override
	public float prefHeight(float width) {
		return d(height) + d(16);
	}

	@Override
	protected void paint(Canvas c) {
		float bh = d(height);
		MenuStyle.block(c, x, y, w, bh, MenuStyle.radius(), 0, 0);
		float inset = d(8);
		int x0 = c.px(x + inset);
		int y0 = c.px(y + inset);
		int pw = c.px(x + w - inset) - x0;
		int ph = c.px(y + bh - inset) - y0;
		if (pw <= 8 || ph <= 8) {
			return;
		}
		int gs = Frame.windowGuiScale();
		int tw = (pw + gs - 1) / gs;
		int th = (ph + gs - 1) / gs;
		if (scene == null || tw != sceneW || th != sceneH || gs != sceneScale) {
			scene = Texture.upload("training_preview_scene_" + moduleId, tw, th, CrosshairPicture.scene(tw, th), false);
			sceneW = tw;
			sceneH = th;
			sceneScale = gs;
		}
		c.pushClip(x0, y0, x0 + pw, y0 + ph);
		try {
			c.texture(scene, x0, y0, sceneW * gs, sceneH * gs, sceneW, sceneH, 0xFFFFFFFF);
			HudRenderer.drawSample(c, ControlState.layout(), moduleId, x0, y0, pw, ph, gs);
		} finally {
			c.popClip();
		}
		int radius = c.px(MenuStyle.radius() * 0.75F);
		c.roundCorners(x0, y0, pw, ph, radius, MenuStyle.BG2);
		c.ring(x0, y0, pw, ph, radius, Math.max(1, c.px(d(1))), MenuStyle.SECTION_EDGE);
	}
}
