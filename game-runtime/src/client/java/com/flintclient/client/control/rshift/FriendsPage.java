package com.flintclient.client.control.rshift;

import com.flintclient.client.module.social.FriendsClient;
import com.flintclient.client.module.social.FriendsClient.Reach;
import com.flintclient.client.module.social.GroupsLink;
import com.flintclient.client.module.social.MenuFeeds;
import com.flintclient.client.module.social.MenuLink;
import com.flintclient.client.module.social.SocialLink;
import com.flintclient.client.module.social.SocialLink.Friend;
import com.flintclient.client.module.social.SocialLink.Friends;
import com.flintclient.client.module.social.SocialLink.Player;
import com.flintclient.client.module.social.SocialLink.Request;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.ScrollView;
import com.flintclient.client.ui.kit.Wrap;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsAvatar;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsChipFace;
import com.flintclient.client.ui.kit.ds.DsEmptyState;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsMotion;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsPopover;
import com.flintclient.client.ui.kit.ds.DsScreen;
import com.flintclient.client.ui.kit.ds.DsScroll;
import com.flintclient.client.ui.kit.ds.DsSkeleton;
import com.flintclient.client.ui.kit.ds.DsSound;
import com.flintclient.client.ui.kit.ds.DsStatus;
import com.flintclient.client.ui.kit.ds.DsTabs;
import com.flintclient.client.ui.kit.ds.DsTextField;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsToasts;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * The Friends page (1.0.9, direction A "Activity", pictures 30, 31, 33, 34): on the left one card with the player's face and
 * status (a compact picker), adding a friend by name, Friends / Requests, the list (pinned, online, offline with last seen)
 * and Friends settings at its foot; beside it the Social home (who is online now with Message and Gift, the requests waiting),
 * the Requests page, or the conversation with the friend picked ({@link FriendsChat}). When Friends can't be shown yet (no Flint,
 * Flint closed, another account, signed out, offline…) the page says why and what to do. Built from the 1.0.9 kit only: theme
 * tokens, Poppins, Tabler icons, kit motion; controls are silent, Flint's cues only where the sound map says.
 * A page {@link Node}: {@link FlintFriendsScreen} hosts it under the top bar; any full-screen Flint activity can host it too.
 */
final class FriendsPage extends Node {
	/** What the page asks of the screen around it. */
	interface Host {
		DsScreen screen();

		void openLink(String url);

		/** Joins {@code address} (an invite's world called {@code world}) through Minecraft's own connection screen. */
		void join(String world, String address);
	}

	private static final long SEARCH_DELAY_MILLIS = 350;
	/** A row in the list: the kit's row (72 px at 1080p since the 12-20 ramp: a label over a body line, A's padding). */
	private static final float ROW_H = Ds.ROW;
	/** A list row's step (a row and its gap, a section caption): the list's height is a whole number of them. */
	private static final float LIST_STEP = ROW_H + Ds.S4;

	/** Faces in lists: 40 px (audit C10's 32 px grown with the 12-20 ramp; a multiple of 8 px, so the skin stays sharp). */
	private static final float FACE = 20;
	/** The presence dot: one size everywhere (12 px), ringed 2 px in the surface under it (audit C10). */
	static final float DOT = 6;
	/** The Social home's and Requests' content: one centred column at most 960 px wide on every tab (audit C4, C8, C29). */
	private static final float MAIN_W = Ds.CONTENT_W;
	/** A row on the Social home and Requests: 56 px, a 32 px face (Servers' rows). */
	private static final float MAIN_ROW = Ds.ROW;

	final FriendsClient client;
	private final @Nullable SocialLink link = SocialLink.get();
	private final Host host;

	// ---------- the left card ----------
	private final MeRow me;
	private final DsTextField add;
	/**
	 * On a short page (under {@link #FOLD_ADD_BELOW} units) the add field folds into this button at the tab row's end, so the
	 * list keeps another row; a click opens the field in the tab row's place until it is left empty.
	 */
	private final com.flintclient.client.ui.kit.ds.DsIconButton addButton;
	private static final float FOLD_ADD_BELOW = 360;
	private boolean foldAdd;
	private boolean addOpen;
	private final DsTabs tabs;
	private final Stack list = new Stack(0);
	private final DsScroll listView;
	private final FootRow settingsRow;
	private final @Nullable FootRow minecraftRow;
	/**
	 * The same two links as the last rows of the list, used instead of the fixed foot when the column is short (854x480: the
	 * foot would leave room for under four rows), so the list gets the whole column and the links scroll with it.
	 */
	private final FootRow listSettingsRow;
	private final @Nullable FootRow listMinecraftRow;
	private final FootDivider listDivider = new FootDivider();
	private boolean compactFoot;
	/** Rows the list shows at least before the foot moves into it. */
	private static final int MIN_LIST_ROWS = 4;
	// ---------- beside it ----------
	private final Home home;
	private final RequestsPanel requests;
	private final FriendsChat chat;
	/** A group's chat (1.0.9 groups; never shown while the server has groups off). */
	private final GroupChatView groupView;
	private final StatePanel state;

	private boolean showRequests;
	private @Nullable String selectedGroup;
	private @Nullable String selected;
	private @Nullable String pendingStatus;
	private @Nullable Boolean pendingAllow;
	private @Nullable String pendingLastSeen;
	private @Nullable String pendingGifts;
	/** The linked Discord account and its rewards, from the Flint app (the settings' Linked accounts). */
	final MenuFeeds feeds = MenuFeeds.get();
	private boolean linking;
	private @Nullable FriendsSettings settingsSheet;
	private @Nullable DsPopover statusPopover;
	private int shownRevision = -1;
	private String shownList = "";
	private String query = "";
	private long queryChangedAt;
	private String searchedFor = "";
	private @Nullable List<Player> results;
	private boolean searching;
	private final int[] tabCounts = {-1, -1};
	private int syncedRevision = -1;
	private long syncedMinute = -1;
	private String syncedQuery = "";
	private boolean syncedTab;
	private boolean syncedSearching;
	private boolean syncedReady;
	private @Nullable List<Player> syncedResults;
	// ---------- layout ----------
	private float leftX;
	private float leftW;
	private float mainX;
	private float mainW;

	FriendsPage(FriendsClient client, Host host, @Nullable Runnable openMinecraftFriends) {
		this.client = client;
		this.host = host;
		me = add(new MeRow());
		add = add(new DsTextField("Add friend by Minecraft name", 16, null) {
			@Override
			protected void focusChanged(boolean focused) {
				super.focusChanged(focused);
				if (!focused && addOpen && text().isBlank()) {
					// Left empty: the folded field goes back into its button.
					addOpen = false;
					FriendsPage.this.invalidate();
				}
			}
		});
		add.name("Add a friend by Minecraft name");
		add.onChange(text -> {
			query = text.strip();
			queryChangedAt = Clock.millis();
			add.error(null);
		});
		add.onSubmit(text -> sendRequest(text.strip()));
		tabs = add(new DsTabs(new String[] {"Friends", "Requests"}, 0, i -> {
			showRequests = i == 1;
			home();
			shownList = "";
			// A tab opens at its top (its first section's caption), wherever the other tab was scrolled to.
			FriendsPage.this.listView.scrollToTop();
		}).style(DsTabs.Style.PILL));
		addButton = add(new com.flintclient.client.ui.kit.ds.DsIconButton(DsIcon.USER_PLUS, "Add a friend", () -> {
			addOpen = true;
			invalidate();
			if (screen() != null) {
				screen().focus(add);
			}
		}));
		listView = add(new DsScroll(list));
		// Half a row of fade while more is below (review r8 P2-1): a cut-off last row reads as continuing, not as a friend with no status.
		listView.fadeEdges(LIST_STEP / 2);
		settingsRow = add(new FootRow("Friends settings", this::openSettings));
		minecraftRow = openMinecraftFriends == null ? null : add(new FootRow("Minecraft friends", openMinecraftFriends));
		listSettingsRow = new FootRow("Friends settings", this::openSettings);
		listMinecraftRow = openMinecraftFriends == null ? null : new FootRow("Minecraft friends", openMinecraftFriends);
		for (FootRow row : new FootRow[] {minecraftRow, listMinecraftRow}) {
			if (row != null) {
				row.tooltip("Your friends list in Minecraft itself (from your Microsoft account)");
			}
		}
		home = add(new Home());
		requests = add(new RequestsPanel());
		chat = add(new FriendsChat(this));
		groupView = add(new GroupChatView(this));
		state = add(new StatePanel());
		client.watch(null);
		client.tick();
	}

	// ---------- each tick ----------

