package com.flintclient.client.ui.kit.ds.gallery;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.FontFace;
import com.flintclient.client.ui.kit.Column;
import com.flintclient.client.ui.kit.Flow;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsAvatar;
import com.flintclient.client.ui.kit.ds.DsBadge;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsCard;
import com.flintclient.client.ui.kit.ds.DsChip;
import com.flintclient.client.ui.kit.ds.DsColorPicker;
import com.flintclient.client.ui.kit.ds.DsDialog;
import com.flintclient.client.ui.kit.ds.DsDropdown;
import com.flintclient.client.ui.kit.ds.DsEmptyState;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsInk;
import com.flintclient.client.ui.kit.ds.DsKeyCap;
import com.flintclient.client.ui.kit.ds.DsKeybind;
import com.flintclient.client.ui.kit.ds.DsLabel;
import com.flintclient.client.ui.kit.ds.DsListRow;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsScreen;
import com.flintclient.client.ui.kit.ds.DsScroll;
import com.flintclient.client.ui.kit.ds.DsSearch;
import com.flintclient.client.ui.kit.ds.DsSection;
import com.flintclient.client.ui.kit.ds.DsSegmented;
import com.flintclient.client.ui.kit.ds.DsSheet;
import com.flintclient.client.ui.kit.ds.DsSkeleton;
import com.flintclient.client.ui.kit.ds.DsSlider;
import com.flintclient.client.ui.kit.ds.DsStatus;
import com.flintclient.client.ui.kit.ds.DsTabs;
import com.flintclient.client.ui.kit.ds.DsTextField;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsToasts;
import com.flintclient.client.ui.kit.ds.DsToggle;
import com.flintclient.client.ui.kit.ds.DsPages;
import com.flintclient.client.ui.kit.ds.DsTopBar;
import com.flintclient.client.ui.kit.ds.DsType;
import org.jspecify.annotations.Nullable;

/**
 * Every kit component in each of its states, on five pages, for developers and QA captures ({@link KitGallery}; behind
 * {@code -Dflint.kitGallery=true}). Hover, press and keyboard focus are held on with {@link Node#demoState}, so a still capture
 * shows them. The top bar switches pages and themes.
 */
final class KitGalleryScreen extends DsScreen {
	private static final float TOP = DsTopBar.HEIGHT;
	private static final DsIcon[] PAGE_ICONS = {DsIcon.ADJUSTMENTS, DsIcon.CURSOR_TEXT, DsIcon.LAYOUT_DASHBOARD, DsIcon.MESSAGE, DsIcon.TYPOGRAPHY};
	private static final String[] PAGES = {"Controls", "Fields", "Surfaces", "Feedback", "Type and icons"};
	private static final float CELL = 96;

	/** The page being built or shown, and its scroll view (each page is built once, then kept). */
	private Column body = new Column(Ds.S32);
	private DsScroll scroll = new DsScroll(body);
	private final DsPages pages = new DsPages();
	private final DsScroll[] built = new DsScroll[PAGES.length];
	private final DsTextField[] focusOf = new DsTextField[PAGES.length];
	private final Node[] anchorOf = new Node[PAGES.length];
	private @Nullable DsTopBar bar;
	private @Nullable DsTabs tabs;
	private int page = -1;
	private @Nullable DsTextField focusMe;
	private @Nullable Node popoverAnchor;

	KitGalleryScreen() {
		super("Kit gallery", 320, 200);
	}

	@Override
	protected void build(Node root) {
		root.add(new Fill());
		root.add(pages);
		DsTopBar top = root.add(new DsTopBar(PAGES, PAGE_ICONS, 0, this::showPage));
		bar = top;
		tabs = top.tabs();
		top.tabs().dot(3, DsTheme.SUCCESS);
		String[] ids = DsTheme.ids();
		String[] names = new String[ids.length];
		int at = 0;
		for (int i = 0; i < ids.length; i++) {
			names[i] = themeName(ids[i]);
			if (ids[i].equals(DsTheme.id())) {
				at = i;
			}
		}
		top.addRight(new DsBadge("1,200", DsBadge.Kind.MERIT));
		top.addRight(new DsDropdown(names, at, i -> DsTheme.use(ids[i])).width(96));
		top.onClose(this::closeRequested);
		showPage(0);
	}

