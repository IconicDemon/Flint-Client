package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.d;

import com.flintclient.client.control.feature.CapeChoices;
import com.flintclient.client.control.feature.CapeFrames;
import com.flintclient.client.control.feature.CapeMods;
import com.flintclient.client.control.feature.CapePng;
import com.flintclient.client.control.feature.CosmeticKinds;
import com.flintclient.client.control.feature.CosmeticKinds.Category;
import com.flintclient.client.control.feature.CosmeticPreview;
import com.flintclient.client.control.feature.FlintPlayers;
import com.flintclient.client.control.feature.Outfits;
import com.flintclient.client.control.feature.Outfits.Outfit;
import com.flintclient.client.control.feature.StoreCapes;
import com.flintclient.client.control.store.CapeAnimation;
import com.flintclient.client.control.rshift.MenuStyle.Label;
import com.flintclient.client.control.rshift.MenuStyle.Type;
import com.flintclient.client.control.rshift.SocialParts.Button;
import com.flintclient.client.control.rshift.SocialParts.Lines;
import com.flintclient.client.control.rshift.WardrobeModel.Filter;
import com.flintclient.client.control.rshift.WardrobeModel.Sort;
import com.flintclient.client.control.store.StoreEndpoint;
import com.flintclient.client.cosmetics.PetPreview;
import com.flintclient.client.module.social.FriendsClient;
import com.flintclient.client.module.social.SocialLink;
import com.flintclient.client.module.social.SocialLink.Cosmetics;
import com.flintclient.client.module.social.SocialLink.Item;
import com.flintclient.client.module.social.SocialLink.Skin;
import com.flintclient.client.module.social.SocialLink.Creator;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Palette;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.ScrollView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import org.jspecify.annotations.Nullable;

/**
 * The wardrobe: Flint's in-game Cosmetics window on 26.3 and newer ({@link FlintCosmeticsScreen} shows it there; the older lines
 * keep the window they had). Three columns in the Right Shift menu's look, calm and in Flint's black, greys and white, the
 * orange only for what is selected and the one main action:
 *
 * <ul>
 * <li><b>Categories</b> on the left: the Flint Store's eight kinds (Capes, Wings, Hats, Auras, Pets, Shields, Gloves, Emotes),
 * each listing only what the account doesn't own yet (the Store's locked items, with how many); under a rule, <i>Owned
 * cosmetics</i> with how many the account owns and a green dot while one is worn (its view, where the window opens when the
 * account owns anything: the kinds as a row of chips over the cards, each with its owned count; Equip and the emote wheel
 * live there); under another, Outfits, Skin Changer and Badges; then the Flint Store. Nothing is listed twice.</li>
 * <li><b>The items</b> in the middle: a grid of cards (the picture, or the 3D renderer's mini-render where one draws it
 * ({@link CosmeticPreview}); the Store's others dimmed with a small lock and their price: the money in the player's locale and
 * the Merit, "$5.94 · 1615 Merit"), with a search and compact sort and filter menus.
 * Emotes have their wheel of 8 above them.</li>
 * <li><b>Your loadout</b> on the right: the player in 3D wearing the selection (drag to turn it), with Equip or Unequip. Its
 * cape is the Store capes' own texture ({@link StoreCapes#preview}): an animated one, owned or locked, plays exactly as it
 * does on you in the world.</li>
 * </ul>
 *
 * <p>A click selects (the preview shows it on you); Equip, a second click or Enter wears it. Wearing is the old window's: shown
 * at once (the cape on you in the same tick: the very texture the preview showed, an animated one already playing), asked of
 * the Store in the background, the latest pick wins, a refusal puts back
 * what the Store last said. The emote wheel works the same way ({@code emotes} on the game link). Everything opens at once:
 * the list, pictures and animations are the session's ({@link CosmeticShelf}). Fits any window: the sidebar becomes icons,
 * the panels narrow, and the lists scroll.
 *
 * <p>Drawing allocates nothing frame to frame: the cards, counts, words and the preview's outfit are made again only when what
 * they show changes, and no control is hidden and shown again within a frame (which would lay the page out every frame).
 *
 * <p>Skin Changer: a skin is added by a Minecraft username or a skin picture's address and only appears in the grid; it goes
 * on the account when the player selects it, chooses Classic or Slim and presses Apply (the Flint app's skin list and
 * Minecraft's skin upload, through the game link: {@code skinsList}, {@code skinAdd}, {@code skinApply}).
 */
final class WardrobePage extends Node {
	private static final float PAD = 32;
	private static final float HEAD = 56;
	private static final float GAP = 16;
	private static final float SIDE_W = 232;
	private static final float SIDE_ICONS = 60;
	private static final float LOAD_W = 344;
	private static final float ROW_H = 40;
	/** The Owned view's kind chips: their height, and the gap between them. */
	private static final float CHIP_H = 30;
	private static final float CHIP_GAP = 6;
	/** The sidebar's "Owned cosmetics" icon (Font Awesome's circle-check). */
	private static final int OWNED = 0xF058;
	private static final float CARD_GAP = 12;
	private static final float CARD_PAD = 8;
	/** A card's width in window pixels to aim for: compact, five or six to a row at 1080p at Large; {@link #cardPx} at the menu's size. */
	private static final int CARD_PX = 136;
	/** A click again on the selected card within this long wears it. */
	private static final long DOUBLE_MILLIS = 450;
	/** The preview turns once in this long while nobody drags it. */
	private static final float TURN_MILLIS = 18_000;

	/**
	 * The sidebar's Store kinds, in its order: each lists everything the Store has of it (owned and locked, so players browse
	 * without the Store). Under a rule, "Owned cosmetics" (the same kinds, only what the account owns, as chips), then under
	 * another the game's own pages ({@link #PAGES}).
	 */
	private static final List<Category> KINDS = WardrobeModel.KINDS;
	private static final List<Category> PAGES = List.of(Category.OUTFITS, Category.SKINS, Category.BADGES);

	/** Each category's icon (Font Awesome's solid set, the menu's one glyph font). */
	static int icon(Category c) {
		return switch (c) {
			case CAPES -> 0xF024;
			case WINGS -> 0xF56B;
			case HEADWEAR -> 0xF8C0;
			case AURAS -> 0xE2CA;
			case PETS -> 0xF1B0;
			case SHIELDS -> 0xF3ED;
			case GLOVES -> 0xF256;
			case EMOTES -> 0xF118;
			case BODYWEAR -> 0xF553;
			case MORE -> 0xF141;
			case OUTFITS -> 0xF5FD;
			case SKINS -> 0xF4FF;
			case BADGES -> 0xF559;
		};
	}

	private static final int LOCK = 0xF023;
	private static final int CHECK = 0xF00C;
	private static final int SORT = 0xF160;
	private static final int FILTER = 0xF0B0;

	static void glyph(Canvas c, int codepoint, float cx, float cy, float size, int argb) {
		int px = Math.max(1, c.px(size));
		c.glyph(codepoint, c.px(cx) - px / 2, c.px(cy) - px / 2, px, argb);
	}

	/** Skin work (Mojang lookups, the upload) runs here, never on the Friends worker, so a slow lookup holds nothing else up. */
	private static final ExecutorService SKIN_WORKER = Executors.newSingleThreadExecutor(task -> {
		Thread thread = new Thread(task, "Flint skin changer");
		thread.setDaemon(true);
		return thread;
	});

	/** The skin the player applied this session (until Minecraft's own lookup catches up): the preview wears it as theirs. */
	private static @Nullable Texture appliedSkin;
	private static boolean appliedSlim;
	/** The account {@link #appliedSkin} was applied to: after an account switch it is that account's, not the new one's. */
	private static @Nullable String appliedFor;
	/** Skins' textures this session, by id (at most {@link #MAX_SKIN_TEXTURES}). */
	private static final Map<String, Texture> SKIN_TEXTURES = new LinkedHashMap<>(16, 0.75F, true);
	private static final int MAX_SKIN_TEXTURES = 24;
	/** Capes' whole textures for the preview player, by SHA-256. */
	private static final Map<String, Texture> CAPE_TEXTURES = new LinkedHashMap<>(16, 0.75F, true);
	private static final int MAX_CAPE_TEXTURES = 12;
	private static final Map<FlintPlayers.Tag, Texture> BADGE_TEXTURES = new HashMap<>();
	/** The Store capes' preview failed once: the preview's capes are its own still textures for the session. */
	private static boolean storeCapesFailed;
	/** The category last open, and in which group (the window opens on it again this session). */
	private static Category lastCategory = Category.CAPES;
	private static boolean lastOwned;
	/** The kind the Owned view showed last (it opens on it again). */
	private static Category lastOwnedKind = Category.CAPES;

	private final FlintCosmeticsScreen screen;
	private final Consumer<String> openLink;
	final FriendsClient client = FriendsClient.get(FlintFriendsScreen::playing);
	private final @Nullable SocialLink link = SocialLink.get();
	private final CosmeticShelf shelf = CosmeticShelf.get();
	private final List<String> capeMods = CapeMods.inThisGame();
	private boolean noticeShown;

	// ---------- what is shown ----------

	private @Nullable Cosmetics shown;
	private @Nullable String problem;
	private boolean loading;
	private boolean asked;
	private long launcherSeen = CapeChoices.launcherChanges();
	/** Slot → the last pick ("" for none) the Store hasn't taken yet: shown as worn. */
	private final Map<String, String> wearing = new HashMap<>();
	/** Slot → the pick sent and not answered yet. */
	private final Map<String, String> sending = new HashMap<>();
	private long capeSerial;
	private @Nullable String capePick;

	private Category category = KINDS.contains(lastCategory) || PAGES.contains(lastCategory) ? lastCategory : Category.CAPES;
	/** The open category is the Owned group's (only what the account owns), not All items'. */
	private boolean ownedView = lastOwned && category.main();
	private String query = "";
	private Sort sort = Sort.NEWEST;
	private Filter filter = Filter.ALL;
	/** The Store screen (its Home, Partners and kinds, an item's page, buying) rather than Cosmetics (what the account owns). */
	final boolean store;
	/** Store: Home (the featured items). */
	private boolean homeView;
	/** Store: Partners, the Store's creators, or one creator's storefront ({@link #openCreator}). */
	private boolean creatorsView;
	private @Nullable Creator openCreator;
	private @Nullable List<Creator> creatorList;
	private boolean creatorsAvailable = true;
	private SocialLink.@Nullable Storefront storefront;
	private boolean creatorsLoading;
	private @Nullable String creatorsProblem;
	/** Store: the catalog (null until the Flint app answers; the cosmetics list's Store items meanwhile), its home, the balance. */
	private SocialLink.@Nullable Catalog catalog;
	private SocialLink.@Nullable StoreHome home;
	private boolean storeAsked;
	private long merits = -1;
	/** Store: the item page open (null: the grid) and where buying it is: 0 the page, 1 confirming, 2 buying, 3 bought, 4 refused, 5 gifting. */
	private @Nullable Entry itemPage;
	private int buy;
	private boolean ticked;
	private @Nullable String buyProblem;
	private int storeSort;
	/** "All Collections" (0) or one of the Store's collections ({@link #collections}, 1 on). */
	private int collectionPick;
	private List<SocialLink.Collection> collections = List.of();
	private final MenuButton collectionButton;
	private final BannerArea bannerArea = new BannerArea();
	/** Store Home: a banner's collection opened (its items, full width); null: the featured items. */
	private SocialLink.@Nullable Collection homeCollection;
	private boolean builtCreatorsView;
	private boolean builtHomeView;
	private @Nullable Object builtCreatorsData;
	private @Nullable Object builtCatalog;
	/** The selected card's key ({@link Entry#key}), or null. */
	private @Nullable String selectedKey;
	/** Each category's selection in each group, kept while the window is open (switching back finds it selected again). */
	private final Map<String, String> selectedIn = new HashMap<>();
	/** Slot → the item last tried on there (selected) in any category: the preview player wears them all together. */
	private final Map<String, Item> tryOn = new LinkedHashMap<>();
	private @Nullable Entry selected;
	private long selectedAt;
	/** The emote wheel's place picked (0–7), or -1. */
	private int wheelPlace = -1;
	/** The wheel as the player set it and the Store hasn't taken yet (null: as the Store says), and the one on its way. */
	private @Nullable List<String> wheelWant;
	private @Nullable List<String> wheelSending;

	// ---------- the skin changer ----------

	private List<Skin> skins = List.of();
	private boolean skinsAsked;
	private boolean skinsLoading;
	private @Nullable String skinsProblem;
	private boolean adding;
	private boolean applying;
	private boolean byUrl;
	/** The arm model chosen for the selected skin (null: its suggestion). */
	private @Nullable String variant;
	private final java.util.Set<String> skinArtAsked = new java.util.HashSet<>();
	private final ConcurrentLinkedQueue<Runnable> skinAnswers = new ConcurrentLinkedQueue<>();

	// ---------- nodes ----------

	private final Label title = new Label(Type.HEADER_TITLE, "COSMETICS");
	private final Label total = new Label(Type.CAPTION, "");
	private final Label stale = new Label(Type.CAPTION, "OFFLINE · THE STORE'S LAST LIST");
	private final List<Tab> tabs = new ArrayList<>();
	/** The Owned view's kinds, as chips over its cards, and the room they take (0 outside that view). */
	private final List<Chip> chips = new ArrayList<>();
	private float chipsH;
	/** Everything the account owns of the Store's kinds (the "Owned cosmetics" row's count). */
	private int ownedTotal;
	private final StoreButton storeButton;
	private final CloseButton closeButton;
	private final SocialParts.Field search;
	private final MenuButton sortButton;
	/** All or only the animated ones (a kind lists what isn't owned, the Owned view what is: nothing else to filter by). */
	private final MenuButton filterButton;
	private final Button saveOutfit;
	private final SocialParts.Field skinField;
	private final Choice sourceChoice;
	private final Button addSkin;
	private final Lines notice = new Lines(Type.ROW_NOTE, "");
	private int noticeDot = MenuStyle.NEUTRAL;
	private final FriendsPage.Stack column = new FriendsPage.Stack(d(16));
	private final ScrollView view;
	private final Wheel wheel = new Wheel();
	private final Grid grid = new Grid();
	private final Loadout loadout;
	private final Button retry;
	private final Label emptyLine = new Label(Type.EMPTY_NOTE, "");
	private final Button emptyAction;
	/** Under "You own every cape.": the Owned view on that kind. */
	private final Button seeOwned;
	private final Button allCreators;
	private final MenuButton storeSortButton;
	private final SocialParts.Icon backButton;
	/** The player chose where to look (the window opens on Owned cosmetics until they do, when they own anything). */
	private boolean navigated;
	// What the cards were last made for (rebuild compares these each tick: nothing is allocated when they are the same).
	private @Nullable Category builtCategory;
	private boolean builtOwned;
	private @Nullable String builtQuery;
	private @Nullable Sort builtSort;
	private @Nullable Filter builtFilter;
	private @Nullable Cosmetics builtList;
	private long builtVersion;
	private int builtSizes;
	private boolean builtStale;
	private @Nullable List<Skin> builtSkins;
	private int builtBadges = -1;
	private int builtOutfits = -1;
	private @Nullable Locale builtLocale;
	/** The sidebar's counts for the list last built, by category: what the account owns, and everything All items lists. */
	private final int[] ownedCount = new int[Category.values().length];
	private final int[] forSaleCount = new int[Category.values().length];
	/** Minecraft's language code the money is written for, and its locale. */
	private @Nullable String localeCode;
	private Locale locale = Locale.US;

	// ---------- layout results ----------

	private float centreX;
	private float centreW;
	private float loadX;
	private float loadW;
	private float bodyY;
	private float bodyH;
	private final long madeAt = System.nanoTime();
	private boolean readyLogged;
	private int tilesDrawn;
	/** How many tiles the grid drew this frame (the visible rows only; the QA log reads it). */
	private int gridPainted;
	/** Item pictures drawn this frame (tiles and the partner cards' previews alike), and the most one frame drew (QA log). */
	private int picturesDrawn;
	private int picturesPeak;
	private int tilesReady;
	private @Nullable String who;
	private long epochMillis;

	WardrobePage(FlintCosmeticsScreen screen, Consumer<String> openLink) {
		this(screen, openLink, false);
	}

	WardrobePage(FlintCosmeticsScreen screen, Consumer<String> openLink, boolean store) {
		this.screen = screen;
		this.openLink = openLink;
		this.store = store;
		this.homeView = store;
		// The tabs across the top. Cosmetics: what the account owns of each kind, then Outfits, Skin Changer, Badges. Store: Home,
		// Partners, then the kinds.
		if (store) {
			tabs.add(add(new Tab(Category.CAPES, Tab.HOME)));
			tabs.add(add(new Tab(Category.CAPES, Tab.PARTNERS)));
		}
		for (Category c : KINDS) {
			tabs.add(add(new Tab(c, Tab.KIND)));
		}
		if (!store) {
			for (Category c : PAGES) {
				tabs.add(add(new Tab(c, Tab.KIND)));
			}
		}
		storeButton = add(new StoreButton());
		closeButton = add(new CloseButton());
		for (Category c : KINDS) {
			chips.add(add(new Chip(c)));
		}
		search = add(new SocialParts.Field("Search", 48, true));
		search.name("Search this category");
		search.onChange(this::filterBy);
		search.onEscape(screen::escapeFromSearch);
		sortButton = add(new MenuButton(SORT, "Sort", List.of("Newest", "Name", "Equipped first"), () -> sort.ordinal(), i -> {
			sort = Sort.values()[i];
			rebuild(true);
		}));
		filterButton = add(new MenuButton(FILTER, "Show", List.of("All", "Animated"), () -> filter == Filter.ANIMATED ? 1 : 0, i -> {
			filter = i == 1 ? Filter.ANIMATED : Filter.ALL;
			rebuild(true);
		}));
		saveOutfit = add(new Button("Save current", Glyph.PLUS, PageControls.Look.PLAIN, this::saveOutfit));
		saveOutfit.tooltip("Saves what you're wearing as an outfit");
		skinField = add(new SocialParts.Field("Minecraft username", 300, false));
		skinField.name("Skin to add");
		skinField.onSubmit(text -> addSkin());
		skinField.onEscape(screen::escapeFromSearch);
		sourceChoice = add(new Choice(List.of("Username", "Image URL"), i -> {
			byUrl = i == 1;
			skinField.setPlaceholder(byUrl ? "https://…/skin.png" : "Minecraft username");
			skinField.setText("");
		}));
		sourceChoice.name("Add a skin by");
		addSkin = add(new Button("Add", Glyph.PLUS, PageControls.Look.PLAIN, this::addSkin));
		addSkin.tooltip("Adds it to your skins below. Nothing changes until you press Apply.");
		column.add(wheel);
		column.add(grid);
		view = add(new ScrollView(column));
		view.flatBar(MenuStyle.SCROLL_THUMB, d(8), d(90));
		loadout = add(new Loadout());
		retry = add(new Button("Try again", Glyph.RESET, PageControls.Look.PLAIN, this::load));
		emptyAction = add(new Button("Open the Flint Store", Glyph.GEM, PageControls.Look.PLAIN,
			() -> com.flintclient.client.ui.FlintScreens.openStore(screen)));
		seeOwned = add(new Button("See Owned cosmetics", null, PageControls.Look.PLAIN, () -> show(category, true)));
		allCreators = add(new Button("All partners", Glyph.CHEVRON_LEFT, PageControls.Look.PLAIN, () -> showCreators(null)));
		storeSortButton = add(new MenuButton(SORT, "Sort", List.of("Sorted by relevance", "Price: low to high", "Price: high to low", "Newest"),
			() -> storeSort, i -> {
				storeSort = i;
				rebuild(true);
			}));
		backButton = add(new SocialParts.Icon(Glyph.CHEVRON_LEFT, "Back", false, this::back));
		collectionButton = add(new MenuButton(FILTER, "Collection", List.of("All Collections"), () -> collectionPick, i -> {
			collectionPick = i;
			rebuild(true);
			view.scrollToTop();
		}));
		add(bannerArea);
		shown = shelf.list(client.playing());
		shelf.opened();
		restoreMemo();
		if (category == Category.SKINS) {
			loadSkins();
		}
		rebuild(true);
		load();
		if (store) {
			loadStore();
		} else {
			loadCatalogOnly();
		}
	}

	/** Cosmetics: the Store's catalog for its collections (the "All Collections" select). */
	private void loadCatalogOnly() {
		SocialLink to = link;
		String player = client.playing();
		if (to == null || player == null) {
			return;
		}
		skinWork(() -> to.storeCatalog(player), got -> {
			catalog = got;
			rebuild(true);
		}, code -> {
		});
	}

	// ---------- the screen's hooks ----------

	void step() {
		client.tick();
		for (Runnable r; (r = skinAnswers.poll()) != null;) {
			r.run();
		}
		long changes = CapeChoices.launcherChanges();
		if (changes != launcherSeen && sending.isEmpty() && wheelSending == null && !loading && link != null) {
			launcherSeen = changes;
			load();
		}
		rebuild(false);
	}

	/** Escape clears the search (or the skin field) first; false when there was nothing to clear. */
	boolean clearSearch() {
		if (!search.text().isEmpty() || !query.isEmpty()) {
			search.setText("");
			filterBy("");
			return true;
		}
		if (!skinField.text().isEmpty()) {
			skinField.setText("");
			return true;
		}
		return false;
	}

	// ---------- loading and wearing ----------

	private void load() {
		String player = client.playing();
		if (link == null || player == null) {
			problem = link == null ? "Start Minecraft from the Flint app to see your cosmetics here." : "This game's account couldn't be read.";
			return;
		}
		loading = true;
		asked = true;
		client.run(() -> link.cosmetics(player), got -> {
			loading = false;
			took(got);
			shelf.remember(player, got);
			shelf.preload(player, got);
			problem = null;
			wearing.keySet().retainAll(sending.keySet());
		}, code -> {
			loading = false;
			problem = switch (code) {
				case "unreachable" -> "Flint isn't running any more. Open the Flint app, then try again.";
				case "bad request" -> "This copy of the Flint app can't show cosmetics in game yet. Update Flint.";
				case "timeout" -> "The Flint Store took too long to answer. Try again.";
				default -> code;
			};
		});
		// The badges the Flint app has for the account (the website's /me): none, or an older app, keeps the marks worked
		// out here. Asked on its own so a Store without badges never holds up the cosmetics.
		if (!badgeSending) {
			client.run(() -> link.badges(player), got -> {
				if (!badgeSending && player.equals(client.playing())) {
					FlintPlayers.fromLauncher(got.badges(), got.badge());
					invalidate();
				}
			}, code -> {
			});
		}
	}

	/** A badge pick on its way to the Store (through the Flint app). */
	private boolean badgeSending;

	/**
	 * Wears {@code tag}: shown at once on your own nametag; with the Flint app's list, saved by the Store so other players see
	 * it (a refusal puts the previous pick back and says why). Without that list, it stays in this game.
	 */
	private void wearBadge(FlintPlayers.Tag tag) {
		String player = client.playing();
		if (link == null || player == null || !FlintPlayers.fromLauncher()) {
			FlintPlayers.wear(tag);
			invalidate();
			return;
		}
		if (tag == FlintPlayers.worn() || badgeSending) {
			return;
		}
		FlintPlayers.Tag before = FlintPlayers.pick();
		FlintPlayers.wear(tag);
		invalidate();
		badgeSending = true;
		client.run(() -> link.badgeSet(player, tag.key()), got -> {
			badgeSending = false;
			if (player.equals(client.playing())) {
				FlintPlayers.fromLauncher(got.badges(), got.badge());
				invalidate();
			}
		}, code -> {
			badgeSending = false;
			if (player.equals(client.playing())) {
				FlintPlayers.restorePick(before);
				invalidate();
				say(switch (code) {
					case "unreachable" -> "Flint isn't running any more. Open the Flint app, then try again.";
					case "bad request" -> "This copy of the Flint app can't save your badge yet. Update Flint.";
					case "timeout" -> "The Flint Store took too long to answer. Try again.";
					default -> code;
				}, MenuStyle.WARN_TEXT);
			}
		});
	}

	private void took(Cosmetics got) {
		Cosmetics now = shown;
		if (now == null || got.version() < 0 || now.version() < 0 || got.version() >= now.version()) {
			shown = got;
		}
	}

	/** Whether {@code item} is worn now (an emote: on the wheel), the picks on their way included. */
	private boolean worn(Item item) {
		if ("emote".equals(item.kind())) {
			List<String> now = wheelNow();
			return now != null && now.contains(item.id());
		}
		String slot = item.slot();
		if (slot == null) {
			return false;
		}
		String putting = wearing.get(slot);
		if (putting != null) {
			return putting.equals(item.id());
		}
		Cosmetics now = shown;
		return now != null && item.id().equals(now.worn(slot));
	}

	/** What each slot wears now (the picks on their way included); a slot wearing nothing is left out. */
	private Map<String, String> wornNow() {
		Map<String, String> out = new LinkedHashMap<>();
		Cosmetics now = shown;
		for (String slot : CosmeticKinds.SLOTS) {
			String id = wearing.containsKey(slot) ? wearing.get(slot) : now == null ? null : now.worn(slot);
			if (id != null && !id.isEmpty()) {
				out.put(slot, id);
			}
		}
		return out;
	}

	/** Wears {@code id} in {@code slot} ({@code null}: takes it off): shown at once, asked of the Store; the latest pick wins. */
	private void wear(String slot, @Nullable String id) {
		String player = client.playing();
		Cosmetics now = shown;
		if (link == null || player == null || now == null || now.stale()) {
			if (now != null && now.stale()) {
				say("You're offline: what you wear can't change right now.", MenuStyle.WARN_TEXT);
			}
			return;
		}
		String want = id == null ? "" : id;
		String showing = wearing.containsKey(slot) ? wearing.get(slot) : Objects.requireNonNullElse(now.worn(slot), "");
		if (want.equals(showing)) {
			return;
		}
		if ("cape".equals(slot) && id != null && !capeMods.isEmpty() && !noticeShown) {
			noticeShown = true;
			screen.showModal(new FlintCosmeticsScreen.CapeNotice(capeMods));
		}
		wearing.put(slot, want);
		if ("cape".equals(slot)) {
			onYou(player, want);
		}
		if (!sending.containsKey(slot)) {
			send(player, slot);
		}
	}

	private void send(String player, String slot) {
		SocialLink to = link;
		String want = wearing.get(slot);
		Cosmetics now = shown;
		if (to == null || want == null || now == null) {
			return;
		}
		if (want.equals(Objects.requireNonNullElse(now.worn(slot), ""))) {
			wearing.remove(slot);
			settleCape(player, slot, want, true);
			return;
		}
		sending.put(slot, want);
		client.run(() -> to.equip(player, slot, want.isEmpty() ? null : want), got -> {
			sending.remove(slot);
			took(got);
			if (want.equals(wearing.get(slot))) {
				wearing.remove(slot);
				settleCape(player, slot, want, true);
			} else {
				send(player, slot);
			}
		}, code -> {
			sending.remove(slot);
			if (!want.equals(wearing.get(slot))) {
				send(player, slot);
				return;
			}
			wearing.remove(slot);
			settleCape(player, slot, want, false);
			say((want.isEmpty() ? "Couldn't take that off: " : "Couldn't wear that: ") + reason(code), MenuStyle.WARN_TEXT);
		});
	}