	/** Polls (with the open chat), takes answers, runs a search that waited long enough, and keeps the page current. */
	void step() {
		client.watch(selectedGroup != null ? selectedGroup : selected);
		client.tick();
		if (settingsSheet != null) {
			feeds.want(MenuFeeds.Feed.COMMUNITY, playing(), System.currentTimeMillis());
		}
		feeds.tick();
		if (settingsSheet != null) {
			settingsSheet.follow();
		}
		if (link != null && !query.equals(searchedFor) && Clock.millis() - queryChangedAt >= SEARCH_DELAY_MILLIS) {
			search(query);
		}
		// The rows are made again only when something they show can have changed (an answer, a minute, the search, the tab):
		// nothing is built per frame otherwise.
		long minute = System.currentTimeMillis() / 60_000;
		int revision = client.revision();
		if (revision != syncedRevision || minute != syncedMinute || !query.equals(syncedQuery) || showRequests != syncedTab
			|| searching != syncedSearching || results != syncedResults || (friends() != null) != syncedReady) {
			syncedReady = friends() != null;
			syncedRevision = revision;
			syncedMinute = minute;
			syncedQuery = query;
			syncedTab = showRequests;
			syncedSearching = searching;
			syncedResults = results;
			syncList();
			home.sync();
			requests.sync();
		}
		chat.step();
		groupView.step();
		home.invites.step();
	}

	@Nullable String playing() {
		return client.playing();
	}

	// ---------- actions ----------

	/** Runs an action through Flint; a failure says why in a toast (with the error cue). */
	<T> void run(FriendsClient.Work<T> work, Consumer<T> done) {
		client.run(work, done, code -> say(SocialParts.errorText(code), true));
	}

	/** A short note in a toast at the foot of the page: plain notices are silent, a failure plays the error cue. */
	void say(String text, boolean bad) {
		DsToasts.Toast toast = host.screen().toasts().show(bad ? DsIcon.ALERT_CIRCLE : DsIcon.CIRCLE_CHECK, text);
		if (bad) {
			toast.kind(DsToasts.Kind.ERROR).cue(DsSound.Cue.ERROR);
		}
	}

	DsScreen dsScreen() {
		return host.screen();
	}

	private void search(String text) {
		searchedFor = text;
		String who = playing();
		if (text.isEmpty() || who == null || link == null) {
			results = null;
			searching = false;
			return;
		}
		if (!text.matches("[A-Za-z0-9_]{1,16}")) {
			results = List.of();
			searching = false;
			return;
		}
		searching = true;
		client.run(() -> link.search(who, text), found -> {
			if (text.equals(searchedFor)) {
				results = found;
				searching = false;
			}
		}, code -> {
			searching = false;
			say(SocialParts.errorText(code), true);
		});
	}

	void sendRequest(String name) {
		String who = playing();
		if (link == null || who == null || name.isEmpty()) {
			return;
		}
		if (!name.matches("[A-Za-z0-9_]{1,16}")) {
			add.error("Minecraft names have up to 16 letters, numbers and underscores.");
			return;
		}
		add.error(null);
		run(() -> link.request(who, name), result -> {
			say("accepted".equals(result) ? "You and " + name + " are friends now" : "Friend request sent to " + name, false);
			add.setText("");
			query = "";
			searchedFor = "";
			results = null;
		});
	}

	void respond(Request request, boolean accept) {
		String who = playing();
		if (link != null && who != null) {
			run(() -> {
				link.respond(who, request, accept);
				return accept;
			}, accepted -> say(accepted ? "You and " + request.name() + " are friends now" : "Request from " + request.name() + " declined", false));
		}
	}

	void cancel(Request request) {
		String who = playing();
		if (link != null && who != null) {
			run(() -> {
				link.cancel(who, request);
				return true;
			}, done -> say("Request to " + request.name() + " cancelled", false));
		}
	}

	private void setStatus(String status) {
		String who = playing();
		if (link == null || who == null) {
			return;
		}
		pendingStatus = status;
		client.run(() -> link.settings(who, status, null), mine -> pendingStatus = null, code -> {
			pendingStatus = null;
			say(SocialParts.errorText(code), true);
		});
	}

	void setAllowRequests(boolean allow) {
		String who = playing();
		if (link == null || who == null) {
			return;
		}
		pendingAllow = allow;
		client.run(() -> link.settings(who, null, allow), mine -> pendingAllow = null, code -> {
			pendingAllow = null;
			say(SocialParts.errorText(code), true);
		});
	}

	/** Who sees when the player was last on ({@code SocialLink.LAST_SEEN}); only offered when the Friends service has it. */
	void setLastSeen(String value) {
		String who = playing();
		if (link == null || who == null) {
			return;
		}
		pendingLastSeen = value;
		client.run(() -> link.settings(who, null, null, value, null), mine -> pendingLastSeen = null, code -> {
			pendingLastSeen = null;
			say(SocialParts.errorText(code), true);
		});
	}

	/** Who may send the player gifts ({@code SocialLink.GIFTS}); only offered when the Friends service has it. */
	void setGifts(String value) {
		String who = playing();
		if (link == null || who == null) {
			return;
		}
		pendingGifts = value;
		client.run(() -> link.settings(who, null, null, null, value), mine -> pendingGifts = null, code -> {
			pendingGifts = null;
			say(SocialParts.errorText(code), true);
		});
	}

	boolean allowing() {
		if (pendingAllow != null) {
			return pendingAllow;
		}
		Friends f = friends();
		return f == null || f.me() == null || f.me().allowRequests();
	}

	/** The Friends service's value, or null when it doesn't have this setting (an older service: not offered). */
	@Nullable String lastSeenValue() {
		if (pendingLastSeen != null) {
			return pendingLastSeen;
		}
		Friends f = friends();
		return f == null || f.me() == null ? null : f.me().lastSeen();
	}

	@Nullable String giftsValue() {
		if (pendingGifts != null) {
			return pendingGifts;
		}
		Friends f = friends();
		return f == null || f.me() == null ? null : f.me().gifts();
	}

	boolean linking() {
		return linking;
	}

	/**
	 * Link: the Flint app starts linking Discord to this Minecraft account (its Store session), and this game opens Discord's own
	 * page in the browser (the game is in front); the settings then watch for the link to show.
	 */
	void linkDiscord() {
		String who = playing();
		if (who == null || linking) {
			return;
		}
		linking = true;
		feeds.run(l -> l.discordLink(who), start -> {
			linking = false;
			if (start.off() || start.url() == null) {
				say("Linking Discord isn't available right now.", true);
				return;
			}
			MenuHost.openTrusted(start.url());
			feeds.linking(System.currentTimeMillis());
			say("Finish linking in your browser. This page updates by itself.", false);
		}, why -> {
			linking = false;
			say("unreachable".equals(why) ? SocialParts.errorText("unreachable") : why, true);
		});
	}

	/** The Discord row, when the Flint Store has Discord linking for this account (an older app or Store: no row). */
	MenuLink.@Nullable Community community() {
		MenuLink.Community c = feeds.community(playing());
		return c != null && !"off".equals(c.state()) && (c.canLink() || c.linked()) ? c : null;
	}

	private void openSettings() {
		if (friends() == null) {
			return;
		}
		FriendsSettings sheet = new FriendsSettings(this);
		settingsSheet = sheet;
		sheet.onClose(() -> settingsSheet = null);
		host.screen().openSheet(sheet);
	}

	void open(String friend) {
		selectedGroup = null;
		groupView.show(null);
		selected = friend;
		chat.show(friend);
		invalidate();
	}

	/** Opens group {@code id}'s chat (a group row). */
	void openGroup(String id) {
		selected = null;
		chat.show(null);
		selectedGroup = id;
		groupView.show(id);
		invalidate();
	}

	/** Opens on the Requests tab (the menu key pressed while a friend request's toast is up: "Press Right Shift to answer"). */
	void openRequests() {
		showRequests = true;
		tabs.setSelected(1);
		home();
		shownList = "";
		listView.scrollToTop();
	}

	/** Back to the Social home (the chat's back arrow, or a friend removed). */
	void home() {
		selected = null;
		chat.show(null);
		selectedGroup = null;
		groupView.show(null);
		invalidate();
	}

	void closed(String friend) {
		if (friend.equals(selected)) {
			home();
		}
	}

	@Nullable SocialLink link() {
		return link;
	}

	@Nullable Friends friends() {
		return client.reach() == Reach.READY ? client.friends() : null;
	}

	void openLink(String url) {
		host.openLink(url);
	}

	void join(String world, String address) {
		host.join(world, address);
	}

	/** The Flint Store's cosmetics, set up as a gift for {@code friend} (Minecraft asks before the browser opens). */
	void sendGift(Friend friend) {
		openLink(com.flintclient.client.control.store.StoreEndpoint.DEFAULT_BASE + "/cosmetics/?for=gift&to=" + friend.uuid() + "&toName="
			+ java.net.URLEncoder.encode(friend.name(), java.nio.charset.StandardCharsets.UTF_8));
	}

	// ---------- presence words and colours ----------

	/** The presence dot's colour (tokens): online green, busy red, away amber, offline and invisible grey. */
	static int statusInk(String status) {
		return switch (status) {
			case "online" -> DsTheme.STATUS_ONLINE;
			case "busy" -> DsTheme.STATUS_BUSY;
			case "away" -> DsTheme.STATUS_AWAY;
			default -> DsTheme.TEXT_4 | 0xFF000000;
		};
	}

