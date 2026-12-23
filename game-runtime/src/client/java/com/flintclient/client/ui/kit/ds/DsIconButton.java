package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Pressable;
import org.jspecify.annotations.Nullable;

/**
 * A square icon button. Its tooltip is required: the label it shows on hover and to the narrator (never an unlabelled icon).
 * Ghost by default (no fill until hovered); secondary has the control fill; selected keeps the selected fill (a toggled tool).
 * An optional count badge sits at its top right.
 */
public class DsIconButton extends Pressable {
	private DsIcon icon;
	private DsButton.Kind kind = DsButton.Kind.GHOST;
	private DsButton.Size size = DsButton.Size.MD;
	private boolean selected;
	private int badge;
	/** The count badge's height (22 px at 1080p): a caption line ({@link DsType#lineHeight}). */
	static final float COUNT_H = 11;
	private final TextLine badgeText = new TextLine(DsType.CAPTION, "");

	public DsIconButton(DsIcon icon, String tooltip, @Nullable Runnable action) {
		super(action);
		this.icon = icon;
		tooltip(tooltip);
		name(tooltip);
		this.w = size.height;
		this.h = size.height;
	}

	public DsIconButton kind(DsButton.Kind kind) {
		this.kind = kind;
		return this;
	}

	public DsIconButton size(DsButton.Size size) {
		this.size = size;
		this.w = size.height;
		this.h = size.height;
		invalidate();
		return this;
	}

	public DsIconButton selected(boolean on) {
		this.selected = on;
		return this;
	}

	public boolean isSelected() {
		return selected;
	}

	public DsIconButton setIcon(DsIcon icon) {
		this.icon = icon;
		return this;
	}

	/** A count at the top right (0 hides it; over 99 shows 99+). */
	public DsIconButton badge(int count) {
		if (count != badge) {
			badge = count;
			badgeText.set(count > 99 ? "99+" : Integer.toString(count));
		}
		return this;
	}

	@Override
	public float prefWidth() {
		return size.height;
	}

	@Override
	public float prefHeight(float width) {
		return size.height;
	}

	@Override
	public String narration() {
		return withReason(accessibleName() + (selected ? ", selected" : "") + ", button");
	}

	@Override
	protected void paint(Canvas c) {
		boolean on = enabled();
		float hv = on ? hover : 0;
		int fill;
		int border = 0;
		if (kind == DsButton.Kind.SECONDARY) {
			fill = DsTheme.mix(DsTheme.SURFACE_3, DsTheme.SURFACE_4, hv);
			border = DsTheme.LINE_STRONG;
		} else {
			fill = DsTheme.mix(DsTheme.alpha(DsTheme.HOVER, 0), DsTheme.HOVER, hv);
		}
		if (selected) {
			fill = DsTheme.SELECTED;
			border = DsTheme.LINE_FOCUS;
		}
		if (on && press > 0) {
			fill = DsTheme.mix(fill, DsTheme.PRESS, press);
		}
		float r = Ds.rControl();
		DsPaint.surface(c, x, y, w, h, r, fill, border);
		int ink = !on ? DsTheme.TEXT_4 : selected ? DsTheme.TEXT : DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, Math.max(hv, focus));
		float iconSize = size == DsButton.Size.SM ? Ds.ICON_16 : Ds.ICON_20;
		paintIcon(c, x + w / 2, y + h / 2, iconSize, ink);
		if (badge > 0) {
			float bh = COUNT_H;
			float bw = Math.max(bh, DsPaint.width(c, badgeText) + Ds.S8);
			float bx = x + w - bw * 0.6F;
			float by = y - bh * 0.3F;
			// The count is the kit's accent-outline chip, laid on the page so the button's corner doesn't show through.
			DsChipFace.ACCENT.paintOn(c, bx, by, bw, bh, 0, DsTheme.BG);
			DsPaint.textCentered(c, badgeText, bx + bw / 2, by + bh / 2, 0, DsChipFace.ACCENT.ink(0));
		}
		DsPaint.focusRing(c, x, y, w, h, r, focus);
	}

	/** The icon centred on ({@code cx}, {@code cy}), {@code size} units, in {@code ink}; a button with its own pixel art overrides it. */
	protected void paintIcon(Canvas c, float cx, float cy, float size, int ink) {
		DsIcons.drawCentered(c, icon, cx, cy, size, ink);
	}
}
