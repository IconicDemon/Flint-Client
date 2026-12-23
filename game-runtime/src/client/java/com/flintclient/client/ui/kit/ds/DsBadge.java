package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import org.jspecify.annotations.Nullable;

/**
 * A small tag (24 px): "New", "3 in 1", "20% off", "Live", "Equipped", a Merit price. Sentence case, never shouting capitals.
 * Only two kinds are chips, drawn by the kit's two chip faces ({@link DsChipFace}): NEUTRAL ("3 in 1") and ACCENT ("New",
 * accent outline). Every other kind is plain text in its meaning's colour, with no box: SUCCESS (a real state: "Live",
 * "Equipped") in the accent's text, WARNING and DANGER in theirs, MERIT with the filled sparkle before it.
 */
public class DsBadge extends Node {
	public enum Kind {
		NEUTRAL,
		ACCENT,
		SUCCESS,
		WARNING,
		DANGER,
		MERIT;

		/** The chip face this kind is drawn with, or null: plain text. */
		public @Nullable DsChipFace face() {
			return switch (this) {
				case NEUTRAL -> DsChipFace.NEUTRAL;
				case ACCENT -> DsChipFace.ACCENT;
				default -> null;
			};
		}

		/** The kind's words (and icon). */
		public int ink() {
			return switch (this) {
				case NEUTRAL -> DsChipFace.NEUTRAL.ink(0);
				case ACCENT -> DsChipFace.ACCENT.ink(0);
				case SUCCESS -> DsTheme.SUCCESS;
				case WARNING -> DsTheme.WARNING;
				case DANGER -> DsTheme.DANGER;
				case MERIT -> DsTheme.MERIT;
			};
		}
	}

	public static final float HEIGHT = DsChipFace.TAG_HEIGHT;
	private final TextLine text;
	private Kind kind;
	private @Nullable DsIcon icon;

	public DsBadge(String text, Kind kind) {
		this.text = new TextLine(DsType.CAPTION, text);
		this.kind = kind;
		this.h = HEIGHT;
	}

	public DsBadge icon(@Nullable DsIcon icon) {
		this.icon = icon;
		invalidate();
		return this;
	}

	public void setText(String value) {
		if (!value.equals(text.text())) {
			text.set(value);
			invalidate();
		}
	}

	public void setKind(Kind kind) {
		if (this.kind != kind) {
			boolean reflow = (this.kind.face() == null) != (kind.face() == null);
			this.kind = kind;
			if (reflow) {
				invalidate();
			}
		}
	}

	private @Nullable DsIcon shownIcon() {
		return icon != null ? icon : kind == Kind.MERIT ? DsIcon.SPARKLE_FILLED : null;
	}

	@Override
	public float prefWidth() {
		return width(measure(), text, shownIcon(), kind);
	}

	// ---------- for hosts that aren't kit screens (Minecraft widgets: the pause strip) ----------

	/** A text line in the badge's face, made once by the host and kept ({@link TextLine#set} to change it). */
	public static TextLine line(String text) {
		return new TextLine(DsType.CAPTION, text);
	}

	/** A chip badge's width in units for {@code text} (from {@link #line}), with {@code icon} (may be null) before it. */
	public static float width(Canvas c, TextLine text, @Nullable DsIcon icon) {
		return width(c, text, icon, Kind.NEUTRAL);
	}

	/** A badge's width for {@code kind}: a chip has its padding either side, plain text none. */
	public static float width(Canvas c, TextLine text, @Nullable DsIcon icon, Kind kind) {
		float iconW = icon != null ? Ds.ICON_SM - 1 + Ds.S4 : 0;
		float pad = kind.face() != null ? 2 * Ds.S8 : 0;
		return (float) Math.ceil(c.width(text) / c.unitScale() + iconW + pad);
	}

	/**
	 * Paints a badge exactly as the node draws it, left edge {@code x}, centred on {@code cy} (units), for hosts that aren't kit
	 * screens. {@code text} from {@link #line}; MERIT adds its sparkle when {@code icon} is null. Allocation-free.
	 */
	public static void paint(Canvas c, float x, float cy, TextLine text, Kind kind, @Nullable DsIcon icon) {
		DsIcon shown = icon != null ? icon : kind == Kind.MERIT ? DsIcon.SPARKLE_FILLED : null;
		paintBadge(c, x, cy - HEIGHT / 2, width(c, text, shown, kind), text, kind, shown);
	}

	@Override
	public float prefHeight(float width) {
		return HEIGHT;
	}

	@Override
	protected void paint(Canvas c) {
		paintBadge(c, x, y + (h - HEIGHT) / 2, w, text, kind, shownIcon());
	}

	private static void paintBadge(Canvas c, float x, float by, float w, TextLine text, Kind kind, @Nullable DsIcon shown) {
		DsChipFace face = kind.face();
		int ink = kind.ink();
		float pad = 0;
		if (face != null) {
			face.paint(c, x, by, w, HEIGHT, 0);
			pad = Ds.S8;
		}
		float left = x + pad;
		if (shown != null) {
			float s = Ds.ICON_SM - 1;
			DsIcons.drawCentered(c, shown, left + s / 2, by + HEIGHT / 2, s, ink);
			left += s + Ds.S4;
		}
		DsPaint.text(c, text, left, by + HEIGHT / 2, x + w - pad - left + 1, ink);
	}
}
