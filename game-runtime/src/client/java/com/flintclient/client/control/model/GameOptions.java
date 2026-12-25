package com.flintclient.client.control.model;

import java.util.List;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/**
 * Flint's game options: client-wide settings that aren't a mod, shown on the Right Shift menu's General and Graphics tabs.
 * Each is always in effect (there is nothing to turn on); the values live in {@code control-center.json}'s "game" section
 * ({@code ControlSettings#game}). Pure data, free of Minecraft types.
 */
public final class GameOptions {
	public static final BoolSetting NO_HOTBAR_LOOPING = new BoolSetting("disableHotbarLooping", "Disable hotbar looping",
		"Scrolling stops at the first and last slot instead of wrapping around", false);
	/**
	 * Disable hotbar scrolling (1.0.9, General › Gameplay): the mouse wheel never changes the hotbar slot (the number keys and
	 * a mod's own wheel use, such as Zoom's, still work). Read by the same hook as {@link #NO_HOTBAR_LOOPING}; 1.8.9 lists
	 * neither (its General doesn't bind them).
	 */
	public static final BoolSetting NO_HOTBAR_SCROLLING = new BoolSetting("disableHotbarScrolling", "Disable hotbar scrolling",
		"The mouse wheel never changes your hotbar slot; the number keys still do", false);
	public static final BoolSetting MINIMAL_BOBBING = new BoolSetting("minimalViewBobbing", "Minimal view bobbing",
		"With View bobbing on, only your hand bobs; the camera stays level", false);
	public static final BoolSetting CLOCK_24H = new BoolSetting("clock24h", "24-hour clock", "The clock at the top of this menu (off: 3:57 PM)", false);
	public static final KeySetting LEAVE_KEY = new KeySetting("leaveKey", "Leave server", "Leaves the server or world you're in",
		KeySetting.NONE);
	public static final BoolSetting LEAVE_CONFIRM = new BoolSetting("leaveConfirmation", "Server leave confirmation",
		"Asks before you leave a server", false);
	public static final BoolSetting MOD_KEYS = new BoolSetting("modKeys", "Toggle mod keybinds",
		"Lets each mod's own key turn it on or off", true);
	public static final IntSetting INACTIVE_FPS = new IntSetting("inactiveFps", "Inactive FPS", "The frame rate while unfocused or idle", 30,
		5, 120, 5, " FPS");
	public static final BoolSetting LIMIT_UNFOCUSED = new BoolSetting("limitUnfocused", "Limit when unfocused",
		"While another window is in front of Minecraft", false);
	public static final BoolSetting LIMIT_IDLE = new BoolSetting("limitIdle", "Limit when idle", "After no key or mouse input for a while",
		false);
	public static final IntSetting IDLE_MINUTES = new IntSetting("idleMinutes", "Idle minutes", null, 5, 0, 60, 1, " min");
	public static final IntSetting IDLE_SECONDS = new IntSetting("idleSeconds", "Idle seconds", null, 0, 0, 55, 5, " s");
	/**
	 * Smooth screen sharing (perf/GpuPriority): on Windows, while the game is in a window (Flint opens it maximized), its GPU work
	 * goes behind a screen capture's (Discord, OBS) when both want the GPU at once; in fullscreen and alone on the GPU nothing
	 * changes. <b>Off by default</b>: lowering the game's own GPU scheduling priority smooths the outgoing stream but costs the game
	 * its own frame rate whenever something else (a capture's encoder, the desktop compositor, a browser) wants the GPU at the same
	 * time — especially when the game is GPU-bound (shaders, a high resolution). Flint keeps full GPU priority unless the player
	 * turns this on, so a normal windowed game (and a recording of it) is never slowed. A streamer who would rather trade some of
	 * the game's frame rate for a steadier stream can switch it on. Measured with shaders (GPU at 97%): on, a captured window's
	 * stream had 0.1-0.7% of frames off by more than 8 ms instead of 1.6-4.5%.
	 */
	public static final BoolSetting SMOOTH_SHARING = new BoolSetting("smoothScreenSharing", "Smooth screen sharing",
		"Gives Discord or OBS the GPU first for a steadier stream, at a few frames' cost", false);
	/** macOS: whether Native full screen (Borderless fullscreen's switch there) is on by default; false: classic exclusive. */
	public static final boolean MAC_NATIVE_FULL_SCREEN_DEFAULT = true;
	/**
	 * Borderless fullscreen: Fullscreen (F11, Video Settings) is a borderless window over the whole monitor instead of exclusive
	 * fullscreen. Measured on 26.3: Windows' window capture (Discord's "share an application") got 1 frame in 12 s of exclusive
	 * fullscreen and every frame of borderless. On 26.x this is Minecraft's own Exclusive Fullscreen switch, kept in step both
	 * ways (control/platform/FullscreenSync); on 1.21.x and 1.8.9 Flint makes the window (FullscreenModeMixin, BorderlessWindow189).
	 * Only at the screen's own resolution: a Fullscreen Resolution the player picks in Video Settings is real exclusive fullscreen
	 * at that mode on every line (control/platform/FullscreenMode), so the display switches to it. On macOS the same switch is
	 * named Native full screen: on, the window's full-screen Space (MacFullscreen; SDL's own on 26.3+); off, Minecraft's classic
	 * exclusive fullscreen, which switched the owner's M2 from its 1470 × 956 Retina desktop to 1920 × 1200.
	 */
	public static final BoolSetting BORDERLESS_FULLSCREEN = macOs()
		? new BoolSetting("borderlessFullscreen", "Native full screen",
			"Fullscreen (F11) as macOS full screen, as the window's green button gives: your screen's own resolution, Retina sharp, "
				+ "Command-Tab and Mission Control as for any app. Off: Minecraft's classic exclusive fullscreen, which switches the display "
				+ "to another resolution. A Fullscreen Resolution you pick in Video Settings is always exclusive (keep it at Current)",
			MAC_NATIVE_FULL_SCREEN_DEFAULT)
		: new BoolSetting("borderlessFullscreen", "Borderless fullscreen",
			"Fullscreen (F11) as a borderless window at your screen's own resolution: smooth Discord or OBS screen sharing and instant "
				+ "Alt+Tab. Exclusive fullscreen only when you pick another Fullscreen Resolution in Video Settings (keep it at Current). "
				+ "Off: exclusive fullscreen", borderlessByDefault());

