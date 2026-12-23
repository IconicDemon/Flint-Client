package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.platform.Clock;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Pressable;
import org.jspecify.annotations.Nullable;

/**
 * The kit's button: primary (the one accent action in a view), secondary, ghost and danger, at three heights. Hover changes
 * colour only; a press darkens (and collapses the direction's bottom edge or scales by its press scale). Disabled keeps its
 * size and says why in its tooltip ({@link #setDisabled}). Loading swaps the icon for a spinner and keeps the width. Silent:
 * the screen plays a cue where the outcome is one ({@link DsSound#confirm()}).
 */
public class DsButton extends Pressable {
	public enum Kind {
		PRIMARY,
		SECONDARY,
		GHOST,
		DANGER
	}

	public enum Size {
		// Direction A: 32, 40 and 48 px high, padding 12, 16 and 24 px, icons 20 px (16 in the small one).
		SM(Ds.H_SM, Ds.S12, Ds.ICON_16),
		MD(Ds.H_MD, Ds.S16, Ds.ICON_20),
		LG(Ds.H_LG, Ds.S24, Ds.ICON_20);

		final float height;
		final float pad;
		final float icon;

		Size(float height, float pad, float icon) {
			this.height = height;
			this.pad = pad;
			this.icon = icon;
		}
	}

	private final TextLine label;
	private Kind kind;
	private Size size = Size.MD;
	private @Nullable DsIcon icon;
	private @Nullable DsIcon trailing;
	private @Nullable Art art;
	private boolean loading;
	private boolean stretch;

	public DsButton(String label, Kind kind, @Nullable Runnable action) {
		super(action);
		this.kind = kind;
		this.label = new TextLine(kind == Kind.PRIMARY ? DsType.STRONG : DsType.LABEL, label);
		this.h = size.height;
	}

	public DsButton size(Size size) {
		this.size = size;
		this.h = size.height;
		invalidate();
		return this;
	}

	public DsButton icon(@Nullable DsIcon icon) {
		this.icon = icon;
		invalidate();
		return this;
	}

	/**
	 * A picture where the leading icon goes, instead of a glyph: the real Merit star on a Claim button, a brand logo. It is
	 * given the icon's box (centre and size in units) and the button's ink; it may draw its own colours.
	 */
	public interface Art {
		void paint(Canvas c, float cx, float cy, float size, int ink);
	}

	/** {@link Art} in the leading icon's place (null: none, or the {@link #icon} glyph). Used by Badges Equip (rewards v2). */
	public DsButton art(@Nullable Art art) {
		this.art = art;
		invalidate();
		return this;
	}

	public DsButton trailingIcon(@Nullable DsIcon icon) {
		this.trailing = icon;
		invalidate();
		return this;
	}

	/** Shows a spinner instead of the icon and ignores presses, at the same width. */
	public DsButton loading(boolean on) {
		this.loading = on;
		return this;
	}

	/** Fills the width its parent gives it (dialog footers, full-width actions). */
	public DsButton stretch(boolean on) {
		this.stretch = on;
		return this;
	}

	public boolean isLoading() {
		return loading;
	}

	public void setLabel(String text) {
		if (!text.equals(label.text())) {
			label.set(text);
			invalidate();
		}
	}

	public String label() {
		return label.text();
	}

	public Kind kind() {
		return kind;
	}

	public void setKind(Kind kind) {
		this.kind = kind;
	}

	public boolean stretches() {
		return stretch;
	}

	@Override
	public void activate() {
		if (!loading) {
			super.activate();
		}
	}

	@Override
	public float prefWidth() {
		Canvas c = measure();
		float text = label.text().isEmpty() ? 0 : (float) c.width(label) / c.unitScale();
		float icons = (icon != null || art != null || loading ? size.icon + (text > 0 ? Ds.S8 : 0) : 0) + (trailing != null ? size.icon + Ds.S8 : 0);
		float wantW = 2 * size.pad + text + icons;
		if (text == 0 && icons > 0) {
			wantW = size.height;
		}
		return (float) Math.ceil(Math.max(wantW, size.height));
	}

	@Override
	public float prefHeight(float width) {
		return size.height;
	}

	@Override
	public String narration() {
		return withReason(label.text() + (loading ? ", busy" : "") + ", button");
	}

	/** Primary, secondary and danger stand on a 2 px depth that collapses on press (the face moves down 2 px). */
	private boolean raisedKind() {
		return kind != Kind.GHOST && enabled() && Ds.direction().buttonDepth() > 0;
	}