	/** A friend's line: "In game", "Busy · In game", "Away", "Online", "Last seen 2 h ago" (only what Friends knows). */
	static String presence(Friend f, long now) {
		if (!f.online()) {
			return f.lastSeen() > 0 ? "Last seen " + SocialParts.ago(f.lastSeen(), now) : "Offline";
		}
		String word = SocialParts.statusWord(f.status());
		if (f.inGame()) {
			return "online".equals(f.status()) ? "In game" : word + " · In game";
		}
		return word;
	}

	/** A face {@code size} units square with its presence dot (ringed in {@code ring}) at the bottom right. */
	static void face(Canvas c, @Nullable String uuid, boolean own, float x, float y, float size, @Nullable String status, int ring) {
		DsAvatar.paintFace(c, uuid, own, x, y, size);
		if (status == null) {
			return;
		}
		float d = DOT;
		float dx = x + size - d + 1;
		float dy = y + size - d + 1;
		DsPaint.surface(c, dx - 1, dy - 1, d + 2, d + 2, Ds.PILL, ring, 0);
		statusMark(c, dx, dy, status, ring);
	}

	/**
	 * A status's mark, {@link #DOT} across at ({@code dx}, {@code dy}), on {@code under}: the list's faces and the status picker
	 * draw the same one. Online is the theme accent, which some themes share with the busy red and the away amber: busy and away
	 * also carry a shape (busy a bar, away a crescent cut in the colour under it) so the three never read alike in any theme.
	 */
	static void statusMark(Canvas c, float dx, float dy, String status, int under) {
		float d = DOT;
		DsPaint.surface(c, dx, dy, d, d, Ds.PILL, statusInk(status), 0);
		if ("busy".equals(status)) {
			DsPaint.surface(c, dx + 1.5F, dy + d / 2 - 0.75F, d - 3, 1.5F, Ds.PILL, under, 0);
		} else if ("away".equals(status)) {
			DsPaint.surface(c, dx - 0.5F, dy - 0.5F, d * 0.6F, d * 0.6F, Ds.PILL, under, 0);
		}
	}

	/** The unread count, right-aligned at {@code right}: the kit's accent chip (a count that asks to be seen); its width. */
	static float unreadPill(Canvas c, TextLine label, int count, float right, float cy) {
		String text = count > 99 ? "99+" : String.valueOf(count);
		if (!text.equals(label.text())) {
			label.set(text);
		}
		float bh = DsChipFace.TAG_HEIGHT;
		float bw = Math.max(bh + Ds.S4, DsPaint.width(c, label) + Ds.S12);
		DsChipFace.ACCENT.paint(c, right - bw, cy - bh / 2, bw, bh, 0);
		DsPaint.textCentered(c, label, right - bw / 2, cy, 0, DsChipFace.ACCENT.ink(0));
		return bw;
	}

	/** Two lines centred on {@code cy}: a label over a quieter line (rows and cards). */
	static void twoLines(Canvas c, TextLine top, TextLine bottom, float x, float cy, float maxW, int topInk, int bottomInk) {
		float lt = DsType.lineHeight(top.face());
		float lb = DsType.lineHeight(bottom.face());
		float y0 = cy - (lt + lb) / 2;
		DsPaint.text(c, top, x, y0 + lt / 2, maxW, topInk);
		DsPaint.text(c, bottom, x, y0 + lt + lb / 2, maxW, bottomInk);
	}

	// ---------- the list ----------

	/** Makes the list's rows again when what it shows changed (a new answer, a tab, a search). */
	private void syncList() {
		Friends f = friends();
		String key = listKey(f);
		if (key.equals(shownList) && client.revision() == shownRevision) {
			return;
		}
		shownRevision = client.revision();
		if (key.equals(shownList)) {
			return;
		}
		shownList = key;
		list.clearChildren();
		if (f == null) {
			return;
		}
		if (!query.isEmpty()) {
			buildResults(f);
		} else if (showRequests) {
			buildRequests(f);
		} else {
			buildFriends(f);
		}
		if (compactFoot && query.isEmpty()) {
			list.add(listDivider);
			if (listMinecraftRow != null) {
				list.add(listMinecraftRow);
			}
			list.add(listSettingsRow);
		}
		listView.invalidate();
	}

	private String listKey(@Nullable Friends f) {
		if (f == null) {
			return "none";
		}
		StringBuilder key = new StringBuilder();
		if (!query.isEmpty()) {
			key.append("q:").append(query).append(searching).append(results == null ? "-" : results.toString());
			for (Request request : f.incoming()) {
				key.append(request.uuid());
			}
			return key.toString();
		}
		key.append(compactFoot ? "c" : "").append(showRequests ? "r:" : "f:");
		if (showRequests) {
			for (Request request : f.incoming()) {
				key.append(request.key()).append(request.name()).append(';');
			}
			key.append('|');
			for (Request request : f.outgoing()) {
				key.append(request.key()).append(request.name()).append(';');
			}
		} else {
			long minute = System.currentTimeMillis() / 60_000;
			key.append(minute);
			for (Friend friend : f.friends()) {
				key.append(friend.toString());
			}
			if (f.groups() != null) {
				key.append('|').append(f.groups().list());
			}
		}
		return key.toString();
	}

	/** Pinned, online (in game first), offline (most recently seen first). */
	static void sortFriends(List<Friend> all, List<Friend> pinned, List<Friend> online, List<Friend> away) {
		for (Friend friend : all) {
			(friend.pinned() ? pinned : friend.online() ? online : away).add(friend);
		}
		Comparator<Friend> byName = Comparator.comparing(friend -> friend.name().toLowerCase(Locale.ROOT));
		Comparator<Friend> byStatus = Comparator.comparingInt(friend -> SocialLink.FRIEND_STATUSES.indexOf(friend.status()));
		pinned.sort(byStatus.thenComparing(byName));
		online.sort(Comparator.comparing((Friend friend) -> !friend.inGame()).thenComparing(byStatus).thenComparing(byName));
		away.sort(Comparator.comparingLong((Friend friend) -> -friend.lastSeen()).thenComparing(byName));
	}

	private void buildFriends(Friends f) {
		if (f.friends().isEmpty()) {
			list.add(new NoteRow("No friends yet. Type a Minecraft name above to add one: they need to have opened Flint once."));
			groupSection(f);
			return;
		}
		List<Friend> pinned = new ArrayList<>();
		List<Friend> online = new ArrayList<>();
		List<Friend> away = new ArrayList<>();
		sortFriends(f.friends(), pinned, online, away);
		groupSection(f);
		// Two groups, each counting everyone in it, so "Online · 5" agrees with the home's "5 of 9 friends online" (audit C17):
		// pinned friends lead their group.
		section("Online", withPinned(pinned, online, true));
		section("Offline", withPinned(pinned, away, false));
	}

	/** {@code pinned} friends who are (or aren't) {@code online}, then {@code rest}. */
	static List<Friend> withPinned(List<Friend> pinned, List<Friend> rest, boolean online) {
		List<Friend> all = new ArrayList<>();
		for (Friend p : pinned) {
			if (p.online() == online) {
				all.add(p);
			}
		}
		all.addAll(rest);
		return all;
	}

	/** "Groups · n" and a row a group (newest activity first, as the app sorts them); nothing while groups are off or none. */
	private void groupSection(Friends f) {
		if (f.groups() == null || f.groups().list().isEmpty()) {
			return;
		}
		list.add(new SectionRow("Groups · " + f.groups().list().size()));
		String me = playing();
		for (GroupsLink.Group group : f.groups().list()) {
			list.add(new GroupRow(group, me, () -> selectedGroup, this::openGroup));
		}
	}

	private void section(String name, List<Friend> friends) {
		if (friends.isEmpty()) {
			return;
		}
		list.add(new SectionRow(name + " · " + friends.size()));
		long now = System.currentTimeMillis();
		for (Friend friend : friends) {
			list.add(new FriendRow(friend, now));
		}
	}

	private void buildRequests(Friends f) {
		list.add(new SectionRow("Received · " + f.incoming().size()));
		if (f.incoming().isEmpty()) {
			list.add(new NoteRow("No friend requests right now."));
		}
		long now = System.currentTimeMillis();
		for (Request request : f.incoming()) {
			list.add(new RequestRow(request, true, true, now));
		}
		if (!f.outgoing().isEmpty()) {
			list.add(new SectionRow("Sent · " + f.outgoing().size()));
			for (Request request : f.outgoing()) {
				list.add(new RequestRow(request, false, true, now));
			}
		}
	}

	private void buildResults(Friends f) {
		list.add(new SectionRow("Players on Flint"));
		if (!query.matches("[A-Za-z0-9_]{1,16}")) {
			list.add(new NoteRow("Minecraft names have up to 16 letters, numbers and underscores."));
			return;
		}
		if (results == null || searching && results.isEmpty()) {
			list.add(new SkeletonRow());
			list.add(new SkeletonRow());
			return;
		}
		if (results.isEmpty()) {
			list.add(new NoteRow("Nobody on Flint goes by \"" + query + "\". Press Enter to send them a request anyway: they need to have opened Flint once."));
			return;
		}
		for (Player player : results) {
			Request incoming = null;
			for (Request request : f.incoming()) {
				if (request.uuid().equals(player.uuid())) {
					incoming = request;
				}
			}
			list.add(new PlayerRow(player, incoming));
		}
	}

