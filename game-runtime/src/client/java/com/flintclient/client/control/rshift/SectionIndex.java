package com.flintclient.client.control.rshift;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.List;

/**
 * A mod page's "On this page" index (the left column, shown from four sections up): each section's title; a click scrolls to
 * that section, and the section in view is highlighted as the page scrolls. Silent (it moves within one page). Text only, from
 * the kit's tokens; the current item has the selected fill, others light up on hover (colour only, nothing moves).
 */
final class SectionIndex extends Node {
	@FunctionalInterface
	interface Listener {
		void go(int section);
	}

	private final TextLine caption = DsType.line(DsType.BODY, "On this page");
	private final List<Item> items = new ArrayList<>();
	private final Listener listener;
	private int current;

	SectionIndex(Listener listener) {
		this.listener = listener;
		name("On this page");
	}

	/** One item per section title, with its count. */
	void set(List<String> titles, int[] counts) {
		clearChildren();
		items.clear();
		for (int i = 0; i < titles.size(); i++) {
			int at = i;
			Item item = add(new Item(titles.get(i), counts[i], () -> listener.go(at)));
			items.add(item);
		}
		invalidate();
	}

	/** Updates section {@code i}'s count (a list the player adds to grew). */
	void count(int i, int n) {
		if (i >= 0 && i < items.size()) {
			items.get(i).count(n);
		}
	}

	/** Highlights section {@code i} (the one in view). */
	void current(int i) {
		current = i;
	}

	/** The section highlighted now. */
	int current() {
		return current;
	}

	int size() {
		return items.size();
	}

	@Override
	public float prefHeight(float width) {
		return DsType.lineHeight(DsType.BODY) + Ds.S12 + items.size() * Ds.H_MD;
	}

	@Override
	protected void layout() {
		float cy = y + DsType.lineHeight(DsType.BODY) + Ds.S12;
		for (Item item : items) {
			item.setBounds(x, cy, w, Ds.H_MD);
			cy += Ds.H_MD;
		}
	}

	@Override
	protected void paint(Canvas c) {
		DsPaint.text(c, caption, x + Ds.S12, y + DsType.lineHeight(DsType.BODY) / 2, w - Ds.S12, DsTheme.TEXT_3);
		for (int i = 0; i < items.size(); i++) {
			items.get(i).selected = i == current;
		}
	}

	/** One section's entry: its title (the count stays for its spoken name only). */
	private static final class Item extends Pressable {
		private final TextLine label;
		private final TextLine count;
		private int n;
		boolean selected;

		Item(String title, int n, Runnable action) {
			super(action);
			this.label = DsType.line(DsType.LABEL, title);
			this.count = DsType.line(DsType.CAPTION, Integer.toString(n));
			this.n = n;
			name(title + ", " + (n == 1 ? "1 setting" : n + " settings"));
		}

		void count(int value) {
			if (value != n) {
				n = value;
				count.set(Integer.toString(value));
			}
		}

		@Override
		public String narration() {
			return withReason(accessibleName() + (selected ? ", in view" : "") + ", link");
		}

		@Override
		protected void paint(Canvas c) {
			// The mods sidebar's own selection: its soft fill and the short bar at the left edge.
			if (selected) {
				DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.ACCENT_SOFT, 0);
				DsPaint.surface(c, x, y + 6, 1, h - 12, 0.5F, DsTheme.ACCENT_MARK, 0);
			} else if (hover > 0.01F || press > 0.01F) {
				DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.alpha(press > 0.01F ? DsTheme.PRESS : DsTheme.HOVER, Math.max(hover, press)), 0);
			}
			// The title only: no count (r1 review: noise).
			float cy = y + h / 2;
			DsPaint.text(c, label, x + Ds.S12, cy, w - 2 * Ds.S12, selected ? DsTheme.TEXT : DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, hover));
			DsPaint.focusRing(c, x, y, w, h, Ds.rControl(), focus);
		}
	}
}
