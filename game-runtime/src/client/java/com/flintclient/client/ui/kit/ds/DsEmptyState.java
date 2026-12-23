package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Wrap;
import org.jspecify.annotations.Nullable;

/**
 * The empty, error and "nothing found" state: a round well with a 32 px icon (or none: text only, the owner's no-decoration rule), a 20 px title, one or two lines that say what to
 * do, and one action (plus an optional secondary). Centred in the space it is given. Never a lonely line of grey text.
 */
public class DsEmptyState extends Node {
	private final @Nullable DsIcon icon;
	private final DsLabel title;
	private final @Nullable Wrap text;
	private @Nullable DsButton action;
	private @Nullable DsButton secondary;
	private float top;

	public DsEmptyState(@Nullable DsIcon icon, String title, @Nullable String text) {
		this.icon = icon;
		this.title = add(new DsLabel(DsType.TITLE, title, DsInk.TEXT).align(com.flintclient.client.ui.kit.Label.Align.CENTER));
		this.text = text == null || text.isEmpty() ? null : new Wrap(DsType.BODY, text);
	}

	/** The one primary action ("Browse the Store", "Retry"). */
	public DsEmptyState action(String label, Runnable run) {
		if (action != null) {
			remove(action);
		}
		action = add(new DsButton(label, DsButton.Kind.PRIMARY, run));
		invalidate();
		return this;
	}

	public DsEmptyState secondary(String label, Runnable run) {
		if (secondary != null) {
			remove(secondary);
		}
		secondary = add(new DsButton(label, DsButton.Kind.SECONDARY, run));
		invalidate();
		return this;
	}

	private static final float WELL = 32;
	/** The text's measure: about the same words per line as before the 12-20 type ramp. */
	private static final float TEXT_W = 264;

	/** The icon's well and the space under it, or nothing without an icon. */
	private float lead() {
		return icon != null ? WELL + Ds.S16 : 0;
	}

	private float contentHeight(float width) {
		float tw = Math.min(TEXT_W, width);
		float hgt = lead() + DsType.lineHeight(DsType.TITLE);
		if (text != null) {
			hgt += Ds.S4 + text.height(measure(), tw);
		}
		if (action != null || secondary != null) {
			hgt += Ds.S24 + Ds.H_MD;
		}
		return hgt;
	}

	@Override
	public float prefHeight(float width) {
		return contentHeight(width) + 2 * Ds.S32;
	}

	@Override
	protected void layout() {
		float ch = contentHeight(w);
		top = y + Math.max(Ds.S16, (h - ch) / 2);
		float cy = top + lead();
		float lh = DsType.lineHeight(DsType.TITLE);
		title.setBounds(x + Ds.S16, cy, w - 2 * Ds.S16, lh);
		cy += lh;
		if (text != null) {
			cy += Ds.S4 + text.height(measure(), Math.min(TEXT_W, w));
		}
		float aw = action != null ? action.prefWidth() : 0;
		float sw = secondary != null ? secondary.prefWidth() : 0;
		float total = aw + sw + (aw > 0 && sw > 0 ? Ds.S8 : 0);
		float bx = x + (w - total) / 2;
		cy += Ds.S24;
		if (secondary != null) {
			secondary.setBounds(bx, cy, sw, Ds.H_MD);
			bx += sw + Ds.S8;
		}
		if (action != null) {
			action.setBounds(bx, cy, aw, Ds.H_MD);
		}
	}

	@Override
	protected void paint(Canvas c) {
		float cx = x + w / 2;
		// Direction A: the icon sits in a rounded-square well.
		DsIcon glyph = icon;
		if (glyph != null) {
			DsPaint.surface(c, cx - WELL / 2, top, WELL, WELL, Ds.rCard(), DsTheme.WELL, DsTheme.LINE);
			DsIcons.drawCentered(c, glyph, cx, top + WELL / 2, Ds.ICON_LG, DsTheme.TEXT_3);
		}
		if (text != null) {
			float tw = Math.min(TEXT_W, w);
			java.util.List<com.flintclient.client.render.TextLine> lines = text.lines(c, Math.max(1, c.px(tw)));
			float pitch = text.lineHeight();
			float ty = title.bottom() + Ds.S4;
			for (int i = 0; i < lines.size(); i++) {
				com.flintclient.client.render.TextLine line = lines.get(i);
				int center = c.px(ty + pitch * i + pitch / 2);
				c.textCentered(line, c.px(cx), c.baselineFor(line, center), DsTheme.TEXT_3);
			}
		}
	}
}