	// ---------- layout ----------

	@Override
	protected void layout() {
		// The old 150 to 208 units grown with the 12-20 ramp (x 1.32): names, the tabs and the add field keep their room.
		leftW = Math.max(198, Math.min(275, w * 0.27F));
		leftX = x;
		mainX = x + leftW + Ds.S24;
		mainW = Math.max(0, x + w - mainX);
		float pad = Ds.S16;
		float in = leftX + pad;
		float inW = leftW - 2 * pad;
		float yy = y + pad;
		me.setBounds(in, yy, inW, Ds.ROW);
		yy += Ds.ROW + Ds.S12;
		float ah = add.prefHeight(inW);
		float th = tabs.prefHeight(inW);
		foldAdd = h < FOLD_ADD_BELOW;
		if (!foldAdd) {
			addOpen = false;
			add.setBounds(in, yy, inW, ah);
			yy += ah + Ds.S12;
			tabs.setBounds(in, yy, inW, th);
			addButton.setBounds(in + inW, yy, 0, 0);
			yy += th + Ds.S8;
		} else {
			// One row: the tabs and the add button at its end, or the add field in their place while it is open.
			float rowH = Math.max(th, ah);
			float bs = Ds.H_MD;
			add.setBounds(in, yy + (rowH - ah) / 2, inW, ah);
			tabs.setBounds(in, yy + (rowH - th) / 2, inW - bs - Ds.S8, th);
			addButton.setBounds(in + inW - bs, yy + (rowH - bs) / 2, bs, bs);
			yy += rowH + Ds.S8;
		}
		// Every row of the column (the list's highlight, the foot rows' hover) spans exactly the column's content box (in, inW),
		// the same as the status row and the add field above (audit C14, C16).
		float foot = Ds.H_LG;
		float footH = foot * (minecraftRow != null ? 2 : 1);
		boolean compact = y + h - Ds.S8 - footH - Ds.S8 - yy < MIN_LIST_ROWS * LIST_STEP;
		if (compact != compactFoot) {
			compactFoot = compact;
			shownList = "";
			syncList();
		}
		float footY = compact ? y + h : y + h - Ds.S8 - foot;
		settingsRow.setBounds(in, footY, inW, foot);
		if (minecraftRow != null) {
			footY -= compact ? 0 : foot;
			minecraftRow.setBounds(in, footY, inW, foot);
		}
		if (compact) {
			footY = y + h - Ds.S8;
		}
		// The list takes all the room down to the foot: a row it can't show whole runs under the scroll view's edge fade (rows and
		// section captions differ in height, so snapping to one step left a sliced face over an empty band). The view is the scroll
		// bar's gutter wider than the column, so the rows keep the column's width (C15).
		float room = Math.max(0, footY - Ds.S8 - yy);
		listView.setBounds(in, yy, inW + ScrollView.GUTTER, room);
		home.setBounds(mainX, y, mainW, h);
		requests.setBounds(mainX, y, mainW, h);
		chat.setBounds(mainX, y, mainW, h);
		groupView.setBounds(mainX, y, mainW, h);
		state.setBounds(x, y, w, h);
		applyVisibility();
	}

	private void applyVisibility() {
		boolean ready = friends() != null;
		boolean searchMode = !query.isEmpty();
		state.setVisible(!ready);
		me.setVisible(ready);
		boolean fieldOpen = !foldAdd || addOpen || searchMode;
		add.setVisible(ready && fieldOpen);
		tabs.setVisible(ready && !searchMode && !(foldAdd && fieldOpen));
		addButton.setVisible(ready && foldAdd && !fieldOpen);
		listView.setVisible(ready);
		settingsRow.setVisible(ready && !compactFoot);
		if (minecraftRow != null) {
			minecraftRow.setVisible(ready && !compactFoot);
		}
		boolean chatting = ready && selected != null;
		boolean grouping = ready && !chatting && selectedGroup != null;
		chat.setVisible(chatting);
		groupView.setVisible(grouping);
		requests.setVisible(ready && !chatting && !grouping && showRequests);
		home.setVisible(ready && !chatting && !grouping && !showRequests);
	}

	// ---------- drawing ----------

	@Override
	protected void paint(Canvas c) {
		Friends f = friends();
		if (selected != null && f != null && f.friend(selected) == null) {
			home();
		}
		if (selectedGroup != null && f != null && (f.groups() == null || f.groups().group(selectedGroup) == null)) {
			// Left, removed, the group deleted, or groups turned off: its chat closes.
			home();
		}
		applyVisibility();
		if (f == null) {
			return;
		}
		if (tabCounts[0] != f.friends().size() || tabCounts[1] != f.incoming().size()) {
			tabCounts[0] = f.friends().size();
			tabCounts[1] = f.incoming().size();
			tabs.counts(new int[] {tabCounts[0], tabCounts[1]});
		}
		// The left card: the list's surface (one step above the page), hairline edge, card radius.
		DsPaint.elevation(c, leftX, y, leftW, h, Ds.rCard(), 1);
		DsPaint.surface(c, leftX, y, leftW, h, Ds.rCard(), DsTheme.SURFACE_1, DsTheme.LINE);
		if (!compactFoot) {
			float footTop = (minecraftRow != null ? minecraftRow.y() : settingsRow.y()) - Ds.S4;
			DsPaint.divider(c, leftX, footTop, leftW, DsTheme.LINE);
		}
	}

	// ---------- rows ----------

	/** Stacks its visible children, each as tall as it wants, {@code gap} apart. */
	static final class Stack extends Node {
		private final float gap;

		Stack(float gap) {
			this.gap = gap;
		}

		@Override
		public float prefHeight(float width) {
			float total = 0;
			int n = 0;
			for (int i = 0; i < childCount(); i++) {
				Node child = child(i);
				if (child.visible()) {
					total += child.prefHeight(width);
					n++;
				}
			}
			return total + Math.max(0, n - 1) * gap;
		}

		@Override
		protected void layout() {
			float at = y;
			for (int i = 0; i < childCount(); i++) {
				Node child = child(i);
				if (child.visible()) {
					float ch = child.prefHeight(w);
					child.setBounds(x, at, w, ch);
					at += ch + gap;
				}
			}
		}
	}

	/** "Online · 3": a quiet caption over a group of rows. */
	static final class SectionRow extends Node {
		private final TextLine label;

		SectionRow(String text) {
			label = new TextLine(DsType.CAPTION, text);
		}

		/** The caption's line with room above it (it opens a group) and a little below (it sits on its rows). */
		@Override
		public float prefHeight(float width) {
			return Ds.S16 + DsType.lineHeight(DsType.CAPTION) + Ds.S4;
		}

		@Override
		protected void paint(Canvas c) {
			DsPaint.text(c, label, x + Ds.S8, y + Ds.S16 + DsType.lineHeight(DsType.CAPTION) / 2, w - Ds.S16, DsTheme.TEXT_3);
		}
	}

	/** A short wrapped note in the list (nothing here, what to do). */
	static final class NoteRow extends Node {
		private final Wrap text;

		NoteRow(String text) {
			this.text = new Wrap(DsType.BODY, text);
		}

		@Override
		public float prefHeight(float width) {
			return text.height(measure(), width - Ds.S16) + Ds.S16;
		}

		@Override
		protected void paint(Canvas c) {
			text.paint(c, x + Ds.S8, y + Ds.S8, w - Ds.S16, DsTheme.TEXT_3);
		}
	}

	/** A loading row (the only allowed loop: the kit's skeleton). */
	private static final class SkeletonRow extends Node {
		@Override
		public float prefHeight(float width) {
			return ROW_H;
		}

		@Override
		protected void paint(Canvas c) {
			float cy = y + h / 2;
			DsSkeleton.paintBlock(c, x + Ds.S8, cy - FACE / 2, FACE, FACE, Ds.rTag());
			// The two bars sit where a row's name and presence lines go (twoLines), the old 4 and 3 grown with the text.
			float lt = DsType.lineHeight(DsType.LABEL);
			float lb = DsType.lineHeight(DsType.BODY);
			float nameCy = cy - (lt + lb) / 2 + lt / 2;
			float lineCy = cy - (lt + lb) / 2 + lt + lb / 2;
			float nameH = Ds.S12 - 1;
			float lineH = Ds.S8;
			float bx = x + Ds.S8 + FACE + Ds.S12;
			DsSkeleton.paintBlock(c, bx, nameCy - nameH / 2, Math.min(106, w * 0.5F), nameH, Ds.rTag());
			DsSkeleton.paintBlock(c, bx, lineCy - lineH / 2, Math.min(74, w * 0.35F), lineH, Ds.rTag());
		}
	}

	/** One friend: face with the presence dot, name, presence line, unread count; opens the chat. */
	private final class FriendRow extends Pressable {
		private final Friend friend;
		private final TextLine name;
		private final TextLine line;
		private final TextLine count = new TextLine(DsType.CAPTION, "");

