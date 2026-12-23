package com.flintclient.client.control.rshift;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.feature.HeldItems;
import com.flintclient.client.control.model.BoolSetting;
import com.flintclient.client.control.model.FloatSetting;
import com.flintclient.client.control.model.HeldTransform;
import com.flintclient.client.control.model.IdKind;
import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.SettingDescriptor;
import com.flintclient.client.control.model.SettingSection;
import com.flintclient.client.control.model.mods.MoreMods;
import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.client.control.model.mods.VisualMods.ViewModel;
import com.flintclient.client.platform.Ids;
import com.flintclient.client.platform.ItemPainter;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsCard;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsListRow;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsToggle;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import org.jspecify.annotations.Nullable;

/**
 * Item Customizer's page, Flint's own, drawn with the mod page's own parts (the kit's rows, switches and sliders from
 * {@link RowFactory}, one column, the same card surface): sections, each a title with its switch over a card of rows.
 * Hand and items: every item's place and the empty hand's (each a switch and a chevron that opens its position, rotation and
 * scale in the card), then the items and kinds of item with a place of their own, added from the item in your hand or the
 * searchable list, each opened the same way or taken off; and the map kept up in a boat. Swing and animations: the swing,
 * eating and re-equip switches, the swing speed under its switch. Shield: its height idle and while blocking, and the Riptide
 * fix. Fire and Screen overlays: Overlay's rows (its switch), the fire's height and opacity, the screen effects hidden, Night
 * Vision. Totem: Totem's pop and in-hand size (its switch). Dropped item size: every item's size, the size of the items you
 * choose and that list. Only one place is open at a time; a section that is off is dimmed with how to turn it on. What this
 * Minecraft doesn't have (1.8.9's shields, totems, spyglass) is left out.
 */
final class ItemCustomizerPanel extends Node implements PagePanel {
	private static final ModuleDescriptor MODULE = ViewModel.DESCRIPTOR;
	private static final String ITEMS = "@items";
	private static final String HANDS = "@hands";
	private final Host host;
	private final Card firstPerson;
	private final Card animations;
	private final Card dropped;
	private final Card shield;
	private final Card fire;
	private final Card screen;
	private final Card totem;
	/** Every card, top to bottom. */
	private final List<Card> cards;
	/** The rows of the cards whose rows never change (Shield, Fire, Screen overlays, Totem). */
	private final Map<Card, List<Node>> fixed = new HashMap<>();
	/** Rows shown here that belong to another mod (Overlay, Totem): Reset resets them too. */
	private final List<Catalog.Row> borrowed = new ArrayList<>();
	private final @Nullable Node mapInBoatLine;
	private final Node itemsLine;
	private final Node handsLine;
	private final Editor itemsEditor;
	private final Editor handsEditor;
	private final Caption heldCaption = new Caption("Selected items", "Custom position per item");
	private final Caption droppedCaption = new Caption("Selected items", "Custom size per item");
	private final ButtonRow heldButtons;
	private final ButtonRow droppedButtons;
	private final List<Node> animationLines = new ArrayList<>();
	private final @Nullable Node swingSpeedValue;
	private final List<Node> droppedLines = new ArrayList<>();
	private final Map<String, EntryRow> heldRows = new HashMap<>();
	private final Map<String, Editor> heldEditors = new HashMap<>();
	private final Map<String, EntryRow> droppedRows = new HashMap<>();
	/** Which place is open: {@link #ITEMS}, {@link #HANDS}, an entry's id, or null. */
	private @Nullable String open;
	private long builtFor = Long.MIN_VALUE;

