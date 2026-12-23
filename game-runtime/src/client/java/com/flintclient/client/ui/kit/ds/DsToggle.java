package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.Node;
import org.jspecify.annotations.Nullable;

/**
 * An on/off switch, 44 × 24 px: the accent track with an ink knob when on, an edged track with a muted knob when off, each
 * keeping 3:1 on every surface and theme ({@link DsTheme#SWITCH_OFF_EDGE} and the rest). The knob slides over
 * {@link DsMotion#KNOB} (ease-out cubic; at once with menu animations off). Disabled, it keeps its real value (the knob's side) at 40% on the off track, never a muddy accent.
 * Silent (switches never sound). Enter or Space flips it.
 */
public class DsToggle extends Node {
	@FunctionalInterface
	public interface Listener {
		void changed(boolean on);
	}

	public static final float TRACK_W = 22;
	public static final float TRACK_H = 12;

	private boolean on;
	private final @Nullable Listener listener;
	private final DsMotion.Tween knob;

	public DsToggle(boolean on, @Nullable Listener listener) {
		this.on = on;
		this.listener = listener;
		this.knob = new DsMotion.Tween(on ? 1 : 0).cubic();
		this.w = TRACK_W;
		this.h = TRACK_H;
	}

	public boolean on() {
		return on;
	}

	/** Sets the state without telling the listener (a value changed elsewhere); the knob moves there at once. */
	public void setOn(boolean value) {
		if (on != value) {
			on = value;
			knob.snap(value ? 1 : 0);
		}
	}

	@Override
	public boolean interactive() {
		return true;
	}

	@Override
	public boolean focusable() {
		return true;
	}

	@Override
	public float prefWidth() {
		return TRACK_W;
	}

	@Override
	public float prefHeight(float width) {
		return TRACK_H;
	}

	@Override
	public String narration() {
		String name = accessibleName().isEmpty() ? "Switch" : accessibleName();
		return withReason(name + ", " + (on ? "on" : "off"));
	}

	@Override
	public boolean mouseDown(float mx, float my, int button) {
		return button == Kit.LEFT_BUTTON;
	}

	@Override
	public void mouseUp(float mx, float my, int button) {
		if (button == Kit.LEFT_BUTTON && containsPoint(mx, my)) {
			activate();
		}
	}

	@Override
	public void activate() {
		if (!enabled()) {
			return;
		}
		on = !on;
		if (DsMotion.reduced()) {
			knob.snap(on ? 1 : 0);
		} else {
			// Already a third across (track a third coloured) on the click frame, as a page change shows at once (review 12-22).
			knob.to(on ? 1 : 0, DsMotion.KNOB).lead(DsMotion.KNOB_LEAD);
		}
		if (listener != null) {
			listener.changed(on);
		}
		if (screen() != null) {
			screen().announce(this);
		}
	}

	@Override
	protected void paint(Canvas c) {
		float t = knob.value();
		float tx = x + (w - TRACK_W) / 2;
		float ty = y + (h - TRACK_H) / 2;
		paintSwitch(c, tx, ty, t, enabled() ? hover : 0, enabled());
		DsPaint.focusRing(c, tx, ty, TRACK_W, TRACK_H, Ds.PILL, focus);
	}

	/** A switch at ({@code x}, {@code y}) with its knob at {@code t} (0 off, 1 on): for rows that draw their own. */
	public static void paintSwitch(Canvas c, float x, float y, float t, float hover, boolean enabled) {
		// Off: a track with an edge that keeps 3:1 on any surface and a knob from the text ramp; on: the accent track with the
		// accent's ink knob (DsTheme.SWITCH_*). The pointer lifts the off track a little.
		int off = DsTheme.mix(DsTheme.SWITCH_OFF_TRACK, DsTheme.over(DsTheme.SWITCH_OFF_TRACK, DsTheme.HOVER), hover);
		int track = DsTheme.mix(off, DsTheme.SWITCH_ON_TRACK, t);
		int edge = DsTheme.mix(DsTheme.SWITCH_OFF_EDGE, DsTheme.SWITCH_ON_TRACK, t);
		if (!enabled) {
			// A switch that can't change shows its real value (the knob's side) at 40% on the neutral off track, never a muddy
			// accent that reads as on.
			track = DsTheme.alpha(DsTheme.mix(DsTheme.SWITCH_OFF_TRACK, DsTheme.over(DsTheme.SWITCH_OFF_TRACK, DsTheme.HOVER), t), 0.4F);
			edge = DsTheme.alpha(DsTheme.SWITCH_OFF_EDGE, 0.4F);
		}
		DsPaint.surface(c, x, y, TRACK_W, TRACK_H, Ds.PILL, track, edge);
		float inset = 2;
		float d = TRACK_H - 2 * inset;
		float kx = x + inset + (TRACK_W - 2 * inset - d) * t;
		int knobColour = DsTheme.mix(DsTheme.SWITCH_OFF_KNOB, DsTheme.SWITCH_ON_KNOB, t);
		if (!enabled) {
			knobColour = DsTheme.alpha(DsTheme.SWITCH_OFF_KNOB, 0.4F);
		}
		int kx0 = c.px(kx);
		int ky0 = c.px(y + inset);
		int ks = c.px(kx + d) - kx0;
		c.roundRect(kx0, ky0, ks, ks, ks / 2, knobColour);
	}
}
