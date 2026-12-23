package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.platform.KeyInput;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Column;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import org.jspecify.annotations.Nullable;

/**
 * A dropdown: the current option in a well with a chevron; a press opens a menu below it ({@link DsPopover}) with the hovered
 * item filled and the current one ticked. Arrow keys change the value without opening it. Silent.
 */
public class DsDropdown extends Pressable {
	/** The narrowest a dropdown gets, in units (160 px). */
	private static final float MIN_W = 104;
	@FunctionalInterface
	public interface Listener {
		void selected(int index);
	}

	private String[] options;
	private int selected;
	private final @Nullable Listener listener;
	private final TextLine value = new TextLine(DsType.LABEL, "");
	private @Nullable DsPopover open;
	private float menuW = -1;

	public DsDropdown(String[] options, int selected, @Nullable Listener listener) {
		super(null);
		this.options = options.clone();
		this.listener = listener;
		this.selected = Math.max(0, Math.min(options.length - 1, selected));
		value.set(options.length == 0 ? "" : options[this.selected]);
		this.w = 128;
		this.h = Ds.H_SM;
	}

	/** The width it asks for (default: the widest option). */
	public DsDropdown width(float units) {
		this.w = units;
		this.menuW = units;
		invalidate();
		return this;
	}

	public int selected() {
		return selected;
	}

	public void setSelected(int index) {
		if (index >= 0 && index < options.length) {
			selected = index;
			value.set(options[index]);
		}
	}

	public void setOptions(String[] next, int index) {
		options = next.clone();
		setSelected(Math.max(0, Math.min(next.length - 1, index)));
	}

	@Override
	public float prefWidth() {
		if (menuW > 0) {
			return menuW;
		}
		// Direction A: at least 160 px.
		return Math.max(MIN_W, optionsWidth());
	}

	/** The room the widest option needs, in units: its padding, the check's room and its label. */
	private float optionsWidth() {
		Canvas c = measure();
		float widest = 0;
		TextLine probe = new TextLine(DsType.LABEL, "");
		for (String o : options) {
			probe.set(o);
			widest = Math.max(widest, c.width(probe) / c.unitScale());
		}
		return (float) Math.ceil(widest + Ds.S12 * 2 + Ds.ICON_SM + Ds.S8);
	}

	@Override
	public float prefHeight(float width) {
		return Ds.H_SM;
	}

	@Override
	public String narration() {
		return withReason((accessibleName().isEmpty() ? "" : accessibleName() + ", ") + value.text() + ", dropdown");
	}

	@Override
	public void activate() {
		if (!enabled()) {
			return;
		}
		KitScreen s = screen();
		if (s == null || options.length == 0) {
			return;
		}
		Column list = new Column(0);
		for (int i = 0; i < options.length; i++) {
			list.add(new Item(i));
		}
		// The menu (its items plus the popover's frame, Ds.S4 each side) is as wide as the field, wider only when an option needs it.
		DsPopover popover = new DsPopover(this, list, Math.max(w - 2 * Ds.S4, optionsWidth()));
		popover.onClose(() -> open = null);
		open = popover;
		popover.open(s);
		// Focus the current item so arrows and Enter work at once.
		if (selected < list.childCount()) {
			s.focus(list.child(selected));
		}
	}

	@Override
	public boolean keyDown(KeyInput event) {
		if (!enabled()) {
			return false;
		}
		if (event.isUp() || event.isDown()) {
			int next = selected + (event.isDown() ? 1 : -1);
			if (next >= 0 && next < options.length) {
				choose(next);
			}
			return true;
		}
		return super.keyDown(event);
	}

	private void choose(int index) {
		if (index != selected) {
			setSelected(index);
			if (listener != null) {
				listener.selected(index);
			}
		}
	}

	@Override
	protected void paint(Canvas c) {
		boolean on = enabled();
		boolean opened = open != null;
		int border = opened ? DsTheme.LINE_FOCUS : DsTheme.mix(DsTheme.LINE_STRONG, DsTheme.LINE_FOCUS, on ? hover : 0);
		DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.WELL, border);
		float pad = Ds.S12;
		int ink = on ? DsTheme.TEXT : DsTheme.TEXT_4;
		DsPaint.text(c, value, x + pad, y + h / 2, w - 2 * pad - Ds.ICON_SM - Ds.S8, ink);
		DsIcons.drawCentered(c, opened ? DsIcon.CHEVRON_UP : DsIcon.CHEVRON_DOWN, x + w - pad - Ds.ICON_SM / 2, y + h / 2, Ds.ICON_SM,
			on ? DsTheme.TEXT_3 : DsTheme.TEXT_4);
		DsPaint.focusRing(c, x, y, w, h, Ds.rControl(), focus);
	}

	/** One option in the open menu. */
	private final class Item extends Pressable {
		private final int index;
		private final TextLine text;

		Item(int index) {
			super(null);
			this.index = index;
			this.text = new TextLine(DsType.LABEL, options[index]);
			this.h = Ds.H_SM;
		}

		@Override
		public float prefHeight(float width) {
			return Ds.H_SM;
		}

		@Override
		public String narration() {
			return text.text() + (index == selected ? ", selected" : "");
		}

		@Override
		public void activate() {
			choose(index);
			if (open != null) {
				open.close();
			}
		}

		@Override
		protected void paint(Canvas c) {
			float lit = Math.max(hover, focus);
			if (lit > 0.01F) {
				DsPaint.surface(c, x, y, w, h, Ds.rControl() - 1, DsTheme.alpha(DsTheme.SURFACE_4, lit), 0);
			}
			boolean current = index == selected;
			// Direction A: the check sits before the selected item; every item keeps its room so the labels line up.
			if (current) {
				DsIcons.drawCentered(c, DsIcon.CHECK, x + Ds.S12 + Ds.ICON_SM / 2, y + h / 2, Ds.ICON_SM, DsTheme.ACCENT_TEXT);
			}
			float tx = x + Ds.S12 + Ds.ICON_SM + Ds.S8;
			DsPaint.text(c, text, tx, y + h / 2, x + w - Ds.S12 - tx, current ? DsTheme.TEXT : DsTheme.TEXT_2);
		}
	}

	/** Not used by screens: keeps the popover's type reachable for QA tours. */
	@Nullable Node openMenu() {
		return open;
	}

	static boolean leftButton(int button) {
		return button == Kit.LEFT_BUTTON;
	}
}