	ItemCustomizerPanel(Host host) {
		this.host = host;
		// The item list once (on 1.8.9 that also makes the pictures the rows draw).
		IdCatalog.of(IdKind.ITEM);
		// Not "Hand & items": on the mod page that is already the section this panel sits in.
		firstPerson = add(new Card("First-person items", ViewModel.FIRST_PERSON));
		animations = add(new Card("Swing & animations", ViewModel.ANIMATIONS));
		boolean shields = Catalog.shows(row("", ViewModel.SHIELD));
		shield = add(new Card("Shield", ViewModel.SHIELD));
		fire = add(new Card("Fire", VisualMods.Overlay.DESCRIPTOR));
		screen = add(new Card("Screen overlays", null, () -> ControlState.layout().module(VisualMods.Overlay.DESCRIPTOR).enabled(), "Fire"));
		boolean totems = Catalog.runs(MoreMods.Totem.DESCRIPTOR);
		totem = add(new Card("Totem", MoreMods.Totem.DESCRIPTOR));
		dropped = add(new Card("Dropped item size", ViewModel.DROPPED));
		cards = List.of(firstPerson, animations, shield, fire, screen, totem, dropped);
		// What this Minecraft doesn't have isn't shown at all (1.8.9: no shields, no totems).
		if (shields) {
			fixed(shield, MODULE, ViewModel.SHIELD_HEIGHT, ViewModel.SHIELD_BLOCKING_HEIGHT, ViewModel.RIPTIDE_SHIELD);
		} else {
			shield.setVisible(false);
		}
		fixed(fire, VisualMods.Overlay.DESCRIPTOR, VisualMods.Overlay.FIRE_HEIGHT, VisualMods.Overlay.FIRE_OPACITY, VisualMods.Overlay.FIRE_RESISTANCE);
		fixed(screen, VisualMods.Overlay.DESCRIPTOR, VisualMods.Overlay.PUMPKIN, VisualMods.Overlay.POWDER_SNOW, VisualMods.Overlay.UNDERWATER,
			VisualMods.Overlay.PORTAL, VisualMods.Overlay.NAUSEA, VisualMods.Overlay.SPYGLASS, VisualMods.Overlay.ELDER_GUARDIAN,
			VisualMods.Overlay.NIGHT_VISION);
		if (totems) {
			fixed(totem, MoreMods.Totem.DESCRIPTOR, MoreMods.Totem.POP_ANIMATION, MoreMods.Totem.POP_SCALE, MoreMods.Totem.HAND_SCALE);
		} else {
			totem.setVisible(false);
		}
		itemsLine = placeLine("Items", ViewModel.ITEMS, ITEMS, "every item's place");
		handsLine = placeLine("Empty hands", ViewModel.EMPTY_HANDS, HANDS, "the empty hand's place");
		itemsEditor = new Editor(settingParts(ViewModel.ITEM_TRANSFORM));
		handsEditor = new Editor(settingParts(ViewModel.HAND_TRANSFORM));
		heldButtons = new ButtonRow(new DsButton("Add held item", DsButton.Kind.SECONDARY, this::addHeld).size(DsButton.Size.SM),
			new DsButton("Add item or category", DsButton.Kind.SECONDARY, this::pickHeld).size(DsButton.Size.SM));
		mapInBoatLine = line(ViewModel.MAP_IN_BOAT.label(), MODULE, ViewModel.MAP_IN_BOAT);
		for (BoolSetting s : List.of(ViewModel.SWING_SCALE, ViewModel.IGNORE_HASTE, ViewModel.IGNORE_FATIGUE, ViewModel.ROTATIONLESS_EAT,
			ViewModel.CANCEL_REEQUIP, ViewModel.SWING_SPEED)) {
			// Plain names for the two that read as jargon.
			String label = s == ViewModel.ROTATIONLESS_EAT ? "Steady eating and drinking" : s == ViewModel.CANCEL_REEQUIP ? "Skip the re-equip animation"
				: s.label();
			Node line = line(label, MODULE, s);
			if (line != null) {
				animationLines.add(line);
			}
		}
		swingSpeedValue = line("Swing speed", MODULE, ViewModel.SWING_SPEED_VALUE);
		for (FloatSetting s : List.of(ViewModel.DROPPED_SCALE, ViewModel.DROPPED_SELECTED_SCALE)) {
			Node line = line(s.label(), MODULE, s);
			if (line != null) {
				droppedLines.add(line);
			}
		}
		droppedButtons = new ButtonRow(new DsButton("Add item", DsButton.Kind.SECONDARY, this::pickDropped).size(DsButton.Size.SM));
		if (!Catalog.shows(row("", ViewModel.FIRST_PERSON))) {
			firstPerson.setVisible(false);
		}
		if (!Catalog.shows(row("", ViewModel.ANIMATIONS))) {
			animations.setVisible(false);
		}
		if (!Catalog.shows(row("", ViewModel.DROPPED))) {
			dropped.setVisible(false);
		}
	}