	@Override
	protected void paint(Canvas c) {
		boolean on = enabled() && !loading;
		float hv = on ? hover : 0;
		float pr = on ? press : 0;
		int fill;
		int border = 0;
		int ink;
		int edge = 0;
		switch (kind) {
			case PRIMARY -> {
				fill = DsTheme.mix(DsTheme.mix(DsTheme.ACCENT, DsTheme.ACCENT_HOVER, hv), DsTheme.ACCENT_PRESS, pr);
				ink = DsTheme.ACCENT_INK;
				edge = DsTheme.ACCENT_PRESS;
			}
			case SECONDARY -> {
				fill = DsTheme.mix(DsTheme.mix(DsTheme.SURFACE_3, DsTheme.SURFACE_4, hv), DsTheme.over(DsTheme.SURFACE_3, DsTheme.PRESS), pr);
				border = DsTheme.LINE_STRONG;
				ink = DsTheme.TEXT;
				edge = DsTheme.over(DsTheme.SURFACE_2, DsTheme.PRESS);
			}
			case DANGER -> {
				// Direction A: a dark button with red words; hover brings in the red outline and a faint red tint.
				fill = DsTheme.over(DsTheme.mix(DsTheme.SURFACE_3, DsTheme.SURFACE_4, hv * 0.5F), DsTheme.alpha(DsTheme.DANGER_SOFT, hv + pr));
				border = DsTheme.mix(DsTheme.LINE_STRONG, DsTheme.alpha(DsTheme.DANGER, 0.7F), hv);
				ink = DsTheme.DANGER;
				edge = DsTheme.over(DsTheme.SURFACE_2, DsTheme.PRESS);
			}
			default -> {
				fill = DsTheme.mix(DsTheme.alpha(DsTheme.HOVER, 0), DsTheme.HOVER, hv);
				fill = pr > 0 ? DsTheme.mix(fill, DsTheme.PRESS, pr) : fill;
				ink = DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, Math.max(hv, focus));
			}
		}
		if (!enabled()) {
			fill = kind == Kind.GHOST ? 0 : DsTheme.SURFACE_2;
			border = kind == Kind.GHOST ? 0 : DsTheme.LINE;
			ink = DsTheme.TEXT_4;
			edge = 0;
		}
		DsDirection dir = Ds.direction();
		boolean raised = kind != Kind.GHOST;
		float depth = raised && enabled() ? dir.buttonDepth() * (1 - pr) : 0;
		float scale = 1 - (1 - dir.pressScale()) * pr;
		float bw = w * scale;
		float bh = h * scale;
		float bx = x + (w - bw) / 2;
		float by = y + (h - bh) / 2 + (raisedKind() ? dir.buttonDepth() * pr : 0);
		float r = Ds.rControl();
		if (depth > 0.05F && (edge >>> 24) != 0) {
			DsPaint.surface(c, bx, by + depth, bw, bh, r, edge, 0);
		}
		if (raised && enabled() && depth > 0.05F) {
			// The 1 px top light (direction A): the face drawn one pixel lower over a lighter copy, so a thin lit edge shows on top.
			int light = kind == Kind.PRIMARY ? DsTheme.mix(fill, 0xFFFFFFFF, 0.22F) : DsTheme.mix(fill, DsTheme.FG, DsTheme.light() ? 0.0F : 0.10F);
			float px1 = DsPaint.hairline(c) / Math.max(1.0F, c.unitScale());
			DsPaint.surface(c, bx, by, bw, bh, r, light, 0);
			DsPaint.surface(c, bx, by + px1, bw, bh - px1, r, fill, 0);
			if ((border >>> 24) != 0) {
				DsPaint.surface(c, bx, by, bw, bh, r, 0, border);
			}
		} else {
			DsPaint.surface(c, bx, by, bw, bh, r, fill, border);
		}
		// Content: [icon or spinner] label [trailing icon], centred.
		boolean hasText = !label.text().isEmpty();
		boolean lead = icon != null || art != null || loading;
		float iconSize = size.icon;
		float gap = Ds.S8;
		// From the unpressed width: the press scale must never cut the label short.
		float maxText = Math.max(0, w - 2 * size.pad - (lead ? iconSize + (hasText ? gap : 0) : 0) - (trailing != null ? iconSize + gap : 0));
		float textW = hasText ? Math.min(DsPaint.width(c, label), maxText) : 0;
		float group = (lead ? iconSize + (hasText ? gap : 0) : 0) + textW + (trailing != null ? gap + iconSize : 0);
		float left = bx + (bw - group) / 2;
		float cy = by + bh / 2;
		if (lead) {
			if (loading) {
				DsSpinner.paint(c, left + iconSize / 2, cy, iconSize, ink);
			} else if (art != null) {
				art.paint(c, left + iconSize / 2, cy, iconSize, ink);
			} else if (icon != null) {
				DsIcons.drawCentered(c, icon, left + iconSize / 2, cy, iconSize, ink);
			}
			left += iconSize + (hasText ? gap : 0);
		}
		if (hasText) {
			DsPaint.text(c, label, left, cy, maxText, loading ? DsTheme.alpha(ink, 0.7F) : ink);
			left += textW;
		}
		if (trailing != null) {
			DsIcons.drawCentered(c, trailing, left + gap + iconSize / 2, cy, iconSize, ink);
		}
		DsPaint.focusRing(c, bx, by, bw, bh, r, focus, kind == Kind.PRIMARY ? DsTheme.ACCENT_LINE : DsTheme.focusRing());
	}

	/** The spinner a loading control shows: an arc turning once a second (the only motion that runs on its own). */
	static final class DsSpinner {
		private DsSpinner() {
		}

		static void paint(Canvas c, float cx, float cy, float size, int argb) {
			float turn = (Clock.millis() % 1000L) / 1000.0F;
			int dots = 8;
			int dot = Math.max(1, c.px(size / 6));
			float radius = size * 0.36F;
			for (int i = 0; i < dots; i++) {
				double a = (i / (double) dots + turn) * Math.PI * 2;
				float alpha = DsMotion.reduced() ? 0.6F : 0.2F + 0.8F * i / dots;
				int px = c.px(cx + (float) Math.cos(a) * radius) - dot / 2;
				int py = c.px(cy + (float) Math.sin(a) * radius) - dot / 2;
				c.roundRect(px, py, dot, dot, dot / 2, DsTheme.alpha(argb, alpha));
			}
		}
	}
}