	private static String reason(String code) {
		return switch (code) {
			case "unreachable" -> "Flint isn't running any more.";
			case "bad request" -> "this copy of the Flint app can't do that yet. Update Flint.";
			case "timeout" -> "the Flint Store took too long to answer.";
			case "account" -> "Flint is using another account than this game.";
			default -> code;
		};
	}

	private void onYou(String player, String want) {
		UUID id = uuid(player);
		if (id == null) {
			return;
		}
		CosmeticShelf.CapeArt art = want.isEmpty() ? null : capeArt(want);
		if (!want.isEmpty() && art == null) {
			if (capePick != null) {
				CapeChoices.settled(id, capeSerial, false);
				capePick = null;
			}
			return;
		}
		capeSerial = choose(id, want, art);
		capePick = want;
	}

	/**
	 * Puts {@code want} (an owned cape's id, "" for none) on you now: the pick goes to the Store capes with its picture and, for
	 * an animated cape, its animation, and they take it this very tick (the texture the preview player shows, already playing),
	 * not at the next one. Answers the pick's serial.
	 */
	private long choose(UUID id, String want, CosmeticShelf.@Nullable CapeArt art) {
		Item item = art == null ? null : WardrobeModel.owned(shown, want);
		long serial = art == null ? CapeChoices.choose(id, null, null)
			: CapeChoices.choose(id, art.sha256(), art.image(), item == null ? null : shelf.animation(item));
		StoreCapes<?> capes = StoreCapes.shared();
		if (capes != null) {
			try {
				capes.upload(1);
			} catch (RuntimeException e) {
				// The next tick takes it.
			}
		}
		return serial;
	}


	private void settleCape(String player, String slot, String want, boolean accepted) {
		UUID id = uuid(player);
		if (!"cape".equals(slot) || id == null || !want.equals(capePick)) {
			return;
		}
		capePick = null;
		CapeChoices.settled(id, capeSerial, accepted);
		Cosmetics now = shown;
		if (accepted || now == null) {
			return;
		}
		String worn = now.worn("cape");
		CosmeticShelf.CapeArt art = worn == null ? null : capeArt(worn);
		if (worn == null || art != null) {
			long serial = choose(id, worn == null ? "" : worn, art);
			CapeChoices.settled(id, serial, true);
		}
	}

	private CosmeticShelf.@Nullable CapeArt capeArt(String id) {
		Item item = WardrobeModel.owned(shown, id);
		return item != null && "cape".equals(item.kind()) ? shelf.capeArt(item) : null;
	}

