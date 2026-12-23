package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.FontFace;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Label;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Wrap;

/**
 * Text in the kit's type: one line, cut short with "…" only when it doesn't fit (then the full text is its tooltip), or wrapped
 * over several lines ({@link #wrap}). Use wrapping for anything important; cutting short is for names in tight cards.
 */
public class DsLabel extends Node {
	private final TextLine line;
	private final Wrap wrap;
	private int color;
	private @org.jspecify.annotations.Nullable DsInk ink;
	private boolean wraps;
	private boolean tooltipWhenCut = true;
	private Label.Align align = Label.Align.LEFT;
	private boolean cut;
	private java.util.function.@org.jspecify.annotations.Nullable IntSupplier fadeOver;
	/** The fade at the end of a clipped decorative name (24 px, direction A). */
	private static final float FADE = 12;

	public DsLabel(FontFace face, String text, int argb) {
		this.line = new TextLine(face, text);
		this.wrap = new Wrap(face, text);
		this.color = argb;
		this.h = DsType.lineHeight(face);
	}

	/** Text in a colour role, which follows the theme. */
	public DsLabel(FontFace face, String text, DsInk ink) {
		this(face, text, ink.argb());
		this.ink = ink;
	}

	/** Wraps over as many lines as the width needs. */
	public DsLabel wrap(boolean on) {
		this.wraps = on;
		invalidate();
		return this;
	}

	/** Whether a cut-short line shows its full text as a tooltip (on by default). */
	public DsLabel truncate(boolean tooltip) {
		this.tooltipWhenCut = tooltip;
		return this;
	}

	/**
	 * Decorative names in narrow cards (direction A): when the line is too long it is clipped and fades out over its last 24 px
	 * into {@code background} (the colour behind the label, read each frame so it follows the theme), never "…". Null goes back
	 * to cutting short with "…".
	 */
	public DsLabel fade(java.util.function.@org.jspecify.annotations.Nullable IntSupplier background) {
		this.fadeOver = background;
		return this;
	}

	public DsLabel align(Label.Align align) {
		this.align = align;
		return this;
	}

	public void setText(String text) {
		if (!text.equals(line.text())) {
			line.set(text);
			wrap.set(text);
			invalidate();
		}
	}

	public String text() {
		return line.text();
	}

	/** Sets the colour (a role from {@link DsTheme}, read when set: call each frame for theme-following text, or use a role). */
	public void setColor(int argb) {
		this.color = argb;
		this.ink = null;
	}

	public void setInk(DsInk ink) {
		this.ink = ink;
	}

	@Override
	public float prefWidth() {
		Canvas c = measure();
		return (float) Math.ceil(c.width(line) / c.unitScale());
	}

	@Override
	public float prefHeight(float width) {
		if (wraps && width > 0) {
			return wrap.height(measure(), width);
		}
		return DsType.lineHeight(line.face());
	}

	@Override
	public boolean interactive() {
		return cut && tooltipWhenCut;
	}

	@Override
	protected void paint(Canvas c) {
		if (ink != null) {
			color = ink.argb();
		}
		if (wraps) {
			wrap.paint(c, x, y, w, color);
			return;
		}
		boolean over = DsPaint.overflows(c, line, w);
		if (over != cut) {
			cut = over;
			tooltip(over && tooltipWhenCut ? line.text() : null);
		}
		float cy = y + h / 2;
		if (over && fadeOver != null) {
			paintFaded(c, cy, fadeOver.getAsInt());
			return;
		}
		switch (align) {
			case CENTER -> DsPaint.textCentered(c, line, x + w / 2, cy, w, color);
			case RIGHT -> DsPaint.textRight(c, line, x + w, cy, w, color);
			default -> DsPaint.text(c, line, x, cy, w, color);
		}
	}

	/** The whole line clipped to the label, its last {@link #FADE} units fading into {@code bg} (whole-pixel strips, nothing allocated). */
	private void paintFaded(Canvas c, float cy, int bg) {
		int x0 = c.px(x);
		int x1 = c.px(x + w);
		int y0 = c.px(y - h);
		int y1 = c.px(y + 2 * h);
		if ((bg >>> 24) < 0xFF) {
			paintFadedClear(c, cy, x0, y0, x1, y1);
			return;
		}
		c.pushClip(x0, y0, x1, y1);
		try {
			DsPaint.text(c, line, x, cy, 1.0E6F, color);
			int fw = Math.min(x1 - x0, c.px(FADE));
			int ty0 = c.px(y);
			int ty1 = c.px(y + h);
			for (int i = 0; i < fw; i++) {
				c.fill(x1 - fw + i, ty0, x1 - fw + i + 1, ty1, DsTheme.alpha(bg, (i + 1.0F) / fw));
			}
		} finally {
			c.popClip();
		}
	}

	/**
	 * The fade over a see-through background (glass): painting the background over the words would show as a darker patch, so
	 * the words themselves fade, in whole-pixel strips of falling alpha across the last {@link #FADE} units.
	 */
	private void paintFadedClear(Canvas c, float cy, int x0, int y0, int x1, int y1) {
		int fw = Math.min(x1 - x0, c.px(FADE));
		int solidEnd = x1 - fw;
		if (solidEnd > x0) {
			c.pushClip(x0, y0, solidEnd, y1);
			try {
				DsPaint.text(c, line, x, cy, 1.0E6F, color);
			} finally {
				c.popClip();
			}
		}
		// At most 12 strips (12 more text draws), each at least a pixel wide.
		int strips = Math.max(1, Math.min(12, fw));
		for (int i = 0; i < strips; i++) {
			int sx0 = solidEnd + fw * i / strips;
			int sx1 = solidEnd + fw * (i + 1) / strips;
			if (sx1 <= sx0) {
				continue;
			}
			c.pushClip(sx0, y0, sx1, y1);
			try {
				DsPaint.text(c, line, x, cy, 1.0E6F, DsTheme.alpha(color, 1 - (i + 0.5F) / strips));
			} finally {
				c.popClip();
			}
		}
	}
}
