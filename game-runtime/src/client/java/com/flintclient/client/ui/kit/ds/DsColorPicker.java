package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.control.model.Hsv;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * A colour setting (HUD text, a box, a crosshair): a swatch over a checker with the hex beside it; a press opens the editor
 * below it: a saturation/brightness square, a hue bar, an opacity bar (when {@code alpha}), the hex field and eight presets.
 * Not a theme or accent picker (the theme is the only accent choice). Changes are live; the listener hears every change.
 */
public class DsColorPicker extends Pressable {
	@FunctionalInterface
	public interface Listener {
		void changed(int argb);
	}

	private static final int[] PRESETS = {0xFFFFFFFF, 0xFFBDBDBD, 0xFF000000, 0xFFEF5350, 0xFFFFA726, 0xFFFFEE58, 0xFF66BB6A, 0xFF42A5F5};
	private int argb;
	private final boolean alpha;
	private final @Nullable Listener listener;
	private float hue;
	private float sat;
	private float val;
	private final TextLine hex = new TextLine(DsType.LABEL, "");
	private @Nullable DsPopover open;

	public DsColorPicker(int argb, boolean alpha, @Nullable Listener listener) {
		super(null);
		this.alpha = alpha;
		this.listener = listener;
		this.h = Ds.H_SM;
		this.w = 64;
		setColor(argb);
	}

	public int color() {
		return argb;
	}

	/** Sets the colour without telling the listener. */
	public void setColor(int value) {
		argb = alpha ? value : value | 0xFF000000;
		float[] hsv = Hsv.of(argb & 0xFFFFFF, hue);
		hue = hsv[0];
		sat = hsv[1];
		val = hsv[2];
		hex.set(hexText());
	}

	private String hexText() {
		String rgb = String.format(Locale.ROOT, "#%06X", argb & 0xFFFFFF);
		return alpha && (argb >>> 24) != 255 ? rgb + "  " + Math.round((argb >>> 24) * 100 / 255.0F) + "%" : rgb;
	}

	private void fromHsv(int a) {
		argb = (a << 24) | (Hsv.rgb(hue, sat, val) & 0xFFFFFF);
		hex.set(hexText());
		if (listener != null) {
			listener.changed(argb);
		}
	}

	@Override
	public float prefWidth() {
		// The swatch and "#FFFFFF" in label text.
		return 84;
	}

	@Override
	public float prefHeight(float width) {
		return Ds.H_SM;
	}

	@Override
	public String narration() {
		return withReason((accessibleName().isEmpty() ? "Colour" : accessibleName()) + ", " + hex.text() + ", colour picker");
	}

	@Override
	public void activate() {
		KitScreen s = screen();
		if (!enabled() || s == null) {
			return;
		}
		DsPopover popover = new DsPopover(this, new Editor(), 148);
		popover.onClose(() -> open = null);
		open = popover;
		popover.open(s);
	}

	/** A swatch with a checker behind it (for transparency). */
	static void paintSwatch(Canvas c, int x0, int y0, int size, int argb) {
		int half = Math.max(1, size / 4);
		c.fill(x0, y0, x0 + size, y0 + size, 0xFFFFFFFF);
		for (int yy = 0; yy < size; yy += half) {
			for (int xx = (yy / half) % 2 == 0 ? 0 : half; xx < size; xx += 2 * half) {
				c.fill(x0 + xx, y0 + yy, Math.min(x0 + size, x0 + xx + half), Math.min(y0 + size, y0 + yy + half), 0xFFCCCCCC);
			}
		}
		c.fill(x0, y0, x0 + size, y0 + size, argb);
	}