	private static String themeName(String id) {
		return switch (id) {
			case "ember" -> "Orange";
			case "icecream" -> "Ice Cream";
			case "moss" -> "Mint";
			case "bloodstone" -> "Cherry";
			case "raspberry" -> "Raspberry";
			case "dusk" -> "Passion Fruit";
			case "aurora" -> "Blueberry";
			default -> id;
		};
	}

	@Override
	protected void layoutContent(float width, float height) {
		if (bar != null) {
			bar.setBounds(0, 0, width, TOP);
		}
		pages.setBounds(0, TOP, width, Math.max(0, height - TOP));
	}

	void showPage(int index) {
		if (index == page || index < 0 || index >= PAGES.length) {
			return;
		}
		page = index;
		if (tabs != null) {
			tabs.setSelected(index);
		}
		DsScroll view = built[index];
		if (view == null) {
			body = new Column(Ds.S32).padding(Ds.PAGE_MARGIN, Ds.S24);
			view = new DsScroll(body);
			focusMe = null;
			popoverAnchor = null;
			switch (index) {
				case 0 -> controls();
				case 1 -> fields();
				case 2 -> surfaces();
				case 3 -> feedback();
				default -> typeAndIcons();
			}
			built[index] = view;
			focusOf[index] = focusMe;
			anchorOf[index] = popoverAnchor;
		}
		scroll = view;
		focusMe = focusOf[index];
		popoverAnchor = anchorOf[index];
		view.model().scrollTo(0, true);
		// A's top-bar page change: the old page fades out, the new one fades in and rises.
		pages.show(view);
		if (focusMe != null) {
			focus(focusMe);
		}
	}

	void scrollTo(int units) {
		scroll.model().scrollTo(units, true);
		scroll.invalidate();
	}

	String overlay(String which) {
		switch (which) {
			case "dialog" -> openDialog(new DsDialog("Leave this server?", "Your hosting stops and friends who joined are sent back to "
				+ "their title screen.").secondary("Cancel", null).primary("Leave", () -> { }));
			case "danger" -> openDialog(new DsDialog("Delete this profile?", "Its mods, packs and settings are removed. This can't be undone.")
				.secondary("Cancel", null).danger("Delete", () -> { }));
			case "sheet" -> {
				Column content = new Column(Ds.S8);
				content.add(new DsListRow("Show in HUD", "Draws the mod while you play").control(new DsToggle(true, null)));
				content.add(new DsListRow("Scale", null).control(new DsSlider(50, 200, 5, 100, null, null).unit("%")));
				content.add(new DsListRow("Text colour", null).control(new DsColorPicker(0xFFFFFFFF, true, null)));
				openSheet(new DsSheet("Keystrokes", content));
			}
			case "toast" -> {
				toasts().show(DsIcon.CIRCLE_CHECK, "Saved to your profile").kind(DsToasts.Kind.SUCCESS).action("Undo", () -> { }).millis(600_000L);
				toasts().show(DsIcon.ALERT_TRIANGLE, "Couldn't reach the Store. Retrying.").kind(DsToasts.Kind.WARNING).millis(600_000L);
			}
			case "popover" -> {
				if (popoverAnchor != null) {
					popoverAnchor.activate();
				}
			}
			default -> {
				return "unknown overlay " + which;
			}
		}
		return "opened " + which;
	}

	// ---------- pages ----------

