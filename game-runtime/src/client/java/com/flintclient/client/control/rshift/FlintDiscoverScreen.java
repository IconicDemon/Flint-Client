package com.flintclient.client.control.rshift;

import com.flintclient.client.host.InviteInbox;
import com.flintclient.client.module.social.MenuArt;
import com.flintclient.client.module.social.MenuFeeds;
import com.flintclient.client.module.social.MenuLink;
import com.flintclient.client.module.social.MenuLink.Partner;
import com.flintclient.client.module.social.ServerStatus;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsDropdown;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsScreen;
import com.flintclient.client.ui.kit.ds.DsScroll;
import com.flintclient.client.ui.kit.ds.DsSearch;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Partnered servers (the title's Discover button, the pause menu's tile): the servers and communities Flint partners with, as
 * list rows in the launcher's Servers page manner (1.0.9: rows, no cards, no banners). Each row: the server's icon (the
 * Store's logo, else its library or featured picture cut square, else the server's own icon from its status, else a small
 * quiet letter), the name, one muted line about it, the address and versions, the players online and the ping from this PC
 * ({@link ServerStatus}: the status ping Minecraft's server list uses), then one Join button and a ⋯ menu with its verified
 * links. Search and a sort (Recommended, Players, Name) above; the loading, offline, empty and no-match states are words only.
 * The listings are the Flint app's partner feed through the game link ({@link MenuFeeds}). Play: the launcher checks the
 * server again (still listed, public, this version), then Minecraft's own connection screen joins it. An opaque page in the
 * theme; sizes follow the window (kit scale). Platform-free: the same file on every line.
 */
public final class FlintDiscoverScreen extends DsScreen {
	/** The list's widest, in units. */
	static final float LIST_MAX_W = 780;
	static final float ROW_H = 60;
	static final float ROW_GAP = Ds.S8;
	/** The server's icon, square (the launcher's Servers rows carry one icon, never a banner). */
	static final float LOGO = 40;
	static final float STATS_W = 84;
	static final float PLAY_W = 60;
	/** The Players sort looks at the live counts at most this often. */
	static final long RESORT_MS = 1000;
	/** The library/featured picture's decoded size (fixed: one texture per picture, made once); the icon is its middle square. */
	static final int STRIP_W = 384;
	static final int STRIP_H = 216;

	private enum Sort {
		RECOMMENDED("Recommended"),
		PLAYERS("Players"),
		NAME("Name");

		final String text;

		Sort(String text) {
			this.text = text;
		}
	}

	private final @Nullable Object parent;
	private final MenuFeeds feeds = MenuFeeds.get();
	private final TextLine title = DsType.line(DsType.HEADLINE, "Partnered servers");
	private final TextLine intro = DsType.line(DsType.BODY, "Servers and communities that partner with Flint.");
	private @Nullable Page page;
	private Sort sort = Sort.RECOMMENDED;
	private String query = "";
	private int shownRevision = -1;
	private Sort shownSort = Sort.RECOMMENDED;
	// Players: the order shown (by id) and when it was last checked against the live counts.
	private final List<String> shownOrder = new ArrayList<>();
	private long resortedAt;
	private String shownQuery = "";
	private @Nullable String joining;
	private @Nullable DsButton joiningButton;
	/** Bumped when the page is hidden or closed: a join answer from before then is dropped (it never joins behind the player). */
	private int joinToken;
	private boolean onScreen;

	public FlintDiscoverScreen(@Nullable Object parent) {
		super("Partnered servers", 320, 240);
		this.parent = parent;
		feeds.version(MenuHost.minecraftVersion());
		feeds.want(MenuFeeds.Feed.PARTNERS, null, System.currentTimeMillis());
	}

	/** QA tours: opens Partnered servers over the screen shown now (as the pause menu's tile does). */
	public static void open() {
		MenuHost.show(new FlintDiscoverScreen(com.flintclient.client.platform.HostScreen.current()));
	}

	@Override
	protected void build(Node root) {
		page = root.add(new Page());
	}

	@Override
	protected void layoutContent(float width, float height) {
		if (page != null) {
			page.setBounds(0, 0, width, height);
		}
	}

	@Override
	protected void update() {
		super.update();
		feeds.want(MenuFeeds.Feed.PARTNERS, null, System.currentTimeMillis());
		feeds.tick();
		if (page != null && (feeds.revision() != shownRevision || sort != shownSort || !query.equals(shownQuery))) {
			shownRevision = feeds.revision();
			shownSort = sort;
			shownQuery = query;
			show(listed());
		} else if (page != null && sort == Sort.PLAYERS && resortDue(System.currentTimeMillis())) {
			// Sorted by players, the order follows the live counts as the pings land: checked once a second at most, the sort
			// stable (ties keep the feed's order), and never while a click is held, a menu is open or nothing moved.
			List<Partner> now = listed();
			if (!sameOrder(now)) {
				show(now);
			}
		}
	}

	private boolean resortDue(long now) {
		if (now - resortedAt < RESORT_MS || captured() != null || hasModal()) {
			return false;
		}
		resortedAt = now;
		return true;
	}

	private void show(List<Partner> listed) {
		shownOrder.clear();
		for (Partner p : listed) {
			shownOrder.add(p.id());
		}
		if (page != null) {
			page.rebuild(listed);
		}
	}

	private boolean sameOrder(List<Partner> listed) {
		if (listed.size() != shownOrder.size()) {
			return false;
		}
		for (int i = 0; i < listed.size(); i++) {
			if (!listed.get(i).id().equals(shownOrder.get(i))) {
				return false;
			}
		}
		return true;
	}

	/** An opaque page in the theme: nothing of the world or the title art shows through the list. */
	@Override
	protected void paintBackdrop(Canvas c) {
		c.fill(0, 0, Math.max(c.px(hostGuiWidth()), hostWindowWidth()) + c.scale(),
			Math.max(c.px(hostGuiHeight()), hostWindowHeight()) + c.scale(), DsTheme.BG);
	}

	@Override
	protected void finishClose() {
		if (hostIsShown()) {
			hostShow(parent);
		} else {
			super.finishClose();
		}
	}

	@Override
	protected void shown() {
		super.shown();
		onScreen = true;
	}

	/** Hidden (closed, or a link's confirmation over it): a Play still waiting for the launcher is called off. */
	@Override
	protected void hidden() {
		super.hidden();
		onScreen = false;
		joinToken++;
		joining = null;
		if (joiningButton != null) {
			joiningButton.loading(false);
			joiningButton = null;
		}
	}

	// ---------- the listings ----------

	private List<Partner> listed() {
		List<Partner> out = new ArrayList<>();
		for (Partner p : feeds.partners().partners()) {
			if (matches(p, query)) {
				out.add(p);
			}
		}
		if (sort == Sort.PLAYERS) {
			// The counts read once before sorting (the pings land on other threads), so the order is consistent.
			Map<String, Long> counts = new HashMap<>();
			for (Partner p : out) {
				counts.put(p.id(), players(p));
			}
			out.sort(Comparator.comparingLong((Partner p) -> counts.get(p.id())).reversed());
		} else if (sort == Sort.NAME) {
			out.sort(Comparator.comparing(p -> p.name().toLowerCase(Locale.ROOT)));
		}
		return out;
	}

	static boolean matches(Partner p, String q) {
		if (q.isEmpty()) {
			return true;
		}
		return p.name().toLowerCase(Locale.ROOT).contains(q) || p.summary().toLowerCase(Locale.ROOT).contains(q)
			|| p.address() != null && p.address().toLowerCase(Locale.ROOT).contains(q);
	}

	/** The players online now: the live ping's count, else the Store's, else a community's members online. */
	static long players(Partner p) {
		if (p.address() != null) {
			ServerStatus.Status s = ServerStatus.get(p.address());
			if (s != null && s.online() && s.playersOnline() >= 0) {
				return s.playersOnline();
			}
		}
		return p.stats() != null ? p.stats().players() : p.membersOnline();
	}

	/** Where a community's or host's button goes: its Discord, else its page; null when the listing has neither. */
	static @Nullable String primaryUrl(Partner partner) {
		if ("discord".equals(partner.kind())) {
			String discord = partner.links().get("discord");
			return discord != null ? discord : partner.primaryUrl();
		}
		return partner.primaryUrl() != null ? partner.primaryUrl() : partner.links().get("website");
	}

	/** Play: the launcher checks the server again, then Minecraft's own screen joins it; a community or host opens its page. */
	private void play(Partner partner, DsButton button) {
		if (!partner.server()) {
			String url = primaryUrl(partner);
			if (url != null) {
				MenuHost.openLink(this, url);
			}
			return;
		}
		if (joining != null) {
			return;
		}
		String blocked = MenuHost.multiplayerBlocked();
		if (blocked != null) {
			toasts().show(DsIcon.ALERT_CIRCLE, blocked);
			return;
		}
		joining = partner.id();
		joiningButton = button;
		button.loading(true);
		int token = ++joinToken;
		String version = MenuHost.minecraftVersion();
		feeds.run(link -> link.partnerJoin(partner.id(), version), target -> {
			if (token != joinToken || !onScreen) {
				return;
			}
			joining = null;
			joiningButton = null;
			button.loading(false);
			join(target);
		}, why -> {
			if (token != joinToken || !onScreen) {
				return;
			}
			joining = null;
			joiningButton = null;
			button.loading(false);
			toasts().show(DsIcon.ALERT_CIRCLE, "unreachable".equals(why) ? "Flint isn't running. Open the Flint app and try again." : why);
		});
	}

	/**
	 * Joins the server the launcher answered. In a world (the pause menu's tile), the world is left first, as Save and Quit does,
	 * then Minecraft's own screen connects (the invite path: {@link InviteInbox#leaveAndJoin}).
	 */
	private void join(MenuLink.Join target) {
		if (!InviteInbox.leaveAndJoin(new InviteInbox.Join(target.address(), target.name(), MenuHost.minecraftVersion(), "", true))) {
			toasts().show(DsIcon.ALERT_CIRCLE, "Leave your world first, then press Join again.");
		}
	}

	/** The ⋯ menu: a listing's verified links (each after Minecraft's link check), and checking a server again. */
	private void openMenu(Node anchor, Partner partner) {
		LibraryPage.MenuList list = new LibraryPage.MenuList();
		for (Map.Entry<String, String> link : partner.links().entrySet()) {
			String url = link.getValue();
			list.item(linkName(link.getKey()), () -> MenuHost.openLink(this, url), false);
		}
		if (partner.address() != null) {
			String address = partner.address();
			if (!partner.links().isEmpty()) {
				list.divider();
			}
			list.item("Check again", () -> ServerStatus.refresh(address), false);
		}
		popover(anchor, list, 120).alignEnd(true);
	}

	static String linkName(String kind) {
		return switch (kind) {
			case "website" -> "Website";
			case "discord" -> "Discord";
			case "store" -> "Store";
			case "x" -> "X";
			case "youtube" -> "YouTube";
			default -> kind.isEmpty() ? "Link" : Character.toUpperCase(kind.charAt(0)) + kind.substring(1);
		};
	}

	// ---------- the page ----------

	/** The header (Flint's mark, the title, one line, close), search and sort, then the rows or why there are none. */
	private final class Page extends Node {
		private final DsIconButton close;
		private final DsSearch search;
		private final DsDropdown order;
		private final Rows rows = new Rows();
		private final DsScroll scroll;
		private final State state = new State();
		private float listX;
		private float headY;

		Page() {
			close = add(new DsIconButton(DsIcon.X, "Close (Esc)", FlintDiscoverScreen.this::closeRequested));
			search = add(new DsSearch("Search partner servers"));
			search.name("Search partner servers");
			search.onChange(text -> query = text.toLowerCase(Locale.ROOT).trim());
			String[] names = new String[Sort.values().length];
			for (Sort s : Sort.values()) {
				names[s.ordinal()] = "Sort: " + s.text;
			}
			order = add(new DsDropdown(names, 0, index -> sort = Sort.values()[index]));
			order.name("Sort");
			rows.name("Partnered servers");
			scroll = add(new DsScroll(rows));
			add(state);
			scroll.setVisible(false);
			search.setVisible(false);
			order.setVisible(false);
		}

		void rebuild(List<Partner> listed) {
			rows.set(feeds.partners().partners(), listed);
			boolean any = !feeds.partners().partners().isEmpty();
			state.noMatch = any;
			scroll.setVisible(!listed.isEmpty());
			state.setVisible(listed.isEmpty());
			search.setVisible(any);
			order.setVisible(feeds.partners().partners().size() > 1);
			invalidate();
		}

		@Override
		protected void layout() {
			float side = Math.max(Ds.S16, Math.min(Ds.S48, w * 0.04F));
			float listW = Math.min(LIST_MAX_W, w - 2 * side);
			listX = x + (w - listW) / 2;
			boolean shortScreen = shortHeight();
			headY = y + (shortScreen ? Ds.S16 : Ds.S40);
			close.setBounds(listX + listW - Ds.H_MD, headY, Ds.H_MD, Ds.H_MD);
			float toolY = headY + Ds.H_MD + (shortScreen ? Ds.S16 : Ds.S24);
			float ow = Math.min(order.prefWidth(), listW * 0.4F);
			order.setBounds(listX + listW - ow, toolY, ow, Ds.H_MD);
			search.setBounds(listX, toolY, order.visible() ? listW - ow - Ds.S8 : listW, Ds.H_MD);
			float top = search.visible() ? toolY + Ds.H_MD + Ds.S16 : toolY;
			float bottom = y + h - (shortScreen ? Ds.S16 : Ds.S32);
			// As tall as its rows (no empty panel below them), scrolling only when they don't fit.
			float viewH = Math.max(ROW_H, Math.min(rows.prefHeight(listW), bottom - top));
			// The view is the column plus the kit's bar gutter, so the rows end where the search and sort do.
			scroll.setBounds(listX, top, listW + com.flintclient.client.ui.kit.ScrollView.GUTTER, viewH);
			// No match: a short band under the field. Nothing listed: the whole page below the header (the state centres itself).
			state.setBounds(listX, top, listW, state.noMatch ? Math.max(Ds.S64, Math.min(80, bottom - top)) : Math.max(Ds.S64, bottom - top));
		}

		@Override
		protected void paint(Canvas c) {
			c.mark(c.px(listX), c.px(headY), c.px(Ds.H_MD), 1.0F);
			float tx = listX + Ds.H_MD + Ds.S12;
			float limit = close.x() - Ds.S16 - tx;
			if (shortHeight()) {
				DsPaint.text(c, title, tx, headY + Ds.H_MD / 2, limit, DsTheme.TEXT);
			} else {
				DsPaint.text(c, title, tx, headY + 5, limit, DsTheme.TEXT);
				DsPaint.text(c, intro, tx, headY + 19, limit, DsTheme.TEXT_2);
			}
		}
	}

	/** The rows, one under another, a small gap apart. */
	private final class Rows extends Node {
		private final Map<String, Row> byId = new HashMap<>();
		private final List<Row> order = new ArrayList<>();

		/**
		 * Every listing gets a row (kept by id, so a refreshed feed doesn't make their pictures blink); only the ones the search and
		 * sort show are visible, in that order. The hidden ones still count for the action column's width, so it holds still while
		 * the player types.
		 */
		void set(List<Partner> all, List<Partner> listed) {
			Map<String, Row> keep = new HashMap<>();
			for (Partner p : all) {
				Row row = byId.get(p.id());
				if (row == null) {
					row = add(new Row(p));
				} else {
					row.update(p);
				}
				row.setVisible(false);
				keep.put(p.id(), row);
			}
			for (Map.Entry<String, Row> gone : byId.entrySet()) {
				if (!keep.containsKey(gone.getKey())) {
					remove(gone.getValue());
				}
			}
			byId.clear();
			byId.putAll(keep);
			order.clear();
			for (Partner p : listed) {
				Row row = byId.get(p.id());
				if (row != null) {
					row.setVisible(true);
					order.add(row);
				}
			}
			// Children in the order shown, so Tab walks the rows top to bottom whatever the sort.
			for (Row row : byId.values()) {
				remove(row);
			}
			for (Row row : order) {
				add(row);
			}
			for (Row row : byId.values()) {
				if (!row.visible()) {
					add(row);
				}
			}
			invalidate();
		}

		/** One action column for every row (wide enough for the widest label), so the stats line up down the list. */
		private float actionW() {
			float actionW = PLAY_W;
			for (Row row : byId.values()) {
				actionW = Math.max(actionW, row.play.prefWidth());
			}
			return actionW;
		}

		@Override
		public float prefHeight(float width) {
			if (order.isEmpty()) {
				return 0;
			}
			float actionW = actionW();
			float total = (order.size() - 1) * ROW_GAP;
			for (Row row : order) {
				total += row.height(width, actionW);
			}
			return total;
		}

		@Override
		protected void layout() {
			float actionW = actionW();
			float ry = y;
			for (Row row : order) {
				row.actionW = actionW;
				float rh = row.height(w, actionW);
				row.setBounds(x, ry, w, rh);
				ry += rh + ROW_GAP;
			}
		}
	}

	/** One listing as a row. */
	private final class Row extends Node {
		private Partner partner;
		private TextLine name = DsType.line(DsType.TITLE, "");
		private TextLine about = DsType.line(DsType.BODY, "");
		private TextLine meta = DsType.line(DsType.CAPTION, "");
		private TextLine letter = DsType.line(DsType.LABEL, "");
		private final DsButton play;
		private final DsIconButton more;
		// The stats as last drawn, remade only when the answer changes (no allocation per frame).
		private ServerStatus.@Nullable Status statsFor;
		private boolean statsAsked;
		private long storeFor = Long.MIN_VALUE;
		private TextLine players = DsType.line(DsType.LABEL, "");
		private TextLine ping = DsType.line(DsType.CAPTION, "");
		private int bars;
		private boolean hasMeta;
		private boolean hasPing;
		private float actionW = PLAY_W;
		// The pictures' keys and fetches, made once per listing (no allocation per frame); the server icon's per answer.
		private @Nullable String stripKey;
		private MenuArt.@Nullable ArtFetch stripFetch;
		// The Store's logo is made for the place's real pixel size (scaled down to it, or a small one sampled nearest: never a
		// blurry upscale); its key names that size and is remade only when the size changes. The last size shown stays up while
		// a new size loads (a window resize never blanks the icon).
		private @Nullable String logoSha;
		private @Nullable String logoKey;
		private @Nullable String logoShownKey;
		private int logoSide = -1;
		private MenuArt.@Nullable ArtFetch logoFetch;
		private @Nullable String iconKey;
		private MenuArt.@Nullable Fetch iconFetch;
		private ServerStatus.@Nullable Status iconFor;
		private boolean hasAbout;
		private boolean iconPending;
		// The summary as drawn: one line, or wrapped to two or three in a narrow window (the row grows; never an ellipsis).
		// Wrapped again only when the text column's width changes, never per frame.
		private final List<TextLine> aboutLines = new ArrayList<>(3);
		private float aboutFor = -1;
		static final int ABOUT_MAX_LINES = 3;
		static final float LINE_STEP = 14;

		Row(Partner first) {
			this.partner = first;
			DsButton[] holder = new DsButton[1];
			play = add(new DsButton("Join", DsButton.Kind.PRIMARY, () -> play(partner, holder[0])).size(DsButton.Size.SM));
			holder[0] = play;
			DsIconButton[] anchor = new DsIconButton[1];
			more = add(new MoreButton(() -> openMenu(anchor[0], partner)));
			anchor[0] = more;
			update(first);
		}

		void update(Partner p) {
			partner = p;
			name = DsType.line(DsType.TITLE, p.name());
			about = DsType.line(DsType.BODY, p.summary());
			String where = p.address() != null ? p.address() : "";
			String versions = p.versions() != null ? p.versions() : "";
			hasMeta = !where.isEmpty() || !versions.isEmpty();
			hasAbout = !p.summary().isBlank();
			aboutFor = -1;
			meta = DsType.line(DsType.CAPTION, where.isEmpty() ? versions : versions.isEmpty() ? where : where + "  ·  " + versions);
			// The first character, whole (a name may start with an emoji: two chars).
			letter = DsType.line(DsType.TITLE, p.name().isEmpty() ? "" : new String(Character.toChars(p.name().codePointAt(0))).toUpperCase(Locale.ROOT));
			name(p.name());
			String action = p.server() ? "Join" : "discord".equals(p.kind()) ? "Join Discord" : "Visit website";
			play.setLabel(action);
			// Its name says which listing ("Join Emberfall Network"): the narrator reads it, and the rows' buttons are told apart.
			play.name(action + " " + p.name());
			playState();
			more.setVisible(!p.links().isEmpty() || p.address() != null);
			MenuLink.Picture banner = p.banner();
			String stripSha = banner != null ? banner.sha() : null;
			stripKey = stripSha != null ? "partner-strip/" + stripSha : null;
			stripFetch = stripSha != null ? link -> link.partnerArt(stripSha) : null;
			String sha = p.logo();
			logoSha = sha;
			logoKey = null;
			logoShownKey = null;
			logoSide = -1;
			logoFetch = sha != null ? link -> link.partnerArt(sha) : null;
			iconKey = null;
			iconFetch = null;
			iconFor = null;
			statsFor = null;
			statsAsked = false;
			storeFor = Long.MIN_VALUE;
			invalidate();
		}

		/** A hover target (its Play and ⋯ are hit first), so the row lights as the pointer crosses it. */
		@Override
		public boolean interactive() {
			return true;
		}

		/**
		 * Play takes no click when the server doesn't take this version, or a listing has no link. A server that didn't answer
		 * its status ping keeps Play ("Didn't answer" is only a hint): some networks don't answer pings yet take players.
		 */
		private void playState() {
			Partner p = partner;
			if (p.server() && !p.joinable()) {
				play.setDisabled(p.versions() == null ? "This server doesn't take Minecraft " + MenuHost.minecraftVersion()
					: "This server takes Minecraft " + p.versions());
			} else if (!p.server() && primaryUrl(p) == null) {
				play.setDisabled("This listing has no link yet");
			} else {
				play.setEnabled(true);
			}
		}

		/** Whether the stats column shows (a server's live answer, else a community's members): it narrows the text. */
		private boolean hasStats() {
			return partner.address() != null || (partner.membersOnline() >= 0 ? partner.membersOnline() : partner.members()) >= 0;
		}

		/** The text column's width in a row {@code rowW} wide, as paint lays it out. */
		private float textWidth(float rowW, float actionW) {
			float tx = Ds.S16 + LOGO + Ds.S16;
			float playX = rowW - Ds.S16 - Ds.H_SM - Ds.S8 - actionW;
			float statsRight = playX - Ds.S20;
			float textEnd = (hasStats() ? statsRight - STATS_W : statsRight) - Ds.S12;
			return Math.max(0, textEnd - tx);
		}

		/** The row's height: one line more for each extra line the summary wraps to. */
		float height(float rowW, float actionW) {
			wrapAbout(textWidth(rowW, actionW));
			return ROW_H + Math.max(0, aboutLines.size() - 1) * LINE_STEP;
		}

		/** The summary in lines no wider than {@code tw} units (up to three; the third is cut only past that). */
		private void wrapAbout(float tw) {
			if (tw == aboutFor) {
				return;
			}
			aboutFor = tw;
			aboutLines.clear();
			if (!hasAbout) {
				return;
			}
			Canvas c = measure();
			int maxPx = (int) Math.floor(tw * c.unitScale());
			if (c.width(about) <= maxPx) {
				aboutLines.add(about);
				return;
			}
			TextLine probe = DsType.line(DsType.BODY, "");
			List<String> rows = com.flintclient.client.ui.kit.TipPlace.wrapWords(about.text(), maxPx, text -> {
				probe.set(text);
				return c.width(probe);
			});
			for (int i = 0; i < rows.size() && i < ABOUT_MAX_LINES; i++) {
				String text = i == ABOUT_MAX_LINES - 1 ? String.join(" ", rows.subList(i, rows.size())) : rows.get(i);
				aboutLines.add(DsType.line(DsType.BODY, text));
			}
		}

		@Override
		protected void layout() {
			float bh = Ds.H_SM;
			// The ⋯ place is kept even when a listing has no links, so Play and the stats line up in every row.
			float right = x + w - Ds.S16;
			more.setBounds(right - bh, y + (h - bh) / 2, bh, bh);
			right -= bh + Ds.S8;
			play.setBounds(right - actionW, y + (h - bh) / 2, actionW, bh);
		}

		@Override
		protected void paint(Canvas c) {
			// Hover is a clear tint and a border step (as the launcher's Servers rows), not a 1% shift.
			int fill = DsTheme.mix(DsTheme.SURFACE_1, DsTheme.SURFACE_3, hover);
			DsPaint.surface(c, x, y, w, h, Ds.rCard(), fill, DsTheme.mix(DsTheme.LINE, DsTheme.LINE_STRONG, hover));
			// One square icon in every row, so the text starts at one x down the list (no banner: the launcher's Servers rows).
			float lx = x + Ds.S16;
			paintLogo(c, lx, y + (h - LOGO) / 2, fill);
			float tx = lx + LOGO + Ds.S16;
			// The stats column sits left of Play; the text ends a gap before it.
			float statsRight = play.x() - Ds.S20;
			boolean stats = refreshStats();
			// The text column as the row's height was worked out for (the same sum, so the wrap is reused, never redone per frame).
			float tw = textWidth(w, actionW);
			// The name, the summary's lines and the address · versions, centred as a block: a missing line leaves no hole.
			wrapAbout(tw);
			int lines = 1 + aboutLines.size() + (hasMeta ? 1 : 0);
			float ly = y + h / 2 - (lines - 1) * LINE_STEP / 2;
			DsPaint.text(c, name, tx, ly, tw, DsTheme.TEXT);
			for (int i = 0; i < aboutLines.size(); i++) {
				ly += LINE_STEP;
				DsPaint.text(c, aboutLines.get(i), tx, ly, tw, DsTheme.TEXT_2);
			}
			if (hasMeta) {
				ly += LINE_STEP;
				DsPaint.text(c, meta, tx, ly, tw, DsTheme.TEXT_3);
			}
			if (stats) {
				DsPaint.textRight(c, players, statsRight, hasPing ? y + h / 2 - 6 : y + h / 2, STATS_W, DsTheme.TEXT);
				float pingRight = statsRight;
				if (bars > 0) {
					paintBars(c, statsRight - 14, y + h / 2 + 7, bars);
					pingRight -= 14 + Ds.S8;
				}
				DsPaint.textRight(c, ping, pingRight, y + h / 2 + 7, STATS_W, DsTheme.TEXT_3);
			}
		}

		/** The listing's library (else featured) picture, when it has one that is loaded; null otherwise. */
		private MenuArt.@Nullable Entry picture() {
			if (stripKey == null || stripFetch == null) {
				return null;
			}
			MenuArt.Entry entry = MenuArt.art(stripKey, STRIP_W, STRIP_H, stripFetch);
			return entry.texture() != null && entry.width() > 0 && entry.height() > 0 ? entry : null;
		}

		/** Takes the live answer (or the Store's numbers) into the two stat lines; false when there's nothing to show. */
		private boolean refreshStats() {
			if (partner.address() != null) {
				ServerStatus.Status s = ServerStatus.get(partner.address());
				if (s != statsFor || !statsAsked) {
					statsFor = s;
					statsAsked = true;
					if (s == null) {
						players = DsType.line(DsType.LABEL, "Checking…");
						play.setKind(DsButton.Kind.PRIMARY);
						ping = DsType.line(DsType.CAPTION, "");
						hasPing = false;
						bars = 0;
					} else if (!s.online()) {
						players = DsType.line(DsType.LABEL, "Offline");
						// Join stays usable (some networks never answer a ping), but quiet: the row does not promise a working server.
						play.setKind(DsButton.Kind.SECONDARY);
						ping = DsType.line(DsType.CAPTION, "Didn't answer");
						hasPing = true;
						bars = 0;
					} else {
						play.setKind(DsButton.Kind.PRIMARY);
						long online = s.playersOnline() >= 0 ? s.playersOnline() : partner.stats() != null ? partner.stats().players() : -1;
						players = DsType.line(DsType.LABEL, online >= 0 ? String.format(Locale.ROOT, "%,d online", online) : "Online");
						ping = DsType.line(DsType.CAPTION, s.pingMs() >= 0 ? s.pingMs() + " ms" : "");
						hasPing = s.pingMs() >= 0;
						bars = s.pingMs() < 0 ? 0 : s.pingMs() < 60 ? 5 : s.pingMs() < 120 ? 4 : s.pingMs() < 200 ? 3 : s.pingMs() < 400 ? 2 : 1;
					}
				}
				return true;
			}
			long members = partner.membersOnline() >= 0 ? partner.membersOnline() : partner.members();
			if (members != storeFor) {
				storeFor = members;
				players = DsType.line(DsType.LABEL, members >= 0 ? String.format(Locale.ROOT, "%,d %s", members,
					partner.membersOnline() >= 0 ? "online" : "members") : "");
				ping = DsType.line(DsType.CAPTION, "");
				hasPing = false;
				bars = 0;
			}
			return members >= 0;
		}

		/** Five rising bars, as many filled as the ping deserves (the server list's signal, in the theme's ink). */
		private void paintBars(Canvas c, float bx, float cy, int filled) {
			float bw = 2;
			for (int i = 0; i < 5; i++) {
				float bar = 2 + i * 1.5F;
				float px = bx + i * (bw + 1);
				int ink = i < filled ? DsTheme.TEXT_2 : DsTheme.LINE_STRONG;
				c.fill(c.px(px), c.px(cy + 4 - bar), c.px(px + bw), c.px(cy + 4), ink);
			}
		}

		/**
		 * The server's own icon from its status answer (64x64, checked by {@link ServerStatus}), looked up in {@link MenuArt} every
		 * frame (an evicted one comes back); its key and fetch are made once per answer. Null when it sent none.
		 */
		private MenuArt.@Nullable Entry serverIcon() {
			String address = partner.address();
			if (address == null) {
				return null;
			}
			ServerStatus.Status s = ServerStatus.get(address);
			if (s != iconFor) {
				iconFor = s;
				byte[] bytes = s != null ? s.favicon() : null;
				iconKey = bytes == null ? null : "favicon/" + address.toLowerCase(Locale.ROOT) + "/" + java.util.Arrays.hashCode(bytes);
				iconFetch = bytes == null ? null : link -> bytes;
			}
			return iconKey == null || iconFetch == null ? null : MenuArt.png(iconKey, ServerStatus.FAVICON_SIDE, iconFetch);
		}

		/**
		 * The row's icon, in this order: the Store's logo, else the listing's library or featured picture (its middle square),
		 * else the server's own icon from its status answer. Null when none is loaded; {@link #iconPending} says whether one is
		 * still on its way (the place stays plain, no letter, so a logo never replaces a letter a moment later).
		 */
		private MenuArt.@Nullable Entry icon(int side) {
			iconPending = false;
			String sha = logoSha;
			MenuArt.ArtFetch fetch = logoFetch;
			if (sha != null && fetch != null && side > 0) {
				String key = logoKey;
				if (key == null || side != logoSide) {
					key = "partner-logo/" + sha + "/" + side;
					logoKey = key;
					logoSide = side;
				}
				MenuArt.Entry entry = MenuArt.icon(key, side, fetch);
				if (entry.texture() != null && entry.width() > 0) {
					logoShownKey = key;
					return entry;
				}
				if (!entry.failed()) {
					String shownKey = logoShownKey;
					if (shownKey != null) {
						MenuArt.Entry shown = MenuArt.icon(shownKey, side, fetch);
						if (shown.texture() != null && shown.width() > 0) {
							return shown;
						}
					}
					iconPending = true;
					return null;
				}
			}
			if (stripKey != null && stripFetch != null) {
				MenuArt.Entry entry = MenuArt.art(stripKey, STRIP_W, STRIP_H, stripFetch);
				if (entry.texture() != null && entry.width() > 0 && entry.height() > 0) {
					return entry;
				}
				if (!entry.failed()) {
					iconPending = true;
					return null;
				}
			}
			String address = partner.address();
			if (address != null) {
				MenuArt.Entry entry = serverIcon();
				if (entry != null && entry.texture() != null && entry.width() > 0) {
					return entry;
				}
				iconPending = ServerStatus.get(address) == null;
			}
			return null;
		}

		/** The icon (see {@link #icon(int)}) as its middle square, else a small quiet letter: the only fallback. */
		private void paintLogo(Canvas c, float lx, float ly, int fill) {
			int px = c.px(lx);
			int py = c.px(ly);
			int ps = c.px(lx + LOGO) - px;
			MenuArt.Entry entry = icon(ps);
			Texture texture = entry != null ? entry.texture() : null;
			if (entry != null && texture != null) {
				int side = Math.min(entry.width(), entry.height());
				int u = (entry.width() - side) / 2;
				int v = (entry.height() - side) / 2;
				c.textureRegion(texture, px, py, ps, ps, u, v, side, side, entry.width(), entry.height(), 0xFFFFFFFF);
				c.roundCorners(px, py, ps, ps, c.px(Ds.rTag()), fill);
				return;
			}
			if (iconPending) {
				// A picture on its way: a plain well (no letter that a logo would replace a moment later).
				DsPaint.surface(c, lx, ly, LOGO, LOGO, Ds.rTag(), DsTheme.SURFACE_3, DsTheme.LINE);
				return;
			}
			// No picture at all: a designed monogram, never a grey stand-in: the accent's soft tint over the row with its 1 px
			// accent line, the initial in ink at the row name's size and weight.
			DsPaint.surface(c, lx, ly, LOGO, LOGO, Ds.rTag(), DsTheme.mix(fill, DsTheme.ACCENT, DsTheme.light() ? 0.14F : 0.18F),
				DsTheme.ACCENT_LINE);
			DsPaint.textCentered(c, letter, lx + LOGO / 2, ly + LOGO / 2, LOGO, DsTheme.TEXT);
		}
	}

	/**
	 * The row's ⋯: Flint's pixel "more" (three square dots on whole pixels, crisp at every scale) in the text colour, on the
	 * control's ghost face (a fill only on hover), the same height as Play. Its links menu opens from it, right-aligned.
	 */
	static final class MoreButton extends DsIconButton {
		MoreButton(Runnable action) {
			super(DsIcon.DOTS, "More", action);
			size(DsButton.Size.SM);
			kind(DsButton.Kind.GHOST);
		}

		@Override
		protected void paint(Canvas c) {
			boolean on = enabled();
			float hv = on ? hover : 0;
			int fill = DsTheme.mix(DsTheme.alpha(DsTheme.HOVER, 0), DsTheme.HOVER, hv);
			if (on && press > 0) {
				fill = DsTheme.mix(fill, DsTheme.PRESS, press);
			}
			float r = Ds.rControl();
			DsPaint.surface(c, x, y, w, h, r, fill, 0);
			int ink = !on ? DsTheme.TEXT_4 : DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, Math.max(hv, focus));
			// Each dot 2 units square (whole pixels, at least 2), a dot apart: 10 units across, centred.
			int dot = Math.max(2, c.px(2));
			int span = 5 * dot;
			int x0 = c.px(x + w / 2) - span / 2;
			int y0 = c.px(y + h / 2) - dot / 2;
			for (int i = 0; i < 3; i++) {
				int dx = x0 + i * 2 * dot;
				c.fill(dx, y0, dx + dot, y0 + dot, ink);
			}
			DsPaint.focusRing(c, x, y, w, h, r, focus);
		}
	}

	/** Why there is nothing to show, in words: no Flint, an older Flint, still asking, the Store offline, none yet, no match. */
	private final class State extends Node {
		boolean noMatch;
		private String shownHead = "";
		private TextLine head = DsType.line(DsType.TITLE, "");
		private TextLine body = DsType.line(DsType.BODY, "");

		@Override
		protected void paint(Canvas c) {
			String[] words = DiscoverWords.state(noMatch, feeds.link() != null, feeds.partnersAbsent(), feeds.partnersKnown(),
				feeds.partnersKnown() && feeds.partners().problem() != null);
			String h1 = words[0];
			String h2 = words[1];
			if (!h1.equals(shownHead)) {
				shownHead = h1;
				head = DsType.line(DsType.TITLE, h1);
				body = DsType.line(DsType.BODY, h2);
			}
			if (noMatch) {
				// A search with no match: under the field, left-aligned, as the list's own words.
				DsPaint.text(c, head, x, y + Ds.S24, w, DsTheme.TEXT);
				DsPaint.text(c, body, x, y + Ds.S24 + 15, w, DsTheme.TEXT_2);
				return;
			}
			// Nothing listed (production today: the Store lists no partners yet): a composed empty state, centred in the page
			// about 40% down: Flint's own pixel partners mark at a whole multiple of its 16 px (nearest, no glow), the heading,
			// then the one line.
			Texture art = com.flintclient.client.render.NavIcons.get("nav_partners");
			int side = Math.max(32, c.px(48) / 16 * 16);
			float markH = art != null ? side / c.unitScale() : 0;
			float gap = art != null ? Ds.S16 : 0;
			float block = markH + gap + 15 + 18;
			float top = y + Math.max(0, (h - block) * 0.4F);
			if (art != null) {
				int px = c.px(x + w / 2) - side / 2;
				int py = c.px(top);
				c.texture(art, px, py, side, side, 16, 16, 0xFFFFFFFF);
				Texture accent = com.flintclient.client.render.NavIcons.get("nav_partners_accent");
				if (accent != null) {
					c.texture(accent, px, py, side, side, 16, 16, DsTheme.ACCENT);
				}
			}
			float ty = top + markH + gap + 8;
			DsPaint.textCentered(c, head, x + w / 2, ty, w, DsTheme.TEXT);
			DsPaint.textCentered(c, body, x + w / 2, ty + 18, w, DsTheme.TEXT_2);
		}
	}
}
