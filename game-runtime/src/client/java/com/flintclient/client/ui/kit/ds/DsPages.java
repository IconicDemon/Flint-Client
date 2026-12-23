package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Node;
import org.jspecify.annotations.Nullable;

/**
 * The page area under a {@link DsTopBar}: one page at a time, filling it. A page change is instant and smooth (owner 12-21): the
 * new page is laid out and takes input on the press frame and fades in over {@link DsMotion#PAGE_IN} (ease-out cubic), sliding
 * {@link DsMotion#PAGE_SLIDE} units in from the side the tabs moved toward (or rising {@link DsMotion#RISE} when there is no side),
 * starting {@link DsMotion#PAGE_IN_FROM} in; the old page is gone on the press frame (a fade-through: two pages' text are never
 * drawn over each other), never a wait. Under reduced motion
 * ("Menu animations" off) the change is instant. Keep each page's node and show it again (no rebuild per change); nothing is
 * allocated per frame.
 */
public class DsPages extends Node {
	/** The new page's fade and slide (kept for callers of the older names). */
	public static final int IN_MILLIS = DsMotion.PAGE_IN;
	/** When the new page starts after the old one began to leave: at once. */
	public static final int IN_DELAY = 0;

	private @Nullable Node current;
	private @Nullable Node leaving;
	private final DsMotion.Tween in = new DsMotion.Tween(1).cubic();
	private final DsMotion.Tween out = new DsMotion.Tween(0).cubic();
	/** -1 the new page comes from the left, +1 from the right, 0 it rises. */
	private int dir;
	private final float[] shift = new float[2];

	/** Shows {@code page} (added here the first time), the page change from the current one; the first page shows at once. */
	public DsPages show(Node page) {
		return show(page, current != null);
	}

	/** {@link #show(Node)}, or at once when {@code animate} is false (restoring a page, a deep link). */
	public DsPages show(Node page, boolean animate) {
		return show(page, animate, 0);
	}

	/**
	 * {@link #show(Node, boolean)}; {@code direction} is where the new page lies from the old one: +1 to the right (a later tab,
	 * deeper in), -1 to the left (an earlier tab, back), 0 neither (it rises).
	 */
	public DsPages show(Node page, boolean animate, int direction) {
		if (page == current) {
			return this;
		}
		Node old = current;
		Node gone = leaving;
		if (gone != null && gone != page) {
			gone.setVisible(false);
			gone.setInert(false);
		}
		leaving = null;
		if (page.parent() != this) {
			add(page);
		}
		page.setVisible(true);
		page.setInert(false);
		current = page;
		dir = Integer.signum(direction);
		if (old != null && animate && !DsMotion.reduced()) {
			// A fade-through: the press frame already shows the change, the old page gone at once (never text over text, review
			// 12-22) and the new one 45 % in with its slide that far along.
			if (DsMotion.pageOutDrawn()) {
				leaving = old;
				old.setInert(true);
				out.snap(DsMotion.PAGE_OUT_FROM);
				out.to(0, DsMotion.PAGE_OUT);
			} else {
				old.setVisible(false);
				out.snap(0);
			}
			in.snap(DsMotion.PAGE_IN_FROM);
			in.to(1, DsMotion.PAGE_IN);
		} else {
			if (old != null) {
				old.setVisible(false);
			}
			out.snap(0);
			in.snap(1);
		}
		invalidate();
		return this;
	}

	/** The page shown (or coming in), or null before the first {@link #show}. */
	public @Nullable Node current() {
		return current;
	}

	/** True while a page change is still moving (QA and tests). */
	public boolean moving() {
		return leaving != null || !in.done();
	}

	@Override
	protected void layout() {
		for (int i = 0; i < childCount(); i++) {
			child(i).setBounds(x, y, w, h);
		}
	}

	/**
	 * The new page is drawn as a fading layer ({@link Canvas#pushLayer}): the game's own pictures on it (the player, items, faces)
	 * fade with it where the game's GUI renderer takes an alpha ({@code render.GuiFade}: 1.21.10 and newer), else they appear once
	 * it is 90 % there.
	 */
	@Override
	protected void paintChildren(Canvas c) {
		Node gone = leaving;
		if (gone != null) {
			float o = DsMotion.reduced() ? 0 : out.value();
			if (o <= 0.001F || out.done()) {
				gone.setVisible(false);
				gone.setInert(false);
				leaving = null;
			} else {
				c.pushLayer(o);
				try {
					paintChild(c, gone);
				} finally {
					c.popLayer();
				}
			}
		}
		Node page = current;
		if (page != null) {
			float t = DsMotion.reduced() ? 1 : in.value();
			if (t >= 1) {
				paintChild(c, page);
			} else {
				DsMotion.pageShift(t, dir, shift);
				c.pushLayer(t);
				c.pushOffset(c.px(shift[0]), c.px(shift[1]));
				try {
					paintChild(c, page);
				} finally {
					c.popOffset();
					c.popLayer();
				}
			}
		}
	}
}