	private void controls() {
		Group buttons = group("Buttons: idle, hover, pressed, keyboard focus, disabled, loading");
		DsButton.Kind[] kinds = DsButton.Kind.values();
		String[] words = {"Primary", "Secondary", "Ghost", "Danger"};
		for (int k = 0; k < kinds.length; k++) {
			Flow row = buttons.row();
			row.add(cell("Idle", new DsButton(words[k], kinds[k], () -> { }), 80));
			row.add(cell("Hover", demo(new DsButton(words[k], kinds[k], () -> { }), Node.DEMO_HOVER), 80));
			row.add(cell("Pressed", demo(new DsButton(words[k], kinds[k], () -> { }), Node.DEMO_HOVER | Node.DEMO_PRESS), 80));
			row.add(cell("Focus", demo(new DsButton(words[k], kinds[k], () -> { }), Node.DEMO_FOCUS), 80));
			DsButton off = new DsButton(words[k], kinds[k], () -> { });
			off.setDisabled("Not available in this demo");
			row.add(cell("Disabled", off, 80));
			row.add(cell("Loading", new DsButton(words[k], kinds[k], () -> { }).loading(true), 80));
		}
		Flow sizes = buttons.row();
		sizes.add(cell("Small", new DsButton("Small", DsButton.Kind.SECONDARY, () -> { }).size(DsButton.Size.SM), 80));
		sizes.add(cell("Medium", new DsButton("Medium", DsButton.Kind.SECONDARY, () -> { }).size(DsButton.Size.MD), 80));
		sizes.add(cell("Large", new DsButton("Large", DsButton.Kind.SECONDARY, () -> { }).size(DsButton.Size.LG), 80));
		sizes.add(cell("Icon + label", new DsButton("Install", DsButton.Kind.PRIMARY, () -> { }).icon(DsIcon.DOWNLOAD), 80));
		sizes.add(cell("Trailing icon", new DsButton("Open", DsButton.Kind.GHOST, () -> { }).trailingIcon(DsIcon.CHEVRON_RIGHT), 80));
		sizes.add(cell("Long label (cut)", new DsButton("A very long button label that cannot fit", DsButton.Kind.SECONDARY, () -> { }), 80));

		Group icons = group("Icon buttons (tooltip on hover)");
		Flow ir = icons.row();
		ir.add(cell("Ghost", new DsIconButton(DsIcon.SETTINGS, "Settings", () -> { }), 40));
		ir.add(cell("Hover", demo(new DsIconButton(DsIcon.SETTINGS, "Settings", () -> { }), Node.DEMO_HOVER), 40));
		ir.add(cell("Pressed", demo(new DsIconButton(DsIcon.SETTINGS, "Settings", () -> { }), Node.DEMO_HOVER | Node.DEMO_PRESS), 40));
		ir.add(cell("Focus", demo(new DsIconButton(DsIcon.SETTINGS, "Settings", () -> { }), Node.DEMO_FOCUS), 40));
		ir.add(cell("Selected", new DsIconButton(DsIcon.LAYOUT_GRID, "Grid view", () -> { }).selected(true), 40));
		ir.add(cell("Secondary", new DsIconButton(DsIcon.SEARCH, "Search", () -> { }).kind(DsButton.Kind.SECONDARY), 40));
		ir.add(cell("Badge", new DsIconButton(DsIcon.BELL, "Notifications", () -> { }).badge(3), 40));
		DsIconButton ioff = new DsIconButton(DsIcon.TRASH, "Delete", () -> { });
		ioff.setDisabled("Nothing selected");
		ir.add(cell("Disabled", ioff, 40));

		Group switches = group("Switches, segmented, dropdown, slider");
		Flow sr = switches.row();
		sr.add(cell("Off", new DsToggle(false, null), 40));
		sr.add(cell("On", new DsToggle(true, null), 40));
		sr.add(cell("Hover", demo(new DsToggle(true, null), Node.DEMO_HOVER), 40));
		sr.add(cell("Focus", demo(new DsToggle(false, null), Node.DEMO_FOCUS), 40));
		DsToggle toff = new DsToggle(true, null);
		toff.setDisabled("Needs the HUD");
		sr.add(cell("Disabled", toff, 40));
		sr.add(cell("Segmented", new DsSegmented(new String[] {"Small", "Normal", "Large"}, 1, null), 150));
		sr.add(cell("Segmented, icons", new DsSegmented(new String[] {"Grid", "List"}, 0, null)
			.icons(new DsIcon[] {DsIcon.LAYOUT_GRID, DsIcon.LIST}), 110));
		Flow dr = switches.row();
		DsDropdown dd = new DsDropdown(new String[] {"Fancy", "Fast", "Fabulous"}, 0, null);
		popoverAnchor = dd;
		dr.add(cell("Dropdown", dd, 110));
		dr.add(cell("Hover", demo(new DsDropdown(new String[] {"Fancy", "Fast"}, 1, null), Node.DEMO_HOVER), 110));
		dr.add(cell("Focus", demo(new DsDropdown(new String[] {"Fancy", "Fast"}, 1, null), Node.DEMO_FOCUS), 110));
		DsDropdown doff = new DsDropdown(new String[] {"Fancy"}, 0, null);
		doff.setDisabled("Set by the server");
		dr.add(cell("Disabled", doff, 110));
		Flow slr = switches.row();
		slr.add(cell("Slider", new DsSlider(0, 100, 1, 62, null, null).unit("%"), 180));
		slr.add(cell("Detents (sound ticks)", new DsSlider(0, 10, 1, 4, null, null).detents(10), 180));
		slr.add(cell("Focus", demo(new DsSlider(0.5F, 2.0F, 0.1F, 1.2F, null, null).decimals(1).unit("x"), Node.DEMO_FOCUS), 180));
		DsSlider soff = new DsSlider(0, 100, 1, 30, null, null);
		soff.unit("%");
		soff.setDisabled("Off while Zoom is off");
		slr.add(cell("Disabled", soff, 180));

		Group keys = group("Key bind, key caps, reset");
		Flow kr = keys.row();
		kr.add(cell("Bound", new DsKeybind("key.keyboard.right.shift", null), 90));
		kr.add(cell("Not set", new DsKeybind("", null), 90));
		kr.add(cell("Conflict", new DsKeybind("key.keyboard.r", null).conflict(true), 90));
		kr.add(cell("Focus", demo(new DsKeybind("key.keyboard.c", null), Node.DEMO_FOCUS), 90));
		kr.add(cell("Key caps", capRow(), 110));
		kr.add(cell("Reset (changed)", new com.flintclient.client.ui.kit.ds.DsReset(() -> false, () -> { }), 80));
	}

