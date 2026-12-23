package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.platform.KeyInput;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.Node;
import org.jspecify.annotations.Nullable;

/**
 * A segmented control: options side by side in a well (3 px inset); the selected one sits on the strongest surface and slides
 * there over {@link DsMotion#BASE}. Left/Right change it. Silent. Optional icons before the labels.
 */
public class DsSegmented extends Node {
	@FunctionalInterface
	public interface Listener {
		void selected(int index);
	}

	private final TextLine[] labels;
	private DsIcon @Nullable [] icons;
	private int selected;
	private final @Nullable Listener listener;
	private final DsMotion.Tween slide;
	private float[] starts = new float[0];
	private float segmentsFor = -1;
	private int hoverIndex = -1;

	public DsSegmented(String[] options, int selected, @Nullable Listener listener) {
		this.labels = new TextLine[options.length];
		for (int i = 0; i < options.length; i++) {
			labels[i] = new TextLine(DsType.LABEL, options[i]);
		}
		this.selected = Math.max(0, Math.min(options.length - 1, selected));
		this.listener = listener;
		this.slide = new DsMotion.Tween(this.selected).inOut();
		this.h = Ds.H_SM;
	}

	public DsSegmented icons(DsIcon @Nullable [] icons) {
		this.icons = icons;
		invalidate();
		return this;
	}

	public int selected() {
		return selected;
	}

	public void setSelected(int index) {
		if (index >= 0 && index < labels.length) {
			selected = index;
			slide.snap(index);
		}
	}

	@Override
	public boolean interactive() {
		return true;
	}

	@Override
	public boolean focusable() {
		return true;
	}

	@Override
	public float prefWidth() {
		Canvas c = measure();
		float total = 0;
		for (int i = 0; i < labels.length; i++) {
			total += segmentWidth(c, i);
		}
		return (float) Math.ceil(total + 2 * inset());
	}

	private float segmentWidth(Canvas c, int i) {
		float icon = icons != null && i < icons.length && icons[i] != null ? Ds.ICON_SM + (labels[i].text().isEmpty() ? 0 : Ds.S8) : 0;
		return c.width(labels[i]) / c.unitScale() + icon + 2 * Ds.S16;
	}

	@Override
	public float prefHeight(float width) {
		return Ds.H_SM;
	}

	private static float inset() {
		return 1.5F;
	}

	@Override
	public String narration() {
		return withReason((accessibleName().isEmpty() ? "" : accessibleName() + ", ") + labels[selected].text() + ", " + (selected + 1)
			+ " of " + labels.length);
	}

	/**
	 * Each segment's left edge (from x) and width: every segment gets its own label's room (as {@link #prefWidth} asks), scaled
	 * to the width given, so a long option next to short ones is never cut. Recomputed when the width changes.
	 */
	private void segments(Canvas c) {
		if (starts.length == labels.length + 1 && segmentsFor == w) {
			return;
		}
		float[] natural = new float[labels.length];
		float total = 0;
		for (int i = 0; i < labels.length; i++) {
			natural[i] = segmentWidth(c, i);
			total += natural[i];
		}
		float room = w - 2 * inset();
		float scale = total > 0 ? room / total : 1;
		starts = new float[labels.length + 1];
		float at = inset();
		for (int i = 0; i < labels.length; i++) {
			starts[i] = at;
			at += total > 0 ? natural[i] * scale : room / labels.length;
		}
		starts[labels.length] = at;
		segmentsFor = w;
	}

	private int indexAt(float mx) {
		segments(measure());
		float rel = mx - x;
		for (int i = 0; i < labels.length; i++) {
			if (rel < starts[i + 1]) {
				return Math.max(0, i);
			}
		}
		return labels.length - 1;
	}

	@Override
	public boolean mouseDown(float mx, float my, int button) {
		if (button != Kit.LEFT_BUTTON) {
			return false;
		}
		choose(indexAt(mx));
		return true;
	}

	@Override
	public boolean keyDown(KeyInput event) {
		if (event.isLeft() && selected > 0) {
			choose(selected - 1);
			return true;
		}
		if (event.isRight() && selected < labels.length - 1) {
			choose(selected + 1);
			return true;
		}
		return false;
	}

	private void choose(int index) {
		if (!enabled() || index == selected) {
			return;
		}
		selected = index;
		slide.to(index, DsMotion.BASE);
		if (listener != null) {
			listener.selected(index);
		}
		if (screen() != null) {
			screen().announce(this);
		}
	}

	@Override
	protected void paint(Canvas c) {
		float r = Ds.rControl();
		DsPaint.surface(c, x, y, w, h, r, DsTheme.WELL, DsTheme.LINE);
		float in = inset();
		segments(c);
		// The thumb slides between segments of different widths: its edges ease from one segment's to the next's.
		float at = Math.max(0, Math.min(labels.length - 1, slide.value()));
		int from = Math.min(labels.length - 1, (int) Math.floor(at));
		int to = Math.min(labels.length - 1, from + 1);
		float t = at - from;
		float tx = starts[from] + (starts[to] - starts[from]) * t;
		float tw = (starts[from + 1] - starts[from]) + ((starts[to + 1] - starts[to]) - (starts[from + 1] - starts[from])) * t;
		DsPaint.surface(c, x + tx, y + in, tw, h - 2 * in, Math.max(1, r - in), DsTheme.SURFACE_4, DsTheme.LINE_STRONG);
		hoverIndex = hovered() && screen() != null ? indexAt(screen().mouseX()) : -1;
		for (int i = 0; i < labels.length; i++) {
			float sx = x + starts[i];
			float seg = starts[i + 1] - starts[i];
			boolean on = i == selected;
			if (!on && i == hoverIndex && enabled()) {
				DsPaint.surface(c, sx, y + in, seg, h - 2 * in, Math.max(1, r - in), DsTheme.HOVER, 0);
			}
			int ink = !enabled() ? DsTheme.TEXT_4 : on ? DsTheme.TEXT : i == hoverIndex ? DsTheme.TEXT_2 : DsTheme.TEXT_3;
			DsIcon icon = icons != null && i < icons.length ? icons[i] : null;
			float textW = Math.min(DsPaint.width(c, labels[i]), seg - Ds.S8);
			float group = textW + (icon != null ? Ds.ICON_SM + (textW > 0 ? Ds.S8 : 0) : 0);
			float left = sx + (seg - group) / 2;
			if (icon != null) {
				DsIcons.drawCentered(c, icon, left + Ds.ICON_SM / 2, y + h / 2, Ds.ICON_SM, ink);
				left += Ds.ICON_SM + (textW > 0 ? Ds.S8 : 0);
			}
			DsPaint.text(c, labels[i], left, y + h / 2, seg - Ds.S8, ink);
		}
		DsPaint.focusRing(c, x, y, w, h, r, focus);
	}
}
