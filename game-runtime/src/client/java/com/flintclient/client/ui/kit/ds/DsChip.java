package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Pressable;
import org.jspecify.annotations.Nullable;

/**
 * A filter chip (28 px high, 8 px corners): an optional icon, the label and an optional count. At rest it is the neutral chip; selected,
 * it eases to the accent-outline chip (never an accent block). The kit has only these two chip faces ({@link DsChipFace}). A press
 * toggles it and tells the listener. Silent.
 */
public class DsChip extends Pressable {
	@FunctionalInterface
	public interface Listener {
		void changed(boolean selected);
	}

	public static final float HEIGHT = DsChipFace.HEIGHT;
	private final TextLine label;
	private final TextLine count = new TextLine(DsType.CAPTION, "");
	private @Nullable DsIcon icon;
	private boolean selected;
	private boolean showCount;
	private final @Nullable Listener listener;
	private float sel;

	public DsChip(String label, boolean selected, @Nullable Listener listener) {
		super(null);
		this.label = new TextLine(DsType.LABEL, label);
		this.selected = selected;
		this.sel = selected ? 1 : 0;
		this.listener = listener;
		this.h = HEIGHT;
		name(label);
	}

	public DsChip icon(@Nullable DsIcon value) {
		icon = value;
		invalidate();
		return this;
	}

	/** Shows {@code n} after the label (a result count); negative hides it. */
	public DsChip count(int n) {
		showCount = n >= 0;
		count.set(showCount ? Integer.toString(n) : "");
		invalidate();
		return this;
	}

	public boolean isSelected() {
		return selected;
	}

	public void setSelected(boolean value) {
		selected = value;
	}

	@Override
	public void activate() {
		if (!enabled()) {
			return;
		}
		selected = !selected;
		if (listener != null) {
			listener.changed(selected);
		}
	}

	@Override
	public float prefWidth() {
		Canvas c = measure();
		float s = c.unitScale();
		float wv = Ds.S24 + c.width(label) / s;
		if (icon != null) {
			wv += Ds.ICON_SM + Ds.S8;
		}
		if (showCount) {
			wv += Ds.S8 + c.width(count) / s;
		}
		return (float) Math.ceil(wv);
	}

	@Override
	public float prefHeight(float width) {
		return HEIGHT;
	}

	@Override
	public String narration() {
		return withReason(label.text() + (showCount ? ", " + count.text() : "") + (selected ? ", selected" : ", not selected"));
	}

	@Override
	protected void paint(Canvas c) {
		sel = DsMotion.hover(sel, selected);
		boolean on = enabled();
		float hv = on ? hover : 0;
		int fill = DsChipFace.mixFill(sel, hv);
		int border = DsChipFace.mixEdge(sel, hv);
		int ink = !on ? DsTheme.TEXT_4 : DsChipFace.mixInk(sel, hv);
		float r = DsChipFace.radius();
		DsPaint.surface(c, x, y, w, h, r, fill, border);
		float left = x + Ds.S12;
		float cy = y + h / 2;
		if (icon != null) {
			DsIcons.drawCentered(c, icon, left + Ds.ICON_SM / 2, cy, Ds.ICON_SM, ink);
			left += Ds.ICON_SM + Ds.S8;
		}
		DsPaint.text(c, label, left, cy, x + w - Ds.S12 - left + 1, ink);
		if (showCount) {
			DsPaint.textRight(c, count, x + w - Ds.S12, cy, w, on ? DsTheme.mix(DsTheme.TEXT_3, ink, sel) : DsTheme.TEXT_4);
		}
		DsPaint.focusRing(c, x, y, w, h, r, focus);
	}
}
