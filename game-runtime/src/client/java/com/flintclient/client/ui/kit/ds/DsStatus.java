package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;

/**
 * A quiet state word with a dot before it (direction A): "On" and "Live" with the accent-mark dot (the theme's one "on" colour,
 * never a second green), "Off" with a hollow grey one. No fill: the accent never fills a block to say a state.
 */
public class DsStatus extends Node {
	public enum Tone {
		/** The accent mark: on, enabled, equipped. */
		ON,
		/** Grey: off, idle. */
		OFF,
		/** Live, online, connected: the accent mark, as {@link #ON}. */
		LIVE,
		/** Amber: waiting, needs attention. */
		WAIT,
		/** Red: failed, offline with an error. */
		ERROR
	}

	private static final float DOT = 3;
	private final TextLine word;
	private Tone tone;

	public DsStatus(String word, Tone tone) {
		this.word = new TextLine(DsType.CAPTION, word);
		this.tone = tone;
		this.h = DsBadge.HEIGHT;
	}

	/** "On" or "Off". */
	public static DsStatus onOff(boolean on) {
		return new DsStatus(on ? "On" : "Off", on ? Tone.ON : Tone.OFF);
	}

	public void set(String text, Tone next) {
		if (!text.equals(word.text())) {
			word.set(text);
			invalidate();
		}
		tone = next;
	}

	/** Sets "On"/"Off" with its tone. */
	public void setOn(boolean on) {
		set(on ? "On" : "Off", on ? Tone.ON : Tone.OFF);
	}

	@Override
	public float prefWidth() {
		Canvas c = measure();
		return (float) Math.ceil(DOT + Ds.S8 + c.width(word) / c.unitScale());
	}

	@Override
	public float prefHeight(float width) {
		return DsBadge.HEIGHT;
	}

	@Override
	protected void paint(Canvas c) {
		int dot;
		int ink = DsTheme.TEXT;
		boolean hollow = false;
		switch (tone) {
			case ON, LIVE -> dot = DsTheme.ACCENT_MARK;
			case WAIT -> dot = DsTheme.WARNING;
			case ERROR -> {
				dot = DsTheme.DANGER;
				ink = DsTheme.DANGER;
			}
			default -> {
				dot = DsTheme.TEXT_3;
				ink = DsTheme.TEXT_3;
				hollow = true;
			}
		}
		if (!enabled()) {
			dot = DsTheme.TEXT_4;
			ink = DsTheme.TEXT_4;
		}
		float cy = y + h / 2;
		int d = Math.max(2, c.px(DOT));
		int dx = c.px(x + DOT / 2) - d / 2;
		int dy = c.px(cy) - d / 2;
		if (hollow) {
			// Off (direction A): a hollow dot.
			c.ring(dx, dy, d, d, d / 2, Math.max(1, DsPaint.hairline(c)), dot);
		} else {
			c.roundRect(dx, dy, d, d, d / 2, dot);
		}
		DsPaint.text(c, word, x + DOT + Ds.S8, cy, w - DOT - Ds.S8 + 1, ink);
	}
}
