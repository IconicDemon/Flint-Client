package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import org.jspecify.annotations.Nullable;

/**
 * A panel that opens from a control (a dropdown's menu, a picker): over everything but without a scrim, below its anchor (or
 * above when there is no room), never past the screen's edges. A click outside or Esc closes it; it fades in and drops 2 units
 * over {@link DsMotion#BASE}. Shown with {@link #open}; the content is one node sized to {@link #contentWidth}.
 */
public class DsPopover extends Node {
	private final Node anchor;
	private final Node content;
	private final DsMotion.Tween appear = new DsMotion.Tween(0);
	private float contentW;
	/** The least room under its anchor a scrolling popover still opens into (units; else the side with more room). */
	private static final float MIN_SCROLL_ROOM = 120;
	private @Nullable Runnable onClose;
	private float px;
	private float py;
	private float pw;
	private float ph;
	private float opacityBefore = 1;
	private boolean alignEnd;

	public DsPopover(Node anchor, Node content, float contentWidth) {
		this.anchor = anchor;
		this.content = content;
		this.contentW = contentWidth;
		add(content);
	}

	public DsPopover onClose(@Nullable Runnable action) {
		this.onClose = action;
		return this;
	}

	/** Lines its right edge up with the anchor's (a menu from a control at a page's right edge), instead of its left. */
	public DsPopover alignEnd() {
		return alignEnd(true);
	}

	/** Lines its right edge up with the anchor's (a ⋯ menu at a row's end), instead of its left edge. */
	public DsPopover alignEnd(boolean on) {
		alignEnd = on;
		invalidate();
		return this;
	}

	public float contentWidth() {
		return contentW;
	}

	/** Shows it on {@code screen} (the anchor's). */
	public void open(KitScreen screen) {
		appear.entryCurve().snap(0);
		appear.to(1, DsMotion.BASE);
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

	/** Closing: fades out over {@link DsMotion#FAST}, ease-in, taking no input. */
	@Override
	public boolean modalLeave() {
		appear.exitCurve().to(0, DsMotion.FAST);
		return true;
	}

	@Override
	public boolean modalGone() {
		return appear.done();
	}

	@Override
	public int modalScrim() {
		return 0;
	}

	@Override
	public boolean interactive() {
		return true;
	}

	@Override
	protected void layout() {
		float pad = Ds.S8;
		pw = contentW + 2 * Ds.S4;
		ph = content.prefHeight(contentW) + 2 * Ds.S4;
		// Left edge on the anchor's, or its right edge when asked (alignEnd) or when the left edge would run past the window (a
		// dropdown's usual flip, so a menu from a control near the right stays over its own card instead of hanging off it).
		float start = alignEnd || anchor.x() + pw > x + w - Ds.S8 ? anchor.right() - pw : anchor.x();
		px = Math.max(Ds.S8, Math.min(start, x + w - pw - Ds.S8));
		float below = anchor.bottom() + Ds.S4;
		// Never over the screen's top bar (fit review 12-22: the Mods Filter flipped up over the tabs at 1280 x 720 Large).
		KitScreen s = screen();
		float top = y + pad + (s != null ? s.topBarBottom() : 0);
		float roomBelow = y + h - pad - below;
		float roomAbove = anchor.y() - Ds.S4 - top;
		if (ph <= roomBelow) {
			py = below;
		} else if (ph <= roomAbove) {
			py = anchor.y() - Ds.S4 - ph;
		} else if (content instanceof com.flintclient.client.ui.kit.ScrollView) {
			// Too tall for either side: it opens downward (upward only when there is far more room there) and scrolls.
			boolean down = roomBelow >= MIN_SCROLL_ROOM || roomBelow >= roomAbove;
			ph = Math.max(Ds.S32, down ? roomBelow : roomAbove);
			py = down ? below : anchor.y() - Ds.S4 - ph;
		} else {
			py = Math.max(top, anchor.y() - Ds.S4 - ph);
		}
		content.setBounds(px + Ds.S4, py + Ds.S4, contentW, ph - 2 * Ds.S4);
	}

	@Override
	public boolean mouseDown(float mx, float my, int button) {
		if (mx < px || my < py || mx >= px + pw || my >= py + ph) {
			close();
		}
		return false;
	}

	@Override
	public boolean modalEscape() {
		close();
		return true;
	}

	@Override
	protected void paint(Canvas c) {
		float t = appear.value();
		opacityBefore = c.opacity();
		c.setOpacity(opacityBefore * t);
		// The menu and its items come down 4 px together (none under reduced motion).
		c.pushOffset(0, -c.px(DsMotion.rise(t) / 2));
		float r = Ds.rCard();
		DsPaint.elevation(c, px, py, pw, ph, r, 2);
		DsPaint.surface(c, px, py, pw, ph, r, DsTheme.solid(DsTheme.SURFACE_3), DsTheme.LINE_STRONG);
	}

	@Override
	protected void paintOver(Canvas c) {
		c.popOffset();
		c.setOpacity(opacityBefore);
	}

}