	private void fields() {
		Group text = group("Text fields: focus is neutral, never red");
		Flow tr = text.row();
		tr.add(cell("Empty", new DsTextField("Server name", 64), 150));
		DsTextField filled = new DsTextField("Server name", 64);
		filled.setText("Hypixel");
		tr.add(cell("Filled", filled, 150));
		DsTextField focused = new DsTextField("Search mods", 64);
		focused.setText("Zoom");
		focusMe = focused;
		tr.add(cell("Focused", focused, 150));
		tr.add(cell("Error", new DsTextField("Address", 64).error("Enter an address like play.example.net"), 150));
		DsTextField off = new DsTextField("Locked", 64);
		off.setDisabled("Set by your profile");
		tr.add(cell("Disabled", off, 150));
		Flow sr = text.row();
		sr.add(cell("Search", new DsSearch("Search 120 mods").shortcutHint("Ctrl F"), 200));
		DsSearch typed = new DsSearch("Search 120 mods");
		typed.setText("motion blur");
		sr.add(cell("Search, typed (clear x)", typed, 200));

		Group colour = group("Colour picker with opacity (opens a popover)");
		Flow cr = colour.row();
		cr.add(cell("Opaque", new DsColorPicker(0xFFF97316, false, null), 110));
		cr.add(cell("With opacity", new DsColorPicker(0x803EB489, true, null), 110));
		cr.add(cell("Focus", demo(new DsColorPicker(0xFFFFFFFF, true, null), Node.DEMO_FOCUS), 110));

		Group tabGroup = group("Tabs and chips");
		Flow t1 = tabGroup.row();
		t1.add(cell("Underline", new DsTabs(new String[] {"All", "Installed", "Updates"}, 0, null).counts(new int[] {120, 34, 2}), 260));
		t1.add(cell("Pill", new DsTabs(new String[] {"Capes", "Wings", "Hats"}, 1, null).style(DsTabs.Style.PILL), 200));
		Flow t2 = tabGroup.row();
		t2.add(cell("Navigation", new DsTabs(new String[] {"Mods", "Cosmetics", "Store"}, 0, null).style(DsTabs.Style.NAV)
			.icons(new DsIcon[] {DsIcon.PUZZLE, DsIcon.SHIRT, DsIcon.SHOPPING_BAG}), 140));
		t2.add(cell("Navigation with captions", new DsTabs(new String[] {"1.0.9 · Redesign", "1.0.8 · The Winter Update"}, 0, null)
			.style(DsTabs.Style.NAV).captions(new String[] {"Dec 20, 2026", "Dec 17, 2026"}), 160));
		Flow chips = new Flow(Ds.S8, Ds.S8);
		chips.add(new DsChip("All", true, null));
		chips.add(new DsChip("Capes", false, null).count(24));
		chips.add(new DsChip("Animated", false, null).icon(DsIcon.SPARKLES));
		chips.add(demo(new DsChip("Hover", false, null), Node.DEMO_HOVER));
		chips.add(demo(new DsChip("Focus", false, null), Node.DEMO_FOCUS));
		t2.add(cell("Filter chips", chips, 320));
	}