	/**
	 * Quick loading screen: Mojang's loading screen (start-up, pack and language changes) fades out in 0.15 s once loading is
	 * done, instead of vanilla's 2 s (mixin/LoadingOverlayFadeMixin; every line but 1.8.9, which has no such fade and doesn't
	 * list it). On by default (a faster start); off: Minecraft's own timing exactly.
	 */
	public static final BoolSetting QUICK_LOADING_SCREEN = new BoolSetting("quickLoadingScreen", "Quick loading screen",
		"The loading screen fades out in 0.15 s instead of 2 s", true);

	/** Flint's menu key (Right Shift unless changed), as Minecraft's Controls keeps it (not kept here). */
	public static final KeySetting MENU_KEY = new KeySetting("menuKey", "Open Flint menu",
		"The same binding as in Minecraft's Controls, under Flint Client", "key.keyboard.right.shift");

	/**
	 * Who gets Right Shift when another mod answers it too ({@link MenuKeyChoice}; control/feature/MenuKeyYield): Other mods
	 * first by default, so Flint never forces its menu over another mod's.
	 */
	public static final ChoiceSetting<MenuKeyChoice> MENU_KEY_CHOICE = new ChoiceSetting<>("menuKeyChoice", "Right Shift opens",
		"If another mod uses Right Shift, Flint's menu moves to the pause menu",
		MenuKeyChoice.class, MenuKeyChoice.AUTO);

	/**
	 * Remembered for the profile, never shown as a row: Flint gave Right Shift to another mod ({@link #MENU_KEY_CHOICE} on Other
	 * mods first) and unbound its menu key. Cleared when the player picks either choice again.
	 */
	public static final BoolSetting MENU_KEY_STEPPED_ASIDE = new BoolSetting("menuKeySteppedAside", "Right Shift given to another mod",
		null, false);

	/**
	 * Remembered with {@link #MENU_KEY_STEPPED_ASIDE}, never shown as a row: what answered Right Shift ("screen:" and the other
	 * mod's screen class, or "key:" and its key mapping's name), so the step aside is forgotten once that mod leaves the profile.
	 */
	public static final TextSetting MENU_KEY_STEPPED_FOR = new TextSetting("menuKeySteppedFor", "Right Shift given to", null, "", 200);

