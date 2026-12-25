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
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsTopBar;
import com.flintclient.client.ui.kit.ds.DsChip;
import com.flintclient.client.ui.kit.ds.DsChipFace;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsSound;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsSegmented;
import com.flintclient.client.ui.kit.ds.DsType;
import com.flintclient.client.ui.kit.ds.DsSearch;
import com.flintclient.client.ui.kit.ds.DsMotion;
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
 * the Merit, "$5.94 · 1,615 Merits"), with a search and compact sort and filter menus.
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

	/**
	 * 1.0.9: the page's glyphs are the kit's Tabler icons (one family, from the atlas), picked by the old codepoint so every
	 * caller stays as it was; a codepoint with no Tabler match falls back to the cube placeholder.
	 */
	static void glyph(Canvas c, int codepoint, float cx, float cy, float size, int argb) {
		com.flintclient.client.ui.kit.ds.DsIcons.drawCentered(c, tabler(codepoint), cx, cy, size, argb);
	}

	/** The Tabler icon for a Font Awesome codepoint this page used. */
	static com.flintclient.client.ui.kit.ds.DsIcon tabler(int codepoint) {
		return switch (codepoint) {
			case 0xF024 -> com.flintclient.client.ui.kit.ds.DsIcon.CAPE;
			case 0xF56B -> com.flintclient.client.ui.kit.ds.DsIcon.WINGS;
			case 0xF8C0 -> com.flintclient.client.ui.kit.ds.DsIcon.CROWN;
			case 0xE2CA -> com.flintclient.client.ui.kit.ds.DsIcon.SPARKLES;
			case 0xF1B0 -> com.flintclient.client.ui.kit.ds.DsIcon.PAW;
			case 0xF3ED -> com.flintclient.client.ui.kit.ds.DsIcon.SHIELD;
			case 0xF256 -> com.flintclient.client.ui.kit.ds.DsIcon.HAND_STOP;
			case 0xF118 -> com.flintclient.client.ui.kit.ds.DsIcon.MOOD_SMILE;
			case 0xF553 -> com.flintclient.client.ui.kit.ds.DsIcon.SHIRT;
			case 0xF141 -> com.flintclient.client.ui.kit.ds.DsIcon.DOTS;
			case 0xF5FD -> com.flintclient.client.ui.kit.ds.DsIcon.STACK_2;
			case 0xF4FF -> com.flintclient.client.ui.kit.ds.DsIcon.USER;
			case 0xF559 -> com.flintclient.client.ui.kit.ds.DsIcon.BADGE;
			case 0xF023 -> com.flintclient.client.ui.kit.ds.DsIcon.LOCK;
			case 0xF3C1 -> com.flintclient.client.ui.kit.ds.DsIcon.LOCK_OPEN;
			case 0xF00C -> com.flintclient.client.ui.kit.ds.DsIcon.CHECK;
			case 0xF160 -> com.flintclient.client.ui.kit.ds.DsIcon.ARROWS_SORT;
			case 0xF0B0 -> com.flintclient.client.ui.kit.ds.DsIcon.FILTER;
			case 0xF058, 0xF14A -> com.flintclient.client.ui.kit.ds.DsIcon.CIRCLE_CHECK;
			case 0xF0C8 -> com.flintclient.client.ui.kit.ds.DsIcon.CIRCLE;
			case 0xF015 -> com.flintclient.client.ui.kit.ds.DsIcon.HOME;
			case 0xF005 -> com.flintclient.client.ui.kit.ds.DsIcon.STAR_FILLED;
			case 0xF185 -> com.flintclient.client.ui.kit.ds.DsIcon.SUN;
			case 0xF186 -> com.flintclient.client.ui.kit.ds.DsIcon.MOON;
			case 0xF00D -> com.flintclient.client.ui.kit.ds.DsIcon.X;
			case 0xF3A5 -> com.flintclient.client.ui.kit.ds.DsIcon.SHOPPING_BAG;
			case 0xF0D7 -> com.flintclient.client.ui.kit.ds.DsIcon.CHEVRON_DOWN;
			case 0xF2EA -> com.flintclient.client.ui.kit.ds.DsIcon.ROTATE_2;
			case 0xF2F9 -> com.flintclient.client.ui.kit.ds.DsIcon.ROTATE_CLOCKWISE_2;
			default -> com.flintclient.client.ui.kit.ds.DsIcon.CUBE;
		};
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

	private final Label title = new Label(Type.HEADER_TITLE, "Cosmetics");
	private final Label total = new Label(Type.CAPTION, "");
	private final Label stale = new Label(Type.CAPTION, "Offline · the Store's last list");
	private final List<Tab> tabs = new ArrayList<>();
	/** The Owned view's kinds, as chips over its cards, and the room they take (0 outside that view). */
	private final List<Chip> chips = new ArrayList<>();
	private float chipsH;
	/** Everything the account owns of the Store's kinds (the "Owned cosmetics" row's count). */
	private int ownedTotal;
	private final StoreButton storeButton;
	/** 1.0.9: the one shared top bar (Cosmetics / Store, the Merit balance, Esc and close). */
	private final DsTopBar topBar;
	private final MeritChip meritChip = new MeritChip();
	private final CloseButton closeButton;
	private final DsSearch search;
	private final MenuButton sortButton;
	/** All or only the animated ones (a kind lists what isn't owned, the Owned view what is: nothing else to filter by). */
	private final MenuButton filterButton;
	private final Button saveOutfit;
	private final SocialParts.Field skinField;
	private final Choice sourceChoice;
	private final Button addSkin;
	private final Lines notice = new Lines(Type.ROW_NOTE, "");
	private int noticeDot = DsTheme.TEXT_3;
	private final FriendsPage.Stack column = new FriendsPage.Stack(d(16));
	private final ScrollView view;
	private final Wheel wheel = new Wheel();
	private final Grid grid = new Grid();
	private final Loadout loadout;
	/** Cosmetics → Badges (v2): its own page, given the stage's place and the list's while Badges is open. */
	private final BadgesPage badgesPage;
	/** The last badge pick the Store refused (Badges shows it), null once a new pick goes out or one lands. */
	private @Nullable String badgeError;
	private final DsButton retry;
	private final TextLine emptyLine = DsType.line(DsType.BODY, ""); // the kit ramp
	/** The Store with nothing to show (no Flint app, or the Store didn't answer): one compact card, one action (review T5). */
	private final TextLine offlineTitle = DsType.line(DsType.TITLE, "");
	private final com.flintclient.client.ui.kit.Wrap offlineBody = new com.flintclient.client.ui.kit.Wrap(DsType.BODY, "");
	private float offX;
	private float offY;
	private float offW;
	private float offH;
	/** The offline card's one action when the game wasn't started from the Flint app: the Store on the web. */
	private final DsButton visitStore;
	private final Button emptyAction;
	/** Cosmetics (v2): the list's Get more, opening the Flint Store. */
	private final DsButton getMore;
	/** Cosmetics (v2): the list's heading, "Your capes" and "5 owned", on the controls row's middle line ({@code headingY}). */
	private final TextLine headingTitle = DsType.line(DsType.TITLE, "");
	private final TextLine headingCount = DsType.line(DsType.CAPTION, "");
	private float headingY = -1;
	/** Under "You own every cape.": the Owned view on that kind. */
	private final Button seeOwned;
	private final Button allCreators;
	private final MenuButton storeSortButton;
	private final SocialParts.Icon backButton;
	/** The player chose where to look (the window opens on Owned cosmetics until they do, when they own anything). */
	private boolean navigated;
	/** The open kind owns nothing and lists the Store's items of it instead (1.0.9: never an empty page). */
	private boolean featuredEmpty;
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
		qaShown = new java.lang.ref.WeakReference<>(this);
		topBar = add(new DsTopBar(new String[] {"Cosmetics", "Store"}, null, store ? 1 : 0,
			i -> switchTo(i == 1)));
		topBar.addRight(meritChip);
		meritChip.setVisible(merits >= 0);
		topBar.onClose(screen::closeWindow);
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
		moreTab = add(new Tab(Category.CAPES, Tab.MORE));
		moreTab.setVisible(false);
		storeButton = add(new StoreButton());
		closeButton = add(new CloseButton());
		for (Category c : KINDS) {
			chips.add(add(new Chip(c)));
		}
		search = add(new DsSearch("Search"));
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
		// The edge fade is the kit's usual short band (VIEW_FADE), not a share of this view's long wheel step (a quarter of the
		// view at 1280 x 720), so the first row the layout keeps above it is drawn whole.
		view.flatBar(DsTheme.TEXT_4, d(8), d(90)).fadeEdges(VIEW_FADE);
		loadout = add(new Loadout());
		badgesPage = add(new BadgesPage(new BadgesPage.Host() {
			@Override
			public void wear(FlintPlayers.Tag tag) {
				wearBadge(tag);
			}

			@Override
			public boolean sending() {
				return badgeSending;
			}

			@Override
			public @Nullable String error() {
				return badgeError;
			}

			@Override
			public void close() {
				// Unframed: Badges is a tab of this page, nothing to close.
			}
		}, false));
		badgesPage.setVisible(false);
		// A real button under the problem's words (review 12-22): the one way on when the list didn't come.
		retry = add(new DsButton("Try again", DsButton.Kind.SECONDARY, this::load));
		visitStore = add(new DsButton("Visit the Flint Store", DsButton.Kind.PRIMARY,
			() -> MenuHost.openTrusted(com.flintclient.client.control.store.StoreEndpoint.DEFAULT_BASE + "/cosmetics/")));
		visitStore.setVisible(false);
		emptyAction = add(new Button("Open the Flint Store", Glyph.GEM, PageControls.Look.PLAIN,
			() -> com.flintclient.client.ui.FlintScreens.openStore(screen)));
		seeOwned = add(new Button("See Owned cosmetics", null, PageControls.Look.PLAIN, () -> show(category, true)));
		getMore = add(new DsButton("Get more", DsButton.Kind.SECONDARY, () -> com.flintclient.client.ui.FlintScreens.openStore(screen)));
		getMore.name("Get more in the Flint Store");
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
			// 1.0.9: the top bar shows the Merit balance on Cosmetics too.
			loadWallet();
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
		// 1.0.9: Esc closes the top layer first (an item's page, a partner's storefront, a collection), then the screen.
		if (itemPage != null || homeView && homeCollection != null || creatorsView && openCreator != null) {
			back();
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
				default -> sentence(code, "Couldn't load your cosmetics right now.");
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
		badgeError = null;
		client.run(() -> link.badgeSet(player, tag.key()), got -> {
			badgeSending = false;
			badgeError = null;
			if (player.equals(client.playing())) {
				FlintPlayers.fromLauncher(got.badges(), got.badge());
				invalidate();
			}
		}, code -> {
			badgeSending = false;
			if (player.equals(client.playing())) {
				FlintPlayers.restorePick(before);
				String why = switch (code) {
					case "unreachable" -> "Flint isn't running any more. Open the Flint app, then try again.";
					case "bad request" -> "This copy of the Flint app can't save your badge yet. Update Flint.";
					case "timeout" -> "The Flint Store took too long to answer. Try again.";
					default -> code;
				};
				badgeError = why;
				invalidate();
				say(why, DsTheme.WARNING);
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
				say("You're offline: what you wear can't change right now.", DsTheme.WARNING);
				DsSound.error();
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
		if (id != null) {
			// The equip's confirm, at the pick (the look changes at once); taking off is silent.
			DsSound.confirm();
		}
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
				com.flintclient.client.control.sound.MenuSounds.outcome(true);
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
			say((want.isEmpty() ? "Couldn't take that off: " : "Couldn't wear that: ") + reason(code), DsTheme.WARNING);
			com.flintclient.client.control.sound.MenuSounds.outcome(false);
		});
	}

	private static String reason(String code) {
		return switch (code) {
			case "unreachable" -> "Flint isn't running any more.";
			case "bad request" -> "this copy of the Flint app can't do that yet. Update Flint.";
			case "timeout" -> "the Flint Store took too long to answer.";
			case "account" -> "Flint is using another account than this game.";
			default -> sentence(code, "the Flint Store didn't take it.");
		};
	}

	/**
	 * What a Flint answer says, as the player reads it: the app's own sentence as it is, a bare code ("not here", "signed_out")
	 * never: {@code fallback} instead (review 12-22: a failed list showed the code).
	 */
	static String sentence(String code, String fallback) {
		return code != null && code.endsWith(".") && code.indexOf(' ') > 0 ? code : fallback;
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

	/** The Store's gift page for {@code item} (the reference design's Gift Player): the Store asks whom it is for. */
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

	// ---------- the studio (v2): product renders, accents ----------

	/** A Store card's corner radius and its price row's height (units: 14 and 30 design px). */
	private static final float CARD_R = 7;
	private static final float PRICE_ROW_MIN = 15;

	/** The card price row: the STRONG amount and its Merit mark, never shorter than the type on the kit ramp (units). */
	private static float priceRowH() {
		return Math.max(PRICE_ROW_MIN, DsType.lineHeight(DsType.STRONG) + 2);
	}
	/** The cameras (degrees; 0 faces you): a Store card, then the hero and every other worn cape (from behind, three-quarter). */
	private static final float STORE_CARD_YAW = 152;
	private static final float HERO_YAW = 150;
	/** The hover's Try on was pressed: the item page opens on your own player instead of the mannequin. */
	private boolean storeTryOn;

	/** A Store card's stage height for a card {@code w} wide: the render area about as tall as the card is wide. */
	static float storeStageH(float w) {
		return w * 0.985F;
	}

	/** A Cosmetics tile's stage height for a tile {@code w} wide (v2: 176 over 172). */
	static float ownedStageH(float w) {
		return w * 1.02F;
	}

	/** A Cosmetics tile's height: its stage, its name and one line. */
	static float ownedTileH(float w) {
		return ownedStageH(w) + Ds.S12 + DsType.lineHeight(DsType.STRONG) + 1 + DsType.lineHeight(DsType.CAPTION) + Ds.S12;
	}

	/** A page shorter than this many window pixels (854 × 480) tightens the Store's hero and cards so a whole row of cards shows. */
	private static final int SHORT_PAGE_PX = 800;
	/** The scroll view's fade at an edge with more beyond it (units): the first row ends above it, so it is drawn whole. */
	private static final float VIEW_FADE = 20;
	/** The least a Store card's picture is cut down to (units) in a short window. */
	private static final float STORE_STAGE_MIN = 64;
	/** A Store card's least width (units) when a short window takes more cards to a row: about the 1080p card's. */
	private static final float STORE_CARD_MIN_W = 140;
	/** The tallest a Store card's picture may be in this window (units): set by the layout, so the first row fits whole. */
	private float storeStageCap = Float.MAX_VALUE;
	/** The least a Cosmetics tile's picture is cut down to (units), and the tallest it may be in this window (set by the layout). */
	private static final float OWNED_STAGE_MIN = 40;
	private float ownedStageCap = Float.MAX_VALUE;

	/** A Cosmetics tile's picture height for a tile {@code w} wide in this window: shorter only when the first row wouldn't fit. */
	private float ownedStage(float w) {
		return Math.min(ownedStageH(w), ownedStageCap);
	}

	/** A Store card's picture height for a card {@code w} wide in this window: as tall as wide, unless the window is short. */
	private float storeStage(float w) {
		return Math.min(storeStageH(w), storeStageCap);
	}

	/** A Store card's height for a card {@code w} wide: the stage, then the name, who made it and the price row. */
	static float storeCardH(float w) {
		return storeStageH(w) + Ds.S12 + DsType.lineHeight(DsType.STRONG) + 1 + DsType.lineHeight(DsType.CAPTION) + Ds.S12 + priceRowH() + Ds.S16;
	}

	/** The key a still render was asked for, made again only when its item, kind of shot or size changes (no string a frame). */
	private static final class ShotKey {
		private @Nullable Item item;
		private StudioRender.@Nullable Shot shot;
		private int w;
		private int h;
		private int skin = -1;
		private String key = "";

		/** The still's key: the item, the shot, the size and the wearer's skin (made again only when one of them changes). */
		String of(String itemKey, Item item, StudioRender.Shot shot, int w, int h, int skin) {
			if (item != this.item || shot != this.shot || w != this.w || h != this.h || skin != this.skin) {
				this.item = item;
				this.shot = shot;
				this.w = w;
				this.h = h;
				this.skin = skin;
				key = itemKey + "|" + shot.ordinal() + "|" + w + "x" + h + "|" + skin;
			}
			return key;
		}
	}

	/** A cape's picture when it is here (decoded on the pool, null meanwhile): the renders are made from it. */
	private CosmeticShelf.@Nullable CapeArt artOf(@Nullable Item item) {
		return item != null && "cape".equals(item.kind()) ? shelf.capeArt(item) : null;
	}

	/** Who made {@code item} when the Store's partners list it ("Defox"), else null. Made again only when the partners change. */
	private @Nullable String makerOf(Item item) {
		List<Creator> all = creatorList;
		if (all != makersFor) {
			makersFor = all;
			makers.clear();
			if (all != null) {
				for (Creator cr : all) {
					for (String id : cr.preview()) {
						makers.putIfAbsent(id, cr.name());
					}
				}
			}
			Creator open = openCreator;
			SocialLink.Storefront front = storefront;
			if (open != null && front != null) {
				for (Item i : front.items()) {
					makers.put(i.id(), open.name());
				}
			}
		}
		return makers.get(item.id());
	}

	private final Map<String, String> makers = new HashMap<>();
	private @Nullable List<Creator> makersFor;

	/**
	 * Draws {@code item}'s still render ({@link StudioRender}) in the pixel box, asking for it the first time; false while it is
	 * made (or where it can't be: not a cape, its picture not here yet).
	 */
	private boolean drawShot(Canvas c, Item item, StudioRender.Shot shot, ShotKey memo, int bx, int by, int bw, int bh, float yaw, float pitch,
		float feet, float tall) {
		if (bw <= 4 || bh <= 4) {
			return false;
		}
		// The wearer: the account's own skin (owner 12-20: one picture, the player's own; never a grey figure while it comes).
		int[] wearer = shot == StudioRender.Shot.WEARING ? Studio.wearer() : null;
		if (shot == StudioRender.Shot.WEARING && wearer == null && AccountSkin.waiting()) {
			return false;
		}
		boolean own = wearer != null && wearer == AccountSkin.pixels();
		String key = memo.of(keyOf(item), item, shot, bw, bh, own ? AccountSkin.version() : -1);
		Texture t = Studio.get(key);
		if (t == null && !Studio.asked(key)) {
			CosmeticShelf.CapeArt art = artOf(item);
			if (art == null && "cape".equals(item.kind())) {
				// Not here yet (the Store's items aren't preloaded with the account's own): ask for its picture, first in line.
				shelf.poster(keyOf(item), client.playing(), item, true);
			}
			int[] skin = wearer;
			boolean slim = own && AccountSkin.slim();
			if (art != null && (shot == StudioRender.Shot.SLAB || skin != null)) {
				CapePng.Image img = art.image();
				Studio.shot(key, bw, bh, () -> StudioRender.render(shot, skin, slim, img.argb(), img.width(), img.height(), yaw, pitch, bw, bh, feet, tall));
			}
		}
		if (t == null) {
			return false;
		}
		c.texture(t, bx, by, bw, bh, bw, bh, 0xFFFFFFFF);
		return true;
	}

	/**
	 * One product on a stage (the pixel box, its feet line {@code feetY}): its contact shadow and rim light, then the render: a
	 * cape on the mannequin from behind, three-quarter; a pet standing on the floor; another kind's model in the middle. True
	 * when it drew.
	 */
	private boolean paintProduct(Canvas c, Item it, ShotKey key, int bx, int by, int bw, int bh, int feetY, float yaw, float pitch, boolean animate) {
		float cx = bx + bw / 2.0F;
		if ("cape".equals(it.kind()) && Studio.mannequin() != null) {
			Studio.contact(c, cx, feetY, bh * 0.30F);
			return drawShot(c, it, StudioRender.Shot.WEARING, key, bx, by, bw, bh, yaw, pitch, 0.93F, 0.78F);
		}
		if ("pet".equals(it.kind())) {
			float ps = Math.min(bw, bh) * 0.52F;
			Studio.contact(c, cx, feetY, ps * 0.56F);
			int pw = Math.max(1, Math.round(ps));
			if (PetPreview.draw(c.frame(), it, Math.round(cx - ps / 2), feetY - pw, pw, pw, PET_TILE_YAW, Kit.reduced() ? 0 : epochMillis)) {
				return true;
			}
		} else {
			Studio.contact(c, cx, feetY, bh * 0.34F);
		}
		float us = c.unitScale();
		float s = Math.min(bw, bh) * 0.7F;
		itemPicture(c, it, keyOf(it), (cx - s / 2) / us, (feetY - s * 1.02F) / us, s / us, s / us, false, animate);
		return true;
	}

	/**
	 * A tag on a picture ("Animated", "Trying on", "Equipped"): one of the kit's two chip faces (NEUTRAL, or ACCENT for what you
	 * wear), laid on the theme's first surface so the render under it never shows through; its width.
	 */
	private float paintGlassChip(Canvas c, float cx, float cy, TextLine word, DsChipFace face) {
		float h = DsChipFace.TAG_HEIGHT;
		float w = Ds.S8 + DsPaint.width(c, word) + Ds.S8;
		face.paintOn(c, cx, cy, w, h, 0, DsTheme.SURFACE_1);
		DsPaint.text(c, word, cx + Ds.S8, cy + h / 2, w, face.ink(0));
		return w;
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
			say("This copy of the Flint app can't set your emote wheel yet. Update Flint.", DsTheme.WARNING);
			return;
		}
		if (c.stale()) {
			say("You're offline: your emote wheel can't change right now.", DsTheme.WARNING);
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
			say("Couldn't change your emote wheel: " + reason(code), DsTheme.WARNING);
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
			say("Wear something first, then save it as an outfit.", DsTheme.WARNING);
			return;
		}
		Outfits outfits = Outfits.get();
		String name = outfits.nextName(player);
		if (!outfits.save(player, name, worn, System.currentTimeMillis())) {
			say("You have " + Outfits.MAX + " outfits, the most Flint keeps. Delete one first.", DsTheme.WARNING);
			return;
		}
		say("Saved as " + name + ".", DsTheme.SUCCESS);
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
			DsTheme.SUCCESS);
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
			say(byUrl ? "Paste the address of a skin picture (a 64×64 PNG)." : "Type a Minecraft username.", DsTheme.WARNING);
			return;
		}
		if (!byUrl && !text.matches("[A-Za-z0-9_]{1,25}")) {
			say("A Minecraft username has only letters, digits and _.", DsTheme.WARNING);
			return;
		}
		if (byUrl && !text.regionMatches(true, 0, "https://", 0, 8) && !text.regionMatches(true, 0, "http://", 0, 7)) {
			say("That isn't a web address. Paste the picture's full https:// address.", DsTheme.WARNING);
			return;
		}
		adding = true;
		addSkin.setText("Adding…");
		say(byUrl ? "Checking the picture…" : "Looking up " + text + "…", DsTheme.TEXT_3);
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
					+ " Choose Classic or Slim, then Apply.", DsTheme.SUCCESS);
			}
		}, code -> {
			adding = false;
			addSkin.setText("Add");
			say(skinReason(code), DsTheme.WARNING);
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

	/**
	 * The skin the account's own player wears in the Store's live pictures (hero, item page): one applied here this session,
	 * else the account's own as its profile has it ({@link AccountSkin}), else null (the game's own).
	 */
	private @Nullable Texture ownSkin() {
		Texture a = applied();
		return a != null ? a : AccountSkin.texture();
	}

	private boolean ownSlim() {
		return applied() != null ? appliedSlim : AccountSkin.slim();
	}

	private void applySkin(Skin skin) {
		SocialLink to = link;
		String player = client.playing();
		if (applying || to == null || player == null) {
			return;
		}
		String model = variant != null ? variant : skin.variant();
		applying = true;
		say("Applying " + skin.name() + "…", DsTheme.TEXT_3);
		skinWork(() -> {
			to.applySkin(player, skin.id(), model);
			return Boolean.TRUE;
		}, ok -> {
			applying = false;
			// The Store's pictures wear the new skin too, once the profile has it.
			AccountSkin.ask(player, true);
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
				: "Your skin is now " + which + ". It shows in game when you next join a world or server.", DsTheme.SUCCESS);
		}, code -> {
			applying = false;
			say("Minecraft didn't take that skin: " + skinReason(code), DsTheme.WARNING);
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
			say("Removed " + skin.name() + ".", DsTheme.TEXT_3);
		}, code -> say(skinReason(code), DsTheme.WARNING));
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
		storeTryOn = false;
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
		if (to == null || player == null) {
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

	/**
	 * How many of {@code k} the Store lists, owned or not: a kind the account owns everything of is still one of the Store's
	 * kinds (1.9.1, owner: the Store showed only Capes once the only pet and wings for sale were owned).
	 */
	private int storeCount(Category k) {
		int n = 0;
		for (Item i : storeItems()) {
			if (CosmeticKinds.categoryOf(i.kind()) == k) {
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
				} else if (item.price() < 0 || merits >= 0 && merits < item.price()) {
					// Sold for money, or short of Merit: its Store page, to buy it for money.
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
			com.flintclient.client.control.sound.MenuSounds.outcome(false);
			return;
		}
		buy = 2;
		long price = item.price();
		skinWork(() -> to.storeBuy(player, item.id(), price), got -> {
			merits = got.balance();
			memo(player).merits = got.balance();
			buy = 3;
			com.flintclient.client.control.sound.MenuSounds.outcome(true);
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
			com.flintclient.client.control.sound.MenuSounds.outcome(false);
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
			case "insufficient_coins" -> "Not enough Merits for this one. Earn more from Daily Rewards.";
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
			// A kind lists everything the Store has of it: what is for sale first, then what the account owns (its card says
			// Owned, its page Equip), so a kind never disappears from the Store once it is bought or earned.
			List<Item> kind = new ArrayList<>();
			List<Item> mine = new ArrayList<>();
			java.util.Set<String> seen = new java.util.HashSet<>();
			for (Item i : storeItems()) {
				if (CosmeticKinds.categoryOf(i.kind()) == category && (query.isEmpty() || i.name().toLowerCase(Locale.ROOT).contains(query))
					&& (inCollection == null || inCollection.contains(i.id())) && seen.add(i.id())) {
					(ownsItem(i) ? mine : kind).add(resolve(i));
				}
			}
			for (Item item : storeSorted(kind)) {
				entries.add(Entry.of(item, locale));
			}
			for (Item item : storeSorted(mine)) {
				entries.add(Entry.of(item, locale));
			}
		} else if (category.main()) {
			for (Item item : WardrobeModel.items(c, category, true, query, sort, filter, this::worn)) {
				if (inCollection != null && !inCollection.contains(item.id())) {
					continue;
				}
				entries.add(Entry.of(item, locale));
			}
			// 1.0.9: an empty kind is never a lonely icon: the Flint Store's items of it (newest first, at most 8), to try on.
			boolean wasFeatured = featuredEmpty;
			featuredEmpty = false;
			if (entries.isEmpty() && c != null && query.isEmpty() && filter == Filter.ALL && inCollection == null) {
				List<Item> forSale = new ArrayList<>();
				for (Item i : storeItems()) {
					if (CosmeticKinds.categoryOf(i.kind()) == category && i.unlock() == null && !ownsItem(i)) {
						forSale.add(resolve(i));
					}
				}
				forSale.sort(java.util.Comparator.comparingLong(Item::addedAt).reversed());
				for (Item item : forSale.subList(0, Math.min(8, forSale.size()))) {
					entries.add(Entry.of(item, locale));
				}
				featuredEmpty = !entries.isEmpty();
			}
			if (featuredEmpty) {
				say("No " + category.title.toLowerCase(Locale.ROOT) + " yet. In the Flint Store now: pick one to try it on.", DsTheme.TEXT_3);
			} else if (wasFeatured) {
				say("", DsTheme.TEXT_3);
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
		if (!store && category.main()) {
			headingTitle.set("Your " + category.title.toLowerCase(Locale.ROOT));
			headingCount.set(WardrobeModel.count(c, category) + " owned");
		}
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
		 * A locked item's line, made once for its card: how a reward unlocks, else its price ("$4.99 · 1,615 Merits", the money in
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

	// ---------- layout: the reference design's cosmetics window ----------

	/*
	 * the reference design's cosmetics window (the web's client cosmetic page, its design pixels: rem × 10): a title row (the logo, the
	 * title, the date and time), the window controls (the category tabs across the top, 64 tall, the open one filled with the
	 * accent and named, the others an icon with a tooltip; the close button on the right), then the content, one block: on
	 * the left the list controls (a select and the search with its clear) over the grid of tiles in their own block, on the
	 * right the preview (its title, the player, the buttons). Smaller windows get the same window, scaled down whole.
	 */
	private static final float WIN_W = 1304;
	private static final float TITLE_H = 64;
	private static final float TITLE_GAP = 24;
	/** Room over the tabs for their tooltips (the reference design's 40, less the title row's margin it shares). */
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
	/** A Cosmetics tile's least width in kit units, so a two-word name fits one line in the type ramp's STRONG. */
	private static final float TILE_TEXT_MIN_W = 80;
	private static final float TILE_GAP_X = 14;
	private static final float TILE_GAP_Y = 12;
	private static final float GRID_PAD = 24;
	private static final float CONTROLS_H = 52;
	private static final float SELECT_W = 320;
	private static final float CLOSE = 48;
	private static final float TAB_ICON = 30;
	private static final float CHIP_ROW_H = 40;

	/**
	 * The window's parts for a page (layout units): {@code s} its scale (1 at the reference design's size, less where the screen is
	 * smaller), its left edge and width, its top, the tabs' and the content block's tops, the content's height, and its two
	 * columns' widths.
	 */
	record Frame(float s, float x, float y, float w, float tabsY, float contentY, float contentH, float leftW, float previewW) {
		/** {@code px} design pixels at this window's scale. */
		float u(float px) {
			return d(px) * s;
		}
	}

	/** The window for a page at ({@code px}, {@code py}), {@code pageW} × {@code pageH}: centred, never larger than the reference design's. Pure. */
	static Frame frame(float px, float py, float pageW, float pageH) {
		float edge = Math.min(d(24), Math.min(pageW, pageH) * 0.03F);
		float availW = Math.max(1, pageW - 2 * edge);
		float availH = Math.max(1, pageH - 2 * edge);
		float full = TITLE_H + TITLE_GAP + TABS_TOP + TABS_H + TABS_GAP + CONTENT_H;
		// the reference design's size and a tenth more (the owner's reference fills about two thirds of a 1080p screen); smaller where it must.
		float s = Math.min(1.1F, Math.min(availW / d(WIN_W), availH / d(full)));
		float w = d(WIN_W) * s;
		float x = px + (pageW - w) / 2;
		float top = py + (pageH - d(full) * s) / 2;
		float tabsY = top + d(TITLE_H + TITLE_GAP + TABS_TOP) * s;
		float contentY = tabsY + d(TABS_H + TABS_GAP) * s;
		return new Frame(s, x, top, w, tabsY, contentY, d(CONTENT_H) * s, d(LEFT_W) * s, d(PREVIEW_W) * s);
	}

	/** How many tiles a row of the grid holds in {@code f}: the reference design's four. Pure. */
	static int tilesPerRow(Frame f) {
		return tilesPerRow(f, f.leftW());
	}

	static int tilesPerRow(Frame f, float gridW) {
		float inner = gridW - 2 * f.u(GRID_PAD);
		// A tile at least 160 design pixels wide (the reference design's 178 less a tenth): four to a row with or without the scroll bar
		// (owner, 1.0.5 round 6: the bar took 178 + 14 down to three), never five.
		return Math.max(2, Math.min(5, (int) ((inner + f.u(TILE_GAP_X) + 0.01F) / (f.u(TILE_MIN_W) + f.u(TILE_GAP_X)))));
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
	/** Cosmetics (v2): the selection's card at the top of the right column (layout units; selH 0: none), and its stage's width. */
	private float selX;
	private float selY;
	private float selW;
	private float selH;
	private static final float SEL_H = 104;
	private static final float SEL_STAGE_W = 92;
	/** The selection's card one row at every size (sized to what it says), so the grid gets the room. */
	private static final float SEL_COMPACT_H = 56;
	private boolean selCompact;
	/** Where the selection card's words end (layout units): its buttons' left in the compact row. */
	private float selTextRight;

	/**
	 * The selection card's picture width: the full card's, or the compact row's (a little wider than tall). None when it would be
	 * empty (nothing selected and nothing worn on the back): no blank dark square, the words start at the card's padding (fit
	 * review 12-22).
	 */
	private float selStageW() {
		if (selected == null && previewOutfit().get("cape") == null) {
			return 0;
		}
		return selCompact ? SEL_COMPACT_H * 1.25F : SEL_STAGE_W;
	}
	/** Store Home: the featured section's title row under the hero (-1: none). */
	private float sectionY = -1;
	/** The hero is a tile in the grid's first row (a short window), not the band over it. */
	private boolean heroInGrid;
	/** Where across the band the hero's player stands (its middle): the words left of it. */
	private static final float HERO_PLAYER_X = 0.62F;

	/** The grid's cards (the hero, a tile in it in a short window, not counted). */
	private int gridCards() {
		return grid.childCount() - (bannerArea.parent() == grid ? 1 : 0);
	}
	private final TextLine sectionTitle = DsType.line(DsType.TITLE, "Featured");

	/**
	 * 1.0.9 (direction A): a full-screen activity under the shared top bar. Below it: the Store's kinds as labelled tabs over
	 * a centred column (at most 1600 px); Cosmetics' big stage on the left (about 46 % of the width) and, on its right, the
	 * kinds as chips with counts over the list. Same proportions inside as the old window ({@code s}), so every inner size
	 * stays as tested.
	 */
	static Frame frameA(float px, float py, float pageW, float pageH, boolean store) {
		float margin = store ? Math.max(Ds.S32, (pageW - 800) / 2) : Ds.S32;
		float availW = Math.max(1, pageW - 2 * margin);
		float top = py + Ds.S24;
		float tabsH = store ? Ds.H_LG : Ds.H_MD;
		float contentY = top + tabsH + Ds.S16;
		float contentH = Math.max(1, py + pageH - Ds.S24 - contentY);
		float s = Math.min(1.1F, Math.min(availW / d(WIN_W), (contentH + tabsH) / d(TABS_H + TABS_GAP + CONTENT_H)));
		s = Math.max(0.5F, s);
		float gap = d(COL_GAP) * s;
		float pad = d(CONTENT_PAD) * s;
		// Cosmetics: the stage at most 38 % of the width (owner 12-20: the player no bigger than the list beside it).
		float previewW = store ? d(PREVIEW_W) * s : (availW - gap) * 0.38F;
		float leftW = store ? availW - 2 * pad - gap - previewW : availW - gap - previewW - 2 * pad;
		return new Frame(s, px + margin, top, availW, top, contentY, contentH, leftW, previewW);
	}

	/** The top bar's Cosmetics / Store tabs: the other screen opens over the same parent. */
	private void switchTo(boolean toStore) {
		if (toStore == store) {
			return;
		}
		if (toStore) {
			com.flintclient.client.ui.FlintScreens.openStore(screen.parent());
		} else {
			com.flintclient.client.ui.FlintScreens.openCosmetics(screen.parent());
		}
	}

	/**
	 * The Merit balance in the top bar: the real Merit and the number. Hidden until the Store has said (the page sets it
	 * visible each frame; no visible() override, so the QA tree walk can read this private class).
	 */
	private final class MeritChip extends Node {
		private final TextLine amount = com.flintclient.client.ui.kit.ds.DsType.line(com.flintclient.client.ui.kit.ds.DsType.STRONG, "");
		private long shown = Long.MIN_VALUE;

		MeritChip() {
			tooltip("Your Merit balance. Earn Merits with Daily Rewards.");
		}

		private void sync() {
			long m = merits;
			if (m != shown) {
				shown = m;
				amount.set(m < 0 ? "–" : String.format(Locale.US, "%,d", m));
				invalidate();
			}
		}

		@Override
		public float prefWidth() {
			sync();
			Canvas c = measure();
			return Ds.S12 + chipStar(c) + Ds.S8 + c.width(amount) / c.unitScale() + Ds.S16;
		}

		@Override
		public float prefHeight(float width) {
			// Never shorter than the star with a little air around it.
			return Math.max(Ds.H_SM, chipStar(measure()) + Ds.S8);
		}

		/** The star beside the balance: the owner's 23 px art at a whole multiple (23, 46 from 2.5x), never resampled smaller. */
		private float chipStar(Canvas c) {
			return com.flintclient.client.render.MeritIcon.textStar(c.unitScale()) / c.unitScale();
		}

		@Override
		protected void paint(Canvas c) {
			sync();
			DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.SURFACE_2, DsTheme.LINE);
			float mu = chipStar(c);
			com.flintclient.client.render.MeritIcon.draw(c, c.px(x + Ds.S12 + mu / 2), c.px(y + h / 2), Math.round(mu * c.unitScale()), 0xFFFFFFFF);
			DsPaint.text(c, amount, x + Ds.S12 + mu + Ds.S8, y + h / 2, 0, DsTheme.TEXT);
		}
	}

	/** The tab row's height in the A layout. */
	private float tabsH() {
		return store ? Ds.H_LG : Ds.H_MD;
	}

	@Override
	protected void layout() {
		topBar.setBounds(x, y, w, DsTopBar.HEIGHT);
		Frame f = frameA(x, y + DsTopBar.HEIGHT, w, h - DsTopBar.HEIGHT, store);
		frame = f;
		float pad = f.u(CONTENT_PAD);
		if (store) {
			bodyY = f.contentY();
			bodyH = Math.max(0, f.contentH());
			centreX = f.x();
			centreW = f.w();
			loadX = centreX + centreW + f.u(COL_GAP);
			loadW = f.previewW();
			float tabsBottom = layoutTabs(f);
			bodyY = tabsBottom + Ds.S16;
			bodyH = Math.max(0, f.contentY() + f.contentH() - bodyY);
		} else {
			// The stage on the left, top to bottom; the chips, then the list, on its right.
			loadX = f.x();
			loadW = f.previewW();
			centreX = loadX + loadW + f.u(COL_GAP);
			centreW = f.x() + f.w() - centreX;
			float tabsBottom = layoutTabs(new Frame(f.s(), centreX, f.y(), centreW, f.tabsY(), f.contentY(), f.contentH(), f.leftW(), f.previewW()));
			bodyY = tabsBottom + Ds.S16;
			bodyH = Math.max(0, f.contentY() + f.contentH() - bodyY);
		}

		float bh = d(Button.H);
		float rowH = Math.max(Math.max(bh, f.u(CONTROLS_H)), search.prefHeight(centreW));
		// One control height on the row (F19): the kit search's own height; the selects and buttons match it.
		float selH = search.prefHeight(centreW);
		boolean itemOpen = store && itemPage != null;
		boolean partner = store && creatorsView && openCreator != null;
		boolean storeKind = store && !homeView && !creatorsView;
		boolean storeKinds = !store && category.main();
		boolean skinsPage = !store && category == Category.SKINS;
		boolean badgesOpen = !store && category == Category.BADGES;
		boolean controls = !itemOpen && !(store && homeView) && !(!store && category == Category.EMOTES) && !badgesOpen;
		search.setVisible(controls && !skinsPage);
		sortButton.setVisible(false);
		filterButton.setVisible(false);
		// v2: Cosmetics has no collection select (13-cosmetics-v2); the Store's kinds keep theirs.
		collectionButton.setVisible(controls && storeKind);
		getMore.setVisible(controls && storeKinds);
		storeSortButton.setVisible(controls && (storeKind || partner));
		boolean split = store && homeView && homeCollection == null && !itemOpen && home != null && !java.util.Objects.requireNonNull(home).banners().isEmpty()
			// Only a window too short even for the compact hero's words in 36 % of it drops the hero (owner: the hero is the
			// Store's top, so 1280 x 720 keeps it, compact).
			&& h * 0.36F >= BannerArea.heroGroupCompactH(Ds.H_SM) + Ds.S16;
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
		// The fields (this.): the local selH above is the select buttons' height.
		this.selH = 0;
		if (!store && !badgesOpen) {
			// v2: the selection's card over the list.
			this.selX = centreX;
			this.selY = bodyY;
			this.selW = centreW;
			selCompact = true;
			this.selH = selCompact ? SEL_COMPACT_H : SEL_H;
			top = bodyY + this.selH + Ds.S16;
		}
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
		// A storefront's banner (its art or a plain surface, the avatar, the socials) over its controls.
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
		float right = tr;
		if (storeKinds) {
			// v2 (13-cosmetics-v2): "Your capes · N owned" leads the row (the page draws it); the search, then Get more, on the right.
			float gw = getMore.prefWidth();
			float gh = selH;
			getMore.setBounds(tr - gw, controlsY + (rowH - gh) / 2, gw, gh);
			right = tr - gw - f.u(12);
			left = Math.max(left, right - Math.min(f.u(260), centreW * 0.42F));
			headingY = controlsY + rowH / 2;
		}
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
		search.setBounds(left, selY, Math.max(d(80), right - left), selH);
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
		sectionY = -1;
		heroInGrid = false;
		if (split) {
			// Home (v2): the featured hero the column's width (1600 × 352 at 1080p), its section's title, then the cards under it.
			float bhh = Math.min(Math.max(d(120), bodyH * 0.5F), centreW * 352F / 1600F);
			// Owner-eye: one full row of cards (picture, name, price) under the hero at every size: the hero 30 % of the page, up
			// to 34 % where the first row still fits whole under it at its own size (the hero's player the page's biggest).
			float rowTw = grid.tileW(gridW, grid.per(gridW));
			float rowRoom = gridBottom - gridTop - Ds.S24 - DsType.lineHeight(DsType.TITLE) - Ds.S8 - 2 * f.u(3)
				- (2 * Ds.S8 + storeCardH(rowTw) + Ds.S4 + VIEW_FADE);
			bhh = Math.min(bhh, Math.max(h * 0.30F, Math.min(h * 0.34F, rowRoom)));
			// A short window (1280 x 720, 854 x 480): the hero is a tile two cards wide in the first row, the cards' height, so its
			// player stands as tall as the cards' (a band short enough for the first row would make it the page's smallest
			// figure; review r14 P1-1), with no section title over the cards.
			boolean slim = measure().px(h) < SHORT_PAGE_PX;
			bannerArea.slim = slim;
			heroInGrid = slim;
			if (!slim) {
				bannerArea.setBounds(centreX, gridTop, centreW, bhh);
				// A short window (854 × 480): the section title closer under the hero, so the first row of cards fits whole.
				sectionY = gridTop + bhh + (measure().px(h) < SHORT_PAGE_PX ? Ds.S12 : Ds.S24);
				gridTop = sectionY + DsType.lineHeight(DsType.TITLE) + Ds.S8;
			}
		}
		// Too short a window for the band: the hero a tile two cards wide in the first row (the grid places it, the last child).
		if (heroInGrid) {
			if (bannerArea.parent() != grid || grid.child(grid.childCount() - 1) != bannerArea) {
				grid.add(bannerArea);
			}
		} else if (bannerArea.parent() != this) {
			add(bannerArea);
		}
		float viewH = Math.max(0, gridBottom - gridTop - 2 * f.u(3));
		// Owner-eye: the first row of Store cards (picture, name, price) whole in the window at every size: where the window is
		// too short for a card as tall as it is wide, its picture gets shorter (never its words). Set before the view lays out.
		storeStageCap = Math.max(STORE_STAGE_MIN, viewH - 2 * Ds.S8 - storeCardH(0) - Ds.S4 - VIEW_FADE);
		// Cosmetics the same: the first row of tiles (picture and name) whole at 1280 x 720 and 854 x 480.
		ownedStageCap = Math.max(OWNED_STAGE_MIN, viewH - 2 * f.u(GRID_PAD) - ownedTileH(0) - Ds.S4 - VIEW_FADE);
		view.setBounds(gridX, gridTop + f.u(3), gridW, viewH);
		column.invalidate();

		// The preview: Cosmetics' right column; the Store's item page (its title row over it).
		loadout.setVisible(!store && !badgesOpen || itemOpen);
		badgesPage.setVisible(badgesOpen);
		if (badgesOpen) {
			// Badges: its studio where the stage card is (tabs' top to the bottom), its list under the tabs.
			float bTop = frame.tabsY();
			float bRight = centreX + centreW;
			float bBottom = bodyY + bodyH;
			badgesPage.setBounds(loadX, bTop, Math.max(0, bRight - loadX), Math.max(0, bBottom - bTop));
			badgesPage.place(loadX, bTop, loadW, Math.max(0, bBottom - bTop), centreX, bodyY, centreW, bodyH);
		}
		if (itemOpen) {
			float ty = bodyY + f.u(ITEM_TITLE);
			loadout.setBounds(centreX, ty, centreW, Math.max(0, bodyY + bodyH - ty));
		} else {
			// Cosmetics: the stage card (painted by the page) with the loadout inside it, 24 px in.
			float in = store ? 0 : Ds.S24;
			float stageTop = store ? bodyY : frame.tabsY();
			float tall = store ? bodyH : Math.max(0, bodyY + bodyH - frame.tabsY());
			loadout.setBounds(loadX + in, stageTop + in, Math.max(0, loadW - 2 * in), Math.max(0, tall - 2 * in));
		}

		float rw = Math.max(d(150), retry.prefWidth());
		float ey = gridTop + Math.min(d(120), Math.max(0, gridBottom - gridTop) / 3);
		retry.setBounds(centreX + (centreW - rw) / 2, ey + d(48), rw, bh);
		float ew = Math.min(centreW - d(16), Math.max(d(180), emptyAction.prefWidth()));
		emptyAction.setBounds(centreX + (centreW - ew) / 2, ey + d(48), ew, bh);
		float sw = Math.min(centreW - d(16), Math.max(d(180), seeOwned.prefWidth()));
		seeOwned.setBounds(centreX + (centreW - sw) / 2, ey + d(48), sw, bh);
		if (store) {
			// The offline card: a well with the gem, a title, up to three lines, one action; a third of the free space above it.
			// Wide enough for the words at every scale: about 32 body letters high, never under the design width or past the column.
			offW = Math.max(0, Math.min(centreW - d(32), Math.max(d(440), 32 * DsType.BODY.size())));
			offH = d(OFF_PAD) + d(OFF_WELL) + d(14) + DsType.lineHeight(DsType.TITLE) + d(6) + OFF_BODY_LINES * offlineBody.lineHeight()
				+ d(18) + bh + d(OFF_PAD);
			offX = centreX + (centreW - offW) / 2;
			offY = gridTop + Math.max(0, (gridBottom - gridTop - offH) / 3);
			float ay = offY + offH - d(OFF_PAD) - bh;
			retry.setBounds(centreX + (centreW - rw) / 2, ay, rw, bh);
			float vw = Math.min(offW - d(32), Math.max(d(180), visitStore.prefWidth()));
			visitStore.setBounds(centreX + (centreW - vw) / 2, ay, vw, bh);
		}
	}

	/** The offline card's padding and gem well, in design pixels ({@link MenuStyle#d}). */
	private static final float OFF_PAD = 24;
	private static final float OFF_WELL = 52;
	private static final int OFF_BODY_LINES = 3;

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
	private float layoutTabs(Frame f) {
		Canvas m = measure();
		float th = tabsH();
		// 1.0.9: the shared top bar closes the screen and switches Cosmetics / Store, so neither button is in this row.
		closeButton.setVisible(false);
		float right = f.x() + f.w();
		float room = right - f.x();
		float icon = Ds.ICON_SM;
		float[] pads = {24, 18, 12, 8, 5};
		float[] gaps = {12, 10, 8, 6, 4};
		float pad = f.u(pads[pads.length - 1]);
		float gap = f.u(gaps[gaps.length - 1]);
		boolean storeWords = false;
		boolean fits = false;
		tabsCompact = false;
		if (!store) {
			return layoutChips(f, m, th, icon);
		}
		moreTab.setVisible(false);
		for (Tab tab : tabs) {
			// The Store: a kind with nothing for sale isn't offered (owner-eye: no empty categories), unless it is open.
			tab.setVisible(tab.mode != Tab.KIND || tab.open() || storeCount(tab.category) > 0);
		}
		fit:
		for (int words = 1; words >= 0; words--) {
			for (int i = 0; i < pads.length; i++) {
				float p = f.u(pads[i]);
				float g = f.u(gaps[i]);
				float need = tabsWidth(m, p, icon, g);
				if (need <= room) {
					pad = p;
					gap = g;
					storeWords = words == 1;
					fits = true;
					break fit;
				}
			}
		}
		if (!fits && !store) {
			// Cosmetics: the chips stay labelled and wrap onto more rows (never an unlabelled icon row).
			pad = f.u(pads[2]);
			gap = Ds.S8;
			tabPad = pad;
			tabIcon = icon;
			storeButton.setVisible(false);
			float tx = f.x();
			float ty = f.tabsY();
			for (Tab tab : tabs) {
				float tw = Math.max(d(1), tab.width(m, pad, icon));
				if (tx > f.x() && tx + tw > right) {
					tx = f.x();
					ty += th + Ds.S8;
				}
				tab.setBounds(tx, ty, tw, th);
				tx += tw + gap;
			}
			return ty + th;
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
		storeButton.setVisible(false);
		float tx = f.x();
		for (Tab tab : tabs) {
			if (!tab.visible()) {
				continue;
			}
			float tw = Math.max(d(1), tab.width(m, pad, icon));
			// The Store's Partners sits at the row's right end (10-store-v2); the rest from the left.
			boolean atRight = store && tab.mode == Tab.PARTNERS && !tabsCompact;
			float at = atRight ? right - tw : tx;
			tab.setBounds(at, f.tabsY(), tw, th);
			if (tab.open()) {
				pillTargetX = at;
				pillTargetW = tw;
			}
			if (!atRight) {
				tx += tw + gap;
			}
		}
		return f.tabsY() + th;
	}

	private float tabsWidth(Canvas m, float pad, float icon, float gap) {
		float sum = 2 * gap;
		for (Tab tab : tabs) {
			if (tab.visible()) {
				sum += tab.width(m, pad, icon) + gap;
			}
		}
		return sum;
	}

	/** Cosmetics' chips that didn't fit the row, in the More chip's menu (in their order). */
	private final List<Tab> overflow = new ArrayList<>();
	private final Tab moreTab;

	/** Whether Cosmetics offers {@code tab}: a kind you own some of (or the open one), and every page (Outfits, Skins, Badges). */
	private boolean chipShown(Tab tab) {
		return tab.mode != Tab.KIND || !tab.category.main() || tab.open() || tab.n() > 0;
	}

	/**
	 * Cosmetics' chips (owner-eye 12-20): one row, never two. The kinds you own, then the pages, labelled; where they don't all
	 * fit, the last ones go into a "More" chip's menu (the open one always stays in the row).
	 */
	private float layoutChips(Frame f, Canvas m, float th, float icon) {
		float pad = Ds.S12;
		float gap = Ds.S8;
		tabPad = pad;
		tabIcon = icon;
		storeButton.setVisible(false);
		overflow.clear();
		float left = f.x();
		float right = f.x() + f.w();
		float all = -gap;
		Tab open = null;
		for (Tab tab : tabs) {
			if (chipShown(tab)) {
				all += tab.width(m, pad, icon) + gap;
				if (tab.open()) {
					open = tab;
				}
			}
		}
		boolean more = all > right - left;
		float limit = more ? right - moreTab.width(m, pad, icon) - gap : right;
		float openW = open == null ? 0 : open.width(m, pad, icon) + gap;
		float tx = left;
		boolean openPlaced = false;
		boolean full = false;
		for (Tab tab : tabs) {
			if (!chipShown(tab)) {
				tab.setVisible(false);
				continue;
			}
			float tw = Math.max(d(1), tab.width(m, pad, icon));
			// Room for this chip, and still for the open one where it comes later.
			float need = tx + tw + (open != null && !openPlaced && tab != open ? openW : 0);
			if (tab != open && (full || need > limit)) {
				full = true;
				tab.setVisible(false);
				overflow.add(tab);
				continue;
			}
			tab.setVisible(true);
			tab.setBounds(tx, f.tabsY(), tw, th);
			if (tab == open) {
				openPlaced = true;
				pillTargetX = tx;
				pillTargetW = tw;
			}
			tx += tw + gap;
		}
		moreTab.setVisible(!overflow.isEmpty());
		if (!overflow.isEmpty()) {
			float mw = moreTab.width(m, pad, icon);
			moreTab.setBounds(Math.min(tx, right - mw), f.tabsY(), mw, th);
		}
		return f.tabsY() + th;
	}

	/** The More chip's menu: the chips that didn't fit; a pick opens that kind or page. */
	private void openMore() {
		if (overflow.isEmpty()) {
			return;
		}
		List<String> names = new ArrayList<>(overflow.size());
		for (Tab t : overflow) {
			names.add(t.words());
		}
		List<Tab> picks = List.copyOf(overflow);
		screen.showModal(new Choices(moreTab, names, -1, i -> {
			if (i >= 0 && i < picks.size()) {
				picks.get(i).activate();
			}
		}));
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
		meritChip.setVisible(merits >= 0);
		shelf.pump();
		Studio.pump();
		who = client.playing();
		AccountSkin.ask(who, false);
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
		if (!revealed && (itemPage != null || gridCards() == 0 && dataIn() || openMillis >= REVEAL_MILLIS)) {
			revealed = true;
		}
		Frame f = frame;
		// the reference design's backdrop: black at the top, fading to the game below.
		int x0 = c.px(x);
		int x1 = c.px(x + w);
		int top = c.px(y);
		int bottom = c.px(y + h);
		int band = top + Math.round((bottom - top) * 0.14F);
		// In the theme's own background colour, so the header's words (the theme's text) always read on it.
		c.gradient(x0, top, x1, band, Palette.withAlpha(DsTheme.BG, 0.82F), Palette.withAlpha(DsTheme.BG, 0.72F));
		c.gradient(x0, band, x1, bottom, Palette.withAlpha(DsTheme.BG, 0.72F), Palette.withAlpha(DsTheme.BG, 0.6F));

		movePill();
		// 1.0.9 (direction A): no window block and no title row (the shared top bar names the page); cards sit on the dimmed
		// game. Cosmetics' stage is one card, top to bottom on the left.
		float rad = Ds.rCard();
		float gridBottom = bodyY + bodyH;
		boolean itemOpen = store && itemPage != null;
		if (!store && loadout.visible()) {
			float in = Ds.S24;
			float sx = loadout.x() - in;
			float sy = loadout.y() - in;
			float sw = loadout.width() + 2 * in;
			float sh = loadout.height() + 2 * in;
			DsPaint.elevation(c, sx, sy, sw, sh, rad, 1);
			// v2: the whole card is the stage, one flat surface (the player's Stage adds the contact shadow under the feet).
			int kx0 = c.px(sx);
			int ky0 = c.px(sy);
			int kx1 = c.px(sx + sw);
			int ky1 = c.px(sy + sh);
			Item capeNow = previewOutfit().get("cape");
			Studio.stage(c, kx0, ky0, kx1, ky1, c.px(rad));
			c.ring(kx0, ky0, kx1 - kx0, ky1 - ky0, c.px(rad), DsPaint.hairline(c), DsTheme.LINE);
		}
		if (bannerH > 0 && openCreator != null) {
			paintPartnerBanner(c, f, openCreator);
		}
		if (itemOpen) {
			paintItemTitle(c, f, java.util.Objects.requireNonNull(itemPage));
		}
		if (getMore.visible() && headingY >= 0) {
			float hw = DsPaint.width(c, headingTitle);
			float room = Math.max(0, search.x() - centreX - Ds.S16);
			DsPaint.text(c, headingTitle, centreX, headingY, room, DsTheme.TEXT);
			// The count once the list has come (not "0 owned" over a list that didn't load).
			if (shown != null && hw + Ds.S12 < room) {
				DsPaint.text(c, headingCount, centreX + hw + Ds.S12, headingY + 1, room - hw - Ds.S12, DsTheme.TEXT_3);
			}
		}
		if (sectionY >= 0 && bannerArea.visible()) {
			DsPaint.text(c, sectionTitle, centreX, sectionY + DsType.lineHeight(DsType.TITLE) / 2, centreW, DsTheme.TEXT);
		}
		if (!notice.text().isEmpty()) {
			SocialParts.dot(c, centreX + d(4), noticeY + Lines.pitch(c) / 2, d(6), noticeDot);
			notice.paint(c, centreX + d(16), noticeY, centreW - d(16), DsTheme.TEXT_2);
		}
		// Each control's visibility is worked out first and set once: setting one off and on again in a frame would lay the
		// whole page out again every frame.
		boolean showRetry = false;
		boolean showAction = false;
		boolean showOwned = false;
		boolean showVisit = false;
		try {
			if (itemOpen || !store && category == Category.BADGES) {
				view.setVisible(false);
				return;
			}
			if (creatorsView) {
				boolean empty = gridCards() == 0;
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
				boolean empty = gridCards() == 0;
				view.setVisible(!empty);
				if (!empty && !revealed && openMillis >= 250) {
					// A first open still waiting for the Store (a re-open never waits): one quiet line, then the page, whole.
					emptyText(c, "Loading the Flint Store…");
				}
				if (empty && now == null && catalog == null && problem != null && !loading) {
					// Nothing came: one compact card with one way on (the app's own Store, or Try again when the app is there).
					showRetry = link != null;
					showVisit = link == null;
					paintOffline(c, showVisit);
				} else if (empty) {
					emptyText(c, now == null && catalog == null ? "Loading the Flint Store…"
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
			boolean empty = gridCards() == 0;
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
			visitStore.setVisible(showVisit);
		}
	}

	/** The Store's offline card (no Flint app link, or the Store didn't answer): flat, on the kit ramp, no glow. */
	private void paintOffline(Canvas c, boolean noApp) {
		if (offW <= 0) {
			return;
		}
		DsPaint.surface(c, offX, offY, offW, offH, Ds.rCard(), DsTheme.SURFACE_1, DsTheme.LINE);
		float cx = offX + offW / 2;
		float y = offY + d(OFF_PAD);
		float well = d(OFF_WELL);
		MenuStyle.box(c, cx - well / 2, y, well, well, well / 2, Palette.withAlpha(DsTheme.TEXT, 0.06F));
		glyph(c, GEM, cx, y + well / 2, well * 0.46F, DsTheme.TEXT_2);
		y += well + d(14);
		offlineTitle.set(noApp ? "Open the Store from the Flint app" : "The Flint Store didn't answer");
		float th = DsType.lineHeight(DsType.TITLE);
		DsPaint.textCentered(c, offlineTitle, cx, y + th / 2, offW - d(40), DsTheme.TEXT);
		y += th + d(6);
		offlineBody.set(noApp ? "Start Minecraft from the Flint app to shop here, or visit the Flint Store on the web."
			: problem != null ? problem : "Check your connection, then try again.");
		List<TextLine> lines = offlineBody.lines(c, Math.max(1, c.px(offW - d(40))));
		float pitch = offlineBody.lineHeight();
		int n = Math.min(OFF_BODY_LINES, lines.size());
		float top = y + (OFF_BODY_LINES - n) * pitch / 2;
		for (int i = 0; i < n; i++) {
			DsPaint.textCentered(c, lines.get(i), cx, top + pitch * i + pitch / 2, offW - d(24), DsTheme.TEXT_2);
		}
	}

	private final Label storeTitle = new Label(Type.HEADER_TITLE, "");
	private final Label brand = new Label(Type.HEADER_TITLE, "Flint");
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
		String name = homeView && col != null ? col.title() : homeView ? "Featured" : creatorsView ? "Partners"
			: category.title;
		if (!name.equals(storeTitleFor)) {
			storeTitleFor = name;
			storeTitle.set(name);
		}
		// The page's name on the header row's left (never crowding the tabs below it on a small window).
		float zoom = 1.5F;
		float titleY = cy;
		c.pushZoom(zoom, c.px(f.x()), c.px(titleY));
		try {
			MenuStyle.fitted(c, storeTitle, f.x(), titleY, DsTheme.TEXT, f.w() * 0.28F / zoom);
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
			MenuStyle.text(c, brand, lx + markW + gap, cy, DsTheme.TEXT);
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
		float icon = meritUnits(c, Math.max(d(12), f.u(26)));
		float cw = f.u(18) + icon + f.u(12) + meritLabel.width(c) + f.u(20);
		float cx = f.x() + f.w() - cw;
		MenuStyle.block(c, cx, cy - ch / 2, cw, ch, MenuStyle.radius(), 0, 0);
		com.flintclient.client.render.MeritIcon.draw(c, c.px(cx + f.u(18) + icon / 2), c.px(cy), Math.max(4, c.px(icon)), 0xFFFFFFFF);
		MenuStyle.text(c, meritLabel, cx + f.u(18) + icon + f.u(12), cy, DsTheme.TEXT);
	}

	private final Label partnerName = new Label(Type.HEADER_TITLE, "");
	private final Label partnerLinks = new Label(Type.ROW_LABEL, "");
	private final Label partnerInitial = new Label(Type.HEADER_TITLE, "");
	private @Nullable Creator partnerFor;

	/** A storefront's banner (the reference partner page): its art or a plain surface, the avatar, the socials; the name by the search. */
	private void paintPartnerBanner(Canvas c, Frame f, Creator cr) {
		if (cr != partnerFor) {
			partnerFor = cr;
			partnerName.set(cr.name());
			partnerLinks.set(String.join("     ", cr.links()));
			partnerInitial.set(cr.name().isEmpty() ? "" : cr.name().substring(0, 1).toUpperCase(Locale.ROOT));
		}
		float rad = MenuStyle.radius();
		Art banner = storeArt(cr.banner());
		if (banner != null) {
			cover(c, banner, centreX, bannerY, centreW, bannerH);
		} else {
			c.fill(c.px(centreX), c.px(bannerY), c.px(centreX + centreW), c.px(bannerY + bannerH), DsTheme.SURFACE_2);
			// No banner art: the partner's name, large, on a plain surface.
			float zoom = Math.max(1.5F, Math.min(3.2F, bannerH * 0.4F / Math.max(1, Lines.pitch(c))));
			float ncx = centreX + centreW / 2 + f.u(40);
			float ncy = bannerY + bannerH * 0.42F;
			c.pushZoom(zoom, c.px(ncx), c.px(ncy));
			try {
				MenuStyle.centered(c, partnerName, ncx, ncy, DsTheme.TEXT, (centreW - f.u(200)) / zoom);
			} finally {
				c.popOffset();
			}
		}
		MenuStyle.ring(c, centreX, bannerY, centreW, bannerH, rad, Math.max(1, c.px(d(1))), Palette.withAlpha(DsTheme.TEXT, 0.12F));
		float as = Math.min(bannerH * 0.5F, f.u(96));
		float ax = centreX + f.u(24);
		float ay = bannerY + bannerH - as - f.u(20);
		avatar(c, cr, partnerInitial, ax, ay, as);
		if (!cr.links().isEmpty()) {
			float lh = f.u(36);
			MenuStyle.box(c, centreX, bannerY + bannerH - lh, centreW, lh, 0, Palette.withAlpha(0xFF000000, 0.45F));
			MenuStyle.centered(c, partnerLinks, centreX + centreW / 2 + as / 2, bannerY + bannerH - lh / 2, 0xFFFFFFFF, centreW - as - f.u(60));
		}
		MenuStyle.fitted(c, partnerName, centreX, controlsY + Math.max(d(Button.H), f.u(CONTROLS_H)) / 2, DsTheme.TEXT,
			Math.min(centreW * 0.3F, f.u(220)) - f.u(16));
	}

	/** A creator's avatar in a square: its picture, else its initial on a plain square. */
	private void avatar(Canvas c, Creator cr, Label initial, float ax, float ay, float size) {
		float rad = Math.min(MenuStyle.radius(), size / 4);
		Art art = storeArt(cr.avatar());
		MenuStyle.box(c, ax, ay, size, size, rad, DsTheme.SURFACE_3);
		if (art != null) {
			cover(c, art, ax, ay, size, size);
		} else {
			// No logo: a quiet initial (never a big letter filling the square).
			float zoom = Math.max(1, Math.min(1.5F, size / d(96)));
			c.pushZoom(zoom, c.px(ax + size / 2), c.px(ay + size / 2));
			try {
				MenuStyle.centered(c, initial, ax + size / 2, ay + size / 2, DsTheme.TEXT, size / zoom);
			} finally {
				c.popOffset();
			}
		}
		c.ring(c.px(ax), c.px(ay), c.px(ax + size) - c.px(ax), c.px(ay + size) - c.px(ay), c.px(rad), DsPaint.hairline(c), DsTheme.LINE);
	}

	private final Label itemTitle = new Label(Type.HEADER_TITLE, "");
	private final TextLine crumbStore = DsType.line(DsType.LABEL, "Store");
	private final TextLine crumbKind = DsType.line(DsType.LABEL, "");
	private final TextLine crumbItem = DsType.line(DsType.LABEL, "");
	private @Nullable Entry itemTitleFor;

	/** The item page's title: its name, big. */
	private void paintItemTitle(Canvas c, Frame f, Entry e) {
		// v2: a breadcrumb (the Store, the kind, the item) beside Back; the item's name is the right column's title.
		if (e != itemTitleFor) {
			itemTitleFor = e;
			crumbKind.set(e.item == null ? "" : CosmeticKinds.categoryOf(e.item.kind()).title);
			crumbItem.set(e.name);
		}
		float cy = bodyY + f.u(ITEM_TITLE) / 2 - f.u(6);
		float tx = backButton.visible() ? backButton.x() + backButton.width() + Ds.S12 : centreX;
		float room = centreX + centreW - tx;
		DsPaint.text(c, crumbStore, tx, cy, room, DsTheme.TEXT_3);
		tx += DsPaint.width(c, crumbStore) + Ds.S8;
		DsIcons.drawCentered(c, DsIcon.CHEVRON_RIGHT, tx + Ds.ICON_SM / 4, cy, Ds.ICON_SM * 0.75F, DsTheme.TEXT_4);
		tx += Ds.ICON_SM / 2 + Ds.S8;
		if (!crumbKind.text().isEmpty()) {
			DsPaint.text(c, crumbKind, tx, cy, room, DsTheme.TEXT_3);
			tx += DsPaint.width(c, crumbKind) + Ds.S8;
			DsIcons.drawCentered(c, DsIcon.CHEVRON_RIGHT, tx + Ds.ICON_SM / 4, cy, Ds.ICON_SM * 0.75F, DsTheme.TEXT_4);
			tx += Ds.ICON_SM / 2 + Ds.S8;
		}
		DsPaint.text(c, crumbItem, tx, cy, Math.max(0, centreX + centreW - tx), DsTheme.TEXT);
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

	/**
	 * Formerly a soft three-layer shadow under a panel. Owner rule 12-20 (zero decorative glows, halos or soft shadows): it draws
	 * nothing now; panels stand on their surface and hairline alone. Kept so its callers compile until they drop the call.
	 */
	static void softShadow(Canvas c, float x, float y, float w, float h, float rad) {
	}


	/**
	 * A Store picture's pixels: a PNG as the game reads capes, a JPEG (an avatar) through the JDK's reader; null if unreadable.
	 * Averaged down here, on the worker, to about the most it is ever drawn at (a logo 256 px, a banner 1280 px wide), so it
	 * stays sharp when drawn smaller (no shimmer, 1080p to 4K).
	 */
	private static CapePng.@Nullable Image decodeArt(SocialLink.StoreArt art) {
		CapePng.Image img = decodeArtFull(art);
		if (img == null) {
			return null;
		}
		boolean square = img.width() < img.height() * 1.3F;
		return shrink(img, square ? 256 : 1280, square ? 256 : 720);
	}

	/** {@code img} averaged down (box filter, alpha-weighted) to fit {@code maxW} × {@code maxH}; as it is when it already fits. Pure. */
	static CapePng.Image shrink(CapePng.Image img, int maxW, int maxH) {
		int w = img.width();
		int h = img.height();
		float k = Math.min(1, Math.min(maxW / (float) w, maxH / (float) h));
		if (k >= 1) {
			return img;
		}
		int ow = Math.max(1, Math.round(w * k));
		int oh = Math.max(1, Math.round(h * k));
		int[] src = img.argb();
		int[] out = new int[ow * oh];
		for (int oy = 0; oy < oh; oy++) {
			int y0 = oy * h / oh;
			int y1 = Math.max(y0 + 1, (oy + 1) * h / oh);
			for (int ox = 0; ox < ow; ox++) {
				int x0 = ox * w / ow;
				int x1 = Math.max(x0 + 1, (ox + 1) * w / ow);
				long a = 0;
				long r = 0;
				long g = 0;
				long b = 0;
				int n = 0;
				for (int y = y0; y < y1; y++) {
					for (int x = x0; x < x1; x++) {
						int p = src[y * w + x];
						int pa = p >>> 24;
						a += pa;
						r += (long) ((p >> 16) & 0xFF) * pa;
						g += (long) ((p >> 8) & 0xFF) * pa;
						b += (long) (p & 0xFF) * pa;
						n++;
					}
				}
				int oa = (int) (a / n);
				out[oy * ow + ox] = a == 0 ? 0 : oa << 24 | (int) (r / a) << 16 | (int) (g / a) << 8 | (int) (b / a);
			}
		}
		return new CapePng.Image(ow, oh, out);
	}

	private static CapePng.@Nullable Image decodeArtFull(SocialLink.StoreArt art) {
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
	 * The title row (the reference window-title): the Flint mark, the title (the selected item's name, as the reference design's), the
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
			title.set(store && creatorsView && open != null ? open.name() : "Cosmetics");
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
				MenuStyle.text(c, stale, right, cy, DsTheme.WARNING);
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
			MenuStyle.fitted(c, title, tx, cy, DsTheme.TEXT, titleRoom / zoom);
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
			playerName.set(name);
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
		MenuStyle.fitted(c, playerName, cx + f.u(12) + head + f.u(14), cy, DsTheme.TEXT, f.u(220));
		return cx;
	}

	/** the reference design's date and time block: a sun by day or a moon by night, the date, the time (the minute it is). */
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
		glyph(c, clockDay ? SUN : MOON, sx + gs / 2, cy, gs, DsTheme.TEXT);
		sx += gs + f.u(22);
		MenuStyle.text(c, dateLabel, sx, cy, DsTheme.TEXT);
		sx += dateLabel.width(c) + f.u(12);
		MenuStyle.fitted(c, timeLabel, sx, cy, DsTheme.TEXT_2, Math.max(d(10), bx + bw - inner - sx));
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
				DsPaint.textCentered(c, emptyLine, centreX + centreW / 2, grid.y() + d(24), centreW - d(24), DsTheme.TEXT_3);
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
		MenuStyle.box(c, centreX + centreW / 2 - gs, ey - d(30) - gs, 2 * gs, 2 * gs, gs, Palette.withAlpha(DsTheme.TEXT, 0.05F));
		glyph(c, glyph, centreX + centreW / 2, ey - d(30), gs * 0.9F, Palette.withAlpha(DsTheme.TEXT_2, 0.75F));
		ey += d(16);
		DsPaint.textCentered(c, emptyLine, centreX + centreW / 2, ey, centreW - d(24), DsTheme.TEXT_3);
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
		boolean complete = revealed && data && tilesDrawn == tilesReady && (gridPainted > 0 || gridCards() == 0);
		String what = store ? "Flint Store" : "Cosmetics";
		if (complete) {
			com.flintclient.client.FlintLog.LOGGER.info(
				"Flint wardrobe: {} open, first complete frame is frame {} at {} ms ({} tiles drawn, {} ready; memo {}; grid {})", what, openFrames,
				ms, tilesDrawn, tilesReady, fromMemo, gridCards());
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
		if (gridCards() != gridLogged && gridPainted > 0) {
			gridLogged = gridCards();
			picturesPeak = 0;
			com.flintclient.client.FlintLog.LOGGER.info("Flint wardrobe: a grid of {} tiles, {} drawn this frame (the visible rows)", gridLogged, gridPainted);
		}
		if (picturesDrawn > picturesPeak && picturesDrawn >= 50 && (picturesPeak < 50 || picturesDrawn >= picturesPeak + 10)) {
			com.flintclient.client.FlintLog.LOGGER.info("Flint wardrobe: {} item pictures on screen in one frame (a grid of {})", picturesDrawn, gridCards());
		}
		picturesPeak = Math.max(picturesPeak, picturesDrawn);
		logOpening();
		if (!readyLogged && tilesDrawn > 0 && tilesReady == tilesDrawn) {
			readyLogged = true;
			com.flintclient.client.FlintLog.LOGGER.info("Flint wardrobe: {} cards on screen all showing {} ms after opening ({})", tilesDrawn,
				(System.nanoTime() - madeAt) / 1_000_000, shelf.describe());
		}
	}

	// ---------- the window controls (the reference design's tabs) ----------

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
	 * One tab (the reference window-control): a block 64 tall, its icon; the open one filled with the accent and named
	 * (with how many), the others named in their tooltip. A Store kind lists what the account doesn't own yet; Owned
	 * cosmetics everything it owns, its kinds as a second row of tabs; then Outfits, Skin Changer and Badges.
	 */
	private final class Tab extends Pressable {
		static final int KIND = 0;
		static final int HOME = 1;
		static final int PARTNERS = 2;
		/** Cosmetics' last chip where the row is full: the kinds that didn't fit, in a short menu. */
		static final int MORE = 3;
		final Category category;
		final int mode;
		private final TextLine label;
		private final Label count = new Label(Type.COUNT, "");
		private int countShown = Integer.MIN_VALUE;
		private float on = -1;

		Tab(Category category, int mode) {
			super(null);
			this.category = category;
			this.mode = mode;
			this.label = DsType.line(DsType.LABEL, words()); // the kit's type, so it scales with the rest of the page
			setAction(() -> {
				if (mode == MORE) {
					openMore();
				} else if (mode == HOME) {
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
			return mode == MORE ? "More" : mode == HOME ? "Featured" : mode == PARTNERS ? "Partners" : category == Category.SKINS ? "Skin changer"
				: category.title;
		}

		private boolean open() {
			if (mode == MORE) {
				for (Tab t : overflow) {
					if (t.open()) {
						return true;
					}
				}
				return false;
			}
			if (mode == HOME) {
				return homeView && itemPage == null;
			}
			if (mode == PARTNERS) {
				return creatorsView && !homeView;
			}
			return !creatorsView && !homeView && WardrobePage.this.category == category;
		}

		private int n() {
			if (mode == HOME || mode == MORE) {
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
				// No tooltip (owner-eye: a tab's tooltip only repeated its label and covered the controls under it).
				boolean shownBefore = countShown > 0;
				countShown = n;
				count.set(String.valueOf(n));
				if (shownBefore != n > 0) {
					// A kind that comes or goes from the row (Cosmetics shows only the kinds you own).
					WardrobePage.this.invalidate();
				}
				invalidate();
			}
		}

		/**
		 * 1.0.9 (direction A): every tab is its words. Cosmetics: a chip with the name and how many you own; the Store: the name
		 * over the accent line. With {@code pad} each side ({@code icon}: the last-resort compact row's icon size).
		 */
		float width(Canvas m, float pad, float icon) {
			counted();
			if (tabsCompact) {
				return 2 * pad + icon;
			}
			if (!store) {
				// Cosmetics (13-cosmetics-v2, owner-eye 12-20): a chip with the name only (the list's heading says how many).
				return 2 * pad + DsPaint.width(m, label);
			}
			// The Store (10-store-v2): the name alone over the accent line.
			return 2 * pad + DsPaint.width(m, label);
		}

		@Override
		public String narration() {
			return accessibleName() + (mode == KIND ? ", " + n() : "") + (open() ? ", open" : "");
		}

		@Override
		protected void paint(Canvas c) {
			counted();
			boolean open = open();
			float rad = Ds.rControl();
			// Labels in full ink on a light theme and on every Cosmetics chip (owner-eye: chip labels readable on cream).
			int ink = open || !store || DsTheme.light() ? DsTheme.TEXT : Palette.lerp(DsTheme.TEXT_2, DsTheme.TEXT, hover);
			if (store) {
				// The Store's kinds: an underline tab (its name), the open one over the 2 px accent line.
				if (hover > 0.01F && !open) {
					DsPaint.surface(c, x, y + h * 0.14F, w, h * 0.72F, rad, DsTheme.alpha(DsTheme.HOVER, hover), 0);
				}
				if (open) {
					c.fill(c.px(x + tabPad), c.px(y + h) - Math.max(1, c.px(1)), c.px(x + w - tabPad), c.px(y + h), DsTheme.ACCENT_MARK);
				}
			} else {
				// Cosmetics: the kit's filter chip (DsChipFace): NEUTRAL at rest, the ACCENT outline when open; laid on the first
				// surface so the world behind never thins it.
				float sel = open ? 1 : 0;
				rad = DsChipFace.radius();
				DsPaint.surface(c, x, y, w, h, rad, DsTheme.over(DsTheme.SURFACE_1 | 0xFF000000, DsChipFace.mixFill(sel, hover)),
					DsChipFace.mixEdge(sel, hover));
				ink = DsChipFace.mixInk(sel, hover);
			}
			MenuStyle.pressed(c, x, y, w, h, rad, press);
			float icon = tabIcon;
			boolean named = !tabsCompact;
			float ix = named ? x + tabPad : x + (w - icon) / 2;
			if (!named) {
				int glyph = mode == HOME ? HOUSE : mode == PARTNERS ? STAR : icon(category);
				glyph(c, glyph, ix + icon / 2, y + h / 2, icon, ink);
			}
			if (named) {
				float lx = x + tabPad;
				boolean counts = false;
				float room = x + w - tabPad - lx - (counts ? count.width(c) + Ds.S8 : 0);
				DsPaint.text(c, label, lx, y + h / 2, Math.max(d(8), room), ink);
				if (counts) {
					MenuStyle.text(c, count, x + w - tabPad - count.width(c), y + h / 2, DsTheme.TEXT_3);
				}
			}
			MenuStyle.focusRing(c, x, y, w, h, rad, focus);
		}
	}

	/** The Flint Store, at the tabs' right: its icon and name while they fit, else its icon (the name in the tooltip). */
	private final class StoreButton extends Pressable {
		private final Label label = new Label(Type.BUTTON, "Flint Store");
		boolean words = true;

		StoreButton() {
			super(null);
			setAction(() -> com.flintclient.client.ui.FlintScreens.openStore(screen));
			name("Flint Store");
		}

		float width(Canvas m, float pad, float icon, boolean withWords) {
			return 2 * pad + icon + (withWords ? frame.u(12) + label.width(m) : 0);
		}

		@Override
		protected void paint(Canvas c) {
			float rad = MenuStyle.radius();
			MenuStyle.block(c, x, y, w, h, rad, hover, 0);
			MenuStyle.pressed(c, x, y, w, h, rad, press);
			int ink = Palette.lerp(DsTheme.TEXT_2, DsTheme.TEXT, hover);
			float icon = tabIcon;
			float ix = words ? x + tabPad : x + (w - icon) / 2;
			glyph(c, GEM, ix + icon / 2, y + h / 2, icon * 0.8F, Palette.lerp(DsTheme.ACCENT, DsTheme.ACCENT_HOVER, hover));
			if (words) {
				float lx = ix + icon + frame.u(12);
				MenuStyle.fitted(c, label, lx, y + h / 2, ink, Math.max(d(8), x + w - tabPad - lx));
			}
			MenuStyle.focusRing(c, x, y, w, h, rad, focus);
		}
	}

	/**
	 * The Store's featured hero (v2): a flat stage the width of the page; the player wearing the item stands on its floor in the
	 * middle of the right half, with its contact shadow (one picture: never the item on its own beside it). On the left: the banner's name as a chip, the item's name, one
	 * line, its price (the Merit at 46 px),
	 * View and Try on. The dots and ‹ › sit together at the bottom right. Never a picture behind the renders.
	 */
	private final class BannerArea extends Pressable {
		private int shownIndex;
		private long since = -1;
		private final DsButton viewButton = new DsButton("View", DsButton.Kind.PRIMARY, this::opened);
		private final DsButton tryButton = new DsButton("Try on", DsButton.Kind.SECONDARY, () -> {
			storeTryOn = true;
			opened();
		});
		private final DsIconButton prev = new DsIconButton(DsIcon.CHEVRON_LEFT, "Previous", () -> step(-1));
		private final DsIconButton next = new DsIconButton(DsIcon.CHEVRON_RIGHT, "Next", () -> step(1));
		private final TextLine chip = DsType.line(DsType.CAPTION, "");
		private final TextLine title = DsType.line(DsType.DISPLAY, "");
		private final TextLine line = DsType.line(DsType.BODY, "");
		/** The slim tile's line where the whole one doesn't fit its column: who made it ("by …"), or the kind. */
		private final TextLine lineShort = DsType.line(DsType.BODY, "");
		private final TextLine price = DsType.line(DsType.DISPLAY, "");
		private final TextLine money = DsType.line(DsType.BODY, "");
		/** The compact hero's name and price (a short window, 1280 × 720): a step down the ramp, the same words. */
		private final TextLine titleCompact = DsType.line(DsType.HEADLINE, "");
		private final TextLine priceCompact = DsType.line(DsType.HEADLINE, "");
		/** The window is too short for the full hero group: the compact one (smaller name and price, tighter gaps). */
		private boolean compact;
		/**
		 * Set by the page before it places the hero: a tile two cards wide in the first row of cards (a short window), the player
		 * on the left with the pager under it, the words, the price and the buttons on the right.
		 */
		boolean slim;
		/** The slim tile as laid out (units): the player's feet, its height, its column's width; the words' left edge. */
		private float slimFeet;
		private float slimRenderH;
		private float slimPlayerW;
		private float slimWordsX;
		/** The View button's label: the kind named ("View cape"), or the slim tile's short one. */
		private String viewLong = "View";
		private String viewShort = "View";
		private DsButton.@Nullable Size buttonsSize;
		/** The slim tile's name on two lines where one doesn't fit its column; the width (pixels) and name it was split for. */
		private final TextLine slimName1 = DsType.line(DsType.HEADLINE, "");
		private final TextLine slimName2 = DsType.line(DsType.HEADLINE, "");
		private int slimSplitPx = -1;
		private String slimSplitOf = "";
		private final ShotKey wearingKey = new ShotKey();
		private SocialLink.@Nullable Banner textsFor;
		// The hero's player: one live draw a frame (26.x draws one picture-in-picture player a frame); the draw's arguments in
		// fields, nothing allocated a frame.
		private @Nullable Canvas heroCanvas;
		private @Nullable Texture heroCape;
		private int heroX;
		private int heroY;
		private int heroW;
		private int heroH;
		private float heroYaw;
		private float heroUnit;
		private boolean heroDrawn;
		private boolean heroFailed;
		private @Nullable Item heroOutfitFor;
		private Map<String, Item> heroOutfit = Map.of();
		private final Runnable heroDraw = () -> {
			Canvas on = heroCanvas;
			if (on != null) {
				heroDrawn = MenuHost.previewPlayer(on.frame(), ownSkin(), ownSlim(), heroCape, heroX, heroY, heroW, heroH, MenuHost.storeYaw(heroYaw), 6.0F);
			}
		};

		/**
		 * The player (the account's own skin) wearing {@code it} on the hero's stage, as in game: a cape playing whole
		 * ({@link StoreCapes#steadyPreview}: never part-loaded, its own frame times, made at the size it is shown), a pet on the
		 * shoulder, another kind as the 3D renderer wears it. Where this game can't draw the player, the mannequin's still render
		 * wearing it. The other banners' capes are made ready meanwhile, so a banner change shows its cape at once.
		 */
		private void paintHeroPlayer(Canvas c, Item it, SocialLink.@Nullable StoreHome hm, float midX, int feetY, float renderH) {
			int boxH = Math.max(8, Math.round(renderH / 0.905F));
			float unitPixels = boxH / 2.1F / 16.0F * 0.9375F;
			heroUnit = unitPixels;
			boolean cape = "cape".equals(it.kind());
			Texture capeTex = cape ? heroCape(it, unitPixels, true) : null;
			if (hm != null) {
				// The next banner's cape, then the previous one's, made ready: with this one, three capes (a poster and frames
				// each) in StoreCapes' six kept, so none is pushed out while it shows.
				List<SocialLink.Banner> all = hm.banners();
				int n = all.size();
				int at = Math.min(shownIndex, Math.max(0, n - 1));
				for (int k = 1; k <= 2 && k < n; k++) {
					Item other = item(all.get(k == 1 ? (at + 1) % n : (at - 1 + n) % n));
					if (other != null && other != it && "cape".equals(other.kind())) {
						heroCape(other, unitPixels, false);
					}
				}
			}
			Studio.contact(c, midX, feetY, renderH * 0.30F);
			if (cape && capeTex == null) {
				// Its picture or frames are on their way (the other banners' are made ahead, so only at the first showing).
				return;
			}
			if (!heroFailed) {
				if (heroOutfitFor != it) {
					heroOutfitFor = it;
					String slot = it.slot();
					heroOutfit = slot == null || "pet".equals(it.kind()) && !wornIn3d(it) ? Map.of() : Map.of(slot, it);
				}
				heroCanvas = c;
				heroCape = capeTex;
				heroH = boxH;
				heroW = Math.round(boxH * 0.8F);
				heroX = Math.round(midX - heroW / 2.0F);
				heroY = Math.round(feetY - boxH / 2.0F - boxH / 2.1F * 0.95F);
				heroYaw = cape ? HERO_YAW : 25;
				heroDrawn = false;
				try {
					CosmeticPreview.drawWearingAsIs(heroOutfit, heroDraw);
				} catch (RuntimeException | LinkageError err) {
					heroFailed = true;
					com.flintclient.client.FlintLog.LOGGER.warn("Flint Store: the hero's player couldn't be drawn; it shows the mannequin's picture", err);
				} finally {
					heroCanvas = null;
				}
				if (heroDrawn) {
					return;
				}
			}
			// This game can't draw the player here: the mannequin's still render wearing it (its box as tall as the render asks).
			int ph = Math.max(8, Math.round(renderH / 0.80F));
			int y0 = feetY - Math.round(ph * 0.92F);
			int manW = Math.round(ph * 0.8F);
			int manX = Math.round(midX) - manW / 2;
			if (cape) {
				drawShot(c, it, StudioRender.Shot.WEARING, wearingKey, manX, y0, manW, ph, HERO_YAW, 9, 0.92F, 0.80F);
			} else {
				paintProduct(c, it, wearingKey, manX - manW / 2, y0, manW * 2, ph, feetY, HERO_YAW, 9, true);
			}
		}

		/**
		 * The hero's cape texture for {@code cape} shown at {@code unitPixels} screen pixels a cape unit: whole or null
		 * ({@link StoreCapes#steadyPreview}); {@code draw} false: only made ready.
		 */
		private @Nullable Texture heroCape(Item cape, float unitPixels, boolean draw) {
			CosmeticShelf.CapeArt art = shelf.capeArt(cape);
			if (art == null) {
				shelf.poster(keyOf(cape), client.playing(), cape, draw);
				return null;
			}
			StoreCapes<?> capes = StoreCapes.shared();
			if (capes == null || storeCapesFailed) {
				return draw ? capeTexture(cape, unitPixels) : null;
			}
			try {
				return CosmeticShelf.capeTexture(capes.steadyPreview(art.sha256(), art.image(), Kit.reduced() ? null : shelf.animation(cape), epochMillis,
					unitPixels, draw));
			} catch (RuntimeException | LinkageError e) {
				storeCapesFailed = true;
				com.flintclient.client.FlintLog.LOGGER.warn("Flint Store: the hero's cape failed; it shows the window's own", e);
				return null;
			}
		}

		/** Whether banner {@code b}'s item can show at once (a cape whole, at the hero's size). */
		private boolean heroReady(SocialLink.Banner b) {
			Item it = item(b);
			return it == null || !"cape".equals(it.kind()) || heroUnit <= 0 || heroCape(it, heroUnit, false) != null;
		}
		private @Nullable Item textsItem;
		/** What the texts were made from besides the banner and item: the partners list (who made it) and whether it is owned. */
		private @Nullable List<Creator> textsCreators;
		private boolean textsOwned;
		private @Nullable Cosmetics textsCatalog;

		BannerArea() {
			super(null);
			setAction(this::opened);
			name("Featured");
			add(viewButton);
			add(tryButton);
			add(prev);
			add(next);
			viewButton.name("View featured item");
			tryButton.name("Try on featured item");
		}

		private void step(int by) {
			SocialLink.StoreHome h = home;
			if (h == null || h.banners().isEmpty()) {
				return;
			}
			int n = h.banners().size();
			shownIndex = ((shownIndex + by) % n + n) % n;
			since = Clock.millis();
			WardrobePage.this.invalidate();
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
			if (hover < 0.5F && h.banners().size() > 1 && now - since >= Math.max(4000, h.rotateMillis())) {
				int next = (shownIndex + 1) % h.banners().size();
				if (heroReady(h.banners().get(next)) || now - since >= Math.max(4000, h.rotateMillis()) + 1500) {
					shownIndex = next;
					since = now;
				}
			}
			return h.banners().get(Math.min(shownIndex, h.banners().size() - 1));
		}

		/** The item the banner shows: its own, else its collection's first (a cape first), else null. */
		private @Nullable Item item(SocialLink.Banner b) {
			if (b.item() != null) {
				Item it = listed(shown, b.item());
				if (it != null) {
					return it;
				}
			}
			if (b.collection() != null) {
				for (SocialLink.Collection col : collections) {
					if (col.slug().equals(b.collection())) {
						Item first = null;
						for (String id : col.ids()) {
							Item it = listed(shown, id);
							if (it != null && "cape".equals(it.kind())) {
								return it;
							}
							if (first == null) {
								first = it;
							}
						}
						return first;
					}
				}
			}
			return null;
		}

		private void opened() {
			SocialLink.Banner b = current();
			if (b == null) {
				return;
			}
			Item it = item(b);
			if (b.item() != null && it != null) {
				openItem(Entry.of(it, locale));
				WardrobePage.this.invalidate();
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
			if (it != null) {
				openItem(Entry.of(it, locale));
				WardrobePage.this.invalidate();
				return;
			}
			if (b.url() != null) {
				openLink.accept(b.url());
			}
		}

		/** The hero's words and buttons, one group (units): the name, the line, the price row, then the buttons {@code bh} tall. */
		static float heroGroupH(float bh) {
			return DsType.lineHeight(DsType.DISPLAY) + Ds.S4 + DsType.lineHeight(DsType.BODY) + Ds.S16 + 23 + Ds.S24 + bh;
		}

		/** The compact hero's group (a short window): the name and price a step down the ramp, the gaps halved. */
		static float heroGroupCompactH(float bh) {
			return DsType.lineHeight(DsType.HEADLINE) + Ds.S4 + DsType.lineHeight(DsType.BODY) + Ds.S8 + 18 + Ds.S12 + bh;
		}

		private void sizeButtons(DsButton.Size size) {
			if (buttonsSize != size) {
				buttonsSize = size;
				viewButton.size(size);
				tryButton.size(size);
				prev.size(size);
				next.size(size);
			}
		}

		@Override
		protected void layout() {
			sizeButtons(slim ? DsButton.Size.SM : DsButton.Size.MD);
			viewButton.setLabel(slim ? viewShort : viewLong);
			float in = Math.min(Ds.S48 - Ds.S16, w * 0.04F);
			float bh = Math.max(viewButton.prefHeight(0), tryButton.prefHeight(0));
			float vw = viewButton.prefWidth();
			float tw = tryButton.prefWidth();
			if (slim) {
				// A tile two cards wide, the cards' height: the player on the left as tall as the tile lets it (never smaller than
				// a card's), ‹ the dots › under it; the words from the top on the right, Try on and View at the bottom.
				compact = true;
				float pad = Ds.S16;
				float ib = prev.prefWidth();
				SocialLink.StoreHome hm = home;
				int n = hm == null ? 0 : hm.banners().size();
				float pagerW = n > 1 ? 2 * ib + 2 * Ds.S8 + 10 + (n - 1) * 6 : 0;
				slimFeet = y + h - pad - (n > 1 ? ib + Ds.S8 : Ds.S8);
				slimRenderH = Math.max(d(30), (slimFeet - y - pad) * 0.92F);
				slimPlayerW = Math.max(slimRenderH * 0.62F, pagerW);
				float pcx = x + pad + slimPlayerW / 2;
				prev.setBounds(pcx - pagerW / 2, y + h - pad - ib, ib, ib);
				next.setBounds(pcx + pagerW / 2 - ib, y + h - pad - ib, ib, ib);
				slimWordsX = x + pad + slimPlayerW + Ds.S16;
				float ww = Math.max(d(40), x + w - pad - slimWordsX);
				float by = y + h - pad - bh;
				if (!tryButton.visible() || tw + Ds.S8 + vw <= ww) {
					tryButton.setBounds(slimWordsX, by, tw, bh);
					viewButton.setBounds(tryButton.visible() ? slimWordsX + tw + Ds.S8 : slimWordsX, by, vw, bh);
				} else {
					// A narrow column: View under Try on.
					viewButton.setBounds(slimWordsX, by, Math.min(ww, vw), bh);
					tryButton.setBounds(slimWordsX, by - Ds.S8 - bh, Math.min(ww, tw), bh);
				}
				return;
			}
			// The words and the buttons as one group, centred top to bottom (no dead band between the price and the buttons); the
			// compact group where the full one doesn't fit (1280 x 720: the hero stays, owner ruling, a step smaller).
			compact = heroGroupH(bh) + 2 * in > h;
			float group = compact ? heroGroupCompactH(bh) : heroGroupH(bh);
			float by = y + Math.max(in, (h - group) / 2) + group - bh;
			viewButton.setBounds(x + in, by, vw, bh);
			tryButton.setBounds(x + in + vw + Ds.S12, by, tw, bh);
			float ib = prev.prefWidth();
			next.setBounds(x + w - in * 0.6F - ib, y + h - in * 0.6F - ib, ib, ib);
			prev.setBounds(x + w - in * 0.6F - 2 * ib - Ds.S8, y + h - in * 0.6F - ib, ib, ib);
		}

		@Override
		protected void paint(Canvas c) {
			SocialLink.Banner b = current();
			if (b == null) {
				return;
			}
			Item it = item(b);
			boolean ownedNow = it != null && ownsItem(it);
			if (b != textsFor || it != textsItem || creatorList != textsCreators || ownedNow != textsOwned || shown != textsCatalog) {
				textsFor = b;
				textsItem = it;
				textsCreators = creatorList;
				textsOwned = ownedNow;
				textsCatalog = shown;
				String name = it != null ? it.name() : b.title();
				title.set(name);
				chip.set(it != null && !b.title().equalsIgnoreCase(name) && !b.title().equalsIgnoreCase("Featured") ? b.title() : "");
				String maker = it == null ? null : makerOf(it);
				String kindWord = it == null ? "" : (it.animation() != null ? "Animated " : "")
					+ CosmeticKinds.categoryOf(it.kind()).one.toLowerCase(Locale.ROOT);
				line.set(it == null ? "" : maker != null ? Character.toUpperCase(kindWord.charAt(0)) + kindWord.substring(1) + " by " + maker
					: Character.toUpperCase(kindWord.charAt(0)) + kindWord.substring(1) + " · Flint Store");
				lineShort.set(it == null ? "" : maker != null ? "by " + maker : "Flint Store");
				String m = it == null || ownedNow ? null : WardrobeModel.money(it.priceMinor(), it.currency(), locale);
				// Merit first, its money beside it; an item sold only for money shows its money in the price's place (as the cards).
				boolean moneyOnlyNow = it != null && !ownedNow && it.price() < 0 && m != null;
				price.set(ownedNow ? "Owned" : it != null && it.price() >= 0 ? String.format(Locale.US, "%,d", it.price()) : moneyOnlyNow ? m : "");
				money.set(m == null || moneyOnlyNow ? "" : "· " + m);
				titleCompact.set(title.text());
				priceCompact.set(price.text());
				String kindName = it == null ? "" : CosmeticKinds.categoryOf(it.kind()).one.toLowerCase(Locale.ROOT);
				viewLong = it == null ? "Open" : "View " + kindName;
				viewShort = it == null ? "Open" : "View";
				viewButton.setLabel(slim ? viewShort : viewLong);
				viewButton.name("View " + name);
			}
			boolean tryNow = it != null && it.slot() != null && !ownsItem(it);
			if (tryNow != tryButton.visible()) {
				// The buttons' places depend on it (the slim tile's row).
				tryButton.setVisible(tryNow);
				WardrobePage.this.invalidate();
			}
			SocialLink.StoreHome hm = home;
			int n = hm == null ? 0 : hm.banners().size();
			prev.setVisible(n > 1);
			next.setVisible(n > 1);
			float r = slim ? CARD_R : 8;
			DsPaint.elevation(c, x, y, w, h, r, slim ? 2 : 3);
			int x0 = c.px(x);
			int y0 = c.px(y);
			int x1 = c.px(x + w);
			int y1 = c.px(y + h);
			int pw = x1 - x0;
			int ph = y1 - y0;
			int sr = c.px(r);
			Studio.stage(c, x0, y0, x1, y1, sr);
			if (slim) {
				paintSlim(c, it, hm, ownedNow);
			} else if (it != null) {
				// One picture (owner): the player wearing the item, nearly the band's height, about 62 % across (the words left of
				// it); never the item on its own.
				paintHeroPlayer(c, it, hm, x0 + pw * HERO_PLAYER_X, y0 + Math.round(ph * 0.965F), ph * 0.92F);
			}
			if (slim) {
				paintPager(c, n);
				c.ring(x0, y0, pw, ph, sr, DsPaint.hairline(c), DsTheme.alpha(DsTheme.TEXT, 0.08F + 0.08F * hover));
				DsPaint.focusRing(c, x, y, w, h, r, focus);
				return;
			}
			// The words, over the buttons (the group laid out centred): the chip, the name, the line, the price.
			float in = Math.min(Ds.S48 - Ds.S16, w * 0.04F);
			float tx = x + in;
			// The words keep left of the player (about 0.3 of its height each side of its middle).
			float textW = Math.max(w * 0.3F, w * HERO_PLAYER_X - h * 0.92F * 0.3F - Ds.S24 - in);
			TextLine name = compact ? titleCompact : title;
			TextLine amount = compact ? priceCompact : price;
			float nameH = DsType.lineHeight(compact ? DsType.HEADLINE : DsType.DISPLAY);
			float bottom = viewButton.y() - (compact ? Ds.S12 : Ds.S24);
			float half = compact ? Math.max(9, nameH / 2) : Math.max(11.5F, nameH / 2);
			float py = bottom - half;
			float ly = (price.text().isEmpty() ? bottom : py - half - (compact ? Ds.S8 : Ds.S16)) - DsType.lineHeight(DsType.BODY) / 2;
			float ty = ly - DsType.lineHeight(DsType.BODY) / 2 - Ds.S4 - nameH / 2;
			// The banner's own name as a chip when it has one ("Winter drop"); never a second "Featured" (the tab says it).
			if (!chip.text().isEmpty()) {
				float chipTop = ty - nameH / 2 - (compact ? Ds.S8 : Ds.S16) - DsChipFace.TAG_HEIGHT;
				if (chipTop >= y + Ds.S8) {
					paintGlassChip(c, tx, chipTop, chip, DsChipFace.NEUTRAL);
				}
			}
			DsPaint.text(c, name, tx, ty, textW, DsTheme.TEXT);
			DsPaint.text(c, line, tx, ly, textW, DsTheme.TEXT_2);
			if (!price.text().isEmpty()) {
				float mx = tx;
				boolean owned = ownedNow;
				if (!owned && it != null && it.price() >= 0) {
					float mu = meritUnits(c, compact ? 18 : 23);
					com.flintclient.client.render.MeritIcon.draw(c, c.px(tx + mu / 2), c.px(py), c.px(mu), 0xFFFFFFFF);
					mx += mu + (compact ? Ds.S8 : Ds.S12);
				}
				DsPaint.text(c, amount, mx, py, textW, owned ? DsTheme.TEXT_2 : DsTheme.TEXT);
				if (!money.text().isEmpty()) {
					DsPaint.text(c, money, mx + DsPaint.width(c, amount) + (compact ? Ds.S8 : Ds.S12), py + (compact ? 2 : 3), textW, DsTheme.TEXT_3);
				}
			}
			paintPager(c, n);
			c.ring(x0, y0, pw, ph, sr, DsPaint.hairline(c), DsTheme.alpha(DsTheme.TEXT, 0.08F + 0.08F * hover));
			DsPaint.focusRing(c, x, y, w, h, r, focus);
		}

		/**
		 * The slim tile: the player wearing the item on the left (taller than a card's figure, never dropped), the name (two lines
		 * where one doesn't fit), its line ("by …" where the whole one doesn't fit), the price; the buttons laid out at the bottom.
		 */
		private void paintSlim(Canvas c, @Nullable Item it, SocialLink.@Nullable StoreHome hm, boolean ownedNow) {
			float pad = Ds.S16;
			if (it != null) {
				paintHeroPlayer(c, it, hm, c.px(x + pad + slimPlayerW / 2), c.px(slimFeet), c.px(slimRenderH));
			}
			float wx = slimWordsX;
			float ww = Math.max(d(40), x + w - pad - wx);
			float nameH = DsType.lineHeight(DsType.HEADLINE);
			float lineH = DsType.lineHeight(DsType.BODY);
			boolean two = splitSlimName(c, ww);
			float buttonsTop = Math.min(viewButton.y(), tryButton.visible() ? tryButton.y() : viewButton.y()) - Ds.S8;
			boolean priced = !price.text().isEmpty();
			// The line where there is room for it over the price (the name and the price always).
			float need = (two ? 2 : 1) * nameH + Ds.S4 + lineH + (priced ? Ds.S12 + nameH : 0);
			boolean sub = need <= buttonsTop - y - pad;
			float ty = y + pad;
			DsPaint.text(c, two ? slimName1 : titleCompact, wx, ty + nameH / 2, ww, DsTheme.TEXT);
			ty += nameH;
			if (two) {
				DsPaint.text(c, slimName2, wx, ty + nameH / 2, ww, DsTheme.TEXT);
				ty += nameH;
			}
			if (sub) {
				ty += Ds.S4;
				DsPaint.text(c, DsPaint.width(c, line) <= ww ? line : lineShort, wx, ty + lineH / 2, ww, DsTheme.TEXT_2);
				ty += lineH;
			}
			if (priced) {
				ty += Ds.S12;
				float cy = ty + nameH / 2;
				float mx = wx;
				if (it != null && !ownedNow && it.price() >= 0) {
					float mu = meritUnits(c, 18);
					com.flintclient.client.render.MeritIcon.draw(c, c.px(mx + mu / 2), c.px(cy), c.px(mu), 0xFFFFFFFF);
					mx += mu + Ds.S8;
				}
				float amountW = DsPaint.width(c, priceCompact);
				DsPaint.text(c, priceCompact, mx, cy, amountW + 1, ownedNow ? DsTheme.TEXT_2 : DsTheme.TEXT);
				float moneyW = money.text().isEmpty() ? 0 : DsPaint.width(c, money);
				if (moneyW > 0 && mx + amountW + Ds.S8 + moneyW <= wx + ww) {
					DsPaint.text(c, money, mx + amountW + Ds.S8, cy + 2, moneyW + 1, DsTheme.TEXT_3);
				}
			}
		}

		/** The slim tile's name on one line, else two (split at the last space that lets the first part fit); whether two. */
		private boolean splitSlimName(Canvas c, float ww) {
			int px = c.px(ww);
			String name = titleCompact.text();
			if (px != slimSplitPx || !name.equals(slimSplitOf)) {
				slimSplitPx = px;
				slimSplitOf = name;
				slimName2.set("");
				if (DsPaint.width(c, titleCompact) > ww) {
					for (int i = name.lastIndexOf(' '); i > 0; i = name.lastIndexOf(' ', i - 1)) {
						slimName1.set(name.substring(0, i));
						if (DsPaint.width(c, slimName1) <= ww) {
							slimName2.set(name.substring(i + 1));
							break;
						}
					}
				}
				if (slimName2.text().isEmpty()) {
					slimName1.set(name);
				}
			}
			return !slimName2.text().isEmpty();
		}

		/** The pager dots: left of ‹ › on the band, between them under the slim tile's player (more than one banner). */
		private void paintPager(Canvas c, int n) {
			if (n > 1) {
				float dotsRight = slim ? next.x() - Ds.S8 : prev.x() - Ds.S16;
				float dy = prev.y() + prev.height() / 2;
				float dotW = 3;
				float active = 10;
				float gap = 3;
				float total = active + (n - 1) * (dotW + gap);
				float dx = slim ? prev.right() + (next.x() - prev.right() - total) / 2 : dotsRight - total;
				for (int i = 0; i < n; i++) {
					float ww = i == shownIndex ? active : dotW;
					DsPaint.surface(c, dx, dy - 1, ww, 2, 1, i == shownIndex ? DsTheme.TEXT : DsTheme.alpha(DsTheme.TEXT, 0.35F), 0);
					dx += ww + gap;
				}
			}
		}
	}

	/** the reference design's close button: 48 square, a fine light edge, the cross. */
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
			MenuStyle.ring(c, x, y, w, h, rad, Math.max(1, c.px(d(1))), Palette.withAlpha(DsTheme.TEXT, 0.28F + 0.4F * hover));
			glyph(c, XMARK, x + w / 2, y + h / 2, h * 0.46F, Palette.lerp(DsTheme.TEXT_2, DsTheme.TEXT, hover));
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
			this.name = new Label(Type.SEGMENT, category.title);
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
			int ink = Palette.lerp(n == 0 ? Palette.withAlpha(DsTheme.TEXT_3, 0.6F) : Palette.lerp(DsTheme.TEXT_2, DsTheme.TEXT, hover),
				DsTheme.ACCENT_INK, on);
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
				SocialParts.dot(c, x + w - d(6), y + d(6), d(5), on > 0.5F ? DsTheme.ACCENT_INK : DsTheme.SUCCESS);
			}
			MenuStyle.focusRing(c, x, y, w, h, rad, focus);
		}
	}

	// ---------- the tiles ----------

	/** A tile's width in window pixels at the reference design's size (General › Menu size scales it). */
	static int cardPx() {
		return Math.round(TILE_W * MenuStyle.menuZoom());
	}

	/** Whether every tile has a line more for its price ("$5.94", then "1,615 Merits"): the grid stays even. Set by the grid's layout. */
	private boolean pricesWrap;

	/**
	 * the reference design's grid (the reference cosmetic-list): 24 in from the block's edges, tiles 178 × 214 with 14 between them across
	 * and 12 down, four to a row, the row shared out.
	 */
	/**
	 * The Store's tiles: an item's (its kind pages, Home, a storefront) a little taller than wide-and-short, the item centred
	 * over its name and price; a partner's card wide.
	 */
	private static final float STORE_TILE_W = 410;
	private static final float STORE_TILE_H = 300;
	/** A partner's card: its padding, its logo (units) and its banner's shape (width over height). */
	private static final float PARTNER_PAD = Ds.S16;
	private static final float PARTNER_AVATAR = 56;
	private static final float PARTNER_BANNER_ASPECT = 3.2F;
	/** At most this many of a partner's items on its card, side by side. */
	private static final int PARTNER_ITEMS = 3;

	/** A partner card's banner height for a card {@code tw} wide (the banner is inset {@link Ds#S8} at the top and sides). */
	static float partnerBannerH(float tw) {
		return Math.max(40, (tw - 2 * Ds.S8) / PARTNER_BANNER_ASPECT);
	}

	/** Under a partner card's banner: the logo's lower half or the name (two lines) and the count, whichever is taller. */
	static float partnerHeadH() {
		return Math.max(PARTNER_AVATAR / 2, 2 * DsType.lineHeight(DsType.TITLE) + Ds.S4 + DsType.lineHeight(DsType.BODY) + Ds.S8);
	}

	/** A partner's card height for a card {@code tw} wide: the banner, the logo and name under it, then its worn items. */
	static float partnerCardH(float tw) {
		float cellW = (tw - 2 * PARTNER_PAD - (PARTNER_ITEMS - 1) * Ds.S8) / PARTNER_ITEMS;
		return Ds.S8 + partnerBannerH(tw) + partnerHeadH() + Ds.S16 + Math.max(48, cellW * 1.25F) + PARTNER_PAD;
	}

	/** The Store's tiles to a row for a row {@code px} window pixels wide: four at 1080p (owner, 1.0.5 round 6), then 3, 2, 1. Pure. */
	static int storePerRow(int px) {
		return px >= 1400 ? 5 : px >= 1000 ? 4 : px >= 720 ? 3 : px >= 440 ? 2 : 1;
	}

	private final class Grid extends Node {
		/** The grid's inset: the Store's cards line up with the hero (room only for the hover's lift); Cosmetics keeps its own. */
		private float gridPad() {
			return store ? Ds.S8 : frame.u(GRID_PAD);
		}

		private int per(float width) {
			if (!store) {
				// the reference design's four (five where wide), but never so narrow that a name like "Eternal Blade" can't sit on one line:
				// the names are kit text (units), the frame's tiles shrink with the window, so a small window gets fewer.
				float gap = frame.u(TILE_GAP_X);
				int byText = (int) ((width - 2 * gridPad() + gap + 0.01F) / (TILE_TEXT_MIN_W + gap));
				return Math.max(2, Math.min(tilesPerRow(frame, width), byText));
			}
			// By the row's width in window pixels, so a small window gets fewer tiles: every page four to a row at 1080p.
			// Partners (owner): three bigger cards to a row at every size, two or one only in a very narrow window.
			int rowPx = measure().px(width - 2 * gridPad());
			if (creatorsView && openCreator == null) {
				return rowPx >= 640 ? 3 : rowPx >= 400 ? 2 : 1;
			}
			int per = storePerRow(rowPx);
			// A short window: narrower cards (more to a row, up to five, never under the 1080p card's width) rather than a picture
			// squashed to a strip, so the row that fits whole still looks like the Store.
			while (per < 5 && storeStage(tileW(width, per)) < storeStageH(tileW(width, per)) * 0.62F
					&& tileW(width, per + 1) >= STORE_CARD_MIN_W) {
				per++;
			}
			return per;
		}

		private float tileW(float width, int per) {
			return Math.max(d(40), (width - 2 * gridPad() - (per - 1) * frame.u(TILE_GAP_X)) / per);
		}

		private float tileH(float tw) {
			if (!store) {
				return ownedTileH(tw) - ownedStageH(tw) + ownedStage(tw);
			}
			return creatorsView && openCreator == null ? partnerCardH(tw) : storeCardH(tw) - storeStageH(tw) + storeStage(tw);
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
			int slots = holdsHero() ? n - 1 + Math.min(2, per) : n;
			int rowsN = (slots + per - 1) / per;
			float th = tileH(tileW(width, per));
			return 2 * gridPad() + rowsN * th + Math.max(0, rowsN - 1) * frame.u(TILE_GAP_Y);
		}

		/** Whether the hero is a tile here (the last child, two cards wide at the first row's start). */
		private boolean holdsHero() {
			return bannerArea.parent() == this;
		}

		/** The slots the hero took when last laid out (0: not here). */
		private int laidHero;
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
			float pad = gridPad();
			laidPer = per;
			laidPitch = th + frame.u(TILE_GAP_Y);
			laidPad = pad;
			int hero = holdsHero() ? Math.min(2, per) : 0;
			laidHero = hero;
			int slot = hero;
			for (int i = 0; i < childCount(); i++) {
				Node tile = child(i);
				if (tile == bannerArea) {
					tile.setBounds(x + pad, y + pad, hero * tw + (hero - 1) * frame.u(TILE_GAP_X), th);
					continue;
				}
				tile.setBounds(x + pad + (slot % per) * (tw + frame.u(TILE_GAP_X)), y + pad + slot / per * laidPitch, tw, th);
				slot++;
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
			// The hero (a tile here, the last child) takes the first row's first slots; the cards follow it.
			int hero = laidHero > 0 && holdsHero() ? laidHero : 0;
			int cards = n - (hero > 0 ? 1 : 0);
			int from = Math.max(0, Math.min(cards, first * laidPer - hero));
			int to = Math.max(from, Math.min(cards, (last + 1) * laidPer - hero));
			if (!revealed && !reveal(from, to)) {
				// Not yet: the tiles' pictures are asked for, nothing is drawn (the page shows once, whole).
				gridPainted = 0;
				return;
			}
			if (hero > 0 && first == 0) {
				paintChild(c, bannerArea);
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

	/** Fourteen days: an item the Store added within them wears the reference design's NEW! label. */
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
	 * One tile (the reference cosmetic-item): a block; the picture over it; the lock (open in green for what is the
	 * account's, closed in grey for the Store's), the NEW! label on its top edge; the name and one quiet line (its price,
	 * or Equipped in green). Equipped: the reference design's green ring and tint; selected: the accent ring.
	 */
	private final class Card extends Pressable {
		final Entry entry;
		private final String shelfKey;
		private final Label nameLine;
		private final Label state = new Label(Type.PILL_NOTE, "");
		private final Label newLabel = new Label(Type.BADGE, "New");
		/** An outfit's "3 items", made once. */
		private final String outfitLine;
		/** A creator's "12 items", made once. */
		private final String outfitLineCreator;
		/** A locked item's price in two parts, for a tile too narrow for it on one line ("$5.94", "1,615 Merits"); empty when it has no two. */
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
			int dy = Math.round(c.px(-lift * (store ? Ds.S4 : d(2))));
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

		private final ShotKey tileKey = new ShotKey();
		private final TextLine tileName = DsType.line(DsType.STRONG, "");
		private final TextLine tileLine = DsType.line(DsType.CAPTION, "");
		/** The name on two lines when one is too narrow for it, split at a space; made again only when the name or width changes. */
		private final TextLine tileName1 = DsType.line(DsType.STRONG, "");
		private final TextLine tileName2 = DsType.line(DsType.STRONG, "");
		private String splitFor = "";
		private float splitW = -1;
		private boolean split;

		private boolean splitName(Canvas c, float width) {
			String name = tileName.text();
			if (width != splitW || !name.equals(splitFor)) {
				splitW = width;
				splitFor = name;
				split = false;
				if (DsPaint.overflows(c, tileName, width)) {
					for (int at = name.lastIndexOf(' '); at > 0; at = name.lastIndexOf(' ', at - 1)) {
						tileName1.set(name.substring(0, at));
						if (!DsPaint.overflows(c, tileName1, width)) {
							tileName2.set(name.substring(at + 1));
							split = true;
							break;
						}
					}
				}
			}
			return split;
		}
		private final TextLine tileWorn = DsType.line(DsType.CAPTION, "Equipped");
		private final TextLine tileTrying = DsType.line(DsType.CAPTION, "Trying on");
		private @Nullable String tileLineFor;

		/**
		 * A Cosmetics tile (v2): a small studio stage on top (a cape worn by the mannequin, from behind; a pet on its floor; another
		 * kind's model; a skin, an outfit or a badge), then its name and one quiet line (who made it, its price, Classic or
		 * Slim). Equipped or Trying on sits top left; the selected tile has the accent ring.
		 */
		private void paintOwned(Canvas c) {
			boolean worn = worn();
			boolean locked = locked();
			boolean picked = entry.key.equals(selectedKey);
			pick = MenuStyle.ease(pick, picked);
			float r = Ds.rCard();
			float lifted = Math.max(hover, focus);
			if (lifted > 0.02F) {
				DsPaint.elevation(c, x, y, w, h, r, 1);
			}
			DsPaint.surface(c, x, y, w, h, r, DsTheme.alpha(DsTheme.SURFACE_1, 0.92F), DsTheme.LINE);
			float stageH = ownedStage(w);
			int sx0 = c.px(x);
			int sy0 = c.px(y);
			int sx1 = c.px(x + w);
			int sy1 = c.px(y + stageH);
			int sw = sx1 - sx0;
			int sh = sy1 - sy0;
			int sr = c.px(r);
			Item it = entry.item;
			int feet = sy0 + Math.round(sh * 0.9F);
			Studio.stage(c, sx0, sy0, sx1, sy1, sr, true);
			boolean ready = true;
			if (it != null && "cape".equals(it.kind())) {
				Studio.contact(c, (sx0 + sx1) / 2.0F, feet, sw * 0.42F);
				ready = drawShot(c, it, StudioRender.Shot.WEARING, tileKey, sx0, sy0, sw, sh, HERO_YAW, 9, 0.9F, 0.80F);
			} else if (it != null) {
				ready = paintProduct(c, it, tileKey, sx0, sy0, sw, sh, feet, PET_TILE_YAW, 8, hover > 0.02F || focus > 0.02F);
			} else if (entry.badge != null) {
				float ws = Math.min(w, stageH) * 0.5F;
				BadgeArt.mark(c, entry.badge, x + (w - ws) / 2, y + (stageH - ws) / 2, ws);
			} else {
				picture(c, x + Ds.S8, y + Ds.S8, w - Ds.S16, stageH - Ds.S16);
			}
			tilesDrawn++;
			tilesReady += ready ? 1 : 0;
			TextLine tag = worn ? tileWorn : picked && it != null && it.slot() != null && !"emote".equals(it.kind()) ? tileTrying : null;
			DsChipFace tagFace = worn ? DsChipFace.ACCENT : DsChipFace.NEUTRAL;
			// The name, then one quiet line.
			String line;
			if (locked) {
				line = entry.locked != null ? entry.locked : "In the Store";
			} else if (entry.outfit != null) {
				line = outfitLine;
			} else if (entry.creator != null) {
				line = outfitLineCreator;
			} else if (entry.skin != null) {
				line = "slim".equals(entry.skin.variant()) ? "Slim" : "Classic";
			} else if (it != null) {
				String maker = makerOf(it);
				line = maker != null && !maker.equalsIgnoreCase(it.name()) ? "by " + maker : it.animation() != null ? "Animated" : CosmeticKinds.categoryOf(it.kind()).one;
			} else if (entry.badge != null) {
				line = "Badge";
			} else {
				line = "";
			}
			if (!line.equals(tileLineFor)) {
				tileLineFor = line;
				tileLine.set(line);
				tileName.set(entry.name);
			}
			float in = Ds.S12;
			float ny = y + stageH + Ds.S12 + DsType.lineHeight(DsType.STRONG) / 2;
			float ly = ny + DsType.lineHeight(DsType.STRONG) / 2 + 1 + DsType.lineHeight(DsType.CAPTION) / 2;
			float nw = w - 2 * in;
			if (splitName(c, nw)) {
				// A name too long for one line takes both (never "Eternal Bla…"); its kind line gives way, the tag to the corner.
				DsPaint.text(c, tileName1, x + in, ny, nw, DsTheme.TEXT);
				DsPaint.text(c, tileName2, x + in, ly, nw, DsTheme.TEXT);
				if (tag != null) {
					paintGlassChip(c, x + Ds.S8, y + Ds.S8, tag, tagFace);
				}
			} else {
				DsPaint.text(c, tileName, x + in, ny, nw, DsTheme.TEXT);
				if (tag != null) {
					// What you wear (or try on) says so in the quiet line's place, never over the player's head.
					paintGlassChip(c, x + in, ly - DsChipFace.TAG_HEIGHT / 2, tag, tagFace);
				} else {
					DsPaint.text(c, tileLine, x + in, ly, nw, DsTheme.TEXT_3);
				}
			}
			int ring = picked ? DsTheme.ACCENT : lifted > 0.02F ? DsTheme.LINE_STRONG : DsTheme.LINE;
			c.ring(sx0, sy0, sw, c.px(y + h) - sy0, sr, picked ? Math.max(2, c.px(1)) : DsPaint.hairline(c), ring);
			MenuStyle.pressed(c, x, y, w, h, r, press);
			DsPaint.focusRing(c, x, y, w, h, r, focus);
		}

		private final Label chip = new Label(Type.PILL, "");
		/** A Store card sold only for money: its money takes the Merit price's place. */
		private boolean moneyOnly;

		/** The card's still render (the mannequin wearing a cape), the key it was asked for at this size. */
		private final ShotKey shotKey = new ShotKey();
		private final TextLine cardName = DsType.line(DsType.STRONG, "");
		private final TextLine cardBy = DsType.line(DsType.CAPTION, "");
		private final TextLine cardPrice = DsType.line(DsType.STRONG, "");
		private final TextLine cardMoney = DsType.line(DsType.CAPTION, "");
		private final TextLine cardTry = DsType.line(DsType.CAPTION, "Try on");
		private final TextLine cardOwned = DsType.line(DsType.CAPTION, "Owned");
		private boolean cardTexts;
		/** What the card's texts were made from: the partners list (who made it) and the item (a catalog refresh replaces it). */
		private @Nullable List<Creator> cardTextsCreators;
		private @Nullable Item cardTextsItem;
		/** The hover's Try on button in the price row (layout units), where a press tries the item on your own player. */
		private float tryX;
		private float tryW;
		private float tryY;
		private float tryH;

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			// The hover's Try on: the item page opens on your own player (a click elsewhere opens it on the mannequin).
			storeTryOn = store && entry.item != null && tryW > 0 && hover > 0.5F && mx >= tryX && mx <= tryX + tryW && my >= tryY && my <= tryY + tryH;
			return super.mouseDown(mx, my, button);
		}

		/**
		 * A Store product card (v2): a studio stage on top with one real render (the mannequin wearing the cape from behind,
		 * three-quarter; a pet on the floor; another kind's model), its chips top-left, then the name, who made it and the price
		 * row (the Merit, the price, the money on the right; hovered, a small Try on in its place). Hover lifts the card.
		 */
		private void paintStore(Canvas c) {
			float rad = MenuStyle.radius();
			if (entry.creator != null) {
				float lifted = Math.max(hover, focus);
				if (lifted > 0.02F) {
					DsPaint.elevation(c, x, y, w, h, Ds.rCard(), 1);
				}
				DsPaint.surface(c, x, y, w, h, Ds.rCard(), DsTheme.alpha(DsTheme.SURFACE_1, 0.92F), lifted > 0.02F ? DsTheme.LINE_STRONG : DsTheme.LINE);
				MenuStyle.pressed(c, x, y, w, h, rad, press);
				paintPartnerCard(c, entry.creator);
				MenuStyle.chosen(c, x, y, w, h, rad, hover * 0.7F);
				MenuStyle.focusRing(c, x, y, w, h, rad, focus);
				return;
			}
			Item it = entry.item;
			if (it == null) {
				return;
			}
			if (!cardTexts || cardTextsCreators != creatorList || cardTextsItem != it) {
				cardTexts = true;
				cardTextsCreators = creatorList;
				cardTextsItem = it;
				cardName.set(entry.name);
				String maker = makerOf(it);
				cardBy.set(maker != null && !maker.equalsIgnoreCase(it.name()) ? "by " + maker : it.animation() != null ? "Animated " + CosmeticKinds.categoryOf(it.kind()).one.toLowerCase(Locale.ROOT) : CosmeticKinds.categoryOf(it.kind()).one);
				String money = WardrobeModel.money(it.priceMinor(), it.currency(), locale);
				cardMoney.set(money == null ? "" : money);
				// Merit first; an item sold only for money shows its money there instead (no empty price row).
				moneyOnly = it.price() < 0 && money != null;
				cardPrice.set(it.price() >= 0 ? String.format(Locale.US, "%,d", it.price()) : moneyOnly ? money : "");
			}
			boolean owned = ownsItem(it);
			boolean merit = it.price() >= 0;
			float r = CARD_R;
			float lifted = Math.max(hover, focus);
			if (lifted > 0.02F) {
				DsPaint.elevation(c, x, y, w, h, r, 2);
			}
			DsPaint.surface(c, x, y, w, h, r, DsTheme.SURFACE_1, DsTheme.LINE);
			// The stage: the render area about as tall as the card is wide (shorter in a short window, the words kept whole).
			float stageH = storeStage(w);
			int sx0 = c.px(x);
			int sy0 = c.px(y);
			int sx1 = c.px(x + w);
			int sy1 = c.px(y + stageH);
			int sw = sx1 - sx0;
			int sh = sy1 - sy0;
			int sr = c.px(r);
			int feetY = sy0 + Math.round(sh * 0.93F);
			Studio.stage(c, sx0, sy0, sx1, sy1, sr, true);
			boolean ready = paintProduct(c, it, shotKey, sx0, sy0, sw, sh, feetY, STORE_CARD_YAW, 10, hover > 0.02F || focus > 0.02F);
			tilesDrawn++;
			tilesReady += ready ? 1 : 0;
			// No chips on the card ("Animated" is said once, on the item page). The info: the name, who made it, the price row.
			float in = Ds.S16;
			float textW = w - 2 * in;
			float ny = y + stageH + Ds.S12 + DsType.lineHeight(DsType.STRONG) / 2;
			DsPaint.text(c, cardName, x + in, ny, textW, DsTheme.TEXT);
			float by = ny + DsType.lineHeight(DsType.STRONG) / 2 + 1 + DsType.lineHeight(DsType.CAPTION) / 2;
			DsPaint.text(c, cardBy, x + in, by, textW, DsTheme.TEXT_3);
			float rowY = y + h - Ds.S16 - priceRowH() / 2;
			float px = x + in;
			if (owned) {
				DsPaint.text(c, cardOwned, px, rowY, textW, DsTheme.TEXT_2);
			} else if (merit) {
				float mu = meritUnits(c, Ds.ICON_SM + 3.5F);
				com.flintclient.client.render.MeritIcon.draw(c, c.px(px + mu / 2), c.px(rowY), c.px(mu), 0xFFFFFFFF);
				DsPaint.text(c, cardPrice, px + mu + Ds.S8, rowY, textW - mu - Ds.S8, DsTheme.TEXT);
			} else if (moneyOnly) {
				DsPaint.text(c, cardPrice, px, rowY, textW * 0.6F, DsTheme.TEXT);
			}
			tryW = 0;
			if (!owned && it.slot() != null && lifted > 0.5F) {
				// Hovered: Try on in the money's place (never over the render).
				float bw = DsPaint.width(c, cardTry) + 2 * Ds.S12;
				float bh = priceRowH();
				float bx = x + w - in - bw;
				float bTop = rowY - bh / 2;
				DsPaint.surface(c, bx, bTop, bw, bh, Ds.rControl(), DsTheme.SURFACE_2, DsTheme.LINE_STRONG);
				DsPaint.text(c, cardTry, bx + Ds.S12, rowY, bw, DsTheme.TEXT);
				tryX = bx;
				tryY = bTop;
				tryW = bw;
				tryH = bh;
			} else if (!owned && !moneyOnly && !cardMoney.text().isEmpty()) {
				DsPaint.textRight(c, cardMoney, x + w - in, rowY, textW * 0.4F, DsTheme.TEXT_3);
			}
			c.ring(sx0, sy0, sw, c.px(y + h) - sy0, sr, DsPaint.hairline(c), lifted > 0.02F ? DsTheme.LINE_STRONG : DsTheme.LINE);
			MenuStyle.pressed(c, x, y, w, h, r, press);
			DsPaint.focusRing(c, x, y, w, h, r, focus);
		}

		private final ShotKey[] partnerKeys = {new ShotKey(), new ShotKey(), new ShotKey()};
		private final TextLine partnerName = DsType.line(DsType.TITLE, "");
		private final TextLine partnerName2 = DsType.line(DsType.TITLE, "");
		private final TextLine partnerCount = DsType.line(DsType.BODY, "");
		private @Nullable Creator partnerFor;
		private float partnerSplitW = -1;

		/**
		 * A partner's card (owner: three to a row, bigger, readable on a 4K screen; their logo and banner as on their creator page):
		 * their banner across the top (a plain surface when they have none), their logo overlapping its lower-left edge (a small
		 * initial when they have none), their name beside it once (two lines when it needs them, never cut) and how many items
		 * they have; under them up to three of their items, each worn on a flat stage (one picture, never the flat item), only as
		 * many as they have (no empty cells). The kit's card with one border; the whole card opens their storefront.
		 */
		private void paintPartnerCard(Canvas c, Creator cr) {
			float pad = PARTNER_PAD;
			float as = PARTNER_AVATAR;
			int cardFill = DsTheme.alpha(DsTheme.SURFACE_1, 0.92F);
			// The banner: inset at the top and sides, its corners rounded into the card.
			float banX = x + Ds.S8;
			float banY = y + Ds.S8;
			float banW = w - 2 * Ds.S8;
			float banH = partnerBannerH(w);
			Art banner = storeArt(cr.banner());
			int banX0 = c.px(banX);
			int banY0 = c.px(banY);
			int banPW = c.px(banX + banW) - banX0;
			int banPH = c.px(banY + banH) - banY0;
			int banR = c.px(Ds.rControl());
			if (banner != null) {
				cover(c, banner, banX, banY, banW, banH);
				c.roundCorners(banX0, banY0, banPW, banPH, banR, cardFill);
			} else {
				c.roundRect(banX0, banY0, banPW, banPH, banR, DsTheme.SURFACE_2);
			}
			// The logo: overlapping the banner's lower-left edge, set in a ring of the card's own surface.
			float ring = 2;
			float ax = x + pad;
			float ay = banY + banH - as / 2;
			float ar = Math.min(Ds.rControl() + ring, as / 4);
			c.roundRect(c.px(ax - ring), c.px(ay - ring), c.px(ax + as + ring) - c.px(ax - ring), c.px(ay + as + ring) - c.px(ay - ring),
				c.px(ar), cardFill);
			avatar(c, cr, initial, ax, ay, as);
			c.roundCorners(c.px(ax), c.px(ay), c.px(ax + as) - c.px(ax), c.px(ay + as) - c.px(ay), c.px(Math.min(Ds.rControl(), as / 4)), cardFill);
			float tx = ax + as + Ds.S12;
			float textW = x + w - pad - tx;
			if (cr != partnerFor || textW != partnerSplitW) {
				partnerFor = cr;
				partnerSplitW = textW;
				partnerCount.set(cr.items() == 1 ? "1 item" : String.format(Locale.US, "%,d items", cr.items()));
				splitName(c, cr.name(), textW);
			}
			boolean two = !partnerName2.text().isEmpty();
			float lh = DsType.lineHeight(DsType.TITLE);
			float ch = DsType.lineHeight(DsType.BODY);
			// The name and the count under the banner, beside the logo.
			float ty = banY + banH + Ds.S8 + lh / 2;
			DsPaint.text(c, partnerName, tx, ty, textW, DsTheme.TEXT);
			if (two) {
				ty += lh;
				DsPaint.text(c, partnerName2, tx, ty, textW, DsTheme.TEXT);
			}
			DsPaint.text(c, partnerCount, tx, ty + lh / 2 + Ds.S4 + ch / 2, textW, DsTheme.TEXT_3);
			// Its items, each worn; only as many as it has.
			List<String> ids = cr.preview();
			float top = banY + banH + partnerHeadH() + Ds.S16;
			float gap = Ds.S8;
			float cellW = (w - 2 * pad - (PARTNER_ITEMS - 1) * gap) / PARTNER_ITEMS;
			float cellH = y + h - pad - top;
			if (cellW <= 4 || cellH <= 4) {
				return;
			}
			int drawn = 0;
			for (int i = 0; i < ids.size() && drawn < PARTNER_ITEMS; i++) {
				Item item = listed(shown, ids.get(i));
				if (item == null) {
					continue;
				}
				float cx = x + pad + drawn * (cellW + gap);
				int bx = c.px(cx);
				int by = c.px(top);
				int bw = c.px(cx + cellW) - bx;
				int bh = c.px(top + cellH) - by;
				Studio.stage(c, bx, by, bx + bw, by + bh, c.px(6));
				int feet = by + Math.round(bh * 0.92F);
				if ("cape".equals(item.kind())) {
					Studio.contact(c, bx + bw / 2.0F, feet, bh * 0.22F);
					drawShot(c, item, StudioRender.Shot.WEARING, partnerKeys[drawn], bx, by, bw, bh, HERO_YAW, 9, 0.92F, 0.84F);
				} else {
					paintProduct(c, item, partnerKeys[drawn], bx, by, bw, bh, feet, PET_TILE_YAW, 8, false);
				}
				drawn++;
			}
		}

		/** {@code name} on one line {@code maxW} wide, else on two (broken between words; the second never cut while it fits). */
		private void splitName(Canvas c, String name, float maxW) {
			partnerName.set(name);
			partnerName2.set("");
			if (!DsPaint.overflows(c, partnerName, maxW)) {
				return;
			}
			int best = -1;
			for (int i = name.indexOf(' '); i > 0; i = name.indexOf(' ', i + 1)) {
				partnerName.set(name.substring(0, i));
				if (DsPaint.overflows(c, partnerName, maxW)) {
					break;
				}
				best = i;
			}
			if (best > 0) {
				partnerName.set(name.substring(0, best));
				partnerName2.set(name.substring(best + 1));
			} else {
				partnerName.set(name);
			}
		}

		/** Whether this tile's price ("$5.94 · 1,615 Merits") is too wide for one line {@code textW} wide. */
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
				if ("cape".equals(it.kind())) {
					// v2: its picture decoded early, for its studio render.
					artOf(it);
				}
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
						Palette.withAlpha(DsTheme.TEXT, 0.14F));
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

	/** A creator's card picture: their newest item (one the lists have) on a plain surface, else their initial. */
	private void creatorPicture(Canvas c, Creator cr, Label initial, float ax, float ay, float artW, float artH) {
		float rad = MenuStyle.radius();
		MenuStyle.box(c, ax, ay, artW, artH, rad, DsTheme.SURFACE_2);
		MenuStyle.ring(c, ax, ay, artW, artH, rad, Math.max(1, c.px(d(1))), DsTheme.LINE);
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
			MenuStyle.centered(c, initial, cx, cy, Palette.withAlpha(DsTheme.TEXT, 0.92F), artW / zoom);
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
			glyph(c, icon(Category.OUTFITS), ax + artW / 2, ay + (artH - rowH) / 2, d(24), Palette.withAlpha(DsTheme.TEXT, 0.2F));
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
				glyph(c, icon(k.category()), gx, ay + artH - rowH / 2 - d(2), d(12), Palette.withAlpha(DsTheme.TEXT, 0.5F));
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
			MenuStyle.ring(c, cx - r, cy - r, 2 * r, 2 * r, r, Math.max(1, c.px(d(1))), DsTheme.LINE);
			int hot = hover > 0.01F && screen() != null ? placeAt(screen().mouseX(), screen().mouseY()) : -1;
			for (int i = 0; i < CosmeticKinds.EMOTE_SLOTS; i++) {
				float px = cx(i);
				float py = cy(i);
				boolean picked = wheelPlace == i;
				Item item = ownedItem(now == null ? null : now.get(i));
				MenuStyle.framed(c, px - s / 2, py - s / 2, s, s, MenuStyle.radius(), hot == i ? DsTheme.SURFACE_2 : DsTheme.SURFACE_1,
					hot == i ? DsTheme.LINE_FOCUS : DsTheme.LINE);
				if (picked) {
					MenuStyle.chosen(c, px - s / 2, py - s / 2, s, s, MenuStyle.radius(), 1);
				}
				if (item != null) {
					itemPicture(c, item, keyOf(item), px - s * 0.4F, py - s * 0.4F, s * 0.8F, s * 0.8F, false);
				} else {
					number.set(PLACES[i]);
					MenuStyle.centered(c, number, px, py, Palette.withAlpha(DsTheme.TEXT_3, 0.7F), s);
				}
			}
			String centre = now == null ? "Update Flint to set your wheel here" : wheelSending != null || wheelWant != null ? "Saving…"
				: selected != null && selected.item != null && "emote".equals(selected.item.kind()) && selected.item.owned() ? "Now pick a place"
				: "Pick an emote, then a place";
			hint.set(centre);
			float hw = r * 1.1F;
			hint.paintCentered(c, cx, cy - hint.height(c, hw) / 2, hw, now == null ? DsTheme.WARNING : DsTheme.TEXT_3);
		}
	}

	// ---------- the loadout ----------

	/** "Your loadout": the player in 3D wearing the selection (drag to turn it), what it is, and its buttons. */
	private final class Loadout extends Node {
		private static final float IN = 20;
		private final Lines itemName = new Lines(Type.SECTION_TITLE, "");
		private final Label selectedTitle = new Label(Type.PAGE_TITLE, "");
		private final Label kind = new Label(Type.CAPTION, "");
		private final Lines note = new Lines(Type.ROW_NOTE, "");
		private final DsButton main;
		private final DsButton second;
		private final Choice model;
		private final Stage stage = new Stage();
		private final Turn turnLeft = new Turn(TURN_LEFT, "Turn left", -45);
		private final Turn turnRight = new Turn(TURN_RIGHT, "Turn right", 45);
		/** Back, Front or Side: the player turns to face that way and holds there (dragging still turns it). */
		private final DsSegmented view = new DsSegmented(new String[] {"Back", "Front", "Side"}, 0, i -> stage.face(VIEW_YAW[i]));
		// The height of Back / Front / Side beside it, on the control fill, in the kit's solid set (fit review 12-22: a small dim
		// dashed glyph with no fill read as a stray mark).
		private final DsIconButton resetView = new DsIconButton(DsIcon.REFRESH, "Reset the view", () -> stage.reset()).size(DsButton.Size.SM)
			.kind(DsButton.Kind.SECONDARY);
		/** Cosmetics: the try-on bar (what the preview shows that you don't wear) and its Stop. */
		private final DsButton stopTry = new DsButton("Stop", DsButton.Kind.SECONDARY, WardrobePage.this::stopTryOn).size(DsButton.Size.SM);
		private final TextLine tryingLine = DsType.line(DsType.LABEL, "");
		private @Nullable Item tryingFor;
		private float tryChipX;
		private float tryChipY;
		private float tryChipW;
		private float tryChipH;
		/** Cosmetics: the loadout strip, one slot per kind worn on the player ({@link #LOADOUT_STRIP}). */
		private final StripSlot[] strip = new StripSlot[LOADOUT_STRIP.length];
		/** Whether the outfit bar shows its pictures: every filled slot's whole name fits beside one (else none shows one). */
		private boolean stripThumbs;
		private final Tick tick = new Tick();
		private final SocialParts.Field giftField = new SocialParts.Field("Or type a friend's name", 36, false);
		/** Gift Player: up to six friends to pick (online first), then the name field. */
		private final FriendPick[] picks = new FriendPick[6];
		private final Label pickTitle = new Label(Type.CAPTION, "Pick a friend");
		/** The item page's "More from" its maker: up to three of the maker's other items under the details; a click opens one. */
		private final MoreRow[] more = new MoreRow[3];
		private final TextLine moreTitle = DsType.line(DsType.TITLE, "");
		private final TextLine moreCount = DsType.line(DsType.CAPTION, "");
		private final List<Item> moreItems = new ArrayList<>();
		private @Nullable Item moreFor;
		private @Nullable List<Creator> moreMakers;
		private SocialLink.@Nullable Catalog moreCatalog;
		private float moreY = -1;
		private final Label priceLabel = new Label(Type.SECTION_TITLE, "");
		private final Label lowBalance = new Label(Type.ROW_LABEL, "Not enough Merits");
		private final Lines storeNote = new Lines(Type.ROW_NOTE, "");
		private final Label storeKind = new Label(Type.CAPTION, "");
		private @Nullable String storeNoteFor;
		private float stageH;

		Loadout() {
			add(stage);
			add(turnLeft);
			add(turnRight);
			add(view);
			add(resetView);
			add(stopTry);
			stopTry.name("Stop trying on");
			view.name("View");
			for (int i = 0; i < strip.length; i++) {
				strip[i] = add(new StripSlot(LOADOUT_STRIP[i]));
			}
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
			main = add(new DsButton("Equip", DsButton.Kind.PRIMARY, WardrobePage.this::primary));
			second = add(new DsButton("Remove", DsButton.Kind.SECONDARY, this::secondary));
			model = add(new Choice(List.of("Classic", "Slim"), i -> variant = i == 1 ? "slim" : "classic"));
			model.name("Arm model");
			for (int i = 0; i < more.length; i++) {
				more[i] = add(new MoreRow(i));
				// Shown only on the Store item page (layoutMore).
				more[i].setVisible(false);
			}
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
			if (keepable(e)) {
				stopTryOn();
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
			hideMore(0);
			moreY = -1;
			float bh = main.prefHeight(d(200)); // the kit button, on the type ramp
			Entry sel = selected;
			boolean skin = sel != null && sel.skin != null;
			boolean two = sel != null && (sel.outfit != null || sel.skin != null || buyable(sel) || keepable(sel));
			// v2: the left card is the stage, the outfit bar at its foot; the selection's card (its words and buttons) is in the
			// right column, over the list ({@link WardrobePage#selX} and on).
			// The worn bar under the stage: side by side, or one slot a row where a name wouldn't fit beside its picture
			// (the pictures show at every size; a name is never cut).
			int stripRows = stripRows(w);
			float stripH = stripRows * LOADOUT_STRIP_H + Math.max(0, stripRows - 1) * Ds.S8;
			// Back / Front / Side sits in its own row under the player (kit control height), never over the head.
			float viewRow = Math.max(view.prefHeight(0), resetView.prefWidth());
			stageH = Math.max(d(60), h - stripH - Ds.S12 - viewRow - Ds.S8);
			stage.setBounds(x, y, w, stageH);
			layoutStrip(x, y + stageH + Ds.S8 + viewRow + Ds.S12, w, LOADOUT_STRIP_H, stripRows > 1);
			turnLeft.setVisible(false);
			turnRight.setVisible(false);
			layoutView(x + w / 2, y + stageH + Ds.S8 + viewRow, true);
			layoutTryOn(x + Ds.S4, y + Ds.S4);
			boolean card = selH > 0;
			float textX = selX + selStageW() + Ds.S24;
			float right = selX + selW - Ds.S16;
			float by = selCompact ? selY + (selH - bh) / 2 : selY + selH - Ds.S16 - bh;
			model.setVisible(card && skin);
			second.setVisible(card && two);
			float mw = Math.min(main.prefWidth(), Math.max(d(60), (right - textX) * 0.45F));
			main.setBounds(textX, by, Math.max(d(70), mw), bh);
			float bx = textX + main.width() + Ds.S12;
			if (two) {
				float sw = Math.min(second.prefWidth(), Math.max(d(60), right - bx));
				second.setBounds(bx, by, sw, bh);
				bx += sw + Ds.S12;
			}
			if (skin) {
				model.setBounds(bx, by, Math.max(d(60), Math.min(model.prefWidth(), right - bx)), bh);
				bx += model.width() + Ds.S12;
			}
			selTextRight = right;
			if (card && selCompact && main.visible()) {
				// The compact row: the buttons on the right, the words between the picture and them.
				float shift = Math.max(0, right - (bx - Ds.S12));
				main.setBounds(main.x() + shift, by, main.width(), bh);
				if (two) {
					second.setBounds(second.x() + shift, by, second.width(), bh);
				}
				if (skin) {
					model.setBounds(model.x() + shift, by, model.width(), bh);
				}
				selTextRight = main.x() - Ds.S16;
			}
		}

		/** The Store's item page (v2): the viewer on the left (the studio, the mannequin wearing it); on the right its words, the price card with the buttons, then the details. */
		private void layoutItemPage() {
			Frame f = frame;
			float bh = main.prefHeight(d(200)); // the kit button, on the type ramp
			float gap = Ds.S12;
			float stageW = w * 0.57F;
			stageH = h;
			stage.setBounds(x, y, stageW, h);
			turnLeft.setVisible(false);
			turnRight.setVisible(false);
			layoutView(x + stageW / 2 - Ds.S24, y + h - Ds.S16, true);
			hideStrip();
			stopTry.setVisible(false);
			sideX = x + stageW + Ds.S32;
			sideW = Math.max(d(60), x + w - sideX);
			model.setVisible(false);
			// The words over the price card: the maker's row, the title, its line, then the note's lines only when it has words
			// (no band kept for an empty note).
			Entry pe = itemPage;
			if (pe != null && pe.item != null) {
				syncNote(pe.item, ownsItem(pe.item));
			}
			noteLinesLaid = noteLines(measure());
			float top = y + makerRow() + Ds.S12 + DsType.lineHeight(DsType.DISPLAY) + Ds.S4 + DsType.lineHeight(DsType.BODY) + Ds.S12
				+ (noteLinesLaid > 0 ? noteLinesLaid * Lines.pitch(measure()) + Ds.S8 : 0);
			priceCardY = top;
			float inner = Ds.S16;
			float meterBlock = DsType.lineHeight(DsType.CAPTION); // "You have N · N more needed" (text only, no bar)
			priceCardH = inner + priceRow() + Ds.S12 + meterBlock + Ds.S16 + bh + inner;
			float by = priceCardY + priceCardH - inner - bh;
			boolean two = buy != 2;
			second.setVisible(two);
			float giftW = two ? Math.max(d(56), second.prefWidth()) : 0;
			float mainW = sideW - 2 * inner - (two ? giftW + gap : 0);
			main.setBounds(sideX + inner, by, mainW, bh);
			if (two) {
				second.setBounds(sideX + inner + mainW + gap, by, giftW, bh);
			}
			float below = priceCardY + priceCardH + Ds.S12;
			tick.setVisible(buy == 1);
			tick.setBounds(sideX, below, sideW, bh);
			giftField.setVisible(buy == 5);
			float fh = Math.max(bh, f.u(CONTROLS_H));
			giftField.setBounds(sideX, below, sideW, fh);
			detailsY = buy == 1 ? below + bh + gap : buy == 5 ? below + fh + gap : below;
			// The friends to pick, in a column under the name field (as many as fit).
			List<SocialLink.Friend> friends = buy == 5 ? friendsNow() : List.of();
			float rowH = Math.max(d(24), f.u(40));
			float ptop = below + fh + gap + DsType.lineHeight(DsType.CAPTION) + Ds.S8;
			int room = (int) Math.max(0, (y + h - ptop + Ds.S4) / (rowH + Ds.S4));
			int shown = Math.min(friends.size(), Math.min(room, picks.length));
			for (int i = 0; i < shown; i++) {
				picks[i].friend = friends.get(i);
				picks[i].setVisible(true);
				picks[i].setBounds(sideX, ptop + i * (rowH + Ds.S4), sideW, rowH);
			}
			hidePicks(shown);
			pickTop = friends.isEmpty() || room == 0 ? -1 : ptop;
			layoutMore();
		}

		/**
		 * "More from" the item's maker under the details (12-item-v2): its title and how many, then one row per item, as many as
		 * fit; none on the confirm and gift steps, nor for an item no partner made. Worked out again only when the item, the
		 * partners or the catalog change.
		 */
		private void layoutMore() {
			Entry e = itemPage;
			Item item = e == null ? null : e.item;
			moreY = -1;
			if (item == null || !(buy == 0 || buy == 3 || buy == 4)) {
				hideMore(0);
				return;
			}
			List<Creator> makersNow = creatorList;
			SocialLink.Catalog catNow = catalog;
			if (item != moreFor || makersNow != moreMakers || catNow != moreCatalog) {
				moreFor = item;
				moreMakers = makersNow;
				moreCatalog = catNow;
				moreItems.clear();
				String maker = makerOf(item);
				if (maker != null) {
					for (Item i : storeItems()) {
						if (!i.id().equals(item.id()) && maker.equals(makerOf(i))) {
							moreItems.add(i);
						}
					}
					moreTitle.set("More from " + maker);
					moreCount.set(moreItems.size() == 1 ? "1 more item" : moreItems.size() + " more items");
				}
			}
			// Only the detail rows that draw (the spec line says the rest): the day it came to the Store.
			int rows = item.addedAt() > 0 ? 1 : 0;
			float top = detailsY + (rows > 0 ? rows * detailRow() + Ds.S8 + Ds.S16 : 0);
			float rowsTop = top + DsType.lineHeight(DsType.TITLE) + Ds.S8;
			int room = (int) Math.max(0, (y + h - rowsTop + Ds.S8) / (moreRowH() + Ds.S8));
			int shown = Math.min(moreItems.size(), Math.min(room, more.length));
			for (int i = 0; i < shown; i++) {
				more[i].item = moreItems.get(i);
				more[i].setVisible(true);
				more[i].setBounds(sideX, rowsTop + i * (moreRowH() + Ds.S8), sideW, moreRowH());
			}
			hideMore(shown);
			moreY = shown > 0 ? top : -1;
		}

		/** Hides the maker's rows from {@code from} on: no Tab stop, no click, no bounds or item left behind. */
		private void hideMore(int from) {
			for (int i = from; i < more.length; i++) {
				more[i].setVisible(false);
				more[i].item = null;
				more[i].setBounds(0, 0, 0, 0);
			}
		}

		/** One of the maker's other items: its picture on a small stage (a cape alone as a slab), its name and kind, its price. */
		private final class MoreRow extends Pressable {
			@Nullable Item item;
			private final ShotKey moreKey = new ShotKey();
			private final TextLine name = DsType.line(DsType.STRONG, "");
			private final TextLine line = DsType.line(DsType.CAPTION, "");
			private final TextLine price = DsType.line(DsType.STRONG, "");
			private @Nullable Item textFor;
			private boolean ownedFor;
			private boolean meritFor;

			MoreRow(int index) {
				super(null);
				setAction(() -> {
					Item it = item;
					if (it != null) {
						openItem(Entry.of(it, locale));
					}
				});
				name("More from the maker " + (index + 1));
			}

			@Override
			public String narration() {
				Item it = item;
				return it == null ? "Item" : it.name() + ", " + price.text();
			}

			@Override
			protected void paint(Canvas c) {
				Item it = item;
				if (it == null) {
					return;
				}
				boolean owned = ownsItem(it);
				if (it != textFor || owned != ownedFor) {
					textFor = it;
					ownedFor = owned;
					name.set(it.name());
					name(it.name());
					String kindWord = (it.animation() != null ? "Animated " : "") + CosmeticKinds.categoryOf(it.kind()).one.toLowerCase(Locale.ROOT);
					line.set(Character.toUpperCase(kindWord.charAt(0)) + kindWord.substring(1));
					String money = WardrobeModel.money(it.priceMinor(), it.currency(), locale);
					meritFor = !owned && it.price() >= 0;
					price.set(owned ? "Owned" : it.price() >= 0 ? fmt(it.price()) : money != null ? money : "");
				}
				float r = Ds.rCard();
				float lifted = Math.max(hover, focus);
				if (lifted > 0.02F) {
					DsPaint.elevation(c, x, y, w, h, r, 1);
				}
				DsPaint.surface(c, x, y, w, h, r, DsTheme.alpha(DsTheme.SURFACE_1, 0.92F), lifted > 0.02F ? DsTheme.LINE_STRONG : DsTheme.LINE);
				// The picture: a square stage at the left, its right edge straight.
				int x0 = c.px(x);
				int y0 = c.px(y);
				int x1 = c.px(x + h);
				int y1 = c.px(y + h);
				int sr = c.px(r);
				int feet = y0 + Math.round((y1 - y0) * 0.9F);
				c.pushClip(x0, y0, x1, y1);
				try {
					Studio.stage(c, x0, y0, x1 + sr, y1, sr);
					if ("cape".equals(it.kind())) {
						Studio.contact(c, (x0 + x1) / 2.0F, feet, (x1 - x0) * 0.4F);
						drawShot(c, it, StudioRender.Shot.WEARING, moreKey, x0, y0, x1 - x0, y1 - y0, HERO_YAW, 9, 0.92F, 0.84F);
					} else {
						paintProduct(c, it, moreKey, x0, y0, x1 - x0, y1 - y0, feet, PET_TILE_YAW, 8, lifted > 0.02F);
					}
				} finally {
					c.popClip();
				}
				// The price on the right, then the name and kind in what is left.
				float in = Ds.S16;
				float cy = y + h / 2;
				float pw = DsPaint.width(c, price);
				float rx = x + w - in;
				int ink = owned ? DsTheme.TEXT_2 : DsTheme.TEXT;
				DsPaint.textRight(c, price, rx, cy, pw + 1, ink);
				float left = rx - pw;
				if (meritFor) {
					float mu = meritUnits(c, Ds.ICON_SM + 3.5F);
					left -= Ds.S8 + mu;
					com.flintclient.client.render.MeritIcon.draw(c, c.px(left + mu / 2), c.px(cy), c.px(mu), 0xFFFFFFFF);
				}
				float tx = x + h + Ds.S16;
				float tw = Math.max(d(8), left - Ds.S16 - tx);
				float half = (DsType.lineHeight(DsType.STRONG) + 1 + DsType.lineHeight(DsType.CAPTION)) / 2;
				DsPaint.text(c, name, tx, cy - half + DsType.lineHeight(DsType.STRONG) / 2, tw, DsTheme.TEXT);
				DsPaint.text(c, line, tx, cy + half - DsType.lineHeight(DsType.CAPTION) / 2, tw, DsTheme.TEXT_2);
				MenuStyle.pressed(c, x, y, w, h, r, press);
				DsPaint.focusRing(c, x, y, w, h, r, focus);
			}
		}

		/** The item page's price card and the details' top (layout units), as {@link #layoutItemPage} left them. */
		private float priceCardY;
		private float priceCardH;
		private float detailsY;
		private final TextLine sideMaker = DsType.line(DsType.LABEL, "");
		private final TextLine sidePartner = DsType.line(DsType.CAPTION, "Partner");
		private final TextLine sideTitle = DsType.line(DsType.DISPLAY, "");
		private final TextLine sideLine = DsType.line(DsType.BODY, "");
		private final Lines sideNote = new Lines(Type.ROW_NOTE, "");
		private final TextLine sidePrice = DsType.line(DsType.DISPLAY, "");
		private final TextLine sideMoney = DsType.line(DsType.BODY, "");
		private final TextLine sideHave = DsType.line(DsType.CAPTION, "");
		private final TextLine sideNeed = DsType.line(DsType.CAPTION, "");
		private final TextLine[] detailKeys = {DsType.line(DsType.BODY, "Type"), DsType.line(DsType.BODY, "Animation"),
			DsType.line(DsType.BODY, "In the Store since")};
		private final TextLine[] detailValues = {DsType.line(DsType.BODY, ""), DsType.line(DsType.BODY, ""), DsType.line(DsType.BODY, "")};
		private @Nullable Item sideFor;
		private long sideMerits = Long.MIN_VALUE;
		private boolean sideOwned;

		/**
		 * The item page's right column (v2): who made it, its name, what it is and what to do; the price card (the Merit at 46 px and
		 * the price, the money beside it, how much Merit you have against it on a gold meter, the buttons); then its details. The
		 * confirm step's tick and the gift step's friends sit under the card.
		 */
		private void paintItemSide(Canvas c) {
			Entry e = itemPage;
			Item item = e == null ? null : e.item;
			if (item == null) {
				return;
			}
			boolean owned = ownsItem(item);
			syncNote(item, owned);
			// The layout reserved the note's lines it had then: a note that grew or went (a buy step, owned now) lays out again.
			if (noteLines(c) != noteLinesLaid) {
				WardrobePage.this.invalidate();
			}
			if (item != sideFor || merits != sideMerits || owned != sideOwned) {
				sideFor = item;
				sideMerits = merits;
				sideOwned = owned;
				String maker = makerOf(item);
				String kindWord = (item.animation() != null ? "Animated " : "") + CosmeticKinds.categoryOf(item.kind()).one.toLowerCase(Locale.ROOT);
				sideMaker.set(maker != null ? maker : "Flint Store");
				sideTitle.set(item.name());
				sideLine.set(Character.toUpperCase(kindWord.charAt(0)) + kindWord.substring(1));
				sidePrice.set(owned ? "Owned" : item.price() >= 0 ? fmt(item.price()) : e.locked != null ? e.locked : "");
				String money = WardrobeModel.money(item.priceMinor(), item.currency(), locale);
				sideMoney.set(owned || money == null ? "" : item.price() >= 0 ? "or " + money : money);
				sideHave.set(merits >= 0 ? "You have " + WardrobeModel.merits(merits) : "");
				sideNeed.set(merits < 0 || item.price() < 0 ? "" : merits >= item.price() ? "Enough to buy it now" : fmt(item.price() - merits) + (item.price() - merits == 1 ? " more Merit needed" : " more Merits needed"));
				// One spec line (audit F26): the subtitle already says what it is and that it moves.
				detailValues[0].set("");
				detailValues[1].set("");
				long added = item.addedAt() <= 0 ? 0 : item.addedAt() < 100_000_000_000L ? item.addedAt() * 1000 : item.addedAt();
				detailValues[2].set(added <= 0 ? "" : java.time.Instant.ofEpochMilli(added).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
					.format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)));
			}
			// Who made it, the name, what it is, the words.
			float ty = y + makerRow() / 2;
			float mw = DsPaint.width(c, sideMaker);
			DsPaint.text(c, sideMaker, sideX, ty, sideW * 0.6F, DsTheme.TEXT);
			if (makerOf(item) != null) {
				float px = sideX + Math.min(mw, sideW * 0.6F) + Ds.S12;
				// "Partner": the kit's neutral tag (one chip style on the page).
				paintGlassChip(c, px, ty - DsChipFace.TAG_HEIGHT / 2, sidePartner, DsChipFace.NEUTRAL);
			}
			ty += makerRow() / 2 + Ds.S12 + DsType.lineHeight(DsType.DISPLAY) / 2;
			DsPaint.text(c, sideTitle, sideX, ty, sideW, DsTheme.TEXT);
			ty += DsType.lineHeight(DsType.DISPLAY) / 2 + Ds.S4 + DsType.lineHeight(DsType.BODY) / 2;
			DsPaint.text(c, sideLine, sideX, ty, sideW, DsTheme.TEXT_2);
			ty += DsType.lineHeight(DsType.BODY) / 2 + Ds.S12;
			float pitch = Lines.pitch(c);
			List<TextLine> lines = sideNote.lines(c, sideW);
			int fit = (int) Math.max(0, Math.min(lines.size(), (priceCardY - Ds.S8 - ty) / pitch));
			for (int i = 0; i < fit; i++) {
				TextLine line = lines.get(i);
				c.text(line, c.px(sideX), c.baselineFor(line, c.px(ty + pitch * i + pitch / 2)), buy == 4 ? DsTheme.DANGER : DsTheme.TEXT_2);
			}
			// The price card.
			float r = Ds.rCard();
			DsPaint.surface(c, sideX, priceCardY, sideW, priceCardH, r, DsTheme.alpha(DsTheme.SURFACE_1, 0.92F), DsTheme.LINE);
			float in = Ds.S16;
			float py = priceCardY + in + priceRow() / 2;
			float px = sideX + in;
			if (!owned && item.price() >= 0) {
				float mu = meritUnits(c, 23);
				com.flintclient.client.render.MeritIcon.draw(c, c.px(px + mu / 2), c.px(py), c.px(mu), 0xFFFFFFFF);
				px += mu + Ds.S12;
			}
			DsPaint.text(c, sidePrice, px, py, sideW - 2 * in, owned ? DsTheme.TEXT_2 : DsTheme.TEXT);
			if (!sideMoney.text().isEmpty()) {
				DsPaint.textRight(c, sideMoney, sideX + sideW - in, py, sideW * 0.4F, DsTheme.TEXT_2);
			}
			float my = py + priceRow() / 2 + Ds.S12 + DsType.lineHeight(DsType.CAPTION) / 2;
			if (!owned && item.price() >= 0 && merits >= 0) {
				// What you have and what's still needed: one muted line of text (no progress bar).
				DsPaint.text(c, sideHave, sideX + in, my, sideW * 0.5F, DsTheme.TEXT_2);
				DsPaint.textRight(c, sideNeed, sideX + sideW - in, my, sideW * 0.45F, DsTheme.TEXT_2);
			}
			if (buy == 5 && pickTop >= 0) {
				MenuStyle.fitted(c, pickTitle, sideX, pickTop - pitch / 2 - Ds.S4, Palette.withAlpha(DsTheme.TEXT_3, 0.95F), sideW);
			}
			// The details.
			if (buy == 0 || buy == 3 || buy == 4) {
				float rowH = detailRow();
				float dy = detailsY;
				int rows = 0;
				for (int i = 0; i < detailKeys.length; i++) {
					rows += detailValues[i].text().isEmpty() ? 0 : 1;
				}
				if (rows > 0 && dy + rows * rowH + Ds.S8 <= y + h) {
					DsPaint.surface(c, sideX, dy, sideW, rows * rowH + Ds.S8, r, DsTheme.alpha(DsTheme.SURFACE_1, 0.92F), DsTheme.LINE);
					float ry = dy + Ds.S4;
					int drawn = 0;
					for (int i = 0; i < detailKeys.length; i++) {
						if (detailValues[i].text().isEmpty()) {
							continue;
						}
						if (drawn > 0) {
							DsPaint.divider(c, sideX + in, ry, sideW - 2 * in, DsTheme.LINE);
						}
						DsPaint.text(c, detailKeys[i], sideX + in, ry + rowH / 2, sideW * 0.5F, DsTheme.TEXT_2);
						DsPaint.textRight(c, detailValues[i], sideX + sideW - in, ry + rowH / 2, sideW * 0.45F, DsTheme.TEXT);
						ry += rowH;
						drawn++;
					}
				}
			}
			// More from the maker: the title and how many (the rows draw themselves).
			if (moreY >= 0) {
				float my2 = moreY + DsType.lineHeight(DsType.TITLE) / 2;
				float cw = DsPaint.width(c, moreCount);
				DsPaint.text(c, moreTitle, sideX, my2, Math.max(d(8), sideW - cw - Ds.S16), DsTheme.TEXT);
				DsPaint.textRight(c, moreCount, sideX + sideW, my2, cw + 1, DsTheme.TEXT_2);
			}
		}

		/** The words under the item's name for this step ({@code buy}) and owned state: empty in the default state (audit F25). */
		private String itemNote(Item item, boolean owned) {
			return switch (buy) {
				case 1 -> "Price " + WardrobeModel.merits(item.price()) + ". Your balance after: " + (merits >= 0 ? WardrobeModel.merits(merits - item.price()) : "–") + ".";
				case 2 -> "Buying " + item.name() + "…";
				case 3 -> "Added to your cosmetics.";
				case 4 -> buyProblem != null ? buyProblem : "The Flint Store couldn't finish that. Try again.";
				case 5 -> "Pick a friend, or type one's name: the gift page opens in your browser to pay.";
				default -> owned ? "You own this. Equip it from here or from Cosmetics."
					: item.price() < 0 ? "Sold for money on the Flint Store website."
					: ""; // no explainer (audit F25): the price card says it all
			};
		}

		/** Sets the note's words when they change (no new text a frame). */
		private void syncNote(Item item, boolean owned) {
			String note = itemNote(item, owned);
			if (!note.equals(storeNoteFor)) {
				storeNoteFor = note;
				sideNote.set(note);
			}
		}

		/** How many of the note's lines the item page shows (at most two; none when it has no words). */
		private int noteLines(Canvas c) {
			return storeNoteFor == null || storeNoteFor.isEmpty() ? 0 : Math.min(2, sideNote.lines(c, sideW).size());
		}

		/** The note lines the last layout made room for. */
		private int noteLinesLaid = -1;

		/** The item page's rows (layout units), each at least as tall as its type on the kit's ramp, so nothing clips when it grows. */
		private float makerRow() {
			return Math.max(14, Math.max(DsType.lineHeight(DsType.LABEL), DsChipFace.TAG_HEIGHT));
		}

		private float priceRow() {
			return Math.max(23, DsType.lineHeight(DsType.DISPLAY));
		}

		private float detailRow() {
			return Math.max(22, DsType.lineHeight(DsType.BODY) + Ds.S8);
		}

		private float moreRowH() {
			if (WardrobePage.this.measure().px(WardrobePage.this.height()) < SHORT_PAGE_PX) {
				// A short window (1280 x 720, 854 x 480): compact rows, so "More from" shows there too.
				return Math.max(40, DsType.lineHeight(DsType.STRONG) + Ds.S4 + DsType.lineHeight(DsType.CAPTION) + 2 * Ds.S8);
			}
			return Math.max(52, DsType.lineHeight(DsType.STRONG) + Ds.S4 + DsType.lineHeight(DsType.CAPTION) + 2 * Ds.S12);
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
				SocialParts.dot(c, x + d(14), y + h / 2, d(6), fr.online() ? DsTheme.SUCCESS : Palette.withAlpha(DsTheme.TEXT_3, 0.7F));
				MenuStyle.fitted(c, name, x + d(26), y + h / 2, Palette.lerp(DsTheme.TEXT_2, DsTheme.TEXT, hover), w - d(36));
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
					main.setLabel("Confirm");
					main.setKind(DsButton.Kind.PRIMARY);
					second.setLabel("Cancel");
					if (!ticked) {
						disabled = "Tick “I confirm this purchase” first";
					}
				}
				case 2 -> {
					main.setLabel("Buying…");
					main.setKind(DsButton.Kind.PRIMARY);
					disabled = "Buying…";
				}
				case 3 -> {
					main.setLabel(own.slot() != null && !"emote".equals(own.kind()) ? "Equip now" : "Done");
					main.setKind(DsButton.Kind.PRIMARY);
					second.setLabel("Done");
				}
				case 4 -> {
					main.setLabel("Try again");
					main.setKind(DsButton.Kind.PRIMARY);
					second.setLabel("Cancel");
				}
				case 5 -> {
					main.setLabel("Open gift page");
					main.setKind(DsButton.Kind.PRIMARY);
					second.setLabel("Cancel");
				}
				default -> {
					if (owned) {
						boolean on = own.slot() != null && worn(own);
						main.setLabel(own.slot() == null ? "Owned" : on ? "Unequip" : "Equip");
						main.setKind(on ? DsButton.Kind.SECONDARY : DsButton.Kind.PRIMARY);
						if (own.slot() == null) {
							disabled = "You own this";
						}
					} else if (item.price() < 0) {
						main.setLabel("Buy on the website");
						main.setKind(DsButton.Kind.PRIMARY);
					} else {
						// Enough Merit: buy it here. Short of it: buy it for money on its Store page (v2), else wait for Merit.
						String money = low ? WardrobeModel.money(item.priceMinor(), item.currency(), locale) : null;
						main.setLabel(low ? (money != null ? "Buy for " + money : "Not enough Merits") : "Buy for " + WardrobeModel.merits(item.price()));
						main.setKind(DsButton.Kind.PRIMARY);
						if (low && money == null) {
							disabled = "Not enough Merits";
						}
					}
					second.setLabel("Gift");
					second.setKind(DsButton.Kind.SECONDARY);
				}
			}
			main.setVisible(true);
			if (disabled != null) {
				main.setDisabled(disabled);
			} else if (!main.enabled()) {
				main.setEnabled(true);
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
				MenuStyle.box(c, bx, by, s, s, rad, ticked ? DsTheme.ACCENT : Palette.lerp(DsTheme.WELL, DsTheme.SURFACE_2, hover));
				MenuStyle.ring(c, bx, by, s, s, rad, Math.max(1, c.px(d(1))), ticked ? DsTheme.ACCENT : Palette.withAlpha(DsTheme.TEXT, 0.4F + 0.3F * hover));
				if (ticked) {
					glyph(c, CHECK, bx + s / 2, by + s / 2, s * 0.62F, DsTheme.ACCENT_INK);
				}
				MenuStyle.fitted(c, words, bx + s + d(10), y + h / 2, DsTheme.TEXT, w - s - d(18));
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
					main.setLabel(button != null ? button : "");
					main.setKind(DsButton.Kind.PRIMARY);
				} else if (!item.owned()) {
					// the reference design's Buy Now and Gift Player: both in the Flint Store, the price on the button.
					String price = e.locked != null && !"In the Store".equals(e.locked) ? e.locked : null;
					main.setLabel(price != null ? "Buy · " + price : "Buy in the Flint Store");
					main.setKind(DsButton.Kind.PRIMARY);
					second.setLabel("Gift to a friend");
					second.setKind(DsButton.Kind.SECONDARY);
				} else if ("emote".equals(item.kind())) {
					List<String> now = wheelNow();
					boolean on = now != null && now.contains(item.id());
					main.setLabel(on ? "Take off the wheel" : wheelPlace >= 0 ? "Put in place " + (wheelPlace + 1) : "Put on the wheel");
					main.setKind(on ? DsButton.Kind.SECONDARY : DsButton.Kind.PRIMARY);
					if (now == null) {
						disabled = "Update Flint to set your emote wheel from the game";
					}
				} else if (item.slot() == null) {
					mainShown = false;
				} else {
					boolean on = worn(item);
					main.setLabel(on ? "Unequip" : "Equip");
					main.setKind(on ? DsButton.Kind.SECONDARY : DsButton.Kind.PRIMARY);
					if (!on) {
						// Trying on one of yours: Keep goes back to what you wear in its slot.
						second.setLabel(keepText(item));
						second.setKind(DsButton.Kind.SECONDARY);
					}
				}
				if (shown != null && shown.stale() && item.owned()) {
					disabled = "You're offline: what you wear can't change right now";
				}
			} else if (e.outfit != null) {
				main.setLabel("Wear");
				main.setKind(DsButton.Kind.PRIMARY);
				second.setLabel("Delete");
				second.setKind(DsButton.Kind.SECONDARY);
			} else if (e.badge != null) {
				boolean on = e.badge == FlintPlayers.worn();
				main.setLabel(on ? "Equipped" : "Equip");
				main.setKind(on ? DsButton.Kind.SECONDARY : DsButton.Kind.PRIMARY);
				if (on) {
					disabled = "You're wearing this mark";
				}
			} else if (e.skin != null) {
				main.setLabel(applying ? "Applying…" : "Apply");
				main.setKind(DsButton.Kind.PRIMARY);
				second.setLabel("Remove");
				second.setKind(DsButton.Kind.SECONDARY);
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
			syncView();
			if (store) {
				paintItemSide(c);
				return;
			}
			Entry e = selected;
			int state = (e != null && e.item != null && worn(e.item) ? 1 : 0) | (CosmeticPreview.renderer() != null ? 2 : 0)
				| (FlintPlayers.fromLauncher() ? 4 : 0) | FlintPlayers.worn().ordinal() << 3 | FlintPlayers.owned().size() << 9 | (ownedView ? 1 << 16 : 0)
				| (gridCards() == 0 ? 1 << 17 : 0);
			if (e != textFor || category != textCategory || state != textState) {
				// The words are made again only when what they say changed (never every frame).
				textFor = e;
				textCategory = category;
				textState = state;
				texts(e);
			}
			paintSelectedCard(c, e);
		}

		private final ShotKey selKey = new ShotKey();
		private final TextLine selTitle = DsType.line(DsType.HEADLINE, "");
		private final TextLine selSub = DsType.line(DsType.CAPTION, "");
		private final TextLine selBody = DsType.line(DsType.BODY, "");
		private final TextLine selAnimated = DsType.line(DsType.CAPTION, "Animated");
		private final TextLine selOwned = DsType.line(DsType.CAPTION, "Owned");
		private final TextLine selWorn = DsType.line(DsType.CAPTION, "Equipped");

		/**
		 * Cosmetics (v2): the selection's card at the top of the right column: a small stage on its left (the cape alone as a
		 * slab, a pet on its floor, another kind's model, a skin, an outfit or a badge), then its chips, its name and what it is,
		 * and its buttons (laid out by {@link #layout}); with nothing selected, what to do.
		 */
		private void paintSelectedCard(Canvas c, @Nullable Entry e) {
			if (selH <= 0) {
				return;
			}
			float r = Ds.rCard();
			DsPaint.elevation(c, selX, selY, selW, selH, r, 1);
			DsPaint.surface(c, selX, selY, selW, selH, r, DsTheme.alpha(DsTheme.SURFACE_1, 0.92F), DsTheme.LINE);
			Item it = e == null ? null : e.item;
			if (e == null) {
				// Nothing selected: what is worn on the back, else the stage alone.
				it = previewOutfit().get("cape");
			}
			int x0 = c.px(selX);
			int y0 = c.px(selY);
			int x1 = c.px(selX + selStageW());
			int y1 = c.px(selY + selH);
			int sr = c.px(r);
			int feet = y0 + Math.round((y1 - y0) * 0.9F);
			c.pushClip(x0, y0, x1, y1);
			try {
				if (x1 > x0) {
					Studio.stage(c, x0, y0, x1 + sr, y1, sr);
				}
				if (x1 <= x0) {
					// No stage (selStageW): nothing selected and nothing worn on the back.
				} else if (it != null && "cape".equals(it.kind())) {
					Studio.contact(c, (x0 + x1) / 2.0F, feet, (x1 - x0) * 0.4F);
					drawShot(c, it, StudioRender.Shot.WEARING, selKey, x0, y0, x1 - x0, y1 - y0, HERO_YAW, 9, 0.92F, 0.84F);
				} else if (it != null) {
					paintProduct(c, it, selKey, x0, y0, x1 - x0, y1 - y0, feet, PET_TILE_YAW, 8, true);
				} else if (e != null && e.skin != null) {
					Texture t = skinTexture(e.skin);
					if (t != null) {
						skinFront(c, t, "slim".equals(e.skin.variant()), selX, selY + Ds.S8, selStageW(), selH - Ds.S16);
					}
				} else if (e != null && e.outfit != null) {
					outfitPicture(c, e.outfit, selX + Ds.S8, selY + Ds.S8, selStageW() - Ds.S16, selH - Ds.S16);
				} else if (e != null && e.badge != null) {
					BadgeArt.mark(c, e.badge, selX + (selStageW() - Math.min(30, selH - Ds.S16)) / 2, selY + (selH - Math.min(30, selH - Ds.S16)) / 2, Math.min(30, selH - Ds.S16));
				}
			} finally {
				c.popClip();
			}
			// The words.
			float tx = selX + selStageW() + Ds.S24;
			float tw = selX + selW - Ds.S16 - tx;
			if (selCompact) {
				// One row: the name, then what it is (or, with nothing selected, what to do), centred top to bottom.
				boolean what = main.visible();
				float l1 = DsType.lineHeight(DsType.HEADLINE);
				float l2 = DsType.lineHeight(what ? DsType.CAPTION : DsType.BODY);
				float top = selY + (selH - l1 - Ds.S4 - l2) / 2;
				float cw = Math.max(0, selTextRight - tx);
				DsPaint.text(c, selTitle, tx, top + l1 / 2, cw, DsTheme.TEXT);
				DsPaint.text(c, what ? selSub : selBody, tx, top + l1 + Ds.S4 + l2 / 2, cw, what ? DsTheme.TEXT_3 : DsTheme.TEXT_2);
				return;
			}
			float ty = selY + Ds.S16;
			if (e != null && e.item != null) {
				float cx = tx;
				if (e.item.animation() != null) {
					cx += paintGlassChip(c, cx, ty, selAnimated, DsChipFace.NEUTRAL) + Ds.S8;
				}
				if (worn(e.item)) {
					paintGlassChip(c, cx, ty, selWorn, DsChipFace.ACCENT);
				} else if (e.item.owned()) {
					paintGlassChip(c, cx, ty, selOwned, DsChipFace.NEUTRAL);
				}
				ty += DsChipFace.TAG_HEIGHT + Ds.S8;
			}
			ty += DsType.lineHeight(DsType.HEADLINE) / 2;
			DsPaint.text(c, selTitle, tx, ty, tw, DsTheme.TEXT);
			ty += DsType.lineHeight(DsType.HEADLINE) / 2 + Ds.S4 + DsType.lineHeight(DsType.CAPTION) / 2;
			DsPaint.text(c, selSub, tx, ty, tw, DsTheme.TEXT_3);
			if (!main.visible()) {
				ty += DsType.lineHeight(DsType.CAPTION) / 2 + Ds.S8 + DsType.lineHeight(DsType.BODY) / 2;
				DsPaint.text(c, selBody, tx, ty, tw, DsTheme.TEXT_2);
			}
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
				sub = category.title;
				body = switch (category) {
					case SKINS -> "Select a skin to try it on, choose Classic or Slim, then Apply.";
					case BADGES -> FlintPlayers.owned().size() > 1 ? "Pick the mark to show before your name on nametags, then Equip."
						: "Your Flint mark shows before your name on nametags.";
					case OUTFITS -> "Select an outfit to try it on.";
					case EMOTES -> "Pick an emote, then a place on the wheel. Play them in game from the wheel.";
					// None owned in this kind yet (fit review 12-22: it still said "Click one to try it on" over an empty list).
					default -> ownedView && gridCards() == 0 ? "You don't have any " + category.title.toLowerCase(Locale.ROOT)
						+ " yet. Get them in the Flint Store."
						: ownedView ? "Click one to try it on. Click it again to wear it."
						: "Select one to try it on. Yours are under Owned cosmetics.";
				};
			} else if (e.item != null) {
				Item item = e.item;
				heading = item.name();
				WardrobeModel.Unlock unlock = WardrobeModel.unlock(item);
				sub = CosmeticKinds.categoryOf(item.kind()).one
					+ (item.owned() ? "" : unlock != null ? " · " + unlock.tag() : " · Locked");
				String gift = item.gift() ? (item.giftFrom() != null ? "A gift from " + item.giftFrom() + ". " : "A gift. ") : "";
				// A locked item's price leads its words, whole (the caption above is too narrow for it).
				String price = e.locked != null && !"In the Store".equals(e.locked) ? e.locked + ". " : "";
				body = gift + (unlock != null ? unlock.body() : !item.owned() ? price + "Get it in the Flint Store to " + ("emote".equals(item.kind()) ? "play it." : "wear it.")
					: "emote".equals(item.kind()) ? "Plays from your emote wheel in game."
					: CosmeticPreview.renderer() == null && !"cape".equals(item.kind()) ? "It shows on you once Flint draws " + category.title.toLowerCase(Locale.ROOT) + "."
					: worn(item) ? "You're wearing it. Other Flint players see it on you." : "Equip it to wear it.");
			} else if (e.outfit != null) {
				heading = e.outfit.name();
				sub = "Outfit";
				body = "Wears everything in it at once.";
			} else if (e.skin != null) {
				heading = e.skin.name();
				sub = "Skin";
				body = "username".equals(e.skin.source()) ? "From the player " + e.skin.origin() + "." : "From an image address.";
			} else {
				FlintPlayers.Tag t = Objects.requireNonNull(e.badge);
				heading = badgeName(t);
				sub = "Badge";
				body = t == FlintPlayers.worn() ? FlintPlayers.fromLauncher() ? "You're wearing it. Other Flint players see it before your name."
					: "You're wearing it: it shows before your name on nametags."
					: t == FlintPlayers.Tag.DEFAULT ? "Every Flint player's mark. Equip it to wear it instead." : "Flint gave you this mark. Equip it to wear it.";
			}
			itemName.set(heading);
			kind.set(sub);
			note.set(body);
			selTitle.set(heading);
			selSub.set(sub);
			selBody.set(body);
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
			MenuStyle.fitted(c, selectedTitle, x + in, ty + namePitch / 2, DsTheme.TEXT, tw);
			ty += namePitch + d(2);
			MenuStyle.fitted(c, kind, x + in, ty + pitch / 2, Palette.withAlpha(DsTheme.TEXT_3, 0.9F), tw);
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
					c.text(Objects.requireNonNull(tail), c.px(x + in), baseline, DsTheme.TEXT_2, Math.max(1, c.px(tw)));
				} else {
					c.text(line, c.px(x + in), baseline, DsTheme.TEXT_2);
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

		/** the reference design's preview controls' turn buttons: an eighth of a turn each press. */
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
				glyph(c, codepoint, x + w / 2, y + h / 2, h * 0.45F, Palette.lerp(DsTheme.TEXT_2, DsTheme.TEXT, hover));
				MenuStyle.focusRing(c, x, y, w, h, rad, focus);
			}
		}

		/** The view control shows which way the player faces now (once a turn to a view has ended). */
		private void syncView() {
			if (!stage.facing) {
				int v = stage.facingView();
				if (view.selected() != v) {
					view.setSelected(v);
				}
			}
		}

		/** Back / Front / Side and the reset beside it: right-aligned at ({@code ax}, {@code ay}), or centred on {@code ax} above {@code ay}. */
		private void layoutView(float ax, float ay, boolean bottomCentre) {
			float vh = view.prefHeight(0);
			float vw = view.prefWidth();
			float rs = resetView.prefWidth();
			float rowH = Math.max(vh, rs);
			float total = vw + Ds.S8 + rs;
			float left = bottomCentre ? ax - total / 2 : ax - total;
			float top = bottomCentre ? ay - rowH : ay;
			float mid = top + rowH / 2;
			view.setVisible(true);
			resetView.setVisible(true);
			view.setBounds(left, mid - vh / 2, vw, vh);
			resetView.setBounds(left + vw + Ds.S8, mid - rs / 2, rs, rs);
		}

		/** Cosmetics: "Trying on <item>" and Stop at ({@code ax}, {@code ay}), left of the view control; nothing when nothing is tried on. */
		private void layoutTryOn(float ax, float ay) {
			Item t = trying();
			stopTry.setVisible(t != null);
			if (t == null) {
				tryingFor = null;
				tryChipW = 0;
				return;
			}
			if (t != tryingFor) {
				tryingFor = t;
				tryingLine.set("Trying on " + t.name());
			}
			Canvas m = measure();
			float bh = stopTry.prefHeight(0);
			float bw = stopTry.prefWidth();
			float want = Ds.S12 + m.width(tryingLine) / m.unitScale() + Ds.S12;
			// The view control's row is under the player now, so the chip may take the stage's whole top edge unless it shares that row.
			float end = view.y() >= ay + bh ? x + w - Ds.S4 : view.x() - Ds.S12;
			float room = Math.max(0, end - ax - bw - Ds.S8);
			tryChipX = ax;
			tryChipY = ay;
			tryChipW = Math.min(want, room);
			tryChipH = bh;
			stopTry.setBounds(ax + tryChipW + Ds.S8, ay, bw, bh);
		}

		/** The loadout strip: its slots side by side in ({@code sx}, {@code sy}, {@code sw}, {@code sh}). */
		/**
		 * The strip lists only what the player wears or tries on (audit: never a row of "None"), the slots sharing the width, so
		 * each name has room to be whole.
		 */
		/** How many rows the worn bar takes in {@code sw}: one, or one a slot where a name wouldn't fit beside its picture. */
		private int stripRows(float sw) {
			int n = 0;
			for (StripSlot slot : strip) {
				n += slot.item() != null ? 1 : 0;
			}
			if (n <= 1) {
				return Math.max(1, n);
			}
			float each = (sw - (n - 1) * Ds.S8) / n;
			Canvas m = measure();
			for (StripSlot slot : strip) {
				if (slot.item() != null && !slot.thumbFits(m, each, LOADOUT_STRIP_H)) {
					return n;
				}
			}
			return 1;
		}

		private void layoutStrip(float sx, float sy, float sw, float sh, boolean stacked) {
			stripOn = true;
			int n = 0;
			for (StripSlot slot : strip) {
				slot.filled = slot.item() != null;
				n += slot.filled ? 1 : 0;
			}
			float gap = Ds.S8;
			float each = n == 0 ? 0 : stacked ? sw : (sw - (n - 1) * gap) / n;
			int k = 0;
			for (StripSlot slot : strip) {
				slot.setVisible(slot.filled);
				if (slot.filled) {
					if (stacked) {
						slot.setBounds(sx, sy + k * (sh + gap), sw, sh);
					} else {
						slot.setBounds(sx + k * (each + gap), sy, each, sh);
					}
					k++;
				}
			}
		}

		private void hideStrip() {
			stripOn = false;
			for (StripSlot slot : strip) {
				slot.setVisible(false);
			}
		}

		/** Whether the strip is laid out (Cosmetics), so a slot that fills or empties lays it out again. */
		private boolean stripOn;

		@Override
		protected void paintOver(Canvas c) {
			if (stripOn) {
				for (StripSlot slot : strip) {
					if ((slot.item() != null) != slot.filled) {
						invalidate();
						break;
					}
				}
			}
			super.paintOver(c);
			// The try-on bar's words, over the stage (drawn after it), beside Stop.
			if (!store && stopTry.visible() && tryChipW > 0) {
				DsPaint.surface(c, tryChipX, tryChipY, tryChipW, tryChipH, 6, DsTheme.alpha(DsTheme.SURFACE_1, 0.74F), DsTheme.alpha(DsTheme.TEXT, 0.08F));
				float cy = tryChipY + tryChipH / 2;
				float tx = tryChipX + Ds.S12;
				DsPaint.text(c, tryingLine, tx, cy, Math.max(0, tryChipX + tryChipW - Ds.S12 - tx), DsTheme.TEXT);
			}
		}

		/**
		 * One slot of the loadout strip: its kind, what the preview shows in it now (the try-on included) with its picture, or
		 * None; the open kind's slot is selected. A click opens that kind.
		 */
		private final class StripSlot extends Pressable {
			private final int index;
			private final Category kindOf;
			private final TextLine kindLine;
			private final TextLine nameLine = DsType.line(DsType.LABEL, "None");
			private final ShotKey slotKey = new ShotKey();
			private @Nullable Item shownItem;
			/** Whether the slot held something when the strip was laid out (only those show). */
			boolean filled;

			StripSlot(String slot) {
				super(null);
				index = CosmeticKinds.SLOTS.indexOf(slot);
				kindOf = slotCategory(slot);
				kindLine = DsType.line(DsType.CAPTION, kindOf.one);
				setAction(() -> WardrobePage.this.show(kindOf, true));
				name(kindOf.one + " slot");
			}

			private @Nullable Item item() {
				previewOutfit();
				return index >= 0 && index < outfitNow.length ? outfitNow[index] : null;
			}

			@Override
			public String narration() {
				Item it = item();
				return kindOf.one + ": " + (it == null ? "none" : it.name());
			}

			/** What the slot shows now, its name line set when that changes. */
			private @Nullable Item sync() {
				Item it = item();
				if (it != shownItem) {
					shownItem = it;
					nameLine.set(it == null ? "None" : it.name());
					// A new name may need the bar a slot a row (or no longer): laid out again next frame.
					WardrobePage.this.invalidate();
				}
				return it;
			}

			/** Whether this is the strip's first shown slot (it decides the pictures for all). */
			private boolean firstShown() {
				for (StripSlot slot : strip) {
					if (slot.visible()) {
						return slot == this;
					}
				}
				return false;
			}

			/** Whether its picture leaves room for its whole name (an empty slot: yes). */
			private boolean thumbFits(Canvas c) {
				return thumbFits(c, w, h);
			}

			/** Whether, {@code sw} × {@code sh}, its picture leaves room for its whole name (an empty slot: yes). */
			private boolean thumbFits(Canvas c, float sw, float sh) {
				Item it = sync();
				float th = Math.min(24, sh - 2 * Ds.S4);
				return it == null || sw - 2 * Ds.S8 - th * 20 / 24 - Ds.S8 >= DsPaint.width(c, nameLine);
			}

			@Override
			protected void paint(Canvas c) {
				Item it = sync();
				if (firstShown()) {
					// The pictures show in every filled slot or in none (the bar never looks half done).
					boolean all = true;
					for (StripSlot slot : strip) {
						all &= !slot.visible() || slot.thumbFits(c);
					}
					stripThumbs = all;
				}
				// v2: glass over the stage; a filled slot shows the item (the cape alone, the pet) in a neutral well, the one tried on ringed.
				boolean here = category == kindOf;
				boolean tried = it != null && !worn(it);
				float r = 5;
				int fill = DsTheme.mix(DsTheme.alpha(DsTheme.SURFACE_1, 0.74F), DsTheme.alpha(DsTheme.SURFACE_2, 0.85F), Math.max(hover, here ? 0.5F : 0));
				DsPaint.surface(c, x, y, w, h, r, fill, DsTheme.alpha(DsTheme.TEXT, here ? 0.16F : 0.08F));
				float pad = Ds.S8;
				float textX = x + pad + Ds.S4;
				float th = Math.min(24, h - 2 * Ds.S4);
				float tw = th * 20 / 24;
				// The pictures only where every name still fits beside one (a narrow bar keeps whole names, never "Ember C…").
				boolean thumb = it != null && stripThumbs;
				if (it != null && thumb) {
					float tx = x + pad;
					float ty = y + (h - th) / 2;
					DsPaint.surface(c, tx, ty, tw, th, 3, DsTheme.alpha(DsTheme.TEXT, 0.06F), 0);
					int bx = c.px(tx);
					int by = c.px(ty);
					int bw = c.px(tx + tw) - bx;
					int bh = c.px(ty + th) - by;
					if (!("cape".equals(it.kind()) && drawShot(c, it, StudioRender.Shot.WEARING, slotKey, bx, by, bw, bh, HERO_YAW, 9, 0.94F, 0.88F))) {
						itemPicture(c, it, keyOf(it), tx, ty, tw, th, false);
					}
					textX = tx + tw + Ds.S8;
				}
				float textW = Math.max(0, x + w - pad - textX);
				float half = DsType.lineHeight(DsType.CAPTION) / 2;
				DsPaint.text(c, kindLine, textX, y + h / 2 - half, textW, DsTheme.TEXT_3);
				DsPaint.text(c, nameLine, textX, y + h / 2 + half + 1, textW, it == null ? DsTheme.TEXT_3 : DsTheme.TEXT);
				if (tried) {
					c.ring(c.px(x), c.px(y), c.px(x + w) - c.px(x), c.px(y + h) - c.px(y), c.px(r), DsPaint.hairline(c), DsTheme.ACCENT);
				}
				DsPaint.focusRing(c, x, y, w, h, r, focus);
			}
		}

		/** The player on a quiet stage, turning slowly; dragging turns it. */
		private final class Stage extends Node {
			private float yaw = 160;
			/** Turning to a view (Back, Front, Side): the turn, where it ends, and whether it is under way. */
			private final DsMotion.Tween turn = new DsMotion.Tween(160).inOut();
			private float turnTo = 160;
			private boolean facing;
			/** A view was picked or the player dragged: it holds still until Reset. */
			private boolean held;

			/** Turns the player to {@code target} degrees the short way round, then holds there. */
			void face(float target) {
				float to = target;
				while (to - yaw > 180) {
					to -= 360;
				}
				while (to - yaw < -180) {
					to += 360;
				}
				turn.snap(yaw);
				turn.to(to, DsMotion.PANEL);
				turnTo = to;
				facing = true;
				held = true;
			}

			/** Back to how the preview starts: the selection's best angle (else the default), turning slowly again when nothing is selected. */
			void reset() {
				Entry sel = selected;
				face(sel != null && sel.item != null ? startYaw(sel.item.kind()) : 160);
				held = false;
			}

			/**
			 * Which of Back, Front and Side is on screen now (0, 1, 2), by the side of the player the camera sees most: the face
			 * within 45 degrees is Front, the back within 45 degrees is Back, anything between is a side (either side is Side). The
			 * pill never names a view that isn't the one showing (lead ruling 12-20).
			 */
			int facingView() {
				float a = ((yaw % 360.0F) + 360.0F) % 360.0F;
				float fromFront = angleBetween(a, 0);
				return fromFront <= 45 ? 1 : fromFront >= 135 ? 0 : 2;
			}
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
					drawnOk = MenuHost.previewPlayer(on.frame(), drawSkin, drawSlim, drawCape, drawX, drawY, drawW, drawH, MenuHost.storeYaw(yaw), 6.0F);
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
				facing = false;
				held = true;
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
						facing = false;
					}
				}
				if (facing) {
					yaw = turn.value();
					if (Math.abs(yaw - turnTo) < 0.05F) {
						facing = false;
						yaw = ((turnTo % 360.0F) + 360.0F) % 360.0F;
					}
				}
				boolean holding = sel != null && sel.item != null;
				if (!dragging && !holding && !held && !facing && !Kit.reduced()) {
					yaw = (yaw + dt / TURN_MILLIS * 360.0F) % 360.0F;
				}
				// The studio (v2): the player always stands on the stage, never on a picture or the world.
				Map<String, Item> outfit = previewOutfit();
				Item cape = outfit.get("cape");
				// The card the stage fills: the item page's viewer is the stage itself; Cosmetics' is the whole left card.
				float in = Ds.S24;
				int cx0 = c.px(store ? x : Loadout.this.x() - in);
				int cy0 = c.px(store ? y : Loadout.this.y() - in);
				int cx1 = c.px(store ? x + w : Loadout.this.x() + Loadout.this.width() + in);
				int cy1 = c.px(store ? y + h : Loadout.this.y() + Loadout.this.height() + in);
				int cr = c.px(store ? 8 : Ds.rCard());
				// The player: 74% of the stage tall, its feet on the line 87% down, in the middle (a worn pet rides on its shoulder, as in game).
				int sx0 = c.px(x);
				int sy0 = c.px(y);
				int sw = c.px(x + w) - sx0;
				int sh = c.px(y + h) - sy0;
				float renderH = sh * 0.74F;
				int feetY = sy0 + Math.round(sh * 0.87F);
				if (store && Loadout.this.view.visible()) {
					// The item page: the feet stay a clear gap above Back / Front / Side, the player scaled to match.
					int limit = c.px(Loadout.this.view.y()) - c.px(Ds.S12);
					if (feetY > limit && feetY > sy0) {
						renderH *= Math.max(0.5F, (limit - sy0) / (float) (feetY - sy0));
						feetY = limit;
					}
				}
				float midX = sx0 + sw * 0.5F;
				if (store) {
					Studio.stage(c, cx0, cy0, cx1, cy1, cr);
				}
				Studio.contact(c, midX, feetY, renderH * 0.36F);
				// The player stands 2.1 blocks in the box's height (MenuHost.previewPlayer), drawn at 15/16 (Minecraft's player
				// scale): a cape unit is a sixteenth of a block.
				int boxH = Math.max(8, Math.round(renderH / 0.905F));
				float unitPixels = boxH / 2.1F / 16.0F * 0.9375F;
				Texture capeTex = cape == null ? null : capeTexture(cape, unitPixels);
				Texture skin = null;
				boolean slim = false;
				Entry e = selected;
				if (store && !storeTryOn) {
					// The item page: the account's own skin wears the item alone, as the hero shows it.
					skin = ownSkin();
					slim = ownSlim();
				} else if (e != null && e.skin != null) {
					skin = skinTexture(e.skin);
					slim = "slim".equals(variant != null ? variant : e.skin.variant());
				} else {
					// The account's own skin, as every card and the hero show it (one player everywhere); the live player's
					// until it has come.
					skin = ownSkin();
					slim = skin != null && ownSlim();
				}
				boolean drawn = false;
				if (!previewFailed) {
					// The player's box (the draw's arguments in fields: one Runnable, nothing allocated a frame): its feet 0.95
					// blocks under the box's middle.
					drawCanvas = c;
					drawSkin = skin;
					drawSlim = slim;
					drawCape = capeTex;
					drawH = boxH;
					drawW = Math.min(sw, Math.round(boxH * 0.8F));
					drawX = Math.round(midX - drawW / 2.0F);
					drawY = Math.round(feetY - boxH / 2.0F - boxH / 2.1F * 0.95F);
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
				if (store) {
					paintViewerOverlays(c, cape);
				}
				// No "Drag to turn" label: the view bar and the drag itself say it.
			}

			private final TextLine animatedWord = DsType.line(DsType.CAPTION, "Animated");

			/** The item page's overlay on the viewer: Animated top left (one picture: no cape alone). */
			private void paintViewerOverlays(Canvas c, @Nullable Item cape) {
				Entry page = itemPage;
				Item it = page == null ? null : page.item;
				if (it != null && it.animation() != null) {
					paintGlassChip(c, x + Ds.S12, y + Ds.S12, animatedWord, DsChipFace.NEUTRAL);
				}
			}
		}
	}

	/**
	 * Back, Front and Side as the preview's yaw (degrees; 0 faces the viewer): three-quarter back, near front, and the side away
	 * from the pet's shoulder (90; at 270 the right-shoulder pet stands in front of the head, round 10 c10).
	 */
	private static final float[] VIEW_YAW = {160, 20, 90};
	/** Cosmetics: the loadout strip's slots, left to right, and its height (units). */
	private static final String[] LOADOUT_STRIP = {"cape", "back", "head", "pet", "shield"};
	private static final float LOADOUT_STRIP_H = 32;

	/** The kind a worn slot holds. */
	private static Category slotCategory(String slot) {
		return switch (slot) {
			case "back" -> Category.WINGS;
			case "head" -> Category.HEADWEAR;
			case "aura" -> Category.AURAS;
			case "pet" -> Category.PETS;
			case "shield" -> Category.SHIELDS;
			case "hands" -> Category.GLOVES;
			default -> Category.CAPES;
		};
	}

	/** How far apart two angles are (degrees, 0 to 180). */
	static float angleBetween(float a, float b) {
		float d = Math.abs(a - b) % 360.0F;
		return d > 180 ? 360 - d : d;
	}

	/** {@code units} as the nearest size at which the Merit is drawn pixel for pixel (a whole multiple of its 23 pixels), in units. */
	static float meritUnits(Canvas c, float units) {
		return com.flintclient.client.render.MeritIcon.crispStar(c.px(units), c.unitScale()) / c.unitScale();
	}

	/** Cosmetics: what the preview shows that you don't wear: the selected item (owned or not) when it isn't worn; else null. */
	private @Nullable Item trying() {
		Entry sel = selected;
		if (store || sel == null || sel.item == null) {
			return null;
		}
		Item item = sel.item;
		return item.slot() != null && !"emote".equals(item.kind()) && !worn(item) ? item : null;
	}

	/** Whether {@code e} is one of yours tried on (not worn): Keep goes back to what you wear. */
	private boolean keepable(@Nullable Entry e) {
		return !store && e != null && e.item != null && e.item.owned() && e.item.slot() != null && !"emote".equals(e.item.kind())
			&& !worn(e.item);
	}

	/** Cosmetics: stops trying things on; the preview shows what you wear again (the try-on bar's Stop, Keep). */
	private void stopTryOn() {
		tryOn.clear();
		selected = null;
		selectedKey = null;
		loadout.invalidate();
		invalidate();
	}

	private @Nullable Item keepFor;
	private @Nullable String keepWornId;
	private String keepLabel = "";

	/** "Keep <what you wear in its slot>" for {@code item} tried on ("Stop trying on" when the slot is empty); made when it changes. */
	private String keepText(Item item) {
		String slot = item.slot();
		Cosmetics now = shown;
		String id = slot == null ? null : wearing.containsKey(slot) ? wearing.get(slot) : now == null ? null : now.worn(slot);
		if (item != keepFor || !Objects.equals(id, keepWornId)) {
			keepFor = item;
			keepWornId = id;
			Item on = ownedItem(id);
			keepLabel = on != null ? "Keep " + on.name() : "Stop trying on";
		}
		return keepLabel;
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
			if (store && !storeTryOn) {
				// The Store's item page dresses the mannequin in the item alone (your own outfit only after Try on).
				item = sel != null && sel.item != null && slot.equals(sel.item.slot()) ? sel.item : null;
			} else if (sel != null && sel.outfit != null) {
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
		boolean changed = false;
		for (int i = 0; i < outfitNow.length; i++) {
			changed |= outfitNow[i] != outfitWas[i];
		}
		if (changed) {
			System.arraycopy(outfitNow, 0, outfitWas, 0, outfitNow.length);
			Map<String, Item> out = new LinkedHashMap<>();
			for (int i = 0; i < slots.size(); i++) {
				// The pet rides on the preview player's shoulder, as in game, where this game draws pets in 3D; else none is shown.
				if (outfitNow[i] != null && (!"pet".equals(slots.get(i)) || wornIn3d(outfitNow[i]))) {
					out.put(slots.get(i), outfitNow[i]);
				}
			}
			outfitMap = java.util.Collections.unmodifiableMap(out);
		}
		return outfitMap;
	}

	// ---------- QA ----------

	/** The page last made (QA tours only: {@link #qaFace}); weak, so a closed page is never kept. */
	private static java.lang.ref.WeakReference<WardrobePage> qaShown = new java.lang.ref.WeakReference<>(null);

	/** QA tours: turns the Cosmetics stage to {@code degrees} (0: the face toward you; 90: the left side) and holds it there. */
	static String qaFace(int degrees) {
		WardrobePage page = qaShown.get();
		if (page == null) {
			return "no Cosmetics page";
		}
		page.loadout.stage.face(degrees);
		return "facing " + degrees;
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
		private final TextLine value = DsType.line(DsType.LABEL, ""); // the kit ramp, like the search beside it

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
			// the reference design's select (the collection select): a block, its value, the caret on the right.
			MenuStyle.block(c, x, y, w, h, rad, hover, 0);
			int ink = set ? DsTheme.TEXT : Palette.lerp(DsTheme.TEXT_2, DsTheme.TEXT, hover);
			float gs = h * 0.36F;
			float in = Math.min(d(14), h * 0.35F);
			if (w > h * 2.2F) {
				glyph(c, codepoint, x + in + gs / 2, y + h / 2, gs, Palette.withAlpha(ink, 0.8F));
				float tx = x + in + gs + d(8);
				float caret = h * 0.3F;
				DsPaint.text(c, value, tx, y + h / 2, Math.max(d(8), x + w - in - caret - d(6) - tx), ink);
				glyph(c, CARET, x + w - in - caret / 2, y + h / 2, caret, Palette.lerp(DsTheme.TEXT_3, DsTheme.TEXT, hover));
			} else {
				glyph(c, codepoint, x + w / 2, y + h / 2, gs, ink);
			}
			if (set) {
				SocialParts.dot(c, x + w - d(6), y + d(6), d(5), DsTheme.ACCENT);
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
			MenuStyle.framed(c, mx, my, mw, h0, MenuStyle.radius(), DsTheme.SURFACE_1, DsTheme.LINE_FOCUS);
			int hot = screen() == null ? -1 : at(screen().mouseX(), screen().mouseY());
			for (int i = 0; i < labels.size(); i++) {
				float ry = my + d(4) + i * rowH;
				if (i == hot) {
					MenuStyle.box(c, mx + d(4), ry, mw - d(8), rowH, MenuStyle.radius(), Palette.withAlpha(DsTheme.TEXT, 0.06F));
				}
				if (i == chosen) {
					glyph(c, CHECK, mx + d(18), ry + rowH / 2, d(10), DsTheme.TEXT);
				}
				MenuStyle.text(c, labels.get(i), mx + d(32), ry + rowH / 2, i == chosen || i == hot ? DsTheme.TEXT : DsTheme.TEXT_2);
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
			MenuStyle.framed(c, x, y, w, h, rad, DsTheme.WELL, DsTheme.LINE_STRONG);
			float segment = (w - 2 * d(3)) / labels.size();
			slide = slide < 0 || Kit.reduced() ? chosen : Kit.approach(slide, chosen, 0.25F);
			hot = hover > 0.01F && screen() != null ? at(screen().mouseX()) : -1;
			float sx = x + d(3) + slide * segment;
			MenuStyle.box(c, sx, y + d(3), segment, h - 2 * d(3), Math.max(0, rad - d(2)), DsTheme.SELECTED);
			for (int i = 0; i < labels.size(); i++) {
				int ink = i == chosen ? DsTheme.TEXT : Palette.lerp(DsTheme.TEXT_3, DsTheme.TEXT, hot == i ? 0.8F : 0.2F);
				MenuStyle.centered(c, labels.get(i), x + d(3) + segment * i + segment / 2, y + h / 2, ink, segment - d(6));
			}
			MenuStyle.focusRing(c, x, y, w, h, rad, focus);
		}
	}
}
