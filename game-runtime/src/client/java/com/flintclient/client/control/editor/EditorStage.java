package com.flintclient.client.control.editor;

import com.flintclient.client.control.hud.ScaleSteps;
import com.flintclient.client.control.hud.VanillaAreas;
import com.flintclient.client.control.hud.render.HudScene;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.HudData;
import com.flintclient.client.platform.KeyInput;
import com.flintclient.client.platform.Keys;
import com.flintclient.client.platform.Services;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsKeyCap;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import org.jspecify.annotations.Nullable;

/**
 * The editing surface: the whole screen under the toolbar, the HUD mods panel and the selected mod's card. The editor paints
 * the modules and guides under every control; the surface takes the pointer (presses select and start drags, which hold the
 * pointer until release; the wheel over a module changes its size) and draws the marks over the modules in the 1.0.9 kit's
 * look, in the kit's units so they stay one pixel thin: a faint neutral outline round the module under the pointer, and for
 * the selection an outline in the theme's accent 2 units out, a name tag above it ("Keystrokes · 100%") and the square size
 * handle at its bottom-right corner (the rest of a selection of several gets the outline only).
 *
 * <p>It is a tab stop: Enter or Space selects the next module that is shown (Shift goes back), arrow keys move it and
 * {@code [} {@code ]} size it. While it has keyboard focus it draws the kit's neutral focus ring around the selection (around
 * the whole surface when nothing is selected). Hovering a module that covers Minecraft's hotbar or health bars says why it
 * is outlined in the warning colour.
 */
final class EditorStage extends Node {
	private static final TextLine[][] WARNINGS = {
		{new TextLine(DsType.BODY, VanillaGuides.warning(VanillaGuides.HOTBAR))},
		{new TextLine(DsType.BODY, VanillaGuides.warning(VanillaGuides.STATUS))}};

	/** How far the selection's marks reach beyond the module, in GUI units: half the scale handle, the furthest. */
	private static final float SELECTION_REACH = HudEditor.HANDLE / 2;
	/** The selection outline sits this far outside the module (units). */
	private static final float OUTLINE_GAP = Ds.S4;
	/** The size handle's side (units): a square on the outline's corner. */
	private static final float HANDLE = 5;
	/** The name tag's height and the gap between it and the outline (units). */
	private static final float TAG_H = DsKeyCap.HEIGHT;
	private static final float TAG_GAP = Ds.S4;

	private final HudEditor editor;
	private int tipModule = HudEditor.NONE;
	/** The name tag's words, set only when the selection, its name or its size changes (no text made per frame). */
	private final TextLine tag = new TextLine(DsType.CAPTION, "");
	private int tagFor = HudEditor.NONE;
	private int tagPercent = -1;