	/** Flint's "Open HUD editor" key binding, as Minecraft's Controls keeps it (not kept here). */
	public static final KeySetting HUD_EDITOR_KEY = new KeySetting("hudEditorKey", "Open HUD editor",
		"The same binding as in Minecraft's Controls, under Flint Client", KeySetting.NONE);

	public static final BoolSetting MENU_SOUND = new BoolSetting("menuSound", "Open and close sound", "A soft sound as the menu opens and closes",
		true);
	/**
	 * The menu's size before 1.0.4 (a 0.5×–1.5× slider). Kept so the file still reads; nothing shows or uses it now: {@link #MENU_SIZE}
	 * took its place.
	 */
	public static final FloatSetting MENU_SCALE = new FloatSetting("menuScale", "UI scaling", "The Right Shift menu's size", 1, 0.5F, 1.5F,
		0.05F, "×");
	public static final ChoiceSetting<MenuSize> MENU_SIZE = new ChoiceSetting<>("menuSize", "Menu size",
		"The size of this menu and Flint's windows", MenuSize.class, MenuSize.MEDIUM);
	/**
	 * How see-through the Right Shift menu's panels, cards and top row are over a live game, on a 0-100 % track that maps
	 * linearly (D70): 100 % is the most Flint allows, half the game showing through, so the menu shows {@code value / 2} (see
	 * {@link #MENU_SEE_THROUGH_MAX}). It replaced 1.0.8's {@code menuTransparency} (0-50, which read "30 %" with its knob at
	 * 60 %); the new id starts at its default, the same look as that one's. Text stays readable at every step (MenuStyle
	 * lightens grey text as needed).
	 */
	public static final IntSetting MENU_TRANSPARENCY = new IntSetting("menuSeeThrough", "Menu transparency",
		"How much of the game shows through the menu (0: solid)", 60, 0, 100, 10, "%");
	/** The share of the game that shows through at 100 % menu transparency. */
	public static final int MENU_SEE_THROUGH_MAX = 50;
	/** How much the game behind the menu's panels is blurred (Minecraft's menu blur, kept to the panels): 0 off. */
	public static final IntSetting MENU_BLUR = new IntSetting("menuBlurStrength", "Menu blur strength",
		"How much the game behind the menu's panels is blurred (0: off)", 5, 0, 10, 1, "");
	/**
	 * The Right Shift menu as frosted glass (Theme › Appearance): its window and panels translucent, tinted by the theme, over the
	 * blurred game or title screen, with a soft light along their top edges. Off by default: the menu exactly as before.
	 */
	public static final BoolSetting MENU_GLASS = new BoolSetting("menuGlass", "Glass",
		"The menu as frosted glass over the blurred game", false);
	/**
	 * What the menus are drawn over (Theme › Appearance): Flint Live (a 3D place whose camera moves only when a menu changes),
	 * the Winter village (offered until January 1 only; a saved Winter reads as Flint Live after that), or the classic
	 * panorama picture. Flint Live by default.
	 */
	public static final ChoiceSetting<MenuBackground> MENU_BACKGROUND = new ChoiceSetting<>("menuBackground", "Menu background",
		"What the menus are drawn over", MenuBackground.class, MenuBackground.LIVE, MenuBackground::offered);
	public static final FloatSetting HUD_SCALE_STEP = new FloatSetting("hudScalingStep", "Scaling step",
		"How much one wheel notch resizes a HUD mod", 0.25F, 0.05F, 1, 0.05F, "×");
	/** The HUD editor's Snap switch (its toolbar): HUD mods snap to edges, centres, other mods and Minecraft's bars while dragged. */
	public static final BoolSetting HUD_EDITOR_SNAP = new BoolSetting("hudEditorSnap", "Snap",
		"HUD mods snap to the screen's edges and centre, to other mods and to Minecraft's bars while you drag them", true);
	/** The HUD editor's Grid switch (its toolbar): the faint dot grid over the game while the HUD is arranged. */
	public static final BoolSetting HUD_EDITOR_GRID = new BoolSetting("hudEditorGrid", "Grid",
		"A faint dot grid over the game while you arrange the HUD", true);