		FriendRow(Friend friend, long now) {
			super(null);
			this.friend = friend;
			this.name = new TextLine(DsType.LABEL, friend.name());
			this.line = new TextLine(DsType.BODY, presence(friend, now));
			setAction(() -> open(friend.uuid()));
			name(friend.name() + ", " + line.text() + (friend.unread() > 0 ? ", " + friend.unread() + " unread" : "") + (friend.pinned() ? ", pinned" : ""));
		}

		@Override
		public float prefHeight(float width) {
			return ROW_H + Ds.S4;
		}

		@Override
		protected void paint(Canvas c) {
			boolean on = friend.uuid().equals(selected);
			float ry = y + Ds.S4 / 2;
			float rh = h - Ds.S4;
			int fill = on ? DsTheme.SELECTED : DsTheme.alpha(DsTheme.HOVER, hover);
			DsPaint.surface(c, x, ry, w, rh, Ds.rControl(), fill, 0);
			float fx = x + Ds.S8;
			float cy = ry + rh / 2;
			float before = c.opacity();
			if (!friend.online()) {
				c.setOpacity(before * 0.7F);
			}
			face(c, friend.uuid(), false, fx, cy - FACE / 2, FACE, friend.online() ? friend.status() : "offline", DsTheme.SURFACE_1);
			c.setOpacity(before);
			float tx = fx + FACE + Ds.S12;
			float right = x + w - Ds.S8;
			if (friend.unread() > 0) {
				right -= unreadPill(c, count, friend.unread(), right, cy) + Ds.S8;
			}
			twoLines(c, name, line, tx, cy, right - tx, DsTheme.TEXT, DsTheme.TEXT_2);
			DsPaint.focusRing(c, x, ry, w, rh, Ds.rControl(), focus);
		}
	}

	/**
	 * A request received (Accept, Decline) or sent (Cancel). Compact in the list: the person and when, no buttons (the actions
	 * live once, on the Requests page beside it: audit C28); full on the Requests page and the home (Accept is the primary).
	 */
	final class RequestRow extends Node {
		private final Request request;
		private final boolean compact;
		private final TextLine name;
		private final TextLine line;
		private final @Nullable Node yes;
		private final @Nullable Node no;

		RequestRow(Request request, boolean received, boolean compact, long now) {
			this.request = request;
			this.compact = compact;
			this.name = new TextLine(DsType.LABEL, request.name());
			String when = request.at() > 0 ? SocialParts.ago(request.at(), now) : "";
			String text;
			if (compact) {
				// The list's section says which way it went ("Received · 2", "Sent · 1"): the row says when, in the page's words otherwise.
				text = !when.isEmpty() ? SocialParts.capitalized(when) : received ? "Wants to be friends" : "Request sent";
			} else {
				text = (received ? "Wants to be friends" : "Request sent") + (when.isEmpty() ? "" : " · " + when);
			}
			this.line = new TextLine(DsType.BODY, text);
			if (compact) {
				yes = null;
				no = null;
			} else if (received) {
				yes = add(new DsButton("Accept", DsButton.Kind.PRIMARY, () -> respond(request, true)).size(DsButton.Size.SM));
				yes.name("Accept " + request.name());
				no = add(new DsButton("Decline", DsButton.Kind.GHOST, () -> respond(request, false)).size(DsButton.Size.SM));
				no.name("Decline " + request.name());
			} else {
				yes = add(new DsButton("Cancel", DsButton.Kind.GHOST, () -> cancel(request)).size(DsButton.Size.SM));
				yes.name("Cancel the request to " + request.name());
				no = null;
			}
		}

		@Override
		public float prefHeight(float width) {
			return compact ? LIST_STEP : MAIN_ROW;
		}

		@Override
		protected void layout() {
			if (yes == null) {
				return;
			}
			float right = x + w - Ds.S8;
			float bh = Ds.H_SM;
			if (no != null) {
				float nw = no.prefWidth();
				no.setBounds(right - nw, y + (h - bh) / 2, nw, bh);
				right -= nw + Ds.S8;
			}
			float yw = yes.prefWidth();
			yes.setBounds(right - yw, y + (h - bh) / 2, yw, bh);
		}

		@Override
		protected void paint(Canvas c) {
			float fx = x + Ds.S8;
			float cy = y + h / 2;
			DsAvatar.paintFace(c, request.uuid(), false, fx, cy - FACE / 2, FACE);
			float tx = fx + FACE + Ds.S12;
			float right = yes != null ? yes.x() - Ds.S8 : x + w - Ds.S8;
			twoLines(c, name, line, tx, cy, right - tx, DsTheme.TEXT, DsTheme.TEXT_2);
		}
	}

	/** A player found by name: Add, Accept (they asked), Message (a friend), or what they are to you. */
	private final class PlayerRow extends Node {
		private final Player player;
		private final TextLine name;
		private final TextLine line;
		private final @Nullable DsButton action;

		PlayerRow(Player player, @Nullable Request incoming) {
			this.player = player;
			this.name = new TextLine(DsType.LABEL, player.name());
			String relation = switch (player.relation()) {
				case "friend" -> "Your friend";
				case "outgoing" -> "Request sent";
				case "incoming" -> "Wants to be friends";
				case "self" -> "You";
				default -> player.accepts() ? "On Flint" : "Not taking requests";
			};
			this.line = new TextLine(DsType.BODY, relation);
			if ("none".equals(player.relation()) && player.accepts()) {
				action = add(new DsButton("Add", DsButton.Kind.SECONDARY, () -> sendRequest(player.name())).size(DsButton.Size.SM));
				action.name("Add " + player.name());
			} else if ("incoming".equals(player.relation()) && incoming != null) {
				action = add(new DsButton("Accept", DsButton.Kind.PRIMARY, () -> respond(incoming, true)).size(DsButton.Size.SM));
				action.name("Accept " + player.name());
			} else if ("friend".equals(player.relation())) {
				action = add(new DsButton("Message", DsButton.Kind.SECONDARY, () -> {
					add.setText("");
					query = "";
					searchedFor = "";
					results = null;
					open(player.uuid());
				}).size(DsButton.Size.SM));
			} else {
				action = null;
			}
		}

		@Override
		public float prefHeight(float width) {
			return ROW_H + Ds.S4;
		}

		@Override
		protected void layout() {
			if (action != null) {
				float bw = action.prefWidth();
				action.setBounds(x + w - Ds.S8 - bw, y + (h - Ds.H_SM) / 2, bw, Ds.H_SM);
			}
		}

		@Override
		protected void paint(Canvas c) {
			float fx = x + Ds.S8;
			float cy = y + h / 2;
			DsAvatar.paintFace(c, player.uuid(), false, fx, cy - FACE / 2, FACE);
			float tx = fx + FACE + Ds.S12;
			float right = action != null ? action.x() - Ds.S8 : x + w - Ds.S8;
			twoLines(c, name, line, tx, cy, right - tx, DsTheme.TEXT, DsTheme.TEXT_2);
		}
	}

	// ---------- the player's own row and status picker ----------

	private String myStatus() {
		if (pendingStatus != null) {
			return pendingStatus;
		}
		Friends f = friends();
		return f != null && f.me() != null ? f.me().status() : "online";
	}

	/** The player's face, name and status as one compact control; opens the status picker under it. */
	private final class MeRow extends Pressable {
		private final TextLine name = new TextLine(DsType.LABEL, "");
		private final TextLine status = new TextLine(DsType.BODY, "");

		MeRow() {
			super(null);
			setAction(this::pick);
			name("Your status");
		}

		private void pick() {
			// The width given is the menu's content: the popover adds its padding either side, so it spans exactly this row (C39).
			statusPopover = host.screen().popover(this, new StatusMenu(), Math.max(0, w - 2 * Ds.S4));
		}

		@Override
		public String narration() {
			return "Your status: " + SocialParts.statusWord(myStatus()) + ". Change";
		}

