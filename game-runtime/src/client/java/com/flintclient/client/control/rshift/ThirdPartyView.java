package com.flintclient.client.control.rshift;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsBadge;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;

/**
 * Third-party mods in the mods page ({@link ModGridView}'s "Installed" filter): the profile's other Fabric mods in one card
 * on the cards' own surface, sized to its rows. Each row: the mod's own icon (or its initial on a quiet tile), its name and
 * version (build metadata left out), and its own one-line description; a mod known to break Flint has a neutral "Not
 * compatible" chip, why in one line under its name, and a text-only Remove that opens the Library, where mods are taken out.
 */
final class ThirdPartyView extends Node {
	/** The icon's tile, in units (32 px at GUI 2). */
	private static final float WELL = 16;
	/** The scroll around it starts this far up and left of the page column (the grid's room for the hover border): the card
	 * starts on the column's edge, in line with the page title. */
	private static final float INSET = Ds.S4;
	private final List<Row> rows = new ArrayList<>();

	ThirdPartyView() {
		for (ThirdPartyMods.Entry e : ThirdPartyMods.list()) {
			rows.add(add(new Row(e)));
		}
	}

	int count() {
		return rows.size();
	}

	@Override
	public float prefHeight(float width) {
		if (rows.isEmpty()) {
			return 0;
		}
		float total = INSET;
		for (Row r : rows) {
			total += r.prefHeight(width - INSET);
		}
		return total;
	}

	@Override
	protected void layout() {
		float at = y + INSET;
		for (Row r : rows) {
			float rh = r.prefHeight(w - INSET);
			r.setBounds(x + INSET, at, w - INSET, rh);
			at += rh;
		}
	}

	@Override
	protected void paint(Canvas c) {
		if (rows.isEmpty()) {
			return;
		}
		// The cards' own surface and edge, sized to the rows (no see-through pane, no empty space under it).
		DsPaint.surface(c, x + INSET, y + INSET, w - INSET, prefHeight(w) - INSET, Ds.rCard(), DsTheme.SURFACE_1, DsTheme.LINE);
		for (int i = 1; i < rows.size(); i++) {
			Row r = rows.get(i);
			DsPaint.divider(c, r.x() + Ds.S24, r.y(), r.width() - 2 * Ds.S24, DsTheme.LINE);
		}
	}

	/** Opens the Library, where a mod is taken out of the profile (it goes after a restart); without the app, says where. */
	private void openLibrary() {
		if (screen() instanceof FlintMenu menu) {
			if (MenuHost.libraryOffered()) {
				menu.openOver(new FlintLibraryScreen(menu));
			} else {
				menu.toasts().show(DsIcon.INFO_CIRCLE, "Open the Flint app to remove mods");
			}
		}
	}

	/** One installed mod: icon, name and version, its description (or why it doesn't work with Flint), the chip and Remove. */
	private final class Row extends Node {
		private final ThirdPartyMods.Entry entry;
		private final TextLine name;
		private final TextLine version;
		private final TextLine line;
		private final TextLine initial;
		private final DsBadge tag;
		private final DsButton remove;

		Row(ThirdPartyMods.Entry entry) {
			this.entry = entry;
			name = DsType.line(DsType.LABEL, entry.name());
			version = DsType.line(DsType.BODY, entry.version());
			String reason = entry.reason();
			String under = reason != null ? reason : entry.description();
			line = DsType.line(DsType.BODY, under);
			String first = entry.name().isEmpty() ? "?" : entry.name().substring(0, 1).toUpperCase(Locale.ROOT);
			initial = DsType.line(DsType.STRONG, first);
			tag = add(new DsBadge("Not compatible", DsBadge.Kind.NEUTRAL));
			remove = add(new DsButton("Remove", DsButton.Kind.GHOST, ThirdPartyView.this::openLibrary).size(DsButton.Size.SM));
			remove.name("Remove " + entry.name());
			remove.tooltip("Remove " + entry.name() + "\nOpens the Library, where it is taken out of this profile");
			tag.setVisible(reason != null);
			remove.setVisible(reason != null);
			name(entry.name() + (reason != null ? ", not compatible: " + reason : ""));
		}

		@Override
		public float prefHeight(float width) {
			return line.text().isEmpty() ? Ds.ROW : Ds.ROW_DESC + Ds.S4;
		}

		@Override
		protected void layout() {
			float right = x + w - Ds.S24;
			if (remove.visible()) {
				float bw = remove.prefWidth();
				remove.setBounds(right - bw, y + (h - Ds.H_SM) / 2, bw, Ds.H_SM);
				right -= bw + Ds.S12;
			}
			if (tag.visible()) {
				float tw = tag.prefWidth();
				tag.setBounds(right - tw, y + (h - DsBadge.HEIGHT) / 2, tw, DsBadge.HEIGHT);
			}
		}

		private float textRight() {
			if (tag.visible()) {
				return tag.x() - Ds.S16;
			}
			return x + w - Ds.S24;
		}

		@Override
		protected void paint(Canvas c) {
			float wx = x + Ds.S24;
			float wy = y + (h - WELL) / 2;
			Texture icon = ThirdPartyMods.icon(entry);
			int[] size = ThirdPartyMods.iconSize(entry);
			if (icon != null && size != null) {
				int room = c.px(WELL);
				int side = Math.max(size[0], size[1]);
				// A pixel-art icon at a whole multiple of its size (crisp); a big one scaled down to the tile.
				int scale = side <= 32 ? Math.max(1, room / side) : 0;
				int dw = scale > 0 ? size[0] * scale : Math.round(room * size[0] / (float) side);
				int dh = scale > 0 ? size[1] * scale : Math.round(room * size[1] / (float) side);
				c.texture(icon, c.px(wx + WELL / 2) - dw / 2, c.px(wy + WELL / 2) - dh / 2, dw, dh, size[0], size[1], 0xFFFFFFFF);
			} else {
				// No icon of its own: its initial on a quiet tile.
				DsPaint.surface(c, wx, wy, WELL, WELL, Ds.rControl(), DsTheme.SURFACE_2, DsTheme.LINE);
				DsPaint.textCentered(c, initial, wx + WELL / 2, wy + WELL / 2, WELL, DsTheme.TEXT_2);
			}
			float tx = wx + WELL + Ds.S16;
			float room = Math.max(0, textRight() - tx);
			boolean two = !line.text().isEmpty();
			float lh = DsType.lineHeight(DsType.LABEL);
			float bh = DsType.lineHeight(DsType.BODY);
			float top = y + (h - lh - (two ? bh : 0)) / 2;
			float nw = Math.min(DsPaint.width(c, name), room);
			DsPaint.text(c, name, tx, top + lh / 2, room, DsTheme.TEXT);
			if (!version.text().isEmpty() && nw + Ds.S12 < room) {
				DsPaint.text(c, version, tx + nw + Ds.S12, top + lh / 2, room - nw - Ds.S12, DsTheme.TEXT_3);
			}
			if (two) {
				DsPaint.text(c, line, tx, top + lh + bh / 2, room, entry.reason() != null ? DsTheme.TEXT_2 : DsTheme.TEXT_3);
			}
		}
	}
}
