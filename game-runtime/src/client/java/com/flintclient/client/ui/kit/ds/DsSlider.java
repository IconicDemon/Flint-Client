package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.platform.KeyInput;
import com.flintclient.client.platform.Keys;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.SliderModel;
import com.flintclient.client.ui.kit.TextField;
import org.jspecify.annotations.Nullable;

/**
 * A slider (direction A): the value with its unit in a well of a fixed width on the left (so every slider in a list lines
 * its track up), then a 4 px track with the accent fill and a 16 px white knob. Drag, click, arrow keys (Shift ×10), Home/End, Page Up/Down. With detents the
 * sound code's tick plays as the value crosses each (at most 20 over the track). A click on the value well (or Enter) types a
 * value: Enter or a click away sets it (snapped and clamped), Esc keeps the old one ({@link #typable}). The value's text is
 * remade only when it changes (no per-frame allocation).
 */
public class DsSlider extends Node {
	@FunctionalInterface
	public interface Listener {
		void changed(float value);
	}

	/** Writes a value's text (a custom unit or a name per value: "Off", "Auto"). */
	@FunctionalInterface
	public interface Format {
		String text(float value);
	}

	public static final float KNOB = 8;
	public static final float TRACK = 2;
	/** The width rows give a slider (track and value): 336 px at 1080p. */
	public static final float WIDTH = 168;
	/** The value box's default width (72 px at 1080p). */
	public static final float VALUE_W = 36;

	private final SliderModel model;
	private final @Nullable Listener onChange;
	private final @Nullable Listener onCommit;
	private float value;
	private int decimals;
	private String unit = "";
	private @Nullable Format format;
	private int detents;
	private int lastDetent = -1;
	/** The value box: "100%" in label text and its padding. */
	private float valueWidth = VALUE_W;
	private final char[] digits = new char[Kit.FORMAT_CHARS];
	private final TextLine valueText = new TextLine(DsType.LABEL, "");
	private float shown = Float.NaN;
	private float drag;
	private boolean typable = true;
	private boolean typing;
	private @Nullable ValueEditor editor;

	public DsSlider(float min, float max, float step, float value, @Nullable Listener onChange, @Nullable Listener onCommit) {
		this.model = new SliderModel(min, max, step);
		this.value = model.snap(value);
		this.onChange = onChange;
		this.onCommit = onCommit;
		this.decimals = step >= 1 || step <= 0 ? 0 : step >= 0.1F ? 1 : 2;
		this.w = WIDTH;
		this.h = Ds.H_SM;
	}

	public DsSlider unit(String unit) {
		this.unit = unit == null ? "" : unit;
		shown = Float.NaN;
		return this;
	}

	public DsSlider decimals(int decimals) {
		this.decimals = Math.max(0, Math.min(3, decimals));
		shown = Float.NaN;
		return this;
	}

	public DsSlider format(@Nullable Format format) {
		this.format = format;
		shown = Float.NaN;
		return this;
	}

	/** Splits the track into {@code count} detents (at most 20) that tick while dragging; 0 for silent. */
	public DsSlider detents(int count) {
		this.detents = Math.max(0, Math.min(20, count));
		return this;
	}

	/** The value well's width in units (default 56 px). */
	public DsSlider valueWidth(float units) {
		this.valueWidth = units;
		return this;
	}

	/** Whether a click on the value well (or Enter) lets the player type a value (default on). */
	public DsSlider typable(boolean on) {
		this.typable = on;
		if (!on) {
			closeEditor(false);
		}
		return this;
	}

	public float value() {
		return value;
	}

	public void setValue(float next) {
		value = model.snap(next);
	}

	public SliderModel model() {
		return model;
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
		return WIDTH;
	}

	@Override
	public float prefHeight(float width) {
		return Ds.H_SM;
	}

	@Override
	public String narration() {
		String name = accessibleName().isEmpty() ? "Slider" : accessibleName();
		return withReason(name + ", " + text(value));
	}

	private String text(float v) {
		if (format != null) {
			return format.text(v);
		}
		int n = Kit.format(v, decimals, digits);
		return new String(digits, 0, n) + unit;
	}

