package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.d;

import com.flintclient.client.control.feature.clips.ClipService;
import com.flintclient.client.control.feature.clips.ClipSettings;
import com.flintclient.client.control.feature.clips.ClipStatus;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.ClipMods.Recap;
import com.flintclient.client.control.recap.Recaps;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Icon;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;

/**
 * Recap's page, kept in view at its top while the settings scroll: the recorder as it is now (a red dot while it keeps the last
 * moments, the encoder, or why it isn't recording), the buffer filling up to the clip length, and what a clip comes to with the
 * settings as they are (its size and shape), so a change shows its cost at once. Its words are remade only when they change.
 */
final class RecapPreview extends Node {
	private static final float HEIGHT = 112;
	private final TextLine state = DsType.line(DsType.STRONG, "");
	private final TextLine detail = DsType.line(DsType.BODY, "");
	private final TextLine estimate = DsType.line(DsType.STRONG, "");
	private final TextLine estimateNote = DsType.line(DsType.CAPTION, "");
	private int revision = -1;
	private long nextState;
	private boolean recording;
	private float buffered;

	@Override
	public float prefHeight(float width) {
		return d(HEIGHT) + d(16);
	}

	private void refresh() {
		ModuleState module = Recaps.settings();
		long now = Clock.millis();
		if (now >= nextState) {
			nextState = now + 250;
			String why = Recaps.recordingNote();
			recording = why == null;
			ClipService engine = Recaps.engine();
			ClipStatus status = engine != null ? engine.status() : ClipStatus.OFF;
			int length = module.integer(Recap.LENGTH);
			buffered = recording ? Math.min(1, status.bufferedMs() / (length * 1000F)) : 0;
			String key = KeyNames.display(module.text(Recap.SAVE_KEY));
			state.set(recording ? "Recording · " + key + " keeps the last " + length + " s" : why);
			detail.set(recording ? (status.encoderName().isEmpty() ? "" : status.encoderName() + " · ") + status.width() + "×" + status.height() + " · "
				+ status.fps() + " FPS" : "Clips you saved are in the library: the Recap button at the top right");
		}
		if (module.revision() != revision) {
			revision = module.revision();
			ClipSettings s = Recap.settings(module);
			int h = s.resolution().height == 0 ? 1080 : s.resolution().height;
			int w = Math.round(h * 16 / 9F / 2) * 2;
			estimate.set("About " + Recaps.size(Recap.estimateBytes(module, w, h)) + " a clip");
			estimateNote.set(s.lengthSeconds() + " s · " + (s.resolution() == ClipSettings.Resolution.NATIVE ? "Native" : h + "p") + " · " + s.fps()
				+ " FPS" + (s.audio() ? " · sound" : ""));
		}
	}

	@Override
	protected void paint(Canvas c) {
		refresh();
		float bh = d(HEIGHT);
		// The same card surface as the other mods' previews; the icon on a plain raised tile (no tint).
		DsPaint.surface(c, x, y, w, bh, Ds.rCard(), DsTheme.SURFACE_1, DsTheme.LINE);
		float pad = d(24);
		float cy = y + bh / 2;
		float tile = d(56);
		DsPaint.surface(c, x + pad, cy - tile / 2, tile, tile, Ds.rControl(), DsTheme.SURFACE_2, DsTheme.LINE);
		MenuStyle.icon(c, Icon.RECAP, x + pad + tile / 2, cy, d(30), DsTheme.TEXT_2);
		float tx = x + pad + tile + d(18);
		float right = x + w - pad;
		float ew = Math.max(DsPaint.width(c, estimate), DsPaint.width(c, estimateNote));
		float room = right - ew - d(32) - tx;
		float sx = tx;
		if (recording) {
			float dot = d(9);
			float blink = 0.775F + 0.225F * (float) Math.cos((Clock.millis() % 1600L) / 1600.0 * 2 * Math.PI);
			DsPaint.surface(c, sx, cy - d(14) - dot / 2, dot, dot, dot / 2, DsTheme.alpha(DsTheme.DANGER | 0xFF000000, blink), 0);
			sx += dot + d(10);
		}
		DsPaint.text(c, state, sx, cy - d(14), room - (sx - tx), DsTheme.TEXT);
		DsPaint.text(c, detail, tx, cy + d(8), room, DsTheme.TEXT_2);
		// The buffer, filling up to the clip length.
		float barW = Math.max(d(40), room);
		float by = cy + d(28);
		DsPaint.surface(c, tx, by, barW, d(4), d(2), DsTheme.WELL, 0);
		if (buffered > 0) {
			DsPaint.surface(c, tx, by, Math.max(d(4), barW * buffered), d(4), d(2), DsTheme.ACCENT | 0xFF000000, 0);
		}
		DsPaint.textRight(c, estimate, right, cy - d(10), ew + 1, DsTheme.TEXT);
		DsPaint.textRight(c, estimateNote, right, cy + d(14), ew + 1, DsTheme.TEXT_3);
	}
}
