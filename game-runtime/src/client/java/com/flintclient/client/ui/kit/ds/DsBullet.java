package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Wrap;
import java.util.List;

/**
 * A bulleted line of body text (release notes, what an item includes): a small dot, then the text wrapped beside it, never cut.
 * Stack them in a {@code Column}; the height follows the width. Lines are cached per width and scale (no per-frame allocation).
 */
public class DsBullet extends Node {
	/** The text's indent from the left edge, in units (12 px). */
	public static final float INDENT = 6;
	/** The dot, in units (4 px). */
	private static final float DOT = 2;
	private final Wrap text;

	public DsBullet(String text) {
		this.text = new Wrap(DsType.BODY, text);
		name(text);
	}

	public String text() {
		return text.text();
	}

	public DsBullet setText(String value) {
		if (!value.equals(text.text())) {
			text.set(value);
			name(value);
			invalidate();
		}
		return this;
	}

	private int widthPx(Canvas c, float width) {
		return Math.max(1, c.px(width - INDENT));
	}

	@Override
	public float prefHeight(float width) {
		Canvas c = measure();
		return Math.max(1, text.lines(c, widthPx(c, width)).size()) * DsType.lineHeight(DsType.BODY);
	}

	@Override
	protected void paint(Canvas c) {
		float pitch = DsType.lineHeight(DsType.BODY);
		int d = Math.max(2, c.px(DOT));
		c.roundRect(c.px(x + DOT) - d / 2, c.px(y + pitch / 2) - d / 2, d, d, d / 2, DsTheme.TEXT_4);
		List<TextLine> lines = text.lines(c, widthPx(c, w));
		for (int i = 0; i < lines.size(); i++) {
			DsPaint.text(c, lines.get(i), x + INDENT, y + pitch * i + pitch / 2, 0, DsTheme.TEXT_2);
		}
	}

	@Override
	public String narration() {
		return text.text();
	}
}
