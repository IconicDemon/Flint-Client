package com.flintclient.client.ui.screen;

import com.flintclient.client.FlintClient;
import com.flintclient.client.compat.TitleScreenBase;
import com.flintclient.client.control.ControlCenter;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.module.account.AccountSwitcher;
import com.flintclient.client.module.account.LauncherLink;
import com.flintclient.client.module.servers.QuickPlay;
import com.flintclient.client.module.servers.ServerShortcuts;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Icon;
import com.flintclient.client.render.MaskAtlas;
import com.flintclient.client.render.Paragraph;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.Backdrop;
import com.flintclient.client.ui.FlintFrame;
import com.flintclient.client.ui.FlintTooltip;
import com.flintclient.client.ui.Motion;
import com.flintclient.client.ui.UiFit;
import com.flintclient.client.ui.widget.AccountPill;
import com.flintclient.client.ui.widget.CardChip;
import com.flintclient.client.ui.widget.CardRow;
import com.flintclient.client.ui.widget.ExternalButton;
import com.flintclient.client.ui.widget.ShowcaseCard;
import com.flintclient.client.module.social.MenuFeeds;
import com.flintclient.client.module.social.MenuLink;
import com.mojang.blaze3d.platform.Window;
import com.flintclient.client.ui.widget.FlintButton;
import com.flintclient.client.ui.widget.IconButton;
import com.flintclient.client.ui.widget.MenuButton;
import com.flintclient.client.ui.widget.MenuToggle;
import com.flintclient.client.ui.widget.ServerSlot;
import com.flintclient.client.ui.widget.WidgetVisibility;
import com.flintclient.client.util.FlintInfo;
import com.mojang.blaze3d.platform.NativeImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.FaviconTexture;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.SafetyScreen;
import net.minecraft.client.gui.screens.options.SkinCustomizationScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/**
 * Flint's main menu, shown in place of Minecraft's title screen. It extends {@link TitleScreen} so
 * Minecraft still treats it as the title screen (menu music, Realms and other checks), but builds its
 * own controls and draws its own background (no panorama).
 *
 * <p>Every control does something real: Singleplayer and Multiplayer open Minecraft's own screens, the gear opens Minecraft's
 * options, Friends and Messages open Flint Friends (the Flint app's friends, requests and chats; the Friends icon counts what's
 * waiting), Cosmetics the player's Flint Store cosmetics, and Store a small dialog over the menu that opens the Flint Store.
 * This is Flint's menu: with Minecraft's own title screen chosen (the menu switch), its own Friends button opens Minecraft's
 * friends list, as always.
 *
 * <p>The left rail is Quick Play: the servers the player pinned in Multiplayer, one shortcut each (their
 * own icon, or a monogram), at most five. With nothing pinned there is no rail at all.
 *
 * <p>The top bar has the menu switch at the left (Flint and Vanilla side by side: Minecraft's own title screen then shows from
 * then on, with the same switch to come back, see {@link #titleFor}; the two menus blend into each other, {@link MenuBlend})
 * and the account at the right, whose pill opens the account card: Flint's Minecraft accounts, switched to right here
 * ({@link AccountSwitcher}), Add account (Flint's own sign-in) and Skin layers. Toasts start below the top bar.
 */
public final class FlintTitleScreen extends TitleScreenBase {
	private static final long ENTRANCE_MILLIS = 220;
	/** How long the dropdown and the account card take to open, and to close (closing is quicker: it gets out of the way). */
	private static final float OPEN_MILLIS = 180.0F;
	private static final float CLOSE_MILLIS = 120.0F;
	/** Each row of an opening card comes in over this long, a little after the row above it. */
	private static final float ROW_MILLIS = 160.0F;
	private static final float STAGGER_MILLIS = 22.0F;

	private final MenuLayout layout = new MenuLayout();
	private final List<ServerSlot> slots = new ArrayList<>();
	/** "Minecraft 26.4" under the logo (direction A). */
	private final TextLine subtitle = com.flintclient.client.ui.kit.ds.DsType.line(com.flintclient.client.ui.kit.ds.DsType.BODY, "");
	private final TextLine footer = com.flintclient.client.ui.kit.ds.DsType.line(com.flintclient.client.ui.widget.TitleSkin.CORNER_TEXT, "");
	private final TextLine footer2 = com.flintclient.client.ui.kit.ds.DsType.line(com.flintclient.client.ui.widget.TitleSkin.CORNER_TEXT, "");
	/** Both version lines on one (a short window's corner). */
	private final TextLine footerOne = com.flintclient.client.ui.kit.ds.DsType.line(com.flintclient.client.ui.widget.TitleSkin.CORNER_TEXT, "");
	/** Minecraft's copyright line, bottom right, as on its own title screen. */
	private final TextLine copyright = com.flintclient.client.ui.kit.ds.DsType.line(com.flintclient.client.ui.widget.TitleSkin.CORNER_TEXT, "Copyright Mojang AB. Do not distribute!");
	/** The lockup's FLINT: Space Grotesk Bold, +4 % tracking. */
	/** The launcher's wordmark (lead 12-20): "Flint" SemiBold and a dimmer "Client" Medium, tracking -0.01 em. */
	private final TextLine lockupWord = new TextLine(com.flintclient.client.ui.widget.TitleSkin.WORDMARK, "Flint",
		com.flintclient.client.ui.widget.TitleSkin.WORDMARK_TRACKING);
	private final TextLine lockupDim = new TextLine(com.flintclient.client.ui.widget.TitleSkin.WORDMARK_DIM, "Client",
		com.flintclient.client.ui.widget.TitleSkin.WORDMARK_TRACKING);
	/** The middle dot between the Options and Quit links. */
	private final TextLine linkDot = com.flintclient.client.ui.kit.ds.DsType.line(com.flintclient.client.ui.widget.TitleSkin.LINK_TEXT, "\u00B7");
	private AccountPill account;
	/** The pinned servers, read once per visit (with servers.dat), not on every resize. */
	private @Nullable List<QuickPlay.Entry> pins;
	/** Their icons, by address, made once per visit and freed when the menu goes. */
	private final Map<String, FaviconTexture> icons = new HashMap<>();
	private final Map<String, Identifier> iconIds = new HashMap<>();
	/** The Store dialog (Open Store, which asks Minecraft's link confirmation first, and Close), over the menu. */
	private boolean storeOpen;
	private float storeShown;
	private MenuButton storeClose;
	private MenuButton storeVisit;
	private final TextLine storeTitle = new TextLine(com.flintclient.client.ui.kit.ds.DsType.STRONG, "");
	private Paragraph storeBodyText;
	private int cardX;
	private int cardY;
	private int cardW;
	private int cardH;
	private long openedAt;
	private int friendRequests;
	private int ticks;
	/** Where toasts start (GUI units), below the top bar. */
	private int toastTop;
	/** The menu switch (Flint, Vanilla), top-left. */
	private MenuToggle menuSwitch;
	/** Kept while this menu dissolves over Minecraft's title screen: its server icons are freed once that is over. */
	private boolean iconsKept;

	/** What the Flint app gives the menu: the partners for Partnered Servers. */
	private final MenuFeeds feeds = MenuFeeds.get();
	private int feedsSeen = -1;
	private boolean discoverShown;
	/** Other mods' title-screen buttons, found once for this menu ({@link ExternalButtons}). */
	private @Nullable List<ExternalButtons.Entry> externals;
	/** Where the account pill was laid out, to notice another mod moving the menu's widgets after init. */
	private int laidOutX;
	private int laidOutY;

	/** The account card under the account pill: its rows (accounts, Add account, Skin layers), rebuilt as they change. */
	private boolean accountOpen;
	private float accountShown;
	private float accountRowsMillis;
	private final List<CardRow> accountRows = new ArrayList<>();
	/** The small controls on and under the rows (remove, Remove / Keep, Copy link / Cancel), each placed by its row. */
	private final List<Chip> accountChips = new ArrayList<>();
	/** The rows and chips the card draws, rows first. */
	private final List<FlintButton> accountParts = new ArrayList<>();
	/** Where the sign-in's chips go (under the "Continue in your browser" row), or -1. */
	private float chipsLineY = -1;
	private int builtRevision = -1;
	private String builtUser = "";
	private final TextLine accountHeading = new TextLine(com.flintclient.client.ui.kit.ds.DsType.CAPTION, "");
	private @Nullable Paragraph accountNote;
	private boolean noteIsError;
	private float headingY;
	private float noteY;
	private float separatorY;
	private int popX;
	private int popY;
	private int popW;
	private int popH;
	/** The card's top (design 52): the player on its studio well, the name and the account's kind, Cosmetics and Skin layers. */
	private final com.flintclient.client.ui.widget.AccountProfile profile = new com.flintclient.client.ui.widget.AccountProfile();
	private float profileY;
	/** The line over Microsoft's sign-in, and the middle of the links under it (Add offline account, Manage accounts). */
	private float signInLineY;
	/** Whether the game's own account is an offline one (from Flint's list), for the profile's line. */
	private boolean currentOffline;
	private String profileMicrosoft = "";
	private String profileOffline = "";
	private @Nullable String shownCape;
	private @Nullable String shownCapeLine;

	/** Set once Flint's title screen failed on this Minecraft: Minecraft's own title screen is shown for the rest of the run. */
	private static volatile boolean failed;

	public FlintTitleScreen() {
		super(false);
		// A new splash line each time the title opens, as the game picks one.
		// Not when the menu switch builds it: the same line before and after Flint <-> Vanilla (the switch changes no text).
		if (!MenuBlend.switching()) {
			com.flintclient.client.ui.widget.MinecraftSplash.pick();
		}
	}

	/** Whether Flint's title screen runs on this Minecraft (false once it failed). */
	public static boolean fits() {
		return !failed && UiFit.fits(FlintTitleScreen.class, MenuButton.class, ServerSlot.class, com.flintclient.client.ui.widget.RewardsCard.class, AccountPill.class, IconButton.class,
			MenuToggle.class, CardRow.class, CardChip.class);
	}

	// ---------- Flint's main menu or Minecraft's ----------

