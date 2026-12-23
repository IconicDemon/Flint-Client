package com.flintclient.client.control.rshift;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ScrollView;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsMotion;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsScroll;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsTopBar;
import org.jspecify.annotations.Nullable;

/**
 * The Library's detail sheet ({@link LibraryDetail}) at the right of the page: it starts under the top bar (the bar's X stays
 * the one close control of the screen), keeps 24 px of padding on both sides, and is as tall as what it shows (up to the
 * window's bottom, then its content scrolls), so there is never an idle panel under the content. Its own close button sits at
 * the top right of the sheet. Opens like the kit's sheet: a fade and 6 units in from the right over {@link DsMotion#PANEL} on
 * the theme's scrim; a click outside it, Esc or its X closes it.
 */
final class LibrarySheet extends Node {
	private static final float PAD = Ds.S24;
	private final DsIconButton closeButton;
	private final DsScroll scroll;
	private final Node content;
	private final DsMotion.Tween appear = new DsMotion.Tween(0);
	private final float sheetW;
	private final @Nullable Runnable onClose;
	private float sx;
	private float sy;
	private float sw;
	private float sh;
	private float opacityBefore = 1;

	LibrarySheet(Node content, float width, @Nullable Runnable onClose) {
		this.content = content;
		this.sheetW = width;
		this.onClose = onClose;
		// A sheet taller than the window scrolls, its content fading out at the edge with more beyond.
		this.scroll = add(new DsScroll(content));
		this.closeButton = add(new DsIconButton(DsIcon.X, "Close", this::close).kind(DsButton.Kind.GHOST));
	}

	void open(KitScreen screen) {
		appear.entryCurve().snap(0);
		appear.to(1, DsMotion.PANEL);
		screen.showModal(this);
	}

	void close() {
		KitScreen s = screen();
		if (s != null) {
			s.closeModal(this);
		}
		if (onClose != null) {
			onClose.run();
		}
	}

	/** The sheet's left edge (notices on the page centre on what it leaves showing). */
	float left() {
		return sx;
	}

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
		if (button == Kit.LEFT_BUTTON && (mx < sx || my < sy || my > sy + sh)) {
			close();
		}
		return false;
	}

	@Override
	protected void layout() {
		sw = Math.min(sheetW, w - Ds.S32);
		sx = x + w - sw;
		sy = y + DsTopBar.HEIGHT;
		float room = y + h - sy;
		float inner = sw - 2 * PAD;
		// The close button shares the header row's top; the content's header leaves room for it.
		float want = PAD + content.prefHeight(inner) + PAD;
		sh = Math.min(room, want);
		// The view always has the bar's gutter in the right padding: the content is laid out exactly {@code inner} wide, the
		// width it was measured at (a view only {@code inner} wide would lay it out a gutter narrower, wrap a line more than
		// measured and scroll a sheet that fits), and the text keeps 24 px from the edge whether or not it scrolls.
		scroll.setBounds(sx + PAD, sy + PAD, inner + ScrollView.GUTTER, sh - 2 * PAD);
		float cb = Ds.H_MD;
		closeButton.setBounds(sx + sw - PAD - cb + Ds.S4, sy + PAD - Ds.S4, cb, cb);
	}

	@Override
	protected void paint(Canvas c) {
		float t = appear.value();
		opacityBefore = c.opacity();
		c.setOpacity(opacityBefore * t);
		c.pushOffset(c.px(DsMotion.rise(t)), 0);
		DsPaint.elevation(c, sx, sy, sw, sh, 0, 3);
		DsPaint.surface(c, sx, sy, sw + 1, sh, 0, DsTheme.SURFACE_2, DsTheme.LINE_STRONG);
	}

	@Override
	protected void paintOver(Canvas c) {
		c.popOffset();
		c.setOpacity(opacityBefore);
	}
}