	/**
	 * Hook for the 1.0.9 mod page (ModPageView): on the View Model group card, Overlay's and Totem's own sections show their
	 * rows (Fire, Screen overlays, Totem), so this panel shows only Item Customizer's own cards there, never the same rows twice.
	 */
	ItemCustomizerPanel ownCardsOnly() {
		fire.setVisible(false);
		screen.setVisible(false);
		totem.setVisible(false);
		invalidate();
		return this;
	}

	// ---------- the model ----------

	private static ModuleState state() {
		return ControlState.layout().module(MODULE);
	}

	private static Catalog.Row row(String label, SettingDescriptor<?> setting) {
		return new Catalog.Row(label, Catalog.kindOf(setting), MODULE, setting, false);
	}

	/** The kit row for {@code module}'s {@code setting}, or null when this Minecraft line doesn't honour it (it isn't shown). */
	private @Nullable Node line(String label, ModuleDescriptor module, SettingDescriptor<?> setting) {
		Catalog.Row row = new Catalog.Row(label, Catalog.kindOf(setting), module, setting, false);
		return Catalog.shows(row) && !RowFactory.hiddenHere(row) ? RowFactory.row(host, row) : null;
	}

	/** {@code card}'s rows, fixed: {@code module}'s {@code settings} this Minecraft has, one column. */
	private void fixed(Card card, ModuleDescriptor module, SettingDescriptor<?>... settings) {
		List<Node> lines = new ArrayList<>(settings.length);
		for (SettingDescriptor<?> setting : settings) {
			Catalog.Row row = new Catalog.Row(setting.label(), Catalog.kindOf(setting), module, setting, false);
			if (module != MODULE && Catalog.shows(row)) {
				borrowed.add(row);
			}
			Node line = line(setting.label(), module, setting);
			if (line != null) {
				lines.add(line);
			}
		}
		fixed.put(card, lines);
	}

	private static void changed(boolean changed) {
		if (changed) {
			ControlState.settings().recordChange(MODULE.id());
		}
	}

	private static Map<String, HeldTransform> entries() {
		return state().get(ViewModel.HELD);
	}

	/** The categories this Minecraft has (1.8.9 has no shields). */
	private static List<HeldItems.Category> categories() {
		Map<String, String> items = Ids.items();
		List<HeldItems.Category> out = new ArrayList<>();
		for (HeldItems.Category c : HeldItems.Category.values()) {
			if (items.containsKey(c.picture())) {
				out.add(c);
			}
		}
		return out;
	}

	/** An entry's name: a category's, or the item's as the game shows it. */
	private static String nameOf(String id) {
		HeldItems.Category c = HeldItems.Category.of(id);
		return c != null ? c.label() : IdCatalog.name(IdKind.ITEM, id);
	}

	/** The item drawn for an entry. */
	private static String pictureOf(String id) {
		HeldItems.Category c = HeldItems.Category.of(id);
		return c != null ? c.picture() : id;
	}

	/** Adds {@code id} with every item's place to start from (so it starts where it is now), and opens it. */
	private void addEntry(String id) {
		Map<String, HeldTransform> now = entries();
		if (!now.containsKey(id)) {
			HeldTransform start = state().bool(ViewModel.ITEMS) ? HeldItems.read(state(), ViewModel.ITEM_TRANSFORM) : HeldTransform.NONE;
			changed(state().set(ViewModel.HELD, ViewModel.HELD.with(now, id, start)));
		}
		open = id;
		invalidate();
	}

	private void addHeld() {
		String id = Ids.heldItem();
		if (id != null) {
			addEntry(id);
		}
	}

	private void pickHeld() {
		List<ListPicker.Item> choices = new ArrayList<>();
		for (HeldItems.Category c : categories()) {
			choices.add(new ListPicker.Item(c.id(), c.label(), "Category", true, c.picture()));
		}
		choices.addAll(IdCatalog.of(IdKind.ITEM));
		host.openChooser(heldButtons, "Add an item or category", choices, false, () -> "", this::addEntry, null);
	}