		@Override
		protected void paint(Canvas c) {
			Friends f = friends();
			DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.alpha(DsTheme.HOVER, hover), DsTheme.LINE);
			// The face fills the row less 5 units above and below (the old 20 in 28, grown with the two lines beside it).
			float size = Math.max(0, Math.round((h - Ds.S20) / 4) * 4); // whole 8 px steps: the skin stays sharp
			float fx = x + Ds.S8;
			float cy = y + h / 2;
			String st = myStatus();
			face(c, null, true, fx, cy - size / 2, size, "invisible".equals(st) ? "offline" : st, DsTheme.SURFACE_1);
			String who = f != null && f.me() != null ? f.me().name() : "";
			if (!who.equals(name.text())) {
				name.set(who);
			}
			String word = SocialParts.statusWord(st);
			if (!word.equals(status.text())) {
				status.set(word);
			}
			float tx = fx + size + Ds.S12;
			float right = x + w - Ds.S8 - Ds.ICON_16 - Ds.S8;
			twoLines(c, name, status, tx, cy, right - tx, DsTheme.TEXT, DsTheme.TEXT_2);
			DsIcons.drawCentered(c, DsIcon.CHEVRON_DOWN, x + w - Ds.S8 - Ds.ICON_16 / 2, cy, Ds.ICON_16, DsTheme.TEXT_3);
			DsPaint.focusRing(c, x, y, w, h, Ds.rControl(), focus);
		}
	}

	/** Online, Busy, Away, Invisible ("Friends see you as offline"); the current one ticked. Silent. */
	private final class StatusMenu extends Node {
		StatusMenu() {
			for (String s : SocialLink.MY_STATUSES) {
				add(new StatusItem(s));
			}
		}

		@Override
		public float prefHeight(float width) {
			float total = Ds.S8;
			for (int i = 0; i < childCount(); i++) {
				total += child(i).prefHeight(width);
			}
			return total;
		}

		@Override
		protected void layout() {
			float at = y + Ds.S4;
			for (int i = 0; i < childCount(); i++) {
				float ch = child(i).prefHeight(w);
				child(i).setBounds(x + Ds.S4, at, w - Ds.S8, ch);
				at += ch;
			}
		}
	}

	private final class StatusItem extends Pressable {
		private final String status;
		private final TextLine word;
		private final @Nullable TextLine note;

		StatusItem(String status) {
			super(null);
			this.status = status;
			this.word = new TextLine(DsType.LABEL, SocialParts.statusWord(status));
			this.note = "invisible".equals(status) ? new TextLine(DsType.BODY, "Friends see you as offline") : null;
			setAction(() -> {
				setStatus(status);
				DsPopover p = statusPopover;
				statusPopover = null;
				if (p != null) {
					p.close();
				}
			});
			name(word.text());
		}

		@Override
		public float prefHeight(float width) {
			return note != null ? Ds.ROW : Ds.H_MD + Ds.S4;
		}

		@Override
		public String narration() {
			return word.text() + (note != null ? ", " + note.text() : "") + (status.equals(myStatus()) ? ", selected" : "");
		}

		@Override
		protected void paint(Canvas c) {
			boolean on = status.equals(myStatus());
			DsPaint.surface(c, x, y, w, h, Ds.rControl(), on ? DsTheme.SELECTED : DsTheme.alpha(DsTheme.HOVER, hover), 0);
			float tx = x + Ds.S24;
			float right = x + w - Ds.S16 - Ds.ICON_16;
			float topCy = note != null ? y + h / 2 - DsType.lineHeight(DsType.BODY) / 2 : y + h / 2;
			// The list's own marks (busy bar, away crescent, invisible as offline), cut in the popover's surface (review r8 P2-7).
			statusMark(c, x + Ds.S12 - DOT / 2, topCy - DOT / 2, "invisible".equals(status) ? "offline" : status, DsTheme.solid(DsTheme.SURFACE_3));
			if (note != null) {
				twoLines(c, word, note, tx, y + h / 2, right - tx, DsTheme.TEXT, DsTheme.TEXT_3);
			} else {
				DsPaint.text(c, word, tx, topCy, right - tx, DsTheme.TEXT);
			}
			if (on) {
				DsIcons.drawCentered(c, DsIcon.CHECK, x + w - Ds.S12 - Ds.ICON_16 / 2, topCy, Ds.ICON_16, DsTheme.TEXT_2);
			}
			DsPaint.focusRing(c, x, y, w, h, Ds.rControl(), focus);
		}
	}

	/** A row at the left card's foot: Friends settings (opens the sheet), Minecraft friends (26.2 and later). */
	/** The hairline above the foot links when they end the list (the fixed foot's divider, inside the column). */
	private static final class FootDivider extends Node {
		@Override
		public float prefHeight(float width) {
			return Ds.S16;
		}

		@Override
		protected void paint(Canvas c) {
			DsPaint.divider(c, x, y + h / 2, w, DsTheme.LINE);
		}
	}

	private static final class FootRow extends Pressable {
		private final TextLine label;

		FootRow(String text, Runnable action) {
			super(action);
			this.label = new TextLine(DsType.LABEL, text);
			name(text);
		}

		@Override
		public float prefHeight(float width) {
			return Ds.H_LG;
		}

		@Override
		protected void paint(Canvas c) {
			DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.alpha(DsTheme.HOVER, hover), 0);
			float cy = y + h / 2;
			int ink = hover > 0.5F ? DsTheme.TEXT : DsTheme.TEXT_2;
			DsPaint.text(c, label, x + Ds.S8, cy, w - Ds.S16 - Ds.ICON_16 - Ds.S8, ink);
			DsIcons.drawCentered(c, DsIcon.CHEVRON_RIGHT, x + w - Ds.S8 - Ds.ICON_16 / 2, cy, Ds.ICON_16, DsTheme.TEXT_3);
			DsPaint.focusRing(c, x, y, w, h, Ds.rControl(), focus);
		}
	}

	// ---------- the Social home ----------

	/**
	 * The Social home: "Social · 3 of 9 friends online", the requests waiting first (Accept, Decline), then who is online now as
	 * list rows (face, name, presence, Message and Gift), in one centred column at most {@link #MAIN_W} wide (audit C3-C9). With
	 * no friends yet: a useful first-time state.
	 */
	private final class Home extends Node {
		private final TextLine title = new TextLine(DsType.HEADLINE, "Social");
		private final TextLine meta = new TextLine(DsType.BODY, "");
		private final TextLine requestsMeta = new TextLine(DsType.BODY, "");
		private final Stack column = new Stack(Ds.S8);
		private final DsScroll scroll;
		private final Stack requestRows = new Stack(0);
		private final CardFrame requestCard = new CardFrame(requestRows);
		private final Stack onlineRows = new Stack(0);
		private final CardFrame onlineCard = new CardFrame(onlineRows);
		private final Node requestsHead = new Head(new TextLine(DsType.TITLE, "Requests"), requestsMeta);
		private final Node requestsGap = new Spacer(Ds.S8);
		private final Node onlineHead = new Head(new TextLine(DsType.TITLE, "Online now"), null);
		private final NoteCard noneOnline = new NoteCard("No friends online right now",
			"They show up here the moment they open Flint or Minecraft.");
		private final DsEmptyState first;
		/** Invite rewards (hidden while invites are off or the app doesn't know them). */
		final InviteCard invites = new InviteCard(FriendsPage.this);
		private String shown = "";
		private float cx;
		private float cw;

		Home() {
			first = new DsEmptyState(null, "Add your first friend",
				"Add them by their Minecraft name. They need to have opened Flint once.")
				.action("Add a friend", () -> host.screen().focusFromKeyboard(add));
			scroll = add(new DsScroll(column));
			column.add(invites);
			column.add(requestsHead);
			column.add(requestCard);
			column.add(requestsGap);
			column.add(onlineHead);
			column.add(onlineCard);
			column.add(noneOnline);
			column.add(first);
		}

		void sync() {
			Friends f = friends();
			if (f == null) {
				return;
			}
			StringBuilder key = new StringBuilder().append(System.currentTimeMillis() / 60_000);
			for (Friend friend : f.friends()) {
				if (friend.online()) {
					key.append(friend.uuid()).append(friend.status()).append(friend.inGame()).append(friend.unread());
				}
			}
			key.append('|');
			for (Request r : f.incoming()) {
				key.append(r.key());
			}
			key.append('|').append(f.friends().size());
			if (key.toString().equals(shown)) {
				return;
			}
			shown = key.toString();
			List<Friend> pinned = new ArrayList<>();
			List<Friend> online = new ArrayList<>();
			List<Friend> away = new ArrayList<>();
			sortFriends(f.friends(), pinned, online, away);
			List<Friend> now = withPinned(pinned, online, true);
			onlineRows.clearChildren();
			for (Friend friend : now) {
				onlineRows.add(new OnlineRow(friend));
			}
			int total = f.friends().size();
			meta.set(total == 0 ? "" : now.size() + " of " + total + (total == 1 ? " friend online" : " friends online"));
			boolean none = total == 0;
			onlineHead.setVisible(!none);
			onlineCard.setVisible(!none && !now.isEmpty());
			noneOnline.setVisible(!none && now.isEmpty());
			noneOnline.faces(withPinned(pinned, away, false));
			requestRows.clearChildren();
			long t = System.currentTimeMillis();
			for (Request r : f.incoming()) {
				requestRows.add(new RequestRow(r, true, false, t));
			}
			requestsMeta.set(f.incoming().size() + " waiting");
			boolean anyRequests = !f.incoming().isEmpty();
			// Requests come first (they want an answer); the gap only between two sections.
			requestsHead.setVisible(anyRequests);
			requestCard.setVisible(anyRequests);
			requestsGap.setVisible(anyRequests && !none);
			first.setVisible(none);
			column.invalidate();
			scroll.invalidate();
		}

		@Override
		protected void layout() {
			cw = Math.max(0, Math.min(w - 2 * MAIN_PAD, MAIN_W));
			cx = x + (w - cw) / 2;
			float top = y + MAIN_PAD + DsType.lineHeight(DsType.HEADLINE) + Ds.S16;
			// The view is the scroll bar's gutter wider than the column (the rows keep its width) and ends 24 px above the card's
			// bottom, where its fade is.
			float viewH = Math.max(0, y + h - MAIN_BOTTOM - top);
			scroll.setBounds(cx, top, cw + ScrollView.GUTTER, viewH);
		}

		@Override
		protected void paint(Canvas c) {
			mainCard(c, x, y, w, h);
			float cy = y + MAIN_PAD + DsType.lineHeight(DsType.HEADLINE) / 2;
			DsPaint.text(c, title, cx, cy, cw, DsTheme.TEXT);
			float tw = DsPaint.width(c, title);
			if (!meta.text().isEmpty()) {
				DsPaint.text(c, meta, cx + tw + Ds.S12, cy + 1, cw - tw - Ds.S12, DsTheme.TEXT_2);
			}
		}
	}

	/** The main area's inner padding inside its card. */
	private static final float MAIN_PAD = Ds.S24;
	/** The room under the main area's scrolling column (24 px), where its fade ends. */
	private static final float MAIN_BOTTOM = Ds.S12;

	/**
	 * The main area's card (Social home, Requests), the same raised surface as the list's and the chat's: the page reads alike in
	 * every view, and headings never sit straight on the game or the title's picture (a light theme's dark text would vanish there).
	 */
	static void mainCard(Canvas c, float x, float y, float w, float h) {
		DsPaint.elevation(c, x, y, w, h, Ds.rCard(), 1);
		DsPaint.surface(c, x, y, w, h, Ds.rCard(), DsTheme.SURFACE_1, DsTheme.LINE);
	}

	/** Empty room in a column. */
	static final class Spacer extends Node {
		private final float size;

		Spacer(float size) {
			this.size = size;
		}

		@Override
		public float prefHeight(float width) {
			return size;
		}
	}

	/** A section title with an optional quiet count at the right ("2 waiting"). */
	static final class Head extends Node {
		private final TextLine title;
		private final @Nullable TextLine meta;

		Head(TextLine title, @Nullable TextLine meta) {
			this.title = title;
			this.meta = meta;
		}

		@Override
		public float prefHeight(float width) {
			return DsType.lineHeight(DsType.TITLE) + Ds.S4;
		}

		@Override
		protected void paint(Canvas c) {
			float cy = y + h / 2;
			DsPaint.text(c, title, x, cy, w, DsTheme.TEXT);
			if (meta != null) {
				DsPaint.textRight(c, meta, x + w, cy, w / 2, DsTheme.TEXT_2);
			}
		}
	}

	/** One card around a stack of rows (divided by hairlines inset as the rows' content is). */
	static final class CardFrame extends Node {
		private final Stack rows;

		CardFrame(Stack rows) {
			this.rows = add(rows);
		}

		@Override
		public float prefHeight(float width) {
			return rows.prefHeight(width);
		}

		@Override
		protected void layout() {
			rows.setBounds(x, y, w, h);
		}

		@Override
		protected void paint(Canvas c) {
			DsPaint.surface(c, x, y, w, h, Ds.rCard(), DsTheme.SURFACE_2, DsTheme.LINE);
			boolean first = true;
			for (int i = 0; i < rows.childCount(); i++) {
				Node row = rows.child(i);
				if (!row.visible()) {
					continue;
				}
				if (!first) {
					DsPaint.divider(c, x + Ds.S8, row.y(), w - Ds.S16, DsTheme.LINE);
				}
				first = false;
			}
		}
	}

	/** A plain card with the people it is about and a title over one line (nobody online, no requests). */
	private static final class NoteCard extends Node {
		/** The heads' size: the list rows' face. */
		private static final float HEAD = FACE;
		/** How far each next head steps right over the one before. */
		private static final float HEAD_STEP = HEAD * 0.62F;
		private final TextLine title;
		private final Wrap text;
		/** The people it is about, as their real skin heads (face + hat layer), up to 3; none: the player's own head. */
		private String[] faces = new String[0];

		NoteCard(String title, String text) {
			this.title = new TextLine(DsType.LABEL, title);
			this.text = new Wrap(DsType.BODY, text);
		}

		/** The heads' width (the player's own head when there are none). */
		private float headsWidth() {
			return faces.length == 0 ? HEAD : (faces.length - 1) * HEAD_STEP + HEAD;
		}

		/** The text column's width in a card {@code width} wide. */
		private float textWidth(float width) {
			return Math.max(Ds.S24, width - Ds.S16 - headsWidth() - Ds.S12 - Ds.S16);
		}

		/** The title over the wrapped text, in units. */
		private float block(Canvas c, float width) {
			return DsType.lineHeight(DsType.LABEL) + text.height(c, textWidth(width));
		}

		/** Sets the heads shown (changed only when who is listed changes). */
		void faces(List<Friend> friends) {
			int n = Math.min(3, friends.size());
			if (n == faces.length) {
				boolean same = true;
				for (int i = 0; i < n; i++) {
					same &= friends.get(i).uuid().equals(faces[i]);
				}
				if (same) {
					return;
				}
			}
			faces = new String[n];
			for (int i = 0; i < n; i++) {
				faces[i] = friends.get(i).uuid();
			}
			// The heads' width sets the text's: it can wrap differently.
			invalidate();
		}

		/** One line's card at least; taller when the text wraps, with 8 units above and below it. */
		@Override
		public float prefHeight(float width) {
			return Math.max(MAIN_ROW + Ds.S8, block(measure(), width) + 2 * Ds.S16);
		}

		@Override
		protected void paint(Canvas c) {
			DsPaint.surface(c, x, y, w, h, Ds.rCard(), DsTheme.SURFACE_2, DsTheme.LINE);
			float head = HEAD;
			float cy = y + h / 2;
			float hx = x + Ds.S16;
			if (faces.length == 0) {
				DsAvatar.paintFace(c, null, true, hx, cy - head / 2, head);
			} else {
				// Overlapping heads, each ringed in the card's surface so they read as separate people.
				for (int i = 0; i < faces.length; i++) {
					float fx = hx + i * HEAD_STEP;
					DsPaint.surface(c, fx - 1, cy - head / 2 - 1, head + 2, head + 2, Ds.rControl() + 1, DsTheme.SURFACE_2, 0);
					float before = c.opacity();
					c.setOpacity(before * 0.75F);
					DsAvatar.paintFace(c, faces[i], false, fx, cy - head / 2, head);
					c.setOpacity(before);
				}
			}
			float tx = hx + headsWidth() + Ds.S12;
			float tw = textWidth(w);
			float lt = DsType.lineHeight(DsType.LABEL);
			float top = cy - block(c, w) / 2;
			DsPaint.text(c, title, tx, top + lt / 2, tw, DsTheme.TEXT);
			text.paint(c, tx, top + lt, tw, DsTheme.TEXT_2);
		}
	}

	/** A friend online now, as a list row: face, name, presence, the unread count; Message (opens the chat) and Gift. */
	private final class OnlineRow extends Node {
		private final Friend friend;
		private final TextLine name;
		private final TextLine line;
		private final TextLine count = new TextLine(DsType.CAPTION, "");
		private final DsButton message;
		private final DsButton gift;

		OnlineRow(Friend friend) {
			this.friend = friend;
			this.name = new TextLine(DsType.LABEL, friend.name());
			this.line = new TextLine(DsType.BODY, presence(friend, System.currentTimeMillis()));
			// Message and Gift: the same flat button (audit C9).
			message = add(new DsButton("Message", DsButton.Kind.SECONDARY, () -> open(friend.uuid())).size(DsButton.Size.SM));
			message.name("Message " + friend.name());
			gift = add(new DsButton("Gift", DsButton.Kind.SECONDARY, () -> sendGift(friend)).size(DsButton.Size.SM));
			gift.name("Send " + friend.name() + " a gift");
			gift.tooltip("Opens the Flint Store with a gift for " + friend.name());
		}

		@Override
		public float prefHeight(float width) {
			return MAIN_ROW;
		}

		@Override
		protected void layout() {
			float by = y + (h - Ds.H_SM) / 2;
			float right = x + w - Ds.S8;
			float gw = gift.prefWidth();
			gift.setBounds(right - gw, by, gw, Ds.H_SM);
			float mw = message.prefWidth();
			message.setBounds(gift.x() - Ds.S8 - mw, by, mw, Ds.H_SM);
		}

		@Override
		protected void paint(Canvas c) {
			float fx = x + Ds.S8;
			float cy = y + h / 2;
			face(c, friend.uuid(), false, fx, cy - FACE / 2, FACE, friend.status(), DsTheme.SURFACE_2);
			float tx = fx + FACE + Ds.S12;
			float right = message.x() - Ds.S8;
			if (friend.unread() > 0) {
				right -= unreadPill(c, count, friend.unread(), right, cy) + Ds.S8;
			}
			twoLines(c, name, line, tx, cy, right - tx, DsTheme.TEXT, DsTheme.TEXT_2);
		}
	}

	// ---------- the Requests page ----------

	/**
	 * Requests: received (Accept, Decline) and sent (Cancel), in the home's centred column. Who may send requests is one switch,
	 * in Friends settings (audit C31): the header links there instead of repeating it.
	 */
	private final class RequestsPanel extends Node {
		private final TextLine title = new TextLine(DsType.HEADLINE, "Requests");
		private final TextLine meta = new TextLine(DsType.BODY, "");
		private final Stack column = new Stack(Ds.S8);
		private final DsScroll scroll;
		private final Stack received = new Stack(0);
		private final Stack sent = new Stack(0);
		private final Node receivedNone = new NoteCard("No requests waiting", "When someone asks to be your friend, it shows here.");
		private final Node sentGap = new Spacer(Ds.S8);
		private final Node sentHead = new Head(new TextLine(DsType.TITLE, "Sent"), null);
		private final CardFrame sentCard = new CardFrame(sent);
		private final CardFrame receivedCard = new CardFrame(received);
		private final DsButton settings;
		private String shown = "";
		private float cx;
		private float cw;

		RequestsPanel() {
			scroll = add(new DsScroll(column));
			column.add(new Head(new TextLine(DsType.TITLE, "Received"), null));
			column.add(receivedCard);
			column.add(receivedNone);
			column.add(sentGap);
			column.add(sentHead);
			column.add(sentCard);
			settings = add(new DsButton("Request settings", DsButton.Kind.GHOST, FriendsPage.this::openSettings).size(DsButton.Size.SM));
			settings.name("Friends settings: who can send you requests");
		}

		void sync() {
			Friends f = friends();
			if (f == null) {
				return;
			}
			StringBuilder key = new StringBuilder().append(System.currentTimeMillis() / 60_000).append('|');
			for (Request r : f.incoming()) {
				key.append(r.key());
			}
			key.append('|');
			for (Request r : f.outgoing()) {
				key.append(r.key());
			}
			if (key.toString().equals(shown)) {
				return;
			}
			shown = key.toString();
			long now = System.currentTimeMillis();
			received.clearChildren();
			for (Request r : f.incoming()) {
				received.add(new RequestRow(r, true, false, now));
			}
			sent.clearChildren();
			for (Request r : f.outgoing()) {
				sent.add(new RequestRow(r, false, false, now));
			}
			meta.set(f.incoming().size() + " received · " + f.outgoing().size() + " sent");
			receivedCard.setVisible(!f.incoming().isEmpty());
			receivedNone.setVisible(f.incoming().isEmpty());
			sentGap.setVisible(!f.outgoing().isEmpty());
			sentHead.setVisible(!f.outgoing().isEmpty());
			sentCard.setVisible(!f.outgoing().isEmpty());
			column.invalidate();
			scroll.invalidate();
		}

		@Override
		protected void layout() {
			cw = Math.max(0, Math.min(w - 2 * MAIN_PAD, MAIN_W));
			cx = x + (w - cw) / 2;
			float cy = y + MAIN_PAD + DsType.lineHeight(DsType.HEADLINE) / 2;
			float sw = settings.prefWidth();
			// Its right edge on the rows' buttons' (they sit S8 in from the card's edge), so the words line up with Decline's.
			settings.setBounds(cx + cw - Ds.S8 - sw, cy - Ds.H_SM / 2, sw, Ds.H_SM);
			float top = y + MAIN_PAD + DsType.lineHeight(DsType.HEADLINE) + Ds.S16;
			float viewH = Math.max(0, y + h - MAIN_BOTTOM - top);
			scroll.setBounds(cx, top, cw + ScrollView.GUTTER, viewH);
		}

		@Override
		protected void paint(Canvas c) {
			mainCard(c, x, y, w, h);
			float cy = y + MAIN_PAD + DsType.lineHeight(DsType.HEADLINE) / 2;
			float room = settings.x() - Ds.S8 - cx;
			DsPaint.text(c, title, cx, cy, room, DsTheme.TEXT);
			float tw = DsPaint.width(c, title);
			DsPaint.text(c, meta, cx + tw + Ds.S12, cy + 1, room - tw - Ds.S12, DsTheme.TEXT_2);
		}
	}

	// ---------- why there is nothing to show ----------

	/** The whole page when Friends can't be shown: what happened and what to do, with Try again where it helps. */
	private final class StatePanel extends Node {
		private @Nullable Reach shownReach;
		private @Nullable String shownError;
		private @Nullable DsEmptyState empty;
		private @Nullable DsStatus retrying;
		private boolean waiting;

		private void retry() {
			String who = playing();
			if (client.reach() == Reach.ERROR && link != null && who != null) {
				client.run(() -> {
					link.connect(who);
					return true;
				}, done -> {
				}, code -> say(SocialParts.errorText(code), true));
			}
			client.refreshSoon();
		}

		private void describe(Reach reach) {
			String[] words = switch (reach) {
				case NO_APP -> new String[] {"Friends need the Flint app",
					"Start Minecraft from the Flint app to see friends, requests and chats."};
				case UNREACHABLE -> new String[] {"Friends need the Flint app",
					"The Flint app closed while you were playing. Open it again and this page reconnects by itself."};
				case OLD_APP -> new String[] {"Update Flint to use Friends here",
					"This copy of the Flint app doesn't offer Friends in game yet. Update Flint, then start Minecraft from it again."};
				case ACCOUNT -> new String[] {"Flint is using another account",
					"Friends here shows the account the Flint app uses, and this game plays as another one. Switch accounts so both match."};
				case SIGNED_OUT -> new String[] {"Sign in to add friends", client.testIdentity()
					? "The test identity has no Minecraft account. Sign in with Microsoft in the Flint app to use Friends."
					: "Sign in with Microsoft in the Flint app to add friends, see when they're online and chat with them."};
				case NOT_CONFIGURED -> new String[] {"Friends isn't in this build",
					"This copy of Flint was built without Flint's online services, so Friends isn't available in it."};
				case UNAVAILABLE -> new String[] {"Friends isn't available right now",
					"Flint can't reach its Friends service at the moment. This page reconnects by itself."};
				case ERROR -> new String[] {"Friends didn't load", SocialParts.errorText(client.error())};
				default -> new String[] {"Connecting to Friends…", "Your friends, requests and chats come from the Flint app."};
			};
			waiting = reach == Reach.LOADING || reach == Reach.CONNECTING;
			// Text only: no decorative icon (owner rule, 2:40 PM).
			if (empty != null) {
				remove(empty);
			}
			if (retrying != null) {
				remove(retrying);
				retrying = null;
			}
			DsEmptyState next = new DsEmptyState(null, words[0], words[1]);
			if (reach == Reach.ERROR || reach == Reach.UNREACHABLE || reach == Reach.NO_APP) {
				// A quiet retry (picture 79): the state is news, not a call to action.
				next.secondary("Try again", this::retry);
			}
			empty = add(next);
			if (reach == Reach.UNAVAILABLE) {
				// It reconnects by itself: say so instead of a button (picture 79).
				retrying = add(new DsStatus("Offline · Retrying", DsStatus.Tone.WAIT));
			}
			invalidate();
		}

		/** The card: at most 464 px wide, 32 px in from its edges, the real Flint mark (32 px) over the title (audit C44). */
		private static final float CARD_W = 232;
		private static final float CARD_PAD = Ds.S24;
		private static final float MARK = 16;
		private float cardY;
		private float cardH;

		@Override
		protected void layout() {
			if (empty != null) {
				float cw = Math.min(w - Ds.S24, CARD_W);
				// DsEmptyState pads its content by S32 above and below: laid out S16 taller than its content each side instead.
				float content = empty.prefHeight(cw) - 2 * Ds.S32;
				float eh = content + 2 * Ds.S16;
				float after = retrying != null ? Ds.S8 + retrying.prefHeight(retrying.prefWidth()) : 0;
				cardH = CARD_PAD + MARK + Ds.S12 + content + after + CARD_PAD;
				cardY = y + Math.max(0, (h - cardH) / 2);
				empty.setBounds(x + (w - cw) / 2, cardY + CARD_PAD + MARK + Ds.S12 - Ds.S16, cw, eh);
				if (retrying != null) {
					float sw = retrying.prefWidth();
					float sh = retrying.prefHeight(sw);
					retrying.setBounds(x + (w - sw) / 2, cardY + cardH - CARD_PAD - sh, sw, sh);
				}
			}
		}

		@Override
		protected void paint(Canvas c) {
			Reach reach = client.reach();
			if (reach != shownReach || reach == Reach.ERROR && !java.util.Objects.equals(shownError, client.error())) {
				shownReach = reach;
				shownError = client.error();
				describe(reach);
			}
			// The state sits on a card of its own (picture 79), never straight on the game or the title's picture behind.
			if (empty != null && empty.width() > 0) {
				float cw = empty.width();
				float cx = x + (w - cw) / 2;
				DsPaint.elevation(c, cx, cardY, cw, cardH, Ds.rCard(), 1);
				DsPaint.surface(c, cx, cardY, cw, cardH, Ds.rCard(), DsTheme.SURFACE_1, DsTheme.LINE);
				int markH = c.px(cardY + CARD_PAD + MARK) - c.px(cardY + CARD_PAD);
				c.mark(c.px(x + w / 2) - com.flintclient.client.render.MaskAtlas.markWidth(markH) / 2, c.px(cardY + CARD_PAD), markH, 1.0F);
			}
		}
	}
}
