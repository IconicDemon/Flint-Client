package com.flintclient.client.control.rshift;

import com.flintclient.client.control.editor.HudEditor;
import com.flintclient.client.control.hud.ScaleSteps;
import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.control.model.ModuleRegistry;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.TextField;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsEmptyState;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsMotion;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsScroll;
import com.flintclient.client.ui.kit.ds.DsSearch;
import com.flintclient.client.ui.kit.ds.DsSegmented;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsToggle;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * The HUD editor's controls over the live game (design 62, direction A), all in the 1.0.9 kit: a floating toolbar at the top
 * centre (HUD editor · Undo · Redo · Snap · Grid · Done, the one primary), the "HUD mods" panel at the right (On screen, each
 * with an eye to hide or show it, and Add, the HUD mods this line runs that aren't on screen, searchable), the selected mod's
 * card beside it (its name, Settings, and its X, Y and Scale to type), and the shortcuts panel ("?" or the hint pill's key).
 * The controls step back while a mod is dragged or a box drawn, so the HUD under them can be seen. Panels never cover each
 * other: at 1280 x 720 (GUI 2) the HUD mods list scrolls, and the shortcuts panel goes beside it when there is no room below.
 */
final class HudPage extends Node {
	/** The HUD mods panel and the selected mod's card: 304 px wide. */
	private static final float PANEL_W = Ds.SIDE_W + Ds.S48;
	/** The shortcuts panel: 400 px wide, so every line fits on one line. */
	private static final float SHORTCUTS_W = 200;
	/** The smallest the HUD mods panel gets with the shortcuts panel under it (else that goes beside it). */
	private static final float MODS_MIN_H = 104;
	private static final float ROW_H = Ds.H_MD;
	/** The collapsed HUD mods panel: a tab 40 px wide (at 1080p) at the edge it docks to. */
	private static final float TAB_W = 20;
	private static final float TAB_H = Ds.S64;

	private final HudPageScreen screen;
	private final HudEditor editor;
	private final Toolbar toolbar;
	private final ModsPanel mods;
	private final PanelTab tab;
	private final ModCard card;
	private final Shortcuts shortcuts;
	/** How far the controls have stepped back for a drag (0..1). */
	private float faded;
	private final float[] sel = new float[4];
	private final float[] spot = new float[2];
	private final float[] box = new float[4];
	/** The HUD mods panel docks at the right unless the widgets crowd that side more than the left (D76). */
	private boolean dockRight = true;
	/** The HUD mods panel folded to its tab. */
	private boolean collapsed;
	/** Where the player dragged the HUD mods panel by its title (this session), or NaN: docked. */
	private float userX = Float.NaN;
	private float userY = Float.NaN;

	HudPage(HudPageScreen screen) {
		this.screen = screen;
		this.editor = screen.editor();
		editor.namer(HudPage::nameOf);
		editor.keepHintBelow(0);
		toolbar = add(new Toolbar());
		mods = add(new ModsPanel());
		tab = add(new PanelTab());
		tab.setVisible(false);
		shortcuts = add(new Shortcuts());
		shortcuts.setVisible(false);
		card = add(new ModCard());
		card.setVisible(false);
	}

	/** Folds the HUD mods panel to its tab, or opens it again. */
	private void setCollapsed(boolean value) {
		if (collapsed == value) {
			return;
		}
		collapsed = value;
		if (value && screen.focused() != null && mods.contains(screen.focused())) {
			screen.focus(null);
		}
		invalidate();
	}

	/** Whether the widgets on screen cover less of the panel's place at the right than at the left (ties: the right). */
	private boolean rightIsClear(float top, float ph) {
		float m = Ds.S32;
		float rx = x + w - m - PANEL_W;
		float lx = x + m;
		float onRight = 0;
		float onLeft = 0;
		for (int index : mods.huds) {
			if (editor.enabled(index)) {
				editor.uiBox(index, box);
				onRight += overlapArea(rx, top, PANEL_W, ph, box);
				onLeft += overlapArea(lx, top, PANEL_W, ph, box);
			}
		}
		return onRight <= onLeft;
	}

	private static float overlapArea(float ax, float ay, float aw, float ah, float[] b) {
		float ow = Math.min(ax + aw, b[2]) - Math.max(ax, b[0]);
		float oh = Math.min(ay + ah, b[3]) - Math.max(ay, b[1]);
		return ow > 0 && oh > 0 ? ow * oh : 0;
	}

	/** A HUD mod's name as the menu shows it: the catalog's, else the registry's. */
	static @Nullable String nameOf(int index) {
		if (index < 0 || index >= ModuleRegistry.size()) {
			return null;
		}
		ModuleDescriptor module = ModuleRegistry.all().get(index);
		Catalog.Mod mod = Catalog.get().modFor(module.id());
		return mod != null && mod.module() == module ? mod.name() : module.name();
	}

	/** Shown, first or again (back from the menu): the lists follow what is on screen now. */
	void shown() {
		mods.resync();
	}

	void toggleShortcuts() {
		shortcuts.setVisible(!shortcuts.visible());
		invalidate();
	}

	/** Escape: the shortcuts panel, then the Add list; false when neither was open. */
	boolean escape() {
		if (shortcuts.visible()) {
			toggleShortcuts();
			return true;
		}
		return mods.backToOnScreen();
	}

	@Override
	protected void layout() {
		float m = Ds.S32;
		float tw = toolbar.prefWidth();
		toolbar.setBounds(x + (w - tw) / 2, y + Ds.S24, tw, toolbar.prefHeight(tw));
		float top = toolbar.bottom() + Ds.S24;
		float room = y + h - m - top;
		float sh = shortcuts.prefHeight(SHORTCUTS_W);
		float want = mods.prefHeight(PANEL_W);
		// Docked on the side the widgets leave free (not while one is dragged, so the panel never jumps under the pointer).
		if (!editor.busy()) {
			dockRight = rightIsClear(top, Math.min(want, room));
		}
		float px = dockRight ? x + w - m - PANEL_W : x + m;
		float py = top;
		if (!Float.isNaN(userX)) {
			// Where the player put it, kept on screen.
			px = Math.max(x + Ds.S8, Math.min(userX, x + w - Ds.S8 - PANEL_W));
			py = Math.max(y + Ds.S8, Math.min(userY, y + h - Ds.S8 - Ds.S64));
			room = y + h - Ds.S8 - py;
		}
		boolean right = px + PANEL_W / 2 > x + w / 2;
		mods.setVisible(!collapsed);
		tab.setVisible(collapsed);
		tab.setBounds(dockRight ? x + w - TAB_W : x, top, TAB_W, TAB_H);
		if (collapsed) {
			shortcuts.setBounds(dockRight ? x + w - m - SHORTCUTS_W : x + m, top, SHORTCUTS_W, Math.min(sh, y + h - m - top));
		} else if (!shortcuts.visible()) {
			mods.setBounds(px, py, PANEL_W, Math.min(want, room));
		} else if (room - sh - Ds.S16 >= mods.minHeight(want)) {
			// Under the HUD mods panel, which scrolls if it must.
			float mh = Math.min(want, room - sh - Ds.S16);
			mods.setBounds(px, py, PANEL_W, mh);
			shortcuts.setBounds(right ? mods.right() - SHORTCUTS_W : mods.x(), mods.bottom() + Ds.S16, SHORTCUTS_W, sh);
		} else {
			// No room below (a short window): beside it, level with its top, on the screen's side of it.
			mods.setBounds(px, py, PANEL_W, Math.min(want, room));
			shortcuts.setBounds(right ? px - Ds.S16 - SHORTCUTS_W : mods.right() + Ds.S16, py, SHORTCUTS_W, Math.min(sh, room));
		}
		placeCard(true);
	}

	/**
	 * The selected mod's card shows while exactly one is selected and nothing is dragged, beside the mod: to its right, else its
	 * left, below or above, wherever it covers neither the toolbar, the panels nor the mod and its tag.
	 */
	@Override
	protected void paint(Canvas c) {
		faded = DsMotion.hover(faded, editor.busy());
		mods.poll();
		int single = editor.single();
		boolean show = single >= 0 && !editor.busy();
		if (show != card.visible()) {
			card.setVisible(show);
			if (!show && screen.focused() != null && card.contains(screen.focused())) {
				screen.focus(null);
			}
		}
		if (show) {
			card.follow(single);
			placeCard(false);
		}
	}

	private void placeCard(boolean force) {
		int single = editor.single();
		if (single < 0) {
			return;
		}
		editor.uiBox(single, sel);
		float cw = PANEL_W;
		float ch = card.prefHeight(cw);
		// The mod with its outline and its name tag above it.
		float l = sel[0] - Ds.S8;
		float t = sel[1] - Ds.S8 - TAG_H;
		float r = sel[2] + Ds.S8;
		float b = sel[3] + Ds.S8;
		float gap = Ds.S24;
		boolean found = tryAt(r + gap, sel[1], cw, ch, l, t, r, b)
			|| tryAt(l - gap - cw, sel[1], cw, ch, l, t, r, b)
			|| tryAt(l, b + gap, cw, ch, l, t, r, b)
			|| tryAt(l, t - gap - ch, cw, ch, l, t, r, b);
		if (!found) {
			clampInto(r + gap, sel[1], cw, ch);
		}
		if (force || Math.abs(spot[0] - card.x()) > 0.01F || Math.abs(spot[1] - card.y()) > 0.01F || card.width() != cw
			|| Math.abs(card.height() - ch) > 0.01F) {
			card.setBounds(spot[0], spot[1], cw, ch);
		}
	}

	/** The card at ({@code cx}, {@code cy}), kept on screen: true (and {@link #spot} set) when it covers nothing it mustn't. */
	private boolean tryAt(float cx, float cy, float cw, float ch, float l, float t, float r, float b) {
		clampInto(cx, cy, cw, ch);
		float ax = spot[0];
		float ay = spot[1];
		return !overlaps(ax, ay, cw, ch, l, t, r - l, b - t) && !overlaps(ax, ay, cw, ch, toolbar)
			&& !(mods.visible() && overlaps(ax, ay, cw, ch, mods)) && !(tab.visible() && overlaps(ax, ay, cw, ch, tab))
			&& !(shortcuts.visible() && overlaps(ax, ay, cw, ch, shortcuts));
	}

	private void clampInto(float cx, float cy, float cw, float ch) {
		float m = Ds.S16;
		spot[0] = Math.max(x + m, Math.min(cx, x + w - m - cw));
		spot[1] = Math.max(y + m, Math.min(cy, y + h - m - ch));
	}

	private static boolean overlaps(float ax, float ay, float aw, float ah, Node n) {
		return overlaps(ax, ay, aw, ah, n.x(), n.y(), n.width(), n.height());
	}

	private static boolean overlaps(float ax, float ay, float aw, float ah, float bx, float by, float bw, float bh) {
		return ax < bx + bw && bx < ax + aw && ay < by + bh && by < ay + ah;
	}

	/** The controls step back (to a fifth) while a mod is dragged or a box drawn. */
	@Override
	protected void paintChildren(Canvas c) {
		float opacity = c.opacity();
		c.setOpacity(opacity * (1 - 0.8F * faded));
		try {
			super.paintChildren(c);
		} finally {
			c.setOpacity(opacity);
		}
	}

	/** The selection's name tag over the mod (the editor's stage draws it a key cap tall): the card keeps clear of it. */
	private static final float TAG_H = com.flintclient.client.ui.kit.ds.DsKeyCap.HEIGHT;

	/** A floating surface: the card colour with its edge and the menus' elevation. */
	private static void panel(Canvas c, float x, float y, float w, float h) {
		float r = Ds.rCard();
		DsPaint.elevation(c, x, y, w, h, r, 2);
		DsPaint.surface(c, x, y, w, h, r, DsTheme.SURFACE_2, DsTheme.LINE);
	}

	// ---------- the toolbar ----------

	/** HUD editor · Undo · Redo · Snap (a switch) · Grid · Done: one row, centred at the top. */
	private final class Toolbar extends Node {
		private final TextLine title = DsType.line(DsType.STRONG, "HUD editor");
		private final DsButton undo;
		private final DsButton redo;
		private final LabelledSwitch snap;
		private final LabelledSwitch grid;
		private final DsButton done;
		private boolean couldUndo = true;
		private boolean couldRedo = true;

		Toolbar() {
			// Text only (D82), and Grid the same switch as Snap (D83).
			undo = add(new DsButton("Undo", DsButton.Kind.GHOST, editor::undo).size(DsButton.Size.SM));
			redo = add(new DsButton("Redo", DsButton.Kind.GHOST, editor::redo).size(DsButton.Size.SM));
			undo.tooltip("Undo (Ctrl + Z)");
			redo.tooltip("Redo (Ctrl + Shift + Z)");
			snap = add(new LabelledSwitch("Snap", SNAP_ICON, editor.snapping(), editor::setSnapping));
			snap.tooltip("Snap to edges, centers, other mods and Minecraft's bars (hold Alt to drag freely)");
			grid = add(new LabelledSwitch("Grid", null, editor.grid(), editor::setGrid));
			grid.tooltip("Show the dot grid");
			done = add(new DsButton("Done", DsButton.Kind.PRIMARY, editor::saveAndClose).size(DsButton.Size.SM));
			done.tooltip("Save and close (Esc)");
			name("HUD editor toolbar");
		}

		private float pad() {
			return Ds.S8;
		}

		@Override
		public float prefWidth() {
			Canvas c = measure();
			float inner = DsPaint.width(c, title) + Ds.S16 + divider() + undo.prefWidth() + Ds.S4 + redo.prefWidth() + divider()
				+ snap.prefWidth() + Ds.S4 + grid.prefWidth() + Ds.S8 + done.prefWidth();
			return (float) Math.ceil(inner + 2 * pad() + Ds.S8);
		}

		/** A divider and the room either side of it. */
		private float divider() {
			return Ds.S8 * 2 + 1;
		}

		@Override
		public float prefHeight(float width) {
			return Ds.H_SM + 2 * Ds.S8;
		}

		@Override
		public boolean interactive() {
			return true;
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			return button == Kit.LEFT_BUTTON;
		}

		@Override
		protected void layout() {
			Canvas c = measure();
			float bh = Ds.H_SM;
			float by = y + (h - bh) / 2;
			float at = x + pad() + Ds.S8 + DsPaint.width(c, title) + Ds.S16 + divider();
			undo.setBounds(at, by, undo.prefWidth(), bh);
			at = undo.right() + Ds.S4;
			redo.setBounds(at, by, redo.prefWidth(), bh);
			at = redo.right() + divider();
			snap.setBounds(at, by, snap.prefWidth(), bh);
			at = snap.right() + Ds.S4;
			grid.setBounds(at, by, grid.prefWidth(), bh);
			float dw = done.prefWidth();
			done.setBounds(x + w - pad() - dw, by, dw, bh);
		}

		@Override
		protected void paint(Canvas c) {
			boolean cu = editor.canUndo();
			if (cu != couldUndo) {
				couldUndo = cu;
				if (cu) {
					undo.setEnabled(true);
				} else {
					undo.setDisabled("Nothing to undo");
				}
			}
			boolean cr = editor.canRedo();
			if (cr != couldRedo) {
				couldRedo = cr;
				if (cr) {
					redo.setEnabled(true);
				} else {
					redo.setDisabled("Nothing to redo");
				}
			}
			snap.sync(editor.snapping());
			grid.sync(editor.grid());
			panel(c, x, y, w, h);
			DsPaint.text(c, title, x + pad() + Ds.S8, y + h / 2, 0, DsTheme.TEXT);
			int line = DsTheme.LINE;
			verticalLine(c, undo.x() - Ds.S8 - 1, line);
			verticalLine(c, redo.right() + Ds.S8, line);
		}

		private void verticalLine(Canvas c, float at, int argb) {
			int px = c.px(at);
			c.fill(px, c.px(y + Ds.S8), px + DsPaint.hairline(c), c.px(y + h - Ds.S8), argb);
		}
	}

	private static final @Nullable DsIcon SNAP_ICON = null;

	/** A label with a switch after it, one control (the whole of it flips the switch): the toolbar's Snap. Silent. */
	private static final class LabelledSwitch extends Pressable {
		private final TextLine label;
		private final @Nullable DsIcon icon;
		private final DsMotion.Tween knob;
		private final DsToggle.Listener listener;
		private boolean on;

		LabelledSwitch(String text, @Nullable DsIcon icon, boolean on, DsToggle.Listener listener) {
			super(null);
			this.label = DsType.line(DsType.LABEL, text);
			this.icon = icon;
			this.on = on;
			this.listener = listener;
			this.knob = new DsMotion.Tween(on ? 1 : 0).cubic();
			name(text);
			setAction(() -> {
				this.on = !this.on;
				// The kit switch's slide (DsToggle): 120 ms ease-out cubic, a third across on the click frame.
				knob.to(this.on ? 1 : 0, DsMotion.KNOB).lead(DsMotion.KNOB_LEAD);
				this.listener.changed(this.on);
				if (screen() != null) {
					screen().announce(this);
				}
			});
		}

		/** Follows a change made elsewhere (the knob jumps there). */
		void sync(boolean value) {
			if (value != on) {
				on = value;
				knob.snap(value ? 1 : 0);
			}
		}

		@Override
		public float prefWidth() {
			Canvas c = measure();
			return (float) Math.ceil(Ds.S12 + (icon != null ? Ds.ICON_SM + Ds.S8 : 0) + DsPaint.width(c, label) + Ds.S12 + DsToggle.TRACK_W + Ds.S12);
		}

		@Override
		public float prefHeight(float width) {
			return Ds.H_SM;
		}

		@Override
		public String narration() {
			return withReason(accessibleName() + ", switch, " + (on ? "on" : "off"));
		}

		@Override
		protected void paint(Canvas c) {
			float r = Ds.rControl();
			DsPaint.surface(c, x, y, w, h, r, DsTheme.mix(DsTheme.alpha(DsTheme.HOVER, 0), DsTheme.HOVER, hover), 0);
			int ink = DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, Math.max(hover, focus));
			float at = x + Ds.S12;
			if (icon != null) {
				DsIcons.drawCentered(c, icon, at + Ds.ICON_SM / 2, y + h / 2, Ds.ICON_SM, ink);
				at += Ds.ICON_SM + Ds.S8;
			}
			DsPaint.text(c, label, at, y + h / 2, 0, ink);
			DsToggle.paintSwitch(c, x + w - Ds.S12 - DsToggle.TRACK_W, y + (h - DsToggle.TRACK_H) / 2, knob.value(), hover, enabled());
			DsPaint.focusRing(c, x, y, w, h, r, focus);
		}
	}

	// ---------- the HUD mods panel ----------

	/**
	 * "HUD mods" with On screen / Add. On screen: the HUD mods that were on when the editor opened or were turned on since, each
	 * with an eye (hiding one keeps it in the list, dimmed, until the editor closes); a click selects it in the editor. Add: the
	 * HUD mods this line runs that aren't on screen, searchable; a click turns it on and selects it. Every change is one undo
	 * step of the editor. The list scrolls; empty, each tab says what to do next.
	 */
	private final class ModsPanel extends Node {
		private final DsSegmented tabs;
		private final DsSearch search;
		private final Column onList = new Column();
		private final Column addList = new Column();
		private final DsScroll onScroll;
		private final DsScroll addScroll;
		private final DsEmptyState noneOn;
		private final DsEmptyState allOn;
		private final DsEmptyState noMatch;
		/** Folds the panel to its tab at the screen's edge (D76). */
		private final DsButton hide;
		private final TextLine title = DsType.line(DsType.STRONG, "HUD mods");
		/** The title row is the panel's handle: dragged, the panel goes where it is put (this session). */
		private boolean moving;
		private float grabX;
		private float grabY;
		/** The HUD mods this line runs, by registry index. */
		private final int[] huds;
		/** In the On screen list (on when the editor opened, or turned on since), by registry index. */
		private final boolean[] listed = new boolean[ModuleRegistry.size()];
		/** Whether each was on at the last look, by registry index (a change elsewhere, an undo say, re-sorts the lists). */
		private final boolean[] wasOn = new boolean[ModuleRegistry.size()];
		private final OnRow[] onRows;
		private final AddRow[] addRows;
		private String query = "";

		ModsPanel() {
			List<Integer> found = new ArrayList<>();
			for (int i = 0; i < ModuleRegistry.size(); i++) {
				ModuleDescriptor module = ModuleRegistry.all().get(i);
				// Only the HUD mods this line runs (1.8.9 lists those it has a backend for).
				if (module.hud() && module.status().usable() && Catalog.runs(module)) {
					found.add(i);
				}
			}
			huds = new int[found.size()];
			onRows = new OnRow[found.size()];
			addRows = new AddRow[found.size()];
			for (int k = 0; k < huds.length; k++) {
				int index = found.get(k);
				huds[k] = index;
				String name = nameOf(index);
				onRows[k] = onList.add(new OnRow(index, name != null ? name : ""));
				addRows[k] = addList.add(new AddRow(index, name != null ? name : ""));
			}
			tabs = add(new DsSegmented(new String[] {"On screen", "Add"}, 0, i -> refresh()));
			tabs.name("HUD mods");
			search = add(new DsSearch("Search HUD mods"));
			search.name("Search HUD mods");
			search.onChange(text -> {
				query = text.toLowerCase(Locale.ROOT).trim();
				refresh();
			});
			onScroll = add(new DsScroll(onList));
			addScroll = add(new DsScroll(addList));
			// Empty: one line and, where there is a next step, its button; no picture (D81).
			noneOn = add(new DsEmptyState(null, "No HUD mods on screen", null).secondary("Add", this::showAdd));
			allOn = add(new DsEmptyState(null, "Every HUD mod is on screen", null));
			noMatch = add(new DsEmptyState(null, "No HUD mods match", null));
			hide = add(new DsButton("Hide", DsButton.Kind.GHOST, () -> setCollapsed(true)).size(DsButton.Size.SM));
			hide.tooltip("Fold to a tab at the edge (drag the title to move the panel)");
			resync();
		}

		/** The empty On screen list's next step: the Add tab. */
		private void showAdd() {
			tabs.setSelected(1);
			refresh();
		}

		/** The On screen list from what is on now (the editor opened, or came back from the menu). */
		void resync() {
			for (int index : huds) {
				boolean on = editor.enabled(index);
				listed[index] = on;
				wasOn[index] = on;
			}
			refresh();
		}

		/** Each frame: a HUD mod turned on elsewhere (an undo, say) joins the On screen list. No allocation. */
		void poll() {
			boolean changed = false;
			for (int index : huds) {
				boolean on = editor.enabled(index);
				if (on != wasOn[index]) {
					wasOn[index] = on;
					if (on && !listed[index]) {
						listed[index] = true;
					}
					changed = true;
				}
			}
			if (changed) {
				refresh();
			}
		}

		boolean onScreenTab() {
			return tabs.selected() == 0;
		}

		/** Escape on the Add tab: back to On screen. */
		boolean backToOnScreen() {
			if (onScreenTab()) {
				return false;
			}
			tabs.setSelected(0);
			refresh();
			return true;
		}

		/** Shows each row where it belongs and the empty state a tab needs. */
		void refresh() {
			int onCount = 0;
			int addCount = 0;
			int addTotal = 0;
			for (int k = 0; k < huds.length; k++) {
				int index = huds[k];
				boolean inOn = listed[index];
				onRows[k].setVisible(inOn);
				onCount += inOn ? 1 : 0;
				boolean addable = !inOn;
				addTotal += addable ? 1 : 0;
				boolean match = addable && (query.isEmpty() || addRows[k].lower.contains(query));
				addRows[k].setVisible(match);
				addCount += match ? 1 : 0;
			}
			boolean on = onScreenTab();
			onScroll.setVisible(on && onCount > 0);
			noneOn.setVisible(on && onCount == 0);
			search.setVisible(!on && addTotal > 0);
			addScroll.setVisible(!on && addCount > 0);
			allOn.setVisible(!on && addTotal == 0);
			noMatch.setVisible(!on && addTotal > 0 && addCount == 0);
			if (!search.visible() && screen.focused() == search) {
				screen.focus(null);
			}
			onList.invalidate();
			addList.invalidate();
			HudPage.this.invalidate();
		}

		/** The title row (the handle, with Hide), then On screen / Add across the panel, then the search (Add), then the list. */
		private float titleH() {
			return Ds.S8 + Ds.H_SM + Ds.S4;
		}

		private float headerH() {
			return titleH() + Ds.H_SM + Ds.S8;
		}

		private float searchH() {
			return search.visible() ? Ds.H_MD + Ds.S8 : 0;
		}

		/** The room under the list (the shortcuts are the bottom pill's "?" and the key: one hint, D78). */
		private float footerH() {
			return Ds.S8;
		}

		/** The least height it can have beside the shortcuts panel: a list scrolls; an empty state needs all of its room. */
		float minHeight(float want) {
			boolean list = onScroll.visible() || addScroll.visible();
			return list ? Math.min(want, MODS_MIN_H) : want;
		}

		@Override
		public float prefHeight(float width) {
			float body;
			if (noneOn.visible()) {
				body = noneOn.prefHeight(width);
			} else if (allOn.visible()) {
				body = allOn.prefHeight(width);
			} else if (noMatch.visible()) {
				body = noMatch.prefHeight(width);
			} else {
				body = (onScreenTab() ? onList : addList).prefHeight(width - 2 * Ds.S8);
			}
			return headerH() + searchH() + body + footerH();
		}

		@Override
		public boolean interactive() {
			return true;
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			if (button != Kit.LEFT_BUTTON) {
				return false;
			}
			if (my < y + titleH()) {
				moving = true;
				grabX = mx - x;
				grabY = my - y;
			}
			return true;
		}

		@Override
		public void mouseDrag(float mx, float my) {
			if (moving) {
				userX = mx - grabX;
				userY = my - grabY;
				HudPage.this.invalidate();
			}
		}

		@Override
		public void mouseUp(float mx, float my, int button) {
			moving = false;
		}

		@Override
		protected void layout() {
			float in = Ds.S8;
			float hw = hide.prefWidth();
			hide.setBounds(x + w - in - hw, y + Ds.S8, hw, Ds.H_SM);
			tabs.setBounds(x + in, y + titleH(), w - 2 * in, Ds.H_SM);
			float top = y + headerH();
			if (search.visible()) {
				search.setBounds(x + in, top, w - 2 * in, Ds.H_MD);
				top += searchH();
			}
			float bottom = y + h - footerH();
			float bodyH = Math.max(0, bottom - top);
			onScroll.setBounds(x + in, top, w - 2 * in, bodyH);
			addScroll.setBounds(x + in, top, w - 2 * in, bodyH);
			noneOn.setBounds(x, top, w, bodyH);
			allOn.setBounds(x, top, w, bodyH);
			noMatch.setBounds(x, top, w, bodyH);
		}

		@Override
		protected void paint(Canvas c) {
			panel(c, x, y, w, h);
			DsPaint.text(c, title, x + Ds.S12, hide.y() + hide.height() / 2, hide.x() - x - Ds.S12 - Ds.S8, DsTheme.TEXT);
		}
	}

	/** The folded HUD mods panel: a tab 40 px wide at the edge it docks to; pressed, the panel opens again. */
	private final class PanelTab extends Pressable {
		PanelTab() {
			super(null);
			setAction(() -> setCollapsed(false));
			name("Show HUD mods");
			tooltip("Show HUD mods");
		}

		@Override
		protected void paint(Canvas c) {
			float r = Ds.rControl();
			DsPaint.elevation(c, x, y, w, h, r, 2);
			DsPaint.surface(c, x, y, w, h, r, DsTheme.mix(DsTheme.SURFACE_2, DsTheme.SURFACE_3, hover), DsTheme.LINE);
			int ink = DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, Math.max(hover, focus));
			DsIcons.drawCentered(c, dockRight ? DsIcon.CHEVRON_LEFT : DsIcon.CHEVRON_RIGHT, x + w / 2, y + h / 2, Ds.ICON_SM, ink);
			DsPaint.focusRing(c, x, y, w, h, r, focus);
		}
	}

	/** Stacks its visible rows. */
	private static final class Column extends Node {
		@Override
		public float prefHeight(float width) {
			float n = 0;
			for (int i = 0; i < childCount(); i++) {
				if (child(i).visible()) {
					n++;
				}
			}
			return n * ROW_H;
		}

		@Override
		protected void layout() {
			float at = y;
			for (int i = 0; i < childCount(); i++) {
				Node e = child(i);
				if (e.visible()) {
					e.setBounds(x, at, w, ROW_H);
					at += ROW_H;
				}
			}
		}
	}

	/** One HUD mod on screen: its name (dimmed when hidden) and its eye; a click selects it in the editor. */
	private final class OnRow extends Pressable {
		private final int index;
		private final TextLine label;
		private final DsIconButton eye;
		private boolean eyeOn = true;

		OnRow(int index, String name) {
			super(null);
			this.index = index;
			this.label = DsType.line(DsType.LABEL, name);
			name(name);
			setAction(() -> {
				if (editor.enabled(index)) {
					editor.select(index);
				}
			});
			eye = add(new DsIconButton(DsIcon.EYE, "Hide " + name, () -> editor.setEnabled(index, !editor.enabled(index)))
				.size(DsButton.Size.SM));
		}

		@Override
		public String narration() {
			boolean on = editor.enabled(index);
			return accessibleName() + (on ? (editor.inGroup(index) ? ", selected" : "") : ", hidden");
		}

		@Override
		protected void layout() {
			float s = Ds.H_SM;
			eye.setBounds(x + w - Ds.S4 - s, y + (h - s) / 2, s, s);
		}

		@Override
		protected void paint(Canvas c) {
			boolean on = editor.enabled(index);
			if (on != eyeOn) {
				eyeOn = on;
				eye.setIcon(on ? DsIcon.EYE : DsIcon.EYE_OFF);
				eye.tooltip((on ? "Hide " : "Show ") + accessibleName());
				eye.name((on ? "Hide " : "Show ") + accessibleName());
			}
			boolean chosen = on && editor.inGroup(index);
			int fill = chosen ? DsTheme.SELECTED : DsTheme.mix(DsTheme.alpha(DsTheme.HOVER, 0), DsTheme.HOVER, hover);
			DsPaint.surface(c, x, y + 1, w, h - 2, Ds.rControl(), fill, 0);
			int ink = !on ? DsTheme.TEXT_3 : chosen ? DsTheme.TEXT : DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, Math.max(hover, focus));
			DsPaint.text(c, label, x + Ds.S8, y + h / 2, eye.x() - x - Ds.S8 - Ds.S4, ink);
			DsPaint.focusRing(c, x, y + 1, w, h - 2, Ds.rControl(), focus);
		}
	}

	/** One HUD mod that isn't on screen: its name and a plus; a click turns it on and selects it. */
	private final class AddRow extends Pressable {
		private final int index;
		private final TextLine label;
		final String lower;

		AddRow(int index, String name) {
			super(null);
			this.index = index;
			this.label = DsType.line(DsType.LABEL, name);
			this.lower = name.toLowerCase(Locale.ROOT);
			name("Add " + name);
			setAction(this::addIt);
		}

		private void addIt() {
			boolean keyboard = screen.focusVisible();
			editor.setEnabled(index, true);
			mods.listed[index] = true;
			mods.wasOn[index] = editor.enabled(index);
			mods.tabs.setSelected(0);
			mods.refresh();
			if (keyboard) {
				// From the keyboard: the editing surface takes focus, so the arrow keys move the new mod straight away.
				editor.focusStage();
			} else {
				screen.focus(null);
			}
		}

		@Override
		protected void paint(Canvas c) {
			int fill = DsTheme.mix(DsTheme.alpha(DsTheme.HOVER, 0), DsTheme.HOVER, hover);
			DsPaint.surface(c, x, y + 1, w, h - 2, Ds.rControl(), fill, 0);
			int ink = DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, Math.max(hover, focus));
			float icon = Ds.ICON_SM;
			DsPaint.text(c, label, x + Ds.S8, y + h / 2, w - Ds.S8 - Ds.S16 - icon, ink);
			DsIcons.drawCentered(c, DsIcon.PLUS, x + w - Ds.S8 - icon / 2, y + h / 2, icon, ink);
			DsPaint.focusRing(c, x, y + 1, w, h - 2, Ds.rControl(), focus);
		}
	}

	// ---------- the selected mod's card ----------

	/**
	 * Beside the one HUD mod selected: its name, Settings (its page in the menu) and boxes to type its exact place (X and Y, in
	 * GUI pixels from the top left) and size (25 % to 400 %). Enter (or leaving a box) applies it, one undo step; the boxes follow
	 * the mod as it moves.
	 */
	private final class ModCard extends Node {
		private final TextLine name = DsType.line(DsType.STRONG, "");
		private final DsButton settings;
		private final NumberBox xBox;
		private final NumberBox yBox;
		private final NumberBox scaleBox;
		private int shownFor = -1;

		ModCard() {
			settings = add(new DsButton("Settings", DsButton.Kind.GHOST, this::openSettings).size(DsButton.Size.SM)
				.trailingIcon(DsIcon.CHEVRON_RIGHT));
			xBox = add(new NumberBox("X", "X position", this::apply));
			yBox = add(new NumberBox("Y", "Y position", this::apply));
			scaleBox = add(new NumberBox("Scale", "Scale", this::apply));
		}

		/** Its page in the Flint menu (as today: the window opens on it); leaving the menu comes back here. */
		private void openSettings() {
			if (shownFor < 0) {
				return;
			}
			ModMenuScreen.showModule(ModuleRegistry.all().get(shownFor).id());
			screen.openWindow();
		}

		/** Follows the selection: its name, and the boxes (unless one is being typed in). */
		void follow(int index) {
			if (shownFor != index) {
				shownFor = index;
				String n = nameOf(index);
				name.set(n != null ? n : "");
				settings.name("Settings for " + name.text());
			}
			xBox.show(Math.round(editor.left(index)), false);
			yBox.show(Math.round(editor.top(index)), false);
			scaleBox.show(Math.round(ScaleSteps.snap(editor.scale(index)) * 100), true);
		}

		private void apply() {
			int i = editor.single();
			if (i < 0) {
				return;
			}
			Float px = xBox.number(false);
			Float py = yBox.number(false);
			if (px != null && py != null && (Math.round(px) != Math.round(editor.left(i)) || Math.round(py) != Math.round(editor.top(i)))) {
				editor.placeAt(i, px, py);
			}
			Float s = scaleBox.number(true);
			if (s != null) {
				editor.sizeTo(i, s);
			}
			xBox.forget();
			yBox.forget();
			scaleBox.forget();
		}

		@Override
		public float prefHeight(float width) {
			return Ds.S12 + Ds.H_SM + Ds.S8 + Ds.H_SM + Ds.S12;
		}

		@Override
		public boolean interactive() {
			return true;
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			return button == Kit.LEFT_BUTTON;
		}

		@Override
		protected void layout() {
			float in = Ds.S12;
			float sw = settings.prefWidth();
			settings.setBounds(x + w - Ds.S8 - sw, y + in, sw, Ds.H_SM);
			float fy = y + in + Ds.H_SM + Ds.S8;
			float gap = Ds.S8;
			float inner = w - 2 * in - 2 * gap;
			// X and Y share the room; Scale is a little wider for its word.
			float scaleW = (float) Math.floor(inner * 0.38F);
			float each = (float) Math.floor((inner - scaleW) / 2);
			xBox.setBounds(x + in, fy, each, Ds.H_SM);
			yBox.setBounds(xBox.right() + gap, fy, each, Ds.H_SM);
			scaleBox.setBounds(yBox.right() + gap, fy, x + w - in - yBox.right() - gap, Ds.H_SM);
		}

		@Override
		protected void paint(Canvas c) {
			panel(c, x, y, w, h);
			DsPaint.text(c, name, x + Ds.S12, settings.y() + settings.height() / 2, settings.x() - x - Ds.S12 - Ds.S4, DsTheme.TEXT);
		}
	}

	/**
	 * A small number box in a well with its name inside ("X 32", "Scale 100%"): the kit's text editing, its well drawn round
	 * both. A click anywhere on it edits the number.
	 */
	private final class NumberBox extends Node {
		private final TextLine prefix;
		private final Field field;
		private final Runnable apply;
		private int value = Integer.MIN_VALUE;
		private int lookVersion = -1;
		private float prefixW = -1;

		NumberBox(String prefix, String what, Runnable apply) {
			this.prefix = DsType.line(DsType.CAPTION, prefix);
			this.apply = apply;
			this.field = add(new Field());
			field.name(what);
			field.onSubmit(text -> apply.run());
		}

		/** Shows {@code v} (a percent when {@code percent}) unless the box is being typed in. */
		void show(int v, boolean percent) {
			if (screen.focused() == field || v == value) {
				return;
			}
			value = v;
			field.setText(percent ? v + "%" : Integer.toString(v));
		}

		/** The next {@link #show} writes the box again (after an apply). */
		void forget() {
			value = Integer.MIN_VALUE;
		}

		/**
		 * What was typed, or null when it isn't a number. A scale reads "125%", "125" or "1.25" (×): with a percent sign or over
		 * 8, it is a percent.
		 */
		@Nullable Float number(boolean scale) {
			String text = field.text().trim();
			boolean percent = text.indexOf('%') >= 0;
			String t = text.replace("%", "").replace("×", "").replace("x", "").replace("X", "").replace(",", ".").trim();
			try {
				float v = Float.parseFloat(t);
				if (!Float.isFinite(v)) {
					return null;
				}
				if (scale && (percent || v > 8)) {
					v = v / 100.0F;
				}
				return v;
			} catch (NumberFormatException e) {
				return null;
			}
		}

		@Override
		public boolean interactive() {
			return true;
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			if (button == Kit.LEFT_BUTTON) {
				screen.focus(field);
			}
			return false;
		}

		@Override
		protected void layout() {
			Canvas c = measure();
			prefixW = DsPaint.width(c, prefix);
			float left = Ds.S8 + prefixW + Ds.S4;
			field.setBounds(x + left, y, Math.max(1, w - left - Ds.S4), h);
		}

		@Override
		protected void paint(Canvas c) {
			if (lookVersion != DsTheme.version()) {
				lookVersion = DsTheme.version();
				field.look(new TextField.Look(DsType.BODY, 0, 0, 0, 0, 0, 0, 0, 0, DsTheme.TEXT, DsTheme.TEXT_4, 0));
			}
			boolean active = screen.focused() == field;
			float r = Ds.rControl();
			int edge = active ? DsTheme.LINE_FOCUS : DsTheme.mix(DsTheme.LINE_STRONG, DsTheme.LINE_FOCUS, hoverOf());
			DsPaint.surface(c, x, y, w, h, r, DsTheme.WELL, edge);
			DsPaint.text(c, prefix, x + Ds.S8, y + h / 2, 0, DsTheme.TEXT_3);
		}

		private float hoverOf() {
			return screen.hovered() == field || screen.hovered() == this ? 1 : 0;
		}

		/** The editing part: no look of its own (the box draws the well); leaving it applies what was typed. */
		private final class Field extends TextField {
			Field() {
				super("", 7);
			}

			@Override
			protected void focusChanged(boolean focused) {
				super.focusChanged(focused);
				if (!focused) {
					apply.run();
				}
			}
		}
	}

	// ---------- the shortcuts panel ----------

	/** Every key and gesture of the editor, each one working ("?" shows and hides it; Esc closes it). */
	private final class Shortcuts extends Node {
		private static final float LINE = 13;
		private static final float KEY_W = 64;
		private final String[][] rows = {
			{"Drag", "Move; snaps to edges and mods"},
			{"Alt", "Hold while dragging: no snapping"},
			{"Shift + click", "Add to the selection"},
			{"Right-drag", "Select several in a box"},
			{"Arrows", "Nudge 1 · Shift ½ · Ctrl 10"},
			{"Wheel or [ ]", "Scale"},
			{"Space", "Reset size"},
			{"Tab", "Select the next mod"},
			{"Ctrl + Z", "Undo · with Shift: redo"}};
		private final TextLine title = DsType.line(DsType.STRONG, "Shortcuts");
		private final TextLine[] keys = new TextLine[rows.length];
		private final TextLine[] actions = new TextLine[rows.length];
		private final DsIconButton close;

		Shortcuts() {
			for (int i = 0; i < rows.length; i++) {
				keys[i] = DsType.line(DsType.LABEL, rows[i][0]);
				actions[i] = DsType.line(DsType.BODY, rows[i][1]);
			}
			close = add(new DsIconButton(DsIcon.X, "Close shortcuts (?)", HudPage.this::toggleShortcuts).size(DsButton.Size.SM));
			name("Shortcuts");
		}

		@Override
		public float prefHeight(float width) {
			return Ds.S12 + Ds.H_SM + Ds.S4 + rows.length * LINE + Ds.S12;
		}

		@Override
		public boolean interactive() {
			return true;
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			return button == Kit.LEFT_BUTTON;
		}

		@Override
		protected void layout() {
			float s = Ds.H_SM;
			close.setBounds(x + w - Ds.S8 - s, y + Ds.S12, s, s);
		}

		@Override
		protected void paint(Canvas c) {
			panel(c, x, y, w, h);
			float in = Ds.S12;
			DsPaint.text(c, title, x + in, close.y() + close.height() / 2, close.x() - x - in, DsTheme.TEXT);
			float top = y + Ds.S12 + Ds.H_SM + Ds.S4;
			for (int i = 0; i < rows.length; i++) {
				float cy = top + i * LINE + LINE / 2;
				if (cy + LINE / 2 > y + h) {
					break;
				}
				DsPaint.text(c, keys[i], x + in, cy, KEY_W - Ds.S4, DsTheme.TEXT);
				DsPaint.text(c, actions[i], x + in + KEY_W, cy, w - 2 * in - KEY_W, DsTheme.TEXT_2);
			}
		}
	}
}
