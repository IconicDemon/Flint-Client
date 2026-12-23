package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.platform.KeyInput;
import com.flintclient.client.platform.Keys;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.Pressable;
import org.jspecify.annotations.Nullable;

/**
 * A key bind (direction A): a keycap button, the same for a bound key (its name) and an empty one ("Set key"), the name centred
 * and no glyph. A press listens: "Press a key" with a neutral strong border (never red); the next key or mouse button binds, Esc
 * cancels, Backspace or Delete clears. Keys are
 * Minecraft's key names ({@code key.keyboard.r}, {@code key.mouse.4}), as Flint's key settings keep them.
 */
public class DsKeybind extends Pressable {
	@FunctionalInterface
	public interface Listener {
		void changed(String keyName);
	}

	private String keyName;
	private final @Nullable Listener listener;
	private boolean listening;
	private final TextLine cap = new TextLine(DsType.LABEL, "");
	private final TextLine hint = new TextLine(DsType.LABEL, "Set key");
	private final TextLine prompt = new TextLine(DsType.LABEL, "Press a key…");
	private boolean conflict;
	/** Wide enough for "Press a key…" in body text and its padding. */
	static final float PREF_W = 104;

	public DsKeybind(String keyName, @Nullable Listener listener) {
		super(null);
		this.listener = listener;
		this.keyName = keyName == null ? "" : keyName;
		cap.set(display(this.keyName));
		this.w = PREF_W;
		this.h = Ds.H_SM;
	}

	private static String display(String name) {
		return name.isEmpty() ? "" : Keys.displayName(name);
	}

	public String keyName() {
		return keyName;
	}

	/** Sets the key without telling the listener. */
	public void setKey(String name) {
		keyName = name == null ? "" : name;
		cap.set(display(keyName));
	}

	/** Marks the key as also used elsewhere (a warning-coloured cap; the row says where). */
	public DsKeybind conflict(boolean on) {
		this.conflict = on;
		return this;
	}

	public boolean listening() {
		return listening;
	}

	@Override
	public float prefWidth() {
		return PREF_W;
	}

	@Override
	public float prefHeight(float width) {
		return Ds.H_SM;
	}

	@Override
	public boolean capturesKeys() {
		return listening;
	}

	@Override
	public String narration() {
		String name = accessibleName().isEmpty() ? "Key bind" : accessibleName();
		return withReason(name + ", " + (listening ? "press a key" : keyName.isEmpty() ? "not set" : cap.text()));
	}

	@Override
	public void activate() {
		if (enabled()) {
			listening = true;
			if (screen() != null) {
				screen().focus(this);
			}
		}
	}

	private void bind(String name) {
		listening = false;
		if (!name.equals(keyName)) {
			setKey(name);
			if (listener != null) {
				listener.changed(keyName);
			}
		}
	}

	@Override
	public boolean keyDown(KeyInput event) {
		if (!listening) {
			return super.keyDown(event);
		}
		if (event.isEscape()) {
			listening = false;
		} else if (event.key() == Keys.BACKSPACE || event.key() == Keys.DELETE) {
			bind("");
		} else {
			bind(event.keyName());
		}
		return true;
	}

	@Override
	public boolean captureMouseButton(int button) {
		if (!listening) {
			return false;
		}
		if (button == Kit.LEFT_BUTTON && hovered()) {
			// The click that started listening (or a click on it again) doesn't bind the left button.
			return false;
		}
		bind(Keys.mouseName(button));
		return true;
	}

	@Override
	protected void focusChanged(boolean focused) {
		if (!focused) {
			listening = false;
		}
	}

	@Override
	protected void paint(Canvas c) {
		boolean on = enabled();
		float hv = on ? hover : 0;
		// A keycap: the secondary button's surface, flat with a 1 px border like the kit's key caps, one look whether a key is
		// bound or not.
		int border = listening ? DsTheme.LINE_FOCUS : DsTheme.LINE_STRONG;
		int fill = listening ? DsTheme.SURFACE_3 : DsTheme.mix(DsTheme.SURFACE_3, DsTheme.SURFACE_4, hv);
		DsPaint.surface(c, x, y, w, h, Ds.rControl(), fill, border);
		float cx = x + w / 2;
		float cy = y + h / 2;
		float max = w - Ds.S8 * 2;
		if (listening) {
			DsPaint.textCentered(c, prompt, cx, cy, max, DsTheme.TEXT_2);
		} else if (keyName.isEmpty()) {
			DsPaint.textCentered(c, hint, cx, cy, max, on ? DsTheme.TEXT_2 : DsTheme.TEXT_4);
		} else {
			DsPaint.textCentered(c, cap, cx, cy, max, !on ? DsTheme.TEXT_4 : conflict ? DsTheme.WARNING : DsTheme.TEXT);
		}
		DsPaint.focusRing(c, x, y, w, h, Ds.rControl(), focus);
	}
}