	private void pickDropped() {
		host.openChooser(droppedButtons, "Add an item", IdCatalog.of(IdKind.ITEM), false, () -> "", id -> {
			ModuleState s = state();
			changed(s.set(ViewModel.DROPPED_ITEMS, ViewModel.DROPPED_ITEMS.with(s.ids(ViewModel.DROPPED_ITEMS), id, true)));
			invalidate();
		}, null);
	}

	private void toggle(String key) {
		open = Objects.equals(open, key) ? null : key;
		invalidate();
	}

	// ---------- Reset ----------

	@Override
	public void resetAll() {
		ModuleState s = state();
		boolean any = false;
		for (SettingSection section : MODULE.sections()) {
			if (!section.title().equals("Mod")) {
				for (SettingDescriptor<?> setting : section.settings()) {
					any |= s.resetSetting(setting);
				}
			}
		}
		changed(any);
		for (Catalog.Row row : borrowed) {
			if (ControlState.layout().module(row.module()).resetSetting(row.setting())) {
				ControlState.settings().recordChange(row.module().id());
			}
		}
		open = null;
		invalidate();
	}

	// ---------- the rows of a place ----------

	/** Every item's or the empty hand's place: the setting's switch, and a chevron that opens its numbers (down while open). */
	private Node placeLine(String label, BoolSetting setting, String key, String what) {
		Rows.Access access = Rows.Access.of(row(label, setting));
		DsToggle toggle = new DsToggle((Boolean) access.get(), on -> access.set(on));
		toggle.name(label);
		DsIconButton chevron = new DsIconButton(DsIcon.CHEVRON_RIGHT, "Change " + what, () -> toggle(key)).kind(DsButton.Kind.GHOST)
			.size(DsButton.Size.SM);
		RowFactory.SettingRow line = new RowFactory.SettingRow(label, setting.description(), access, new RowFactory.Inline(toggle, chevron), false);
		boolean[] shownOpen = {false};
		line.sync = () -> {
			boolean on = (Boolean) access.get();
			if (toggle.on() != on) {
				toggle.setOn(on);
			}
			boolean opened = key.equals(open);
			if (opened != shownOpen[0]) {
				shownOpen[0] = opened;
				chevron.setIcon(opened ? DsIcon.CHEVRON_DOWN : DsIcon.CHEVRON_RIGHT);
				chevron.selected(opened);
			}
		};
		return line;
	}

	/** The nine rows of a place kept in settings (every item's, the empty hand's). */
	private List<Node> settingParts(List<FloatSetting> parts) {
		List<Node> out = new ArrayList<>(HeldTransform.SIZE);
		for (FloatSetting part : parts) {
			out.add(RowFactory.row(host, row(part.label(), part)));
		}
		return out;
	}

	/** The nine rows of an entry's place (kept in the list). */
	private List<Node> entryParts(String id) {
		List<Node> out = new ArrayList<>(HeldTransform.SIZE);
		for (int i = 0; i < HeldTransform.SIZE; i++) {
			EntryPart part = new EntryPart(id, i);
			out.add(RowFactory.decimal("XYZ".substring(i % 3, i % 3 + 1), null, part, ViewModel.HELD.component(i)));
		}
		return out;
	}

	/** One number of an entry's place. */
	private static final class EntryPart extends Rows.Access {
		private final String id;
		private final int index;

		EntryPart(String id, int index) {
			this.id = id;
			this.index = index;
		}

		private HeldTransform now() {
			HeldTransform t = entries().get(id);
			return t == null ? HeldTransform.NONE : t;
		}

		@Override
		Object get() {
			return now().get(index);
		}

		@Override
		boolean set(Object value) {
			Map<String, HeldTransform> entries = entries();
			if (!entries.containsKey(id)) {
				return false;
			}
			float v = ViewModel.HELD.component(index).clampFloat((Float) value);
			boolean changed = state().set(ViewModel.HELD, ViewModel.HELD.with(entries, id, now().with(index, v)));
			changed(changed);
			return changed;
		}

		@Override
		boolean isDefault() {
			return now().get(index) == HeldTransform.NONE.get(index);
		}