	@Override
	protected void paint(Canvas c) {
		int border = open != null ? DsTheme.LINE_FOCUS : DsTheme.mix(DsTheme.LINE_STRONG, DsTheme.LINE_FOCUS, enabled() ? hover : 0);
		DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.WELL, border);
		float s = h - Ds.S12;
		int sx = c.px(x + Ds.S8 - 1);
		int sy = c.px(y + (h - s) / 2);
		int sp = c.px(x + Ds.S8 - 1 + s) - sx;
		paintSwatch(c, sx, sy, sp, argb);
		c.ring(sx, sy, sp, sp, 0, 1, DsTheme.LINE_STRONG);
		DsPaint.text(c, hex, x + Ds.S8 + s + Ds.S8, y + h / 2, w - s - Ds.S20, enabled() ? DsTheme.TEXT_2 : DsTheme.TEXT_4);
		DsPaint.focusRing(c, x, y, w, h, Ds.rControl(), focus);
	}

	/** The editor in the popover. */
	/** The opacity percentage's room right of the opacity bar, in units. */
	/** "100%" in caption text. */
	private static final float PCT_W = 26;

	private final class Editor extends Node {
		private final Area square = new Area(0);
		private final Area hueBar = new Area(1);
		private final @Nullable Area alphaBar;
		private final DsTextField field = new DsTextField("#RRGGBB", 7);
		private final Preset[] presets = new Preset[PRESETS.length];
		private final TextLine pct = new TextLine(DsType.CAPTION, "100%");
		private int pctShown = 255;

		Editor() {
			add(square);
			add(hueBar);
			alphaBar = alpha ? add(new Area(2)) : null;
			add(field);
			field.setText(String.format(Locale.ROOT, "#%06X", argb & 0xFFFFFF));
			field.onSubmit(this::typed);
			field.onChange(this::typed);
			for (int i = 0; i < presets.length; i++) {
				presets[i] = add(new Preset(PRESETS[i]));
			}
		}

		private void typed(String text) {
			String t = text.startsWith("#") ? text.substring(1) : text;
			if (t.length() == 6) {
				try {
					int rgb = Integer.parseInt(t, 16);
					float[] hsv = Hsv.of(rgb, hue);
					hue = hsv[0];
					sat = hsv[1];
					val = hsv[2];
					fromHsv(argb >>> 24);
				} catch (NumberFormatException ignored) {
					// Not a colour yet: wait for more typing.
				}
			}
		}

		@Override
		public float prefHeight(float width) {
			return 70 + Ds.S12 + (alpha ? 6 + Ds.S12 : 0) + Ds.H_MD + Ds.S12 + 10;
		}

		@Override
		protected void layout() {
			float cy = y;
			// Direction A: the square with the hue bar standing beside it, then the opacity bar with its percentage.
			square.setBounds(x, cy, w - 6 - Ds.S12, 70);
			hueBar.setBounds(x + w - 6, cy, 6, 70);
			cy += 70 + Ds.S12;
			if (alphaBar != null) {
				alphaBar.setBounds(x, cy, w - PCT_W - Ds.S8, 6);
				cy += 6 + Ds.S12;
			}
			field.setBounds(x, cy, w, Ds.H_MD);
			cy += Ds.H_MD + Ds.S12;
			float ps = 10;
			float gap = (w - ps * presets.length) / (presets.length - 1);
			for (int i = 0; i < presets.length; i++) {
				presets[i].setBounds(x + i * (ps + gap), cy, ps, ps);
			}
		}

		@Override
		protected void paint(Canvas c) {
			if (alphaBar != null) {
				int a = argb >>> 24;
				if (a != pctShown) {
					pctShown = a;
					pct.set(Math.round(a * 100 / 255.0F) + "%");
				}
				DsPaint.textRight(c, pct, x + w, alphaBar.y() + 3, PCT_W, DsTheme.TEXT_2);
			}
		}
	}

	/** The square (0), the hue bar (1) or the opacity bar (2). */
	private final class Area extends Pressable {
		private final int kind;

		Area(int kind) {
			super(null);
			this.kind = kind;
			name(kind == 0 ? "Saturation and brightness" : kind == 1 ? "Hue" : "Opacity");
		}

		private void at(float mx, float my) {
			float fx = Math.max(0, Math.min(1, (mx - x) / Math.max(1, w)));
			float fy = Math.max(0, Math.min(1, (my - y) / Math.max(1, h)));
			int a = argb >>> 24;
			if (kind == 0) {
				sat = fx;
				val = 1 - fy;
			} else if (kind == 1) {
				hue = fy * 360;
			} else {
				a = Math.round(fx * 255);
			}
			fromHsv(a);
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			if (button != Kit.LEFT_BUTTON) {
				return false;
			}
			at(mx, my);
			return true;
		}

		@Override
		public void mouseDrag(float mx, float my) {
			at(mx, my);
		}

		@Override
		public void mouseUp(float mx, float my, int button) {
		}

		@Override
		public boolean keyDown(com.flintclient.client.platform.KeyInput event) {
			float step = event.hasShiftDown() ? 0.1F : 0.02F;
			int dx = event.isLeft() ? -1 : event.isRight() ? 1 : 0;
			int dy = event.isUp() ? -1 : event.isDown() ? 1 : 0;
			if (dx == 0 && dy == 0) {
				return false;
			}
			int a = argb >>> 24;
			if (kind == 0) {
				sat = Math.max(0, Math.min(1, sat + dx * step));
				val = Math.max(0, Math.min(1, val - dy * step));
			} else if (kind == 1) {
				hue = Math.max(0, Math.min(360, hue + (dy != 0 ? dy : dx) * step * 360));
			} else {
				a = Math.max(0, Math.min(255, a + Math.round(dx * step * 255)));
			}
			fromHsv(a);
			return true;
		}

		@Override
		protected void paint(Canvas c) {
			int x0 = c.px(x);
			int y0 = c.px(y);
			int x1 = c.px(x + w);
			int y1 = c.px(y + h);
			int strip = Math.max(1, c.scale());
			if (kind == 0) {
				for (int px = x0; px < x1; px += strip) {
					float s = (px - x0) / (float) Math.max(1, x1 - x0);
					c.gradient(px, y0, Math.min(x1, px + strip), y1, 0xFF000000 | Hsv.rgb(hue, s, 1), 0xFF000000);
				}
				int kx = c.px(x + sat * w);
				int ky = c.px(y + (1 - val) * h);
				int k = c.px(4);
				c.ring(kx - k / 2, ky - k / 2, k, k, k / 2, Math.max(1, c.px(0.75F)), 0xFFFFFFFF);
			} else if (kind == 1) {
				for (int py = y0; py < y1; py += strip) {
					float hh = (py - y0) / (float) Math.max(1, y1 - y0);
					c.fill(x0, py, x1, Math.min(y1, py + strip), 0xFF000000 | Hsv.rgb(hh * 360, 1, 1));
				}
				int my = c.px(y + hue / 360 * h);
				int k = Math.max(2, c.px(1.5F));
				c.fill(x0 - 1, my - k / 2 - 1, x1 + 1, my + k / 2 + 1, 0xFF000000);
				c.fill(x0, my - k / 2, x1, my + k / 2, 0xFFFFFFFF);
			} else {
				paintSwatchStrip(c, x0, y0, x1, y1);
				int rgb = argb & 0xFFFFFF;
				for (int px = x0; px < x1; px += strip) {
					float a = (px - x0) / (float) Math.max(1, x1 - x0);
					c.fill(px, y0, Math.min(x1, px + strip), y1, (Math.round(a * 255) << 24) | rgb);
				}
				marker(c, c.px(x + (argb >>> 24) / 255.0F * w), y0, y1);
			}
			c.ring(x0, y0, x1 - x0, y1 - y0, 0, 1, DsTheme.LINE_STRONG);
			DsPaint.focusRing(c, x, y, w, h, 0, focus);
		}

		private void paintSwatchStrip(Canvas c, int x0, int y0, int x1, int y1) {
			int cell = Math.max(2, (y1 - y0) / 2);
			for (int yy = y0, row = 0; yy < y1; yy += cell, row++) {
				for (int xx = x0 + (row % 2 == 0 ? 0 : cell); xx < x1; xx += 2 * cell) {
					c.fill(xx, yy, Math.min(x1, xx + cell), Math.min(y1, yy + cell), 0xFFCCCCCC);
				}
			}
		}

		private void marker(Canvas c, int mx, int y0, int y1) {
			int k = Math.max(2, c.px(1.5F));
			c.fill(mx - k / 2 - 1, y0 - 1, mx + k / 2 + 1, y1 + 1, 0xFF000000);
			c.fill(mx - k / 2, y0, mx + k / 2, y1, 0xFFFFFFFF);
		}
	}

	/** One preset swatch. */
	private final class Preset extends Pressable {
		private final int colour;

		Preset(int colour) {
			super(null);
			this.colour = colour;
			tooltip(String.format(Locale.ROOT, "#%06X", colour & 0xFFFFFF));
		}

		@Override
		public void activate() {
			int a = argb >>> 24;
			float[] hsv = Hsv.of(colour & 0xFFFFFF, hue);
			hue = hsv[0];
			sat = hsv[1];
			val = hsv[2];
			fromHsv(a);
		}

		@Override
		protected void paint(Canvas c) {
			int x0 = c.px(x);
			int y0 = c.px(y);
			int s = c.px(x + w) - x0;
			c.roundRect(x0, y0, s, s, s / 2, colour);
			c.ring(x0, y0, s, s, s / 2, 1, DsTheme.mix(DsTheme.LINE_STRONG, DsTheme.LINE_FOCUS, hover));
			DsPaint.focusRing(c, x, y, w, h, Ds.PILL, focus);
		}
	}
}