	private void set(float next, boolean commit) {
		float snapped = model.snap(next);
		if (snapped != value) {
			value = snapped;
			if (onChange != null) {
				onChange.changed(value);
			}
			if (detents > 0) {
				int d = Math.round(model.fraction(value) * detents);
				if (d != lastDetent) {
					lastDetent = d;
					DsSound.tick();
				}
			}
		}
		if (commit && onCommit != null) {
			onCommit.changed(value);
		}
	}

	private float trackLeft() {
		return x + valueWidth + Ds.S12 + KNOB / 2;
	}

	private float trackRight() {
		return x + w - KNOB / 2;
	}

	private float fractionAt(float mx) {
		float l = trackLeft();
		float r = trackRight();
		return r > l ? (mx - l) / (r - l) : 0;
	}

	// ---------- typing a value ----------

	/** Opens the field over the value well with the value in it, selected for typing over. */
	private void openEditor() {
		if (!typable || !enabled() || typing) {
			return;
		}
		ValueEditor field = editor;
		if (field == null) {
			field = add(new ValueEditor());
			field.onSubmit(t -> closeEditor(true));
			field.onEscape(() -> closeEditor(false));
			editor = field;
		}
		typing = true;
		int n = Kit.format(value, decimals, digits);
		field.setText(new String(digits, 0, n));
		field.state().selectAll();
		field.setVisible(true);
		field.setBounds(x, y, valueWidth, h);
		if (screen() != null) {
			screen().focus(field);
		}
	}

	/** Closes the field; {@code commit} sets the typed number (snapped and clamped) when it reads as one. */
	private void closeEditor(boolean commit) {
		ValueEditor field = editor;
		if (!typing || field == null) {
			return;
		}
		typing = false;
		if (commit) {
			float typed = parse(field.text());
			if (!Float.isNaN(typed)) {
				set(typed, true);
			}
		}
		KitScreen s = screen();
		boolean hadFocus = s != null && s.focused() == field;
		field.setVisible(false);
		if (hadFocus) {
			s.focus(this);
		}
	}

	/** The number at the start of {@code text} ("1,5", "120 %", "-3"), or NaN. */
	static float parse(String text) {
		String t = text.trim().replace(',', '.');
		int end = 0;
		while (end < t.length() && (Character.isDigit(t.charAt(end)) || t.charAt(end) == '.' || (end == 0 && (t.charAt(0) == '-' || t.charAt(0) == '+')))) {
			end++;
		}
		try {
			return end == 0 ? Float.NaN : Float.parseFloat(t.substring(0, end));
		} catch (NumberFormatException e) {
			return Float.NaN;
		}
	}

	@Override
	protected void layout() {
		if (editor != null) {
			editor.setBounds(x, y, valueWidth, h);
		}
	}

	/** The field over the value well: the kit's editing, sized for the well. */
	private final class ValueEditor extends TextField {
		private int lookVersion = -1;

		ValueEditor() {
			super("", 12);
			setVisible(false);
		}

		@Override
		protected void focusChanged(boolean focused) {
			super.focusChanged(focused);
			if (!focused) {
				closeEditor(true);
			}
		}

		@Override
		protected void paint(Canvas c) {
			if (lookVersion != DsTheme.version()) {
				lookVersion = DsTheme.version();
				look(new Look(DsType.LABEL, DsTheme.WELL, DsTheme.LINE_FOCUS, DsTheme.LINE_FOCUS, DsTheme.LINE_FOCUS, Ds.rControl(), Ds.S4,
					Ds.ICON_SM, Ds.S4, DsTheme.TEXT, DsTheme.TEXT_4, 0));
			}
			super.paint(c);
		}
	}

	@Override
	public boolean mouseDown(float mx, float my, int button) {
		if (button != Kit.LEFT_BUTTON || !enabled()) {
			return false;
		}
		if (typable && mx < x + valueWidth) {
			openEditor();
			return true;
		}
		lastDetent = detents > 0 ? Math.round(model.fraction(value) * detents) : -1;
		set(model.valueAt(fractionAt(mx)), false);
		return true;
	}

	@Override
	public void mouseDrag(float mx, float my) {
		if (enabled() && !typing) {
			set(model.valueAt(fractionAt(mx)), false);
		}
	}