	public static final BoolSetting FLINT_BADGE = new BoolSetting("flintBadge", "Flint icon on nametags",
		"The Flint mark before the name of a player on Flint, on nametags and in the player list", true);
	/** Whether Flint's servers are told you are on Flint (control/feature/FlintPresence), so other Flint players see your mark. */
	public static final BoolSetting SHARE_PRESENCE = new BoolSetting("sharePresence", "Show I'm on Flint",
		"Other Flint players see your Flint mark while you play. Off, nobody sees it (Flint still checks your account for daily rewards)", true);

	/**
	 * Capes players equipped in the Flint Store (control/feature/StoreCapes), on you and on other Flint players. Off: only
	 * Minecraft's own capes are drawn, and the Store isn't asked about anyone.
	 */
	public static final BoolSetting STORE_CAPES = new BoolSetting("storeCapes", "Flint Store capes",
		"Capes equipped in the Flint Store, on you and other Flint players. Off: only Minecraft capes show", true);

	/**
	 * Other players' Flint Store cosmetics (capes, their elytra designs and 3D cosmetics): off, only yours are drawn and the Store
	 * isn't asked about anyone else, for more FPS where many players wear them (a weak PC, a crowded lobby).
	 */
	public static final BoolSetting OTHERS_COSMETICS = new BoolSetting("othersCosmetics", "Other players' cosmetics",
		"Capes and 3D cosmetics other Flint players equipped. Off: only yours are drawn, for more FPS in crowded places", true);

	/**
	 * A Flint Store cape on the elytra (control/platform/Mc263CapeElytra): a player who wears one and an elytra has wings made of
	 * the cape's own design, animated with it, as the Flint Store previews them. Off: Minecraft's elytra. For everyone you see.
	 */
	public static final BoolSetting CAPE_ELYTRA = new BoolSetting("capeElytra", "Cape design on elytra",
		"An elytra shows the wearer's Flint Store cape, animated with it, as the Flint Store previews it. Off: Minecraft's elytra", true);

	/** Minecraft's own title screen (with a small Flint button to come back) instead of Flint's main menu. */
	public static final BoolSetting VANILLA_MAIN_MENU = new BoolSetting("vanillaMainMenu", "Vanilla main menu",
		"Minecraft's own title screen instead of Flint's; its Flint button switches back", false);

	/** Minecraft's own pause menu (with a small Flint switch to come back) instead of Flint's pause screen. */
	public static final BoolSetting VANILLA_PAUSE = new BoolSetting("vanillaPause", "Vanilla pause screen",
		"Minecraft's own pause menu instead of Flint's; its Flint switch at the top right comes back", false);

	/**
	 * The Flint mark and FLINT CLIENT at the bottom right of Minecraft's own screens (pause menu, inventory and containers,
	 * connecting and joining a world) ({@code render/Watermark}). On by default; Flint's own
	 * screens carry their own branding.
	 */
	public static final BoolSetting WATERMARK = new BoolSetting("flintWatermark", "Flint watermark",
		"The Flint logo at the bottom right of the pause menu, inventories and the joining screens", true);

	/**
	 * A card in game when someone asks to be friends, accepts your request or a friend comes online, from the Flint app's
	 * Friends (module/social/FriendsClient, SocialNotices). On by default. Switched on the Friends screen's settings and on
	 * General › Social. Before 1.0.5 this one switch covered messages too; messages have their own switch now
	 * ({@link #FRIEND_MESSAGE_NOTICES}), so a player who turned this off keeps every Friends card off.
	 */
	public static final BoolSetting FRIEND_NOTICES = new BoolSetting("friendNotices", "Friend request notifications",
		"A card in game when someone asks to be friends or accepts your request", true);
	/**
	 * A card when a friend comes online (1.0.9, General › Notifications): split from {@link #FRIEND_NOTICES}, which still has to be
	 * on (so a player who turned every Friends card off keeps them off); on by default, as before.
	 */
	public static final BoolSetting FRIEND_ONLINE_NOTICES = new BoolSetting("friendOnlineNotices", "Friend comes online",
		"A card in game when a friend comes online", true);
	/**
	 * Modern key handling (1.0.9, General › Gameplay, Minecraft 1.8.9 only): keys held while a menu was open (W, sprint) count as
	 * held when it closes, as Minecraft 1.12 and later do; the other lines already behave so and don't list it. Off by default:
	 * 1.8.9 exactly as Minecraft made it.
	 */
	/**
	 * Mod on/off notice (1.0.9, General › Notifications): every mod's toggle key says "Zoom enabled" on the action bar, as each
	 * mod's own "Toggle mod notification" does for that mod alone. Off by default (each mod's own switch as before).
	 */
	public static final BoolSetting MOD_KEY_NOTICES = new BoolSetting("modKeyNotices", "Mod on/off notice",
		"A line above the hotbar when a mod's key turns it on or off, for every mod", false);
	/** Next profile (1.0.9, General › Profiles): a press switches to the next profile by name (control/rshift/ProfileCycle). */
	public static final KeySetting NEXT_PROFILE_KEY = new KeySetting("nextProfileKey", "Next profile",
		"Switches to your next profile (by name) and says which", KeySetting.NONE);
	public static final BoolSetting MODERN_KEYS = new BoolSetting("modernKeyHandling", "Modern key handling",
		"Keys you hold while a menu is open (walking, sprinting) stay held when it closes, as in newer Minecraft", false);

