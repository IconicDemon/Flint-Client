package com.flintclient.client.control.rshift;

import com.flintclient.client.control.platform.Mc263Tools;
import com.flintclient.client.platform.KeyInput;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsKeyCap;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsScreen;
import com.flintclient.client.ui.kit.ds.DsSearch;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * Keybind Search (1.0.9, direction A, picture 78 · R12): a small panel over the game to find any keybind by its name or its
 * category (Minecraft's, Flint's, other mods'), each listed with the key it's on. Enter (or a click) closes the panel and
 * presses that keybind as a key would, even one without a key of its own. Up and Down move through the results; Escape or a
 * click beside the panel closes it. The kit's look and motion; silent.
 */
public final class KeybindSearchScreen extends DsScreen {
	/** The panel: 620 px wide at GUI scale 2 (the design picture). */
	static final float PANEL_W = 310;
	static final float PAD = Ds.S16;
	static final float ROW_H = 26;
	static final float HINT_H = 22;

	private final int rows;
	private final boolean onlyUnbound;
	private @Nullable Panel panel;

	public KeybindSearchScreen(int rows, boolean onlyUnbound) {
		super("Keybind Search", 240, 140);
		this.rows = Math.max(1, rows);
		this.onlyUnbound = onlyUnbound;
	}

	/** QA captures: the panel as its key opens it (six rows, every keybind). */
	public static void openPreview() {
		com.flintclient.client.platform.MenuHost.show(new KeybindSearchScreen(6, false));
	}

	@Override
	protected void build(Node root) {
		panel = root.add(new Panel());
	}

	@Override
	protected void layoutContent(float width, float height) {
		if (panel != null) {
			panel.setBounds(0, 0, width, height);
		}
	}

	@Override
	protected void initialFocus(boolean keyboard) {
		if (panel != null) {
			focus(panel.search);
		}
	}

	/** Up and Down move through the results while you type. */
	@Override
	protected boolean keyDown(KeyInput event) {
		if (panel != null && (event.isUp() || event.isDown())) {
			return panel.keyDown(event);
		}
		return super.keyDown(event);
	}

	/** One keybind as listed: its name, its category and its key, all lowercased into one string to search. */
	private record Entry(KeyMapping mapping, String name, String category, String key, String haystack) {
	}

	private final class Panel extends Node {
		private final com.flintclient.client.ui.kit.WheelStep.Rows wheelRows = new com.flintclient.client.ui.kit.WheelStep.Rows();
		private final TextLine hint = DsType.line(DsType.CAPTION, "Enter uses it  ·  Esc closes");
		private final TextLine empty = DsType.line(DsType.BODY, "No keybind matches");
		private final TextLine[] names;
		private final TextLine[] categories;
		private final TextLine[] keys;
		final DsSearch search = add(new DsSearch("Search keybinds"));
		private final List<Entry> all = new ArrayList<>();
		private final List<Entry> shown = new ArrayList<>();
		private int first;
		private int highlighted;
		private float px;
		private float py;
		private float pw;
		private float ph;
		private float listY;

		Panel() {
			names = new TextLine[rows];
			categories = new TextLine[rows];
			keys = new TextLine[rows];
			for (int i = 0; i < rows; i++) {
				names[i] = DsType.line(DsType.LABEL, "");
				categories[i] = DsType.line(DsType.CAPTION, "");
				keys[i] = DsType.line(DsType.CAPTION, "");
			}
			search.name("Search keybinds");
			search.onChange(text -> refilter());
			search.onSubmit(text -> use());
			search.onEscape(KeybindSearchScreen.this::closeRequested);
			KeyMapping[] mappings = Minecraft.getInstance().options.keyMappings;
			for (KeyMapping mapping : Arrays.asList(mappings)) {
				if (onlyUnbound && !mapping.isUnbound()) {
					continue;
				}
				String name = Component.translatable(mapping.getName()).getString();
				String category = mapping.getCategory().label().getString();
				String key = mapping.isUnbound() ? "No key" : mapping.getTranslatedKeyMessage().getString();
				all.add(new Entry(mapping, name, category, key, (name + " " + category + " " + key).toLowerCase(Locale.ROOT)));
			}
			all.sort(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
			refilter();
		}

		/** The keybinds matching every typed word: those whose name matches first (starting with it before containing it). */
		private void refilter() {
			shown.clear();
			String query = search.text().toLowerCase(Locale.ROOT).trim();
			String[] words = query.split("\\s+");
			for (Entry entry : all) {
				if (ListPicker.matches(entry.haystack(), words)) {
					shown.add(entry);
				}
			}
			if (!query.isEmpty()) {
				shown.sort(Comparator.comparingInt((Entry entry) -> rank(entry, query)));
			}
			first = 0;
			highlighted = 0;
		}

		private static int rank(Entry entry, String query) {
			String name = entry.name().toLowerCase(Locale.ROOT);
			return name.startsWith(query) ? 0 : name.contains(query) ? 1 : 2;
		}

		private void use() {
			if (highlighted < 0 || highlighted >= shown.size()) {
				return;
			}
			KeyMapping mapping = shown.get(highlighted).mapping();
			onClose();
			Mc263Tools.press(mapping);
		}

		private void move(int by) {
			if (shown.isEmpty()) {
				return;
			}
			highlighted = Math.clamp(highlighted + by, 0, shown.size() - 1);
			if (highlighted < first) {
				first = highlighted;
			} else if (highlighted >= first + rows) {
				first = highlighted - rows + 1;
			}
		}

		@Override
		public boolean interactive() {
			return true;
		}

		@Override
		public boolean keyDown(KeyInput event) {
			if (event.isDown() || event.isUp()) {
				move(event.isDown() ? 1 : -1);
				return true;
			}
			return super.keyDown(event);
		}

		private int slotAt(float mx, float my) {
			if (mx < px + Ds.S8 || mx > px + pw - Ds.S8 || my < listY) {
				return -1;
			}
			int slot = (int) Math.floor((my - listY) / ROW_H);
			return slot >= 0 && slot < rows && first + slot < shown.size() ? slot : -1;
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			if (!(mx >= px && mx < px + pw && my >= py && my < py + ph)) {
				closeRequested();
				return true;
			}
			int slot = slotAt(mx, my);
			if (slot >= 0) {
				highlighted = first + slot;
				use();
			}
			return true;
		}

		@Override
		public boolean scroll(float mx, float my, double amount) {
			first = Math.clamp(first + wheelRows.rows(amount, ROW_H, wheelNotch()), 0, Math.max(0, shown.size() - rows));
			return true;
		}

		@Override
		protected void layout() {
			pw = Math.min(PANEL_W, w - 2 * Ds.S16);
			ph = Ds.S16 + Ds.H_MD + Ds.S8 + rows * ROW_H + Ds.S8 + HINT_H;
			px = x + (w - pw) / 2;
			py = y + Math.max(Ds.S16, (h - ph) * 0.38F);
			search.setBounds(px + Ds.S8, py + Ds.S8, pw - 2 * Ds.S8, Ds.H_MD);
			listY = py + Ds.S8 + Ds.H_MD + Ds.S8;
		}

		@Override
		protected void paint(Canvas c) {
			DsPaint.elevation(c, px, py, pw, ph, Ds.rPanel(), 3);
			DsPaint.surface(c, px, py, pw, ph, Ds.rPanel(), DsTheme.SURFACE_1, DsTheme.LINE);
			float inner = px + Ds.S8;
			float right = px + pw - Ds.S8;
			KitScreen screen = screen();
			int hover = screen != null ? slotAt(screen.mouseX(), screen.mouseY()) : -1;
			if (shown.isEmpty()) {
				DsPaint.text(c, empty, inner + Ds.S8, listY + ROW_H / 2, right - inner - Ds.S8, DsTheme.TEXT_2);
			}
			for (int slot = 0; slot < rows && first + slot < shown.size(); slot++) {
				int index = first + slot;
				Entry entry = shown.get(index);
				float top = listY + slot * ROW_H;
				float cy = top + ROW_H / 2;
				if (index == highlighted || slot == hover) {
					DsPaint.surface(c, inner, top, right - inner, ROW_H, Ds.rControl(), index == highlighted ? DsTheme.SELECTED : DsTheme.HOVER, 0);
				}
				keys[slot].set(entry.key());
				float keyX;
				if (entry.mapping().isUnbound()) {
					float kw = DsPaint.width(c, keys[slot]);
					keyX = right - Ds.S8 - kw;
					DsPaint.text(c, keys[slot], keyX, cy, kw + 1, DsTheme.TEXT_3);
				} else {
					float kw = Math.min(Math.max(DsKeyCap.HEIGHT, DsPaint.width(c, keys[slot]) + Ds.S12), (right - inner) * 0.4F);
					keyX = right - Ds.S8 - kw;
					DsKeyCap.paintCap(c, keys[slot], keyX, cy - DsKeyCap.HEIGHT / 2, kw, DsTheme.TEXT_2);
				}
				names[slot].set(entry.name());
				categories[slot].set(entry.category());
				float textX = inner + Ds.S8;
				float textW = Math.max(20, keyX - Ds.S8 - textX);
				DsPaint.text(c, names[slot], textX, cy - 4.5F, textW, DsTheme.TEXT);
				DsPaint.text(c, categories[slot], textX, cy + 5, textW, DsTheme.TEXT_3);
			}
			if (shown.size() > rows) {
				float trackH = rows * ROW_H;
				float thumbH = Math.max(12, trackH * rows / shown.size());
				float thumbY = listY + (trackH - thumbH) * first / Math.max(1, shown.size() - rows);
				// The kit's one scroll bar, in the strip at the panel's right edge.
				com.flintclient.client.ui.kit.ScrollView.paintThumb(c, px + pw - Ds.S4 - com.flintclient.client.ui.kit.ScrollView.BAR_SLOT, thumbY,
					thumbH, false);
			}
			float hintTop = py + ph - HINT_H;
			DsPaint.divider(c, px, hintTop, pw, DsTheme.LINE);
			DsPaint.text(c, hint, px + Ds.S16, hintTop + HINT_H / 2, pw - 2 * Ds.S16, DsTheme.TEXT_3);
		}
	}
}