		@Override
		boolean reset() {
			return set(HeldTransform.NONE.get(index));
		}

		@Override
		ModuleDescriptor module() {
			return MODULE;
		}
	}

	// ---------- the structure: rows come and go with the lists and the open place ----------

	/** What the page lists now, as one number: when it changes, the rows are made again and laid out. */
	private long structure() {
		ModuleState s = state();
		long key = Objects.hashCode(open);
		key = key * 31 + entries().keySet().hashCode();
		key = key * 31 + s.ids(ViewModel.DROPPED_ITEMS).hashCode();
		key = key * 31 + (s.bool(ViewModel.SWING_SPEED) ? 1 : 2);
		key = key * 31 + System.identityHashCode(s);
		return key;
	}

	private void rebuild() {
		Map<String, HeldTransform> entries = entries();
		if (open != null && !open.equals(ITEMS) && !open.equals(HANDS) && !entries.containsKey(open)) {
			open = null;
		}
		// Rows of entries still there are kept (a slider being dragged stays put).
		heldRows.keySet().retainAll(entries.keySet());
		heldEditors.keySet().retainAll(entries.keySet());
		List<Node> fp = new ArrayList<>();
		fp.add(itemsLine);
		if (ITEMS.equals(open)) {
			fp.add(itemsEditor);
		}
		fp.add(handsLine);
		if (HANDS.equals(open)) {
			fp.add(handsEditor);
		}
		fp.add(heldCaption);
		for (String id : entries.keySet()) {
			fp.add(heldRows.computeIfAbsent(id, k -> new EntryRow(k, true)));
			if (id.equals(open)) {
				fp.add(heldEditors.computeIfAbsent(id, k -> new Editor(entryParts(k))));
			}
		}
		fp.add(heldButtons);
		if (mapInBoatLine != null) {
			fp.add(mapInBoatLine);
		}
		firstPerson.blocks(fp);

		for (Map.Entry<Card, List<Node>> e : fixed.entrySet()) {
			e.getKey().blocks(e.getValue());
		}

		List<Node> an = new ArrayList<>(animationLines);
		if (swingSpeedValue != null && state().bool(ViewModel.SWING_SPEED)) {
			an.add(swingSpeedValue);
		}
		animations.blocks(an);

		List<String> listed = state().ids(ViewModel.DROPPED_ITEMS);
		droppedRows.keySet().retainAll(listed);
		List<Node> dr = new ArrayList<>(droppedLines);
		dr.add(droppedCaption);
		for (String id : listed) {
			dr.add(droppedRows.computeIfAbsent(id, k -> new EntryRow(k, false)));
		}
		dr.add(droppedButtons);
		dropped.blocks(dr);
	}

	// ---------- layout ----------

	private void ensureBuilt() {
		long key = structure();
		if (key != builtFor) {
			builtFor = key;
			rebuild();
		}
	}

	@Override
	public float prefHeight(float width) {
		ensureBuilt();
		float total = 0;
		boolean any = false;
		for (Card card : cards) {
			if (card.visible()) {
				total += (any ? Ds.S32 : 0) + card.prefHeight(width);
				any = true;
			}
		}
		return total;
	}

	@Override
	protected void layout() {
		ensureBuilt();
		float at = y;
		for (Card card : cards) {
			if (card.visible()) {
				float h = card.prefHeight(w);
				card.setBounds(x, at, w, h);
				at += h + Ds.S32;
			}
		}
	}

	@Override
	protected void paint(Canvas c) {
		if (structure() != builtFor) {
			// A list or the open place changed: rows come and go, the page is laid out again.
			invalidate();
			if (parent() != null) {
				parent().invalidate();
			}
		}
	}

	// ---------- parts ----------

	/**
	 * A section, as the mod page draws one: its title with its switch at the right, over a card of kit rows (dividers between,
	 * none under the last). While it is off its rows wait at 40%, out of reach, with how to turn it on under the title.
	 */
	private final class Card extends Node {
		private final TextLine title;
		private final BooleanSupplier on;
		private final Rows.@Nullable Access access;
		/** The card's switch; none on a card switched with another (Screen overlays, with Fire). */
		private final @Nullable DsToggle toggle;
		private final DsCard body;
		private final TextLine offLine;
		private boolean off;