	private static @Nullable UUID uuid(String hex) {
		if (hex.length() != 32) {
			return null;
		}
		try {
			return new UUID(Long.parseUnsignedLong(hex.substring(0, 16), 16), Long.parseUnsignedLong(hex.substring(16), 16));
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private void openStore() {
		openStore(null);
	}

	/** The Store's page for {@code item} when its slug is known (so a shared link previews the item), else the catalog. */
	private void openStore(@Nullable Item item) {
		Cosmetics c = shown;
		String base = (c != null ? c.storeUrl() : StoreEndpoint.DEFAULT_BASE) + "/cosmetics/";
		openLink.accept(item != null && item.slug() != null ? base + item.slug() + "/" : base);
	}

	/** The Store's gift page for {@code item} (Feather's Gift Player): the Store asks whom it is for. */
	private void openGift(Item item) {
		Cosmetics c = shown;
		String base = (c != null ? c.storeUrl() : StoreEndpoint.DEFAULT_BASE) + "/cosmetics/";
		openLink.accept(item.slug() != null ? base + item.slug() + "/?for=gift" : base);
	}

	/** Whether {@code e} is one of the Store's that the account can buy (a reward unlocks instead): Buy and Gift. */
	private static boolean buyable(@Nullable Entry e) {
		return e != null && e.item != null && !e.item.owned() && WardrobeModel.unlock(e.item) == null;
	}

	/** A short line under the tool row, with a small dot of its kind (green done, amber a problem, grey working). */
	private void say(String text, int dot) {
		notice.set(text);
		noticeDot = dot;
		invalidate();
	}

	// ---------- the emote wheel ----------

	private @Nullable List<String> wheelNow() {
		if (wheelWant != null) {
			return wheelWant;
		}
		Cosmetics c = shown;
		return c == null ? null : c.emotes();
	}

	private void setWheel(int place, String id) {
		List<String> now = wheelNow();
		Cosmetics c = shown;
		if (now == null || c == null) {
			say("This copy of the Flint app can't set your emote wheel yet. Update Flint.", MenuStyle.WARN_TEXT);
			return;
		}
		if (c.stale()) {
			say("You're offline: your emote wheel can't change right now.", MenuStyle.WARN_TEXT);
			return;
		}
		List<String> next = new ArrayList<>(now);
		next.set(place, id);
		wheelWant = List.copyOf(next);
		if (wheelSending == null) {
			sendWheel();
		}
	}

	private void sendWheel() {
		SocialLink to = link;
		String player = client.playing();
		List<String> want = wheelWant;
		if (to == null || player == null || want == null) {
			return;
		}
		wheelSending = want;
		client.run(() -> to.emotes(player, want), got -> {
			wheelSending = null;
			took(got);
			if (want.equals(wheelWant)) {
				wheelWant = null;
			} else {
				sendWheel();
			}
		}, code -> {
			wheelSending = null;
			if (!want.equals(wheelWant)) {
				sendWheel();
				return;
			}
			wheelWant = null;
			say("Couldn't change your emote wheel: " + reason(code), MenuStyle.WARN_TEXT);
		});
	}

	/** A click on the wheel's place {@code i}: puts the selected emote there, else picks the place (its emote selected). */
	private void wheelClick(int i) {
		List<String> now = wheelNow();
		Entry sel = selected;
		if (sel != null && sel.item != null && "emote".equals(sel.item.kind()) && sel.item.owned() && wheelPlace != i) {
			setWheel(i, sel.item.id());
			wheelPlace = i;
			return;
		}
		wheelPlace = wheelPlace == i ? -1 : i;
		Item item = WardrobeModel.owned(shown, now == null ? "" : now.get(i));
		if (item != null) {
			select(Entry.of(item));
		}
		invalidate();
	}

	// ---------- outfits ----------

	private void saveOutfit() {
		String player = client.playing();
		if (player == null) {
			return;
		}
		Map<String, String> worn = wornNow();
		if (worn.isEmpty()) {
			say("Wear something first, then save it as an outfit.", MenuStyle.WARN_TEXT);
			return;
		}
		Outfits outfits = Outfits.get();
		String name = outfits.nextName(player);
		if (!outfits.save(player, name, worn, System.currentTimeMillis())) {
			say("You have " + Outfits.MAX + " outfits, the most Flint keeps. Delete one first.", MenuStyle.WARN_TEXT);
			return;
		}
		say("Saved as " + name + ".", MenuStyle.SUCCESS_TEXT);
		rebuild(true);
		select(Entry.of(outfits.of(player).get(0)));
	}

	private void wearOutfit(Outfit outfit) {
		int skipped = 0;
		for (Map.Entry<String, String> e : outfit.slots().entrySet()) {
			String id = e.getValue();
			if (!id.isEmpty() && WardrobeModel.owned(shown, id) == null) {
				skipped++;
				continue;
			}
			wear(e.getKey(), id.isEmpty() ? null : id);
		}
		say("Wearing " + outfit.name() + (skipped == 0 ? "." : " (" + skipped + (skipped == 1 ? " item" : " items") + " you no longer own left out)."),
			MenuStyle.SUCCESS_TEXT);
	}

	private void deleteOutfit(Outfit outfit) {
		String player = client.playing();
		if (player != null) {
			Outfits.get().remove(player, outfit);
			selected = null;
			selectedKey = null;
			rebuild(true);
		}
	}

	// ---------- the skin changer ----------

	private void loadSkins() {
		SocialLink to = link;
		String player = client.playing();
		skinsAsked = true;
		if (to == null || player == null) {
			skinsProblem = "Start Minecraft from the Flint app to change your skin here.";
			return;
		}
		skinsLoading = true;
		skinWork(() -> to.skins(player), got -> {
			skinsLoading = false;
			skinsProblem = null;
			skins = got;
			rebuild(true);
		}, code -> {
			skinsLoading = false;
			skinsProblem = skinReason(code);
		});
	}

	private <T> void skinWork(FriendsClient.Work<T> work, Consumer<T> done, Consumer<String> failed) {
		try {
			SKIN_WORKER.execute(() -> {
				T result = null;
				String error = null;
				try {
					result = work.run();
				} catch (com.flintclient.client.module.account.LauncherLink.LinkException e) {
					error = e.unreachable() ? "unreachable" : e.getMessage() == null ? "invalid" : e.getMessage();
				} catch (RuntimeException e) {
					error = "invalid";
				}
				T got = result;
				String code = error;
				skinAnswers.add(() -> {
					if (code == null) {
						done.accept(got);
					} else {
						failed.accept(code);
					}
				});
			});
		} catch (RuntimeException e) {
			failed.accept("invalid");
		}
	}

	private static String skinReason(String code) {
		return switch (code) {
			case "unreachable" -> "Flint isn't running any more. Open the Flint app, then try again.";
			case "bad request" -> "This copy of the Flint app can't change skins from the game yet. Update Flint.";
			case "timeout" -> "Flint took too long to answer. Try again.";
			case "account" -> SocialParts.errorText("account");
			case "invalid" -> "That didn't work. Try again.";
			default -> code;
		};
	}

	private void addSkin() {
		SocialLink to = link;
		String player = client.playing();
		String text = skinField.text().strip();
		if (adding || to == null || player == null) {
			return;
		}
		if (text.isEmpty()) {
			say(byUrl ? "Paste the address of a skin picture (a 64×64 PNG)." : "Type a Minecraft username.", MenuStyle.WARN_TEXT);
			return;
		}
		if (!byUrl && !text.matches("[A-Za-z0-9_]{1,25}")) {
			say("A Minecraft username has only letters, digits and _.", MenuStyle.WARN_TEXT);
			return;
		}
		if (byUrl && !text.regionMatches(true, 0, "https://", 0, 8) && !text.regionMatches(true, 0, "http://", 0, 7)) {
			say("That isn't a web address. Paste the picture's full https:// address.", MenuStyle.WARN_TEXT);
			return;
		}
		adding = true;
		addSkin.setText("Adding…");
		say(byUrl ? "Checking the picture…" : "Looking up " + text + "…", MenuStyle.NEUTRAL);
		boolean url = byUrl;
		java.util.Set<String> before = new java.util.HashSet<>();
		for (Skin s : skins) {
			before.add(s.id());
		}
		skinWork(() -> to.addSkin(player, url ? null : text, url ? text : null), got -> {
			adding = false;
			addSkin.setText("Add");
			skins = got;
			skinField.setText("");
			Skin added = got.isEmpty() ? null : got.get(0);
			rebuild(true);
			if (added != null) {
				select(Entry.of(added));
				variant = null;
				say((before.contains(added.id()) ? added.name() + " is in your skins already." : "Added " + added.name() + ".")
					+ " Choose Classic or Slim, then Apply.", MenuStyle.SUCCESS_TEXT);
			}
		}, code -> {
			adding = false;
			addSkin.setText("Add");
			say(skinReason(code), MenuStyle.WARN_TEXT);
		});
	}

	/** The skin applied this session while the game still plays as the account it was applied to, otherwise null (forgotten). */
	private @Nullable Texture applied() {
		Texture skin = appliedSkin;
		if (skin != null && !java.util.Objects.equals(appliedFor, client.playing())) {
			appliedSkin = null;
			appliedFor = null;
			return null;
		}
		return skin;
	}

	private void applySkin(Skin skin) {
		SocialLink to = link;
		String player = client.playing();
		if (applying || to == null || player == null) {
			return;
		}
		String model = variant != null ? variant : skin.variant();
		applying = true;
		say("Applying " + skin.name() + "…", MenuStyle.NEUTRAL);
		skinWork(() -> {
			to.applySkin(player, skin.id(), model);
			return Boolean.TRUE;
		}, ok -> {
			applying = false;
			Texture texture = SKIN_TEXTURES.get(skin.id());
			boolean onNow = false;
			if (texture != null) {
				appliedSkin = texture;
				appliedSlim = "slim".equals(model);
				appliedFor = player;
				try {
					onNow = MenuHost.wearOwnSkin(texture, appliedSlim);
				} catch (RuntimeException | LinkageError e) {
					com.flintclient.client.FlintLog.LOGGER.warn("Flint wardrobe: couldn't show the new skin on you before the next join", e);
				}
			}
			String which = skin.name() + " (" + ("slim".equals(model) ? "Slim" : "Classic") + ")";
			say(onNow ? "Your skin is now " + which + ". Others see it when you next join a server."
				: "Your skin is now " + which + ". It shows in game when you next join a world or server.", MenuStyle.SUCCESS_TEXT);
		}, code -> {
			applying = false;
			say("Minecraft didn't take that skin: " + skinReason(code), MenuStyle.WARN_TEXT);
		});
	}

	private void removeSkin(Skin skin) {
		SocialLink to = link;
		String player = client.playing();
		if (to == null || player == null) {
			return;
		}
		skinWork(() -> to.removeSkin(player, skin.id()), got -> {
			skins = got;
			if (selected != null && selected.skin != null && selected.skin.id().equals(skin.id())) {
				selected = null;
				selectedKey = null;
			}
			rebuild(true);
			say("Removed " + skin.name() + ".", MenuStyle.NEUTRAL);
		}, code -> say(skinReason(code), MenuStyle.WARN_TEXT));
	}

	/** A skin's texture (64×64, a 64×32 one made so), asked for once; null until it is here. */
	private @Nullable Texture skinTexture(Skin skin) {
		Texture t = SKIN_TEXTURES.get(skin.id());
		if (t != null || skinArtAsked.contains(skin.id())) {
			return t;
		}
		SocialLink to = link;
		String player = client.playing();
		if (to == null || player == null) {
			return null;
		}
		skinArtAsked.add(skin.id());
		String id = skin.id();
		skinWork(() -> {
			byte[] png = to.skinArt(player, id);
			try {
				return CapePng.decode(png, 64, 64);
			} catch (CapePng.Refused e) {
				return null;
			}
		}, image -> {
			if (image == null || image.width() != 64 || image.height() != 64 && image.height() != 32) {
				return;
			}
			int[] px = WardrobeModel.modernSkin(image.argb(), image.width(), image.height());
			Texture texture = Texture.upload("wardrobe/skin/" + id.substring(0, 16), 64, 64, px, false);
			SKIN_TEXTURES.put(id, texture);
			while (SKIN_TEXTURES.size() > MAX_SKIN_TEXTURES) {
				Map.Entry<String, Texture> eldest = SKIN_TEXTURES.entrySet().iterator().next();
				if (eldest.getValue() == appliedSkin) {
					break;
				}
				eldest.getValue().release();
				SKIN_TEXTURES.remove(eldest.getKey());
			}
		}, code -> {
		});
		return null;
	}

	/** The cape {@link #capeTexture} last looked up, its picture and its animation (looked up again only for another item). */
	private @Nullable Item capeItem;
	private CosmeticShelf.@Nullable CapeArt capeItemArt;
	private @Nullable CapeAnimation capeItemAnimation;

	/**
	 * A cape's texture for the preview player, null while its picture loads. Through the Store capes when they are up: the
	 * texture your cape is in the world, an animated one playing exactly as it does on you (the same frames at the wall clock's
	 * frame), the Store's locked ones too; equipping it then wears this very texture. Else its whole texture, uploaded once per
	 * cape this session (still).
	 */
	private @Nullable Texture capeTexture(Item cape) {
		return capeTexture(cape, 0);
	}

	/**
	 * {@link #capeTexture(Item)} for a preview player whose cape shows at {@code unitPixels} screen pixels per cape unit: the
	 * Store capes then give the preview a texture of its own made at that size (sharp, no mipmap blur; {@link StoreCapes#preview}).
	 */
	private @Nullable Texture capeTexture(Item cape, float unitPixels) {
		if (cape != capeItem || capeItemArt == null) {
			capeItem = cape;
			capeItemArt = shelf.capeArt(cape);
			capeItemAnimation = shelf.animation(cape);
		}
		CosmeticShelf.CapeArt art = capeItemArt;
		if (art == null) {
			return null;
		}
		StoreCapes<?> capes = StoreCapes.shared();
		if (capes != null && !storeCapesFailed) {
			try {
				Texture t = CosmeticShelf.capeTexture(capes.preview(art.sha256(), art.image(), Kit.reduced() ? null : capeItemAnimation, epochMillis, unitPixels));
				if (t != null) {
					return t;
				}
			} catch (RuntimeException | LinkageError e) {
				storeCapesFailed = true;
				com.flintclient.client.FlintLog.LOGGER.warn("Flint wardrobe: the Store capes' preview failed; the preview shows the cape still", e);
			}
		}
		Texture t = CAPE_TEXTURES.get(art.sha256());
		if (t == null) {
			CapePng.Image image = art.image();
			t = Texture.upload("wardrobe/cape/" + art.sha256().substring(0, 16), image.width(), image.height(), image.argb(), false);
			CAPE_TEXTURES.put(art.sha256(), t);
			while (CAPE_TEXTURES.size() > MAX_CAPE_TEXTURES) {
				Map.Entry<String, Texture> eldest = CAPE_TEXTURES.entrySet().iterator().next();
				eldest.getValue().release();
				CAPE_TEXTURES.remove(eldest.getKey());
			}
		}
		return t;
	}

	// ---------- categories, search, sort, selection ----------

	void show(Category c) {
		show(c, false);
	}

	/** Opens {@code c}, in the Owned group ({@code owned}: only what the account owns) or All items. */
	void show(Category c, boolean owned) {
		navigated = true;
		owned = !store && c.main();
		if (c == category && owned == ownedView && !creatorsView && !homeView && itemPage == null) {
			return;
		}
		creatorsView = false;
		homeView = false;
		openCreator = null;
		closeItem();
		String was = (ownedView ? "owned:" : "all:") + category;
		if (selectedKey != null) {
			selectedIn.put(was, selectedKey);
		} else {
			selectedIn.remove(was);
		}
		category = c;
		ownedView = owned;
		lastCategory = c;
		lastOwned = owned;
		if (owned) {
			lastOwnedKind = c;
		}
		if (owned && filter != Filter.ANIMATED) {
			filter = Filter.ALL;
		}
		selected = null;
		selectedKey = selectedIn.get((owned ? "owned:" : "all:") + c);
		wheelPlace = -1;
		notice.set("");
		search.setText("");
		query = "";
		if (c == Category.SKINS && !skinsAsked) {
			loadSkins();
		}
		rebuild(true);
		view.scrollToTop();
		invalidate();
	}

	/** Store: Home, the featured items. */
	void showHome() {
		navigated = true;
		homeView = true;
		homeCollection = null;
		creatorsView = false;
		openCreator = null;
		closeItem();
		search.setText("");
		query = "";
		rebuild(true);
		view.scrollToTop();
		invalidate();
	}

	/** Store: Partners, the list ({@code c} null) or {@code c}'s storefront; asks the Store each time it opens. */
	void showCreators(@Nullable Creator c) {
		navigated = true;
		creatorsView = true;
		homeView = false;
		openCreator = c;
		closeItem();
		search.setText("");
		query = "";
		loadCreators();
		rebuild(true);
		view.scrollToTop();
		invalidate();
	}

	/** Store: the back button: the item page to its list, a storefront to Partners. */
	private void back() {
		if (itemPage != null) {
			closeItem();
			rebuild(true);
			invalidate();
		} else if (homeView && homeCollection != null) {
			showHome();
		} else if (creatorsView && openCreator != null) {
			showCreators(null);
		}
	}

	/** Store: opens {@code e}'s page (the preview wearing it, its price, Buy Now and Gift Player). */
	private void openItem(Entry e) {
		itemPage = e;
		buy = 0;
		ticked = false;
		buyProblem = null;
		selected = e;
		selectedKey = e.key;
		if (e.item != null && e.item.slot() != null) {
			tryOn.put(e.item.slot(), e.item);
		}
		loadWallet();
		invalidate();
	}

	private void closeItem() {
		if (itemPage != null) {
			itemPage = null;
			buy = 0;
			ticked = false;
			buyProblem = null;
		}
		selected = null;
		selectedKey = null;
	}

	/** Store: the catalog, its home and the balance, asked once when the Store opens (and the balance again after a purchase). */
	private void loadStore() {
		SocialLink to = link;
		String player = client.playing();
		storeAsked = true;
		if (to == null || player == null) {
			return;
		}
		// Each answer replaces what the memo showed only when it differs: the same answer again changes nothing on screen.
		skinWork(() -> to.storeCatalog(player), got -> {
			catalogIn = true;
			memo(player).catalog = got;
			if (!got.equals(catalog)) {
				catalog = got;
				rebuild(true);
			}
		}, code -> catalogIn = true);
		skinWork(to::storeHome, got -> {
			homeIn = true;
			memo(player).home = got;
			if (!got.equals(home)) {
				home = got;
				rebuild(true);
			}
		}, code -> homeIn = true);
		loadWallet();
		loadCreators();
	}

	private void loadWallet() {
		SocialLink to = link;
		String player = client.playing();
		if (to == null || player == null || !store) {
			walletIn = true;
			return;
		}
		skinWork(() -> to.wallet(player), got -> {
			walletIn = true;
			merits = got;
			memo(player).merits = got;
		}, code -> walletIn = true);
	}

	// ---------- the Store's answers, kept between opens (owner, 1.0.5 round 6: a re-open is instant) ----------

	/**
	 * The Store's last answers for one account: the catalog, its home, the balance, the partners. A Store opened again shows
	 * them in its first frame, then asks again and changes only what really changed. Render thread only.
	 */
	private static final class StoreMemo {
		final String player;
		SocialLink.@Nullable Catalog catalog;
		SocialLink.@Nullable StoreHome home;
		long merits = -1;
		@Nullable List<Creator> creators;
		boolean creatorsAvailable = true;

		StoreMemo(String player) {
			this.player = player;
		}
	}

	private static @Nullable StoreMemo storeMemo;

	/** {@code player}'s memo (a new one for another account). */
	private static StoreMemo memo(String player) {
		StoreMemo m = storeMemo;
		if (m == null || !m.player.equals(player)) {
			m = new StoreMemo(player);
			storeMemo = m;
		}
		return m;
	}

	/** Store: the answers the last open had for this account, at once (each counts as answered: the page shows whole). */
	private void restoreMemo() {
		String player = client.playing();
		StoreMemo m = storeMemo;
		if (!store || player == null || m == null || !m.player.equals(player)) {
			return;
		}
		fromMemo = true;
		if (m.catalog != null) {
			catalog = m.catalog;
			catalogIn = true;
		}
		if (m.home != null) {
			home = m.home;
			homeIn = true;
		}
		if (m.merits >= 0) {
			merits = m.merits;
			walletIn = true;
		}
		if (m.creators != null) {
			creatorList = m.creators;
			creatorsAvailable = m.creatorsAvailable;
		}
	}

	/** Which of the Store's answers are in (an answer or a refusal), and whether the first frame came from the memo. */
	private boolean catalogIn;
	private boolean homeIn;
	private boolean walletIn;
	private boolean fromMemo;

	/**
	 * Whether the grid is shown: from the first frame its data is in and the pictures of the tiles on screen are ready (or
	 * {@link #REVEAL_MILLIS} passed), and from then on. Until then the tiles aren't drawn, so the page appears once, whole:
	 * never a tile at a time, never laid out again as the catalog, the home and the balance come in.
	 */
	private boolean revealed;
	private static final long REVEAL_MILLIS = 3000;

	/** Whether what the page lists has come in: the account's list (or a problem), and for the Store its catalog, home and balance. */
	private boolean dataIn() {
		boolean list = shown != null || problem != null && !loading || link == null;
		return list && (!store || catalogIn && homeIn && walletIn);
	}

	private void loadCreators() {
		SocialLink to = link;
		Creator c = openCreator;
		if (to == null) {
			creatorsProblem = "Start Minecraft from the Flint app to see the Flint Store's partners.";
			return;
		}
		creatorsProblem = null;
		if (c == null) {
			creatorsLoading = creatorList == null;
			skinWork(to::creators, got -> {
				creatorsLoading = false;
				String player = client.playing();
				if (player != null) {
					StoreMemo m = memo(player);
					m.creators = got.list();
					m.creatorsAvailable = got.available();
				}
				if (!got.list().equals(creatorList) || got.available() != creatorsAvailable) {
					creatorList = got.list();
					creatorsAvailable = got.available();
					rebuild(true);
				}
			}, code -> {
				creatorsLoading = false;
				if (creatorList == null) {
					creatorsProblem = "unreachable".equals(code) ? "Start the Flint app to see the Flint Store's partners." : "Partners are coming to the Flint Store soon.";
				}
			});
		} else {
			storefront = null;
			creatorsLoading = true;
			String player = client.playing();
			skinWork(() -> to.creator(c.handle(), player), got -> {
				creatorsLoading = false;
				if (openCreator != null && openCreator.handle().equals(got.creator().handle())) {
					storefront = got;
					openCreator = got.creator();
					rebuild(true);
				}
			}, code -> {
				creatorsLoading = false;
				creatorsProblem = "not_found".equals(code) || "not found".equals(code) ? "This partner isn't in the Flint Store any more."
					: "The Flint Store can't show this partner right now.";
			});
		}
	}

	/** The Store's items: the catalog when the Flint app sent it, else the cosmetics list's (what isn't owned, and what is). */
	private List<Item> storeItems() {
		SocialLink.Catalog cat = catalog;
		if (cat != null) {
			return cat.items();
		}
		Cosmetics c = shown;
		if (c == null) {
			return List.of();
		}
		List<Item> all = new ArrayList<>(c.shop());
		all.addAll(c.items());
		return all;
	}

	/** {@code item} as the account has it: its own (owned, equippable) when it owns it, else the Store's. */
	private Item resolve(Item item) {
		if (item.owned()) {
			return item;
		}
		Cosmetics c = shown;
		if (c != null) {
			for (Item i : c.items()) {
				if (i.id().equals(item.id())) {
					return i;
				}
			}
		}
		return item;
	}

	/** The open Store page lists nothing because the account owns everything on it ("You own everything here."). Set by rebuild. */
	private boolean ownsAllHere;

	/** Whether the account owns {@code item} (its list, or the catalog says so). */
	private boolean ownsItem(Item item) {
		SocialLink.Catalog cat = catalog;
		return resolve(item).owned() || cat != null && cat.owned().contains(item.id());
	}

	/** How many of {@code k} the Store lists. */
	private int storeCount(Category k) {
		int n = 0;
		for (Item i : storeItems()) {
			if (CosmeticKinds.categoryOf(i.kind()) == k && !ownsItem(i)) {
				n++;
			}
		}
		return n;
	}

	/** An item of the Store's lists by id. */
	private @Nullable Item listed(@Nullable Cosmetics c, String id) {
		for (Item i : storeItems()) {
			if (i.id().equals(id)) {
				return resolve(i);
			}
		}
		if (c != null) {
			for (Item i : c.items()) {
				if (i.id().equals(id)) {
					return i;
				}
			}
		}
		return null;
	}

	/** The Store's order for a kind page: relevance (the Store's), price low to high, high to low, newest. */
	private List<Item> storeSorted(List<Item> items) {
		List<Item> out = new ArrayList<>(items);
		switch (storeSort) {
			case 1 -> out.sort(java.util.Comparator.comparingLong(WardrobePage::sortPrice));
			case 2 -> out.sort(java.util.Comparator.comparingLong(WardrobePage::sortPrice).reversed());
			case 3 -> out.sort(java.util.Comparator.comparingLong(Item::addedAt).reversed());
			default -> {
			}
		}
		return out;
	}

	private static long sortPrice(Item i) {
		return i.price() >= 0 ? i.price() : i.priceMinor() >= 0 ? i.priceMinor() * 100 : Long.MAX_VALUE / 4;
	}

	private void filterBy(String text) {
		String q = text.toLowerCase(Locale.ROOT).strip();
		if (!q.equals(query)) {
			query = q;
			rebuild(true);
			view.scrollToTop();
		}
	}

	private void select(Entry e) {
		select(e, true);
	}

	/** {@code click}: a click or Enter (a second one soon after on the same card wears it); else focus arriving by the arrows. */
	private void select(Entry e, boolean click) {
		if (e.creator != null) {
			if (click) {
				showCreators(e.creator);
			}
			return;
		}
		if (store && e.item != null) {
			if (click) {
				openItem(e);
			}
			return;
		}
		// Cosmetics: a click on an owned item wears it at once (one already worn just stays selected; Unequip takes it off).
		if (click && e.item != null && e.item.owned() && e.item.slot() != null && !"emote".equals(e.item.kind()) && !worn(e.item)) {
			selected = e;
			selectedKey = e.key;
			selectedAt = 0;
			tryOn.put(e.item.slot(), e.item);
			wear(e.item.slot(), e.item.id());
			invalidate();
			return;
		}
		boolean again = click && e.key.equals(selectedKey) && Clock.millis() - selectedAt < DOUBLE_MILLIS;
		selected = e;
		selectedKey = e.key;
		selectedAt = click ? Clock.millis() : 0;
		if (e.item != null && e.item.slot() != null) {
			tryOn.put(e.item.slot(), e.item);
		}
		if (e.skin == null) {
			variant = null;
		}
		if (again) {
			primary();
		}
		invalidate();
	}

	/** The loadout's main button: wear, take off, put on the wheel, wear an outfit, apply a skin, or get it in the Store. */
	private void primary() {
		if (store) {
			storePrimary();
			return;
		}
		Entry e = selected;
		if (e == null) {
			return;
		}
		if (e.item != null) {
			Item item = e.item;
			if (!item.owned()) {
				WardrobeModel.Unlock unlock = WardrobeModel.unlock(item);
				if (unlock == null) {
					openStore(item);
				} else if (unlock.button() != null) {
					openLink.accept(com.flintclient.client.module.social.MenuLink.DEFAULT_INVITE);
				}
			} else if ("emote".equals(item.kind())) {
				List<String> now = wheelNow();
				int at = now == null ? -1 : now.indexOf(item.id());
				if (at >= 0) {
					setWheel(at, "");
				} else {
					int place = wheelPlace >= 0 ? wheelPlace : now == null ? 0 : Math.max(0, now.indexOf(""));
					setWheel(place, item.id());
				}
			} else if (item.slot() != null) {
				wear(item.slot(), worn(item) ? null : item.id());
			}
		} else if (e.outfit != null) {
			wearOutfit(e.outfit);
		} else if (e.skin != null) {
			applySkin(e.skin);
		} else if (e.badge != null) {
			wearBadge(e.badge);
		}
	}

	// ---------- the Store's item page: buying and gifting ----------

	private static String fmt(long n) {
		return String.format(Locale.US, "%,d", n);
	}

	/** The item page's main button: Buy Now (then Confirm), Buy on the website, Equip, Equip now, Try again, Open gift page. */
	private void storePrimary() {
		Entry e = itemPage;
		Item item = e == null ? null : e.item;
		if (item == null) {
			return;
		}
		Item own = resolve(item);
		switch (buy) {
			case 1 -> {
				if (ticked) {
					confirmBuy(item);
				}
			}
			case 3 -> {
				if (own.slot() != null && !"emote".equals(own.kind())) {
					wear(own.slot(), own.id());
				}
				buy = 0;
			}
			case 4 -> {
				buy = 1;
				ticked = false;
				buyProblem = null;
			}
			case 5 -> sendGift(item, loadout.giftField.text().strip());
			case 2 -> {
			}
			default -> {
				if (ownsItem(item)) {
					if (own.slot() != null && !"emote".equals(own.kind())) {
						wear(own.slot(), worn(own) ? null : own.id());
					}
				} else if (item.price() < 0) {
					openStore(item);
				} else {
					buy = 1;
					ticked = false;
					loadWallet();
				}
			}
		}
		loadout.invalidate();
		invalidate();
	}

	/** The item page's second button: Gift Player, Cancel, Done. */
	private void storeSecondary() {
		if (buy == 0) {
			buy = 5;
			loadout.giftField.setText("");
		} else if (buy != 2) {
			buy = 0;
			ticked = false;
			buyProblem = null;
		}
		loadout.invalidate();
		invalidate();
	}

	/** Buys {@code item} with Merit at the price shown (the Store refuses if it changed), then shows it's the account's. */
	private void confirmBuy(Item item) {
		SocialLink to = link;
		String player = client.playing();
		if (to == null || player == null) {
			buy = 4;
			buyProblem = "Start Minecraft from the Flint app to buy here, or buy on the Flint Store website.";
			return;
		}
		buy = 2;
		long price = item.price();
		skinWork(() -> to.storeBuy(player, item.id(), price), got -> {
			merits = got.balance();
			memo(player).merits = got.balance();
			buy = 3;
			load();
			SocialLink again = link;
			if (again != null) {
				skinWork(() -> again.storeCatalog(player), cat -> {
					catalog = cat;
					memo(player).catalog = cat;
					rebuild(true);
				}, code -> {
				});
			}
			loadout.invalidate();
			invalidate();
		}, code -> {
			buy = 4;
			buyProblem = buyReason(code);
			if ("insufficient_coins".equals(code) || "price_changed".equals(code)) {
				loadWallet();
			}
			if ("already_owned".equals(code)) {
				load();
			}
			loadout.invalidate();
			invalidate();
		});
	}

	private static String buyReason(String code) {
		return switch (code) {
			case "insufficient_coins" -> "Not enough Merit for this one. Earn more from Daily Rewards.";
			case "price_changed" -> "The price just changed. Check it, then try again.";
			case "already_owned" -> "You already own this.";
			case "not_for_sale" -> "This isn't for sale right now.";
			case "unreachable" -> "Start the Flint app to buy here.";
			case "account" -> "Sign in to the Flint Store in the Flint app with this account to buy.";
			default -> "The Flint Store couldn't finish that. Nothing was charged. Try again.";
		};
	}

	/** Opens the Store's gift page for {@code item} to {@code name} (the Flint app makes the link; the Store page otherwise). */
	private void sendGift(Item item, String name) {
		SocialLink to = link;
		buy = 0;
		if (to == null) {
			openGift(item);
			return;
		}
		// The Store's gift link takes a friend's Minecraft UUID: a friend picked, a friend's name typed, or a UUID typed; else
		// the item's gift page, which asks whom it is for.
		String uuid = null;
		String typed = name.strip();
		if (typed.matches("[0-9a-fA-F]{32}|[0-9a-fA-F-]{36}")) {
			uuid = typed;
		} else if (!typed.isEmpty()) {
			for (SocialLink.Friend fr : friendsNow()) {
				if (fr.name().equalsIgnoreCase(typed)) {
					uuid = fr.uuid();
				}
			}
		}
		String recipient = uuid;
		skinWork(() -> to.giftLink(item.id(), recipient), openLink::accept, code -> openGift(item));
	}

	/** The account's friends, online first (the Friends list the game already keeps). */
	private List<SocialLink.Friend> friendsNow() {
		SocialLink.Friends f = client.friends();
		if (f == null) {
			return List.of();
		}
		List<SocialLink.Friend> out = new ArrayList<>(f.friends());
		out.sort(java.util.Comparator.comparing((SocialLink.Friend x) -> !x.online()).thenComparing(x -> x.name().toLowerCase(Locale.ROOT)));
		return out;
	}

	/** The cards: made again when the list, the category, the search, the sort, the filter or the skins change. */
	private void rebuild(boolean force) {
		Cosmetics c = shown;
		String player = client.playing();
		List<FlintPlayers.Tag> badges = FlintPlayers.owned();
		int badgeKey = badges.size() * 31 + (badges.isEmpty() ? 0 : badges.get(0).ordinal());
		int outfits = player == null ? -1 : Outfits.get().count(player);
		String code = MenuHost.languageCode();
		if (!Objects.equals(code, localeCode)) {
			localeCode = code;
			locale = WardrobeModel.locale(code);
		}
		// Compared field by field every tick: nothing is allocated while nothing changed.
		Object creatorsData = openCreator != null ? storefront : creatorList;
		if (!force && creatorsView == builtCreatorsView && homeView == builtHomeView && creatorsData == builtCreatorsData && catalog == builtCatalog
			&& category == builtCategory && ownedView == builtOwned && query.equals(builtQuery) && sort == builtSort && filter == builtFilter
			&& sameList(c) && skins == builtSkins && badgeKey == builtBadges && outfits == builtOutfits && locale == builtLocale) {
			return;
		}
		builtCreatorsView = creatorsView;
		builtHomeView = homeView;
		builtCreatorsData = creatorsData;
		builtCatalog = catalog;
		builtCategory = category;
		builtOwned = ownedView;
		builtQuery = query;
		builtSort = sort;
		builtFilter = filter;
		builtList = c;
		builtVersion = c == null ? 0 : c.version();
		builtSizes = c == null ? -1 : c.items().size() * 1009 + c.shop().size();
		builtStale = c != null && c.stale();
		builtSkins = skins;
		builtBadges = badgeKey;
		builtOutfits = outfits;
		builtLocale = locale;
		for (Category k : Category.values()) {
			ownedCount[k.ordinal()] = WardrobeModel.count(c, k);
			forSaleCount[k.ordinal()] = WardrobeModel.forSale(c, k);
		}
		ownedTotal = WardrobeModel.ownedTotal(c);
		if (!store && !ownedView && category.main()) {
			ownedView = true;
			builtOwned = true;
		}
		// The collections the select offers: the catalog's, else the home's.
		SocialLink.Catalog cat = catalog;
		SocialLink.StoreHome hm = home;
		List<SocialLink.Collection> cols = cat != null && !cat.collections().isEmpty() ? cat.collections() : hm != null ? hm.collections() : List.of();
		if (!cols.equals(collections)) {
			collections = cols;
			List<String> names = new ArrayList<>();
			names.add("All Collections");
			for (SocialLink.Collection col : cols) {
				names.add(col.title());
			}
			collectionButton.options(List.copyOf(names));
			if (collectionPick > cols.size()) {
				collectionPick = 0;
			}
		}
		java.util.Set<String> inCollection = collectionPick > 0 && collectionPick <= cols.size() ? java.util.Set.copyOf(cols.get(collectionPick - 1).ids()) : null;
		grid.clearChildren();
		List<Entry> entries = new ArrayList<>();
		// The Store lists only what the account doesn't own (what it owns lives in Cosmetics); a page left empty by that says so.
		int ownedHidden = 0;
		SocialLink.Collection homeCol = homeCollection;
		if (store && homeView && homeCol != null) {
			for (String id : homeCol.ids()) {
				Item item = listed(c, id);
				if (item != null && ownsItem(item)) {
					ownedHidden++;
				} else if (item != null) {
					entries.add(Entry.of(item, locale));
				}
			}
		} else if (store && homeView) {
			// Home: the Store's featured items, else its newest eight.
			SocialLink.StoreHome h = home;
			List<Item> featured = new ArrayList<>();
			if (h != null) {
				for (String id : h.featured()) {
					Item item = listed(c, id);
					if (item != null && ownsItem(item)) {
						ownedHidden++;
					} else if (item != null) {
						featured.add(item);
					}
				}
			}
			if (featured.isEmpty()) {
				List<Item> newest = new ArrayList<>(storeItems());
				newest.removeIf(i -> i.unlock() != null);
				int before = newest.size();
				newest.removeIf(this::ownsItem);
				ownedHidden += before - newest.size();
				newest.sort(java.util.Comparator.comparingLong(Item::addedAt).reversed());
				for (Item i : newest.subList(0, Math.min(8, newest.size()))) {
					featured.add(resolve(i));
				}
			}
			for (Item item : featured) {
				entries.add(Entry.of(item, locale));
			}
		} else if (creatorsView) {
			SocialLink.Storefront front = storefront;
			List<Creator> all = creatorList;
			if (openCreator != null && front != null) {
				for (Item raw : storeSorted(front.items())) {
					Item item = resolve(raw);
					if (ownsItem(raw)) {
						ownedHidden++;
					} else if (query.isEmpty() || item.name().toLowerCase(Locale.ROOT).contains(query)) {
						entries.add(Entry.of(item, locale));
					}
				}
			} else if (openCreator == null && all != null) {
				for (Creator cr : all) {
					if (query.isEmpty() || cr.name().toLowerCase(Locale.ROOT).contains(query) || cr.handle().contains(query)) {
						entries.add(Entry.of(cr));
					}
				}
			}
		} else if (store && category.main()) {
			List<Item> kind = new ArrayList<>();
			for (Item i : storeItems()) {
				if (CosmeticKinds.categoryOf(i.kind()) == category && (query.isEmpty() || i.name().toLowerCase(Locale.ROOT).contains(query))
					&& (inCollection == null || inCollection.contains(i.id()))) {
					if (ownsItem(i)) {
						ownedHidden++;
					} else {
						kind.add(resolve(i));
					}
				}
			}
			for (Item item : storeSorted(kind)) {
				entries.add(Entry.of(item, locale));
			}
		} else if (category.main()) {
			for (Item item : WardrobeModel.items(c, category, true, query, sort, filter, this::worn)) {
				if (inCollection != null && !inCollection.contains(item.id())) {
					continue;
				}
				entries.add(Entry.of(item, locale));
			}
		} else if (category == Category.OUTFITS && player != null) {
			for (Outfit o : Outfits.get().of(player)) {
				if (query.isEmpty() || o.name().toLowerCase(Locale.ROOT).contains(query)) {
					entries.add(Entry.of(o));
				}
			}
		} else if (category == Category.SKINS) {
			for (Skin s : skins) {
				entries.add(Entry.of(s));
			}
		} else if (category == Category.BADGES) {
			// Only the marks that are yours: the one Flint gives you (if any) and the Flint mark.
			for (FlintPlayers.Tag t : FlintPlayers.owned()) {
				if (query.isEmpty() || badgeName(t).toLowerCase(Locale.ROOT).contains(query)) {
					entries.add(Entry.of(t));
				}
			}
		}
		ownsAllHere = store && entries.isEmpty() && ownedHidden > 0;
		// The tiles show at once, all together (owner, 1.0.5 round 6: no fade-in, nothing staggered).
		for (Entry e : entries) {
			grid.add(new Card(e));
		}
		if (selectedKey != null) {
			for (Entry e : entries) {
				if (e.key.equals(selectedKey)) {
					selected = e;
				}
			}
		}
		total.set(headerCount(c, player));
		column.invalidate();
		view.invalidate();
		invalidate();
	}

	/** Whether {@code c} lists what the cards were made for (the same list, or one of the same version and sizes). */
	private boolean sameList(@Nullable Cosmetics c) {
		if (c == builtList) {
			return true;
		}
		return c != null && builtList != null && c.version() >= 0 && c.version() == builtVersion && c.stale() == builtStale
			&& c.items().size() * 1009 + c.shop().size() == builtSizes;
	}

	/**
	 * The header's count for the open category: every card it lists and how many are the player's ("6 capes · 4 owned");
	 * just the number for the pages that are all theirs ("2 skins", "1 badge"), nothing for Bodywear.
	 */
	private String headerCount(@Nullable Cosmetics c, @Nullable String player) {
		int all;
		int owned;
		switch (category) {
			case OUTFITS -> all = owned = player == null ? 0 : Outfits.get().of(player).size();
			case SKINS -> all = owned = skins.size();
			case BADGES -> all = owned = FlintPlayers.owned().size();
			default -> {
				owned = WardrobeModel.count(c, category);
				all = ownedView ? owned : WardrobeModel.forSale(c, category);
			}
		}
		String noun = (all == 1 ? category.one : category == Category.SKINS ? "Skins" : category.title).toLowerCase(Locale.ROOT);
		if (ownedView) {
			return owned + " " + noun + " owned";
		}
		if (!category.main()) {
			return all + " " + noun;
		}
		return all + " " + noun + " in the Flint Store";
	}

	static String badgeName(FlintPlayers.Tag t) {
		return switch (t) {
			case DEFAULT -> "Flint";
			case CONTENT_CREATOR -> "Content Creator";
			case STAFF -> "Staff";
			case DEVELOPER -> "Developer";
			case CO_OWNER -> "Co-Owner";
			case OWNER -> "Owner";
			case TRIAL_CREATOR -> "Trial Creator";
			case VIP -> "VIP";
			case SPECIAL -> "Special";
		};
	}

	/** A locked item's card line ({@link Entry#locked}): how a reward unlocks, else its price, else "In the Store"; null when owned. */
	static @Nullable String lockedLine(Item item, Locale locale) {
		if (item.owned()) {
			return null;
		}
		WardrobeModel.Unlock unlock = WardrobeModel.unlock(item);
		if (unlock != null) {
			return unlock.line();
		}
		String price = WardrobeModel.priceText(item, locale);
		return price != null ? price : "In the Store";
	}

	/** One card's subject: an item (owned or the Store's), an outfit, a skin or a badge. */
	static final class Entry {
		final String key;
		final String name;
		final @Nullable Item item;
		final @Nullable Outfit outfit;
		final @Nullable Skin skin;
		final FlintPlayers.@Nullable Tag badge;
		/** A Store creator (its card opens the storefront). */
		@Nullable Creator creator;
		/**
		 * A locked item's line, made once for its card: how a reward unlocks, else its price ("$4.99 · 1615 Merit", the money in
		 * the player's locale), else "In the Store"; null for anything owned.
		 */
		final @Nullable String locked;

		private Entry(String key, String name, @Nullable Item item, @Nullable Outfit outfit, @Nullable Skin skin, FlintPlayers.@Nullable Tag badge,
			@Nullable String locked) {
			this.key = key;
			this.name = name;
			this.item = item;
			this.outfit = outfit;
			this.skin = skin;
			this.badge = badge;
			this.locked = locked;
		}

		private Entry(String key, String name, @Nullable Item item, @Nullable Outfit outfit, @Nullable Skin skin, FlintPlayers.@Nullable Tag badge) {
			this(key, name, item, outfit, skin, badge, null);
		}

		static Entry of(Item i) {
			return of(i, Locale.US);
		}

		static Entry of(Item i, Locale locale) {
			return new Entry("item:" + i.id(), i.name(), i, null, null, null, lockedLine(i, locale));
		}

		static Entry of(Outfit o) {
			return new Entry("outfit:" + o.name() + ":" + o.savedAt(), o.name(), null, o, null, null);
		}

		static Entry of(Skin s) {
			return new Entry("skin:" + s.id(), s.name(), null, null, s, null);
		}

		static Entry of(FlintPlayers.Tag t) {
			return new Entry("badge:" + t.name(), badgeName(t), null, null, null, t);
		}

		static Entry of(Creator c) {
			Entry e = new Entry("creator:" + c.handle(), c.name(), null, null, null, null);
			e.creator = c;
			return e;
		}
	}

	// ---------- layout: Feather's cosmetics window ----------

	/*
	 * Feather's cosmetics window (the web's client cosmetic page, its design pixels: rem × 10): a title row (the logo, the
	 * title, the date and time), the window controls (the category tabs across the top, 64 tall, the open one filled with the
	 * accent and named, the others an icon with a tooltip; the close button on the right), then the content, one block: on
	 * the left the list controls (a select and the search with its clear) over the grid of tiles in their own block, on the
	 * right the preview (its title, the player, the buttons). Smaller windows get the same window, scaled down whole.
	 */
	private static final float WIN_W = 1304;
	private static final float TITLE_H = 64;
	private static final float TITLE_GAP = 24;
	/** Room over the tabs for their tooltips (Feather's 40, less the title row's margin it shares). */
	private static final float TABS_TOP = 24;
	private static final float TABS_H = 64;
	private static final float TABS_GAP = 16;
	private static final float CONTENT_H = 724;
	private static final float CONTENT_PAD = 24;
	private static final float LEFT_W = 806;
	private static final float COL_GAP = 24;
	private static final float PREVIEW_W = 426;
	private static final float TILE_W = 178;
	private static final float TILE_H = 214;
	/** A Cosmetics tile's least width: four to a row in the list's column whatever takes room in it (the scroll bar). */
	private static final float TILE_MIN_W = 160;
	private static final float TILE_GAP_X = 14;
	private static final float TILE_GAP_Y = 12;
	private static final float GRID_PAD = 24;
	private static final float CONTROLS_H = 52;
	private static final float SELECT_H = 40;
	private static final float SELECT_W = 320;
	private static final float CLOSE = 48;
	private static final float TAB_ICON = 30;
	private static final float CHIP_ROW_H = 40;

	/**
	 * The window's parts for a page (layout units): {@code s} its scale (1 at Feather's size, less where the screen is
	 * smaller), its left edge and width, its top, the tabs' and the content block's tops, the content's height, and its two
	 * columns' widths.
	 */
	record Frame(float s, float x, float y, float w, float tabsY, float contentY, float contentH, float leftW, float previewW) {
		/** {@code px} design pixels at this window's scale. */
		float u(float px) {
			return d(px) * s;
		}
	}

	/** The window for a page at ({@code px}, {@code py}), {@code pageW} × {@code pageH}: centred, never larger than Feather's. Pure. */
	static Frame frame(float px, float py, float pageW, float pageH) {
		float edge = Math.min(d(24), Math.min(pageW, pageH) * 0.03F);
		float availW = Math.max(1, pageW - 2 * edge);
		float availH = Math.max(1, pageH - 2 * edge);
		float full = TITLE_H + TITLE_GAP + TABS_TOP + TABS_H + TABS_GAP + CONTENT_H;
		// Feather's size and a tenth more (the owner's reference fills about two thirds of a 1080p screen); smaller where it must.
		float s = Math.min(1.1F, Math.min(availW / d(WIN_W), availH / d(full)));
		float w = d(WIN_W) * s;
		float x = px + (pageW - w) / 2;
		float top = py + (pageH - d(full) * s) / 2;
		float tabsY = top + d(TITLE_H + TITLE_GAP + TABS_TOP) * s;
		float contentY = tabsY + d(TABS_H + TABS_GAP) * s;
		return new Frame(s, x, top, w, tabsY, contentY, d(CONTENT_H) * s, d(LEFT_W) * s, d(PREVIEW_W) * s);
	}

	/** How many tiles a row of the grid holds in {@code f}: Feather's four. Pure. */
	static int tilesPerRow(Frame f) {
		return tilesPerRow(f, f.leftW());
	}

	static int tilesPerRow(Frame f, float gridW) {
		float inner = gridW - 2 * f.u(GRID_PAD);
		// A tile at least 160 design pixels wide (Feather's 178 less a tenth): four to a row with or without the scroll bar
		// (owner, 1.0.5 round 6: the bar took 178 + 14 down to three), never five.
		return Math.max(2, Math.min(4, (int) ((inner + f.u(TILE_GAP_X) + 0.01F) / (f.u(TILE_MIN_W) + f.u(TILE_GAP_X)))));
	}

	private Frame frame = frame(0, 0, 1, 1);
	/** The list controls' row, the owned kinds' row and the grid block's top. */
	private float controlsY;
	private float noticeY;
	private float gridTop;

	/** Store: a storefront's banner over its items (design pixels). */
	private static final float PARTNER_BANNER = 190;
	/** Store: the item page's title row. */
	private static final float ITEM_TITLE = 48;
	private float bannerY;
	private float bannerH;
	/** Where the grid's block is (the whole list column, or Home's featured column beside its banner). */
	private float gridX;
	private float gridW;

	@Override
	protected void layout() {
		Frame f = frame(x, y, w, h);
		frame = f;
		float pad = f.u(CONTENT_PAD);
		bodyY = f.contentY() + pad;
		bodyH = Math.max(0, f.contentH() - 2 * pad);
		centreX = f.x() + pad;
		// Cosmetics: the list and the preview beside it. Store: the list the content's whole width (an item's page splits it).
		centreW = store ? f.w() - 2 * pad : f.leftW();
		loadX = centreX + centreW + f.u(COL_GAP);
		loadW = f.previewW();
		layoutTabs(f);

		float bh = d(Button.H);
		float rowH = Math.max(bh, f.u(CONTROLS_H));
		float selH = Math.min(rowH, Math.max(d(30), f.u(SELECT_H)));
		boolean itemOpen = store && itemPage != null;
		boolean partner = store && creatorsView && openCreator != null;
		boolean storeKind = store && !homeView && !creatorsView;
		boolean storeKinds = !store && category.main();
		boolean skinsPage = !store && category == Category.SKINS;
		boolean controls = !itemOpen && !(store && homeView) && !(!store && category == Category.EMOTES);
		search.setVisible(controls && !skinsPage);
		sortButton.setVisible(false);
		filterButton.setVisible(false);
		collectionButton.setVisible(controls && (storeKinds || storeKind));
		storeSortButton.setVisible(controls && (storeKind || partner));
		boolean split = store && homeView && homeCollection == null && !itemOpen && home != null && !java.util.Objects.requireNonNull(home).banners().isEmpty();
		bannerArea.setVisible(split);
		saveOutfit.setVisible(!store && category == Category.OUTFITS);
		sourceChoice.setVisible(skinsPage);
		skinField.setVisible(skinsPage);
		addSkin.setVisible(skinsPage);
		allCreators.setVisible(false);
		// The emote wheel lives with what is owned: Cosmetics, Emotes.
		wheel.setVisible(!store && category == Category.EMOTES);
		for (Chip chip : chips) {
			chip.setVisible(false);
		}
		chipsH = 0;

		// The back button: just left of the content where there is room, else in its corner.
		boolean backShown = itemOpen || partner || store && homeView && homeCollection != null;
		backButton.setVisible(backShown);
		float bs = Math.max(d(26), f.u(40));
		float outside = f.x() - f.u(56);
		float top = bodyY;
		if (backShown) {
			if (itemOpen) {
				// The item page: in its title row, the name beside it (nothing floating outside the window).
				backButton.setBounds(centreX, bodyY + (f.u(ITEM_TITLE) - bs) / 2 - f.u(6), bs, bs);
			} else if (outside >= x) {
				backButton.setBounds(outside, f.contentY(), bs, bs);
			} else {
				backButton.setBounds(centreX, top, bs, bs);
			}
		}
		// A storefront's banner (its art or its accent, the avatar, the socials) over its controls.
		bannerY = top;
		bannerH = partner ? Math.min(f.u(PARTNER_BANNER), bodyH * 0.32F) : 0;
		top += bannerH + (partner ? f.u(16) : 0);

		controlsY = top;
		float selY = controlsY + (rowH - selH) / 2;
		float left = centreX;
		float tr = centreX + centreW;
		if (partner) {
			// The partner's name leads the row (drawn by the page).
			left += Math.min(centreW * 0.3F, f.u(220));
		}
		if (storeKinds) {
			// Cosmetics: "All Collections", then the search (feather-client-cosmetic-list-controls).
			float sw = Math.min(f.u(SELECT_W), centreW * 0.42F);
			collectionButton.setBounds(left, selY, sw, selH);
			left += sw + f.u(16);
		}
		float right = tr;
		if (storeSortButton.visible()) {
			float sw = Math.min(f.u(SELECT_W), centreW * 0.26F);
			storeSortButton.setBounds(right - sw, selY, sw, selH);
			right -= sw + f.u(12);
		}
		if (storeKind && collectionButton.visible()) {
			float cw = Math.min(f.u(280), centreW * 0.22F);
			collectionButton.setBounds(right - cw, selY, cw, selH);
			right -= cw + f.u(12);
		}
		if (saveOutfit.visible()) {
			float ow = Math.min(saveOutfit.prefWidth(), centreW * 0.4F);
			saveOutfit.setBounds(right - ow, selY, ow, selH);
			right -= ow + f.u(12);
		}
		search.setBounds(left, controlsY, Math.max(d(80), right - left), rowH);
		if (skinsPage) {
			float cw = Math.min(sourceChoice.prefWidth(), centreW * 0.36F);
			sourceChoice.setBounds(centreX, selY, cw, selH);
			float aw = Math.max(d(84), Math.min(addSkin.prefWidth(), centreW * 0.22F));
			addSkin.setBounds(tr - aw, selY, aw, selH);
			float fx = centreX + cw + f.u(12);
			skinField.setBounds(fx, controlsY, Math.max(d(60), tr - aw - f.u(12) - fx), rowH);
		}
		boolean anyControls = search.visible() || skinsPage || saveOutfit.visible();
		float below = anyControls ? controlsY + rowH + f.u(16) : controlsY;
		noticeY = below;
		gridTop = noticeY + noticeHeight();
		float gridBottom = bodyY + bodyH;
		gridX = centreX;
		gridW = centreW;
		if (split) {
			// Home with banners: the banner on the left (16:9), the featured items in a column on its right.
			float bw = centreW * 0.7F;
			float bhh = Math.min(bodyH, bw * 9 / 16);
			bannerArea.setBounds(centreX, gridTop + (gridBottom - gridTop - bhh) / 2, bw, bhh);
			gridX = centreX + bw + f.u(20);
			gridW = centreW - bw - f.u(20);
		}
		view.setBounds(gridX, gridTop + f.u(3), gridW, Math.max(0, gridBottom - gridTop - 2 * f.u(3)));
		column.invalidate();

		// The preview: Cosmetics' right column; the Store's item page (its title row over it).
		loadout.setVisible(!store || itemOpen);
		if (itemOpen) {
			float ty = bodyY + f.u(ITEM_TITLE);
			loadout.setBounds(centreX, ty, centreW, Math.max(0, bodyY + bodyH - ty));
		} else {
			loadout.setBounds(loadX, bodyY, loadW, bodyH);
		}

		float rw = Math.max(d(150), retry.prefWidth());
		float ey = gridTop + Math.min(d(120), Math.max(0, gridBottom - gridTop) / 3);
		retry.setBounds(centreX + (centreW - rw) / 2, ey + d(48), rw, bh);
		float ew = Math.min(centreW - d(16), Math.max(d(180), emptyAction.prefWidth()));
		emptyAction.setBounds(centreX + (centreW - ew) / 2, ey + d(48), ew, bh);
		float sw = Math.min(centreW - d(16), Math.max(d(180), seeOwned.prefWidth()));
		seeOwned.setBounds(centreX + (centreW - sw) / 2, ey + d(48), sw, bh);
	}

	/** The tab padding and gap the tabs were laid out with (narrower where the row is tight). */
	private float tabPad;
	private float tabIcon;
	/** Whether the tabs are icons only (none named, the Flint Store too): the row didn't fit otherwise. */
	private boolean tabsCompact;
	/** The accent pill under the open tab, sliding to the next one over about 150 ms (eased, then still). */
	private float pillX = -1;
	private float pillW;
	private float pillTargetX;
	private float pillTargetW;
	private long pillNanos;

	private void movePill() {
		long now = Clock.nanos();
		float dt = pillNanos == 0 ? 0 : Math.min(100, (now - pillNanos) / 1_000_000.0F);
		pillNanos = now;
		if (pillX < 0 || Kit.reduced()) {
			pillX = pillTargetX;
			pillW = pillTargetW;
			return;
		}
		float a = 1 - (float) Math.exp(-dt / 45.0F);
		pillX += (pillTargetX - pillX) * a;
		pillW += (pillTargetW - pillW) * a;
		if (Math.abs(pillTargetX - pillX) < 0.05F && Math.abs(pillTargetW - pillW) < 0.05F) {
			pillX = pillTargetX;
			pillW = pillTargetW;
		}
	}

	/**
	 * The window controls: the tabs from the left (the Store's kinds, then Owned cosmetics and the game's own pages a little
	 * apart), the Flint Store and the close button on the right. Where they don't all fit, the tabs' padding and gaps narrow,
	 * then the Flint Store keeps only its icon.
	 */
	private void layoutTabs(Frame f) {
		Canvas m = measure();
		float th = f.u(TABS_H);
		float close = f.u(CLOSE);
		float right = f.x() + f.w();
		closeButton.setBounds(right - close, f.tabsY() + (th - close) / 2, close, close);
		right -= close + f.u(16);
		float room = right - f.x();
		float icon = Math.max(d(14), f.u(TAB_ICON));
		float[] pads = {24, 18, 12, 8, 5};
		float[] gaps = {12, 10, 8, 6, 4};
		float pad = f.u(pads[pads.length - 1]);
		float gap = f.u(gaps[gaps.length - 1]);
		boolean storeWords = false;
		boolean fits = false;
		tabsCompact = false;
		fit:
		for (int words = 1; words >= 0; words--) {
			for (int i = 0; i < pads.length; i++) {
				float p = f.u(pads[i]);
				float g = f.u(gaps[i]);
				float need = tabsWidth(m, p, icon, g) + g + (store ? 0 : storeButton.width(m, p, icon, words == 1));
				if (need <= room) {
					pad = p;
					gap = g;
					storeWords = words == 1;
					fits = true;
					break fit;
				}
			}
		}
		if (!fits) {
			// Still too wide (a very small window, a long name): every tab an icon, the icons as large as the row allows.
			tabsCompact = true;
			int n = tabs.size() + (store ? 0 : 1);
			float slot = (room - (n + 1) * gap) / Math.max(1, n);
			icon = Math.max(d(8), Math.min(icon, slot - 2 * pad));
			if (slot - 2 * pad < icon) {
				pad = Math.max(0, (slot - icon) / 2);
			}
		}
		tabPad = pad;
		tabIcon = icon;
		storeButton.words = storeWords;
		storeButton.setVisible(!store);
		float sw = storeButton.width(m, pad, icon, storeWords);
		storeButton.setBounds(right - sw, f.tabsY(), sw, th);
		float tx = f.x();
		for (Tab tab : tabs) {
			if (!store && tab.category == Category.OUTFITS || store && tab.mode == Tab.KIND && tab.category == Category.CAPES) {
				tx += gap;
			}
			float tw = Math.max(d(1), tab.width(m, pad, icon));
			tab.setBounds(tx, f.tabsY(), tw, th);
			if (tab.open()) {
				pillTargetX = tx;
				pillTargetW = tw;
			}
			tx += tw + gap;
		}
	}

	private float tabsWidth(Canvas m, float pad, float icon, float gap) {
		float sum = 2 * gap;
		for (Tab tab : tabs) {
			sum += tab.width(m, pad, icon) + gap;
		}
		return sum;
	}

	private float noticeHeight() {
		return notice.text().isEmpty() ? 0 : notice.height(measure(), centreW - d(16)) + d(12);
	}

	// ---------- drawing ----------

	private final Label dateLabel = new Label(Type.ROW_LABEL, "");
	private final Label timeLabel = new Label(Type.ROW_NOTE, "");
	private long clockMinute = -1;
	private boolean clockDay;
	private @Nullable Entry titleFor;
	private boolean titleCreators;
	private @Nullable Creator titleCreator;
	private boolean titleSet;

	@Override
	protected void paint(Canvas c) {
		shelf.pump();
		who = client.playing();
		epochMillis = System.currentTimeMillis();
		tilesDrawn = 0;
		tilesReady = 0;
		picturesDrawn = 0;
		gridPainted = 0;
		if (!asked) {
			load();
		}
		Cosmetics now = shown;
		long openMillis = (System.nanoTime() - madeAt) / 1_000_000;
		if (!revealed && (itemPage != null || grid.childCount() == 0 && dataIn() || openMillis >= REVEAL_MILLIS)) {
			revealed = true;
		}
		Frame f = frame;
		// Feather's backdrop: black at the top, fading to the game below.
		int x0 = c.px(x);
		int x1 = c.px(x + w);
		int top = c.px(y);
		int bottom = c.px(y + h);
		int band = top + Math.round((bottom - top) * 0.14F);
		// In the theme's own background colour, so the header's words (the theme's text) always read on it.
		c.gradient(x0, top, x1, band, Palette.withAlpha(MenuStyle.BG, 0.94F), Palette.withAlpha(MenuStyle.BG, 0.8F));
		c.gradient(x0, band, x1, bottom, Palette.withAlpha(MenuStyle.BG, 0.8F), Palette.withAlpha(MenuStyle.BG, 0.55F));

		movePill();
		if (store) {
			paintStoreHeader(c, f);
		} else {
			paintTitleRow(c, f, now);
		}

		// The content: one block; the grid in its own.
		float rad = MenuStyle.radius();
		softShadow(c, f.x(), f.contentY(), f.w(), f.contentH(), rad);
		MenuStyle.block(c, f.x(), f.contentY(), f.w(), f.contentH(), rad, 0, 0);
		float gridBottom = bodyY + bodyH;
		boolean itemOpen = store && itemPage != null;
		if (!store && gridBottom - gridTop > 1) {
			MenuStyle.block(c, gridX, gridTop, gridW, gridBottom - gridTop, rad, 0, 0);
		}
		if (bannerH > 0 && openCreator != null) {
			paintPartnerBanner(c, f, openCreator);
		}
		if (itemOpen) {
			paintItemTitle(c, f, java.util.Objects.requireNonNull(itemPage));
		}
		if (!notice.text().isEmpty()) {
			SocialParts.dot(c, centreX + d(4), noticeY + Lines.pitch(c) / 2, d(6), noticeDot);
			notice.paint(c, centreX + d(16), noticeY, centreW - d(16), MenuStyle.SENTENCE_TEXT);
		}
		// Each control's visibility is worked out first and set once: setting one off and on again in a frame would lay the
		// whole page out again every frame.
		boolean showRetry = false;
		boolean showAction = false;
		boolean showOwned = false;
		try {
			if (itemOpen) {
				view.setVisible(false);
				return;
			}
			if (creatorsView) {
				boolean empty = grid.childCount() == 0;
				view.setVisible(!empty);
				if (empty) {
					List<Creator> all = creatorList;
					emptyText(c, creatorsProblem != null ? creatorsProblem
						: creatorsLoading ? (openCreator != null ? "Loading " + openCreator.name() + "…" : "Loading the Flint Store's partners…")
						: !query.isEmpty() ? "Nothing here is called “" + query + "”."
						: openCreator != null ? (ownsAllHere ? "You own everything here." : "Nothing on sale here yet.")
						: all == null ? "Loading the Flint Store's partners…" : !creatorsAvailable ? "Partners are coming to the Flint Store soon." : "No partners yet.");
				}
				return;
			}
			if (store) {
				boolean empty = grid.childCount() == 0;
				view.setVisible(!empty);
				if (!empty && !revealed && openMillis >= 250) {
					// A first open still waiting for the Store (a re-open never waits): one quiet line, then the page, whole.
					emptyText(c, "Loading the Flint Store…");
				}
				if (empty) {
					emptyText(c, now == null && catalog == null ? (problem != null && !loading ? Objects.requireNonNull(problem) : "Loading the Flint Store…")
						: !query.isEmpty() ? "Nothing here is called “" + query + "”."
						: ownsAllHere ? "You own everything here."
						: homeView ? "Nothing featured right now." : "No " + category.title.toLowerCase(Locale.ROOT) + " in the Flint Store yet.");
				}
				return;
			}
			boolean storeLike = category.store() || category == Category.OUTFITS;
			if (storeLike && now == null) {
				view.setVisible(false);
				boolean failed = problem != null && !loading;
				showRetry = failed && link != null;
				emptyText(c, failed ? Objects.requireNonNull(problem) : "Loading your cosmetics…");
				return;
			}
			if (category == Category.SKINS && skins.isEmpty()) {
				view.setVisible(false);
				emptyText(c, skinsLoading ? "Loading your skins…" : skinsProblem != null ? skinsProblem
					: byUrl ? "Paste a skin picture's address above, then Add." : "Type a Minecraft username above, then Add.");
				return;
			}
			boolean empty = grid.childCount() == 0;
			view.setVisible(!empty || category == Category.EMOTES && ownedView);
			if (empty) {
				int action = paintEmpty(c);
				showAction = action == 1;
				showOwned = action == 2;
			}
		} finally {
			retry.setVisible(showRetry);
			emptyAction.setVisible(showAction);
			seeOwned.setVisible(showOwned);
		}
	}

	private final Label storeTitle = new Label(Type.HEADER_TITLE, "");
	private final Label brand = new Label(Type.HEADER_TITLE, "FLINT CLIENT");
	private final Label meritLabel = new Label(Type.PILL, "");
	private long meritShown = Long.MIN_VALUE;
	private @Nullable String storeTitleFor;

	/** The Store's header: the page's name on the left, the Flint mark and FLINT CLIENT in the middle, the Merit balance on the right. */
	private void paintStoreHeader(Canvas c, Frame f) {
		float rowY = f.y();
		float rowH = f.u(TITLE_H);
		float cy = rowY + rowH / 2;
		Creator open = openCreator;
		SocialLink.Collection col = homeCollection;
		String name = homeView && col != null ? col.title().toUpperCase(Locale.ROOT) : homeView ? "FEATURED" : creatorsView ? "PARTNERS"
			: category.title.toUpperCase(Locale.ROOT);
		if (!name.equals(storeTitleFor)) {
			storeTitleFor = name;
			storeTitle.set(name);
		}
		// The page's name on the header row's left (never crowding the tabs below it on a small window).
		float zoom = 1.5F;
		float titleY = cy;
		c.pushZoom(zoom, c.px(f.x()), c.px(titleY));
		try {
			MenuStyle.fitted(c, storeTitle, f.x(), titleY, MenuStyle.WORDMARK, f.w() * 0.28F / zoom);
		} finally {
			c.popOffset();
		}
		// The mark and the name, centred.
		int markH = Math.max(4, c.px(f.u(56)));
		float markW = com.flintclient.client.render.MaskAtlas.markWidth(markH) * (f.u(56) / markH);
		float gap = f.u(18);
		float bw = 1.25F * brand.width(c);
		float lx = f.x() + (f.w() - (markW + gap + bw)) / 2;
		c.mark(c.px(lx), c.px(cy) - markH / 2, markH, 1.0F);
		c.pushZoom(1.25F, c.px(lx + markW + gap), c.px(cy));
		try {
			MenuStyle.text(c, brand, lx + markW + gap, cy, MenuStyle.WORDMARK);
		} finally {
			c.popOffset();
		}
		// The balance, as a chip: shown with the tiles, in the same frame (never a "–" that turns into a number).
		if (!revealed) {
			return;
		}
		long m = merits;
		if (m != meritShown) {
			meritShown = m;
			meritLabel.set(m < 0 ? "–" : String.format(Locale.US, "%,d", m));
		}
		float ch = Math.max(d(24), f.u(TABS_H));
		float icon = Math.max(d(12), f.u(26));
		float cw = f.u(18) + icon + f.u(12) + meritLabel.width(c) + f.u(20);
		float cx = f.x() + f.w() - cw;
		MenuStyle.block(c, cx, cy - ch / 2, cw, ch, MenuStyle.radius(), 0, 0);
		com.flintclient.client.render.MeritIcon.draw(c, c.px(cx + f.u(18) + icon / 2), c.px(cy), Math.max(4, c.px(icon)), 0xFFFFFFFF);
		MenuStyle.text(c, meritLabel, cx + f.u(18) + icon + f.u(12), cy, MenuStyle.TEXT);
	}

	private final Label partnerName = new Label(Type.HEADER_TITLE, "");
	private final Label partnerLinks = new Label(Type.ROW_LABEL, "");
	private final Label partnerInitial = new Label(Type.HEADER_TITLE, "");
	private @Nullable Creator partnerFor;

	/** A storefront's banner (feather-client partner page): its art or its accent, the avatar, the socials; the name by the search. */
	private void paintPartnerBanner(Canvas c, Frame f, Creator cr) {
		if (cr != partnerFor) {
			partnerFor = cr;
			partnerName.set(cr.name().toUpperCase(Locale.ROOT));
			partnerLinks.set(String.join("     ", cr.links()));
			partnerInitial.set(cr.name().isEmpty() ? "" : cr.name().substring(0, 1).toUpperCase(Locale.ROOT));
		}
		float rad = MenuStyle.radius();
		int accent = cr.accent() != 0 ? cr.accent() : MenuStyle.ACCENT;
		Art banner = storeArt(cr.banner());
		if (banner != null) {
			cover(c, banner, centreX, bannerY, centreW, bannerH);
		} else {
			c.gradient(c.px(centreX), c.px(bannerY), c.px(centreX + centreW), c.px(bannerY + bannerH), Palette.withAlpha(accent, 0.55F),
				Palette.withAlpha(accent, 0.12F));
			// No banner art: the partner's name, large, over its colour.
			float zoom = Math.max(1.5F, Math.min(3.2F, bannerH * 0.4F / Math.max(1, Lines.pitch(c))));
			float ncx = centreX + centreW / 2 + f.u(40);
			float ncy = bannerY + bannerH * 0.42F;
			c.pushZoom(zoom, c.px(ncx), c.px(ncy));
			try {
				MenuStyle.centered(c, partnerName, ncx, ncy, 0xFFFFFFFF, (centreW - f.u(200)) / zoom);
			} finally {
				c.popOffset();
			}
		}
		MenuStyle.ring(c, centreX, bannerY, centreW, bannerH, rad, Math.max(1, c.px(d(1))), Palette.withAlpha(MenuStyle.TEXT, 0.12F));
		float as = Math.min(bannerH * 0.5F, f.u(96));
		float ax = centreX + f.u(24);
		float ay = bannerY + bannerH - as - f.u(20);
		avatar(c, cr, partnerInitial, ax, ay, as);
		if (!cr.links().isEmpty()) {
			float lh = f.u(36);
			MenuStyle.box(c, centreX, bannerY + bannerH - lh, centreW, lh, 0, Palette.withAlpha(0xFF000000, 0.45F));
			MenuStyle.centered(c, partnerLinks, centreX + centreW / 2 + as / 2, bannerY + bannerH - lh / 2, 0xFFFFFFFF, centreW - as - f.u(60));
		}
		MenuStyle.fitted(c, partnerName, centreX, controlsY + Math.max(d(Button.H), f.u(CONTROLS_H)) / 2, MenuStyle.TEXT,
			Math.min(centreW * 0.3F, f.u(220)) - f.u(16));
	}

	/** A creator's avatar in a square: its picture, else its initial on its accent. */
	private void avatar(Canvas c, Creator cr, Label initial, float ax, float ay, float size) {
		int accent = cr.accent() != 0 ? cr.accent() : MenuStyle.ACCENT;
		float rad = Math.min(MenuStyle.radius(), size / 4);
		Art art = storeArt(cr.avatar());
		MenuStyle.box(c, ax, ay, size, size, rad, Palette.lerp(accent, 0xFF000000, 0.35F));
		if (art != null) {
			cover(c, art, ax, ay, size, size);
		} else {
			float zoom = Math.max(1, size / d(40));
			c.pushZoom(zoom, c.px(ax + size / 2), c.px(ay + size / 2));
			try {
				MenuStyle.centered(c, initial, ax + size / 2, ay + size / 2, MenuStyle.TEXT, size / zoom);
			} finally {
				c.popOffset();
			}
		}
		MenuStyle.ring(c, ax, ay, size, size, rad, Math.max(1, c.px(d(2))), Palette.withAlpha(MenuStyle.TEXT, 0.85F));
	}

	private final Label itemTitle = new Label(Type.HEADER_TITLE, "");
	private @Nullable Entry itemTitleFor;

	/** The item page's title: its name, big. */
	private void paintItemTitle(Canvas c, Frame f, Entry e) {
		if (e != itemTitleFor) {
			itemTitleFor = e;
			itemTitle.set(e.name.toUpperCase(Locale.ROOT));
		}
		float cy = bodyY + f.u(ITEM_TITLE) / 2 - f.u(6);
		float zoom = 1.5F;
		float tx = backButton.visible() ? backButton.x() + backButton.width() + f.u(16) : centreX;
		c.pushZoom(zoom, c.px(tx), c.px(cy));
		try {
			MenuStyle.fitted(c, itemTitle, tx, cy, MenuStyle.TEXT, (centreX + centreW * 0.6F - tx) / zoom);
		} finally {
			c.popOffset();
		}
	}

	/** Store pictures (avatars, banners) by their art id: asked of the Flint app once, decoded off the game's thread. */
	/** A Store picture on the GPU and its size. */
	record Art(Texture texture, int width, int height) {
	}

	private static final Map<String, Art> STORE_ART = new LinkedHashMap<>(16, 0.75F, true);
	private static final int MAX_STORE_ART = 48;
	private final java.util.Set<String> storeArtAsked = new java.util.HashSet<>();

	private @Nullable Art storeArt(@Nullable String id) {
		if (id == null) {
			return null;
		}
		Art t = STORE_ART.get(id);
		if (t != null || storeArtAsked.contains(id)) {
			return t;
		}
		SocialLink to = link;
		if (to == null) {
			return null;
		}
		storeArtAsked.add(id);
		skinWork(() -> decodeArt(to.storeArt(id)), image -> {
			if (image == null || image.width() <= 0 || image.height() <= 0) {
				return;
			}
			Texture texture = Texture.upload("store/art/" + Integer.toHexString(id.hashCode()), image.width(), image.height(), image.argb(), true);
			STORE_ART.put(id, new Art(texture, image.width(), image.height()));
			while (STORE_ART.size() > MAX_STORE_ART) {
				Map.Entry<String, Art> eldest = STORE_ART.entrySet().iterator().next();
				eldest.getValue().texture().release();
				STORE_ART.remove(eldest.getKey());
			}
		}, code -> {
		});
		return null;
	}

	/** A soft shadow under a panel: three faint rounded layers, a little lower and wider each (the theme's darkest, low alpha). */
	static void softShadow(Canvas c, float x, float y, float w, float h, float rad) {
		for (int i = 1; i <= 3; i++) {
			float g = d(2.5F * i);
			MenuStyle.box(c, x - g / 2, y + g, w + g, h + g / 2, rad + g / 2, Palette.withAlpha(0xFF000000, 0.07F));
		}
	}


	/** A Store picture's pixels: a PNG as the game reads capes, a JPEG (an avatar) through the JDK's reader; null if unreadable. */
	private static CapePng.@Nullable Image decodeArt(SocialLink.StoreArt art) {
		try {
			if ("png".equals(art.type())) {
				return CapePng.decode(art.bytes(), 2048, 2048);
			}
			java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(art.bytes()));
			if (img == null || img.getWidth() > 2048 || img.getHeight() > 2048) {
				return null;
			}
			int[] argb = img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
			return new CapePng.Image(img.getWidth(), img.getHeight(), argb);
		} catch (CapePng.Refused | java.io.IOException | RuntimeException | LinkageError e) {
			return null;
		}
	}

	/** {@code t} filling the box (cropped to its shape, centred). */
	private static void cover(Canvas c, Art t, float bx, float by, float bw, float bh) {
		int tw = Math.max(1, t.width());
		int th = Math.max(1, t.height());
		float boxAspect = bw / Math.max(0.01F, bh);
		int sw = tw;
		int sh = Math.round(tw / boxAspect);
		if (sh > th) {
			sh = th;
			sw = Math.round(th * boxAspect);
		}
		int u = (tw - sw) / 2;
		int v = (th - sh) / 2;
		int x0 = c.px(bx);
		int y0 = c.px(by);
		c.textureRegion(t.texture(), x0, y0, c.px(bx + bw) - x0, c.px(by + bh) - y0, u, v, sw, sh, tw, th, 0xFFFFFFFF);
	}

	/**
	 * The title row (feather-client-window-title): the Flint mark, the title (the selected item's name, as Feather's), the
	 * date and time in a block; on the right, how many there are and whether the list is the Store's last.
	 */
	private void paintTitleRow(Canvas c, Frame f, @Nullable Cosmetics now) {
		float rowY = f.y();
		float rowH = f.u(TITLE_H);
		float cy = rowY + rowH / 2;
		Entry sel = selected;
		if (sel != titleFor || !titleSet || creatorsView != titleCreators || openCreator != titleCreator) {
			titleCreators = creatorsView;
			titleCreator = openCreator;
			titleFor = sel;
			titleSet = true;
			Creator open = openCreator;
			// Cosmetics keeps its title; the selected item's name is in the preview column.
			title.set(store && creatorsView && open != null ? open.name().toUpperCase(Locale.ROOT) : "COSMETICS");
		}
		int markH = Math.max(4, c.px(f.u(48)));
		int markW = com.flintclient.client.render.MaskAtlas.markWidth(markH);
		c.mark(c.px(f.x()), c.px(cy) - markH / 2, markH, 1.0F);
		float tx = f.x() + markW * (f.u(48) / markH) + f.u(24);
		float zoom = 1.5F;
		// The right side first: the player (head and name), the offline note; the title and the clock take what's left.
		float right = f.x() + f.w();
		right = paintPlayerChip(c, f, right, cy) - d(16);
		if (now != null) {
			if (now.stale()) {
				right -= stale.width(c);
				MenuStyle.text(c, stale, right, cy, MenuStyle.WARN_TEXT);
				right -= d(14);
			}

		}
		float clockW = Math.max(f.u(260), Math.max(d(10), f.u(16)) + f.u(22) + dateLabel.width(c) + f.u(12) + timeLabel.width(c) + 2 * f.u(16));
		float titleRoom = Math.max(d(40), right - tx - (clockW + f.u(32)));
		boolean clock = right - tx > clockW + f.u(32) + d(120);
		if (!clock) {
			titleRoom = Math.max(d(40), right - tx);
		}
		float titleW = Math.min(zoom * title.width(c), titleRoom);
		c.pushZoom(zoom, c.px(tx), c.px(cy));
		try {
			MenuStyle.fitted(c, title, tx, cy, MenuStyle.WORDMARK, titleRoom / zoom);
		} finally {
			c.popOffset();
		}
		if (clock) {
			paintClock(c, f, tx + titleW + f.u(32), cy, clockW);
		}
	}

	private final Label playerName = new Label(Type.PILL, "");
	private @Nullable String playerNameFor;

	/** The player's chip at the title row's right (their head and name, as the owner's reference shows); answers its left edge. */
	private float paintPlayerChip(Canvas c, Frame f, float right, float cy) {
		String name;
		try {
			name = com.flintclient.client.platform.Faces.ownName();
		} catch (RuntimeException | LinkageError e) {
			return right;
		}
		if (name == null || name.isEmpty()) {
			return right;
		}
		if (!name.equals(playerNameFor)) {
			playerNameFor = name;
			playerName.set(name.toUpperCase(Locale.ROOT));
		}
		float ch = Math.max(d(26), f.u(TABS_H));
		float head = ch - 2 * f.u(12);
		float cw = f.u(12) + head + f.u(14) + Math.min(playerName.width(c), f.u(220)) + f.u(20);
		float cx = right - cw;
		MenuStyle.block(c, cx, cy - ch / 2, cw, ch, MenuStyle.radius(), 0, 0);
		int hs = Math.max(4, c.px(head));
		try {
			com.flintclient.client.platform.Faces.own(c.frame(), c.px(cx + f.u(12)), c.px(cy) - hs / 2, hs);
		} catch (RuntimeException | LinkageError e) {
			// No face on this Minecraft: the name alone.
		}
		MenuStyle.fitted(c, playerName, cx + f.u(12) + head + f.u(14), cy, MenuStyle.TEXT, f.u(220));
		return cx;
	}

	/** Feather's date and time block: a sun by day or a moon by night, the date, the time (the minute it is). */
	private void paintClock(Canvas c, Frame f, float bx, float cy, float bw) {
		long minute = epochMillis / 60_000L;
		if (minute != clockMinute) {
			clockMinute = minute;
			java.time.LocalDateTime t = java.time.LocalDateTime.now();
			clockDay = t.getHour() >= 6 && t.getHour() < 19;
			dateLabel.set(String.format(Locale.ROOT, "%04d/%02d/%02d", t.getYear(), t.getMonthValue(), t.getDayOfMonth()));
			timeLabel.set(String.format(Locale.ROOT, "%02d:%02d", t.getHour(), t.getMinute()));
		}
		float bh = Math.max(d(24), f.u(40));
		float inner = f.u(16);
		float gs = Math.max(d(10), f.u(16));
		float used = gs + f.u(22) + dateLabel.width(c) + f.u(12) + timeLabel.width(c);
		bw = Math.max(bw, used + 2 * inner);
		MenuStyle.block(c, bx, cy - bh / 2, bw, bh, MenuStyle.radius(), 0, 0);
		float sx = bx + Math.max(inner, (bw - used) / 2);
		glyph(c, clockDay ? SUN : MOON, sx + gs / 2, cy, gs, MenuStyle.TEXT);
		sx += gs + f.u(22);
		MenuStyle.text(c, dateLabel, sx, cy, MenuStyle.TEXT);
		sx += dateLabel.width(c) + f.u(12);
		MenuStyle.fitted(c, timeLabel, sx, cy, MenuStyle.SENTENCE_TEXT, Math.max(d(10), bx + bw - inner - sx));
	}

	/** The empty list's words; which button goes under them: 1 "Open the Flint Store", 2 "See Owned cosmetics", 0 none. */
	private int paintEmpty(Canvas c) {
		String many = category.title.toLowerCase(Locale.ROOT);
		if (!query.isEmpty()) {
			emptyText(c, "Nothing here is called “" + query + "”.");
			return 0;
		}
		if (category == Category.OUTFITS) {
			emptyText(c, "No outfits yet. Save what you're wearing to switch back in one click.");
			return 0;
		}
		if (ownedView) {
			if (category == Category.EMOTES) {
				// Under the wheel.
				emptyLine.set(filter == Filter.ANIMATED ? "No animated emotes here." : "You don't own any emotes yet.");
				MenuStyle.centered(c, emptyLine, centreX + centreW / 2, grid.y() + d(24), MenuStyle.NEUTRAL, centreW - d(24));
				return 0;
			}
			emptyText(c, filter == Filter.ANIMATED ? "No animated " + many + " yet." : "No cosmetics yet");
			return filter == Filter.ANIMATED ? 0 : 1;
		}
		if (filter == Filter.ANIMATED) {
			emptyText(c, "No animated " + many + " to get here.");
			return 0;
		}
		if (ownedCount[category.ordinal()] > 0) {
			// Everything the Store has of it is the player's: it is all under Owned cosmetics.
			emptyText(c, category.one.equals(category.title) ? "You own all the " + many + "." : "You own every " + category.one.toLowerCase(Locale.ROOT) + ".");
			return 2;
		}
		emptyText(c, "No " + many + " yet.");
		return 1;
	}

	/** An empty list's one quiet line. */
	private void emptyText(Canvas c, String text) {
		emptyLine.set(text);
		float ey = view.y() + Math.min(d(120), view.height() / 3);
		int glyph = store && creatorsView ? STAR : store ? GEM : category.main() || category == Category.OUTFITS || category == Category.SKINS
			|| category == Category.BADGES ? icon(category) : GEM;
		float gs = d(30);
		MenuStyle.box(c, centreX + centreW / 2 - gs, ey - d(30) - gs, 2 * gs, 2 * gs, gs, Palette.withAlpha(MenuStyle.TEXT, 0.05F));
		glyph(c, glyph, centreX + centreW / 2, ey - d(30), gs * 0.9F, Palette.withAlpha(MenuStyle.SENTENCE_TEXT, 0.75F));
		ey += d(16);
		MenuStyle.centered(c, emptyLine, centreX + centreW / 2, ey, MenuStyle.NEUTRAL, centreW - d(24));
	}

	/** Frames drawn since the window was made, until its first complete one (then -1: logged). */
	private int openFrames;

	/**
	 * Each frame from the window's making to its first complete one (the data in, the grid shown, every tile on screen with its
	 * picture), one log line each, then that frame: the proof a page opens whole, never a tile at a time.
	 */
	private void logOpening() {
		if (openFrames < 0) {
			return;
		}
		openFrames++;
		long ms = (System.nanoTime() - madeAt) / 1_000_000;
		boolean data = dataIn();
		boolean complete = revealed && data && tilesDrawn == tilesReady && (gridPainted > 0 || grid.childCount() == 0);
		String what = store ? "Flint Store" : "Cosmetics";
		if (complete) {
			com.flintclient.client.FlintLog.LOGGER.info(
				"Flint wardrobe: {} open, first complete frame is frame {} at {} ms ({} tiles drawn, {} ready; memo {}; grid {})", what, openFrames,
				ms, tilesDrawn, tilesReady, fromMemo, grid.childCount());
			openFrames = -1;
			return;
		}
		if (openFrames <= 400) {
			com.flintclient.client.FlintLog.LOGGER.info(
				"Flint wardrobe: {} open, frame {} at {} ms: data {} (list {}, catalog {}, home {}, wallet {}), grid shown {}, {} tiles drawn, {} ready",
				what, openFrames, ms, data, shown != null, catalogIn, homeIn, walletIn, revealed, tilesDrawn, tilesReady);
		}
	}

	/** The grid size last logged (a list of a new size logs how many of its tiles one frame draws). */
	private int gridLogged = -1;

	@Override
	protected void paintOver(Canvas c) {
		if (grid.childCount() != gridLogged && gridPainted > 0) {
			gridLogged = grid.childCount();
			picturesPeak = 0;
			com.flintclient.client.FlintLog.LOGGER.info("Flint wardrobe: a grid of {} tiles, {} drawn this frame (the visible rows)", gridLogged, gridPainted);
		}
		if (picturesDrawn > picturesPeak && picturesDrawn >= 50 && (picturesPeak < 50 || picturesDrawn >= picturesPeak + 10)) {
			com.flintclient.client.FlintLog.LOGGER.info("Flint wardrobe: {} item pictures on screen in one frame (a grid of {})", picturesDrawn, grid.childCount());
		}
		picturesPeak = Math.max(picturesPeak, picturesDrawn);
		logOpening();
		if (!readyLogged && tilesDrawn > 0 && tilesReady == tilesDrawn) {
			readyLogged = true;
			com.flintclient.client.FlintLog.LOGGER.info("Flint wardrobe: {} cards on screen all showing {} ms after opening ({})", tilesDrawn,
				(System.nanoTime() - madeAt) / 1_000_000, shelf.describe());
		}
	}

	// ---------- the window controls (Feather's tabs) ----------

	private static final int LOCK_OPEN = 0xF3C1;
	private static final int HOUSE = 0xF015;
	private static final int STAR = 0xF005;
	private static final int CHECKBOX = 0xF14A;
	private static final int SQUARE = 0xF0C8;
	private static final int SUN = 0xF185;
	private static final int MOON = 0xF186;
	private static final int XMARK = 0xF00D;
	private static final int GEM = 0xF3A5;
	private static final int CARET = 0xF0D7;
	private static final int TURN_LEFT = 0xF2EA;
	private static final int TURN_RIGHT = 0xF2F9;

	/**
	 * One tab (feather-client-window-control): a block 64 tall, its icon; the open one filled with the accent and named
	 * (with how many), the others named in their tooltip. A Store kind lists what the account doesn't own yet; Owned
	 * cosmetics everything it owns, its kinds as a second row of tabs; then Outfits, Skin Changer and Badges.
	 */
	private final class Tab extends Pressable {
		static final int KIND = 0;
		static final int HOME = 1;
		static final int PARTNERS = 2;
		final Category category;
		final int mode;
		private final Label label;
		private final Label count = new Label(Type.COUNT, "");
		private int countShown = Integer.MIN_VALUE;
		private float on = -1;

		Tab(Category category, int mode) {
			super(null);
			this.category = category;
			this.mode = mode;
			this.label = new Label(Type.BUTTON, words().toUpperCase(Locale.ROOT));
			setAction(() -> {
				if (mode == HOME) {
					showHome();
				} else if (mode == PARTNERS) {
					showCreators(null);
				} else {
					show(category, !store && category.main());
				}
			});
			name(words());
		}

		private String words() {
			return mode == HOME ? "Home" : mode == PARTNERS ? "Partners" : category == Category.SKINS ? "Skin Changer" : category.title;
		}

		private boolean open() {
			if (mode == HOME) {
				return homeView && itemPage == null;
			}
			if (mode == PARTNERS) {
				return creatorsView && !homeView;
			}
			return !creatorsView && !homeView && WardrobePage.this.category == category;
		}

		private int n() {
			if (mode == HOME) {
				return 0;
			}
			if (mode == PARTNERS) {
				List<Creator> all = creatorList;
				return all == null ? 0 : all.size();
			}
			return switch (category) {
				case OUTFITS -> {
					String p = client.playing();
					yield p == null ? 0 : Outfits.get().count(p);
				}
				case SKINS -> skins.size();
				case BADGES -> FlintPlayers.owned().size();
				default -> store ? storeCount(category) : ownedCount[category.ordinal()];
			};
		}

		private void counted() {
			int n = n();
			if (n != countShown) {
				countShown = n;
				count.set(String.valueOf(n));
				String w = words();
				tooltip(mode == HOME ? "Featured" : mode == PARTNERS ? "Partners: the Flint Store's creators"
					: category.main() ? w + (store ? " in the Flint Store · " : " you own · ") + n : w);
				invalidate();
			}
		}

		/** Its width with {@code pad} each side of a {@code icon} icon: the open one in Cosmetics with its name and count. */
		float width(Canvas m, float pad, float icon) {
			counted();
			if (!open() || store || tabsCompact) {
				return 2 * pad + icon;
			}
			return 2 * pad + icon + frame.u(12) + label.width(m) + frame.u(10) + count.width(m);
		}

		@Override
		public String narration() {
			return accessibleName() + (mode == KIND ? ", " + n() : "") + (open() ? ", open" : "");
		}

		@Override
		protected void paint(Canvas c) {
			counted();
			boolean open = open();
			float rad = MenuStyle.radius();
			// The accent is the sliding pill: how much of it is over this tab is how open it looks.
			float over = Math.max(0, Math.min(x + w, pillX + pillW) - Math.max(x, pillX)) / Math.max(1, w);
			on = pillX < 0 ? (open ? 1 : 0) : Math.min(1, over);
			MenuStyle.block(c, x, y, w, h, rad, hover * (1 - on), 0);
			int x0 = c.px(x);
			int y0 = c.px(y);
			int x1 = c.px(x + w);
			int y1 = c.px(y + h);
			// Never a scissor of no size (a tab can be 0 pixels wide for a frame while the window resizes).
			if (over > 0.001F && x1 > x0 && y1 > y0) {
				c.pushClip(x0, y0, x1, y1);
				try {
					MenuStyle.box(c, pillX, y, pillW, h, rad, MenuStyle.ACCENT);
				} finally {
					c.popClip();
				}
			}
			MenuStyle.pressed(c, x, y, w, h, rad, press);
			int ink = Palette.lerp(Palette.lerp(Palette.withAlpha(MenuStyle.TEXT, 0.75F), MenuStyle.TEXT, hover), MenuStyle.ON_ACCENT, on);
			float icon = tabIcon;
			boolean named = open && !store && !tabsCompact;
			float ix = named ? x + tabPad : x + (w - icon) / 2;
			int glyph = mode == HOME ? HOUSE : mode == PARTNERS ? STAR : icon(category);
			glyph(c, glyph, ix + icon / 2, y + h / 2, icon * 0.86F, ink);
			if (named) {
				float lx = ix + icon + frame.u(12);
				float room = x + w - tabPad - lx;
				MenuStyle.fitted(c, label, lx, y + h / 2, ink, Math.max(d(8), room - count.width(c) - frame.u(10)));
				MenuStyle.text(c, count, x + w - tabPad - count.width(c), y + h / 2, Palette.withAlpha(ink, 0.7F));
			}
			if (!store && mode == KIND && wornDot(category)) {
				SocialParts.dot(c, x + w - d(9), y + d(9), d(5), open ? MenuStyle.ON_ACCENT : MenuStyle.SUCCESS_TEXT);
			}
			MenuStyle.focusRing(c, x, y, w, h, rad, focus);
		}
	}

	/** The Flint Store, at the tabs' right: its icon and name while they fit, else its icon (the name in the tooltip). */
	private final class StoreButton extends Pressable {
		private final Label label = new Label(Type.BUTTON, "FLINT STORE");
		boolean words = true;

		StoreButton() {
			super(null);
			setAction(() -> com.flintclient.client.ui.FlintScreens.openStore(screen));
			name("Flint Store");
			tooltip("Get more cosmetics in the Flint Store");
		}

		float width(Canvas m, float pad, float icon, boolean withWords) {
			return 2 * pad + icon + (withWords ? frame.u(12) + label.width(m) : 0);
		}

		@Override
		protected void paint(Canvas c) {
			float rad = MenuStyle.radius();
			MenuStyle.block(c, x, y, w, h, rad, hover, 0);
			MenuStyle.pressed(c, x, y, w, h, rad, press);
			int ink = Palette.lerp(MenuStyle.SENTENCE_TEXT, MenuStyle.TEXT, hover);
			float icon = tabIcon;
			float ix = words ? x + tabPad : x + (w - icon) / 2;
			glyph(c, GEM, ix + icon / 2, y + h / 2, icon * 0.8F, Palette.lerp(MenuStyle.ACCENT, MenuStyle.ACCENT_HOVER, hover));
			if (words) {
				float lx = ix + icon + frame.u(12);
				MenuStyle.fitted(c, label, lx, y + h / 2, ink, Math.max(d(8), x + w - tabPad - lx));
			}
			MenuStyle.focusRing(c, x, y, w, h, rad, focus);
		}
	}

	/** Store Home's banner: the Store's banners in turn (every rotateMs), dots to pick one; a click opens what it links. */
	private final class BannerArea extends Pressable {
		private int shownIndex;
		private int lastIndex = -1;
		private long switchedAt;
		private long since = -1;
		private final Label caption = new Label(Type.SECTION_TITLE, "");
		private @Nullable String captionFor;

		BannerArea() {
			super(null);
			setAction(this::opened);
			name("Featured banner");
		}

		private SocialLink.@Nullable Banner current() {
			SocialLink.StoreHome h = home;
			if (h == null || h.banners().isEmpty()) {
				return null;
			}
			long now = Clock.millis();
			if (since < 0) {
				since = now;
			}
			if (hover < 0.5F && now - since >= h.rotateMillis()) {
				lastIndex = shownIndex;
				switchedAt = now;
				shownIndex = (shownIndex + 1) % h.banners().size();
				since = now;
			}
			return h.banners().get(Math.min(shownIndex, h.banners().size() - 1));
		}

		private void opened() {
			SocialLink.Banner b = current();
			if (b == null) {
				return;
			}
			if (b.collection() != null) {
				for (SocialLink.Collection col : collections) {
					if (col.slug().equals(b.collection())) {
						homeCollection = col;
						rebuild(true);
						view.scrollToTop();
						WardrobePage.this.invalidate();
						return;
					}
				}
			}
			if (b.item() != null) {
				Item item = listed(shown, b.item());
				if (item != null) {
					openItem(Entry.of(item, locale));
					WardrobePage.this.invalidate();
					return;
				}
			}
			if (b.url() != null) {
				openLink.accept(b.url());
			}
		}

		@Override
		protected void paint(Canvas c) {
			SocialLink.Banner b = current();
			if (b == null) {
				return;
			}
			float rad = MenuStyle.radius();
			softShadow(c, x, y, w, h, rad);
			Art art = storeArt(b.art());
			// Turning: the last banner under the new one, which fades in over 180 ms.
			SocialLink.StoreHome hmPrev = home;
			float k = MenuStyle.appear(switchedAt, 180);
			if (k < 1 && lastIndex >= 0 && hmPrev != null && lastIndex < hmPrev.banners().size()) {
				Art prev = storeArt(hmPrev.banners().get(lastIndex).art());
				if (prev != null) {
					cover(c, prev, x, y, w, h);
				}
			}
			float before = c.opacity();
			if (k < 1) {
				c.setOpacity(before * k);
			}
			if (art != null) {
				cover(c, art, x, y, w, h);
				c.setOpacity(before);
			} else {
				c.setOpacity(before);
				MenuStyle.box(c, x, y, w, h, rad, Palette.withAlpha(MenuStyle.ACCENT, 0.18F));
				if (!b.title().equals(captionFor)) {
					captionFor = b.title();
					caption.set(b.title().toUpperCase(Locale.ROOT));
				}
				MenuStyle.centered(c, caption, x + w / 2, y + h / 2, MenuStyle.TEXT, w - d(24));
			}
			MenuStyle.ring(c, x, y, w, h, rad, Math.max(1, c.px(d(1))), Palette.withAlpha(MenuStyle.TEXT, 0.1F + 0.25F * hover));
			SocialLink.StoreHome hm = home;
			int n = hm == null ? 0 : hm.banners().size();
			if (n > 1) {
				float ds = d(7);
				float gap = d(8);
				float total = n * ds + (n - 1) * gap;
				float dx = x + (w - total) / 2;
				for (int i = 0; i < n; i++) {
					MenuStyle.box(c, dx + i * (ds + gap), y + h - d(16), ds, ds, ds / 2, i == shownIndex ? MenuStyle.TEXT : Palette.withAlpha(MenuStyle.TEXT, 0.35F));
				}
			}
			MenuStyle.focusRing(c, x, y, w, h, rad, focus);
		}
	}

	/** Feather's close button: 48 square, a fine light edge, the cross. */
	private final class CloseButton extends Pressable {
		CloseButton() {
			super(null);
			setAction(screen::closeWindow);
			name("Close");
			tooltip("Close");
		}

		@Override
		protected void paint(Canvas c) {
			float rad = MenuStyle.radius();
			MenuStyle.block(c, x, y, w, h, rad, hover, 0);
			MenuStyle.pressed(c, x, y, w, h, rad, press);
			MenuStyle.ring(c, x, y, w, h, rad, Math.max(1, c.px(d(1))), Palette.withAlpha(MenuStyle.TEXT, 0.28F + 0.4F * hover));
			glyph(c, XMARK, x + w / 2, y + h / 2, h * 0.46F, Palette.lerp(MenuStyle.SENTENCE_TEXT, MenuStyle.TEXT, hover));
			MenuStyle.focusRing(c, x, y, w, h, rad, focus);
		}
	}

	/** Whether something of {@code category} is worn (a tab's green dot); the emote wheel counts when it has any. */
	private boolean wornDot(Category category) {
		if (category == Category.EMOTES) {
			List<String> wheelNow = wheelNow();
			if (wheelNow != null) {
				for (int i = 0; i < wheelNow.size(); i++) {
					if (!wheelNow.get(i).isEmpty()) {
						return true;
					}
				}
			}
			return false;
		}
		return category.main() && WardrobeModel.wearsAny(shown, category, wearing);
	}

	/**
	 * Lays Owned cosmetics' kinds out from ({@code x}, {@code y}) as a row of tabs {@code width} wide: each named with its count
	 * when they all fit, else the open one named and the others their icon and count (named in their tooltips), wrapping
	 * only when even those don't fit. Answers the height they take.
	 */
	private float layoutChips(float x, float y, float width) {
		Canvas m = measure();
		float gap = frame.u(8);
		float full = -gap;
		for (Chip chip : chips) {
			full += chip.width(m, false) + gap;
		}
		boolean compact = full > width;
		float cx = x;
		float cy = y;
		float h = Math.max(d(26), frame.u(CHIP_ROW_H));
		for (Chip chip : chips) {
			chip.compact = compact && !chip.open();
			float cw = chip.width(m, chip.compact);
			if (cx > x && cx + cw > x + width) {
				cx = x;
				cy += h + gap;
			}
			chip.setBounds(cx, cy, cw, h);
			cx += cw + gap;
		}
		return cy + h - y;
	}

	/** One kind in Owned cosmetics, a smaller tab: its icon, name and owned count; the open one in the accent, one owning nothing dimmed. */
	private final class Chip extends Pressable {
		final Category category;
		private final Label name;
		private final Label count = new Label(Type.COUNT, "");
		private int countShown = Integer.MIN_VALUE;
		boolean compact;
		private float on = -1;

		Chip(Category category) {
			super(null);
			this.category = category;
			this.name = new Label(Type.SEGMENT, category.title.toUpperCase(Locale.ROOT));
			setAction(() -> show(category, true));
			name("Owned " + category.title.toLowerCase(Locale.ROOT));
			tooltip(category.title);
		}

		boolean open() {
			return ownedView && !creatorsView && WardrobePage.this.category == category;
		}

		float width(Canvas m, boolean small) {
			int n = ownedCount[category.ordinal()];
			if (n != countShown) {
				countShown = n;
				count.set(String.valueOf(n));
			}
			float pad = frame.u(14);
			float icon = Math.max(d(10), frame.u(16));
			return pad + icon + (small ? 0 : frame.u(8) + name.width(m)) + frame.u(8) + count.width(m) + pad;
		}

		@Override
		public String narration() {
			return accessibleName() + ", " + ownedCount[category.ordinal()] + (on > 0.5F ? ", open" : "");
		}

		@Override
		protected void paint(Canvas c) {
			boolean open = open();
			on = MenuStyle.ease(on, open);
			int n = ownedCount[category.ordinal()];
			if (n != countShown) {
				countShown = n;
				count.set(String.valueOf(n));
				invalidate();
			}
			float rad = Math.min(MenuStyle.radius(), h / 2);
			MenuStyle.block(c, x, y, w, h, rad, hover * (1 - on), on > 0.995F ? 1 : on);
			MenuStyle.pressed(c, x, y, w, h, rad, press);
			int ink = Palette.lerp(n == 0 ? Palette.withAlpha(MenuStyle.NEUTRAL, 0.6F) : Palette.lerp(MenuStyle.SENTENCE_TEXT, MenuStyle.TEXT, hover),
				MenuStyle.ON_ACCENT, on);
			float pad = frame.u(14);
			float icon = Math.max(d(10), frame.u(16));
			glyph(c, icon(category), x + pad + icon / 2, y + h / 2, icon * 0.85F, ink);
			float tx = x + pad + icon + frame.u(8);
			if (!compact) {
				MenuStyle.text(c, name, tx, y + h / 2, ink);
				tx += name.width(c) + frame.u(8);
			}
			MenuStyle.text(c, count, tx, y + h / 2, Palette.withAlpha(ink, on > 0.5F ? 0.8F : 0.65F));
			if (wornDot(category)) {
				SocialParts.dot(c, x + w - d(6), y + d(6), d(5), on > 0.5F ? MenuStyle.ON_ACCENT : MenuStyle.SUCCESS_TEXT);
			}
			MenuStyle.focusRing(c, x, y, w, h, rad, focus);
		}
	}

	// ---------- the tiles ----------

	/** A tile's width in window pixels at Feather's size (General › Menu size scales it). */
	static int cardPx() {
		return Math.round(TILE_W * MenuStyle.menuZoom());
	}

	/** Whether every tile has a line more for its price ("$5.94", then "1615 Merit"): the grid stays even. Set by the grid's layout. */
	private boolean pricesWrap;

	/**
	 * Feather's grid (feather-client-cosmetic-list): 24 in from the block's edges, tiles 178 × 214 with 14 between them across
	 * and 12 down, four to a row, the row shared out.
	 */
	/**
	 * The Store's tiles: an item's (its kind pages, Home, a storefront) a little taller than wide-and-short, the item centred
	 * over its name and price; a partner's card wide.
	 */
	private static final float STORE_TILE_W = 410;
	private static final float STORE_TILE_H = 300;
	private static final float PARTNER_TILE_H = 228;

	/** The Store's tiles to a row for a row {@code px} window pixels wide: four at 1080p (owner, 1.0.5 round 6), then 3, 2, 1. Pure. */
	static int storePerRow(int px) {
		return px >= 1000 ? 4 : px >= 720 ? 3 : px >= 440 ? 2 : 1;
	}

	private final class Grid extends Node {
		private int per(float width) {
			if (!store) {
				return tilesPerRow(frame, width);
			}
			if (bannerArea.visible()) {
				return 1;
			}
			// By the row's width in window pixels, so a small window gets fewer tiles: every page four to a row at 1080p.
			return storePerRow(measure().px(width - 2 * frame.u(GRID_PAD)));
		}

		private float tileW(float width, int per) {
			return Math.max(d(40), (width - 2 * frame.u(GRID_PAD) - (per - 1) * frame.u(TILE_GAP_X)) / per);
		}

		private float tileH(float tw) {
			if (!store) {
				return tw * TILE_H / TILE_W;
			}
			return tw * (creatorsView && openCreator == null ? PARTNER_TILE_H : STORE_TILE_H) / STORE_TILE_W;
		}

		/** Whether a tile this wide has a price that doesn't fit one line: every tile then gets a line more. Layout only. */
		private boolean wraps(float tw) {
			float textW = tw - 2 * frame.u(12);
			Canvas m = measure();
			for (int i = 0; i < childCount(); i++) {
				if (child(i) instanceof Card card && card.priceWraps(m, textW)) {
					return true;
				}
			}
			return false;
		}

		@Override
		public float prefHeight(float width) {
			int n = childCount();
			if (n == 0) {
				return category == Category.EMOTES ? d(48) : 0;
			}
			int per = per(width);
			int rowsN = (n + per - 1) / per;
			float th = tileH(tileW(width, per));
			return 2 * frame.u(GRID_PAD) + rowsN * th + Math.max(0, rowsN - 1) * frame.u(TILE_GAP_Y);
		}

		/** The rows as last laid out: tiles to a row, a row's pitch (its height and the gap under it), the first row's top inset. */
		private int laidPer;
		private float laidPitch;
		private float laidPad;

		@Override
		protected void layout() {
			int per = per(w);
			float tw = tileW(w, per);
			float th = tileH(tw);
			pricesWrap = wraps(tw);
			float pad = frame.u(GRID_PAD);
			laidPer = per;
			laidPitch = th + frame.u(TILE_GAP_Y);
			laidPad = pad;
			for (int i = 0; i < childCount(); i++) {
				child(i).setBounds(x + pad + (i % per) * (tw + frame.u(TILE_GAP_X)), y + pad + i / per * laidPitch, tw, th);
			}
		}

		/**
		 * Only the rows in the scroll view's window are drawn (a row more each side for the hover lift and the fade-in): 200
		 * items cost what a screenful does.
		 */
		@Override
		protected void paintChildren(Canvas c) {
			int n = childCount();
			if (n == 0 || laidPer <= 0 || laidPitch <= 0) {
				if (n == 0 || revealed) {
					super.paintChildren(c);
				}
				return;
			}
			float origin = y + laidPad;
			int first = Math.max(0, (int) Math.floor((view.y() - origin) / laidPitch) - 1);
			int last = (int) Math.floor((view.bottom() - origin) / laidPitch) + 1;
			int from = Math.min(n, first * laidPer);
			int to = Math.min(n, Math.max(from, (last + 1) * laidPer));
			if (!revealed && !reveal(from, to)) {
				// Not yet: the tiles' pictures are asked for, nothing is drawn (the page shows once, whole).
				gridPainted = 0;
				return;
			}
			for (int i = from; i < to; i++) {
				paintChild(c, child(i));
			}
			gridPainted = to - from;
		}

		/**
		 * Whether the grid shows from this frame: its data is in and every tile from {@code from} to {@code to} (those on screen)
		 * has its picture ready, or {@link #REVEAL_MILLIS} passed since the window was made. Asks for the pictures meanwhile.
		 */
		private boolean reveal(int from, int to) {
			boolean late = (System.nanoTime() - madeAt) / 1_000_000 >= REVEAL_MILLIS;
			if (!dataIn() && !late) {
				return false;
			}
			boolean ready = true;
			for (int i = from; i < to; i++) {
				if (child(i) instanceof Card card && card.onScreen()) {
					ready &= card.warm();
				}
			}
			if (ready || late) {
				revealed = true;
			}
			return revealed;
		}
	}

	/** Fourteen days: an item the Store added within them wears Feather's NEW! label. */
	private static final long NEW_MILLIS = 14L * 24 * 60 * 60 * 1000;

	/** Whether {@code item} is new in the Store (added within {@link #NEW_MILLIS}; seconds or milliseconds alike). */
	private boolean isNew(@Nullable Item item) {
		if (item == null || item.addedAt() <= 0) {
			return false;
		}
		long added = item.addedAt() < 100_000_000_000L ? item.addedAt() * 1000 : item.addedAt();
		return epochMillis - added >= 0 && epochMillis - added < NEW_MILLIS;
	}

	/**
	 * One tile (feather-client-cosmetic-item): a block; the picture over it; the lock (open in green for what is the
	 * account's, closed in grey for the Store's), the NEW! label on its top edge; the name and one quiet line (its price,
	 * or Equipped in green). Equipped: Feather's green ring and tint; selected: the accent ring.
	 */
	private final class Card extends Pressable {
		final Entry entry;
		private final String shelfKey;
		private final Label nameLine;
		private final Label state = new Label(Type.PILL_NOTE, "");
		private final Label newLabel = new Label(Type.BADGE, "NEW");
		/** An outfit's "3 items", made once. */
		private final String outfitLine;
		/** A creator's "12 items", made once. */
		private final String outfitLineCreator;
		/** A locked item's price in two parts, for a tile too narrow for it on one line ("$5.94", "1615 Merit"); empty when it has no two. */
		private final Label money = new Label(Type.CAPTION, "");
		private final Label merit = new Label(Type.CAPTION, "");
		private float wrapFor = -1;
		private boolean wraps;
		private float pick = -1;
		private @Nullable String stateShown;
		private float lift = -1;
		/** A creator's initial, for a creator with no item to show. */
		private final Label initial;

		Card(Entry entry) {
			super(null);
			this.entry = entry;
			long n = entry.outfit == null ? 0 : entry.outfit.slots().values().stream().filter(v -> !v.isEmpty()).count();
			this.outfitLine = n == 1 ? "1 item" : n + " items";
			String locked = entry.locked;
			int dot = locked == null || entry.item == null || WardrobeModel.unlock(entry.item) != null ? -1 : locked.indexOf(" · ");
			if (dot > 0) {
				money.set(locked.substring(0, dot));
				merit.set(locked.substring(dot + 3));
			}
			this.shelfKey = entry.item == null ? "" : CosmeticShelf.key(entry.item);
			this.nameLine = new Label(Type.ROW_LABEL, entry.name);
			Creator cr = entry.creator;
			this.initial = new Label(Type.HEADER_TITLE, cr == null || cr.name().isEmpty() ? "" : cr.name().substring(0, 1).toUpperCase(Locale.ROOT));
			if (cr != null) {
				long count = cr.items();
				outfitLineCreator = count == 1 ? "1 item" : count + " items";
			} else {
				outfitLineCreator = "";
			}
			setAction(() -> select(entry));
			name(entry.name);
		}

		private boolean worn() {
			if (entry.item != null) {
				return WardrobePage.this.worn(entry.item);
			}
			if (entry.badge != null) {
				return entry.badge == FlintPlayers.worn();
			}
			Texture applied = applied();
			return entry.skin != null && applied != null && applied == SKIN_TEXTURES.get(entry.skin.id());
		}

		private boolean locked() {
			return entry.item != null && !entry.item.owned();
		}

		@Override
		public String narration() {
			return withReason(accessibleName() + (worn() ? ", equipped" : locked() ? ", locked" : "") + (entry.key.equals(selectedKey) ? ", selected" : ""));
		}

		private boolean onScreen() {
			return y + h > view.y() && y < view.bottom();
		}

		@Override
		protected void focusChanged(boolean focused) {
			if (focused && keyboardFocused() && !entry.key.equals(selectedKey)) {
				select(entry, false);
			}
		}

		@Override
		public boolean keyDown(com.flintclient.client.platform.KeyInput event) {
			if (event.isSelection() && entry.key.equals(selectedKey)) {
				press = 1.0F;
				primary();
				return true;
			}
			return super.keyDown(event);
		}

		@Override
		protected void paint(Canvas c) {
			if (!onScreen()) {
				return;
			}
			// Shown whole from the first frame; lifting a little under the pointer (2 design pixels, eased).
			lift = MenuStyle.ease(lift, hover > 0.5F || focus > 0.5F);
			int dy = Math.round(c.px(-lift * d(2)));
			boolean shifted = dy != 0;
			if (shifted) {
				c.pushOffset(0, dy);
			}
			try {
				if (store) {
					paintStore(c);
				} else {
					paintOwned(c);
				}
			} finally {
				if (shifted) {
					c.popOffset();
				}
			}
		}

		private void paintOwned(Canvas c) {
			boolean worn = worn();
			boolean locked = locked();
			pick = MenuStyle.ease(pick, entry.key.equals(selectedKey));
			float rad = MenuStyle.radius();
			// The block (its hover layer), then the picture (15), then the lock and the label (20): Feather's paint order.
			MenuStyle.block(c, x, y, w, h, rad, Math.max(hover, 0.5F * pick), 0);
			MenuStyle.pressed(c, x, y, w, h, rad, press);
			if (worn) {
				MenuStyle.box(c, x, y, w, h, rad, Palette.withAlpha(MenuStyle.ACCENT, 0.12F));
			}
			float in = frame.u(12);
			float pitch = Lines.pitch(c);
			float textH = frame.u(8) + pitch * (pricesWrap ? 3 : 2) + frame.u(10);
			float ax = x + in;
			float ay = y + in;
			float artW = w - 2 * in;
			float artH = Math.max(d(16), h - in - textH);
			picture(c, ax, ay, artW, artH);
			if (worn) {
				MenuStyle.ring(c, x, y, w, h, rad, Math.max(1, c.px(frame.u(3))), MenuStyle.ACCENT);
			} else {
				MenuStyle.chosen(c, x, y, w, h, rad, pick * 0.6F);
			}

			float ny = ay + artH + frame.u(8) + pitch / 2;
			int ink = Palette.lerp(MenuStyle.SENTENCE_TEXT, MenuStyle.TEXT, Math.max(hover, pick));
			MenuStyle.centered(c, nameLine, x + w / 2, ny, ink, artW);
			float sy = ny + pitch;
			String line;
			int lineInk = Palette.withAlpha(MenuStyle.NEUTRAL, 0.95F);
			if (worn) {
				line = entry.skin != null ? "Applied" : entry.item != null && "emote".equals(entry.item.kind()) ? "On the wheel" : "Equipped";
				lineInk = MenuStyle.ACCENT;
			} else if (locked) {
				line = entry.locked != null ? entry.locked : "In the Store";
			} else if (entry.outfit != null) {
				line = outfitLine;
			} else if (entry.creator != null) {
				line = outfitLineCreator;
			} else if (entry.skin != null) {
				line = "slim".equals(entry.skin.variant()) ? "Slim" : "Classic";
			} else {
				// An owned item: just its name (Equipped when worn).
				line = "";
			}
			if (locked && !worn && pricesWrap && !merit.text().isEmpty()) {
				// Too long for one line: the money, then the Merit under it.
				MenuStyle.centered(c, money, x + w / 2, sy, lineInk, artW);
				MenuStyle.centered(c, merit, x + w / 2, sy + pitch, lineInk, artW);
			} else {
				if (!line.equals(stateShown)) {
					stateShown = line;
					state.set(line);
				}
				MenuStyle.centered(c, state, x + w / 2, sy, lineInk, artW);
			}
			MenuStyle.focusRing(c, x, y, w, h, rad, focus);
		}

		private final Label upper = new Label(Type.ROW_LABEL, "");
		private final Label stripName = new Label(Type.HEADER_TITLE, "");
		private final Label chip = new Label(Type.PILL, "");
		private @Nullable String chipShown;

		/** A Store tile: the Flint mark faint behind, the item in the middle, its Merit price over its name at the bottom right. */
		private void paintStore(Canvas c) {
			float rad = MenuStyle.radius();
			MenuStyle.block(c, x, y, w, h, rad, hover, 0);
			MenuStyle.pressed(c, x, y, w, h, rad, press);
			if (entry.creator != null) {
				paintPartnerCard(c, entry.creator);
				MenuStyle.chosen(c, x, y, w, h, rad, hover * 0.7F);
				MenuStyle.focusRing(c, x, y, w, h, rad, focus);
				return;
			}
			// No ripple rings, floor shadow or corner mark (owner, 1.0.5 round 5): the item alone, in its fixed art box.
			if (isNew(entry.item) && !ownsItem(java.util.Objects.requireNonNull(entry.item))) {
				float ph = Math.max(d(14), frame.u(22));
				float pw = newLabel.width(c) + frame.u(18);
				float px = x + w - frame.u(14) - pw;
				float py = y + frame.u(14);
				MenuStyle.box(c, px, py, pw, ph, ph / 2, Palette.withAlpha(MenuStyle.ACCENT, 0.16F));
				MenuStyle.centered(c, newLabel, px + pw / 2, py + ph / 2, MenuStyle.ACCENT, pw);
			}
			// One centred column (owner, 1.0.5 round 6): the item centred in the tile's top, its name under it, its price as a
			// pill at the bottom. The words never run under the picture, whatever the font or tile width.
			Item it = entry.item;
			float pad = frame.u(16);
			float pitch = Lines.pitch(c);
			float ph = Math.max(pitch + d(4), frame.u(26));
			String price = "";
			boolean owned = false;
			if (it != null) {
				owned = ownsItem(it);
				price = owned ? "Owned" : it.price() >= 0 ? String.format(Locale.US, "%,d", it.price())
					: entry.locked != null && !"In the Store".equals(entry.locked) ? entry.locked : "";
				if (!price.equals(chipShown)) {
					chipShown = price;
					chip.set(price);
					upper.set(entry.name.toUpperCase(Locale.ROOT));
				}
			}
			boolean pill = it != null && !price.isEmpty();
			float bottom = y + h - pad;
			float cy = bottom - ph / 2;
			float ny = pill ? cy - ph / 2 - frame.u(8) - pitch / 2 : bottom - pitch / 2;
			float artTop = y + pad;
			float artBottom = ny - pitch / 2 - frame.u(10);
			float artH = Math.max(d(16), artBottom - artTop);
			float artW = w - 2 * pad;
			float mid = x + w / 2;
			picture(c, mid - artW / 2, artTop, artW, artH);
			if (it != null) {
				float maxW = w - 2 * pad;
				MenuStyle.centered(c, upper, mid, ny, MenuStyle.TEXT, maxW);
				if (pill) {
					// The price as a pill (the Merit icon, the number); Owned in the same pill, quiet.
					float cw = chip.width(c);
					boolean merit = !owned && it.price() >= 0;
					float is = Math.max(d(8), frame.u(14));
					float pw = frame.u(10) + (merit ? is + frame.u(6) : 0) + cw + frame.u(10);
					float left = c.px(mid - pw / 2) / c.scale();
					MenuStyle.box(c, left, cy - ph / 2, pw, ph, ph / 2, Palette.withAlpha(MenuStyle.TEXT, 0.07F));
					MenuStyle.ring(c, left, cy - ph / 2, pw, ph, ph / 2, Math.max(1, c.px(d(1))), Palette.withAlpha(MenuStyle.TEXT, 0.1F));
					int ink = owned ? MenuStyle.SUCCESS_TEXT : MenuStyle.TEXT;
					float textX = left + pw - frame.u(10) - cw;
					MenuStyle.text(c, chip, textX, cy, ink);
					if (merit) {
						com.flintclient.client.render.MeritIcon.draw(c, c.px(textX - frame.u(6) - is / 2), c.px(cy), Math.max(4, c.px(is)), 0xFFFFFFFF);
					}
				}
			}
			MenuStyle.chosen(c, x, y, w, h, rad, hover * 0.7F);
			MenuStyle.focusRing(c, x, y, w, h, rad, focus);
		}

		/** A partner's card: its banner strip, avatar and name, then up to ten of its items. */
		private void paintPartnerCard(Canvas c, Creator cr) {
			float rad = MenuStyle.radius();
			float bh = h * 0.27F;
			int accent = cr.accent() != 0 ? cr.accent() : MenuStyle.ACCENT;
			Art banner = storeArt(cr.banner());
			if (banner != null) {
				cover(c, banner, x, y, w, bh);
			} else {
				c.gradient(c.px(x), c.px(y), c.px(x + w), c.px(y + bh), Palette.withAlpha(accent, 0.6F), Palette.withAlpha(accent, 0.15F));
				if (!stripName.text().equals(cr.name().toUpperCase(Locale.ROOT))) {
					stripName.set(cr.name().toUpperCase(Locale.ROOT));
				}
				float zoom = Math.max(1.0F, Math.min(1.8F, bh * 0.5F / Math.max(1, Lines.pitch(c))));
				float scx = x + w / 2 + h * 0.11F;
				float scy = y + bh * 0.45F;
				c.pushZoom(zoom, c.px(scx), c.px(scy));
				try {
					MenuStyle.centered(c, stripName, scx, scy, 0xFFFFFFFF, (w - h * 0.3F) / zoom);
				} finally {
					c.popOffset();
				}
			}
			float as = h * 0.22F;
			float ax = x + frame.u(16);
			float ay = y + bh - as * 0.55F;
			avatar(c, cr, initial, ax, ay, as);
			if (!upper.text().equals(cr.name().toUpperCase(Locale.ROOT))) {
				upper.set(cr.name().toUpperCase(Locale.ROOT));
			}
			// The name wholly under the banner (in a light theme its dark words would sit half on the banner's dark art).
			float pitch = Lines.pitch(c);
			float ny = Math.max(ay + as - pitch / 2, y + bh + frame.u(4) + pitch / 2);
			MenuStyle.fitted(c, upper, ax + as + frame.u(10), ny, MenuStyle.TEXT, w - as - frame.u(42));
			// Up to ten of its items, five to a row.
			List<String> ids = cr.preview();
			float top = Math.max(ay + as + frame.u(12), ny + pitch / 2 + frame.u(8));
			float pad = frame.u(16);
			float gap = frame.u(8);
			float cell = Math.min((w - 2 * pad - 4 * gap) / 5, (y + h - pad - top - gap) / 2);
			if (cell <= 4) {
				return;
			}
			for (int i = 0; i < Math.min(10, ids.size()); i++) {
				Item item = listed(shown, ids.get(i));
				float cx = x + pad + (i % 5) * (cell + gap);
				float cy = top + (i / 5) * (cell + gap);
				MenuStyle.box(c, cx, cy, cell, cell, Math.min(rad, cell / 4), Palette.withAlpha(0xFF000000, 0.35F));
				if (item != null) {
					itemPicture(c, item, keyOf(item), cx + cell * 0.08F, cy + cell * 0.08F, cell * 0.84F, cell * 0.84F, false);
				}
			}
		}

		/** Whether this tile's price ("$5.94 · 1615 Merit") is too wide for one line {@code textW} wide. */
		boolean priceWraps(Canvas c, float textW) {
			if (merit.text().isEmpty()) {
				return false;
			}
			if (textW != wrapFor) {
				wrapFor = textW;
				stateShown = null;
				state.set(Objects.requireNonNull(entry.locked));
				wraps = state.width(c) > textW;
			}
			return wraps;
		}

		/**
		 * Whether this tile's picture is ready to show (or will never come: it then shows its mark), asking for it when not: the
		 * grid shows once every tile on screen is ({@link Grid#reveal}).
		 */
		boolean warm() {
			Item it = entry.item;
			if (it != null) {
				// A cape tile is ready once its picture is settled; its animation loads only on hover ({@link #itemPicture}), so a
				// grid never pre-loads every cape's strips (owner round 7: animate on hover, not all at once).
				return shelf.posterSettled(shelfKey, who, it);
			}
			if (entry.skin != null) {
				return skinTexture(entry.skin) != null;
			}
			return true;
		}

		private void picture(Canvas c, float ax, float ay, float artW, float artH) {
			if (entry.item != null) {
				// A cape plays its animation only while this tile is pointed at or focused (owner round 7: hover-only, in the Store
				// and in Cosmetics alike); otherwise its still picture shows. Pets always play in their tile.
				itemPicture(c, entry.item, shelfKey, ax, ay, artW, artH, true, hover > 0.02F || focus > 0.02F);
			} else if (entry.skin != null) {
				Texture t = skinTexture(entry.skin);
				tilesDrawn++;
				if (t != null) {
					tilesReady++;
					skinFront(c, t, "slim".equals(entry.skin.variant()), ax, ay, artW, artH);
				}
			} else if (entry.badge != null) {
				badgePicture(c, entry.badge, ax, ay, artW, artH);
			} else if (entry.outfit != null) {
				outfitPicture(c, entry.outfit, ax, ay, artW, artH);
			} else if (entry.creator != null) {
				creatorPicture(c, entry.creator, initial, ax, ay, artW, artH);
			}
		}
	}

	/**
	 * An item's picture in a box: an animated cape playing, else the 3D renderer's mini-render, else its thumbnail (the Store's
	 * others too), else its category's mark, quiet. {@code count}: a card (counted for the "all showing" log line).
	 */
	private void itemPicture(Canvas c, Item item, String shelfKey, float ax, float ay, float artW, float artH, boolean count) {
		itemPicture(c, item, shelfKey, ax, ay, artW, artH, count, false);
	}

	/**
	 * {@link #itemPicture(Canvas, Item, String, float, float, float, float, boolean)}, playing an animated cape only when
	 * {@code animateCape} (a grid tile that is pointed at or focused): its strips are asked for then, so a cape animates on hover
	 * and never before (owner round 7). A still cape, and every other kind, draws the same either way.
	 */
	private void itemPicture(Canvas c, Item item, String shelfKey, float ax, float ay, float artW, float artH, boolean count, boolean animateCape) {
		picturesDrawn++;
		boolean cape = "cape".equals(item.kind());
		boolean pet = "pet".equals(item.kind());
		// Owned and locked alike: a locked animated cape plays from the manifest the Store lists it with, on hover only.
		// The cape's front as the tile shows it, in screen pixels (drawPicture's fit): an HD animation's frames are made at exactly
		// this size, so its hover plays texel for pixel (owner 11-30: it played 8 px per unit frames, blown up and blocky).
		int frontW = 0;
		int frontH = 0;
		if (cape) {
			float fit = Math.min(artW * c.scale() / CapeFrames.FRONT_WIDTH, artH * c.scale() / CapeFrames.FRONT_HEIGHT) * 0.86F;
			frontW = Math.max(1, Math.round(CapeFrames.FRONT_WIDTH * fit));
			frontH = Math.max(1, Math.round(CapeFrames.FRONT_HEIGHT * fit));
		}
		CosmeticShelf.Reel reel = cape && animateCape ? shelf.tileReel(shelfKey, item, true, frontW, frontH) : null;
		if (cape && !animateCape && count) {
			// Not pointed at: what its hover plays is downloaded meanwhile (owner round 13), nothing decoded.
			shelf.prefetch(shelfKey, item, frontW, frontH);
		}
		boolean ready = false;
		if (reel != null && reel.up()) {
			int f = Kit.reduced() ? 0 : reel.animation.frameAt(epochMillis);
			if (reel.exact) {
				int px = c.px(ax + artW / 2) - frontW / 2;
				int py = c.px(ay + artH / 2) - frontH / 2;
				c.textureRegion(reel.texture, px, py, frontW, frontH, reel.u(f), reel.v(f), reel.frameW, reel.frameH, reel.width, reel.height, 0xFFFFFFFF);
			} else {
				drawPicture(c, reel.texture, reel.u(f), reel.v(f), reel.frameW, reel.frameH, reel.width, reel.height, ax, ay, artW, artH);
			}
			ready = true;
		} else if (pet && count && PetPreview.draw(c.frame(), item, c.px(ax), c.px(ay), c.px(ax + artW) - c.px(ax), c.px(ay + artH) - c.px(ay), PET_TILE_YAW,
			Kit.reduced() ? 0 : epochMillis)) {
			// A pet plays its idle animation in its tile (the pet renderer's), as an animated cape plays.
			ready = true;
		} else {
			CosmeticPreview.Renderer r = cape ? null : CosmeticPreview.renderer();
			boolean live = false;
			if (r != null) {
				try {
					float yaw = Kit.reduced() ? 30 : (Clock.millis() % 9000) / 9000.0F * 360.0F;
					live = r.thumbnail(c.frame(), item, c.px(ax), c.px(ay), c.px(ax + artW) - c.px(ax), c.px(ay + artH) - c.px(ay), yaw);
				} catch (RuntimeException | LinkageError e) {
					CosmeticPreview.register(null);
					com.flintclient.client.FlintLog.LOGGER.warn("Flint wardrobe: the 3D cosmetics preview failed; thumbnails show instead", e);
				}
			}
			if (live) {
				ready = true;
			} else {
				CosmeticShelf.Poster picture = item.art() >= 0 ? shelf.poster(shelfKey, who, item, true) : null;
				if (picture != null) {
					// A pet's picture breathes (a gentle bob, whole pixels) until the pet renderer can play it.
					float bob = pet && count ? petBob(c, artH, epochMillis) : 0;
					drawPicture(c, picture.texture, picture.boxX, picture.boxY, picture.boxW, picture.boxH, picture.width, picture.height, ax, ay + bob, artW, artH);
					ready = true;
				} else {
					glyph(c, icon(CosmeticKinds.categoryOf(item.kind())), ax + artW / 2, ay + artH / 2, Math.min(artW, artH) * 0.22F,
						Palette.withAlpha(MenuStyle.TEXT, 0.14F));
					ready = item.art() < 0;
				}
			}
		}
		if (count) {
			tilesDrawn++;
			tilesReady += ready ? 1 : 0;
		}
	}

	/** How a pet faces in its tile (degrees; 0 faces the viewer): three-quarter, as the Flint app shows it. */
	private static final float PET_TILE_YAW = 25;

	/** A pet picture's bob now (layout units, whole window pixels): up to 3% of its box, once every 1.6 s; none with reduced motion. */
	static float petBob(Canvas c, float artH, long millis) {
		if (Kit.reduced()) {
			return 0;
		}
		double t = (millis % 1600L) / 1600.0 * Math.PI * 2;
		return Math.round(c.px(artH * 0.03F) * (float) -((1 - Math.cos(t)) / 2)) / c.scale();
	}

	/**
	 * An item's picture fit to its fixed box by aspect (with a little margin), whatever the source resolution: a 10 × 16 cape
	 * and a 1280 × 2048 one come out the same size (owner, 1.0.5 round 5: every item at one size, for every kind).
	 */
	static void drawPicture(Canvas c, @Nullable Texture texture, int u, int v, int width, int height, int texW, int texH, float ax, float ay,
		float artW, float artH) {
		drawPicture(c, texture, u, v, width, height, texW, texH, ax, ay, artW, artH, false);
	}

	/** {@link #drawPicture}; {@code whole}: pixels kept whole (an integer scale) where they can be, for the small fixed marks. */
	static void drawPicture(Canvas c, @Nullable Texture texture, int u, int v, int width, int height, int texW, int texH, float ax, float ay,
		float artW, float artH, boolean whole) {
		if (texture == null || width <= 0 || height <= 0) {
			return;
		}
		float scale = Math.min(artW * c.scale() / width, artH * c.scale() / height) * 0.86F;
		if (whole && scale >= 1) {
			scale = (float) Math.floor(scale);
		}
		int pw = Math.max(1, Math.round(width * scale));
		int ph = Math.max(1, Math.round(height * scale));
		int px = c.px(ax + artW / 2) - pw / 2;
		int py = c.px(ay + artH / 2) - ph / 2;
		c.textureRegion(texture, px, py, pw, ph, u, v, width, height, texW, texH, 0xFFFFFFFF);
	}

	/** {u, v, w, h, x, y} in skin pixels: each front face, then its outer layer, for arms {@code arm} pixels wide. */
	private static int[][] front(int arm) {
		return new int[][] {
			{8, 8, 8, 8, 4, 0}, {20, 20, 8, 12, 4, 8}, {44, 20, arm, 12, 4 - arm, 8}, {36, 52, arm, 12, 12, 8}, {4, 20, 4, 12, 4, 20}, {20, 52, 4, 12, 8, 20},
			{40, 8, 8, 8, 4, 0}, {20, 36, 8, 12, 4, 8}, {44, 36, arm, 12, 4 - arm, 8}, {52, 52, arm, 12, 12, 8}, {4, 36, 4, 12, 4, 20}, {4, 52, 4, 12, 8, 20}};
	}

	private static final int[][] WIDE_FRONT = front(4);
	private static final int[][] SLIM_FRONT = front(3);

	/** A skin seen from the front, flat (head, body, arms, legs and their outer layers): 16 × 32 of its pixels. */
	static void skinFront(Canvas c, Texture t, boolean slim, float ax, float ay, float artW, float artH) {
		float unit = Math.min(artW * c.scale() / 16.0F, artH * c.scale() / 32.0F) * 0.82F;
		if (unit >= 1) {
			unit = (float) Math.floor(unit);
		}
		int u = Math.max(1, Math.round(unit));
		int ox = c.px(ax + artW / 2) - 8 * u;
		int oy = c.px(ay + artH / 2) - 16 * u;
		for (int[] p : slim ? SLIM_FRONT : WIDE_FRONT) {
			c.textureRegion(t, ox + p[4] * u, oy + p[5] * u, p[2] * u, p[3] * u, p[0], p[1], p[2], p[3], 64, 64, 0xFFFFFFFF);
		}
	}

	/** A creator's card picture: their accent behind their newest item (one the lists have), else their initial. */
	private void creatorPicture(Canvas c, Creator cr, Label initial, float ax, float ay, float artW, float artH) {
		int accent = cr.accent() != 0 ? cr.accent() : MenuStyle.ACCENT;
		float rad = MenuStyle.radius();
		MenuStyle.box(c, ax, ay, artW, artH, rad, Palette.withAlpha(accent, 0.22F));
		MenuStyle.ring(c, ax, ay, artW, artH, rad, Math.max(1, c.px(d(1))), Palette.withAlpha(accent, 0.55F));
		Item first = cr.preview().isEmpty() ? null : listed(shown, cr.preview().get(0));
		if (first != null) {
			itemPicture(c, first, keyOf(first), ax + artW * 0.08F, ay + artH * 0.06F, artW * 0.84F, artH * 0.88F, false);
			return;
		}
		float zoom = 2.2F;
		float cx = ax + artW / 2;
		float cy = ay + artH / 2;
		c.pushZoom(zoom, c.px(cx), c.px(cy));
		try {
			MenuStyle.centered(c, initial, cx, cy, Palette.withAlpha(MenuStyle.TEXT, 0.92F), artW / zoom);
		} finally {
			c.popOffset();
		}
	}

	private void badgePicture(Canvas c, FlintPlayers.Tag t, float ax, float ay, float artW, float artH) {
		Texture tex = BADGE_TEXTURES.computeIfAbsent(t, k -> Texture.bundled("textures/font/tag_" + k.name().toLowerCase(Locale.ROOT) + ".png"));
		if (tex != null) {
			// The marks are 10 × 16 pictures, drawn whole and sharp.
			drawPicture(c, tex, 0, 0, 10, 16, 10, 16, ax + artW * 0.25F, ay + artH * 0.2F, artW * 0.5F, artH * 0.6F, true);
		}
	}

	private void outfitPicture(Canvas c, Outfit o, float ax, float ay, float artW, float artH) {
		// Its cape's picture when it has one, with the marks of what else it wears in a row under it.
		Item cape = ownedItem(o.slots().get("cape"));
		float rowH = d(24);
		if (cape != null) {
			itemPicture(c, cape, keyOf(cape), ax, ay + d(4), artW, artH - rowH - d(8), false);
		} else {
			glyph(c, icon(Category.OUTFITS), ax + artW / 2, ay + (artH - rowH) / 2, d(24), Palette.withAlpha(MenuStyle.TEXT, 0.2F));
		}
		// The marks of what else it wears, in a row (counted first, then drawn: nothing allocated).
		int n = 0;
		for (String slot : CosmeticKinds.SLOTS) {
			CosmeticKinds.Kind k = CosmeticKinds.ofSlot(slot);
			n += !o.slots().getOrDefault(slot, "").isEmpty() && k != null && k.category() != Category.CAPES ? 1 : 0;
		}
		float gx = ax + artW / 2 - (n * d(18)) / 2 + d(9);
		for (String slot : CosmeticKinds.SLOTS) {
			CosmeticKinds.Kind k = CosmeticKinds.ofSlot(slot);
			if (!o.slots().getOrDefault(slot, "").isEmpty() && k != null && k.category() != Category.CAPES) {
				glyph(c, icon(k.category()), gx, ay + artH - rowH / 2 - d(2), d(12), Palette.withAlpha(MenuStyle.TEXT, 0.5F));
				gx += d(18);
			}
		}
	}

	// ---------- the emote wheel ----------

	/** The emote wheel: 8 places round a centre, each an emote of yours or empty; a click picks a place or fills it. */
	private final class Wheel extends Pressable {
		private final Lines hint = new Lines(Type.CAPTION, "");
		private final Label number = new Label(Type.CAPTION, "");
		private static final String[] PLACES = {"1", "2", "3", "4", "5", "6", "7", "8"};
		/** The place a click is on. */
		private int pending = -1;

		Wheel() {
			super(null);
			setAction(() -> {
				if (pending >= 0) {
					wheelClick(pending);
				}
			});
			name("Emote wheel");
		}

		@Override
		public float prefHeight(float width) {
			return visible() ? Math.min(d(320), Math.max(d(220), width * 0.42F)) : 0;
		}

		@Override
		public boolean focusable() {
			return false;
		}

		private float radius() {
			return Math.min(w, h) / 2 - place() / 2 - d(4);
		}

		private float place() {
			return Math.min(d(60), Math.min(w, h) * 0.2F);
		}

		/** Place {@code i}'s centre (no array: drawing allocates nothing). */
		private float cx(int i) {
			return x + w / 2 + (float) Math.cos(Math.toRadians(i * 45 - 90)) * radius();
		}

		private float cy(int i) {
			return y + h / 2 + (float) Math.sin(Math.toRadians(i * 45 - 90)) * radius();
		}

		private int placeAt(float mx, float my) {
			for (int i = 0; i < CosmeticKinds.EMOTE_SLOTS; i++) {
				if (Math.hypot(mx - cx(i), my - cy(i)) <= place() / 2 + d(2)) {
					return i;
				}
			}
			return -1;
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			return button == Kit.LEFT_BUTTON && placeAt(mx, my) >= 0;
		}

		@Override
		public void mouseUp(float mx, float my, int button) {
			pending = placeAt(mx, my);
			if (pending >= 0) {
				super.mouseUp(mx, my, button);
			}
			pending = -1;
		}

		@Override
		protected void paint(Canvas c) {
			float cx = x + w / 2;
			float cy = y + h / 2;
			float r = radius();
			float s = place();
			List<String> now = wheelNow();
			MenuStyle.ring(c, cx - r, cy - r, 2 * r, 2 * r, r, Math.max(1, c.px(d(1))), MenuStyle.SECTION_EDGE);
			int hot = hover > 0.01F && screen() != null ? placeAt(screen().mouseX(), screen().mouseY()) : -1;
			for (int i = 0; i < CosmeticKinds.EMOTE_SLOTS; i++) {
				float px = cx(i);
				float py = cy(i);
				boolean picked = wheelPlace == i;
				Item item = ownedItem(now == null ? null : now.get(i));
				MenuStyle.framed(c, px - s / 2, py - s / 2, s, s, MenuStyle.radius(), hot == i ? MenuStyle.CARD_HOVER : MenuStyle.CARD,
					hot == i ? MenuStyle.CARD_EDGE_HOVER : MenuStyle.CARD_EDGE);
				if (picked) {
					MenuStyle.chosen(c, px - s / 2, py - s / 2, s, s, MenuStyle.radius(), 1);
				}
				if (item != null) {
					itemPicture(c, item, keyOf(item), px - s * 0.4F, py - s * 0.4F, s * 0.8F, s * 0.8F, false);
				} else {
					number.set(PLACES[i]);
					MenuStyle.centered(c, number, px, py, Palette.withAlpha(MenuStyle.NEUTRAL, 0.7F), s);
				}
			}
			String centre = now == null ? "Update Flint to set your wheel here" : wheelSending != null || wheelWant != null ? "Saving…"
				: selected != null && selected.item != null && "emote".equals(selected.item.kind()) && selected.item.owned() ? "Now pick a place"
				: "Pick an emote, then a place";
			hint.set(centre);
			float hw = r * 1.1F;
			hint.paintCentered(c, cx, cy - hint.height(c, hw) / 2, hw, now == null ? MenuStyle.WARN_TEXT : MenuStyle.NEUTRAL);
		}
	}

	// ---------- the loadout ----------

	/** "Your loadout": the player in 3D wearing the selection (drag to turn it), what it is, and its buttons. */
	private final class Loadout extends Node {
		private static final float IN = 20;
		private final Label caption = new Label(Type.SECTION_TITLE, "YOUR PLAYER");
		private final Lines itemName = new Lines(Type.SECTION_TITLE, "");
		private final Label selectedTitle = new Label(Type.PAGE_TITLE, "");
		private final Label kind = new Label(Type.CAPTION, "");
		private final Lines note = new Lines(Type.ROW_NOTE, "");
		private final Button main;
		private final Button second;
		private final Choice model;
		private final Stage stage = new Stage();
		private final Turn turnLeft = new Turn(TURN_LEFT, "Turn left", -45);
		private final Turn turnRight = new Turn(TURN_RIGHT, "Turn right", 45);
		private final Tick tick = new Tick();
		private final SocialParts.Field giftField = new SocialParts.Field("Or type a friend's name", 36, false);
		/** Gift Player: up to six friends to pick (online first), then the name field. */
		private final FriendPick[] picks = new FriendPick[6];
		private final Label pickTitle = new Label(Type.CAPTION, "PICK A FRIEND");
		private final Label priceLabel = new Label(Type.SECTION_TITLE, "");
		private final Label lowBalance = new Label(Type.ROW_LABEL, "Not enough Merit");
		private final Lines storeNote = new Lines(Type.ROW_NOTE, "");
		private final Label storeKind = new Label(Type.CAPTION, "");
		private @Nullable String storeNoteFor;
		private float stageH;

		Loadout() {
			add(stage);
			add(turnLeft);
			add(turnRight);
			add(tick);
			add(giftField);
			for (int i = 0; i < picks.length; i++) {
				picks[i] = add(new FriendPick(i));
				// Shown only on the Store item page's Gift Player step (layoutItemPage): hidden, they take no Tab stop or click.
				picks[i].setVisible(false);
			}
			giftField.name("Friend to gift");
			giftField.onSubmit(text -> WardrobePage.this.primary());
			giftField.onEscape(screen::escapeFromSearch);
			main = add(new Button("Equip", null, PageControls.Look.ACCENT, WardrobePage.this::primary));
			second = add(new Button("Remove", null, PageControls.Look.PLAIN, this::secondary));
			model = add(new Choice(List.of("Classic", "Slim"), i -> variant = i == 1 ? "slim" : "classic"));
			model.name("Arm model");
		}

		private void secondary() {
			if (store) {
				storeSecondary();
				return;
			}
			Entry e = selected;
			if (e == null) {
				return;
			}
			if (buyable(e)) {
				openGift(java.util.Objects.requireNonNull(e.item));
			} else if (e.outfit != null) {
				deleteOutfit(e.outfit);
			} else if (e.skin != null) {
				removeSkin(e.skin);
			}
		}

		private float in() {
			return Math.min(d(IN), w * 0.06F);
		}

		/** The item page's right column. */
		private float sideX;
		private float sideW;

		@Override
		protected void layout() {
			if (store) {
				layoutItemPage();
				return;
			}
			tick.setVisible(false);
			giftField.setVisible(false);
			hidePicks(0);
			Frame f = frame;
			float bh = d(Button.H);
			float gap = Math.max(d(6), f.u(12));
			Entry sel = selected;
			boolean skin = sel != null && sel.skin != null;
			boolean two = sel != null && (sel.outfit != null || sel.skin != null || buyable(sel));
			float pitch = Lines.pitch(measure());
			// Feather's preview (feather-client-cosmetic-preview): the title 40 down, the player taking what is left, the
			// buttons full width in a column at the bottom, 12 apart; Flint's kind line and two lines of words over them.
			int buttons = 1 + (two ? 1 : 0) + (skin ? 1 : 0);
			float controlsH = buttons * bh + (buttons - 1) * gap;
			float textsH = d(30) + pitch + d(4) + 2 * pitch;
			float stageTop = y + f.u(40) + f.u(34) + f.u(14);
			float stageBottom = y + h - controlsH - f.u(14) - textsH - f.u(8);
			stageH = Math.max(d(60), stageBottom - stageTop);
			stage.setBounds(x, stageTop, w, stageH);
			float rs = Math.max(d(22), f.u(36));
			turnLeft.setBounds(x + f.u(8), stageTop + stageH - rs - f.u(4), rs, rs);
			turnRight.setBounds(x + w - f.u(8) - rs, stageTop + stageH - rs - f.u(4), rs, rs);
			float by = y + h - controlsH;
			model.setVisible(skin);
			second.setVisible(two);
			if (skin) {
				model.setBounds(x, by, w, bh);
				by += bh + gap;
			}
			main.setBounds(x, by, w, bh);
			if (two) {
				second.setBounds(x, by + bh + gap, w, bh);
			}
		}

		/** The Store's item page: the player wearing it on the left, the price and the buttons on the right. */
		private void layoutItemPage() {
			Frame f = frame;
			float bh = d(Button.H);
			float gap = Math.max(d(6), f.u(12));
			float stageW = w * 0.6F;
			stageH = h;
			stage.setBounds(x, y, stageW, h);
			float rs = Math.max(d(22), f.u(36));
			turnLeft.setBounds(x + f.u(10), y + h - rs - f.u(10), rs, rs);
			turnRight.setBounds(x + stageW - f.u(10) - rs, y + h - rs - f.u(10), rs, rs);
			sideX = x + stageW + f.u(28);
			sideW = Math.max(d(60), x + w - sideX);
			float by = y + h - bh;
			model.setVisible(false);
			boolean two = buy != 2;
			second.setVisible(two);
			if (two) {
				float half = (sideW - gap) / 2;
				main.setBounds(sideX, by, half, bh);
				second.setBounds(sideX + half + gap, by, half, bh);
			} else {
				main.setBounds(sideX, by, sideW, bh);
			}
			tick.setVisible(buy == 1);
			tick.setBounds(sideX, by - bh - gap, sideW, bh);
			giftField.setVisible(buy == 5);
			float fh = Math.max(bh, f.u(CONTROLS_H));
			giftField.setBounds(sideX, by - fh - gap, sideW, fh);
			// The friends to pick, in a column between the words and the name field (as many as fit).
			List<SocialLink.Friend> friends = buy == 5 ? friendsNow() : List.of();
			float pitch = Lines.pitch(measure());
			float rowH = Math.max(d(24), f.u(40));
			float top = y + f.u(8) + pitch + f.u(10) + 2 * pitch + f.u(10) + pitch + f.u(6);
			float bottom = by - fh - 2 * gap;
			int room = (int) Math.max(0, (bottom - top + f.u(6)) / (rowH + f.u(6)));
			int shown = Math.min(friends.size(), Math.min(room, picks.length));
			for (int i = 0; i < shown; i++) {
				picks[i].friend = friends.get(i);
				picks[i].setVisible(true);
				picks[i].setBounds(sideX, top + i * (rowH + f.u(6)), sideW, rowH);
			}
			hidePicks(shown);
			pickTop = friends.isEmpty() || room == 0 ? -1 : top;
		}

		/** Hides the friends to gift to from {@code from} on: no Tab stop, no click, no bounds or friend left behind. */
		private void hidePicks(int from) {
			for (int i = from; i < picks.length; i++) {
				picks[i].setVisible(false);
				picks[i].friend = null;
				picks[i].setBounds(0, 0, 0, 0);
			}
		}

		private float pickTop = -1;

		/** One friend to gift to: their name and whether they're online; a click opens the gift page for them. */
		private final class FriendPick extends Pressable {
			SocialLink.@Nullable Friend friend;
			private final Label name = new Label(Type.ROW_LABEL, "");

			FriendPick(int index) {
				super(null);
				setAction(() -> {
					Entry e = itemPage;
					SocialLink.Friend fr = friend;
					if (e != null && e.item != null && fr != null) {
						sendGift(e.item, fr.uuid());
						Loadout.this.invalidate();
						WardrobePage.this.invalidate();
					}
				});
				name("Gift to friend " + (index + 1));
			}

			@Override
			public String narration() {
				SocialLink.Friend fr = friend;
				return fr == null ? "Friend" : "Gift to " + fr.name();
			}

			@Override
			protected void paint(Canvas c) {
				SocialLink.Friend fr = friend;
				if (fr == null) {
					return;
				}
				if (!fr.name().equals(name.text())) {
					name.set(fr.name());
					name(fr.name());
				}
				float rad = MenuStyle.radius();
				MenuStyle.block(c, x, y, w, h, rad, hover, 0);
				MenuStyle.pressed(c, x, y, w, h, rad, press);
				SocialParts.dot(c, x + d(14), y + h / 2, d(6), fr.online() ? MenuStyle.SUCCESS_TEXT : Palette.withAlpha(MenuStyle.NEUTRAL, 0.7F));
				MenuStyle.fitted(c, name, x + d(26), y + h / 2, Palette.lerp(MenuStyle.SENTENCE_TEXT, MenuStyle.TEXT, hover), w - d(36));
				MenuStyle.focusRing(c, x, y, w, h, rad, focus);
			}
		}

		/** Whether the main button shows for the selection (worked out by {@link #refresh(Entry)}). */
		private boolean mainShown;

		private void refresh() {
			if (store) {
				refreshStore();
				return;
			}
			Entry e = selected;
			// A badge: Equip only when there is another of yours to switch to.
			mainShown = e != null && (e.badge == null || FlintPlayers.owned().size() > 1);
			String disabled = e == null ? null : refresh(e);
			// Set once a frame (on and off again would lay the page out every frame).
			main.setVisible(mainShown);
			if (disabled != null) {
				main.setDisabled(disabled);
			} else if (!main.enabled()) {
				main.setEnabled(true);
			}
		}

		/** The item page's buttons for where buying is. */
		private void refreshStore() {
			Entry e = itemPage;
			Item item = e == null ? null : e.item;
			if (item == null) {
				return;
			}
			boolean owned = ownsItem(item);
			Item own = resolve(item);
			String disabled = null;
			boolean low = !owned && item.price() >= 0 && merits >= 0 && merits < item.price();
			switch (buy) {
				case 1 -> {
					main.setText("Confirm");
					main.setLook(PageControls.Look.ACCENT);
					second.setText("Cancel");
					if (!ticked) {
						disabled = "Tick “I confirm this purchase” first";
					}
				}
				case 2 -> {
					main.setText("Buying…");
					main.setLook(PageControls.Look.ACCENT);
					disabled = "Buying…";
				}
				case 3 -> {
					main.setText(own.slot() != null && !"emote".equals(own.kind()) ? "Equip now" : "Done");
					main.setLook(PageControls.Look.ACCENT);
					second.setText("Done");
				}
				case 4 -> {
					main.setText("Try again");
					main.setLook(PageControls.Look.ACCENT);
					second.setText("Cancel");
				}
				case 5 -> {
					main.setText("Open gift page");
					main.setLook(PageControls.Look.ACCENT);
					second.setText("Cancel");
				}
				default -> {
					if (owned) {
						boolean on = own.slot() != null && worn(own);
						main.setText(own.slot() == null ? "Owned" : on ? "Unequip" : "Equip");
						main.setLook(on ? PageControls.Look.PLAIN : PageControls.Look.ACCENT);
						if (own.slot() == null) {
							disabled = "You own this";
						}
					} else if (item.price() < 0) {
						main.setText("Buy on the website");
						main.setLook(PageControls.Look.ACCENT);
					} else {
						main.setText("Buy Now");
						main.setLook(PageControls.Look.ACCENT);
						if (low) {
							disabled = "Not enough Merit";
						}
					}
					second.setText("Gift Player");
					second.setLook(PageControls.Look.PLAIN);
				}
			}
			main.setVisible(true);
			if (disabled != null) {
				main.setDisabled(disabled);
			} else if (!main.enabled()) {
				main.setEnabled(true);
			}
		}

		/** The item page's right column: what it is, its price ("Not enough Merit" when short), the confirm step's words. */
		private void paintItemSide(Canvas c) {
			Entry e = itemPage;
			Item item = e == null ? null : e.item;
			if (item == null) {
				return;
			}
			Frame f = frame;
			float pitch = Lines.pitch(c);
			boolean owned = ownsItem(item);
			String kindLine = CosmeticKinds.categoryOf(item.kind()).one.toUpperCase(Locale.ROOT) + (item.animation() != null ? " · ANIMATED" : "");
			String note = switch (buy) {
				case 1 -> "Price " + fmt(item.price()) + " Merit. Your balance after: " + (merits >= 0 ? fmt(merits - item.price()) : "–") + " Merit.";
				case 2 -> "Buying " + item.name() + "…";
				case 3 -> "Added to your cosmetics.";
				case 4 -> buyProblem != null ? buyProblem : "The Flint Store couldn't finish that. Try again.";
				case 5 -> "Pick a friend, or type one's name: the gift page opens in your browser to pay.";
				default -> owned ? "You own this. Equip it from here or from Cosmetics."
					: item.price() < 0 ? "Sold for money on the Flint Store website."
					: "Buy it with Merit: it's yours at once, in the game and the Flint app.";
			};
			if (!note.equals(storeNoteFor)) {
				storeNoteFor = note;
				storeNote.set(note);
			}
			if (!kindLine.equals(storeKind.text())) {
				storeKind.set(kindLine);
			}
			float ty = y + f.u(8);
			MenuStyle.fitted(c, storeKind, sideX, ty + pitch / 2, Palette.withAlpha(MenuStyle.NEUTRAL, 0.95F), sideW);
			ty += pitch + f.u(10);
			float bottom = (tick.visible() ? tick.y() : giftField.visible() ? giftField.y() : main.y()) - f.u(80);
			List<TextLine> lines = storeNote.lines(c, sideW);
			int fit = (int) Math.max(0, Math.min(Math.min(lines.size(), buy == 5 ? 2 : lines.size()), (bottom - ty) / pitch));
			for (int i = 0; i < fit; i++) {
				TextLine line = lines.get(i);
				c.text(line, c.px(sideX), c.baselineFor(line, c.px(ty + pitch * i + pitch / 2)), buy == 4 ? MenuStyle.DANGER_TEXT : MenuStyle.SENTENCE_TEXT);
			}
			if (buy == 5 && pickTop >= 0) {
				MenuStyle.fitted(c, pickTitle, sideX, pickTop - pitch / 2 - f.u(4), Palette.withAlpha(MenuStyle.NEUTRAL, 0.95F), sideW);
			}
			// The price chip, "Not enough Merit" beside it when the balance is short.
			if (!owned && buy != 3 && buy != 5) {
				String p = item.price() >= 0 ? fmt(item.price()) : e.locked != null ? e.locked : "";
				if (!p.equals(priceLabel.text())) {
					priceLabel.set(p);
				}
				float ch = Math.max(d(28), f.u(48));
				float cy = (tick.visible() ? tick.y() : giftField.visible() ? giftField.y() : main.y()) - f.u(16) - ch;
				float is = Math.max(d(10), f.u(22));
				boolean merit = item.price() >= 0;
				float cw = f.u(16) + (merit ? is + f.u(10) : 0) + priceLabel.width(c) + f.u(18);
				MenuStyle.block(c, sideX, cy, cw, ch, MenuStyle.radius(), 0, 0);
				float tx = sideX + f.u(16);
				if (merit) {
					com.flintclient.client.render.MeritIcon.draw(c, c.px(tx + is / 2), c.px(cy + ch / 2), Math.max(4, c.px(is)), 0xFFFFFFFF);
					tx += is + f.u(10);
				}
				MenuStyle.text(c, priceLabel, tx, cy + ch / 2, MenuStyle.TEXT);
				if (merit && merits >= 0 && merits < item.price()) {
					MenuStyle.fitted(c, lowBalance, sideX + cw + f.u(18), cy + ch / 2, MenuStyle.DANGER_TEXT, Math.max(d(10), sideW - cw - f.u(18)));
				}
			}
		}

		/** "I confirm this purchase": the tick the Confirm button waits for. */
		private final class Tick extends Pressable {
			private final Label words = new Label(Type.ROW_LABEL, "I confirm this purchase");

			Tick() {
				super(null);
				setAction(() -> {
					ticked = !ticked;
					invalidate();
				});
				name("I confirm this purchase");
			}

			@Override
			public String narration() {
				return "I confirm this purchase, " + (ticked ? "ticked" : "not ticked");
			}

			@Override
			protected void paint(Canvas c) {
				float s = Math.min(h * 0.6F, d(20));
				float bx = x + d(4);
				float by = y + (h - s) / 2;
				float rad = Math.min(MenuStyle.radius() / 2, s / 4);
				MenuStyle.box(c, bx, by, s, s, rad, ticked ? MenuStyle.ACCENT : Palette.lerp(MenuStyle.FIELD, MenuStyle.CARD_HOVER, hover));
				MenuStyle.ring(c, bx, by, s, s, rad, Math.max(1, c.px(d(1))), ticked ? MenuStyle.ACCENT : Palette.withAlpha(MenuStyle.TEXT, 0.4F + 0.3F * hover));
				if (ticked) {
					glyph(c, CHECK, bx + s / 2, by + s / 2, s * 0.62F, MenuStyle.ON_ACCENT);
				}
				MenuStyle.fitted(c, words, bx + s + d(10), y + h / 2, MenuStyle.TEXT, w - s - d(18));
				MenuStyle.focusRing(c, x, y, w, h, MenuStyle.radius(), focus);
			}
		}

		/** The buttons' words and looks for {@code e}; why the main one is off, or null. */
		private @Nullable String refresh(Entry e) {
			String disabled = null;
			if (e.item != null) {
				Item item = e.item;
				WardrobeModel.Unlock unlock = WardrobeModel.unlock(item);
				if (unlock != null) {
					// A community reward: how it unlocks (the Flint Discord), never the Store.
					String button = unlock.button();
					mainShown = button != null;
					main.setText(button != null ? button : "");
					main.setLook(PageControls.Look.ACCENT);
				} else if (!item.owned()) {
					// Feather's Buy Now and Gift Player: both in the Flint Store, the price on the button.
					String price = e.locked != null && !"In the Store".equals(e.locked) ? e.locked : null;
					main.setText(price != null ? "Buy · " + price : "Buy in the Flint Store");
					main.setLook(PageControls.Look.ACCENT);
					second.setText("Gift to a friend");
					second.setLook(PageControls.Look.PLAIN);
				} else if ("emote".equals(item.kind())) {
					List<String> now = wheelNow();
					boolean on = now != null && now.contains(item.id());
					main.setText(on ? "Take off the wheel" : wheelPlace >= 0 ? "Put in place " + (wheelPlace + 1) : "Put on the wheel");
					main.setLook(on ? PageControls.Look.PLAIN : PageControls.Look.ACCENT);
					if (now == null) {
						disabled = "Update Flint to set your emote wheel from the game";
					}
				} else if (item.slot() == null) {
					mainShown = false;
				} else {
					boolean on = worn(item);
					main.setText(on ? "Unequip" : "Equip");
					main.setLook(on ? PageControls.Look.PLAIN : PageControls.Look.ACCENT);
				}
				if (shown != null && shown.stale() && item.owned()) {
					disabled = "You're offline: what you wear can't change right now";
				}
			} else if (e.outfit != null) {
				main.setText("Wear");
				main.setLook(PageControls.Look.ACCENT);
				second.setText("Delete");
				second.setLook(PageControls.Look.PLAIN);
			} else if (e.badge != null) {
				boolean on = e.badge == FlintPlayers.worn();
				main.setText(on ? "Equipped" : "Equip");
				main.setLook(on ? PageControls.Look.PLAIN : PageControls.Look.ACCENT);
				if (on) {
					disabled = "You're wearing this mark";
				}
			} else if (e.skin != null) {
				main.setText(applying ? "Applying…" : "Apply");
				main.setLook(PageControls.Look.ACCENT);
				second.setText("Remove");
				second.setLook(PageControls.Look.PLAIN);
				model.select("slim".equals(variant != null ? variant : e.skin.variant()) ? 1 : 0);
				if (applying) {
					disabled = "Applying…";
				}
			}
			return disabled;
		}

		@Override
		protected void paint(Canvas c) {
			refresh();
			if (store) {
				paintItemSide(c);
				return;
			}
			float in = 0;
			// Feather's preview title: 40 down, centred, in the quiet grey.
			float zoom = 1.25F;
			float tcy = y + frame.u(40) + frame.u(17);
			c.pushZoom(zoom, c.px(x + w / 2), c.px(tcy));
			try {
				MenuStyle.centered(c, caption, x + w / 2, tcy, Palette.withAlpha(MenuStyle.SENTENCE_TEXT, 0.95F), w / zoom);
			} finally {
				c.popOffset();
			}
			Entry e = selected;
			float tw = w;
			int state = (e != null && e.item != null && worn(e.item) ? 1 : 0) | (CosmeticPreview.renderer() != null ? 2 : 0)
				| (FlintPlayers.fromLauncher() ? 4 : 0) | FlintPlayers.worn().ordinal() << 3 | FlintPlayers.owned().size() << 9 | (ownedView ? 1 << 16 : 0);
			if (e != textFor || category != textCategory || state != textState) {
				// The words are made again only when what they say changed (never every frame).
				textFor = e;
				textCategory = category;
				textState = state;
				texts(e);
			}
			paintTexts(c, in, tw);
		}

		private @Nullable Entry textFor;
		private @Nullable Category textCategory;
		private int textState = -1;

		private void texts(@Nullable Entry e) {
			String heading;
			String sub;
			String body;
			if (e == null) {
				heading = switch (category) {
					case BADGES -> "Your badges";
					case OUTFITS -> "Your outfits";
					case SKINS -> "Your skins";
					case EMOTES -> "Your emote wheel";
					default -> "Your look";
				};
				sub = category.title.toUpperCase(Locale.ROOT);
				body = switch (category) {
					case SKINS -> "Select a skin to try it on, choose Classic or Slim, then Apply.";
					case BADGES -> FlintPlayers.owned().size() > 1 ? "Pick the mark to show before your name on nametags, then Equip."
						: "Your Flint mark shows before your name on nametags.";
					case OUTFITS -> "Select an outfit to try it on.";
					case EMOTES -> "Pick an emote, then a place on the wheel. Play them in game from the wheel.";
					default -> ownedView ? "Select an item to try it on. Equip, or a second click, wears it."
						: "Select one to try it on. Yours are under Owned cosmetics.";
				};
			} else if (e.item != null) {
				Item item = e.item;
				heading = item.name();
				WardrobeModel.Unlock unlock = WardrobeModel.unlock(item);
				sub = CosmeticKinds.categoryOf(item.kind()).one.toUpperCase(Locale.ROOT)
					+ (item.owned() ? "" : unlock != null ? " · " + unlock.tag() : " · LOCKED");
				String gift = item.gift() ? (item.giftFrom() != null ? "A gift from " + item.giftFrom() + ". " : "A gift. ") : "";
				// A locked item's price leads its words, whole (the caption above is too narrow for it).
				String price = e.locked != null && !"In the Store".equals(e.locked) ? e.locked + ". " : "";
				body = gift + (unlock != null ? unlock.body() : !item.owned() ? price + "Get it in the Flint Store to " + ("emote".equals(item.kind()) ? "play it." : "wear it.")
					: "emote".equals(item.kind()) ? "Plays from your emote wheel in game."
					: CosmeticPreview.renderer() == null && !"cape".equals(item.kind()) ? "It shows on you once Flint draws " + category.title.toLowerCase(Locale.ROOT) + "."
					: worn(item) ? "You're wearing it. Other Flint players see it on you." : "Equip it to wear it.");
			} else if (e.outfit != null) {
				heading = e.outfit.name();
				sub = "OUTFIT";
				body = "Wears everything in it at once.";
			} else if (e.skin != null) {
				heading = e.skin.name();
				sub = "SKIN";
				body = "username".equals(e.skin.source()) ? "From the player " + e.skin.origin() + "." : "From an image address.";
			} else {
				FlintPlayers.Tag t = Objects.requireNonNull(e.badge);
				heading = badgeName(t);
				sub = "BADGE";
				body = t == FlintPlayers.worn() ? FlintPlayers.fromLauncher() ? "You're wearing it. Other Flint players see it before your name."
					: "You're wearing it: it shows before your name on nametags."
					: t == FlintPlayers.Tag.DEFAULT ? "Every Flint player's mark. Equip it to wear it instead." : "Flint gave you this mark. Equip it to wear it.";
			}
			itemName.set(heading);
			kind.set(sub);
			note.set(body);
		}

		private void paintTexts(Canvas c, float in, float tw) {
			float pitch = Lines.pitch(c);
			float ty = stage.y() + stageH + frame.u(8);
			float bottom = (model.visible() ? model.y() : main.visible() ? main.y() : y + h - in) - frame.u(10);
			// The selection's name (bold), then its kind (quiet), then a line or two of words.
			if (!itemName.text().equals(selectedTitle.text())) {
				selectedTitle.set(itemName.text());
			}
			float namePitch = pitch * 1.45F;
			MenuStyle.fitted(c, selectedTitle, x + in, ty + namePitch / 2, MenuStyle.TEXT, tw);
			ty += namePitch + d(2);
			MenuStyle.fitted(c, kind, x + in, ty + pitch / 2, Palette.withAlpha(MenuStyle.NEUTRAL, 0.9F), tw);
			ty += pitch + d(6);
			List<TextLine> lines = note.lines(c, tw);
			int fit = (int) Math.max(0, Math.min(Math.min(4, lines.size()), (bottom - ty) / pitch));
			for (int i = 0; i < fit; i++) {
				TextLine line = lines.get(i);
				int baseline = c.baselineFor(line, c.px(ty + pitch * i + pitch / 2));
				if (i == fit - 1 && fit < lines.size()) {
					// On a small window the words run out of room: the last line that fits carries the rest, cut with an
					// ellipsis, never mid-sentence with no sign that more was there.
					if (tailFrom != line || tailCount != lines.size()) {
						StringBuilder rest = new StringBuilder(line.text());
						for (int j = i + 1; j < lines.size(); j++) {
							rest.append(' ').append(lines.get(j).text());
						}
						tail = new TextLine(line.face(), rest.toString());
						tailFrom = line;
						tailCount = lines.size();
					}
					c.text(Objects.requireNonNull(tail), c.px(x + in), baseline, MenuStyle.SENTENCE_TEXT, Math.max(1, c.px(tw)));
				} else {
					c.text(line, c.px(x + in), baseline, MenuStyle.SENTENCE_TEXT);
				}
			}
		}

		/** The note's last shown line when the rest doesn't fit, rebuilt only when the wrapping changes. */
		private @Nullable TextLine tail;
		private @Nullable TextLine tailFrom;
		private int tailCount;

		/** The angle a kind's item shows best from: its back three-quarter for what's worn on the back, else its front three-quarter. */
		private static float startYaw(@Nullable String kind) {
			return switch (kind == null ? "" : kind) {
				case "cape", "wings", "back", "backpack", "jetpack" -> 155;
				default -> 28;
			};
		}

		/** Feather's preview controls' turn buttons: an eighth of a turn each press. */
		private final class Turn extends Pressable {
			private final int codepoint;

			Turn(int codepoint, String what, float degrees) {
				super(null);
				this.codepoint = codepoint;
				setAction(() -> stage.yaw = (stage.yaw + degrees + 360.0F) % 360.0F);
				name(what);
				tooltip(what);
			}

			@Override
			protected void paint(Canvas c) {
				float rad = Math.min(MenuStyle.radius(), h / 2);
				MenuStyle.block(c, x, y, w, h, rad, hover, 0);
				MenuStyle.pressed(c, x, y, w, h, rad, press);
				glyph(c, codepoint, x + w / 2, y + h / 2, h * 0.45F, Palette.lerp(MenuStyle.SENTENCE_TEXT, MenuStyle.TEXT, hover));
				MenuStyle.focusRing(c, x, y, w, h, rad, focus);
			}
		}

		/** The player on a quiet stage, turning slowly; dragging turns it. */
		private final class Stage extends Node {
			private float yaw = 160;
			private @Nullable Entry yawFor;
			private float dragFrom;
			private float yawFrom;
			private boolean dragging;
			private long lastNanos;
			private boolean previewFailed;
			private @Nullable Canvas drawCanvas;
			private @Nullable Texture drawSkin;
			private boolean drawSlim;
			private @Nullable Texture drawCape;
			private int drawX;
			private int drawY;
			private int drawW;
			private int drawH;
			private boolean drawnOk;
			private final Runnable drawPlayer = () -> {
				Canvas on = drawCanvas;
				if (on != null) {
					drawnOk = MenuHost.previewPlayer(on.frame(), drawSkin, drawSlim, drawCape, drawX, drawY, drawW, drawH, yaw, 6.0F);
				}
			};

			Stage() {
				name("Loadout preview");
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
				dragging = true;
				dragFrom = mx;
				yawFrom = yaw;
				return true;
			}

			@Override
			public void mouseDrag(float mx, float my) {
				if (dragging) {
					yaw = yawFrom - (mx - dragFrom) / Math.max(1, w) * 360.0F;
				}
			}

			@Override
			public void mouseUp(float mx, float my, int button) {
				dragging = false;
			}

			@Override
			public String narration() {
				return "Preview of your loadout. Drag to turn it.";
			}

			@Override
			protected void paint(Canvas c) {
				// Turned by the time since the last frame in nanoseconds (milliseconds would make a 144 Hz turn uneven).
				long now = Clock.nanos();
				float dt = lastNanos == 0 ? 0 : Math.min(100, (now - lastNanos) / 1_000_000.0F);
				lastNanos = now;
				// A newly selected item turns the player so it shows at once: what's worn on the back from behind, three-quarter
				// (155°), the rest from the front, three-quarter (28°). While one is selected the player holds still (drag or the
				// turn buttons turn it); with none it turns slowly.
				Entry sel = selected;
				if (sel != yawFor) {
					yawFor = sel;
					if (sel != null && sel.item != null) {
						yaw = startYaw(sel.item.kind());
					}
				}
				boolean holding = sel != null && sel.item != null;
				if (!dragging && !holding && !Kit.reduced()) {
					yaw = (yaw + dt / TURN_MILLIS * 360.0F) % 360.0F;
				}
				// Feather's viewport: no frame, the player standing in the column's whole height.
				Map<String, Item> outfit = previewOutfit();
				Item cape = outfit.get("cape");
				// The player stands 2.1 blocks in the box's height (MenuHost.previewPlayer), drawn at 15/16 (Minecraft's player
				// scale): a cape unit is a sixteenth of a block.
				float unitPixels = (c.px(y + h * 0.98F) - c.px(y + h * 0.02F)) / 2.1F / 16.0F * 0.9375F;
				Texture capeTex = cape == null ? null : capeTexture(cape, unitPixels);
				Texture skin = null;
				boolean slim = false;
				Entry e = selected;
				if (e != null && e.skin != null) {
					skin = skinTexture(e.skin);
					slim = "slim".equals(variant != null ? variant : e.skin.variant());
				} else if (applied() != null) {
					skin = appliedSkin;
					slim = appliedSlim;
				}
				boolean drawn = false;
				if (!previewFailed) {
					// The player with room around it (the draw's arguments in fields: one Runnable, nothing allocated a frame).
					drawCanvas = c;
					drawSkin = skin;
					drawSlim = slim;
					drawCape = capeTex;
					drawX = c.px(x + w * 0.04F);
					drawY = c.px(y + h * 0.02F);
					drawW = c.px(x + w * 0.96F) - drawX;
					drawH = c.px(y + h * 0.98F) - drawY;
					// A pet the 3D renderer draws is worn by the preview player (previewOutfit), seated on its shoulder exactly as in the
					// world; only a pet it can't draw (no model) is its picture, placed on the shoulder here.
					Item pet = previewPet != null && !wornIn3d(previewPet) ? previewPet : null;
					if (pet != null) {
						placePet(c);
					}
					drawnOk = false;
					try {
						CosmeticPreview.drawWearingAsIs(outfit, drawPlayer);
					} catch (RuntimeException | LinkageError err) {
						previewFailed = true;
						com.flintclient.client.FlintLog.LOGGER.warn("Flint wardrobe: the player preview failed; it shows the picture instead", err);
					} finally {
						drawCanvas = null;
					}
					drawn = drawnOk;
					if (drawn && pet != null) {
						paintPet(c, pet);
					}
				}
				if (!drawn) {
					// Where this Minecraft can't draw the player: the selection's picture.
					if (e != null && e.item != null) {
						itemPicture(c, e.item, keyOf(e.item), x + w * 0.15F, y + h * 0.1F, w * 0.7F, h * 0.8F, false);
					} else if (e != null && e.skin != null && skin != null) {
						skinFront(c, skin, slim, x, y + d(10), w, h - d(20));
					} else if (cape != null) {
						itemPicture(c, cape, keyOf(cape), x + w * 0.2F, y + h * 0.1F, w * 0.6F, h * 0.8F, false);
					}
				}
			}

			/** The pet's box beside the player (window pixels), set by {@link #placePet}. */
			private int petX;
			private int petY;
			private int petW;
			private int petH;

			/**
			 * A pet the 3D renderer can't draw (a picture only): its picture perched where the seat of the shared PET SEAT spec is
			 * (ModelPose.seat). The player stands in the box at {@code drawH / 2.1} pixels a block, 0.95 blocks above its feet at
			 * the box's middle (MenuHost.previewPlayer), drawn at 15/16: the right shoulder's top is 1.5 × 15/16 blocks above the
			 * feet, 6.75 px right of the centre line (the viewer's left from the front, following the body's turn).
			 */
			private void placePet(Canvas c) {
				float unit = drawH / 2.1F;
				float midX = drawX + drawW / 2.0F;
				float midY = drawY + drawH / 2.0F;
				float pw = unit * 0.3F;
				float ph = unit * 0.36F;
				double a = Math.toRadians(yaw);
				float shoulderX = midX - unit * (6.75F / 16 * 0.9375F) * (float) Math.cos(a);
				float shoulderY = midY - unit * (1.5F * 0.9375F - 0.95F);
				// Keep the whole pet inside the preview box (device pixels, as drawX/unit are).
				float minX = c.px(x + w * 0.02F);
				float maxX = c.px(x + w * 0.98F);
				float cx = Math.max(minX + pw / 2, Math.min(maxX - pw / 2, shoulderX));
				petX = Math.round(cx - pw / 2);
				petY = Math.round(shoulderY - ph);
				petW = Math.max(1, Math.round(pw));
				petH = Math.max(1, Math.round(ph));
			}

			/**
			 * The pet beside the player: the pet renderer's (animated, turned with the player), else its picture, breathing. The
			 * picture is drawn whole-pixel crisp from the front.
			 */
			private void paintPet(Canvas c, Item pet) {
				if (PetPreview.draw(c.frame(), pet, petX, petY, petW, petH, yaw, Kit.reduced() ? 0 : epochMillis)) {
					return;
				}
				CosmeticShelf.Poster picture = pet.art() >= 0 ? shelf.poster(keyOf(pet), who, pet, true) : null;
				if (picture == null) {
					return;
				}
				// Its feet on the floor: the visible pixels fitted to the box (whatever padding the picture has), their bottom on its bottom
				// edge, bobbing a little.
				float fit = Math.min(petW / (float) picture.boxW, petH / (float) picture.boxH);
				int pw = Math.max(1, Math.round(picture.boxW * fit));
				int ph = Math.max(1, Math.round(picture.boxH * fit));
				int bob = Math.round(petBob(c, ph / c.scale(), epochMillis) * c.scale());
				c.textureRegion(picture.texture, petX + (petW - pw) / 2, petY + petH - ph + bob, pw, ph, picture.boxX, picture.boxY, picture.boxW, picture.boxH,
					picture.width, picture.height, 0xFFFFFFFF);
			}
		}
	}

	/** Whether the 3D renderer draws {@code pet} on the preview player (it has a model, and this game draws pets). */
	private static boolean wornIn3d(Item pet) {
		CosmeticPreview.Renderer r = CosmeticPreview.renderer();
		return pet.model() != null && r != null && r.draws("pet");
	}

	/** The preview's outfit, slot by slot ({@link CosmeticKinds#SLOTS}), as it was last made, and the map made of it. */
	private final Item[] outfitNow = new Item[CosmeticKinds.SLOTS.size()];
	private final Item[] outfitWas = new Item[CosmeticKinds.SLOTS.size()];
	private Map<String, Item> outfitMap = Map.of();
	/** The preview's pet (the selection's, else the one worn), as {@link #previewOutfit} last worked it out; null: none. */
	private @Nullable Item previewPet;
	/** The account's items by id, for the list it was made of. */
	private final Map<String, Item> ownedById = new HashMap<>();
	private @Nullable Cosmetics ownedByIdFor;

	/** Each item's key in the shelf ({@link CosmeticShelf#key}), made once per item (drawing allocates nothing). */
	private final Map<Item, String> shelfKeys = new java.util.IdentityHashMap<>();

	private String keyOf(Item item) {
		String key = shelfKeys.get(item);
		if (key == null) {
			if (shelfKeys.size() > 2048) {
				shelfKeys.clear();
			}
			key = CosmeticShelf.key(item);
			shelfKeys.put(item, key);
		}
		return key;
	}

	private @Nullable Item ownedItem(@Nullable String id) {
		Cosmetics c = shown;
		if (c != ownedByIdFor) {
			ownedByIdFor = c;
			ownedById.clear();
			if (c != null) {
				for (Item item : c.items()) {
					ownedById.put(item.id(), item);
				}
			}
		}
		return id == null || id.isEmpty() ? null : ownedById.get(id);
	}

	/**
	 * What the preview player wears: what is worn now, with the selection (owned or not) in its slot. Worked out slot by slot
	 * every frame without allocating; the map handed to the renderer is made again only when a slot changed.
	 */
	private Map<String, Item> previewOutfit() {
		Cosmetics c = shown;
		Entry sel = selected;
		List<String> slots = CosmeticKinds.SLOTS;
		for (int i = 0; i < slots.size(); i++) {
			String slot = slots.get(i);
			Item item;
			if (sel != null && sel.outfit != null) {
				item = ownedItem(sel.outfit.slots().get(slot));
			} else {
				String id = wearing.containsKey(slot) ? wearing.get(slot) : c == null ? null : c.worn(slot);
				item = ownedItem(id);
				Item tried = tryOn.get(slot);
				if (tried != null) {
					item = tried;
				}
				if (sel != null && sel.item != null && slot.equals(sel.item.slot())) {
					item = sel.item;
				}
			}
			outfitNow[i] = item;
		}
		previewPet = null;
		for (int i = 0; i < slots.size(); i++) {
			if ("pet".equals(slots.get(i))) {
				previewPet = outfitNow[i];
			}
		}
		boolean changed = false;
		for (int i = 0; i < outfitNow.length; i++) {
			changed |= outfitNow[i] != outfitWas[i];
		}
		if (changed) {
			System.arraycopy(outfitNow, 0, outfitWas, 0, outfitNow.length);
			Map<String, Item> out = new LinkedHashMap<>();
			for (int i = 0; i < slots.size(); i++) {
				// A pet is worn by the preview player when the 3D renderer draws it (seated on the shoulder as in the world);
				// one it can't is its picture, placed on the shoulder by the Stage.
				if (outfitNow[i] != null && (!"pet".equals(slots.get(i)) || wornIn3d(outfitNow[i]))) {
					out.put(slots.get(i), outfitNow[i]);
				}
			}
			outfitMap = java.util.Collections.unmodifiableMap(out);
		}
		return outfitMap;
	}

	// ---------- small controls ----------

	/**
	 * A compact square button with one icon that opens a short menu of choices (sort, filter); its tooltip and narration say
	 * the current choice, and a small dot marks it while that isn't the first.
	 */
	private final class MenuButton extends Pressable {
		private final int codepoint;
		private final String what;
		private List<String> options;
		private final java.util.function.IntSupplier current;
		private final IntConsumer onPick;
		private int tipFor = -1;
		private final Label value = new Label(Type.ROW_LABEL, "");

		MenuButton(int codepoint, String what, List<String> options, java.util.function.IntSupplier current, IntConsumer onPick) {
			super(null);
			this.codepoint = codepoint;
			this.what = what;
			this.options = options;
			this.current = current;
			this.onPick = onPick;
			setAction(this::open);
			name(what);
		}

		private void open() {
			screen.showModal(new Choices(this, options, Math.min(current.getAsInt(), options.size() - 1), onPick));
		}

		/** New choices (the Store's collections as they come). */
		void options(List<String> now) {
			if (!now.equals(options)) {
				options = now;
				tipFor = -1;
			}
		}

		@Override
		public String narration() {
			return what + ": " + options.get(current.getAsInt()) + ", button";
		}

		@Override
		protected void paint(Canvas c) {
			int now = Math.min(current.getAsInt(), options.size() - 1);
			if (now != tipFor) {
				tipFor = now;
				tooltip(what + ": " + options.get(now));
				value.set(options.get(now));
			}
			float rad = MenuStyle.radius();
			boolean set = now != 0;
			// Feather's select (the collection select): a block, its value, the caret on the right.
			MenuStyle.block(c, x, y, w, h, rad, hover, 0);
			int ink = set ? MenuStyle.TEXT : Palette.lerp(MenuStyle.SENTENCE_TEXT, MenuStyle.TEXT, hover);
			float gs = h * 0.36F;
			float in = Math.min(d(14), h * 0.35F);
			if (w > h * 2.2F) {
				glyph(c, codepoint, x + in + gs / 2, y + h / 2, gs, Palette.withAlpha(ink, 0.8F));
				float tx = x + in + gs + d(8);
				float caret = h * 0.3F;
				MenuStyle.fitted(c, value, tx, y + h / 2, ink, Math.max(d(8), x + w - in - caret - d(6) - tx));
				glyph(c, CARET, x + w - in - caret / 2, y + h / 2, caret, Palette.lerp(MenuStyle.NEUTRAL, MenuStyle.TEXT, hover));
			} else {
				glyph(c, codepoint, x + w / 2, y + h / 2, gs, ink);
			}
			if (set) {
				SocialParts.dot(c, x + w - d(6), y + d(6), d(5), MenuStyle.ACCENT);
			}
			MenuStyle.focusRing(c, x, y, w, h, rad, focus);
		}
	}

	/** The short menu a {@link MenuButton} opens under itself: its choices, the current one ticked; a click outside closes it. */
	private static final class Choices extends Node {
		private final Node anchor;
		private final List<Label> labels = new ArrayList<>();
		private final int chosen;
		private final IntConsumer onPick;
		private float mx;
		private float my;
		private float mw;
		private float rowH;

		Choices(Node anchor, List<String> options, int chosen, IntConsumer onPick) {
			this.anchor = anchor;
			for (String o : options) {
				labels.add(new Label(Type.SEGMENT, o));
			}
			this.chosen = chosen;
			this.onPick = onPick;
			name("Choices");
		}

		@Override
		public boolean interactive() {
			return true;
		}

		@Override
		protected void layout() {
			Canvas c = measure();
			float widest = 0;
			for (Label l : labels) {
				widest = Math.max(widest, l.width(c));
			}
			rowH = d(36);
			mw = widest + d(48);
			mx = Math.max(x + d(8), Math.min(anchor.right() - mw, x + w - mw - d(8)));
			my = anchor.bottom() + d(6);
			if (my + labels.size() * rowH + d(8) > y + h) {
				my = anchor.y() - d(6) - labels.size() * rowH - d(8);
			}
		}

		private int at(float px, float py) {
			if (px < mx || px > mx + mw || py < my + d(4)) {
				return -1;
			}
			int i = (int) ((py - my - d(4)) / rowH);
			return i < labels.size() ? i : -1;
		}

		@Override
		public boolean mouseDown(float px, float py, int button) {
			int i = at(px, py);
			if (screen() != null) {
				screen().closeModal(this);
			}
			if (i >= 0 && button == Kit.LEFT_BUTTON) {
				onPick.accept(i);
			}
			return true;
		}

		@Override
		protected void paint(Canvas c) {
			float h0 = labels.size() * rowH + d(8);
			MenuStyle.framed(c, mx, my, mw, h0, MenuStyle.radius(), MenuStyle.CARD, MenuStyle.CARD_EDGE_HOVER);
			int hot = screen() == null ? -1 : at(screen().mouseX(), screen().mouseY());
			for (int i = 0; i < labels.size(); i++) {
				float ry = my + d(4) + i * rowH;
				if (i == hot) {
					MenuStyle.box(c, mx + d(4), ry, mw - d(8), rowH, MenuStyle.radius(), Palette.withAlpha(MenuStyle.TEXT, 0.06F));
				}
				if (i == chosen) {
					glyph(c, CHECK, mx + d(18), ry + rowH / 2, d(10), MenuStyle.TEXT);
				}
				MenuStyle.text(c, labels.get(i), mx + d(32), ry + rowH / 2, i == chosen || i == hot ? MenuStyle.TEXT : MenuStyle.SENTENCE_TEXT);
			}
		}
	}

	/** A row of two options, one chosen, in Flint's chip look (the chosen one white): Username | Image URL, Classic | Slim. */
	static final class Choice extends Pressable {
		private final List<Label> labels = new ArrayList<>();
		private final IntConsumer onPick;
		private int chosen;
		private int hot = -1;
		private float slide = -1;
		/** The option a click (or Enter: the next one) picks. */
		private int pending = -1;

		Choice(List<String> options, IntConsumer onPick) {
			super(null);
			for (String o : options) {
				labels.add(new Label(Type.SEGMENT, o));
			}
			this.onPick = onPick;
			setAction(() -> pick(pending >= 0 ? pending : (chosen + 1) % labels.size()));
		}

		void select(int i) {
			chosen = Math.max(0, Math.min(labels.size() - 1, i));
		}

		@Override
		public float prefWidth() {
			Canvas c = measure();
			// Every option as wide as the widest, so the chosen one's highlight fits each.
			float widest = 0;
			for (Label l : labels) {
				widest = Math.max(widest, l.width(c));
			}
			return labels.size() * (widest + 2 * d(12)) + 2 * d(3);
		}

		private int at(float mx) {
			float segment = (w - 2 * d(3)) / labels.size();
			return Math.max(0, Math.min(labels.size() - 1, (int) ((mx - x - d(3)) / segment)));
		}

		@Override
		public void mouseUp(float mx, float my, int button) {
			pending = at(mx);
			super.mouseUp(mx, my, button);
			pending = -1;
		}

		private void pick(int i) {
			if (i != chosen) {
				chosen = i;
				onPick.accept(i);
			}
		}

		@Override
		public String narration() {
			return accessibleName() + ": " + labels.get(chosen).text() + ", " + (chosen + 1) + " of " + labels.size();
		}

		@Override
		protected void paint(Canvas c) {
			float rad = MenuStyle.radius();
			MenuStyle.framed(c, x, y, w, h, rad, MenuStyle.SEARCH, MenuStyle.SEARCH_EDGE);
			float segment = (w - 2 * d(3)) / labels.size();
			slide = slide < 0 || Kit.reduced() ? chosen : Kit.approach(slide, chosen, 0.25F);
			hot = hover > 0.01F && screen() != null ? at(screen().mouseX()) : -1;
			float sx = x + d(3) + slide * segment;
			MenuStyle.box(c, sx, y + d(3), segment, h - 2 * d(3), Math.max(0, rad - d(2)), MenuStyle.CHIP_SELECTED);
			for (int i = 0; i < labels.size(); i++) {
				int ink = i == chosen ? MenuStyle.CHIP_SELECTED_TEXT : Palette.lerp(MenuStyle.NEUTRAL, MenuStyle.TEXT, hot == i ? 0.8F : 0.2F);
				MenuStyle.centered(c, labels.get(i), x + d(3) + segment * i + segment / 2, y + h / 2, ink, segment - d(6));
			}
			MenuStyle.focusRing(c, x, y, w, h, rad, focus);
		}
	}
}
