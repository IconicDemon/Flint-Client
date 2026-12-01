package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.d;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.feature.CrosshairPicture;
import com.flintclient.client.control.hud.render.HudRenderer;
import com.flintclient.client.control.model.mods.MusicMods.MusicPlayer;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Node;
import org.jspecify.annotations.Nullable;

/**
 * Music Player's live preview, kept in view at the top of its page while the settings scroll: the card as the HUD draws it (its
 * sample song, the same view and look), at the game's GUI scale when it fits, over a Minecraft day so the background colour and
 * its transparency read as they will in game. Redrawn every frame, so each change shows at once. The menu otherwise covers and
 * blurs the HUD behind it, so this is where the card is judged.
 */
final class MusicPreview extends Node {
	private static final float HEIGHT = 196;
	private @Nullable Texture scene;
	private int sceneW;
	private int sceneH;
	private int sceneScale;

	@Override
	public float prefHeight(float width) {
		return d(HEIGHT) + d(16);
	}

	@Override
	protected void paint(Canvas c) {
		float bh = d(HEIGHT);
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
			scene = Texture.upload("music_preview_scene", tw, th, CrosshairPicture.scene(tw, th), false);
			sceneW = tw;
			sceneH = th;
			sceneScale = gs;
		}
		c.pushClip(x0, y0, x0 + pw, y0 + ph);
		try {
			c.texture(scene, x0, y0, sceneW * gs, sceneH * gs, sceneW, sceneH, 0xFFFFFFFF);
			HudRenderer.drawSample(c, ControlState.layout(), MusicPlayer.ID, x0, y0, pw, ph, gs);
		} finally {
			c.popClip();
		}
		int radius = c.px(MenuStyle.radius() * 0.75F);
		c.roundCorners(x0, y0, pw, ph, radius, MenuStyle.BG2);
		c.ring(x0, y0, pw, ph, radius, Math.max(1, c.px(d(1))), MenuStyle.SECTION_EDGE);
	}
}