	private void surfaces() {
		Group cards = group("Cards");
		Flow cr = cards.row();
		cr.add(cell("Card", card("Keystrokes", "Shows WASD and clicks", null), 150));
		cr.add(cell("Hover", demo(card("Keystrokes", "Shows WASD and clicks", () -> { }), Node.DEMO_HOVER), 150));
		cr.add(cell("Focus", demo(card("Keystrokes", "Shows WASD and clicks", () -> { }), Node.DEMO_FOCUS), 150));
		cr.add(cell("Selected", card("Keystrokes", "Shows WASD and clicks", () -> { }).selected(true), 150));
		cr.add(cell("Equipped", card("Winter cape", "Animated", () -> { }).equipped(true), 150));
		cr.add(cell("Raised (elevation 2)", card("Popover", "Floats over the page", null).elevation(2), 150));

		Group rows = group("Settings rows and a section");
		DsSection section = new DsSection("Zoom");
		section.action(new DsButton("Reset all", DsButton.Kind.GHOST, () -> { }).size(DsButton.Size.SM).icon(DsIcon.ARROW_BACK_UP));
		section.row(new DsListRow("Enabled", null).control(new DsToggle(true, null)).divider(true));
		section.row(new DsListRow("Zoom level", "How far the view zooms in").control(new DsSlider(2, 10, 1, 4, null, null).unit("x"))
			.reset(() -> false, () -> { }).divider(true));
		section.row(new DsListRow("Smooth camera", null).icon(DsIcon.CAMERA).control(new DsToggle(false, null)).divider(true));
		section.row(demo(new DsListRow("Zoom key", null).control(new DsKeybind("key.keyboard.c", null)), Node.DEMO_HOVER).divider(true));
		section.row(new DsListRow("Scroll to zoom", null).control(new DsToggle(false, null)).unavailable("Needs Minecraft 1.20 or newer").divider(true));
		section.row(new DsListRow("Advanced", "Animation, overlay, sensitivity").onClick(() -> { }));
		rows.add(sized(section, 420));

		Group people = group("Avatars, badges, states, skeleton");
		Flow pr = people.row();
		pr.add(cell("Own head", new DsAvatar(null, 16).own(), 40));
		pr.add(cell("Online", new DsAvatar("069a79f4-44e9-4726-a5be-fca90e38aaf5", 16).status(DsAvatar.Status.ONLINE), 40));
		pr.add(cell("In game", new DsAvatar("853c80ef-3c37-49fd-aa49-938b674adae6", 16).status(DsAvatar.Status.IN_GAME), 40));
		pr.add(cell("Large", new DsAvatar(null, 32).own(), 48));
		Flow badges = new Flow(Ds.S8, Ds.S8);
		badges.add(new DsBadge("New", DsBadge.Kind.ACCENT));
		badges.add(new DsBadge("3 in 1", DsBadge.Kind.NEUTRAL));
		badges.add(new DsBadge("-20%", DsBadge.Kind.DANGER));
		badges.add(new DsBadge("Equipped", DsBadge.Kind.SUCCESS).icon(DsIcon.CHECK));
		badges.add(new DsBadge("Beta", DsBadge.Kind.WARNING));
		badges.add(new DsBadge("1,200", DsBadge.Kind.MERIT));
		pr.add(cell("Badges", badges, 260));
		Flow states = new Flow(Ds.S16, Ds.S8);
		states.add(DsStatus.onOff(true));
		states.add(DsStatus.onOff(false));
		states.add(new DsStatus("Live", DsStatus.Tone.LIVE));
		states.add(new DsStatus("Waiting", DsStatus.Tone.WAIT));
		states.add(new DsStatus("Failed", DsStatus.Tone.ERROR));
		pr.add(cell("States", states, 200));
		Flow sk = people.row();
		Column skel = new Column(Ds.S8);
		skel.add(new DsSkeleton(140, 12));
		skel.add(new DsSkeleton(100, 8));
		skel.add(new DsSkeleton(120, 8));
		sk.add(cell("Skeleton (breathes; still with reduced motion)", skel, 160));
	}