		/** A card switched by one of View Model's own settings. */
		Card(String title, BoolSetting setting) {
			this(title, Rows.Access.of(row(title, setting)), () -> state().bool(setting), title);
		}

		/** A card switched by another mod's own switch (Overlay, Totem): its rows are that mod's. */
		Card(String title, ModuleDescriptor module) {
			this(title, Rows.Access.of(new Catalog.Row(title, "toggle", module, null, false)), () -> ControlState.layout().module(module).enabled(),
				title);
		}

		/** A card with {@code access}'s switch (none when null), dimmed while {@code on} says it is off ({@code whose}: what turns it on). */
		Card(String title, Rows.@Nullable Access access, BooleanSupplier on, String whose) {
			this.title = DsType.line(DsType.TITLE, title);
			this.on = on;
			this.access = access;
			this.offLine = DsType.line(DsType.BODY, "Turn on " + whose + " to change these");
			body = add(new DsCard().padding(0));
			if (access != null) {
				DsToggle s = add(new DsToggle((Boolean) access.get(), v -> access.set(v)));
				s.name(title + " on");
				this.toggle = s;
			} else {
				this.toggle = null;
			}
			name(title);
		}

		/** The card's rows now, top to bottom. */
		void blocks(List<Node> nodes) {
			body.clearChildren();
			DsListRow last = null;
			for (Node n : nodes) {
				body.add(n);
				n.setVisible(true);
				if (n instanceof DsListRow r) {
					r.divider(true);
				}
				last = n instanceof DsListRow r ? r : null;
			}
			if (last != null) {
				// No line under the card's last row (the card's edge is there).
				last.divider(false);
			}
			invalidate();
		}

		private float head() {
			float hd = Math.max(DsType.lineHeight(DsType.TITLE), toggle != null ? toggle.prefHeight(toggle.prefWidth()) : 0);
			return off ? hd + DsType.lineHeight(DsType.BODY) : hd;
		}

		@Override
		public float prefHeight(float width) {
			return head() + Ds.S12 + body.prefHeight(width);
		}

		@Override
		protected void layout() {
			if (toggle != null) {
				float sw = toggle.prefWidth();
				float sh = toggle.prefHeight(sw);
				float top = Math.max(DsType.lineHeight(DsType.TITLE), sh);
				toggle.setBounds(x + w - Ds.S24 - sw, y + (top - sh) / 2, sw, sh);
			}
			float bt = y + head() + Ds.S12;
			body.setBounds(x, bt, w, body.prefHeight(w));
		}

		@Override
		protected void paint(Canvas c) {
			if (toggle != null && access != null) {
				boolean value = (Boolean) access.get();
				if (toggle.on() != value) {
					toggle.setOn(value);
				}
			}
			boolean nowOff = !on.getAsBoolean();
			if (nowOff != off) {
				off = nowOff;
				body.setInert(off);
				invalidate();
				ItemCustomizerPanel.this.invalidate();
				if (ItemCustomizerPanel.this.parent() != null) {
					ItemCustomizerPanel.this.parent().invalidate();
				}
			}
			float th = Math.max(DsType.lineHeight(DsType.TITLE), toggle != null ? toggle.prefHeight(toggle.prefWidth()) : 0);
			float room = (toggle != null ? toggle.x() - Ds.S16 : x + w) - x;
			DsPaint.text(c, title, x, y + th / 2, room, DsTheme.TEXT);
			if (off) {
				DsPaint.text(c, offLine, x, y + th + DsType.lineHeight(DsType.BODY) / 2, w, DsTheme.TEXT_2);
			}
		}

		@Override
		protected void paintChildren(Canvas c) {
			if (!off) {
				super.paintChildren(c);
				return;
			}
			for (int i = 0; i < childCount(); i++) {
				Node child = child(i);
				if (child == toggle) {
					paintChild(c, child);
					continue;
				}
				float opacity = c.opacity();
				c.setOpacity(opacity * 0.4F);
				try {
					paintChild(c, child);
				} finally {
					c.setOpacity(opacity);
				}
			}
		}
	}