	EditorStage(HudEditor editor) {
		this.editor = editor;
		name("HUD editor");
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
	public String narration() {
		int selected = editor.selected();
		if (selected < 0) {
			return "HUD editor. Enter selects a HUD mod; Add in the HUD mods panel turns one on.";
		}
		return "HUD editor, " + editor.displayName(selected)
			+ " selected. Arrow keys move it, Shift moves it less, Control more, brackets change its size, Enter selects the next one.";
	}

	@Override
	public boolean mouseDown(float mx, float my, int button) {
		if (button == Kit.RIGHT_BUTTON) {
			return editor.pressSecondary(editor.toGuiX(mx), editor.toGuiY(my));
		}
		if (button != Kit.LEFT_BUTTON) {
			return false;
		}
		return editor.press(editor.toGuiX(mx), editor.toGuiY(my), shiftDown());
	}

	private static boolean shiftDown() {
		return Services.keyDown(Keys.LEFT_SHIFT) || Services.keyDown(Keys.RIGHT_SHIFT);
	}

	@Override
	public void mouseDrag(float mx, float my) {
		editor.dragTo(editor.toGuiX(mx), editor.toGuiY(my));
	}

	@Override
	public void mouseUp(float mx, float my, int button) {
		editor.release();
	}

	@Override
	public boolean scroll(float mx, float my, double amount) {
		return editor.scroll(editor.toGuiX(mx), editor.toGuiY(my), amount);
	}

	@Override
	public boolean keyDown(KeyInput event) {
		// Enter or Space: the next module that is shown (Shift: the previous one), so every module can be reached.
		if (event.isSelection()) {
			if (editor.selectNext(event.hasShiftDown() ? -1 : 1) && screen() != null) {
				screen().announce(this);
			}
			return true;
		}
		return false;
	}

	/** The module's rectangle in UI units into {@code out}: x0, y0, x1, y1. */
	private void rect(HudScene scene, int index, float[] out) {
		out[0] = editor.toUiX(scene.x(index));
		out[1] = editor.toUiY(scene.y(index));
		out[2] = editor.toUiX(scene.x(index) + scene.width(index));
		out[3] = editor.toUiY(scene.y(index) + scene.height(index));
	}

	private final float[] box = new float[4];

	/** The editor's marks and words over the HUD, in the kit's type (the HUD itself keeps its own font). */
	@Override
	protected void paint(Canvas c) {
		int font = com.flintclient.client.render.UiFont.begin(com.flintclient.client.render.PixelFace.BY_SIZE);
		try {
			paintMarks(c);
		} finally {
			com.flintclient.client.render.PixelFace.end(font);
		}
	}

	private void paintMarks(Canvas c) {
		HudScene scene = editor.scene();
		int hovered = editor.hovered();
		int selected = editor.selected();
		int line = DsPaint.hairline(c);
		// Every widget on screen has something to grab while editing: a quiet dashed frame (D77); hover and selection draw over it.
		int frame = DsTheme.alpha(DsTheme.TEXT | 0xFF000000, 0.35F);
		for (int i = 0; i < scene.size(); i++) {
			if (i != selected && i != hovered && !editor.inGroup(i) && scene.state(i) != HudScene.OFF && scene.width(i) > 0 && scene.height(i) > 0) {
				rect(scene, i, box);
				dashed(c, box, OUTLINE_GAP, line, frame);
			}
		}
		if (hovered >= 0 && hovered != selected && !editor.inGroup(hovered) && scene.state(hovered) != HudScene.OFF && !editor.dragging()) {
			rect(scene, hovered, box);
			ring(c, box, OUTLINE_GAP, line, DsTheme.alpha(DsTheme.TEXT | 0xFF000000, 0.45F));
		}
		// The rest of the selection: the accent outline each; the primary also gets its tag and handle.
		for (int i = 0; i < scene.size(); i++) {
			if (i != selected && editor.inGroup(i) && scene.state(i) != HudScene.OFF) {
				rect(scene, i, box);
				ring(c, box, OUTLINE_GAP, line, DsTheme.ACCENT_MARK | 0xFF000000);
			}
		}
		if (selected >= 0 && scene.state(selected) != HudScene.OFF) {
			paintSelection(c, scene, selected, line);
		}
		if (editor.selectionBox(box)) {
			int x0 = c.px(editor.toUiX(box[0]));
			int y0 = c.px(editor.toUiY(box[1]));
			int x1 = c.px(editor.toUiX(box[2]));
			int y1 = c.px(editor.toUiY(box[3]));
			c.fill(x0, y0, x1, y1, DsTheme.ACCENT_SOFT);
			c.ring(x0, y0, Math.max(1, x1 - x0), Math.max(1, y1 - y0), 0, line, DsTheme.ACCENT_LINE);
		}
		paintFocus(c, scene, selected);
		paintHint(c);
	}

	/** A dashed outline {@code gap} units outside {@code box} (UI units), {@code line} pixels wide: 4-unit dashes, 4 apart. */
	private static void dashed(Canvas c, float[] box, float gap, int line, int argb) {
		int x0 = c.px(box[0] - gap);
		int y0 = c.px(box[1] - gap);
		int x1 = c.px(box[2] + gap);
		int y1 = c.px(box[3] + gap);
		int dash = Math.max(2, c.px(Ds.S4));
		for (int at = x0; at < x1; at += 2 * dash) {
			int end = Math.min(x1, at + dash);
			c.fill(at, y0, end, y0 + line, argb);
			c.fill(at, y1 - line, end, y1, argb);
		}
		for (int at = y0; at < y1; at += 2 * dash) {
			int end = Math.min(y1, at + dash);
			c.fill(x0, at, x0 + line, end, argb);
			c.fill(x1 - line, at, x1, end, argb);
		}
	}

	/** A rounded outline {@code gap} units outside {@code box} (UI units), {@code line} pixels wide. */
	private static void ring(Canvas c, float[] box, float gap, int line, int argb) {
		int x0 = c.px(box[0] - gap);
		int y0 = c.px(box[1] - gap);
		int x1 = c.px(box[2] + gap);
		int y1 = c.px(box[3] + gap);
		c.ring(x0, y0, Math.max(1, x1 - x0), Math.max(1, y1 - y0), c.px(Ds.rTag()), line, argb);
	}

	/** The accent outline, the name tag above it (below it at the top of the screen) and the size handle on its corner. */
	private void paintSelection(Canvas c, HudScene scene, int selected, int line) {
		rect(scene, selected, box);
		int accent = DsTheme.ACCENT_MARK | 0xFF000000;
		ring(c, box, OUTLINE_GAP, line, accent);
		float left = box[0] - OUTLINE_GAP;
		float top = box[1] - OUTLINE_GAP;
		float bottom = box[3] + OUTLINE_GAP;
		// The tag: the mod's name and its size, as the menu names it.
		int percent = Math.round(ScaleSteps.snap(editor.scale(selected)) * 100);
		if (tagFor != selected || tagPercent != percent) {
			tagFor = selected;
			tagPercent = percent;
			tag.set(editor.displayName(selected) + " · " + percent + "%");
		}
		float iconW = Ds.ICON_SM;
		float tw = Ds.S8 + iconW + Ds.S4 + DsPaint.width(c, tag) + Ds.S8;
		float ty = top - TAG_GAP - TAG_H;
		if (ty < y + Ds.S4) {
			ty = bottom + TAG_GAP;
		}
		float tx = Math.max(x + Ds.S4, Math.min(left, x + w - Ds.S4 - tw));
		DsPaint.surface(c, tx, ty, tw, TAG_H, Ds.rTag(), DsTheme.ACCENT, 0);
		DsIcons.drawCentered(c, DsIcon.ARROWS_MOVE, tx + Ds.S8 + iconW / 2, ty + TAG_H / 2, iconW, DsTheme.ACCENT_INK);
		DsPaint.text(c, tag, tx + Ds.S8 + iconW + Ds.S4, ty + TAG_H / 2, 0, DsTheme.ACCENT_INK);
		// The size handle (one module selected): a square in the ink on the accent, edged in the accent, on the corner.
		if (editor.groupSize() <= 1) {
			int side = c.px(HANDLE);
			int hx = c.px(box[2] + OUTLINE_GAP) - side / 2;
			int hy = c.px(box[3] + OUTLINE_GAP) - side / 2;
			c.fill(hx, hy, hx + side, hy + side, accent);
			c.fill(hx + line, hy + line, hx + side - line, hy + side - line, DsTheme.ACCENT_INK | 0xFF000000);
		}
	}

	/**
	 * The first time the editor opens in a session, a quiet line at the bottom centre says how it works, then fades
	 * after a few seconds.
	 */
	private void paintHint(Canvas c) {
		long now = Clock.millis();
		if (hintStart == 0) {
			hintStart = now;
			hintShown = !hintSeen;
			hintSeen = true;
		}
		if (!hintShown) {
			return;
		}
		float age = (now - hintStart) / 1000.0F;
		// Shown for 4 s, then gone in 0.3 s (D78).
		float alpha = age < 0.2F ? age / 0.2F : age < 4F ? 1 : Math.max(0, 1 - (age - 4F) / 0.3F);
		if (alpha <= 0.01F || editor.dragging()) {
			return;
		}
		// Just above Minecraft's hotbar and health bars, so it never sits on them.
		float vanilla = (float) (HudData.guiScale() * (VanillaAreas.HOTBAR_HEIGHT + VanillaAreas.STATUS_HEIGHT)) / c.unitScale();
		float ph = Ds.H_SM;
		float cy = y + h - vanilla - Ds.S16 - ph / 2;
		float tw = DsPaint.width(c, hint);
		float pw = tw + 2 * Ds.S16;
		float px = x + (w - pw) / 2;
		float previous = c.opacity();
		c.setOpacity(previous * alpha);
		try {
			DsPaint.elevation(c, px, cy - ph / 2, pw, ph, Ds.PILL, 2);
			DsPaint.surface(c, px, cy - ph / 2, pw, ph, Ds.PILL, DsTheme.SURFACE_2, DsTheme.LINE);
			DsPaint.textCentered(c, hint, x + w / 2, cy, 0, DsTheme.TEXT_2);
		} finally {
			c.setOpacity(previous);
		}
	}

	private static boolean hintSeen;
	private boolean hintShown;
	private long hintStart;
	private final TextLine hint = new TextLine(DsType.BODY, "Drag to move · Scroll to resize · Press ? for shortcuts");

	/** "1.25×", "2×": a size as the editor shows it. */
	static String scaleLabel(float scale) {
		String n = String.format(java.util.Locale.ROOT, "%.2f", ScaleSteps.snap(scale));
		n = n.contains(".") ? n.replaceAll("0+$", "").replaceAll("\\.$", "") : n;
		return n + "×";
	}

	/** The neutral focus ring (keyboard focus only): around the selection, or inside the screen's edge with none. */
	private void paintFocus(Canvas c, HudScene scene, int selected) {
		if (focus <= 0.01F) {
			return;
		}
		int line = Kit.prefs().highContrast() ? 2 : 1;
		int color = DsTheme.alpha(DsTheme.focusRing(), focus);
		if (selected < 0 || scene.state(selected) == HudScene.OFF) {
			int inset = c.px(Ds.S4);
			c.ringCorners(px0(c) + inset, py0(c) + inset, pxW(c) - 2 * inset, pxH(c) - 2 * inset, c.px(Ds.rPanel()), line, color);
			return;
		}
		// Clear of the outline and the handle, then the kit's usual distance.
		float gap = Ds.FOCUS_GAP + Ds.FOCUS_WIDTH + OUTLINE_GAP;
		int x0 = c.px(editor.toUiX(scene.x(selected) - SELECTION_REACH / 2) - gap);
		int y0 = c.px(editor.toUiY(scene.y(selected) - SELECTION_REACH / 2) - gap);
		int x1 = c.px(editor.toUiX(scene.x(selected) + scene.width(selected) + SELECTION_REACH / 2) + gap);
		int y1 = c.px(editor.toUiY(scene.y(selected) + scene.height(selected) + SELECTION_REACH / 2) + gap);
		c.ringCorners(x0, y0, x1 - x0, y1 - y0, c.px(Ds.rControl()), line, color);
	}

	@Override
	public TextLine @Nullable [] tooltipLines() {
		tipModule = HudEditor.NONE;
		if (screen() == null || editor.dragging()) {
			return null;
		}
		int module = editor.scene().hit(editor.toGuiX(screen().mouseX()), editor.toGuiY(screen().mouseY()));
		if (module < 0) {
			return null;
		}
		int area = editor.overlap(module);
		if (area < 0) {
			return null;
		}
		tipModule = module;
		return WARNINGS[area];
	}

	@Override
	protected void tooltipAnchor(float[] out) {
		HudScene scene = editor.scene();
		if (tipModule < 0) {
			super.tooltipAnchor(out);
			return;
		}
		out[0] = editor.toUiX(scene.x(tipModule));
		out[1] = editor.toUiY(scene.y(tipModule));
		out[2] = editor.toUiX(scene.width(tipModule));
		out[3] = editor.toUiY(scene.height(tipModule));
	}
}