	private void feedback() {
		Group empty = group("Empty and error states");
		Flow er = empty.row();
		er.add(cell("Empty", new DsEmptyState(DsIcon.PHOTO, "No screenshots yet", "Press F2 in game and they show up here.")
			.action("Open folder", () -> { }), 260));
		er.add(cell("Error", new DsEmptyState(DsIcon.CLOUD_OFF, "Couldn't load the Store", "Check your connection, then try again.")
			.action("Retry", () -> { }).secondary("Details", () -> { }), 260));
		er.add(cell("Missing logo (cube)", new IconTile(DsIcons.PLACEHOLDER), 96));

		Group over = group("Overlays: dialog, side sheet, toasts, dropdown popover");
		Flow orow = over.row();
		orow.add(cell("Dialog", new DsButton("Open dialog", DsButton.Kind.SECONDARY, () -> overlay("dialog")), 90));
		orow.add(cell("Danger dialog", new DsButton("Delete profile", DsButton.Kind.DANGER, () -> overlay("danger")), 90));
		orow.add(cell("Side sheet", new DsButton("Open sheet", DsButton.Kind.SECONDARY, () -> overlay("sheet")), 90));
		orow.add(cell("Toasts (silent)", new DsButton("Show toasts", DsButton.Kind.SECONDARY, () -> overlay("toast")), 90));
		DsDropdown dd = new DsDropdown(new String[] {"Fancy", "Fast", "Fabulous"}, 0, null);
		popoverAnchor = dd;
		orow.add(cell("Dropdown menu", dd, 110));
	}

	private void typeAndIcons() {
		Group type = group("Type scale: Poppins through UiFont (13, 15, 18, 24, 32 px)");
		Column tc = new Column(Ds.S8);
		tc.add(new DsLabel(DsType.DISPLAY, "Display 32 \u00b7 Winter cape", DsInk.TEXT));
		tc.add(new DsLabel(DsType.HEADLINE, "Headline 24 \u00b7 Mods", DsInk.TEXT));
		tc.add(new DsLabel(DsType.TITLE, "Title 18 \u00b7 Recently used", DsInk.TEXT));
		tc.add(new DsLabel(DsType.STRONG, "Strong 15 \u00b7 Install update", DsInk.TEXT));
		tc.add(new DsLabel(DsType.LABEL, "Label 15 \u00b7 Show in HUD", DsInk.TEXT));
		tc.add(new DsLabel(DsType.BODY, "Body 15 \u00b7 Draws your keystrokes while you play. The quick brown fox jumps over the lazy dog.", DsInk.TEXT_2));
		tc.add(new DsLabel(DsType.CAPTION, "Caption 13 \u00b7 Updated 2 days ago \u00b7 1.2 MB", DsInk.TEXT_3));
		DsLabel cut = new DsLabel(DsType.LABEL, "A long name that is cut short with a tooltip showing the full text on hover", DsInk.TEXT).truncate(true);
		tc.add(sized(cut, 180));
		tc.add(sized(new com.flintclient.client.ui.kit.ds.DsBullet("Bullets wrap beside their dot and are never cut short, however long the "
			+ "line in a release note turns out to be."), 240));
		type.add(tc);

		Group ink = group("Text and surface roles");
		ink.add(new Swatches());

		Group icons = group("Icons: Tabler, one atlas per GUI scale (" + DsIcon.values().length + " glyphs)");
		icons.add(new IconGrid(Ds.ICON_MD));
		icons.add(new IconGrid(Ds.ICON_SM));
	}