	/** A small heading inside a card (a row's height), with a quieter note beside it. */
	private static final class Caption extends Node {
		private final TextLine title;
		private final TextLine note;

		Caption(String title, String note) {
			this.title = DsType.line(DsType.LABEL, title);
			this.note = DsType.line(DsType.BODY, note);
			name(title);
		}

		@Override
		public float prefHeight(float width) {
			return Ds.ROW;
		}

		@Override
		protected void paint(Canvas c) {
			float cy = y + h / 2;
			float left = x + Ds.S24;
			float right = x + w - Ds.S24;
			DsPaint.text(c, title, left, cy, right - left, DsTheme.TEXT_2);
			float after = left + DsPaint.width(c, title) + Ds.S12;
			if (after < right - Ds.S32) {
				DsPaint.text(c, note, after, cy, right - after, DsTheme.TEXT_3);
			}
			DsPaint.divider(c, x + Ds.S24, y + h - 0.5F, w - 2 * Ds.S24, DsTheme.LINE);
		}
	}

	/**
	 * One entry of a list in the kit's row look: its picture and name (and "Category" for a kind of item); for a held item a
	 * chevron to its place (down while open), and a remove in the reset slot at the right edge.
	 */
	private final class EntryRow extends Pressable {
		private final String id;
		private final boolean held;
		private final TextLine name;
		private final TextLine kind = DsType.line(DsType.BODY, "Category");
		private final boolean category;
		private final @Nullable DsIconButton chevron;
		private final DsIconButton remove;
		private boolean shownOpen;

		EntryRow(String id, boolean held) {
			super(null);
			this.id = id;
			this.held = held;
			this.category = HeldItems.Category.of(id) != null;
			this.name = DsType.line(DsType.LABEL, nameOf(id));
			name(nameOf(id));
			if (held) {
				setAction(() -> toggle(id));
				chevron = add(new DsIconButton(DsIcon.CHEVRON_RIGHT, "Change " + nameOf(id) + "'s place", () -> toggle(id)).kind(DsButton.Kind.GHOST)
					.size(DsButton.Size.SM));
			} else {
				chevron = null;
			}
			remove = add(new DsIconButton(DsIcon.TRASH, "Take " + nameOf(id) + " off the list", this::remove).kind(DsButton.Kind.GHOST)
				.size(DsButton.Size.SM));
		}

		private void remove() {
			ModuleState s = state();
			if (held) {
				changed(s.set(ViewModel.HELD, ViewModel.HELD.without(s.get(ViewModel.HELD), id)));
			} else {
				changed(s.set(ViewModel.DROPPED_ITEMS, ViewModel.DROPPED_ITEMS.with(s.ids(ViewModel.DROPPED_ITEMS), id, false)));
			}
			ItemCustomizerPanel.this.invalidate();
		}

		@Override
		public boolean interactive() {
			return held;
		}

		@Override
		public float prefHeight(float width) {
			return Ds.ROW;
		}

		@Override
		protected void layout() {
			float s = Ds.H_SM;
			remove.setBounds(x + w - Ds.S24 - s, y + (h - s) / 2, s, s);
			if (chevron != null) {
				chevron.setBounds(remove.x() - Ds.S8 - s, y + (h - s) / 2, s, s);
			}
		}