	/** Whether the player chose Minecraft's own title screen (the menu choice, or General › Vanilla Main Menu). */
	public static boolean vanillaChosen() {
		try {
			return ControlState.settings().gameBool(GameOptions.VANILLA_MAIN_MENU);
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}

	/**
	 * The screen to show in place of {@code screen} (from {@code Gui.setScreen}, every way a screen is shown): a title screen
	 * becomes the one the player chose, Flint's or Minecraft's, so leaving a world, Back from a page and a stale title screen
	 * kept by a screen opened before the choice all land on the chosen one. Any other screen is shown as it is.
	 */
	public static @Nullable Screen titleFor(@Nullable Screen screen) {
		if (screen == null) {
			return null;
		}
		Class<?> type = screen.getClass();
		if (minecraftsTitle(type)) {
			return fits() && !vanillaChosen() ? flintMenu() : screen;
		}
		if ((type == FlintTitleScreen.class || type == FlintTitleScreenOld.class) && (vanillaChosen() || !fits())) {
			return new TitleScreen();
		}
		// Minecraft's pause menu becomes Flint's pause screen while the player keeps it (platform.PauseHost).
		return (Screen) com.flintclient.client.platform.PauseHost.swap(screen);
	}

	/**
	 * Flint's main menu in the look the player picked for this launch (1.9.1 New vs Old, {@code ui.look.title}): the 1.0.9 menu
	 * (New UI, the default) or the 1.0.8 one ({@link FlintTitleScreenOld}, Old UI), which falls back to the New UI's menu should it
	 * not fit this Minecraft.
	 */
	static Screen flintMenu() {
		// The Old UI's menu is only checked (UiFit) and built when it is picked.
		boolean old = com.flintclient.client.control.LookChoice.isOld(com.flintclient.client.control.LookChoice.Part.TITLE);
		return TitleLook.showsOld(old, old && FlintTitleScreenOld.fits())
			? new FlintTitleScreenOld() : new FlintTitleScreen();
	}

	/**
	 * Whether a screen of {@code type} is Minecraft's title screen as the player sees it: the class itself, or a subclass
	 * another mod shows in its place that adds no code of its own (Force Close Loading Screen's {@code TitleBridgeScreen},
	 * which only starts it without the fade-in). Such a stand-in becomes Flint's menu too; a mod's own title screen, with
	 * code of its own, is left to that mod. Never Flint's menu.
	 */
	public static boolean minecraftsTitle(Class<?> type) {
		return type == TitleScreen.class || STAND_IN.get(type);
	}

	private static final ClassValue<Boolean> STAND_IN = new ClassValue<>() {
		@Override
		protected Boolean computeValue(Class<?> type) {
			if (!TitleScreen.class.isAssignableFrom(type) || FlintTitleScreen.class.isAssignableFrom(type)) {
				return false;
			}
			for (Class<?> c = type; c != TitleScreen.class; c = c.getSuperclass()) {
				for (java.lang.reflect.Method method : c.getDeclaredMethods()) {
					if (!method.isSynthetic()) {
						return false;
					}
				}
			}
			return true;
		}
	};

	/** Remembers the choice of title screen (Gui.setScreen then shows the chosen one, see titleFor). */
	static void remember(boolean vanilla) {
		try {
			if (ControlState.settings().setGame(GameOptions.VANILLA_MAIN_MENU, vanilla)) {
				ControlState.saveAll();
			}
		} catch (RuntimeException | LinkageError e) {
			FlintClient.LOGGER.warn("Flint: couldn't save the main menu choice", e);
		}
	}

	/**
	 * How far down toasts start while Flint's main menu is shown, in GUI units: clear of its top bar (the account and the
	 * icons at the top right, where toasts slide in). 0 on any other screen.
	 */
	public static int toastInset() {
		try {
			Screen shown = net.minecraft.client.Minecraft.getInstance().gui.screen();
			return shown instanceof FlintTitleScreen menu ? menu.toastTop : shown instanceof FlintTitleScreenOld ? FlintTitleScreenOld.toastInset() : 0;
		} catch (RuntimeException | LinkageError e) {
			return 0;
		}
	}

	/** A Minecraft version Flint wasn't built for changed something this screen uses: Minecraft's own title screen takes over. */
	private void fallBack(Throwable error) {
		if (!failed) {
			failed = true;
			FlintClient.LOGGER.error("Flint: the title screen doesn't fit this Minecraft; showing Minecraft's own", error);
		}
		minecraft.gui.setScreen(new TitleScreen());
	}

	@Override
	protected void init() {
		try {
			layOut();
		} catch (RuntimeException | LinkageError e) {
			fallBack(e);
			return;
		}
		// Essential's own main menu (its account, friends, wardrobe, pictures and settings), as on Minecraft's title screen.
		com.flintclient.client.thirdparty.EssentialMenus.attach(this);
	}

	/** The font setting ({@code render.UiFont#version}) the menu was laid out in. */
	private int laidOutFont = com.flintclient.client.render.UiFont.version();

	private void layOut() {
		laidOutFont = com.flintclient.client.render.UiFont.version();
		// Laid out in title units: the window's height over 540 (MenuLayout.pixels).
		MenuLayout.adopt(this);
		slots.clear();

		// The account card's rows come first, so while it is open a click on them reaches them before anything under it.
		buildAccountRows();

		// The title (owner 12-20, r6): Minecraft's own layout, centred. Singleplayer and Multiplayer full width, Partnered Servers |
		// Screenshots, a row of Flint's pixel squares (Friends, Cosmetics, Store, Mods), Options | Quit Game, and the season's event.
		addColumnButton(Component.translatable(minecraft.isDemo() ? "menu.playdemo" : "menu.singleplayer"), null, MenuButton.Style.TITLE, this::openSingleplayer);
		MenuButton multiplayer = addColumnButton(Component.translatable("menu.multiplayer"), null, MenuButton.Style.TITLE, this::openMultiplayer);
		Component multiplayerBlocked = MultiplayerAccess.disabledReason(minecraft);
		if (multiplayerBlocked != null) {
			multiplayer.active = false;
			multiplayer.tooltip(multiplayerBlocked);
		}
		// Partnered Servers: the servers and communities Flint partners with (the Flint app's partner feed); always there (its
		// window says when there are none yet).
		discoverShown = true;
		MenuButton discover = addColumnButton(Component.translatable("flintclient.menu.discover"), null, MenuButton.Style.TITLE,
			() -> minecraft.gui.setScreen(new com.flintclient.client.control.rshift.FlintDiscoverScreen(this)));
		// On the face "Partners": the full name needs more than half the stack on smaller windows and while the button glides into
		// Minecraft's narrower Realms half (owner 12-22: never a cut label); the name stays the button's message.
		discover.face(Component.translatable("flintclient.menu.discover.short"));
		discover.tooltip(Component.translatable("flintclient.menu.discover.tooltip"));
		MenuButton shots = addColumnButton(Component.translatable("flintclient.menu.screenshots"), null, MenuButton.Style.TITLE,
			() -> minecraft.gui.setScreen(new ScreenshotsScreen(this)));
		shots.tooltip(Component.translatable("flintclient.menu.screenshots.tooltip"));

		List<com.flintclient.client.ui.widget.FlintButton> squares = new ArrayList<>();
		com.flintclient.client.ui.widget.TitleSquare friendsSquare = addRenderableWidget(new com.flintclient.client.ui.widget.TitleSquare(
			Component.translatable("flintclient.friends.open"), "nav_friends", () -> friendRequests, this::openFriends));
		friendsSquare.tooltip(Component.translatable("flintclient.friends.tooltip"));
		squares.add(friendsSquare);
		com.flintclient.client.ui.widget.TitleSquare cosmetics = addRenderableWidget(new com.flintclient.client.ui.widget.TitleSquare(
			Component.translatable("flintclient.menu.cosmetics"), "nav_cosmetics", () -> 0,
			() -> minecraft.gui.setScreen(new com.flintclient.client.control.rshift.FlintCosmeticsScreen(this))));
		cosmetics.tooltip(Component.translatable("flintclient.menu.cosmetics"));
		squares.add(cosmetics);
		com.flintclient.client.ui.widget.TitleSquare store = addRenderableWidget(new com.flintclient.client.ui.widget.TitleSquare(
			Component.translatable("flintclient.menu.store"), "nav_store", () -> 0, this::openStore));
		store.tooltip(Component.translatable("flintclient.menu.store"));
		squares.add(store);
		com.flintclient.client.ui.widget.TitleSquare mods = addRenderableWidget(new com.flintclient.client.ui.widget.TitleSquare(
			Component.translatable("flintclient.menu.mods"), "nav_mods", () -> 0, () -> com.flintclient.client.platform.MenuHost.openWindow(this)));
		mods.tooltip(com.flintclient.client.platform.MenuHost.openKeyBound()
			? Component.translatable("flintclient.menu.mods.tooltip", com.flintclient.client.platform.MenuHost.openKeyName())
			: Component.translatable("flintclient.menu.mods.tooltip.nokey"));
		squares.add(mods);
		for (com.flintclient.client.ui.widget.FlintButton square : squares) {
			((com.flintclient.client.ui.widget.TitleSquare) square).faced(true);
		}
		layout.squares = squares;
		layout.options = addRenderableWidget(new MenuButton(Component.translatable("menu.options"), (com.flintclient.client.render.Icon) null, MenuButton.Style.TITLE,
			() -> minecraft.gui.setScreen(com.flintclient.client.compat.McCompat.optionsScreen(this, minecraft.options))));
		layout.quit = addRenderableWidget(new MenuButton(Component.translatable("menu.quit"), (com.flintclient.client.render.Icon) null, MenuButton.Style.TITLE, minecraft::stop));
		// Owner 12-21: no seasonal event button and no links on the title (the Store and Cosmetics are squares; the season's
		// rewards stay in the Store's Rewards page).

		// The top bar, in Tab order as drawn: the menu switch at the top-left, then Utilities and the account at the top-right.
		menuSwitch = addRenderableWidget(new MenuToggle(Component.translatable("flintclient.menu.choice.open", Component.translatable("flintclient.menu.choice.flint")),
			Component.translatable("flintclient.menu.choice.flint"), Component.translatable("flintclient.menu.choice.vanilla"), false, vanilla -> {
				if (vanilla) {
					leaveForVanilla();
				}
			}));
		menuSwitch.tooltip(Component.translatable("flintclient.menu.choice.tooltip"));
		layout.menuSwitch = menuSwitch;
		// Utilities (what's new, language, accessibility, menu sizes, folders, credits) beside the account, its dot while this
		// version's What's new is unread or today's daily reward waits.
		com.flintclient.client.ui.widget.TitleSquare utilities = addRenderableWidget(new com.flintclient.client.ui.widget.TitleSquare(
			Component.translatable("flintclient.menu.utilities"), "nav_utilities", () -> 0, () -> minecraft.gui.setScreen(new UtilitiesScreen(this))));
		utilities.tooltip(Component.translatable("flintclient.menu.utilities.tooltip"));
		utilities.dot(() -> com.flintclient.client.module.news.WhatsNewSeen.unseen() || UtilitiesScreen.dailyReady());
		layout.topIcons = List.of(utilities);
		account = addRenderableWidget(new AccountPill(Component.translatable("flintclient.account.open", minecraft.getUser().getName()),
			() -> accountOpen, this::toggleAccount));
		account.tooltip(Component.translatable("flintclient.account.tooltip"));

		// Quick Play: one shortcut per pinned server; none pinned, no rail.
		List<QuickPlay.Entry> pinned = pins();
		for (QuickPlay.Entry pin : pinned) {
			ServerSlot slot = addRenderableWidget(new ServerSlot(pin, iconIds.get(QuickPlay.key(pin.address())), this::joinShortcut));
			slot.active = multiplayerBlocked == null;
			if (multiplayerBlocked != null) {
				slot.tooltip(multiplayerBlocked);
			}
			slots.add(slot);
		}
		layout.slots = slots;

		// Other mods' title buttons join the row of squares.
		try {
			addExternals();
		} catch (RuntimeException | LinkageError e) {
			// Other mods' buttons are extras: the menu stands without them.
			FlintClient.LOGGER.warn("Flint: other mods' main menu buttons are left out", e);
		}

		// The version, once, in the bottom-left corner as vanilla sets it: Flint, then Minecraft and what it runs on
		// (the loader on the lines that run Fabric; 1.8.9 says only its version).
		String flintLine = Component.translatable("flintclient.menu.version.flint", FlintInfo.flintVersion()).getString();
		String minecraftLine = Component.translatable("flintclient.menu.version.minecraft", FlintInfo.minecraftVersion()).getString();
		footer.set(flintLine);
		footer2.set(minecraftLine);
		footerOne.set(flintLine + " · " + minecraftLine);
		// Minecraft's own copyright line in the player's language where the game has it (1.8.9 has no key: its English line).
		String credits = Component.translatable("title.credits").getString();
		copyright.set(credits.isEmpty() || "title.credits".equals(credits) ? "Copyright Mojang AB. Do not distribute!" : credits);
		layout.footer = footer;
		layout.footer2 = footer2;
		layout.footerOne = footerOne;
		layout.copyright = copyright;
		layout.footerLine = com.flintclient.client.ui.kit.ds.DsType.lineHeight(com.flintclient.client.ui.widget.TitleSkin.CORNER_TEXT) + 1;
		layout.account = account;
		layout.apply(width, height);
		laidOutX = account.getX();
		laidOutY = account.getY();
		placeEssentialAnchors();
		toastTop = (int) Math.ceil((layout.topBarBottom + 4) * MenuLayout.pixels() / (double) com.flintclient.client.platform.Frame.windowGuiRatio());
		placeAccountCard();
		showAccountRows(accountOpen);
		if (openedAt == 0) {
			openedAt = Util.getMillis();
		}
		refreshFriendRequests();
		ServerShortcuts.refresh(pinned);

		storeTitle.set(Component.translatable("flintclient.store.dialog.title").getString());
		storeBodyText = new Paragraph(com.flintclient.client.ui.kit.ds.DsType.LABEL, Component.translatable("flintclient.store.dialog.body").getString());
		storeClose = addRenderableWidget(new MenuButton(Component.translatable("flintclient.store.dialog.close"), (com.flintclient.client.render.Icon) null, MenuButton.Style.NEUTRAL,
			this::closeStore));
		storeVisit = addRenderableWidget(new MenuButton(Component.translatable("flintclient.store.dialog.open"), (com.flintclient.client.render.Icon) null, MenuButton.Style.ACCENT,
			this::visitStore));
		placeStoreDialog();
		WidgetVisibility.set(storeClose, storeOpen);
		WidgetVisibility.set(storeVisit, storeOpen);
	}

	/** Other mods' title-screen buttons ({@link ExternalButtons}), as squares after Flint's own. */
	private void addExternals() {
		if (externals == null) {
			Window window = minecraft.getWindow();
			externals = ExternalButtons.find(window.getGuiScaledWidth(), window.getGuiScaledHeight());
		}
		List<com.flintclient.client.ui.widget.FlintButton> row = new ArrayList<>(layout.squares);
		for (ExternalButtons.Entry entry : externals) {
			ExternalButtons.Icon icon = entry.icon();
			row.add(addRenderableWidget(new ExternalButton(entry.name(), icon == null ? null : icon.texture(), icon == null ? 0 : icon.width(),
				icon == null ? 0 : icon.height(), entry::press)));
		}
		layout.squares = row;
	}

	/** Asks the Flint app for the partners (Partnered Servers' window reads them), so they are there when it opens. */
	private void followFeeds() {
		feeds.version(FlintInfo.minecraftVersion());
		feeds.want(MenuFeeds.Feed.PARTNERS, null, System.currentTimeMillis());
		feeds.tick();
	}

	/**
	 * Controls other mods put on this screen through Fabric API's screen events (meant for Minecraft's title screen, which this
	 * replaces): never drawn here, so they would take clicks unseen. They are taken off; their mod's buttons are on this menu
	 * as {@link ExternalButton}s, found on Minecraft's own title screen.
	 */
	private void dropForeignWidgets() {
		// Another mod moved the menu's widgets after it laid them out (Mod Menu 4 on 1.19.x shifts a title screen's buttons
		// up to make room for its own): put them back.
		boolean moved = account != null && (account.getX() != laidOutX || account.getY() != laidOutY);
		boolean any = false;
		for (var child : children()) {
			any |= !(child instanceof FlintButton) && !com.flintclient.client.thirdparty.EssentialMenus.isAnchor(child);
		}
		if (any) {
			// A copy: the list changes as they go (each engine's own element type, so this reads the same on every line).
			for (var child : List.copyOf(children())) {
				if (!(child instanceof FlintButton) && !com.flintclient.client.thirdparty.EssentialMenus.isAnchor(child)) {
					removeWidget(child);
				}
			}
		}
		if (moved) {
			layout.apply(width, height);
			laidOutX = account.getX();
			laidOutY = account.getY();
			placeEssentialAnchors();
			com.flintclient.client.thirdparty.EssentialMenus.relayout(this);
		}
	}

	/** Essential's stand-ins of Minecraft's Singleplayer, Multiplayer and Quit, over this menu's own (EssentialMenus). */
	private final List<AbstractWidget> essentialAnchors = new ArrayList<>();

	/**
	 * With Essential in the game: invisible stand-ins of Minecraft's Singleplayer, Multiplayer and Quit buttons over this
	 * menu's own, in GUI units, which Essential lays its menu out against (EssentialMenus#anchor). Without Essential nothing.
	 */
	private void placeEssentialAnchors() {
		for (AbstractWidget old : essentialAnchors) {
			removeWidget(old);
		}
		essentialAnchors.clear();
		if (!com.flintclient.client.thirdparty.EssentialMenus.present() || layout.column.size() < 2 || layout.quit == null) {
			return;
		}
		float k = MenuLayout.pixels() / com.flintclient.client.platform.Frame.windowGuiRatio();
		anchorOver(com.flintclient.client.thirdparty.EssentialMenus.SINGLEPLAYER, layout.column.get(0), k);
		anchorOver(com.flintclient.client.thirdparty.EssentialMenus.MULTIPLAYER, layout.column.get(1), k);
		anchorOver(com.flintclient.client.thirdparty.EssentialMenus.QUIT, layout.quit, k);
	}

	private void anchorOver(String key, AbstractWidget over, float k) {
		Object made = com.flintclient.client.thirdparty.EssentialMenus.anchor(key, over.getX() * k, over.getY() * k, over.getWidth() * k,
			over.getHeight() * k);
		if (made instanceof AbstractWidget anchor) {
			essentialAnchors.add(addWidget(anchor));
		}
	}

	/** The pinned servers (with servers.dat read once per visit for their current names and icons). */
	private List<QuickPlay.Entry> pins() {
		if (pins == null) {
			ServerList saved = ServerShortcuts.savedServers();
			pins = ServerShortcuts.pins(saved);
			loadIcons(saved, pins);
		}
		return pins;
	}

	/** Each pinned server's saved icon as a texture (a broken icon just means the monogram). */
	private void loadIcons(ServerList saved, List<QuickPlay.Entry> pinned) {
		freeIcons();
		for (QuickPlay.Entry pin : pinned) {
			ServerData data = saved.get(pin.address());
			byte[] bytes = data == null ? null : data.getIconBytes();
			if (bytes == null) {
				continue;
			}
			try {
				FaviconTexture texture = FaviconTexture.forServer(minecraft.getTextureManager(), pin.address());
				texture.upload(NativeImage.read(bytes));
				icons.put(QuickPlay.key(pin.address()), texture);
				iconIds.put(QuickPlay.key(pin.address()), texture.textureLocation());
			} catch (Throwable broken) {
				// Minecraft's server list drops a broken icon the same way.
			}
		}
	}

	private void freeIcons() {
		for (FaviconTexture texture : icons.values()) {
			texture.close();
		}
		icons.clear();
		iconIds.clear();
	}

	// ---------- the menu switch ----------

	private static final int ROW_GAP = 1;

	/** Vanilla from the switch: Minecraft's title screen is shown at once, this menu dissolving over it. */
	private void leaveForVanilla() {
		closeAccount();
		if (storeOpen) {
			closeStore();
		}
		MenuBlend.toVanilla(this);
	}

	// ---------- the account card ----------

	/** The account card (design 52): 488 px wide at GUI 2, its rows 4 units in from its sides, its words 10. */
	private static final int CARD_W = 244;
	/**
	 * The account card is laid out in card units, the design's px / 2 (design 52 is drawn at 1920x1080), and drawn at
	 * this much of a menu unit: at 1080p a title unit is 2 px (MenuLayout.pixels), the design's card unit. It
	 * grows and shrinks with the rest of the menu at other window sizes. Its controls take the pointer in menu units and draw
	 * themselves at their card size ({@link FlintButton#drawScale}).
	 */
	private static final float CARD_SCALE = 1.0F;
	/** Between the account pill and the card, in card units (18 px in the design). */
	private static final float CARD_DROP = 9.0F;
	private static final int CARD_PAD = 4;
	private static final int CARD_INSET = 10;
	private static final int HEADING_H = 9;
	private static int cardFill() {
		return com.flintclient.client.ui.kit.ds.DsTheme.SURFACE_1;
	}
	/** The card's corner radius (the dropdown's too): a step rounder than its rows' ({@link CardRow#RADIUS}). */
	private static final float CARD_RADIUS = 8.0F;
	private static final float NOTE_LINE = com.flintclient.client.ui.kit.ds.DsType.lineHeight(com.flintclient.client.ui.kit.ds.DsType.CAPTION);
	private static final int CHIP_GAP = 3;

	/** What a chip does on its row. */
	private enum ChipRole {
		/** An account's remove button (the bin), at the row's right. */
		TRASH,
		/** "Remove" in the row's "Remove from Flint?". */
		REMOVE,
		/** "Keep", beside it. */
		KEEP,
		/** Under the waiting sign-in's row: Copy link, then Cancel. */
		COPY,
		CANCEL,
		/** An account row's Switch (coming in with the row's hover), or an offline account's Use, before the bin. */
		SWITCH,
		/** The profile's buttons, under the name: Cosmetics, then Skin layers. */
		COSMETICS,
		SKIN_LAYERS,
		/** The links under Microsoft's sign-in: Add offline account at the left, Manage accounts at the right. */
		ADD_OFFLINE,
		MANAGE
	}

	/** A chip, the row it sits on (null for the profile's buttons and the links), and its part. */
	private record Chip(CardChip chip, @Nullable CardRow row, ChipRole role) {
	}

	/**
	 * QA tours: opens or closes the shown title screen's account card, as its pill does (1.8.9's driver can't press the title's
	 * own widgets). Says which, or that no Flint title is shown.
	 */
	public static String qaAccount() {
		if (!(com.flintclient.client.platform.HostScreen.current() instanceof FlintTitleScreen title)) {
			return "no Flint title shown";
		}
		title.toggleAccount();
		// As a click opens it: no keyboard focus ring (1.8.9 keeps "last input was a key" from the tour's earlier key presses).
		title.setFocused(null);
		return title.accountOpen ? "account card open" : "account card closed";
	}

	private void toggleAccount() {
		if (accountOpen) {
			closeAccount();
		} else {
			openAccount();
		}
	}

	private void openAccount() {
		accountOpen = true;
		accountRowsMillis = accountShown * OPEN_MILLIS;
		AccountSwitcher.clearError();
		AccountSwitcher.refresh();
		showAccountRows(true);
		if (!accountRows.isEmpty()) {
			setFocused(accountRows.get(0));
		}
	}

	private void closeAccount() {
		if (!accountOpen) {
			return;
		}
		accountOpen = false;
		AccountSwitcher.cardClosed();
		showAccountRows(false);
		setFocused(null);
	}

	/** The open card's rows and chips that take focus, in the screen's Tab order. */
	private List<FlintButton> accountFocusables() {
		List<FlintButton> card = new ArrayList<>();
		for (var child : children()) {
			if (child instanceof FlintButton button && WidgetVisibility.get(button) && (accountRows.contains(button) || isAccountChip(button))) {
				card.add(button);
			}
		}
		return card;
	}

	private boolean isAccountChip(FlintButton button) {
		for (Chip chip : accountChips) {
			if (chip.chip() == button) {
				return true;
			}
		}
		return false;
	}

	/** Puts the card's rows within reach (or out of it), and of its chips the ones that belong to the card now. */
	private void showAccountRows(boolean shown) {
		for (CardRow row : accountRows) {
			WidgetVisibility.set(row, shown);
		}
		for (Chip chip : accountChips) {
			WidgetVisibility.set(chip.chip(), shown && chip.chip().shown());
		}
	}

	/**
	 * The card's parts for what {@link AccountSwitcher} knows now (design 52): the profile's Cosmetics and Skin layers, the
	 * game's account (ticked), Flint's other accounts (click one, or its Switch, to switch; an offline one says Use; each with a
	 * bin when there is more than one), then Microsoft's sign-in button (or, while a sign-in waits, "Continue in your browser"
	 * with Copy link and Cancel), and under it Add offline account and Manage accounts (in the Flint app). Without Flint, the
	 * game's account and a note to open the app.
	 */
	private void buildAccountRows() {
		accountRows.clear();
		accountChips.clear();
		accountParts.clear();
		builtRevision = AccountSwitcher.revision();
		builtUser = minecraft.getUser().getName();
		AccountSwitcher.Reach reach = AccountSwitcher.reach();
		String current = AccountSwitcher.currentId();
		String switching = AccountSwitcher.switching();
		boolean busy = AccountSwitcher.busy();
		List<LauncherLink.Account> listed = reach == AccountSwitcher.Reach.READY ? AccountSwitcher.accounts() : List.of();
		String playingText = text("flintclient.account.playing");
		String microsoftKind = text("flintclient.account.kind.microsoft");
		String offlineKind = text("flintclient.account.kind.offline");
		profileMicrosoft = text("flintclient.account.microsoft");
		profileOffline = offlineKind;
		currentOffline = listed.stream().anyMatch(a -> a.uuid().equals(current) && a.offline());

		// The profile's buttons.
		String cosmetics = text("flintclient.account.cosmetics");
		String skinLayers = text("flintclient.account.skinLayers");
		accountChips.add(new Chip(CardChip.button(CardChip.Kind.OUTLINE, null, () -> cosmetics, () -> true,
			() -> {
				closeAccount();
				com.flintclient.client.ui.FlintScreens.openCosmetics(this);
			}), null, ChipRole.COSMETICS));
		accountChips.add(new Chip(CardChip.button(CardChip.Kind.OUTLINE, null, () -> skinLayers, () -> true,
			() -> {
				closeAccount();
				minecraft.gui.setScreen(new SkinCustomizationScreen(this, minecraft.options));
			}), null, ChipRole.SKIN_LAYERS));

		if (listed.stream().noneMatch(a -> a.uuid().equals(current))) {
			CardRow.Trail trail = reach == AccountSwitcher.Reach.LOADING ? CardRow.Trail.SPINNER : CardRow.Trail.CHECK;
			accountRows.add(CardRow.account(current, builtUser, microsoftKind, () -> trail, this::closeAccount)
				.kind(CardRow.Mark.MICROSOFT, playingText));
		}
		boolean removable = listed.size() > 1;
		String switchText = text("flintclient.account.switch");
		for (LauncherLink.Account entry : listed) {
			boolean playing = entry.uuid().equals(current);
			boolean target = entry.uuid().equals(switching);
			String uuid = entry.uuid();
			String detail = target ? text("flintclient.account.switching") : entry.offline() ? offlineKind : microsoftKind;
			String ask = text("flintclient.account.remove.ask");
			String removingText = text("flintclient.account.removing");
			CardRow.Trail fixed = playing ? CardRow.Trail.CHECK : target ? CardRow.Trail.SPINNER : CardRow.Trail.NONE;
			Runnable pick = () -> {
				// While its row asks "Remove?", a click on the row keeps the account.
				if (uuid.equals(AccountSwitcher.confirming())) {
					AccountSwitcher.keep();
				} else {
					AccountSwitcher.switchTo(uuid);
				}
			};
			CardRow row = CardRow.account(uuid, entry.username(), detail,
				() -> uuid.equals(AccountSwitcher.removing()) ? CardRow.Trail.SPINNER : fixed, playing ? this::closeAccount : pick);
			row.kind(entry.offline() ? CardRow.Mark.OFFLINE : CardRow.Mark.MICROSOFT, playing ? playingText : null);
			row.detailFrom(() -> uuid.equals(AccountSwitcher.removing()) ? removingText : uuid.equals(AccountSwitcher.confirming()) ? ask : detail,
				() -> uuid.equals(AccountSwitcher.confirming()) || uuid.equals(AccountSwitcher.removing()));
			row.active = playing || !busy;
			accountRows.add(row);
			if (!playing) {
				// One verb on every other account, Microsoft or offline: a quiet "Switch" at rest, moving over for the bin on hover
				// (review 12-20: not "Use" on one row and a hover-only chip on the next).
				java.util.function.BooleanSupplier free = () -> !uuid.equals(AccountSwitcher.confirming()) && !uuid.equals(AccountSwitcher.removing())
					&& !target;
				CardChip action = CardChip.rowLink(() -> switchText, row, SWITCH_RIGHT + 2.0F - USE_RIGHT, free, pick);
				action.active = !busy;
				accountChips.add(new Chip(action, row, ChipRole.SWITCH));
				row.trailRoom(SWITCH_RIGHT + SWITCH_W + 2.0F);
			}
			if (removable && !playing) {
				addRemoveChips(row, uuid, entry.username());
			}
		}
		if (reach == AccountSwitcher.Reach.READY) {
			CardRow signIn;
			if (AccountSwitcher.adding()) {
				signIn = CardRow.microsoft(Component.translatable("flintclient.account.adding.narration"), text("flintclient.account.adding"),
					text("flintclient.account.adding.detail"), () -> CardRow.Trail.SPINNER, AccountSwitcher::openSignInPage);
				String copy = text("flintclient.account.copyLink");
				String copied = text("flintclient.account.copied");
				CardChip copyChip = CardChip.label(CardChip.Kind.NEUTRAL, null, () -> AccountSwitcher.linkCopied() ? copied : copy,
					AccountSwitcher::adding, AccountSwitcher::copySignInLink);
				copyChip.active = AccountSwitcher.signInUrl() != null;
				String cancel = text("flintclient.account.cancel");
				CardChip cancelChip = CardChip.label(CardChip.Kind.NEUTRAL, null, () -> cancel, AccountSwitcher::adding, AccountSwitcher::cancelAdd);
				accountChips.add(new Chip(copyChip, signIn, ChipRole.COPY));
				accountChips.add(new Chip(cancelChip, signIn, ChipRole.CANCEL));
			} else {
				// Microsoft's own sign-in button: its four-colour logo, its words, its dark style.
				signIn = CardRow.microsoft(Component.translatable("flintclient.account.signIn.narration"), text("flintclient.account.signIn"),
					null, () -> CardRow.Trail.NONE, AccountSwitcher::add);
				signIn.active = switching == null && AccountSwitcher.removing() == null;
			}
			accountRows.add(signIn);
		}
		if (reach != AccountSwitcher.Reach.NO_APP) {
			// Both open the Flint app on Settings → Accounts (the offline name is typed there, checked as Minecraft checks one).
			String addOffline = text("flintclient.account.addOffline");
			String manage = text("flintclient.account.manage");
			accountChips.add(new Chip(CardChip.button(CardChip.Kind.LINK, null, () -> addOffline,
				() -> true, () -> AccountSwitcher.showInApp(true)), null, ChipRole.ADD_OFFLINE));
			accountChips.add(new Chip(CardChip.button(CardChip.Kind.LINK, null, () -> manage,
				() -> true, () -> AccountSwitcher.showInApp(false)), null, ChipRole.MANAGE));
		}
		// Chips first: a click on one reaches it before the row under it.
		for (Chip chip : accountChips) {
			addRenderableWidget(chip.chip());
		}
		for (CardRow row : accountRows) {
			addRenderableWidget(row);
			row.surface(cardFill());
		}
		accountParts.addAll(accountRows);
		for (Chip chip : accountChips) {
			accountParts.add(chip.chip());
		}
		String error = AccountSwitcher.error();
		noteIsError = error != null;
		accountNote = error != null ? new Paragraph(com.flintclient.client.ui.kit.ds.DsType.CAPTION, error)
			: reach == AccountSwitcher.Reach.NO_APP ? new Paragraph(com.flintclient.client.ui.kit.ds.DsType.CAPTION, text("flintclient.account.noApp")) : null;
		accountHeading.set(text("flintclient.account.heading"));
	}

	/** An account row's Switch: its right edge this far in from the row's, and its width (96 px at GUI 2). */
	private static final float SWITCH_RIGHT = 26.5F;
	private static final float SWITCH_W = 48.0F;
	/** An offline account's Use, at rest: its words end this far in from the row's right (27 px at GUI 2). */
	private static final float USE_RIGHT = 13.5F;

	/**
	 * An account row's remove button (the bin, coming in as the pointer reaches the row) and its "Remove from Flint?" answer
	 * (Remove, Keep). The game's own account has none: it can't be removed while it plays.
	 */
	private void addRemoveChips(CardRow row, String uuid, String name) {
		CardChip trash = CardChip.icon(Component.translatable("flintclient.account.remove.narration", name), Icon.TRASH, row,
			() -> !uuid.equals(AccountSwitcher.confirming()) && AccountSwitcher.removing() == null, () -> AccountSwitcher.confirmRemove(uuid));
		trash.tooltip(Component.translatable("flintclient.account.remove.tooltip"));
		accountChips.add(new Chip(trash, row, ChipRole.TRASH));
		String remove = text("flintclient.account.remove");
		String keep = text("flintclient.account.keep");
		CardChip removeChip = CardChip.label(CardChip.Kind.DANGER, null, () -> remove, () -> uuid.equals(AccountSwitcher.confirming()),
			() -> AccountSwitcher.remove(uuid));
		CardChip keepChip = CardChip.label(CardChip.Kind.NEUTRAL, null, () -> keep, () -> uuid.equals(AccountSwitcher.confirming()),
			AccountSwitcher::keep);
		accountChips.add(new Chip(removeChip, row, ChipRole.REMOVE));
		accountChips.add(new Chip(keepChip, row, ChipRole.KEEP));
	}

	private static String text(String key) {
		return Component.translatable(key).getString();
	}

	/**
	 * Under the account pill, kept inside the screen's right margin (design 52, in card units, {@link #CARD_SCALE}): the profile
	 * (its studio 75 x 102 at 12 in, its buttons under the words), a line, "Minecraft accounts", the accounts (28 each), a note, a
	 * line, Microsoft's sign-in (and, while it waits, its chips), and the links under it. Each chip is placed on (or under) its
	 * row. Lines drawn on the card meet the controls: their places are snapped to the menu's whole units as the controls' are.
	 */
	private void placeAccountCard() {
		placeAccountCard(false);
		if (popY + popH > height - 4) {
			// A short window (854 x 480 with several accounts): the same words at the same size, closer together, so the card's
			// last row (Add offline account, Manage accounts) stays on the screen.
			placeAccountCard(true);
		}
	}

	private void placeAccountCard(boolean compact) {
		popW = Math.max(1, menuUnits(Math.min(CARD_W, (width - 8) / CARD_SCALE)));
		int right = Math.max(account.getX() + account.getWidth(), layout.topIcons.isEmpty() ? width - 8
			: layout.topIcons.get(layout.topIcons.size() - 1).getX() + layout.topIcons.get(layout.topIcons.size() - 1).getWidth());
		popX = Math.max(4, Math.min(account.getX(), right - popW));
		popY = account.getY() + account.getHeight() + menuUnits(CARD_DROP);
		float x0 = popX / CARD_SCALE;
		float y0 = popY / CARD_SCALE;
		float w = popW / CARD_SCALE;
		Canvas m = Canvas.measuring(MenuLayout.pixels() * CARD_SCALE);
		profileY = snap(y0 + (compact ? 8.0F : 12.0F));
		separatorY = snap(profileY + com.flintclient.client.ui.widget.AccountProfile.STUDIO_H + (compact ? 6.0F : 9.0F));
		headingY = separatorY + (compact ? 5.0F : 7.0F);
		float y = separatorY + (compact ? 16.0F : 20.0F);
		int actions = AccountSwitcher.reach() == AccountSwitcher.Reach.READY ? 1 : 0;
		int accounts = accountRows.size() - actions;
		float rowH = compact ? CardRow.ACCOUNT - 4.0F : CardRow.ACCOUNT;
		for (int i = 0; i < accounts; i++) {
			placeOnCard(accountRows.get(i), x0 + CARD_PAD, y, w - 2 * CARD_PAD, rowH);
			y += rowH;
		}
		if (accountNote != null) {
			int lines = accountNote.lines(m, m.px(w - 2 * CARD_INSET)).size();
			noteY = y + 3.0F;
			y = noteY + lines * NOTE_LINE + 1.0F;
		}
		// Without Flint (no sign-in, no links) the card ends under its note.
		boolean links = accountChips.stream().anyMatch(chip -> chip.role() == ChipRole.MANAGE);
		if (actions == 0 && !links) {
			signInLineY = -1;
			chipsLineY = -1;
			popH = Math.max(1, menuUnits(y + 10.0F) - popY);
			placeChips(m, x0, w, y);
			return;
		}
		signInLineY = snap(y + (compact ? 3.0F : 4.0F));
		y = signInLineY + (compact ? 6.0F : 8.0F);
		chipsLineY = -1;
		if (actions == 1) {
			CardRow signIn = accountRows.get(accounts);
			int h = AccountSwitcher.adding() ? CardRow.SIGN_IN_TALL : CardRow.SIGN_IN;
			placeOnCard(signIn, x0 + 8, y, w - 16, h);
			y += h;
			if (AccountSwitcher.adding()) {
				chipsLineY = y + 4.0F;
				y = chipsLineY + CardChip.HEIGHT;
			}
		}
		float linksMiddle = y + 13.0F;
		popH = menuUnits(linksMiddle + 16.0F) - popY;
		placeChips(m, x0, w, linksMiddle);
	}

	/** Card units to the menu's whole units. */
	private static int menuUnits(float cardUnits) {
		return Math.round(cardUnits * CARD_SCALE);
	}

	/** A place in card units moved onto the menu's whole units (where the controls are laid out). */
	private static float snap(float cardUnits) {
		return menuUnits(cardUnits) / CARD_SCALE;
	}

	/** A control at ({@code x}, {@code y}) and {@code w} x {@code h} card units: its rectangle in menu units, drawn at its card size. */
	private static void placeOnCard(FlintButton control, float x, float y, float w, float h) {
		int left = menuUnits(x);
		int top = menuUnits(y);
		control.setRectangle(Math.max(1, menuUnits(x + w) - left), Math.max(1, menuUnits(y + h) - top), left, top);
		control.drawScale(CARD_SCALE);
	}

	private void placeChips(Canvas m, float x0, float w, float linksMiddle) {
		float buttonX = x0 + 12 + com.flintclient.client.ui.widget.AccountProfile.INFO_X;
		float buttonY = profileY + com.flintclient.client.ui.widget.AccountProfile.BUTTONS_Y;
		// Cosmetics and Skin layers share the room right of the skin, up to the card's inner edge (where Manage accounts ends):
		// at their own widths when they fit, otherwise both give up some of their side padding so neither sticks out of the card.
		float cosmeticsW = 0;
		float skinW = 0;
		for (Chip chip : accountChips) {
			if (chip.role() == ChipRole.COSMETICS) {
				cosmeticsW = chip.chip().preferredWidth(m);
			} else if (chip.role() == ChipRole.SKIN_LAYERS) {
				skinW = chip.chip().preferredWidth(m);
			}
		}
		float buttonRoom = x0 + w - 12 - buttonX - 4;
		if (cosmeticsW + skinW > buttonRoom && cosmeticsW + skinW > 0) {
			float share = Math.max(0, buttonRoom) / (cosmeticsW + skinW);
			cosmeticsW = (float) Math.floor(cosmeticsW * share);
			skinW = Math.max(0, buttonRoom) - cosmeticsW;
		}
		for (Chip chip : accountChips) {
			CardChip c = chip.chip();
			CardRow row = chip.row();
			float rowRight = row == null ? 0 : (row.getX() + row.getWidth()) / CARD_SCALE;
			float middle = row == null ? 0 : (row.getY() + row.getHeight() / 2.0F) / CARD_SCALE;
			switch (chip.role()) {
				case COSMETICS -> {
					placeOnCard(c, buttonX, buttonY, cosmeticsW, CardChip.BUTTON_HEIGHT);
					buttonX += cosmeticsW + 4;
				}
				case SKIN_LAYERS -> placeOnCard(c, buttonX, buttonY, skinW, CardChip.BUTTON_HEIGHT);
				case ADD_OFFLINE -> placeOnCard(c, x0 + 12, linksMiddle - CardChip.LINK_HEIGHT / 2.0F, c.preferredWidth(m), CardChip.LINK_HEIGHT);
				case MANAGE -> {
					int pw = c.preferredWidth(m);
					placeOnCard(c, x0 + w - 12 - pw, linksMiddle - CardChip.LINK_HEIGHT / 2.0F, pw, CardChip.LINK_HEIGHT);
				}
				case SWITCH -> {
					// Before the bin: the design's Switch (96 x 35 px), or Use, its right edge where Switch's is.
					float sw = Math.max(SWITCH_W, c.preferredWidth(m));
					placeOnCard(c, rowRight - SWITCH_RIGHT - sw, middle - CardChip.BUTTON_HEIGHT / 2.0F, sw, CardChip.BUTTON_HEIGHT);
				}
				case TRASH -> placeOnCard(c, rowRight - 20, middle - CardChip.ICON_SIZE / 2.0F, CardChip.ICON_SIZE, CardChip.ICON_SIZE);
				case REMOVE -> {
					int pw = c.preferredWidth(m);
					placeOnCard(c, rowRight - 6 - pw, middle - CardChip.HEIGHT / 2.0F, pw, CardChip.HEIGHT);
				}
				case KEEP -> {
					Chip remove = accountChips.stream().filter(o -> o.row() == row && o.role() == ChipRole.REMOVE).findFirst().orElseThrow();
					int pw = c.preferredWidth(m);
					placeOnCard(c, remove.chip().getX() / CARD_SCALE - CHIP_GAP - pw, middle - CardChip.HEIGHT / 2.0F, pw, CardChip.HEIGHT);
				}
				case COPY, CANCEL -> {
					// Side by side under the waiting sign-in, sharing its width.
					float inner = w - 16;
					float cw = (inner - CHIP_GAP) / 2.0F;
					float x = chip.role() == ChipRole.COPY ? x0 + 8 : x0 + 8 + cw + CHIP_GAP;
					placeOnCard(c, x, Math.max(0, chipsLineY), chip.role() == ChipRole.COPY ? cw : inner - cw - CHIP_GAP, CardChip.HEIGHT);
				}
			}
		}
	}

	private boolean onAccountCard(double x, double y) {
		return x >= popX && x < popX + popW && y >= popY && y < popY + popH;
	}

	/** The card's state changed (a list from Flint, a switch begun or done, a sign-in): its rows are made again. */
	private void syncAccountCard() {
		if (AccountSwitcher.revision() != builtRevision || !minecraft.getUser().getName().equals(builtUser)) {
			boolean refocus = getFocused() instanceof CardRow || getFocused() instanceof CardChip;
			rebuildWidgets();
			if (refocus && accountOpen && !accountRows.isEmpty()) {
				setFocused(accountRows.get(0));
			}
		}
	}

	// ---------- the dropdown and the card: drawing ----------

	/** Moves {@code shown} towards open or closed at a constant rate (eased when drawn): {@link #OPEN_MILLIS} in, {@link #CLOSE_MILLIS} out. */
	private static float step(float shown, boolean open) {
		return Motion.toward(shown, open ? 1.0F : 0.0F, open ? OPEN_MILLIS : CLOSE_MILLIS);
	}

	/**
	 * A popover under a top-bar pill, on its own layer over the menu (which doesn't dim). Opening, it grows from 94 % out of
	 * the pill's corner ({@code anchorX}, {@code anchorY}), drops 3 units into place and fades in, eased out over
	 * {@link #OPEN_MILLIS}; its rows follow one after another ({@link #STAGGER_MILLIS} apart), each fading and settling 2 units.
	 * Closing, the whole card goes at once, quicker. {@code parts} (rows, then chips) are drawn inside it; a chip only while it
	 * is part of the card. {@code extra} draws the card's own text. Everything runs on frame time, the same at any frame rate.
	 */
	private void paintPopover(GuiGraphicsExtractor graphics, float shown, float rowsMillis, boolean open, int x0, int y0, int w0, int h0,
		float anchorX, float anchorY, List<? extends FlintButton> parts, int mouseX, int mouseY, float partialTick,
		java.util.function.@Nullable Consumer<Canvas> extra) {
		float t = Motion.easeOut(shown);
		graphics.nextStratum();
		Canvas c = Canvas.begin(Frame.of(graphics));
		try {
			int x = c.px(x0);
			int y = c.px(y0);
			int w = c.px(w0);
			int h = c.px(h0);
			c.pushOffset(0, -Math.round((1.0F - t) * c.px(3.0F)));
			c.pushZoom((open ? 0.94F : 0.97F) + (open ? 0.06F : 0.03F) * t, c.px(anchorX), c.px(anchorY));
			c.setOpacity(t);
			int border = Math.max(1, Math.round(c.scale() / 4.0F));
			int radius = c.px(CARD_RADIUS * CARD_SCALE);
			// A soft shadow, then the card.
			for (int i = 3; i >= 1; i--) {
				int spread = c.px(1.2F * i);
				c.roundRect(x - spread, y - spread + c.px(1.5F), w + 2 * spread, h + 2 * spread, radius + spread, 0x14000000);
			}
			c.panel(x, y, w, h, radius, border, com.flintclient.client.ui.kit.ds.DsTheme.LINE_STRONG, cardFill());
			if (extra != null) {
				extra.accept(c);
			}
			// The parts draw inside this frame, so they fade and move with the card; they take the pointer only once it's open.
			int mx = open && shown >= 1.0F ? mouseX : -1;
			int my = open && shown >= 1.0F ? mouseY : -1;
			// A tall card (the account card's profile and rows) staggers over at most eight steps, so its foot never lags.
			float rowHeight = Math.max(CardRow.TALL + ROW_GAP, h0 / 8.0F);
			for (FlintButton part : parts) {
				if (part instanceof CardChip chip && !chip.shown()) {
					continue;
				}
				// Each row (and its chips) comes in a little after the one above it.
				float delay = Math.max(0, part.getY() - y0) / rowHeight * STAGGER_MILLIS;
				float rowT = open ? Motion.easeOut((rowsMillis - delay) / ROW_MILLIS) : 1.0F;
				if (rowT <= 0.0F) {
					continue;
				}
				c.setOpacity(t * rowT);
				int settle = Math.round((1.0F - rowT) * c.px(2.0F));
				c.pushOffset(0, settle);
				// While closing, the parts are already out of reach (hidden), but still drawn as the card fades away.
				boolean hidden = !WidgetVisibility.get(part);
				if (hidden) {
					WidgetVisibility.set(part, true);
				}
				try {
					com.flintclient.client.compat.Widgets.draw(part, graphics, mx, my, partialTick);
				} finally {
					if (hidden) {
						WidgetVisibility.set(part, false);
					}
					c.popOffset();
				}
			}
			c.setOpacity(1.0F);
			c.popOffset();
			c.popOffset();
		} finally {
			c.end();
		}
	}

	private void paintAccountCard(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		accountShown = step(accountShown, accountOpen);
		accountRowsMillis = accountOpen ? accountRowsMillis + Motion.frameSeconds() * 1000.0F : Float.MAX_VALUE;
		if (accountShown <= 0.0F) {
			return;
		}
		if (accountOpen) {
			// A chip comes and goes with the card's state (Remove? asked, a sign-in waiting) without the card being made again.
			for (Chip chip : accountChips) {
				WidgetVisibility.set(chip.chip(), chip.chip().shown());
			}
		}
		if (cardOverStack()) {
			// A short window (review 12-21 P2): the open card comes down over the stack, so the menu behind it steps back under a
			// flat dim (no blur, no glow) rather than show half-cut controls beside it.
			graphics.nextStratum();
			Canvas dim = Canvas.begin(Frame.of(graphics));
			try {
				dim.fill(0, 0, dim.px(width + 1), dim.px(height + 1), com.flintclient.client.ui.kit.ds.DsTheme.alpha(0xFF000000, 0.45F * Motion.easeOut(accountShown)));
			} finally {
				dim.end();
			}
		}
		// It grows out of the pill's lower-left corner (inside the card, which may sit further left near the screen's edge).
		float anchorX = Math.clamp(account.getX(), popX, popX + popW);
		paintPopover(graphics, accountShown, accountRowsMillis, accountOpen, popX, popY, popW, popH, anchorX, popY, accountParts,
			mouseX, mouseY, partialTick, menu -> {
				Canvas c = Canvas.beginAtGuiScale(menu.frame(), menu.unitScale() * CARD_SCALE);
				try {
					paintAccountCardText(c);
				} finally {
					c.end();
				}
			});
	}

	/**
	 * The card's own drawing, in card units: the profile (the player only once the card stands still: Minecraft's renderer
	 * doesn't follow its growing; the badge and the name, Playing now, the kind of account and the cape worn), the line under
	 * it and "Minecraft accounts", a note, and the line over Microsoft's sign-in.
	 */
	private void paintAccountCardText(Canvas c) {
		float x0 = popX / CARD_SCALE;
		float w = popW / CARD_SCALE;
		String capeName = com.flintclient.client.control.rshift.WornLook.capeName();
		if (!java.util.Objects.equals(capeName, shownCape)) {
			shownCape = capeName;
			shownCapeLine = capeName == null ? null : Component.translatable("flintclient.account.cape", capeName).getString();
		}
		boolean still = accountOpen && accountShown >= 1.0F;
		profile.paint(c, x0 + 12, profileY, x0 + w - 12, builtUser, currentOffline,
			currentOffline ? profileOffline : profileMicrosoft, shownCapeLine, still);
		int line = Math.max(1, Math.round(c.scale() / 4.0F));
		int left = c.px(x0 + CARD_INSET - 1);
		int right = c.px(x0 + w - CARD_INSET + 1);
		c.fill(left, c.px(separatorY), right, c.px(separatorY) + line, com.flintclient.client.ui.kit.ds.DsTheme.LINE);
		c.text(accountHeading, c.px(x0 + CARD_INSET), c.baselineFor(accountHeading, c.px(headingY + HEADING_H / 2.0F)),
			com.flintclient.client.ui.kit.ds.DsTheme.TEXT_2);
		if (accountNote != null) {
			int inner = c.px(w - 2 * CARD_INSET);
			int ink = noteIsError ? com.flintclient.client.ui.kit.ds.DsTheme.DANGER : com.flintclient.client.ui.kit.ds.DsTheme.TEXT_2;
			List<TextLine> lines = accountNote.lines(c, inner);
			for (int i = 0; i < lines.size(); i++) {
				TextLine text = lines.get(i);
				c.text(text, c.px(x0 + CARD_INSET), c.baselineFor(text, c.px(noteY + NOTE_LINE * (i + 0.5F))), ink);
			}
		}
		if (signInLineY >= 0) {
			c.fill(left, c.px(signInLineY), right, c.px(signInLineY) + line, com.flintclient.client.ui.kit.ds.DsTheme.LINE);
		}
	}

	// ---------- the Store dialog ----------

	/** STORE: the in-game Flint Store (ui/FlintScreens, the one way in from every screen). */
	private void openStore() {
		com.flintclient.client.ui.FlintScreens.openStore(this);
	}

	private void closeStore() {
		storeOpen = false;
		WidgetVisibility.set(storeClose, false);
		WidgetVisibility.set(storeVisit, false);
		setFocused(null);
	}

	/** The Flint Store (the launcher's, from its handoff), after Minecraft's link confirmation, which comes back here. */
	private void visitStore() {
		closeStore();
		String store = com.flintclient.client.control.store.StoreEndpoint.DEFAULT_BASE;
		try {
			com.flintclient.client.control.store.StoreHandoff handoff = new com.flintclient.client.control.store.StoreHandoff(minecraft.gameDirectory.toPath());
			handoff.poll();
			store = handoff.endpoint().origin();
		} catch (RuntimeException e) {
			// The built-in Store, as the game's capes use without a handoff.
		}
		net.minecraft.client.gui.screens.ConfirmLinkScreen.confirmLinkNow(this, java.net.URI.create(store));
	}

	/** A small card in the middle of the screen, Close and Open Store side by side at its foot. */
	private void placeStoreDialog() {
		cardW = Math.min(170, width - 24);
		cardH = 78;
		cardX = (width - cardW) / 2;
		cardY = (height - cardH) / 2;
		int buttonW = Math.min(70, (cardW - 24) / 2);
		int left = (width - 2 * buttonW - 6) / 2;
		storeClose.setRectangle(buttonW, 15, left, cardY + cardH - 15 - 9);
		storeVisit.setRectangle(buttonW, 15, left + buttonW + 6, cardY + cardH - 15 - 9);
	}

	private MenuButton addColumnButton(Component label, Icon icon, MenuButton.Style style, Runnable action) {
		MenuButton button = addRenderableWidget(new MenuButton(label, icon, style, action));
		layout.column.add(button);
		return button;
	}

	@Override
	protected void rebuildWidgets() {
		layout.column.clear();
		super.rebuildWidgets();
	}

	@Override
	public void resize(int width, int height) {
		layout.column.clear();
		super.resize(width, height);
	}

	// ---------- actions ----------

	private void openSingleplayer() {
		if (minecraft.isDemo()) {
			DemoWorld.play(minecraft, this);
		} else {
			minecraft.gui.setScreen(new SelectWorldScreen(this));
		}
	}

	private void openMultiplayer() {
		minecraft.gui.setScreen(minecraft.options.skipMultiplayerWarning ? new JoinMultiplayerScreen(this) : new SafetyScreen(this));
	}

	private void openFriends() {
		minecraft.gui.setScreen(com.flintclient.client.control.rshift.FlintFriendsScreen.friends(this));
	}

	/** Joins a pinned server through Minecraft's own connection screen (its errors and timeouts included). */
	private void joinShortcut(QuickPlay.Entry slot) {
		if (!minecraft.options.skipMultiplayerWarning) {
			// The first multiplayer visit shows Minecraft's safety notice, as the Multiplayer button does.
			minecraft.gui.setScreen(new SafetyScreen(this));
			return;
		}
		ServerList saved = ServerShortcuts.savedServers();
		ServerData data = saved.get(slot.address());
		if (data == null) {
			data = new ServerData(slot.name(), slot.address(), ServerData.Type.OTHER);
		}
		ConnectScreen.startConnecting(this, minecraft, ServerAddress.parseString(slot.address()), data, false, null);
	}

	/** Flint Friends' count (requests waiting, unread messages), asked of the Flint app every 15 s while the menu is up. */
	private void refreshFriendRequests() {
		com.flintclient.client.module.social.FriendsClient client = com.flintclient.client.module.social.FriendsClient.get(
			com.flintclient.client.control.rshift.FlintFriendsScreen::playing);
		client.want();
		client.tick();
		friendRequests = client.badge();
	}

	// ---------- input ----------

	/** The Control Center key opens it over the menu (when that feature is on); closing it comes back here. */
	@Override
	public boolean keyPressed(KeyEvent event) {
		if (storeOpen) {
			// The dialog takes the keyboard: Escape closes it, Enter or Space press Close.
			if (event.isEscape()) {
				closeStore();
				return true;
			}
			if (event.isCycleFocus() || event.isLeft() || event.isRight()) {
				setFocused(getFocused() == storeVisit ? storeClose : storeVisit);
				return true;
			}
			if (getFocused() == storeVisit) {
				storeVisit.keyPressed(event);
			} else {
				storeClose.keyPressed(event);
			}
			return true;
		}
		if (event.isEscape() && accountOpen) {
			closeAccount();
			setFocused(account);
			return true;
		}
		if (accountOpen && event.isCycleFocus()) {
			// The open card keeps the keyboard, as clicks: Tab and Shift+Tab go round its rows and chips, never to the menu behind.
			List<FlintButton> card = accountFocusables();
			if (!card.isEmpty()) {
				int was = card.indexOf(getFocused());
				super.keyPressed(event);
				if (!card.contains(getFocused())) {
					setFocused(card.get(was == 0 ? card.size() - 1 : 0));
				}
				return true;
			}
		}
		if (ControlCenter.isOpenKey(event)) {
			ControlCenter.requestOpen(this);
			return true;
		}
		return super.keyPressed(event);
	}

	/** The same when the Control Center key is bound to a mouse button. */
	@Override
	public boolean mouseClicked(MouseButtonEvent guiEvent, boolean doubleClick) {
		MouseButtonEvent event = MenuLayout.toMenu(guiEvent);
		if (storeOpen) {
			// Only its buttons work while the dialog is up; a click outside the card closes it too.
			boolean onCard = event.x() >= cardX && event.x() < cardX + cardW && event.y() >= cardY && event.y() < cardY + cardH;
			if (storeClose.isMouseOver(event.x(), event.y())) {
				return storeClose.mouseClicked(event, doubleClick);
			}
			if (storeVisit.isMouseOver(event.x(), event.y())) {
				return storeVisit.mouseClicked(event, doubleClick);
			}
			if (!onCard) {
				closeStore();
			}
			return true;
		}
		if (accountOpen) {
			// The open card's rows work; a click anywhere else (its pill included) closes it and goes no further.
			if (onAccountCard(event.x(), event.y())) {
				return super.mouseClicked(event, doubleClick);
			}
			closeAccount();
			return true;
		}
		if (ControlCenter.isOpenKey(event)) {
			ControlCenter.requestOpen(this);
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		// In menu units (a local: the older lines' source rules rewrite the call on a plain name).
		MouseButtonEvent menuEvent = MenuLayout.toMenu(event);
		return super.mouseReleased(menuEvent);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		MouseButtonEvent menuEvent = MenuLayout.toMenu(event);
		double menuDx = MenuLayout.toMenu(dx);
		double menuDy = MenuLayout.toMenu(dy);
		return super.mouseDragged(menuEvent, menuDx, menuDy);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		return super.mouseScrolled(MenuLayout.toMenu(x), MenuLayout.toMenu(y), scrollX, scrollY);
	}

	@Override
	public void mouseMoved(double x, double y) {
		super.mouseMoved(MenuLayout.toMenu(x), MenuLayout.toMenu(y));
	}

	// ---------- lifecycle ----------

	@Override
	public void tick() {
		dropForeignWidgets();
		followFeeds();
		ServerShortcuts.tick();
		AccountSwitcher.tick();
		syncAccountCard();
		ticks++;
		refreshFriendRequests();
		// The Cosmetics window's pictures and animations load while the title screen shows, so it opens with them.
		com.flintclient.client.control.rshift.CosmeticShelf.warmUp();
		com.flintclient.client.control.rshift.CosmeticShelf.pumpShared();
	}

	// Gui.setScreen calls removed() on the screen being replaced, whatever replaces it (a page, a
	// connecting or world-loading screen, an overlay), and added() before init() on the one shown.
	@Override
	public void removed() {
		com.flintclient.client.thirdparty.EssentialMenus.detach(this);
		ServerShortcuts.stop();
		// Dissolving over Minecraft's title screen, it still draws its pinned servers' icons: they go when that is over.
		iconsKept = MenuBlend.leaving(this);
		if (!iconsKept) {
			freeIcons();
		}
		pins = null;
		storeOpen = false;
		storeShown = 0;
		accountOpen = false;
		accountShown = 0;
	}

	/** The blend away from this menu is over (or was cut short). */
	void ghostDone() {
		if (iconsKept && minecraft.gui.screen() != this) {
			iconsKept = false;
			freeIcons();
		}
	}

	@Override
	public void added() {
		// Coming in through the blend, the blend is its entrance.
		openedAt = MenuBlend.blendingIn() ? Util.getMillis() - ENTRANCE_MILLIS : 0;
		if (iconsKept) {
			iconsKept = false;
			freeIcons();
		}
		// Servers may have been pinned, edited or deleted while away.
		pins = null;
		// Flint's accounts, so the account card opens with them.
		AccountSwitcher.refresh();
	}

	// ---------- drawing ----------

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		// Coming back from Minecraft's title screen, it is drawn first, as it was, with this menu's artwork crossing its panorama
		// under its leaving words (one timeline, MenuSwitchCurve); this menu's words come in over it.
		boolean under = MenuBlend.paintVanillaUnder(graphics, this, partialTick);
		FlintFrame.begin(graphics);
		if (under && MenuBlend.artworkUnderGhost()) {
			return;
		}
		Canvas c = Canvas.beginAtGuiScale(Frame.of(graphics), MenuLayout.pixels());
		try {
			c.setOpacity(MenuBlend.flintScene());
			// The season's picture without its snowfall (owner 12-20); over the whole window (one unit past each edge).
			com.flintclient.client.season.SeasonScene.calm(true);
			try {
				Backdrop.paint(c, width, height, Backdrop.MENU);
			} finally {
				com.flintclient.client.season.SeasonScene.calm(false);
			}
		} finally {
			c.end();
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int guiMouseX, int guiMouseY, float partialTick) {
		// The Flint app's theme, if it changed: the menu's accent follows it. A new font (its font setting), or a layout made for
		// another scale than now (a resize the window system reported in two steps), lays the menu out again: on the title's own unit
		// (fit audit 12-22: on the pages' unit, windows narrower than about 1:1 were laid out again every frame).
		com.flintclient.client.control.ThemeSync.tick();
		if (laidOutFont != com.flintclient.client.render.UiFont.version() || MenuLayout.stale(this)) {
			laidOutFont = com.flintclient.client.render.UiFont.version();
			rebuildWidgets();
		}
		// Everything below draws in menu units, inside one frame at the menu's scale; nested canvases follow it.
		Canvas frame = Canvas.beginAtGuiScale(Frame.of(graphics), MenuLayout.pixels());
		try {
			drawMenu(graphics, (int) MenuLayout.toMenu(guiMouseX), (int) MenuLayout.toMenu(guiMouseY), partialTick);
		} catch (RuntimeException | LinkageError e) {
			fallBack(e);
		} finally {
			frame.end();
		}
	}

	/** The pending tooltip at the title's label size ({@link TitleTooltip}): above a control in the button stack, inside it. */
	private void drawTooltip(GuiGraphicsExtractor graphics) {
		int l = Integer.MAX_VALUE;
		int t = Integer.MAX_VALUE;
		int r = Integer.MIN_VALUE;
		int b = Integer.MIN_VALUE;
		for (int i = 0; i < layout.column.size(); i++) {
			com.flintclient.client.ui.widget.FlintButton w = layout.column.get(i);
			if (WidgetVisibility.get(w)) {
				l = Math.min(l, w.getX());
				t = Math.min(t, w.getY());
				r = Math.max(r, w.getX() + w.getWidth());
				b = Math.max(b, w.getY() + w.getHeight());
			}
		}
		for (int i = 0; i < 2; i++) {
			com.flintclient.client.ui.widget.FlintButton w = i == 0 ? layout.options : layout.quit;
			if (w != null && WidgetVisibility.get(w)) {
				l = Math.min(l, w.getX());
				t = Math.min(t, w.getY());
				r = Math.max(r, w.getX() + w.getWidth());
				b = Math.max(b, w.getY() + w.getHeight());
			}
		}
		TitleTooltip.draw(graphics, width, height, l, r, t, b);
	}

	private void drawMenu(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		dropForeignWidgets();
		if (openedAt == 0) {
			openedAt = Util.getMillis();
		}
		float entrance = Motion.reduced() ? 1.0F : Motion.easeOut((Util.getMillis() - openedAt) / (float) ENTRANCE_MILLIS);
		// Coming in over Minecraft's title screen (the menu switch, one move): everything but what both menus share fades in, in
		// place, once Minecraft's words have gone.
		paintContent(graphics, mouseX, mouseY, partialTick, entrance, MenuBlend.flintControlsShown(), true);

		boolean covered = storeOpen || accountOpen;
		if (!covered) {
			drawTooltip(graphics);
		} else {
			// The account pill stays lit under the pointer while its card is open, but its "Switch account" hint would sit on the
			// card's edge: only the card's own tooltips are shown over it.
			FlintTooltip.clearPending();
		}
		paintAccountCard(graphics, mouseX, mouseY, partialTick);
		if (accountOpen && !storeOpen) {
			// The card's own tooltips (why the game's account can't be removed), over the card.
			FlintTooltip.draw(graphics, width, height);
		}
		paintStoreDialog(graphics, mouseX, mouseY, partialTick);

		if (entrance < 1.0F) {
			// A short fade from the background colour; the controls are already live underneath.
			graphics.nextStratum();
			Canvas overlay = Canvas.begin(Frame.of(graphics));
			try {
				overlay.fill(0, 0, overlay.px(width + 1), overlay.px(height + 1), com.flintclient.client.ui.kit.ds.DsTheme.alpha(com.flintclient.client.ui.kit.ds.DsTheme.BG, 1.0F - entrance));
			} finally {
				overlay.end();
			}
		}
		MaskAtlas.get().endFrame();
	}

	/** What Minecraft's title screen also has, in the same place: the menu switch and the cards. */
	private boolean shared(FlintButton button) {
		return button == menuSwitch;
	}

	/**
	 * The logo, the version line, the Quick Play rail and the controls, all at {@code opacity} (a blend between the menus: one
	 * layer, in place; nothing at 0); with {@code sharedToo}, then what Minecraft's title screen has in the same place (the switch
	 * and the cards), sharp and in place. The popovers are drawn on their own.
	 */
	private void paintContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, float entrance, float opacity,
		boolean sharedToo) {
		// TitleScreen's own drawing (panorama, logo, splash) is skipped; only Flint's controls are drawn.
		// With the Store dialog or the account card up, the menu underneath doesn't react to the pointer.
		boolean covered = storeOpen || accountOpen;
		int mx = covered ? -1 : mouseX;
		int my = covered ? -1 : mouseY;
		Canvas c = Canvas.begin(Frame.of(graphics));
		float before = c.opacity();
		try {
			if (opacity > 0.0F) {
				c.setOpacity(before * opacity);
				paintLogo(c, entrance);
				paintFooterLines(c);
				paintTopBar(c);
				if (layout.railVisible) {
					int border = Math.max(1, Math.round(c.scale() / 4.0F));
					c.panel(c.px(layout.railX), c.px(layout.railY), c.px(layout.railW), c.px(layout.railH), c.px(3.6F), border, com.flintclient.client.ui.kit.ds.DsTheme.LINE, com.flintclient.client.ui.kit.ds.DsTheme.SURFACE_1);
				}
				for (var child : children()) {
					if (child instanceof FlintButton button && button != storeClose && button != storeVisit && !(button instanceof CardRow) && !(button instanceof CardChip)
						&& !shared(button)) {
						// The account pill stays lit under the pointer while its card is open.
						boolean live = accountOpen && button == account;
						com.flintclient.client.compat.Widgets.draw(button, graphics, live ? mouseX : mx, live ? mouseY : my, partialTick);
					}
				}
			}
			c.setOpacity(before);
			if (sharedToo) {
				for (var child : children()) {
					if (child instanceof FlintButton button && shared(button) && WidgetVisibility.get(button)) {
						// The open account card comes down over the switch: it goes as the card opens, rather than peek out above it.
						float under = accountShown > 0.0F && cardCovers(button) ? 1.0F - accountShown : 1.0F;
						if (under <= 0.0F) {
							continue;
						}
						c.setOpacity(before * under);
						com.flintclient.client.compat.Widgets.draw(button, graphics, mx, my, partialTick);
						c.setOpacity(before);
					}
				}
			}
		} finally {
			c.setOpacity(before);
			c.end();
		}
	}

	/**
	 * This menu's artwork at {@code shown} opacity, drawn in Minecraft's title screen between its panorama and its words while the
	 * menus blend (MenuBlend.underVanillaWords): leaving, going to Vanilla; arriving, coming back.
	 */
	void paintArtwork(GuiGraphicsExtractor graphics, float shown) {
		FlintFrame.begin(graphics);
		Canvas c = Canvas.beginAtGuiScale(Frame.of(graphics), MenuLayout.pixels());
		try {
			c.setOpacity(shown);
			// The season's picture without its snowfall (owner 12-20); over the whole window (one unit past each edge).
			com.flintclient.client.season.SeasonScene.calm(true);
			try {
				Backdrop.paint(c, width, height, Backdrop.MENU);
			} finally {
				com.flintclient.client.season.SeasonScene.calm(false);
			}
			c.setOpacity(1.0F);
		} finally {
			c.end();
			FlintFrame.end();
		}
	}

	/**
	 * This menu's words and controls at {@code words} opacity, in place, over Minecraft's title screen as they leave (the blend
	 * to Vanilla); the switch is that screen's own by now.
	 */
	void paintGhostWords(GuiGraphicsExtractor graphics, float words) {
		FlintFrame.begin(graphics);
		Canvas c = Canvas.beginAtGuiScale(Frame.of(graphics), MenuLayout.pixels());
		try {
			paintContent(graphics, -1, -1, 0.0F, 1.0F, words, false);
		} finally {
			c.end();
			FlintFrame.end();
		}
	}

	/** The Store dialog: a dim over the menu and a small card that fades and rises in over about 120 ms. */
	private void paintStoreDialog(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		// Frame time, as everything here: in over 140 ms, out over 100 ms, whatever the frame rate.
		storeShown = Motion.toward(storeShown, storeOpen ? 1.0F : 0.0F, storeOpen ? 140.0F : 100.0F);
		if (storeShown <= 0.0F) {
			return;
		}
		float t = Motion.easeOut(storeShown);
		graphics.nextStratum();
		Canvas c = Canvas.begin(Frame.of(graphics));
		try {
			c.fill(0, 0, c.px(width + 1), c.px(height + 1), com.flintclient.client.ui.kit.ds.DsTheme.alpha(0xFF000000, 0.55F * t));
			int rise = Math.round((1.0F - t) * c.px(4.0F));
			int x = c.px(cardX);
			int y = c.px(cardY) + rise;
			int w = c.px(cardW);
			int h = c.px(cardH);
			int border = Math.max(1, Math.round(c.scale() / 4.0F));
			c.setOpacity(t);
			c.panel(x, y, w, h, c.px(4.0F), border, com.flintclient.client.ui.kit.ds.DsTheme.LINE, com.flintclient.client.ui.kit.ds.DsTheme.SURFACE_1);
			// Flat (owner 12-20: no accent line, no tinted badge): the title and the words.
			int titleBase = y + c.px(18);
			c.text(storeTitle, x + (w - c.width(storeTitle)) / 2, titleBase, com.flintclient.client.ui.kit.ds.DsTheme.TEXT);
			int baseline = titleBase + c.px(9);
			for (TextLine line : storeBodyText.lines(c, w - c.px(20))) {
				c.text(line, x + (w - c.width(line)) / 2, baseline, com.flintclient.client.ui.kit.ds.DsTheme.TEXT_3);
				baseline += storeBodyText.lineHeightPx(c);
			}
			c.setOpacity(1.0F);
		} finally {
			c.end();
		}
		if (storeOpen) {
			com.flintclient.client.compat.Widgets.draw(storeClose, graphics, mouseX, mouseY, partialTick);
			com.flintclient.client.compat.Widgets.draw(storeVisit, graphics, mouseX, mouseY, partialTick);
		}
	}

	/**
	 * The top bar's right group in one quiet card the switch's height (owner 12-20): its items (Utilities, the daily reward) and
	 * the account, words only, a hairline between each, all on one middle line.
	 */
	private void paintTopBar(Canvas c) {
		if (account == null) {
			return;
		}
		float left = account.getX();
		float right = account.getX() + account.getWidth();
		float top = account.getY();
		float bottom = account.getY() + account.getHeight();
		for (var item : layout.topIcons) {
			if (WidgetVisibility.get(item)) {
				left = Math.min(left, item.getX());
				right = Math.max(right, item.getX() + item.getWidth());
			}
		}
		// Exactly on the boxes: its right edge on the corner margin, as the copyright line (the air is inside).
		com.flintclient.client.ui.widget.TitleSkin.card(c, left, top, right - left, bottom - top, 0, 0, 0);
		int line = Math.max(1, Math.round(c.scale() / 3.0F));
		int y0 = c.px(top + 5);
		int y1 = c.px(bottom - 5);
		for (int i = 0; i < layout.topIcons.size(); i++) {
			var item = layout.topIcons.get(i);
			boolean square = item instanceof com.flintclient.client.ui.widget.TitleSquare || item instanceof com.flintclient.client.ui.widget.ExternalButton;
			var next = i + 1 < layout.topIcons.size() ? layout.topIcons.get(i + 1) : null;
			boolean nextSquare = next instanceof com.flintclient.client.ui.widget.TitleSquare || next instanceof com.flintclient.client.ui.widget.ExternalButton;
			if (WidgetVisibility.get(item) && !(square && nextSquare)) {
				// The hairline between the groups (the icon buttons, Utilities, the account): halfway to the next one.
				int x = c.px(item.getX() + item.getWidth() + com.flintclient.client.ui.screen.MenuGeometry.TOP_GAP / 2.0F);
				c.fill(x, y0, x + line, y1, com.flintclient.client.ui.kit.ds.DsTheme.LINE);
			}
		}
	}

	/**
	 * Minecraft's logo at the top centre, from the game's own jar, at whole pixels per texel where the title's size is close to them (crisp),
	 * drawn filtered between them, and the game's splash line beside it. Nothing under it (owner 12-21: no Flint badge). Where the window has no room
	 * for the logo, nothing.
	 */
	private void paintLogo(Canvas c, float entrance) {
		MenuGeometry.Box box = layout.logo;
		float texel = layout.logoPx;
		if (!box.shown() || texel <= 0.0F) {
			return;
		}
		int rise = Math.round((1.0F - entrance) * c.px(2.0F));
		int screenW = c.px(width);
		int y = c.px(box.y()) + rise;
		int logoW = Math.round(com.flintclient.client.ui.widget.MinecraftLogo.width() * texel);
		com.flintclient.client.ui.widget.MinecraftLogo.draw(c, screenW / 2, y, texel, 1.0F);
		// The splash in the logo's own units: where the game puts it against this logo, as large against it, at every size, and
		// inside the window. At the logo's own opacity: the canvas fades it (review 12-22, sw12101-03: it was faded twice over).
		com.flintclient.client.ui.widget.MinecraftSplash.draw(c, screenW / 2 - logoW / 2, y, texel, 1.0F, com.flintclient.client.ui.widget.MinecraftLogo.width(), screenW);
	}

	/** The corners (r6): "Flint 1.0.9" over "Minecraft 26.4" at the left, Minecraft's copyright line at the right where it fits. */
	/** Whether the account card's box reaches any control of the stack (a short window), in menu units. */
	private boolean cardOverStack() {
		MenuGeometry.Result r = layout.result;
		if (r == null) {
			return false;
		}
		for (MenuGeometry.Box b : r.stackBoxes()) {
			if (b != null && popY < b.bottom() && popY + popH > b.y() && popX < b.right() && popX + popW > b.x()) {
				return true;
			}
		}
		return false;
	}

	/** Whether the account card's box reaches {@code control}'s, both in menu units. */
	private boolean cardCovers(FlintButton control) {
		return popY < control.getY() + control.getHeight() && popY + popH > control.getY() && popX < control.getX() + control.getWidth()
			&& popX + popW > control.getX();
	}

	/** Whether the account card's box (with a unit of air) reaches the copyright line's, both in menu units. */
	private boolean cardCoversCopyright(float line) {
		float bottom = layout.footerY - (layout.copyrightOnFirst ? line : 0.0F);
		float top = bottom - line;
		float right = width - MenuGeometry.barSide(width);
		float left = right - layout.copyrightW * layout.footerScale;
		return popY < bottom && popY + popH + 1 > top && popX < right && popX + popW > left;
	}

	private void paintFooterLines(Canvas c) {
		if (!layout.corners) {
			return;
		}
		int screenW = c.px(width);
		float line = layout.footerLine * layout.footerScale;
		int last = c.px(layout.footerY - line / 2);
		int first = c.px(layout.footerY - line * 1.5F);
		int side = c.px(MenuGeometry.barSide(width));
		// At the buttons' label size, in a light warm grey at 90% (review 12-20): it sits on the dark scene in every theme.
		int ink = FOOTER_INK;
		boolean sized = resized(layout.footerScale);
		if (sized) {
			Canvas.beginAtGuiScale(c.frame(), c.unitScale() * layout.footerScale);
		}
		try {
			// Two lines; a short window's one ("Flint 1.0.9 · Minecraft 26.4"); the copyright line beside the one with room.
			if (layout.footerLines == 2) {
				c.text(footer, side, c.baselineFor(footer, first), ink);
				c.text(footer2, side, c.baselineFor(footer2, last), ink);
			} else {
				c.text(footerOne, side, c.baselineFor(footerOne, last), ink);
			}
			if (layout.copyrightShown) {
				int at = layout.copyrightOnFirst ? first : last;
				// The open account card reaches down over it in a short window: it goes as the card opens (never half covered).
				int copyInk = ink;
				if (accountShown > 0.0F && cardCoversCopyright(line)) {
					copyInk = com.flintclient.client.ui.kit.ds.DsTheme.alpha(ink, 1.0F - accountShown);
				}
				if ((copyInk >>> 24) > 0) {
					c.text(copyright, screenW - side - c.width(copyright), c.baselineFor(copyright, at), copyInk);
				}
			}
		} finally {
			if (sized) {
				c.end();
			}
		}
	}

	private static final int FOOTER_INK = 0xE6E9E5E0;

	private static boolean resized(float scale) {
		return Math.abs(scale - 1.0F) > 0.001F;
	}

	// ---------- Utilities › Menu sizes ----------

	/**
	 * Pixels per unit this menu lays out in ({@link MenuLayout#pixels}, its own minimum width), for tools that place the pointer
	 * on its widgets (QA): Flint's other menu screens use {@link com.flintclient.client.ui.MenuScale#pixels()}.
	 */
	public float menuPixels() {
		return MenuLayout.pixels();
	}

	/** The part sizes changed (or the window did, under the Menu sizes page): this menu is laid out again for them. */
	void sizesChanged() {
		rebuildWidgets();
	}

	/** Where {@code part} is on this menu, as last laid out (Menu sizes outlines the part a size changes), or null. */
	MenuGeometry.@Nullable Box partBounds(MenuGeometry.Part part) {
		MenuGeometry.Result result = layout.result;
		return result == null ? null : result.bounds(part);
	}
}