	@Override
	public void mouseUp(float mx, float my, int button) {
		if (enabled() && !typing) {
			set(value, true);
		}
	}

	@Override
	public boolean keyDown(KeyInput event) {
		if (!enabled()) {
			return false;
		}
		int steps = event.hasShiftDown() ? 10 : 1;
		int key = event.key();
		if (event.isLeft() || event.isDown()) {
			set(model.stepped(value, -steps), true);
		} else if (event.isRight() || event.isUp()) {
			set(model.stepped(value, steps), true);
		} else if (key == Keys.HOME) {
			set(model.min(), true);
		} else if (key == Keys.END) {
			set(model.max(), true);
		} else if (key == Keys.PAGE_DOWN) {
			set(model.stepped(value, -10), true);
		} else if (key == Keys.PAGE_UP) {
			set(model.stepped(value, 10), true);
		} else if ((key == Keys.RETURN || key == Keys.NUMPAD_ENTER) && typable) {
			openEditor();
			return true;
		} else {
			return false;
		}
		if (screen() != null) {
			screen().announce(this);
		}
		return true;
	}

	@Override
	protected void paint(Canvas c) {
		if (value != shown) {
			shown = value;
			valueText.set(text(value));
		}
		boolean held = screen() != null && screen().captured() == this;
		drag = DsMotion.hover(drag, held);
		float cy = y + h / 2;
		float left = trackLeft();
		float right = trackRight();
		float f = model.fraction(value);
		float knobX = left + (right - left) * f;
		boolean on = enabled();
		int track = DsTheme.SURFACE_4;
		int fill = on ? DsTheme.ACCENT : DsTheme.TEXT_4;
		int ty0 = c.px(cy - TRACK / 2);
		int th = Math.max(2, c.px(cy + TRACK / 2) - ty0);
		c.roundRect(c.px(left), ty0, c.px(right) - c.px(left), th, th / 2, track);
		if (knobX > left) {
			c.roundRect(c.px(left), ty0, c.px(knobX) - c.px(left), th, th / 2, fill);
		}
		// Halo while hovered or dragged; while dragged the knob grows to at most 1.1x (direction A).
		float halo = Math.max(on ? hover * 0.6F : 0, drag);
		if (halo > 0.01F) {
			float hs = KNOB + 6;
			int hx = c.px(knobX - hs / 2);
			int hy = c.px(cy - hs / 2);
			int hp = c.px(knobX + hs / 2) - hx;
			c.roundRect(hx, hy, hp, hp, hp / 2, DsTheme.alpha(DsTheme.ACCENT_SOFT, halo * 1.6F));
		}
		float knob = KNOB * (1 + 0.1F * drag);
		int kx = c.px(knobX - knob / 2);
		int ky = c.px(cy - knob / 2);
		int ks = c.px(knobX + knob / 2) - kx;
		c.roundRect(kx, ky, ks, ks, ks / 2, on ? (DsTheme.light() ? 0xFFFFFFFF : DsTheme.FG) : DsTheme.over(DsTheme.SURFACE_1, DsTheme.TEXT_4));
		if (on) {
			c.ring(kx, ky, ks, ks, ks / 2, Math.max(1, c.px(1)), DsTheme.ACCENT);
		}
		// The value well (the typing field covers it while open).
		float wx = x;
		if (typing) {
			DsPaint.focusRing(c, kx / c.unitScale(), ky / c.unitScale(), KNOB, KNOB, Ds.PILL, focus);
			return;
		}
		// The well grows (never shrinks, so it doesn't jump) to fit the value: "16 chunks", never "16 chu…".
		float need = (float) Math.ceil(DsPaint.width(c, valueText) + Ds.S8 + 2);
		if (need > valueWidth && need < w / 2) {
			valueWidth = need;
		}
		DsPaint.surface(c, wx, y, valueWidth, h, Ds.rControl(), DsTheme.WELL, DsTheme.LINE);
		DsPaint.textCentered(c, valueText, wx + valueWidth / 2, cy, valueWidth - Ds.S8, on ? DsTheme.TEXT : DsTheme.TEXT_4);
		DsPaint.focusRing(c, kx / c.unitScale(), ky / c.unitScale(), KNOB, KNOB, Ds.PILL, focus);
	}
}