	/**
	 * A card in game when a friend messages you (who, and how many: never the message's text). <b>Off by default</b> (the
	 * owner's call, 1.0.5): a new key, so every player starts with it off until they turn it on, and one who turns it on keeps
	 * it. Switched on the Friends screen's settings and on General › Social.
	 */
	public static final BoolSetting FRIEND_MESSAGE_NOTICES = new BoolSetting("friendMessageNotices", "Message notifications",
		"A card in game when a friend sends you a message. Off by default", false);

	/**
	 * Sounds for friends (1.0.9, the Friends settings sheet's Sounds, the same row as the Flint app's): the soft notify sound
	 * with a new Friends card. Off: every Friends card is silent. On by default.
	 */
	public static final BoolSetting FRIEND_SOUNDS = new BoolSetting("friendSounds", "Sounds for friends",
		"A soft sound with a friend card", true);

	/**
	 * The sizes of the main menu's parts, in percent of their design size (Utilities › Menu sizes, ui/screen/MenuSizesScreen):
	 * each part grows or shrinks about its own corner or centre, and gives way (smaller) where the window has no room for it.
	 * Minecraft's own title screen shows the switch and the cards at the same sizes.
	 */
	public static final IntSetting MENU_SIZE_LOGO = menuSize("menuSizeLogo", "Logo");
	public static final IntSetting MENU_SIZE_BUTTONS = menuSize("menuSizeButtons", "Main buttons");
	public static final IntSetting MENU_SIZE_VERSION = menuSize("menuSizeVersion", "Version line");
	public static final IntSetting MENU_SIZE_REWARDS = menuSize("menuSizeRewards", "Daily Rewards card");
	public static final IntSetting MENU_SIZE_NEWS = menuSize("menuSizeNews", "What's New card");
	public static final IntSetting MENU_SIZE_SWITCH = menuSize("menuSizeSwitch", "Flint | Vanilla switch");
	public static final IntSetting MENU_SIZE_TOP_RIGHT = menuSize("menuSizeTopRight", "Account and icons");
	public static final IntSetting MENU_SIZE_DISCORD = menuSize("menuSizeDiscord", "Join our Discord card");
	public static final IntSetting MENU_SIZE_SHOWCASE = menuSize("menuSizeShowcase", "Showcase");
	/** The menu sizes, in the order Utilities › Menu sizes lists them. */
	public static final List<IntSetting> MENU_SIZES = List.of(MENU_SIZE_LOGO, MENU_SIZE_BUTTONS, MENU_SIZE_VERSION, MENU_SIZE_REWARDS,
		MENU_SIZE_NEWS, MENU_SIZE_SWITCH, MENU_SIZE_TOP_RIGHT, MENU_SIZE_DISCORD, MENU_SIZE_SHOWCASE);