	// ---------- building blocks ----------

	private Group group(String heading) {
		Group g = new Group(heading);
		body.add(g);
		return g;
	}

	private static <T extends Node> T demo(T node, int flags) {
		node.demoState(flags);
		return node;
	}

	private static Cell cell(String caption, Node node, float width) {
		return new Cell(caption, node, width);
	}

	private static Node sized(Node node, float width) {
		Holder h = new Holder(width);
		h.add(node);
		return h;
	}

	private static DsCard card(String title, String text, @Nullable Runnable click) {
		DsCard card = new DsCard().padding(Ds.S16).gap(Ds.S4).onClick(click);
		card.add(new DsLabel(DsType.STRONG, title, DsInk.TEXT));
		card.add(new DsLabel(DsType.BODY, text, DsInk.TEXT_3));
		return card;
	}

	private static Node capRow() {
		Flow f = new Flow(Ds.S4, Ds.S4);
		f.add(new DsKeyCap("Ctrl"));
		f.add(new DsKeyCap("Shift"));
		f.add(new DsKeyCap("F"));
		return f;
	}

	/** The page behind everything: the theme's background (solid, so captures read the tokens exactly). */
	private static final class Fill extends Node {
		@Override
		protected void paint(Canvas c) {
			Node root = parent();
			if (root != null) {
				c.fill(0, 0, c.px(root.width()) + 4, c.px(root.height()) + 4, DsTheme.BG);
			}
		}
	}

	/** A heading over rows of cells. */
	private static final class Group extends Column {
		Group(String heading) {
			super(Ds.S12);
			add(new DsLabel(DsType.LABEL, heading, DsInk.TEXT_2));
		}

		Flow row() {
			return add(new Flow(Ds.S16, Ds.S16));
		}
	}

	/** One specimen: the component at a fixed width with its state's name under it. */
	private static final class Cell extends Node {
		private final Node node;
		private final DsLabel caption;
		private final float cw;

		Cell(String caption, Node node, float width) {
			this.node = add(node);
			this.caption = add(new DsLabel(DsType.CAPTION, caption, DsInk.TEXT_3).truncate(false));
			this.cw = width;
		}

		@Override
		public float prefWidth() {
			return cw;
		}

		@Override
		public float prefHeight(float width) {
			return node.prefHeight(cw) + Ds.S8 + caption.prefHeight(cw);
		}

		@Override
		protected void layout() {
			float nh = node.prefHeight(cw);
			float nw = Math.min(cw, nodeWidth());
			node.setBounds(x, y, nw, nh);
			caption.setBounds(x, y + nh + Ds.S8, cw, caption.prefHeight(cw));
		}

		private float nodeWidth() {
			// Buttons, switches and icon buttons keep their own width; fields, sliders and blocks fill the cell.
			if (node instanceof DsButton || node instanceof DsToggle || node instanceof DsIconButton || node instanceof DsAvatar
				|| node instanceof com.flintclient.client.ui.kit.ds.DsReset || node instanceof IconTile) {
				float p = node.prefWidth();
				return p > 0 ? p : cw;
			}
			return cw;
		}
	}

	/** Holds one node at a fixed width (a section, a truncated label). */
	private static final class Holder extends Node {
		private final float width;

		Holder(float width) {
			this.width = width;
		}

		@Override
		public float prefWidth() {
			return width;
		}

		@Override
		public float prefHeight(float w) {
			return childCount() == 0 ? 0 : child(0).prefHeight(Math.min(w, width));
		}

		@Override
		protected void layout() {
			if (childCount() > 0) {
				float cw = Math.min(w, width);
				child(0).setBounds(x, y, cw, child(0).prefHeight(cw));
			}
		}
	}

	/** An icon in a rounded tile, as a mod without a logo shows the cube. */
	private static final class IconTile extends Node {
		private final DsIcon icon;

