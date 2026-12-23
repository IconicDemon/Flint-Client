package com.flintclient.client.control.rshift;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Column;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * The Mods page's one Filter menu (r2): its sections (Show, Category, Sort) as short lists with a check before the current choice.
 * Picking an option applies it at once and leaves the menu open, so several can be set in one go; Esc or a click outside closes
 * it. Render thread.
 */
final class ModFilterMenu extends Column {
	/** The menu's width in units (216 px at 1080p). */
	static final float WIDTH = 108;

	ModFilterMenu() {
		super(0);
	}

	/** Adds a section: its {@code title}, then one row per option; {@code current} names the chosen one, {@code pick} applies one. */
	ModFilterMenu section(String title, String[] options, IntSupplier current, IntConsumer pick) {
		add(new Head(title));
		for (int i = 0; i < options.length; i++) {
			add(new Option(options[i], i, current, pick));
		}
		return this;
	}

	/** A section's title, muted, lined up with the options' text. */
	private static final class Head extends com.flintclient.client.ui.kit.Node {
		private final TextLine text;

		Head(String title) {
			this.text = new TextLine(DsType.CAPTION, title);
		}

		@Override
		public float prefHeight(float width) {
			return Ds.S24;
		}

		@Override
		protected void paint(Canvas c) {
			float tx = x + Ds.S12 + Ds.ICON_SM + Ds.S8;
			DsPaint.text(c, text, tx, y + h / 2 + Ds.S4, Math.max(0, x + w - Ds.S12 - tx), DsTheme.TEXT_3);
		}
	}

	/** One choice: the check before the current one, every label lined up after the check's room. */
	private static final class Option extends Pressable {
		private final TextLine text;
		private final int index;
		private final IntSupplier current;

		Option(String label, int index, IntSupplier current, IntConsumer pick) {
			super(null);
			this.text = new TextLine(DsType.LABEL, label);
			this.index = index;
			this.current = current;
			name(label);
			setAction(() -> pick.accept(index));
		}

		@Override
		public float prefHeight(float width) {
			return Ds.H_SM;
		}

		@Override
		public String narration() {
			return text.text() + (current.getAsInt() == index ? ", selected" : "");
		}

		@Override
		protected void paint(Canvas c) {
			float lit = Math.max(hover, focus);
			if (lit > 0.01F) {
				DsPaint.surface(c, x, y, w, h, Ds.rControl() - 1, DsTheme.alpha(DsTheme.SURFACE_4, lit), 0);
			}
			boolean chosen = current.getAsInt() == index;
			if (chosen) {
				DsIcons.drawCentered(c, DsIcon.CHECK, x + Ds.S12 + Ds.ICON_SM / 2, y + h / 2, Ds.ICON_SM, DsTheme.ACCENT_TEXT);
			}
			float tx = x + Ds.S12 + Ds.ICON_SM + Ds.S8;
			DsPaint.text(c, text, tx, y + h / 2, Math.max(0, x + w - Ds.S12 - tx), chosen ? DsTheme.TEXT : DsTheme.TEXT_2);
		}
	}
}
