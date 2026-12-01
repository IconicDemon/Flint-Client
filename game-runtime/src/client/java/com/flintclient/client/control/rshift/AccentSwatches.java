package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.r;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.MusicMods.MusicPlayer;
import com.flintclient.client.control.rshift.MenuStyle.Label;
import com.flintclient.client.control.rshift.MenuStyle.Type;
import com.flintclient.client.platform.KeyInput;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Palette;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Pressable;
import org.jspecify.annotations.Nullable;

/**
 * Music Player › Colors › Accent: the progress bar's and the lit buttons' colour as one line of discs, as the Theme row picks a
 * theme. First the HUD style's own accent (a palette mark) and the album art's (a note), then Flint's curated swatches; a swatch is
 * a Custom accent of that colour, so the Accent Color row under it opens the full picker for any other. The chosen disc is
 * ringed and named beside the discs; the one under the pointer is named instead. The arrow keys move the choice.
 */
final class AccentSwatches extends Pressable {
	private static final float DISC = 44;
	private static final float GAP = 12;
	private static final float NAME = 220;
	private static final int FIXED = 2;
	private static final int COUNT = FIXED + MusicPlayer.ACCENT_SWATCHES.length;
	private final Label[] names = new Label[COUNT];
	private final float[] eased = new float[COUNT];
	private final Label other = new Label(Type.SEGMENT, "Custom");
	private int hot = -1;

	AccentSwatches() {
		super(null);
		names[0] = new Label(Type.SEGMENT, "HUD style");
		names[1] = new Label(Type.SEGMENT, "Album art");
		for (int i = 0; i < MusicPlayer.ACCENT_SWATCHES.length; i++) {
			names[FIXED + i] = new Label(Type.SEGMENT, MusicPlayer.ACCENT_SWATCH_NAMES[i]);
		}
		java.util.Arrays.fill(eased, -1);
	}

	private static @Nullable ModuleState state() {
		return ControlState.layout().module(MusicPlayer.ID);
	}

	/** The disc the module's accent is now: HUD style, Album art, a swatch of its colour, or -1 for a custom colour of no swatch. */
	static int chosen(ModuleState s) {
		int mode = s.option(MusicPlayer.ACCENT);
		if (mode == MusicPlayer.ACCENT_STYLE) {
			return 0;
		}
		if (mode == MusicPlayer.ACCENT_ART) {
			return 1;
		}
		int rgb = s.rgb(MusicPlayer.PROGRESS_COLOR) & 0xFFFFFF;
		for (int i = 0; i < MusicPlayer.ACCENT_SWATCHES.length; i++) {
			if (MusicPlayer.ACCENT_SWATCHES[i] == rgb) {
				return FIXED + i;
			}
		}
		return -1;
	}

	/** Disc {@code i} picked: the style's or the art's accent, or a Custom accent of the swatch's colour. */
	static boolean pick(ModuleState s, int i) {
		boolean changed;
		if (i == 0) {
			changed = s.set(MusicPlayer.ACCENT, MusicPlayer.ACCENT_STYLE);
		} else if (i == 1) {
			changed = s.set(MusicPlayer.ACCENT, MusicPlayer.ACCENT_ART);
		} else {
			changed = s.set(MusicPlayer.PROGRESS_COLOR, MusicPlayer.ACCENT_SWATCHES[i - FIXED]);
			changed |= s.set(MusicPlayer.ACCENT, MusicPlayer.ACCENT_CUSTOM);
		}
		return changed;
	}

	private void choose(int i) {
		ModuleState s = state();
		if (s != null && pick(s, i)) {
			ControlState.settings().recordChange(MusicPlayer.ID);
		}
	}

	@Override
	public float prefWidth() {
		return r(NAME) + COUNT * r(DISC) + (COUNT - 1) * r(GAP);
	}

	private float discX(int i) {
		return x + w - COUNT * r(DISC) - (COUNT - 1) * r(GAP) + i * (r(DISC) + r(GAP));
	}

	private int at(float mx) {
		for (int i = 0; i < COUNT; i++) {
			float left = discX(i);
			if (mx >= left - r(GAP) / 2 && mx < left + r(DISC) + r(GAP) / 2) {
				return i;
			}
		}
		return -1;
	}

	@Override
	public boolean mouseDown(float mx, float my, int button) {
		int i = at(mx);
		if (i >= 0 && enabled()) {
			choose(i);
		}
		return super.mouseDown(mx, my, button);
	}

	@Override
	public boolean keyDown(KeyInput event) {
		ModuleState s = state();
		int i = s == null ? 0 : Math.max(0, chosen(s));
		if (event.isLeft() && i > 0) {
			choose(i - 1);
			return true;
		}
		if (event.isRight() && i < COUNT - 1) {
			choose(i + 1);
			return true;
		}
		return super.keyDown(event);
	}

	@Override
	public String narration() {
		ModuleState s = state();
		int i = s == null ? 0 : chosen(s);
		return withReason(accessibleName() + ", " + (i < 0 ? "Custom" : names[i].text()));
	}

	@Override
	protected void paint(Canvas c) {
		ModuleState s = state();
		if (s == null) {
			return;
		}
		KitScreen screen = screen();
		hot = hovered() && screen != null ? at(screen.mouseX()) : -1;
		int chosen = chosen(s);
		float d = r(DISC);
		float cy = y + h / 2;
		int edge = Math.max(1, c.px(MenuStyle.d(1)));
		for (int i = 0; i < COUNT; i++) {
			eased[i] = MenuStyle.ease(eased[i], i == chosen);
			float t = eased[i];
			float left = discX(i);
			float top = cy - d / 2;
			float lift = i == hot ? 1 : 0;
			if (i < FIXED) {
				// The two that follow something else: a dark disc with its mark (a palette for the HUD style, a note for the art).
				MenuStyle.box(c, left, top, d, d, d / 2, MenuStyle.CHIP);
				(i == 0 ? Glyph.PALETTE : Glyph.MUSIC).draw(c, left + d / 2, cy, d * 0.46F, Palette.lerp(MenuStyle.NEUTRAL, MenuStyle.TEXT, 0.4F + 0.6F
					* Math.max(lift, Math.max(0, t))));
			} else {
				MenuStyle.box(c, left, top, d, d, d / 2, 0xFF000000 | MusicPlayer.ACCENT_SWATCHES[i - FIXED]);
			}
			MenuStyle.ring(c, left, top, d, d, d / 2, edge, Palette.withAlpha(MenuStyle.TEXT, 0.16F + 0.3F * lift));
			if (t > 0.01F) {
				float out = r(5);
				MenuStyle.ring(c, left - out, top - out, d + 2 * out, d + 2 * out, d / 2 + out, Math.max(1, c.px(MenuStyle.d(2))),
					Palette.withAlpha(MenuStyle.TEXT, t));
			}
		}
		Label name = hot >= 0 ? names[hot] : chosen >= 0 ? names[chosen] : other;
		float nameRight = discX(0) - r(GAP) - r(8);
		float room = r(NAME) - r(GAP);
		float nw = Math.min(name.width(c), room);
		MenuStyle.fitted(c, name, nameRight - nw, cy, hot >= 0 && hot != chosen ? MenuStyle.NEUTRAL : MenuStyle.TEXT, room);
		MenuStyle.focusRing(c, discX(0), y, w - (discX(0) - x), h, h / 2, focus);
	}
}
