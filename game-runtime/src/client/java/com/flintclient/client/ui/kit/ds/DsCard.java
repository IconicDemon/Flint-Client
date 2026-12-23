package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.Node;
import org.jspecify.annotations.Nullable;

/**
 * A card: a surface of the ladder (1 by default) with a 1 px line, the direction's card radius and optional elevation. Its
 * children are stacked top to bottom inside its padding (a card of rows), each at its preferred height; a card with
 * {@link #onClick} is a control (hover fill, focus ring, Enter). Selected shows the strong line; equipped the accent ring and a
 * check badge.
 */
public class DsCard extends Node {
	private float padding = Ds.S16;
	private float gap;
	private int surface = 1;
	private int elevation;
	private @Nullable Runnable action;
	private boolean selected;
	private boolean equipped;

	public DsCard padding(float units) {
		this.padding = units;
		invalidate();
		return this;
	}

	/** The gap between stacked children (0: rows touch, their dividers separate them). */
	public DsCard gap(float units) {
		this.gap = units;
		invalidate();
		return this;
	}

	/** Which surface of the ladder it sits on: 1 card, 2 raised, 3 control, 4 strongest. */
	public DsCard surface(int level) {
		this.surface = Math.max(1, Math.min(4, level));
		return this;
	}

	public DsCard elevation(int level) {
		this.elevation = level;
		return this;
	}

	public DsCard onClick(@Nullable Runnable action) {
		this.action = action;
		return this;
	}

	public DsCard selected(boolean on) {
		this.selected = on;
		return this;
	}

	public DsCard equipped(boolean on) {
		this.equipped = on;
		return this;
	}

	public float padding() {
		return padding;
	}

	@Override
	public boolean interactive() {
		return action != null;
	}

	@Override
	public boolean focusable() {
		return action != null;
	}

	@Override
	public boolean mouseDown(float mx, float my, int button) {
		return action != null && button == Kit.LEFT_BUTTON;
	}

	@Override
	public void mouseUp(float mx, float my, int button) {
		if (button == Kit.LEFT_BUTTON && containsPoint(mx, my)) {
			activate();
		}
	}

	@Override
	public void activate() {
		if (enabled() && action != null) {
			press = 1;
			action.run();
		}
	}

	@Override
	public float prefHeight(float width) {
		float inner = width - 2 * padding;
		float total = 2 * padding;
		int shown = 0;
		for (int i = 0; i < childCount(); i++) {
			Node child = child(i);
			if (child.visible()) {
				total += child.prefHeight(inner) + (shown > 0 ? gap : 0);
				shown++;
			}
		}
		return total;
	}

	@Override
	protected void layout() {
		float cy = y + padding;
		float inner = w - 2 * padding;
		for (int i = 0; i < childCount(); i++) {
			Node child = child(i);
			if (!child.visible()) {
				continue;
			}
			float ch = child.prefHeight(inner);
			child.setBounds(x + padding, cy, inner, ch);
			cy += ch + gap;
		}
	}

	/** The fill of surface {@code level}. */
	static int surfaceFill(int level) {
		return switch (level) {
			case 2 -> DsTheme.SURFACE_2;
			case 3 -> DsTheme.SURFACE_3;
			case 4 -> DsTheme.SURFACE_4;
			default -> DsTheme.SURFACE_1;
		};
	}

	@Override
	protected void paint(Canvas c) {
		float r = Ds.rCard();
		DsPaint.elevation(c, x, y, w, h, r, elevation);
		int fill = surfaceFill(surface);
		int border = selected ? DsTheme.LINE_FOCUS : DsTheme.LINE;
		if (action != null && enabled()) {
			fill = DsTheme.mix(fill, surfaceFill(Math.min(4, surface + 1)), hover);
			border = selected ? DsTheme.LINE_FOCUS : DsTheme.mix(DsTheme.LINE, DsTheme.LINE_STRONG, hover);
		}
		DsPaint.surface(c, x, y, w, h, r, fill, border);
	}

	@Override
	protected void paintOver(Canvas c) {
		float r = Ds.rCard();
		if (equipped) {
			int x0 = c.px(x);
			int y0 = c.px(y);
			c.ring(x0, y0, c.px(x + w) - x0, c.px(y + h) - y0, c.px(r), Math.max(2, c.px(1)), DsTheme.ACCENT_MARK);
			float b = Ds.S20;
			DsPaint.surface(c, x + w - b - Ds.S8, y + Ds.S8, b, b, Ds.PILL, DsTheme.ACCENT, 0);
			DsIcons.drawCentered(c, DsIcon.CHECK, x + w - b / 2 - Ds.S8, y + Ds.S8 + b / 2, Ds.ICON_SM, DsTheme.ACCENT_INK);
		}
		if (action != null) {
			DsPaint.focusRing(c, x, y, w, h, r, focus);
		}
	}
}
