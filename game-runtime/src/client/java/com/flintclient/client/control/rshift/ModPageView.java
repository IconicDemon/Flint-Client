package com.flintclient.client.control.rshift;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.feature.ServerRules;
import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Column;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsBadge;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsCard;
import com.flintclient.client.ui.kit.ds.DsDialog;
import com.flintclient.client.ui.kit.ds.DsEmptyState;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsInk;
import com.flintclient.client.ui.kit.ds.DsKeybind;
import com.flintclient.client.ui.kit.ds.DsLabel;
import com.flintclient.client.ui.kit.ds.DsListRow;
import com.flintclient.client.ui.kit.ds.DsMotion;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsScroll;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsToggle;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * A mod's page in the 1.0.9 Right Shift menu (the template every mod page renders through): direction A's tokens with C's mod
 * page pattern.
 * <ul>
 * <li>Top: "Mods / name" with Back (Esc goes back to the grid too); the header: the mod's icon, name, its tags (categories), what
 * it does (one category chip at most); on the title's row at the right its Toggle key, the Favorite heart, Reset (a small secondary
 * button; it asks first) and the On switch (the page's one accent). On a group card each member's section has its own switch by
 * its title.</li>
 * <li>Left, from four sections up: "On this page", the section titles (a click scrolls there; the section in view is highlighted
 * as the mods sidebar highlights). Fewer sections give the room to the rows.</li>
 * <li>Middle: the sections, each its title ("N changed" once something is) and a card of rows ({@link RowFactory}): only what works
 * on this Minecraft; {@value #FOLD_AFTER} essentials, then the rest (toggle keys included) in a collapsed "Advanced"; Flint's
 * fine-detail sections start folded. While the mod (or the member) is off its section folds to the one line "Turn on ... to
 * change these".</li>
 * <li>Right: a HUD mod's big live preview with "Edit in HUD editor" and its Position and size ({@link ModPreviewView}); the
 * Crosshair's preview and drawing pad, Music Player's, Recap's and the training mods' own panels; nothing for other mods, whose
 * rows then take the width. Under 1440 px wide (or on a narrow or short window) the right column stacks under the header, above
 * the rows.</li>
 * </ul>
 * The page sits in the menu's one frame ({@link #containerLeft()}, {@link #containerWidth()}: the Mods grid's left edge), and every
 * row's control ends on its card's inner edge, as the section switches do.
 * States: a mod with no settings (an empty state with a next step), a mod Flint doesn't run here or that a server or another mod
 * keeps off (why, at the top), long names and German text (the description wraps). Entrance: header, left, middle and right fade
 * in and rise 8 px, ease-out, a few ms apart ({@link DsMotion}; none with reduced motion). Platform-free.
 */
final class ModPageView extends MenuView {
	/** A section shows this many rows before it folds the rest behind a row that opens them. */
	static final int FOLD_AFTER = 6;
	/** Below this width (units) the right column goes under the rows; below {@link #NO_INDEX} the index goes too. */
	private static final float WIDE = 780;
	private static final float NO_INDEX = 500;
	private static final float INDEX_W = 112;
	/** The index shows from this many sections up (r1 review: two or three need no table of contents). */
	private static final int INDEX_FROM = 4;

	private final Catalog.Mod mod;
	private final @Nullable ModuleDescriptor module;
	private final boolean group;
	private final Pickers host;
	private final DsButton back;
	private final TextLine crumbSep = DsType.line(DsType.LABEL, "/");
	private final TextLine crumbName;
	private final Header header;
	private final Column left;
	private final SectionIndex index;
	private final Body body;
	private final DsScroll scroll;
	private final @Nullable Column right;
	private final @Nullable CrosshairPad pad;
	private final List<SectionBlock> sections = new ArrayList<>();
	/** The page panels on the page (Item Customizer's, the crosshair's...): Reset mod resets them too. */
	private final List<PagePanel> panels = new ArrayList<>();
	private boolean narrow;
	/** Whether a stacked preview is laid out after the rows (a short window) rather than before them. */
	private boolean previewLast;
	private boolean indexShown = true;
	private long shownAt;
	/** A module the next mod page opened should scroll to (its section on a group card), set by {@link #focusOnOpen}. */
	private static @Nullable String pendingFocus;
	/** The section to bring to the top once the page is laid out (-1: none). */
	private int focusAt = -1;

	ModPageView(FlintMenu menu, Catalog.Mod mod) {
		super(menu);
		this.mod = mod;
		this.module = mod.module();
		List<ModuleDescriptor> members = Groups.members(mod);
		this.group = Groups.group(mod);
		this.host = new Pickers(menu);
		host.page = this;
		name(mod.name());
		back = add(new DsButton("Mods", DsButton.Kind.GHOST, menu::showMods).icon(DsIcon.CHEVRON_LEFT).size(DsButton.Size.SM));
		back.name("Back to the mods");
		crumbName = DsType.line(DsType.LABEL, mod.name());
		header = add(new Header());

		// The middle: a lead panel (Item Customizer's page), the sections, a closing panel (Pack Organizer's packs).
		body = new Body();
		String id = module != null ? module.id() : null;
		boolean works = works(mod);
		Node lead = id == null ? null : PagePanel.of(host, id);
		Node tail = null;
		if (lead instanceof PagePanel p && !p.leads()) {
			tail = lead;
			lead = null;
		}
		if (lead == null && tail == null && id != null) {
			tail = MenuHost.extraPanel(id);
		}
		String why = group ? null : ModsPage.note(mod);
		if (why != null) {
			body.add(new Notice(why));
		}
		if (lead != null) {
			body.add(lead);
		}
		for (Catalog.Section s : mod.sections()) {
			SectionBlock block = new SectionBlock(s);
			if (block.rowCount() > 0 || block.memberSwitch != null || block.panel != null) {
				sections.add(block);
				body.add(block);
			}
		}
		if (tail != null) {
			body.add(tail);
		}
		for (Node n : new Node[] {lead, tail}) {
			if (n instanceof PagePanel p) {
				panels.add(p);
			}
		}
		for (SectionBlock b : sections) {
			if (b.panel instanceof PagePanel p) {
				panels.add(p);
			}
		}
		if (sections.isEmpty() && lead == null && tail == null) {
			body.add(emptyState());
		}
		scroll = add(new DsScroll(body).fade(true));

		// The left: the section index, and a group card's note.
		left = add(new Column(Ds.S24));
		index = left.add(new SectionIndex(this::scrollTo));
		List<String> titles = new ArrayList<>(sections.size());
		int[] counts = new int[sections.size()];
		for (int i = 0; i < sections.size(); i++) {
			titles.add(sections.get(i).title);
			counts[i] = sections.get(i).settings();
		}
		index.set(titles, counts);

		// The right: a preview for what has one (on a group card: its member's, or the HUD member whose section is in view).
		CrosshairPad crosshairPad = null;
		Column column = new Column(Ds.S16);
		List<ModuleDescriptor> hudMembers = new ArrayList<>();
		if (group) {
			for (ModuleDescriptor m : members) {
				if (m.hud() && m.status().usable() && Catalog.runs(m)) {
					hudMembers.add(m);
				}
				if (id == null && PREVIEWED.contains(m.id())) {
					id = m.id();
				}
			}
		}
		if (id != null && works && id.equals(com.flintclient.client.control.model.mods.PlayerMods.Crosshair.ID)) {
			// Crosshair: its live preview, and the pad to draw your own over the page.
			crosshairPad = new CrosshairPad();
			column.add(new CrosshairPreview(crosshairPad, true));
		} else if (id != null && works && id.equals(com.flintclient.client.control.model.mods.MusicMods.MusicPlayer.ID)) {
			column.add(new MusicPreview());
		} else if (id != null && id.equals(com.flintclient.client.control.model.mods.ClipMods.Recap.ID)) {
			column.add(new RecapPreview());
		} else if (id != null && id.equals(com.flintclient.client.control.model.mods.TrainingMods.FightProgress.ID)) {
			column.add(new FightProgressPanel());
		} else if (id != null && works && id.equals(com.flintclient.client.control.model.mods.TrainingMods.FightReview.ID)) {
			column.add(new TrainingPreview(id, 236));
		} else if (id != null && works && id.equals(com.flintclient.client.control.model.mods.TrainingMods.LagSource.ID)) {
			column.add(new TrainingPreview(id, 112));
		} else if (module != null && works && module.hud()) {
			ModuleDescriptor own = module;
			column.add(new ModPreviewView(() -> own, menu::openHudEditor));
			column.add(new ModPreviewView.Position(() -> own));
		} else if (!hudMembers.isEmpty()) {
			column.add(new ModPreviewView(() -> inView(hudMembers), menu::openHudEditor));
			column.add(new ModPreviewView.Position(() -> inView(hudMembers)));
		}
		right = column.childCount() > 0 ? add(column) : null;
		pad = crosshairPad;
		if (pad != null) {
			add(pad);
		}
		// The shared pickers go last, so they draw over the page.
		add(host.colors);
		add(host.lists);
		shown();
	}

	/** Mods whose own preview panel the right column shows (on their card, or on a group card that holds them). */
	private static final java.util.Set<String> PREVIEWED = java.util.Set.of(com.flintclient.client.control.model.mods.PlayerMods.Crosshair.ID,
		com.flintclient.client.control.model.mods.MusicMods.MusicPlayer.ID, com.flintclient.client.control.model.mods.ClipMods.Recap.ID,
		com.flintclient.client.control.model.mods.TrainingMods.FightProgress.ID, com.flintclient.client.control.model.mods.TrainingMods.FightReview.ID,
		com.flintclient.client.control.model.mods.TrainingMods.LagSource.ID);

	/** Whether the mod works here now: a card's module is usable (a group card: any member is). */
	static boolean works(Catalog.Mod mod) {
		if (!Groups.group(mod)) {
			return ModsPage.works(mod);
		}
		for (ModuleDescriptor m : Groups.members(mod)) {
			if (m.status().usable() && Catalog.runs(m)) {
				return true;
			}
		}
		return false;
	}

	/** The HUD member a group card's preview shows: the one whose section is in view, else the first. */
	private ModuleDescriptor inView(List<ModuleDescriptor> hudMembers) {
		int at = index.current();
		if (at >= 0 && at < sections.size()) {
			ModuleDescriptor m = sections.get(at).member;
			if (m != null && hudMembers.contains(m)) {
				return m;
			}
		}
		return hudMembers.get(0);
	}

	@Override
	FlintMenu.Tab tab() {
		return FlintMenu.Tab.MODS;
	}

	@Override
	void shown() {
		shownAt = Clock.millis();
		String focus = pendingFocus;
		pendingFocus = null;
		if (focus != null) {
			focusMember(focus);
		}
	}

	/**
	 * For whoever opens a module's card (the HUD editor's "Settings >", a link row, the Library): call before
	 * {@code menu.openMod(card)} so the page opens scrolled to that module's section (a group card's member).
	 */
	static void focusOnOpen(String moduleId) {
		pendingFocus = moduleId;
	}

	/** Brings the section of module {@code moduleId} (a group card's member, or the section holding its rows) to the top. */
	void focusMember(String moduleId) {
		int found = -1;
		for (int i = 0; i < sections.size() && found < 0; i++) {
			ModuleDescriptor m = sections.get(i).member;
			if (m != null && m.id().equals(moduleId)) {
				found = i;
			}
		}
		for (int i = 0; i < sections.size() && found < 0; i++) {
			if (sections.get(i).holds(moduleId)) {
				found = i;
			}
		}
		if (found < 0) {
			return;
		}
		if (h > 0) {
			scrollTo(found);
		} else {
			// Not laid out yet: once it is.
			focusAt = found;
		}
	}

	@Override
	boolean back() {
		if (host.close()) {
			return true;
		}
		if (pad != null && pad.closeIfOpen()) {
			return true;
		}
		menu.showMods();
		return true;
	}

	private DsEmptyState emptyState() {
		if (module != null && module.hud() && works(mod)) {
			return new DsEmptyState(DsIcon.ADJUSTMENTS, "Nothing to set up", "Move and size it on the HUD; the switch above turns it on and off.")
				.action("Edit in HUD editor", menu::openHudEditor).secondary("Back to mods", menu::showMods);
		}
		return new DsEmptyState(DsIcon.ADJUSTMENTS, "Nothing to set up", "It works as it is; the switch above turns it on and off.")
			.action("Back to mods", menu::showMods);
	}

	/** Scrolls so section {@code i} is at the top. */
	private void scrollTo(int i) {
		scrollTo(i, DsMotion.reduced());
	}

	private void scrollTo(int i, boolean instant) {
		if (i < 0 || i >= sections.size()) {
			return;
		}
		float top = sections.get(i).y() - body.y();
		scroll.model().scrollTo(Math.max(0, Math.min(scroll.model().maxOffset(), top)), instant);
		scroll.invalidate();
		index.current(i);
	}

	// ---------- reset ----------

	private void askReset() {
		DsDialog dialog = new DsDialog("Reset " + mod.name() + "?", group
			? "Every setting of the mods in this card goes back to its default. Where they sit on the HUD and whether they are on stay as they are."
			: "Every setting on this page goes back to its default. Where it sits on the HUD and whether it is on stay as they are.");
		dialog.secondary("Cancel", null);
		dialog.danger("Reset", () -> {
			dialog.close();
			resetAll();
		});
		menu.openDialog(dialog);
	}

	/** Every setting on the page (and of each module the card holds) back to its default; switches and positions stay. */
	private void resetAll() {
		for (Catalog.Section s : mod.sections()) {
			for (Catalog.Row row : s.rows()) {
				if (row.inFlint() && !row.toggle() && row.action() == null) {
					Rows.Access.of(row).reset();
				}
			}
		}
		List<ModuleDescriptor> modules = new ArrayList<>(Groups.members(mod));
		if (module != null && !modules.contains(module)) {
			modules.add(module);
		}
		for (ModuleDescriptor m : modules) {
			if (ControlState.layout().module(m).reset()) {
				ControlState.settings().recordChange(m.id());
			}
		}
		for (PagePanel panel : panels) {
			panel.resetAll();
		}
	}

	/** Whether anything on the page differs from its default (Reset mod is offered only then). */
	private boolean anyChanged() {
		for (PagePanel panel : panels) {
			if (panel.resettable()) {
				return true;
			}
		}
		// Asked of the rows themselves (a section scrolled out of view isn't drawn, so its own count may be old).
		for (SectionBlock s : sections) {
			for (Node row : s.rows) {
				if (RowFactory.changed(row)) {
					return true;
				}
			}
		}
		return false;
	}

	// ---------- layout ----------

	@Override
	protected void layout() {
		// The menu's one frame: the Mods grid's left edge and width (x=160 at 1920).
		float cx = containerLeft();
		float cw = containerWidth();
		float top = y + Ds.S16;
		float bw = back.prefWidth();
		// One left edge (cx): Back's chevron, the header icon and the index's text; their fills reach out past it.
		back.setBounds(cx - Ds.S12, top, bw, Ds.H_SM);
		top += Ds.H_SM + Ds.S16;
		float hh = header.prefHeight(cw);
		header.setBounds(cx, top, cw, hh);
		top += hh + Ds.S24;
		float bottom = y + h;

		boolean narrowNow = right == null || cw < WIDE || stacked();
		// On a short window (under 900 px tall: 1024 x 768 to 1366 x 768) the stacked preview goes under the rows instead, so
		// the settings are what the page opens on (fit review 12-22: Armor showed only its preview and Position and size).
		boolean lastNow = shortWindow();
		if (right != null && narrowNow && narrow && lastNow != previewLast) {
			body.remove(right);
			body.add(right);
			body.first = lastNow ? null : right;
		}
		previewLast = lastNow;
		if (right != null && narrowNow != narrow) {
			// The preview goes under the header, over the rows, when the window is narrow, and back beside them when it widens.
			if (narrowNow) {
				remove(right);
				body.add(right);
				body.first = lastNow ? null : right;
			} else {
				body.first = null;
				body.remove(right);
				add(right);
				// The pickers stay last, over everything.
				reorderOverlays();
			}
		}
		narrow = narrowNow;
		indexShown = cw >= NO_INDEX && sections.size() >= INDEX_FROM;
		left.setVisible(indexShown);
		float middleX = cx;
		if (indexShown) {
			left.setBounds(cx - Ds.S12, top, INDEX_W + Ds.S12, Math.max(0, bottom - top - Ds.S16));
			middleX = cx + INDEX_W + Ds.S24;
		}
		float middleRight = cx + cw;
		if (right != null && !narrow) {
			float rw = Math.max(240, Math.min(380, cw * 0.36F));
			right.setBounds(cx + cw - rw, top, rw, right.prefHeight(rw));
			// The scroll's bar strip sits in the gap, clear of the right column.
			middleRight = right.x() - DsScroll.GUTTER - Ds.S8;
		}
		// The scroll's bar sits outside the rows (the kit's gutter: the rows end where the header does).
		scroll.setBounds(middleX, top, middleRight - middleX + DsScroll.GUTTER, Math.max(0, bottom - top));
		if (focusAt >= 0) {
			// Opened at a module's section (a link, the HUD editor's "Settings >"): there at once.
			int f = focusAt;
			focusAt = -1;
			scrollTo(f, true);
		}
		host.colors.setBounds(x, y, w, h);
		host.lists.setBounds(x, y, w, h);
		if (pad != null) {
			pad.setBounds(x, y, w, h);
		}
	}

	/** Under 1440 px wide (1280 x 720, a half-screen window) or on a narrow or short screen, the preview stacks over the rows. */
	private boolean stacked() {
		com.flintclient.client.ui.kit.KitScreen s = screen();
		if (s == null) {
			return false;
		}
		if (s instanceof com.flintclient.client.ui.kit.ds.DsScreen d && (d.narrow() || d.shortHeight())) {
			return true;
		}
		return s.uiWidth() * s.unitScale() < 1440;
	}

	/** A window under 900 px tall (1366 x 768, 1280 x 720, 1024 x 768): a stacked preview follows the rows rather than leading. */
	private boolean shortWindow() {
		com.flintclient.client.ui.kit.KitScreen s = screen();
		return s != null && s.uiHeight() * s.unitScale() < 900;
	}

	private void reorderOverlays() {
		if (pad != null) {
			remove(pad);
			add(pad);
		}
		remove(host.colors);
		remove(host.lists);
		add(host.colors);
		add(host.lists);
	}

	// ---------- paint and motion ----------

	@Override
	protected void paint(Canvas c) {
		float cy = back.y() + Ds.H_SM / 2;
		float sx = back.right() + Ds.S8;
		DsPaint.text(c, crumbSep, sx, cy, Ds.S16, DsTheme.TEXT_4);
		float nx = sx + DsPaint.width(c, crumbSep) + Ds.S8;
		DsPaint.text(c, crumbName, nx, cy, containerLeft() + containerWidth() - nx, DsTheme.TEXT);
		// The section in view: the last whose top has passed the top of the scroll (or the first).
		if (indexShown && !sections.isEmpty()) {
			int at = 0;
			float line = scroll.y() + Ds.S24;
			for (int i = 0; i < sections.size(); i++) {
				if (sections.get(i).y() <= line) {
					at = i;
				}
			}
			if (scroll.model().offset() >= scroll.model().maxOffset() - 1 && scroll.model().maxOffset() > 0) {
				at = sections.size() - 1;
			}
			index.current(at);
		}
	}

	/** Which entrance step a child plays (0 first), or -1 for none (the overlays). */
	private int step(Node child) {
		if (child == back || child == header) {
			return 0;
		}
		if (child == left) {
			return 1;
		}
		if (child == scroll) {
			return 2;
		}
		if (child == right) {
			return 3;
		}
		return -1;
	}

	@Override
	protected void paintChildren(Canvas c) {
		long now = Clock.millis();
		for (int i = 0; i < childCount(); i++) {
			Node child = child(i);
			int step = step(child);
			float k = 1;
			if (step >= 0 && !DsMotion.reduced()) {
				// The page's blocks follow the page change 12 ms apart (all in within about 200 ms), ease-out cubic. The page
				// itself already fades in (DsPages), so each block only softens a little more on top of it while it rises.
				float t = (now - shownAt - (long) step * DsMotion.ITEM_STAGGER) / (float) DsMotion.PAGE_IN;
				k = DsMotion.easeOutCubic(Math.max(0, Math.min(1, t)));
			}
			if (k >= 1) {
				paintChild(c, child);
				continue;
			}
			float opacity = c.opacity();
			c.setOpacity(opacity * (0.4F + 0.6F * k));
			c.pushOffset(0, c.px(DsMotion.rise(k)));
			try {
				paintChild(c, child);
			} finally {
				c.popOffset();
				c.setOpacity(opacity);
			}
		}
	}

	// ---------- the header ----------

	/**
	 * The mod's icon, name, tags and what it does, with its Toggle key, Favourite, Reset mod and On switch at the right (under the
	 * text when the window is narrow). Everything reads the model each frame.
	 */
	private final class Header extends Node {
		/** The icon's box: 80 px at GUI 2, round the 4x (64 px) icon. */
		private static final float ICON_BOX = 40;
		private final DsLabel title = new DsLabel(MenuView.PAGE_TITLE, mod.name(), DsInk.TEXT);
		private final DsLabel about;
		private final List<DsBadge> tags = new ArrayList<>();
		private final @Nullable DsKeybind toggleKey;
		private final TextLine toggleKeyLabel = DsType.line(DsType.LABEL, "Toggle key");
		private final DsIconButton favourite;
		private final DsButton reset;
		private final @Nullable DsToggle on;
		private final TextLine onLabel = DsType.line(DsType.LABEL, "On");
		private final Rows.@Nullable Access onAccess;
		private final Rows.@Nullable Access keyAccess;
		private int rulesSeen = -1;
		private @Nullable String serverReason;
		private boolean below;
		private boolean favShown;

		Header() {
			add(title);
			about = add(new DsLabel(DsType.BODY, mod.description(), DsInk.TEXT_2).wrap(true));
			// One chip at most: the mod's first category.
			if (!mod.categories().isEmpty()) {
				tags.add(add(new DsBadge(mod.categories().iterator().next().label(), DsBadge.Kind.NEUTRAL)));
			}
			if (module != null && module.modKey() != null && works(mod)) {
				keyAccess = Rows.Access.of(new Catalog.Row("Toggle key", "key", module, module.modKey(), false));
				Rows.Access k = keyAccess;
				toggleKey = add(new DsKeybind((String) k.get(), v -> k.set(v)));
				toggleKey.name("Toggle key for " + mod.name());
			} else {
				keyAccess = null;
				toggleKey = null;
			}
			// The heart (filled when a favorite) and a small secondary Reset: only the On switch is accent.
			// The set's own pixel heart (outlined; filled in the accent when a favorite), never a smooth line icon.
			favourite = add(new DsIconButton(DsIcon.HEART, "Favorite", () -> ControlState.settings().toggleFavorite(mod.favoriteKey())) {
				@Override
				protected void paintIcon(Canvas c, float cx, float cy, float size, int ink) {
					// About Reset's words' height, in a box Reset's height (fit review 12-22: at 1366 x 768 a 7 px heart read as a stray glyph).
					PixelHeart.draw(c, cx, cy, size * 1.3F, favShown, ink, 1);
				}
			}.kind(DsButton.Kind.SECONDARY).size(DsButton.Size.SM));
			favourite.name("Favorite " + mod.name());
			reset = add(new DsButton("Reset", DsButton.Kind.SECONDARY, ModPageView.this::askReset).size(DsButton.Size.SM));
			reset.name("Reset " + mod.name());
			if (module != null && !group && module.status().usable() && mod.unavailable() == null) {
				onAccess = new Rows.Enabled(module);
				Rows.Access a = onAccess;
				on = add(new DsToggle((Boolean) a.get(), v -> a.set(v)));
				on.name(mod.name() + " on");
			} else {
				onAccess = null;
				on = null;
			}
		}

		private float controlsWidth() {
			float total = favourite.prefWidth() + Ds.S8 + reset.prefWidth();
			if (toggleKey != null) {
				total += DsPaint.width(measure(), toggleKeyLabel) + Ds.S8 + toggleKey.prefWidth() + Ds.S16;
			}
			if (on != null) {
				total += Ds.S16 + DsPaint.width(measure(), onLabel) + Ds.S8 + on.prefWidth();
			}
			return total;
		}

		private float textLeft() {
			return x + ICON_BOX + Ds.S16;
		}

		@Override
		public float prefHeight(float width) {
			float cw = controlsWidth();
			float textW = width - (ICON_BOX + Ds.S16);
			below = textW - cw - Ds.S24 < 200;
			float textRoom = below ? textW : textW - cw - Ds.S24;
			float text = DsType.lineHeight(MenuView.PAGE_TITLE) + Ds.S4 + about.prefHeight(textRoom);
			float hh = Math.max(ICON_BOX, text);
			return below ? hh + Ds.S12 + Ds.H_SM : hh;
		}

		@Override
		protected void layout() {
			float cw = controlsWidth();
			float tl = textLeft();
			float textRight = below ? x + w : x + w - cw - Ds.S24;
			float th = DsType.lineHeight(MenuView.PAGE_TITLE);
			float tagsW = 0;
			for (DsBadge tag : tags) {
				tagsW += tag.prefWidth() + Ds.S8;
			}
			float titleW = Math.min(title.prefWidth(), Math.max(40, textRight - tl - tagsW));
			title.setBounds(tl, y, titleW, th);
			float tx = tl + titleW + Ds.S12;
			for (DsBadge tag : tags) {
				float tw = tag.prefWidth();
				tag.setBounds(tx, y + (th - DsBadge.HEIGHT) / 2, tw, DsBadge.HEIGHT);
				tx += tw + Ds.S8;
			}
			float aw = Math.max(0, textRight - tl);
			about.setBounds(tl, y + th + Ds.S4, aw, about.prefHeight(aw));
			// The controls, right to left: On, Reset mod, Favourite, Toggle key; centred on the title's line (under the text when narrow).
			float rowY = below ? y + h - Ds.H_SM : y + (th - Ds.H_SM) / 2;
			float rx = x + w;
			if (on != null) {
				float ow = on.prefWidth();
				float oh = on.prefHeight(ow);
				on.setBounds(rx - ow, rowY + (Ds.H_SM - oh) / 2, ow, oh);
				rx -= ow + Ds.S8 + DsPaint.width(measure(), onLabel) + Ds.S16;
			}
			float rw = reset.prefWidth();
			reset.setBounds(rx - rw, rowY, rw, Ds.H_SM);
			rx -= rw + Ds.S8;
			float fw = favourite.prefWidth();
			favourite.setBounds(rx - fw, rowY, fw, Ds.H_SM);
			rx -= fw + Ds.S16;
			if (toggleKey != null) {
				float kw = toggleKey.prefWidth();
				toggleKey.setBounds(rx - kw, rowY, kw, Ds.H_SM);
			}
		}

		@Override
		protected void paint(Canvas c) {
			sync();
			float s = ICON_BOX;
			DsPaint.surface(c, x, y, s, s, Ds.rCard(), DsTheme.SURFACE_2, DsTheme.LINE);
			// Exactly the grid tile's icon (ModTileView): Flint's own pixel-art icon in the tile's tint, else the card's picture.
			int iconPx = ItemArt.fitPx(c.px(s * 0.8F), ItemArt.headerPx(c.unitScale()));
			if (!ModIcons.drawPx(c, mod, x + s / 2, y + s / 2, iconPx, ModIcons.tint(HomeView.on(mod) ? 1 : 0))) {
				ItemArt.drawPx(c, ItemArt.of(mod.key()), x + s / 2, y + s / 2, iconPx);
			}
			float cy = reset.y() + Ds.H_SM / 2;
			if (toggleKey != null) {
				float lw = DsPaint.width(c, toggleKeyLabel);
				DsPaint.text(c, toggleKeyLabel, toggleKey.x() - Ds.S8 - lw, cy, lw + 1, DsTheme.TEXT_2);
			}
			if (on != null) {
				float lw = DsPaint.width(c, onLabel);
				DsPaint.text(c, onLabel, on.x() - Ds.S8 - lw, cy, lw + 1, on.on() ? DsTheme.TEXT : DsTheme.TEXT_2);
				// A hairline between the page's actions and its switch.
				DsPaint.surface(c, on.x() - Ds.S8 - lw - Ds.S8, reset.y() + Ds.S4, 0.5F, Ds.H_SM - Ds.S8, 0, DsTheme.LINE, 0);
			}
		}

		/** Follows the model: the switch, the toggle key, favourite, the members on, why a server keeps it off. */
		private void sync() {
			if (on != null && onAccess != null) {
				boolean value = (Boolean) onAccess.get();
				if (on.on() != value) {
					on.setOn(value);
				}
				int revision = ServerRules.revision();
				if (revision != rulesSeen && module != null) {
					rulesSeen = revision;
					String reason = ServerRules.reason(module.id());
					if (!Objects.equals(reason, serverReason)) {
						serverReason = reason;
						if (reason == null) {
							on.setEnabled(true);
						} else {
							on.setDisabled(reason);
						}
					}
				}
			}
			if (toggleKey != null && keyAccess != null && !toggleKey.listening()) {
				String key = (String) keyAccess.get();
				if (!toggleKey.keyName().equals(key)) {
					toggleKey.setKey(key);
				}
			}
			boolean fav = ControlState.settings().isFavorite(mod.favoriteKey());
			if (fav != favShown) {
				favShown = fav;
				favourite.setIcon(fav ? DsIcon.HEART_FILLED : DsIcon.HEART);
				favourite.tooltip(fav ? "Favorited" : "Favorite");
			}
			boolean any = anyChanged();
			if (any && !reset.enabled()) {
				reset.setEnabled(true);
			} else if (!any && reset.enabled()) {
				reset.setDisabled("Everything is at its default");
			}
		}
	}

	// ---------- the sections ----------

	/** The middle column's content: a notice, a lead panel, the sections, a closing panel (and the right column when narrow). */
	private final class Body extends Node {
		/** Laid out first, over everything (the preview column when it stacks under the header), or null. */
		@Nullable Node first;

		/** The children in the order they are laid out: {@link #first}, then the rest as added. */
		private Node at(int i) {
			if (first == null) {
				return child(i);
			}
			if (i == 0) {
				return first;
			}
			int seen = 0;
			for (int k = 0; k < childCount(); k++) {
				Node child = child(k);
				if (child != first && ++seen == i) {
					return child;
				}
			}
			return child(i);
		}

		@Override
		public float prefHeight(float width) {
			float total = 0;
			int shown = 0;
			for (int i = 0; i < childCount(); i++) {
				Node child = at(i);
				if (child.visible()) {
					total += child.prefHeight(rowWidth(width)) + (shown > 0 ? Ds.S32 : 0);
					shown++;
				}
			}
			return total + Ds.S32;
		}

		/**
		 * The rows' width: the whole body. The scroll keeps its bar in its own gutter (DsScroll), so the cards end where the header
		 * (Reset, the On switch) does (fit review 12-22: at 1366 the cards stopped 6 px short of Reset).
		 */
		private float rowWidth(float width) {
			return Math.max(0, width);
		}

		@Override
		protected void layout() {
			float cy = y;
			float rw = rowWidth(w);
			for (int i = 0; i < childCount(); i++) {
				Node child = at(i);
				if (!child.visible()) {
					continue;
				}
				float ch = child.prefHeight(rw);
				child.setBounds(x, cy, rw, ch);
				cy += ch + Ds.S32;
			}
		}
	}

	/**
	 * One section: its title, "N settings · M changed" (and a member's switch on a group card), and a card of its rows. A long
	 * section shows its first {@value #FOLD_AFTER} rows and a row that opens the rest; Flint's fine-detail sections ("More in
	 * Flint · Look") start folded. A list the player adds to shows each added entry as a row above it.
	 */
	private final class SectionBlock extends Node {
		final String title;
		final DsCard card;
		final @Nullable DsToggle memberSwitch;
		/** On a group card, the member this section is (its switch is the section's). */
		final @Nullable ModuleDescriptor member;
		/** A member's own page panel under its rows (View Model's Item Customizer), or null. */
		final @Nullable Node panel;
		private final Rows.@Nullable Access memberAccess;
		private final TextLine titleLine;
		private final TextLine meta = DsType.line(DsType.BODY, "");
		/** The rows in order, each with its added entries (or null). */
		private final List<Node> rows = new ArrayList<>();
		/** Each row's part of the section ("Items", "Text" on Armor's card), or null. */
		private final List<@Nullable String> rowParts = new ArrayList<>();
		private final List<RowFactory.@Nullable Added> added = new ArrayList<>();
		private final @Nullable DsListRow fold;
		private boolean open;
		/** The first row the fold hides (0: the whole section starts folded). */
		private final int foldFrom;
		private int shownSettings = -1;
		private int shownChanged = -1;
		int changed;
		/** The switch whose module the rows belong to: the member's on a group card, else the page's own (null: none). */
		private final Rows.@Nullable Access owning;
		/** Whether the rows are dimmed now (their mod is off): drawn at 40%, out of reach, with the line under the title. */
		private boolean off;
		private final TextLine offLine;
		/** The modules whose settings the section's rows hold (not the mods its link rows lead to). */
		private final java.util.Set<String> modules = new java.util.HashSet<>();

		SectionBlock(Catalog.Section section) {
			String raw = section.title();
			boolean detail = raw.startsWith(Catalog.MORE + " · ");
			title = RowFactory.sentence(detail ? raw.substring(Catalog.MORE.length() + 3) : raw.equals(Catalog.MORE) ? "More" : raw);
			titleLine = DsType.line(DsType.TITLE, title);
			card = add(new DsCard().padding(0));
			ModuleDescriptor owner = group ? section.member() : null;
			DsToggle member = null;
			Rows.Access memberA = null;
			if (owner != null) {
				memberA = new Rows.Enabled(owner);
				Rows.Access a = memberA;
				member = add(new DsToggle((Boolean) a.get(), v -> a.set(v)));
				member.name(owner.name() + " on");
				if (!owner.status().usable()) {
					member.setDisabled(owner.statusNote() != null ? owner.statusNote() : "Not available here");
				}
			}
			this.member = owner;
			Node own = owner == null ? null : PagePanel.of(host, owner.id());
			if (own == null && owner != null) {
				own = MenuHost.extraPanel(owner.id());
			}
			if (own instanceof ItemCustomizerPanel items) {
				// The card's other members show Fire, Screen Overlays and Totem as their own sections.
				items.ownCardsOnly();
			}
			panel = own == null ? null : add(own);
			// A member's fine-detail parts ("More in Flint · Look") go last and start folded behind a row named after the first.
			List<Catalog.Row> ordered = new ArrayList<>(section.rows().size());
			List<Catalog.Row> later = new ArrayList<>();
			String laterTitle = null;
			java.util.Map<Catalog.Row, String> partOf = new java.util.IdentityHashMap<>();
			if (section.parts().isEmpty()) {
				ordered.addAll(section.rows());
			} else {
				for (Catalog.Section part : section.parts()) {
					if (part.title().startsWith(Catalog.MORE + " · ")) {
						if (laterTitle == null) {
							laterTitle = part.title().substring(Catalog.MORE.length() + 3);
						}
						later.addAll(part.rows());
					} else {
						ordered.addAll(part.rows());
						for (Catalog.Row r : part.rows()) {
							partOf.put(r, part.title());
						}
					}
				}
			}
			// Each mod's toggle key and its notice go last, into the folded rows (once per member on a group card: not essentials).
			List<Catalog.Row> keys = new ArrayList<>();
			ordered.removeIf(r -> keyRow(r) && keys.add(r));
			later.removeIf(r -> keyRow(r) && keys.add(r));
			later.addAll(keys);
			int plain = -1;
			ordered.addAll(later);
			int laterFrom = ordered.size() - later.size();
			for (int r = 0; r < ordered.size(); r++) {
				Catalog.Row row = ordered.get(r);
				if (r == laterFrom) {
					plain = rows.size();
				}
				if (row.module() != null && row.action() == null) {
					modules.add(row.module().id());
				}
				if (RowFactory.hiddenHere(row)) {
					// Only what works on this Minecraft: no "unavailable" rows, no slot this version doesn't have.
					continue;
				}
				if (module != null && row.module() == module && module.modKey() != null && row.setting() == module.modKey() && works(mod)) {
					// The toggle key is in the header.
					continue;
				}
				if (owner != null && row.toggle() && row.module() == owner) {
					// The member's switch is beside the title already.
					continue;
				}
				if (group && member == null && row.toggle() && row.module() != null && row.module() != module) {
					// A member's own switch goes beside its section's title.
					memberA = Rows.Access.of(row);
					Rows.Access a = memberA;
					member = add(new DsToggle((Boolean) a.get(), v -> a.set(v)));
					member.name(row.label());
					continue;
				}
				rows.add(RowFactory.row(host, row));
				rowParts.add(partOf.get(row));
				added.add(RowFactory.Added.of(row));
			}
			RowFactory.oneWidth(rows);
			memberSwitch = member;
			memberAccess = memberA;
			if (memberA != null) {
				owning = memberA;
			} else if (!group && module != null && module.status().usable() && mod.unavailable() == null && modules.contains(module.id())) {
				owning = new Rows.Enabled(module);
			} else {
				owning = null;
			}
			// The switch the player sees: beside the section's title it goes by that title (fit review 12-22: "Turn on Custom
			// crosshair", not the mod's name "Crosshair"); else the member's or the mod's name, as its section title reads it ("Turn on
			// Armor bar", never "Armor Bar").
			String whose = memberSwitch != null ? title : this.member != null ? this.member.name() : mod.name();
			offLine = DsType.line(DsType.BODY, "Turn on " + RowFactory.sentence(whose) + " to change these");
			// Where the fold starts: the whole of a detail section, a member's detail parts, or after the first rows of a long one.
			int from = detail ? 0 : FOLD_AFTER;
			if (!detail && plain >= 0 && plain < rows.size()) {
				from = Math.min(plain, FOLD_AFTER);
			}
			boolean folds = detail || rows.size() - from > 1 && (plain >= 0 || rows.size() > FOLD_AFTER + 1);
			open = !folds;
			foldFrom = from;
			if (folds) {
				String head = detail ? null : plain >= 0 && from == plain && laterTitle != null ? laterTitle : "Advanced";
				fold = new DsListRow(foldText(head, foldFrom), null).onClick(() -> {
					open = true;
					rebuild();
				});
				fold.divider(false);
			} else {
				fold = null;
			}
			rebuild();
			name(title);
		}

		/** Whether {@code row} is a mod's toggle key or its on-screen notice. */
		private static boolean keyRow(Catalog.Row row) {
			ModuleDescriptor m = row.module();
			return m != null && row.setting() != null && row.action() == null && (row.setting() == m.modKey() || row.setting() == m.modKeyNotify());
		}

		/**
		 * "Look: spacing, background, border and 9 more"; {@code head} null: "Show 12 settings: ..." (a section folded whole). Rows
		 * from several parts are named by their parts ("Advanced: items, text, position and warning", not "sword, pickaxe, axe and 28
		 * more": fit review 12-22).
		 */
		private String foldText(@Nullable String head, int from) {
			StringBuilder text = new StringBuilder(head == null ? "Show " + (rows.size() == 1 ? "1 setting" : rows.size() + " settings") + ": " : head + ": ");
			List<String> parts = new ArrayList<>();
			for (int i = from; i < rowParts.size(); i++) {
				String part = rowParts.get(i);
				if (part != null && !parts.contains(part)) {
					parts.add(part);
				}
			}
			if (parts.size() >= 2) {
				int named = parts.size() > 4 ? 3 : parts.size();
				for (int i = 0; i < named; i++) {
					if (i > 0) {
						text.append(i == named - 1 && named == parts.size() ? " and " : ", ");
					}
					String part = parts.get(i);
					boolean word = part.length() > 1 && Character.isUpperCase(part.charAt(0)) && Character.isLowerCase(part.charAt(1));
					text.append(word ? part.substring(0, 1).toLowerCase(Locale.ROOT) + part.substring(1) : part);
				}
				if (named < parts.size()) {
					text.append(" and more");
				}
				return text.toString();
			}
			int shown = 0;
			int hidden = rows.size() - from;
			// Names what works here first: a row this version doesn't have (1.8.9's mace and trident slots) only fills in.
			List<Node> order = new ArrayList<>();
			for (int i = from; i < rows.size(); i++) {
				Node row = rows.get(i);
				if (row.enabled() && row.disabledReason() == null) {
					order.add(row);
				}
			}
			for (int i = from; i < rows.size(); i++) {
				if (!order.contains(rows.get(i))) {
					order.add(rows.get(i));
				}
			}
			for (Node row : order) {
				String label = label(row);
				if (label == null) {
					continue;
				}
				if (shown == 3) {
					break;
				}
				if (shown > 0) {
					text.append(shown == 2 && hidden == 3 ? " and " : ", ");
				}
				// Lower case for the list, but not a name or an abbreviation ("CPS", "FOV").
				boolean word = label.length() > 1 && Character.isUpperCase(label.charAt(0)) && Character.isLowerCase(label.charAt(1));
				text.append(word ? label.substring(0, 1).toLowerCase(Locale.ROOT) + label.substring(1) : label);
				shown++;
			}
			if (hidden > 3) {
				text.append(" and ").append(hidden - 3).append(" more");
			}
			return text.toString();
		}

		private @Nullable String label(Node row) {
			return row instanceof DsListRow r ? r.title() : null;
		}

		int rowCount() {
			return rows.size();
		}

		/** Whether the section's rows set module {@code moduleId}. */
		boolean holds(String moduleId) {
			return modules.contains(moduleId);
		}

		/** How many settings it shows (for its title and the index). */
		int settings() {
			int n = memberSwitch != null ? 1 : 0;
			for (Node row : rows) {
				if (RowFactory.counts(row)) {
					n++;
				}
			}
			// An embedded panel's rows are the section's too: the index counts what the section shows.
			return panel == null ? n : n + shownRows(panel);
		}

		/** The kit setting rows {@code node} shows. */
		private static int shownRows(Node node) {
			if (!node.visible()) {
				return 0;
			}
			if (node instanceof RowFactory.SettingRow) {
				return 1;
			}
			int n = 0;
			for (int i = 0; i < node.childCount(); i++) {
				n += shownRows(node.child(i));
			}
			return n;
		}

		/** Lays the card out again: each row (an added list's entries first), folded rows hidden behind the fold row. */
		void rebuild() {
			card.clearChildren();
			DsListRow last = null;
			for (int i = 0; i < rows.size(); i++) {
				boolean hidden = !open && fold != null && i >= foldFrom;
				RowFactory.Added list = added.get(i);
				if (list != null && !hidden) {
					for (Node entry : list.rows()) {
						card.add(entry);
					}
				}
				Node row = rows.get(i);
				row.setVisible(!hidden);
				card.add(row);
				if (row instanceof DsListRow r) {
					r.divider(true);
					if (!hidden) {
						last = r;
					}
				}
			}
			if (fold != null && !open) {
				card.add(fold);
			} else if (last != null && last == card.child(card.childCount() - 1)) {
				// No line under the card's last row (the card's edge is there).
				last.divider(false);
			}
			invalidate();
			if (parent() != null) {
				parent().invalidate();
			}
		}

		private float head() {
			return Math.max(DsType.lineHeight(DsType.TITLE), memberSwitch != null ? memberSwitch.prefHeight(memberSwitch.prefWidth()) : 0);
		}

		/** Whether the rows' mod is off now (its rows then wait, dimmed). */
		private boolean modOff() {
			return owning != null && !rows.isEmpty() && !(Boolean) owning.get();
		}

		@Override
		public float prefHeight(float width) {
			if (off) {
				// Folded to its title and the one line that says how to change it (no dimmed rows).
				return head() + Ds.S4 + DsType.lineHeight(DsType.BODY);
			}
			float total = head() + Ds.S12;
			if (!rows.isEmpty() || panel == null) {
				total += card.prefHeight(width);
			}
			if (panel != null) {
				total += (rows.isEmpty() ? 0 : Ds.S16) + panel.prefHeight(width);
			}
			return total;
		}

		@Override
		protected void layout() {
			float hd = head();
			if (memberSwitch != null) {
				float sw = memberSwitch.prefWidth();
				float sh = memberSwitch.prefHeight(sw);
				float top = Math.max(DsType.lineHeight(DsType.TITLE), sh);
				memberSwitch.setBounds(x + w - Ds.S24 - sw, y + (top - sh) / 2, sw, sh);
			}
			float cy = y + hd + Ds.S12;
			card.setVisible(!off && (!rows.isEmpty() || panel == null));
			if (panel != null) {
				panel.setVisible(!off);
			}
			if (card.visible()) {
				float ch = card.prefHeight(w);
				card.setBounds(x, cy, w, ch);
				cy += ch + Ds.S16;
			}
			if (panel != null) {
				panel.setBounds(x, cy, w, panel.prefHeight(w));
			}
		}

		@Override
		protected void paint(Canvas c) {
			// Follows the model: added entries, the member's switch, what is changed.
			for (RowFactory.Added list : added) {
				if (list != null && list.changed()) {
					rebuild();
					break;
				}
			}
			if (memberSwitch != null && memberAccess != null) {
				boolean value = (Boolean) memberAccess.get();
				if (memberSwitch.on() != value) {
					memberSwitch.setOn(value);
				}
			}
			boolean nowOff = modOff();
			if (nowOff != off) {
				off = nowOff;
				card.setInert(off);
				if (panel != null) {
					panel.setInert(off);
				}
				// The section folds to one line while its mod is off, and opens again with its rows when it is turned on.
				card.setVisible(!off && (!rows.isEmpty() || panel == null));
				if (panel != null) {
					panel.setVisible(!off);
				}
				invalidate();
				if (parent() != null) {
					parent().invalidate();
				}
			}
			int n = settings();
			int ch = 0;
			for (Node row : rows) {
				if (RowFactory.changed(row)) {
					ch++;
				}
			}
			changed = ch;
			if (n != shownSettings || ch != shownChanged) {
				shownSettings = n;
				shownChanged = ch;
				meta.set(RowFactory.count(n, ch));
			}
			float th = DsType.lineHeight(DsType.TITLE);
			float hd = Math.max(th, memberSwitch != null ? memberSwitch.prefHeight(memberSwitch.prefWidth()) : 0);
			float cy = y + hd / 2;
			float tw = DsPaint.width(c, titleLine);
			float room = (memberSwitch != null ? memberSwitch.x() - Ds.S16 : x + w) - x;
			DsPaint.text(c, titleLine, x, cy, room, DsTheme.TEXT);
			float mx = x + Math.min(tw, room) + Ds.S12;
			if (!meta.text().isEmpty()) {
				DsPaint.text(c, meta, mx, cy + Ds.S4 / 2, Math.max(0, x + room - mx), DsTheme.TEXT_3);
			}
			if (off) {
				DsPaint.text(c, offLine, x, y + hd + Ds.S4 + DsType.lineHeight(DsType.BODY) / 2, w, DsTheme.TEXT_2);
			}
		}
	}

	/** Why the mod doesn't work here, or what to know first (another mod does it, a server keeps it off, a shader pack's blur). */
	private static final class Notice extends Node {
		private final DsLabel text;

		Notice(String why) {
			text = add(new DsLabel(DsType.BODY, why, DsInk.TEXT_2).wrap(true));
			name(why);
		}

		@Override
		public float prefHeight(float width) {
			return text.prefHeight(width - 2 * Ds.S16 - Ds.ICON_MD - Ds.S12) + 2 * Ds.S12;
		}

		@Override
		protected void layout() {
			float tx = x + Ds.S16 + Ds.ICON_MD + Ds.S12;
			float tw = x + w - Ds.S16 - tx;
			text.setBounds(tx, y + Ds.S12, tw, text.prefHeight(tw));
		}

		@Override
		protected void paint(Canvas c) {
			DsPaint.surface(c, x, y, w, h, Ds.rCard(), DsTheme.SURFACE_2, DsTheme.LINE);
			com.flintclient.client.ui.kit.ds.DsIcons.draw(c, DsIcon.INFO_CIRCLE, x + Ds.S16, y + Ds.S12, Ds.ICON_MD, DsTheme.TEXT_2);
		}
	}

	// ---------- pickers ----------

	/**
	 * The shared pickers over a page (a sound, an item, a long list; today's colour picker for the panels that use it) and going
	 * elsewhere: the {@link Host} RowFactory's rows ask. A page adds {@link #colors} and {@link #lists} as its last children,
	 * over its whole area, and lets Esc close them first ({@link #close}). Shared with the Settings tab.
	 */
	static final class Pickers implements Host {
		final ListPicker lists = new ListPicker();
		final ColorPicker colors = new ColorPicker();
		private final FlintMenu menu;
		/** The mod page these pickers are on (null on the Settings tab): a link to a mod on the same card scrolls there. */
		@Nullable ModPageView page;

		Pickers(FlintMenu menu) {
			this.menu = menu;
		}

		/** Closes an open picker; whether one was open. */
		boolean close() {
			if (colors.open()) {
				colors.close();
				return true;
			}
			if (lists.open()) {
				lists.close();
				return true;
			}
			return false;
		}

		@Override
		public void openColorPicker(Node anchor, String name, int defaultRgb, IntSupplier get, IntConsumer set, ColorPicker.@Nullable Clear clear) {
			lists.close();
			colors.show(anchor, name, defaultRgb, get, set, clear);
		}

		@Override
		public void openChooser(Node anchor, String name, List<ListPicker.Item> items, boolean allowNone, Supplier<String> current,
			java.util.function.Consumer<String> choose, java.util.function.@Nullable Consumer<String> preview) {
			colors.close();
			lists.choose(anchor, name, items, allowNone, current, choose, preview);
		}

		@Override
		public void openValues(Node anchor, String name, List<ListPicker.Item> items, ListPicker.Values model,
			java.util.function.@Nullable Consumer<String> preview) {
			colors.close();
			lists.values(anchor, name, items, model, preview);
		}

		/**
		 * The grid card that holds the module (its group or its own), scrolled to the module's section (on this page when it is the
		 * same card: Animations' link to View Model's Hand & Items); else the settings page that switches it.
		 */
		@Override
		public void openModule(String moduleId) {
			Catalog catalog = menu.catalog();
			Catalog.Mod card = catalog.cardFor(moduleId);
			if (card != null) {
				if (page != null && page.mod.key().equals(card.key())) {
					page.focusMember(moduleId);
					return;
				}
				pendingFocus = moduleId;
				menu.openMod(card);
				return;
			}
			Catalog.Page page = catalog.pageFor(moduleId);
			if (page != null) {
				menu.showSettings(page.key());
				return;
			}
			Catalog.Mod mod = catalog.modFor(moduleId);
			if (mod != null) {
				menu.openMod(mod);
			}
		}

		@Override
		public void openTheme() {
			menu.showSettings("theme");
		}
	}

	/** The group model's members (the groups part's {@code Catalog.Mod.members()}); one card's own module otherwise. */
	static final class Groups {
		private Groups() {
		}

		static List<ModuleDescriptor> members(Catalog.Mod mod) {
			return mod.members();
		}

		static boolean group(Catalog.Mod mod) {
			return mod.group();
		}

		static int membersOn(Catalog.Mod mod) {
			return mod.membersOn();
		}
	}

	/** For QA tours: opens every folded section ("Advanced", a member's detail rows); how many it opened. */
	int unfoldAll() {
		int n = 0;
		for (SectionBlock s : sections) {
			if (s.fold != null && !s.open) {
				s.open = true;
				s.rebuild();
				n++;
			}
		}
		return n;
	}

	/** For QA tours: scrolls to screen {@code n} of the page (0 the top; each 90% of the view); whether the page reaches it. */
	boolean scrollScreen(int n) {
		float max = scroll.model().maxOffset();
		float want = Math.max(0, n * scroll.height() * 0.9F);
		scroll.model().scrollTo(Math.min(max, want), true);
		scroll.invalidate();
		return want <= max || n == 0;
	}

	/** For QA and the lead: whether the page is laid out narrow (the right column under the rows). */
	boolean narrow() {
		return narrow;
	}
}