		@Override
		protected void paint(Canvas c) {
			boolean opened = held && id.equals(open);
			if (chevron != null && opened != shownOpen) {
				shownOpen = opened;
				chevron.setIcon(opened ? DsIcon.CHEVRON_DOWN : DsIcon.CHEVRON_RIGHT);
				chevron.selected(opened);
			}
			float k = Math.max(hover * 0.6F, opened ? 0.6F : 0);
			if (k > 0.01F) {
				DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.alpha(DsTheme.HOVER, k), 0);
			}
			float left = x + Ds.S24;
			float cy = y + h / 2;
			// The picture at a whole multiple of 16 pixels, so it stays crisp.
			int size = Math.max(16, Math.round(c.px(Ds.ICON_MD) / 16F) * 16);
			Object stack = Ids.stack(pictureOf(id));
			if (stack != null) {
				ItemPainter.item(c.frame(), stack, c.px(left), c.px(cy) - size / 2, size, null, false);
			}
			left += Math.max(Ds.ICON_MD, size / (float) c.scale()) + Ds.S16;
			float right = (chevron != null ? chevron.x() : remove.x()) - Ds.S16;
			DsPaint.text(c, name, left, cy, Math.max(0, right - left), DsTheme.TEXT);
			if (category) {
				float after = left + DsPaint.width(c, name) + Ds.S12;
				if (after < right - Ds.S32) {
					DsPaint.text(c, kind, after, cy, right - after, DsTheme.TEXT_3);
				}
			}
			DsPaint.divider(c, x + Ds.S24, y + h - 0.5F, w - 2 * Ds.S24, DsTheme.LINE);
		}
	}

	/**
	 * A place's numbers, opened in the card under its row: Position, Rotation and Scale, each a caption over its X, Y and Z
	 * rows (one column, on a quiet inset), and a way back to Minecraft's place.
	 */
	private final class Editor extends Node {
		private static final String[] GROUPS = {"Position", "Rotation", "Scale"};
		private final List<Node> parts;
		private final TextLine[] titles = new TextLine[3];
		private final DsButton reset;

		Editor(List<Node> parts) {
			this.parts = parts;
			for (Node part : parts) {
				add(part);
			}
			for (int i = 0; i < 3; i++) {
				titles[i] = DsType.line(DsType.CAPTION, GROUPS[i]);
			}
			reset = add(new DsButton("Back to Minecraft's place", DsButton.Kind.GHOST, this::resetPlace).size(DsButton.Size.SM));
		}

		private void resetPlace() {
			for (Node part : parts) {
				RowFactory.reset(part);
			}
		}

		private float caption() {
			return DsType.lineHeight(DsType.CAPTION) + Ds.S8;
		}

		private float inner(float width) {
			return Math.max(0, width - 2 * Ds.S16);
		}

		@Override
		public float prefHeight(float width) {
			float total = Ds.S12;
			for (int g = 0; g < 3; g++) {
				total += caption();
				for (int k = 0; k < 3; k++) {
					total += parts.get(g * 3 + k).prefHeight(inner(width));
				}
			}
			return total + Ds.S8 + Ds.H_SM + Ds.S12;
		}

		@Override
		protected void layout() {
			float iw = inner(w);
			float cy = y + Ds.S12;
			for (int g = 0; g < 3; g++) {
				cy += caption();
				for (int k = 0; k < 3; k++) {
					Node part = parts.get(g * 3 + k);
					float ph = part.prefHeight(iw);
					part.setBounds(x + Ds.S16, cy, iw, ph);
					if (part instanceof DsListRow r) {
						r.divider(k < 2);
					}
					cy += ph;
				}
			}
			float bw = reset.prefWidth();
			reset.setBounds(x + Ds.S16 + Ds.S24 - Ds.S8, cy + Ds.S8, bw, Ds.H_SM);
		}

		@Override
		protected void paint(Canvas c) {
			DsPaint.surface(c, x + Ds.S16, y + Ds.S4, w - 2 * Ds.S16, h - Ds.S8, Ds.rControl(), DsTheme.SURFACE_2, 0);
			float cy = y + Ds.S12;
			for (int g = 0; g < 3; g++) {
				DsPaint.text(c, titles[g], x + Ds.S16 + Ds.S24, cy + caption() / 2, w, DsTheme.TEXT_3);
				cy += caption();
				for (int k = 0; k < 3; k++) {
					cy += parts.get(g * 3 + k).height();
				}
			}
		}
	}

	/** A row of text buttons at a card's foot, from the rows' text edge. */
	private static final class ButtonRow extends Node {
		private final DsButton[] buttons;

		ButtonRow(DsButton... buttons) {
			this.buttons = buttons;
			for (DsButton b : buttons) {
				add(b);
			}
		}

		@Override
		public float prefHeight(float width) {
			return Ds.H_SM + 2 * Ds.S12;
		}

		@Override
		protected void layout() {
			float at = x + Ds.S24;
			for (DsButton b : buttons) {
				float bw = b.prefWidth();
				b.setBounds(at, y + Ds.S12, bw, Ds.H_SM);
				at += bw + Ds.S8;
			}
		}
	}
}
