package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ScrollView;
import org.jspecify.annotations.Nullable;

/**
 * A side sheet: a panel at the right edge, the window's full height or from under the screen's top bar ({@link #top}),
 * (settings of a friend, an item's details) with a title, a close button and its content scrolling under them. It comes in 6
 * units from the right with a fade over {@link DsMotion#PANEL}, on the
 * theme's scrim; a click on the scrim, Esc or the close button closes it.
 */
public class DsSheet extends Node {
	private final DsLabel title;
	private final DsIconButton closeButton;
	private final ScrollView scroll;
	private final DsMotion.Tween appear = new DsMotion.Tween(0);
	private float sheetW = 200;
	/** Units from the window's top to the sheet's top (a top bar's height; 0: full height). */
	private float topInset;
	private @Nullable Runnable onClose;
	private float sx;
	private float sy;
	private float opacityBefore = 1;

	public DsSheet(String title, Node content) {
		this.title = add(new DsLabel(DsType.TITLE, title, DsInk.TEXT));
		this.closeButton = add(new DsIconButton(DsIcon.X, "Close", this::close));
		this.scroll = add(new DsScroll(content));
	}

	public DsSheet width(float units) {
		this.sheetW = units;
		invalidate();
		return this;
	}

	/**
	 * Starts the sheet {@code units} below the window's top: under a top bar ({@link DsTopBar#HEIGHT}), so the sheet never cuts
	 * through the bar's tabs; the scrim still dims the bar, and a click on it closes the sheet.
	 */
	public DsSheet top(float units) {
		this.topInset = Math.max(0, units);
		invalidate();
		return this;
	}

	public DsSheet onClose(@Nullable Runnable action) {
		this.onClose = action;
		return this;
	}

	public void open(KitScreen screen) {
		appear.entryCurve().snap(0);
		appear.to(1, DsMotion.PANEL);
		screen.showModal(this);
	}

	public void close() {
		KitScreen s = screen();
		if (s != null) {
			s.closeModal(this);
		}
		if (onClose != null) {
			onClose.run();
		}
	}

	/** Closing: fades out and slides back 8 px over {@link DsMotion#LEAVE}, ease-in, taking no input. */
	@Override
	public boolean modalLeave() {
		appear.exitCurve().to(0, DsMotion.LEAVE);
		return true;
	}

	@Override
	public boolean modalGone() {
		return appear.done();
	}

	@Override
	public int modalScrim() {
		return DsTheme.alpha(DsTheme.SCRIM, appear.value());
	}

	@Override
	public boolean modalEscape() {
		close();
		return true;
	}

	@Override
	public boolean interactive() {
		return true;
	}

	@Override
	public boolean mouseDown(float mx, float my, int button) {
		if (button == Kit.LEFT_BUTTON && (mx < sx || my < sy)) {
			close();
		}
		return false;
	}

	@Override
	protected void layout() {
		float sw = Math.min(sheetW, w - Ds.S32);
		sx = x + w - sw;
		// Under a top bar only while the window leaves the sheet room for its header and a few rows (else full height).
		sy = y + (h - topInset >= Ds.S64 * 4 ? topInset : 0);
		float sh = y + h - sy;
		float pad = Ds.S24;
		float head = Ds.H_LG + pad;
		title.setBounds(sx + pad, sy + pad, sw - 2 * pad - Ds.H_MD - Ds.S8, Ds.H_MD);
		closeButton.setBounds(sx + sw - pad - Ds.H_MD, sy + pad, Ds.H_MD, Ds.H_MD);
		// The content ends at the right pad, as it starts at the left one: the view reaches into the right pad by the scroll gutter
		// (DsScroll always keeps it), so the bar sits in the pad and the content's width is the same whether it scrolls or not;
		// under a top bar it ends 16 px above the bottom edge.
		float gutter = Math.min(com.flintclient.client.ui.kit.ScrollView.GUTTER, pad);
		scroll.setBounds(sx + pad, sy + head + Ds.S8, sw - 2 * pad + gutter, Math.max(0, sh - head - Ds.S8 - (sy > y ? Ds.S16 : pad)));
	}

	@Override
	protected void paint(Canvas c) {
		float t = appear.value();
		opacityBefore = c.opacity();
		c.setOpacity(opacityBefore * t);
		c.pushOffset(c.px(DsMotion.rise(t)), 0);
		float sh = y + h - sy;
		DsPaint.elevation(c, sx, sy, w - (sx - x), sh, 0, 3);
		DsPaint.surface(c, sx, sy, w - (sx - x), sh, 0, DsTheme.solid(DsTheme.SURFACE_1), 0);
		int x0 = c.px(sx);
		c.fill(x0, c.px(sy), x0 + DsPaint.hairline(c), c.px(y + h), DsTheme.LINE_STRONG);
		if (sy > y) {
			int y0 = c.px(sy);
			c.fill(x0, y0, c.px(x + w), y0 + DsPaint.hairline(c), DsTheme.LINE_STRONG);
		}
	}

	@Override
	protected void paintOver(Canvas c) {
		c.popOffset();
		c.setOpacity(opacityBefore);
	}
}