		IconTile(DsIcon icon) {
			this.icon = icon;
			this.w = 32;
			this.h = 32;
		}

		@Override
		public float prefWidth() {
			return 32;
		}

		@Override
		public float prefHeight(float width) {
			return 32;
		}

		@Override
		protected void paint(Canvas c) {
			DsPaint.surface(c, x, y, 32, 32, Ds.rCard(), DsTheme.SURFACE_3, DsTheme.LINE);
			DsIcons.drawCentered(c, icon, x + 16, y + 16, Ds.ICON_LG, DsTheme.TEXT_3);
		}
	}

	/** Every icon at one size, in rows. Nothing is allocated per frame (the values are read once). */
	private static final class IconGrid extends Node {
		private static final DsIcon[] ALL = DsIcon.values();
		private final float size;

		IconGrid(float size) {
			this.size = size;
		}

		private float pitch() {
			return size + Ds.S12;
		}

		@Override
		public float prefHeight(float width) {
			int perRow = Math.max(1, (int) (width / pitch()));
			int rows = (ALL.length + perRow - 1) / perRow;
			return rows * pitch();
		}

		@Override
		protected void paint(Canvas c) {
			float p = pitch();
			int perRow = Math.max(1, (int) (w / p));
			for (int i = 0; i < ALL.length; i++) {
				float ix = x + (i % perRow) * p;
				float iy = y + (i / perRow) * p;
				DsIcons.draw(c, ALL[i], ix, iy, size, DsTheme.TEXT_2);
			}
		}
	}

	/** The theme's role colours as labelled chips. */
	private static final class Swatches extends Node {
		private static final String[] NAMES = {"bg", "surface 1", "surface 2", "surface 3", "surface 4", "well", "line", "line strong",
			"text", "text 2", "text 3", "text 4", "accent", "accent text", "accent mark", "accent soft", "success", "warning",
			"danger", "merit"};
		private final com.flintclient.client.render.TextLine[] lines = new com.flintclient.client.render.TextLine[NAMES.length];

		Swatches() {
			FontFace face = DsType.CAPTION;
			for (int i = 0; i < NAMES.length; i++) {
				lines[i] = new com.flintclient.client.render.TextLine(face, NAMES[i]);
			}
		}

		private static int colour(int i) {
			return switch (i) {
				case 0 -> DsTheme.BG;
				case 1 -> DsTheme.SURFACE_1;
				case 2 -> DsTheme.SURFACE_2;
				case 3 -> DsTheme.SURFACE_3;
				case 4 -> DsTheme.SURFACE_4;
				case 5 -> DsTheme.WELL;
				case 6 -> DsTheme.LINE;
				case 7 -> DsTheme.LINE_STRONG;
				case 8 -> DsTheme.TEXT;
				case 9 -> DsTheme.TEXT_2;
				case 10 -> DsTheme.TEXT_3;
				case 11 -> DsTheme.TEXT_4;
				case 12 -> DsTheme.ACCENT;
				case 13 -> DsTheme.ACCENT_TEXT;
				case 14 -> DsTheme.ACCENT_MARK;
				case 15 -> DsTheme.ACCENT_SOFT;
				case 16 -> DsTheme.SUCCESS;
				case 17 -> DsTheme.WARNING;
				case 18 -> DsTheme.DANGER;
				default -> DsTheme.MERIT;
			};
		}

		@Override
		public float prefHeight(float width) {
			int perRow = Math.max(1, (int) (width / 56));
			return ((NAMES.length + perRow - 1) / perRow) * 40;
		}

		@Override
		protected void paint(Canvas c) {
			int perRow = Math.max(1, (int) (w / 56));
			for (int i = 0; i < NAMES.length; i++) {
				float sx = x + (i % perRow) * 56;
				float sy = y + (i / perRow) * 40;
				DsPaint.surface(c, sx, sy, 48, 20, Ds.rControl(), colour(i), DsTheme.LINE);
				DsPaint.text(c, lines[i], sx, sy + 28, 52, DsTheme.TEXT_3);
			}
		}
	}
}