	/** Every option, in the order the file keeps them. */
	public static final List<SettingDescriptor<?>> ALL = List.of(NO_HOTBAR_LOOPING, FRIEND_SOUNDS, MINIMAL_BOBBING, CLOCK_24H, LEAVE_KEY, LEAVE_CONFIRM, MOD_KEYS,
		INACTIVE_FPS, LIMIT_UNFOCUSED, LIMIT_IDLE, IDLE_MINUTES, IDLE_SECONDS, SMOOTH_SHARING, BORDERLESS_FULLSCREEN, HUD_SCALE_STEP, MENU_SCALE, MENU_SIZE, MENU_TRANSPARENCY, MENU_BLUR, MENU_SOUND,
		FLINT_BADGE, SHARE_PRESENCE, STORE_CAPES, VANILLA_MAIN_MENU, VANILLA_PAUSE, WATERMARK, FRIEND_NOTICES, FRIEND_MESSAGE_NOTICES, CAPE_ELYTRA, MENU_SIZE_LOGO, MENU_SIZE_BUTTONS, MENU_SIZE_VERSION,
		MENU_SIZE_REWARDS, MENU_SIZE_NEWS, MENU_SIZE_SWITCH, MENU_SIZE_TOP_RIGHT, MENU_SIZE_DISCORD, MENU_SIZE_SHOWCASE, QUICK_LOADING_SCREEN, MENU_GLASS,
		OTHERS_COSMETICS, MENU_BACKGROUND,
		// 1.0.9 (General's new rows)
		NO_HOTBAR_SCROLLING, FRIEND_ONLINE_NOTICES, MODERN_KEYS, MOD_KEY_NOTICES, NEXT_PROFILE_KEY,
		// 1.0.9 (the HUD editor's toolbar)
		HUD_EDITOR_SNAP, HUD_EDITOR_GRID,
		// 1.0.9 (Right Shift shared with another mod)
		MENU_KEY_CHOICE, MENU_KEY_STEPPED_ASIDE, MENU_KEY_STEPPED_FOR);
	/** Options only Minecraft 1.8.9 needs (the catalog hides their rows on every other line). */
	public static final List<SettingDescriptor<?>> LEGACY_ONLY = List.of(MODERN_KEYS);

	/** A main-menu part's size: 50 % to 200 % in steps of 10, 100 % (its design size) by default. */
	private static IntSetting menuSize(String id, String label) {
		return new IntSetting(id, label, "Its size on the main menu", 100, 50, 200, 10, "%");
	}

	private GameOptions() {
	}

	/**
	 * Borderless out of the box only on 26.x, where Minecraft's own fullscreen already behaves so. On 1.21.x, 1.19.x and 1.8.9 F11
	 * starts as vanilla's exclusive fullscreen, the smoothest frame delivery (owner, 12-23); players who screen-share turn
	 * Borderless on. A saved choice always wins; an unknown version keeps borderless.
	 */
	static boolean borderlessByDefault() {
		try {
			return net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("minecraft")
				.map(mc -> borderlessByDefault(mc.getMetadata().getVersion().getFriendlyString()))
				.orElse(true);
		} catch (RuntimeException | LinkageError e) {
			return true;
		}
	}

	static boolean borderlessByDefault(String minecraftVersion) {
		return minecraftVersion == null || !(minecraftVersion.startsWith("1.") || minecraftVersion.startsWith("b") || minecraftVersion.startsWith("a"));
	}

	private static boolean macOs() {
		String os = System.getProperty("os.name", "");
		return os.startsWith("Mac") || os.startsWith("Darwin");
	}

	/** Why {@code setting} does nothing with the options as they are ({@code bool} reads one), or null. */
	public static @Nullable String inactiveReason(SettingDescriptor<?> setting, Predicate<BoolSetting> bool) {
		if (setting == IDLE_MINUTES || setting == IDLE_SECONDS) {
			return bool.test(LIMIT_IDLE) ? null : "Only with Limit when idle on";
		}
		if (setting == FRIEND_ONLINE_NOTICES) {
			return bool.test(FRIEND_NOTICES) ? null : "Only with Friend requests on";
		}
		if (setting == INACTIVE_FPS) {
			return bool.test(LIMIT_UNFOCUSED) || bool.test(LIMIT_IDLE) ? null : "Turn on a limit first";
		}
		if (setting == BORDERLESS_FULLSCREEN) {
			// Another mod owns the window (VulkanMod): Flint's borderless hook isn't merged, so the switch would do nothing.
			return com.flintclient.client.ModConflicts.handledBy(com.flintclient.client.ModConflicts.BORDERLESS);
		}
		return null;
	}

	/** How long without input counts as idle, in milliseconds (at least a second). */
	public static long idleMillis(int minutes, int seconds) {
		return Math.max(1, minutes * 60L + seconds) * 1000L;
	}
}
