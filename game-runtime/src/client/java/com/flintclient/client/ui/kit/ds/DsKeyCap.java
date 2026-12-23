package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;

/**
 * A key cap ("Ctrl", "F", "Right Shift"): 13 px Medium on the neutral chip face ({@link DsChipFace#NEUTRAL}: flat, 1 px border,
 * no raised edge), at least as wide as it is tall, so a key reads as one of the kit's two chip styles. For hints and key binds;
 * not a control.
 */
public class DsKeyCap extends Node {
	public static final float HEIGHT = 13;
	private final TextLine key;

	public DsKeyCap(String key) {
		this.key = new TextLine(DsType.CAPTION, key);
		this.h = HEIGHT;
	}

	public void setKey(String text) {
		if (!text.equals(key.text())) {
			key.set(text);
			invalidate();
		}
	}

	@Override
	public float prefWidth() {
		Canvas c = measure();
		return (float) Math.ceil(Math.max(HEIGHT, c.width(key) / c.unitScale() + Ds.S12));
	}

	@Override
	public float prefHeight(float width) {
		return HEIGHT;
	}

	/** Draws a key cap with {@code line} at ({@code x}, {@code y}) {@code w} units wide (rows that draw their own). */
	public static void paintCap(Canvas c, TextLine line, float x, float y, float w, int ink) {
		DsChipFace.NEUTRAL.paint(c, x, y, w, HEIGHT, 0);
		DsPaint.textCentered(c, line, x + w / 2, y + HEIGHT / 2, w - Ds.S4, ink);
	}

	@Override
	protected void paint(Canvas c) {
		paintCap(c, key, x, y + (h - HEIGHT) / 2, w, DsChipFace.NEUTRAL.ink(0));
	}
}
