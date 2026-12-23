package com.flintclient.client.control.rshift;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.feature.Features;
import com.flintclient.client.control.feature.PackFolders;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.UtilityMods.PackOrganizer;
import com.flintclient.client.control.platform.Mc263Packs;
import com.flintclient.client.control.platform.Mc263Packs.PackInfo;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsCard;
import com.flintclient.client.ui.kit.ds.DsListRow;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsSearch;
import com.flintclient.client.ui.kit.ds.DsTextField;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsToggle;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Pack Organizer's page body, drawn with the mod page's own parts (kit search, rows, switches and text buttons, one column, the
 * cards' surface): every installed resource pack, grouped in Flint's folders (then Unsorted), with a search, a way to make,
 * rename and delete folders, each pack's folder, and its on/off switch. Switches only mark a change; Apply turns the packs on
 * or off through Minecraft (which reloads resources), Discard forgets the changes. Folders are labels ({@link PackFolders}):
 * moving a pack between them changes nothing in Minecraft.
 */
public final class PacksPanel extends Node {
	private final DsSearch search = add(new DsSearch("Search packs"));
	private final DsButton newFolder;
	private final DsButton apply;
	private final DsButton discard;
	private final TextLine pending = DsType.line(DsType.BODY, "");
	private final TextLine empty = DsType.line(DsType.BODY, "");
	private final List<Node> items = new ArrayList<>();
	private final Map<String, Boolean> changes = new LinkedHashMap<>();
	private List<PackInfo> packs = List.of();
	private String builtFor = "\0";
	private String deleteAsked = "";
	private long deleteAskedAt;

	public PacksPanel() {
		newFolder = add(new DsButton("New folder", DsButton.Kind.SECONDARY, () -> {
			Features.packFolders().create("New folder");
			builtFor = "\0";
		}).size(DsButton.Size.SM));
		apply = add(new DsButton("Apply", DsButton.Kind.PRIMARY, this::applyChanges).size(DsButton.Size.SM));
		discard = add(new DsButton("Discard", DsButton.Kind.GHOST, () -> {
			changes.clear();
			builtFor = "\0";
		}).size(DsButton.Size.SM));
		search.name("Search packs");
		search.onChange(text -> builtFor = "\0");
		reload();
	}

	private static ModuleState module() {
		return ControlState.layout().module(PackOrganizer.ID);
	}

	private void reload() {
		packs = Mc263Packs.packs();
		builtFor = "\0";
	}

	private void applyChanges() {
		if (!changes.isEmpty()) {
			Mc263Packs.apply(new LinkedHashMap<>(changes));
			changes.clear();
			reload();
		}
	}

	private boolean on(PackInfo pack) {
		return changes.getOrDefault(pack.id(), pack.selected());
	}

	private void toggle(PackInfo pack) {
		boolean want = !on(pack);
		if (want == pack.selected()) {
			changes.remove(pack.id());
		} else {
			changes.put(pack.id(), want);
		}
	}

	/** What the list depends on; the rows are rebuilt when it changes (and never while a folder name is being typed). */
	private String signature() {
		ModuleState m = module();
		return Features.packFolders().revision() + "|" + search.text() + "|" + m.bool(PackOrganizer.SHOW_INCOMPATIBLE) + "|"
			+ m.option(PackOrganizer.SORT) + "|" + packs.size() + "|" + changes.hashCode();
	}

	private boolean editing() {
		KitScreen screen = screen();
		if (screen == null || screen.focused() == null) {
			return false;
		}
		for (Node n = screen.focused(); n != null; n = n.parent()) {
			if (n instanceof FolderHead) {
				return true;
			}
		}
		return false;
	}

	private void rebuild() {
		builtFor = signature();
		for (Node item : items) {
			remove(item);
		}
		items.clear();
		ModuleState m = module();
		boolean incompatible = m.bool(PackOrganizer.SHOW_INCOMPATIBLE);
		boolean onFirst = m.option(PackOrganizer.SORT) == 1;
		String query = search.text();
		PackFolders folders = Features.packFolders();
		List<PackInfo> shown = new ArrayList<>();
		for (PackInfo pack : packs) {
			if ((incompatible || pack.compatible()) && PackFolders.matches(query, pack.title(), pack.description())) {
				shown.add(pack);
			}
		}
		Comparator<PackInfo> byName = Comparator.comparing(PackInfo::title, String.CASE_INSENSITIVE_ORDER);
		shown.sort(onFirst ? Comparator.comparing((PackInfo p) -> !on(p)).thenComparing(byName) : byName);
		List<String> groups = new ArrayList<>(folders.folders());
		groups.add(null);
		for (String group : groups) {
			List<PackInfo> inGroup = new ArrayList<>();
			for (PackInfo pack : shown) {
				if (Objects.equals(folders.folderOf(pack.id()), group)) {
					inGroup.add(pack);
				}
			}
			if (group == null && inGroup.isEmpty() && !folders.folders().isEmpty()) {
				continue;
			}
			items.add(add(new FolderHead(group, inGroup.size())));
			if (!inGroup.isEmpty()) {
				DsCard card = new DsCard().padding(0);
				DsListRow last = null;
				for (PackInfo pack : inGroup) {
					last = card.add(packRow(pack));
				}
				if (last != null) {
					last.divider(false);
				}
				items.add(add(card));
			}
		}
		invalidate();
		if (parent() != null) {
			parent().invalidate();
		}
	}

	private float barHeight() {
		return Math.max(search.prefHeight(0), Ds.H_SM);
	}

	private float gapAfter(Node item) {
		return item instanceof FolderHead ? Ds.S8 : Ds.S24;
	}

	@Override
	public float prefHeight(float width) {
		float total = barHeight() + Ds.S24;
		for (Node item : items) {
			total += item.prefHeight(width) + gapAfter(item);
		}
		if (items.isEmpty()) {
			total += DsType.lineHeight(DsType.BODY) + Ds.S24;
		}
		return total + (changes.isEmpty() ? 0 : Ds.H_SM + Ds.S16);
	}

	@Override
	protected void layout() {
		float bar = barHeight();
		float nw = newFolder.prefWidth();
		newFolder.setBounds(x + w - nw, y + (bar - Ds.H_SM) / 2, nw, Ds.H_SM);
		search.setBounds(x, y, Math.max(100, x + w - nw - Ds.S12 - x), bar);
		float top = y + bar + Ds.S24;
		for (Node item : items) {
			float ih = item.prefHeight(w);
			item.setBounds(x, top, w, ih);
			top += ih + gapAfter(item);
		}
		boolean any = !changes.isEmpty();
		apply.setVisible(any);
		discard.setVisible(any);
		if (any) {
			float aw = apply.prefWidth();
			apply.setBounds(x + w - aw, top, aw, Ds.H_SM);
			float dw = discard.prefWidth();
			discard.setBounds(apply.x() - Ds.S8 - dw, top, dw, Ds.H_SM);
		}
	}

	@Override
	protected void paint(Canvas c) {
		if (!signature().equals(builtFor) && !editing()) {
			rebuild();
		}
		if (!changes.isEmpty()) {
			int n = changes.size();
			pending.set(n + (n == 1 ? " pack change" : " pack changes") + " waiting · Apply reloads resources");
			DsPaint.text(c, pending, x, apply.y() + Ds.H_SM / 2, Math.max(0, discard.x() - Ds.S16 - x), DsTheme.TEXT_2);
		}
		if (items.isEmpty()) {
			empty.set(packs.isEmpty() ? "No resource packs found" : "No pack matches the search");
			DsPaint.text(c, empty, x, y + barHeight() + Ds.S24 + DsType.lineHeight(DsType.BODY) / 2, w, DsTheme.TEXT_3);
		}
	}

	/** One pack as a kit row: its name and description (or the version it is made for), its folder, and its switch. */
	private DsListRow packRow(PackInfo pack) {
		String under = pack.compatible() ? pack.description() : pack.compatibility();
		DsToggle toggle = new DsToggle(on(pack), v -> {
			if (v != on(pack)) {
				toggle(pack);
				invalidate();
			}
		});
		toggle.name((pack.selected() ? "Turn off " : "Turn on ") + pack.title());
		RowFactory.Picker folder = new RowFactory.Picker(() -> {
			String f = Features.packFolders().folderOf(pack.id());
			return f == null ? "Unsorted" : f;
		}, null);
		folder.action = () -> {
			PackFolders folders = Features.packFolders();
			folders.move(pack.id(), folders.next(folders.folderOf(pack.id())));
		};
		folder.name("Folder of " + pack.title());
		folder.tooltip("Folder\nPress to move it to the next folder");
		DsListRow row = new DsListRow(pack.title(), under == null || under.isEmpty() ? null : under.split("\n", 2)[0].trim()) {
			@Override
			protected void paint(Canvas c) {
				boolean value = on(pack);
				if (toggle.on() != value) {
					toggle.setOn(value);
				}
				super.paint(c);
			}
		};
		row.control(new RowFactory.Inline(folder, toggle));
		if (pack.required()) {
			toggle.setDisabled("Minecraft needs this pack");
		}
		return row;
	}

	/** A folder's header: its name (renamed in place), how many packs, and Delete (press twice). Unsorted can't be changed. */
	private final class FolderHead extends Node {
		private final TextLine title = DsType.line(DsType.TITLE, "");
		private final TextLine count = DsType.line(DsType.BODY, "");
		private final @Nullable DsTextField name;
		private final @Nullable DsButton delete;
		private final @Nullable String folder;

		FolderHead(@Nullable String folder, int packs) {
			this.folder = folder;
			title.set(folder == null ? "Unsorted" : folder);
			count.set(packs == 1 ? "1 pack" : packs + " packs");
			if (folder != null) {
				DsTextField field = add(new DsTextField("Folder name", PackFolders.MAX_NAME));
				field.setText(folder);
				field.name("Rename folder " + folder);
				field.onSubmit(text -> {
					if (!Features.packFolders().rename(folder, text)) {
						field.setText(folder);
					}
					KitScreen screen = screen();
					if (screen != null) {
						screen.focus(null);
					}
				});
				field.onEscape(() -> {
					field.setText(folder);
					KitScreen screen = screen();
					if (screen != null) {
						screen.focus(null);
					}
				});
				name = field;
				delete = add(new DsButton("Delete", DsButton.Kind.GHOST, () -> {
					if (asking()) {
						deleteAsked = "";
						Features.packFolders().remove(folder);
					} else {
						deleteAsked = folder;
						deleteAskedAt = System.currentTimeMillis();
					}
				}).size(DsButton.Size.SM));
				delete.name("Delete folder " + folder);
				delete.tooltip("Delete folder\nPress twice; its packs go to Unsorted");
			} else {
				name = null;
				delete = null;
			}
		}

		private boolean asking() {
			return folder != null && deleteAsked.equals(folder) && System.currentTimeMillis() - deleteAskedAt < 3000;
		}

		@Override
		public float prefHeight(float width) {
			return Math.max(DsType.lineHeight(DsType.TITLE), name != null ? name.prefHeight(0) : 0);
		}

		@Override
		protected void layout() {
			if (delete != null) {
				float dw = delete.prefWidth();
				delete.setBounds(x + w - dw, y + (h - Ds.H_SM) / 2, dw, Ds.H_SM);
			}
			if (name != null) {
				float fh = name.prefHeight(0);
				name.setBounds(x, y + (h - fh) / 2, Math.min(RowFactory.FIELD * 2, w / 2), fh);
			}
		}

		@Override
		protected void paint(Canvas c) {
			if (delete != null) {
				String label = asking() ? "Press again to delete" : "Delete";
				if (!label.equals(delete.label())) {
					delete.setLabel(label);
					invalidate();
				}
			}
			float cy = y + h / 2;
			if (name == null) {
				float room = Math.max(0, w - Ds.S16 - DsPaint.width(c, count));
				DsPaint.text(c, title, x, cy, room, DsTheme.TEXT);
				DsPaint.text(c, count, x + Math.min(DsPaint.width(c, title), room) + Ds.S12, cy, w, DsTheme.TEXT_3);
			} else {
				DsPaint.text(c, count, name.x() + name.width() + Ds.S12, cy, w, DsTheme.TEXT_3);
			}
		}
	}
}
