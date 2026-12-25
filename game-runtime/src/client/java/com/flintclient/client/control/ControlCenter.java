package com.flintclient.client.control;

import com.flintclient.client.FlintClient;
import com.flintclient.client.control.editor.HudEditor;
import com.flintclient.client.control.feature.MenuKeyYield;
import com.flintclient.client.control.fx.MotionBlur;
import com.flintclient.client.control.hud.CpsCounter;
import com.flintclient.client.control.hud.render.HudRenderer;
import com.flintclient.client.control.model.MenuKeyChoice;
import com.flintclient.client.control.platform.ControlKeys;
import com.flintclient.client.control.platform.ControlPlatform;
import com.flintclient.client.control.platform.HookGuard;
import com.flintclient.client.control.platform.KeyYield;
import com.flintclient.client.control.platform.Mc263ControlPlatform;
import com.flintclient.client.control.platform.Mc263NoticeToast;
import com.flintclient.client.control.platform.ReleaseLatch;
import com.flintclient.client.control.rshift.HudPageScreen;
import com.flintclient.client.control.rshift.ModMenuScreen;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.jspecify.annotations.Nullable;

/**
 * Flint Control Center's entry points: what the mixins call from Minecraft's ticks, key handling, HUD, mouse
 * input and sound engine, and what Flint's screens call to open it.
 *
 * <p>Each hook path is fault-isolated: the first exception one throws is logged once and turns that path off
 * for the session ({@link HookGuard}), leaving Minecraft and the other paths running. The paths are
 * "keybinds", "hud", "effects", "cps", "open", "sound" and "hint". Per-frame paths ({@link #renderHud},
 * {@link #hideVanillaEffects}) allocate nothing. Render thread only.
 */
public final class ControlCenter {
	private static final ControlPlatform PLATFORM = new Mc263ControlPlatform(ControlCenter::keys);
	private static final CpsCounter CPS = new CpsCounter().shared();
	private static final HookGuard KEYBINDS = new HookGuard("keybinds", ControlCenter::turnedOff);
	private static final HookGuard HUD = new HookGuard("hud", ControlCenter::turnedOff);
	private static final HookGuard EFFECTS = new HookGuard("effects", ControlCenter::turnedOff);
	private static final HookGuard CLICKS = new HookGuard("cps", ControlCenter::turnedOff);
	private static final HookGuard OPEN = new HookGuard("open", ControlCenter::turnedOff);
	private static final HookGuard SOUND = new HookGuard("sound", ControlCenter::turnedOff);
	private static final HookGuard HINT = new HookGuard("hint", ControlCenter::turnedOff);
	// Armed when something opens or the screen changes, as the key that did it may still be held.
	private static final ReleaseLatch OPEN_KEY_HELD = new ReleaseLatch();
	private static final ReleaseLatch EDITOR_KEY_HELD = new ReleaseLatch();

	private static @Nullable ControlKeys keys;
	// Only compared by identity, to see the screen change; at most one closed screen is kept a tick longer.
	private static @Nullable Screen lastScreen;

	private ControlCenter() {
	}

	/**
	 * From the start of {@code Options.load}: Minecraft's key mappings with Flint's added. If Flint's
	 * couldn't be created, Minecraft's come back unchanged and the key bindings stay off.
	 */
	public static KeyMapping[] withControlKeys(KeyMapping[] keyMappings) {
		// Beta: with the Right Shift customization off, Flint registers no key bindings at all (see BetaFeatures).
		if (!KEYBINDS.on() || !BetaFeatures.RIGHT_SHIFT_CUSTOMIZATION) {
			return keyMappings;
		}
		try {
			ControlKeys created = ControlKeys.get();
			KeyMapping[] merged = created.addTo(keyMappings);
			keys = created;
			return merged;
		} catch (ExceptionInInitializerError e) {
			// A failed static initialiser leaves the class unusable; keys stays null so it's never touched again.
			KEYBINDS.fail(new IllegalStateException("Flint's key bindings couldn't be created", e));
		} catch (RuntimeException | LinkageError e) {
			KEYBINDS.fail(e);
		}
		return keyMappings;
	}

	/**
	 * From the start of every client tick (20 a second, whatever screen is open), before {@link
	 * #onKeybindTick}: whenever the screen has changed (the Control Center closing on its own key, say), a
	 * key held through the change is ignored until it's let go, so its repeats can't reopen what just
	 * closed, in game or on the title screen. Looks at the keys only after a change or while waiting. Also
	 * shows the first-world hint when it is due ({@link #tickHint}).
	 */
	/** Whether the Right Shift menu has been readied for its first opening ({@link ModMenuScreen#warmUp}). */
	private static boolean menuWarm;

	private static final HookGuard BLUR_TICK = new HookGuard("motion blur tick", ControlCenter::turnedOff);
	private static final HookGuard FEATURES_TICK = new HookGuard("feature tick", ControlCenter::turnedOff);
	private static final HookGuard OVERLAY_TICK = new HookGuard("overlay tick", ControlCenter::turnedOff);
	private static final HookGuard FOLDERS_TICK = new HookGuard("game folders tick", ControlCenter::turnedOff);
	private static final HookGuard PACKS_TICK = new HookGuard("live packs tick", ControlCenter::turnedOff);
	private static final HookGuard SWAP_TICK = new HookGuard("instant swap tick", ControlCenter::turnedOff);
	private static final HookGuard HINT_TICK = new HookGuard("hint tick", ControlCenter::turnedOff);
	private static final HookGuard FAULT_NOTICES = new HookGuard("error notices", ControlCenter::turnedOff);

	/** Runs {@code step} while its guard is on; a failure (or a Minecraft change it can't link against) turns the guard off. */
	private static void guarded(HookGuard guard, Runnable step) {
		if (!guard.on()) {
			return;
		}
		try {
			step.run();
		} catch (RuntimeException | LinkageError e) {
			guard.fail(e);
		}
	}

	public static void onClientTick() {
		MenuKeyYield.tick(menuKeyDown());
		if (!menuWarm && Minecraft.getInstance().gui.overlay() == null && Minecraft.getInstance().gui.screen() != null) {
			menuWarm = true;
			com.flintclient.client.StartupTrace.titleShown();
			try {
				com.flintclient.client.thirdparty.XaeroOnline.remember();
			} catch (RuntimeException | LinkageError e) {
				FlintClient.LOGGER.debug("Flint: couldn't note Xaero's start-up files", e);
			}
			try {
				com.flintclient.client.control.rshift.ModMenuScreen.warmUp();
				// The Right Shift window's own text sizes, made ahead on workers like the menu's: its first opening built every one of
				// them on the render thread (R13).
				var window = Minecraft.getInstance().getWindow();
				com.flintclient.client.render.FontPreload.prepareFaces(
					com.flintclient.client.control.rshift.ModMenuScreen.menuFonts(window.getWidth(), window.getHeight()));
				// The 1.0.9 kit's type ramp as the Right Shift menu measures it in this window, made ahead the same way: at its own
				// scale (a half step at most window heights: the faces at their size in pixels). The whole GUI scale prepared the
				// wrong sizes, and the first opening made its fonts unprepared (QA 12-21, 1280x720: a 69 ms first frame).
				com.flintclient.client.render.FontPreload.prepareRefs(
					com.flintclient.client.control.rshift.FlintMenu.fontsAhead(window.getWidth(), window.getHeight()));
				// Also made ahead on the warm-up thread: the menu's icon font, which the first opening otherwise read between the key
				// and its first frame (QA, 26.3: a 29-50 ms frame).
				com.flintclient.client.platform.Services.warmUp(() -> {
					try {
						com.flintclient.client.platform.GlyphRaster.preload();
					} catch (RuntimeException | LinkageError e) {
						FlintClient.LOGGER.debug("Flint: couldn't make the menu's icons ahead; the first opening does", e);
					}
				});
			} catch (RuntimeException | LinkageError e) {
				FlintClient.LOGGER.warn("Flint: couldn't ready the Right Shift menu ahead; it loads when first opened", e);
			}
		}
		// Each step on its own guard: one that can't run on this Minecraft turns itself off, never the game or the others.
		// Lambdas, not method references: a class that no longer links then fails inside the guard, not at the call site.
		guarded(BLUR_TICK, () -> MotionBlur.tick());
		guarded(FEATURES_TICK, () -> com.flintclient.client.control.platform.Mc263Features.tick());
		guarded(OVERLAY_TICK, () -> com.flintclient.client.control.platform.Mc263Overlay.tick());
		guarded(FOLDERS_TICK, () -> com.flintclient.client.control.platform.Mc263GameFolders.tick());
		// Packs the Flint app added while the game runs, shown at once (.flint-packs.json, looked at once a second).
		guarded(PACKS_TICK, () -> com.flintclient.client.control.platform.Mc263LivePacks.tick());
		// Instant Swap (a mod the in-game Library changed): nothing unless a swap is going on.
		guarded(SWAP_TICK, () -> com.flintclient.client.module.social.InstantSwap.tick());
		// Lets the HUD stop recording frame times soon after nothing shows FPS any more (F1, title screen).
		if (HUD.on()) {
			try {
				HudRenderer.tick();
			} catch (RuntimeException | LinkageError e) {
				HUD.fail(e);
			}
		}
		guarded(HINT_TICK, () -> tickHint());
		// What Flint switched off or closed after an error (feature.Faults), said once in a toast.
		guarded(FAULT_NOTICES, () -> {
			String notice = com.flintclient.client.control.feature.Faults.takeNotice();
			if (notice != null) {
				com.flintclient.client.control.platform.Mc263NoticeToast.show(notice);
			}
		});
		ControlKeys mappings = keys;
		if (mappings == null || !KEYBINDS.on()) {
			return;
		}
		try {
			Screen screen = Mc263ControlPlatform.currentScreen();
			if (screen != lastScreen) {
				lastScreen = screen;
				holdKeys();
			}
			watchRelease(OPEN_KEY_HELD, mappings.controlCenter());
			watchRelease(EDITOR_KEY_HELD, mappings.hudEditor());
		} catch (RuntimeException | LinkageError e) {
			KEYBINDS.fail(e);
		}
		guarded(YIELD, () -> tickMenuKeyChoice(mappings));
	}

	/** Right Shift shared with another mod ({@link MenuKeyYield}): "yield" path, off for the session if it fails. */
	private static final HookGuard YIELD = new HookGuard("menu key yield", ControlCenter::turnedOff);
	/** Whether the menu key was checked against other mods' key mappings (once, after start-up, when every mod has its keys). */
	private static boolean menuKeyChecked;

	/**
	 * Every tick: the choice changed in the menu (either choice gives the menu Right Shift back), a key the player set while Flint
	 * had stepped aside (theirs: the step aside is forgotten), the step aside kept in memory ({@link MenuKeyYield#shouldUnbind}:
	 * unbound this session, options.txt untouched), and once after start-up, another mod's Minecraft key mapping on Right Shift
	 * (as {@link KeyYield} does for Flint's other keys).
	 */
	private static void tickMenuKeyChoice(ControlKeys mappings) {
		KeyMapping menu = mappings.controlCenter();
		MenuKeyYield.Change change = MenuKeyYield.poll();
		if (change != MenuKeyYield.Change.NONE) {
			if (MenuKeyYield.unbound()) {
				restoreMenuKey(menu);
			} else if (change == MenuKeyYield.Change.TAKE_BACK && menu.isUnbound()) {
				// Flint menu picked with no key on the menu at all: Right Shift is what was asked for.
				Mc263ControlPlatform.resetBinding(menu);
			}
		}
		if (MenuKeyYield.unbound() && !menu.isUnbound()) {
			// Bound in Controls or in Settings while Flint had stepped aside: the player's key.
			MenuKeyYield.playerBoundKey(menu.saveString());
		}
		if (ControlState.settingsIfLoaded() == null) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		boolean firstCheck = !menuKeyChecked && mc.gui.overlay() == null;
		if (firstCheck) {
			menuKeyChecked = true;
			// Every mod's keys exist now: what Flint stepped aside for may have left the profile (forgotten quietly).
			MenuKeyYield.forgetIfGone(name -> mappingNamed(mc, name));
		}
		if (MenuKeyYield.unbound() && !MenuKeyYield.steppedAside()) {
			// Asked again (the row's reset) or forgotten: Right Shift is the menu's again.
			restoreMenuKey(menu);
		}
		if (!MenuKeyYield.unbound() && MenuKeyYield.shouldUnbind(MenuKeyYield.choice(), MenuKeyYield.steppedAside(), menu.saveString(),
			menu.isDefault())) {
			unbindMenuKey(menu);
		}
		if (firstCheck && watchingMenuKey(menu)) {
			// Another mod's key mapping on Right Shift (the game's own are left to Controls). Unbound in memory only (yieldDefault
			// never saves), as for the step aside above.
			String other = KeyYield.yieldDefault(mc, menu, true);
			if (other != null) {
				MenuKeyYield.unbound(true);
				MenuKeyYield.steppedAsideFor(MenuKeyYield.KEY_REF + other);
				Mc263NoticeToast.show(MenuKeyYield.NOTICE);
			}
		}
	}

	/** Whether a key mapping named {@code name} exists (another mod's key still in the game). */
	private static boolean mappingNamed(Minecraft mc, String name) {
		for (KeyMapping k : mc.options.keyMappings) {
			if (k != null && name.equals(k.getName())) {
				return true;
			}
		}
		return false;
	}

	/** The menu key went down or a key or mouse button did (first thing in each line's input handlers): {@link MenuKeyYield#downEvent}. */
	public static void inputDown(boolean keyboard, int code) {
		ControlKeys mappings = keys;
		if (mappings == null || !YIELD.on()) {
			return;
		}
		try {
			MenuKeyYield.downEvent(keyboard && code == mappings.controlCenter().getDefaultKey().getValue());
		} catch (RuntimeException | LinkageError e) {
			YIELD.fail(e);
		}
	}

	/** Leaves the menu key unbound in memory (Minecraft's key lookup too), never in options.txt ({@link #optionsSaving}). */
	private static void unbindMenuKey(KeyMapping menu) {
		menu.setKey(InputConstants.UNKNOWN);
		KeyMapping.resetMapping();
		MenuKeyYield.unbound(true);
	}

	/** Gives the menu key its default (Right Shift) back after {@link #unbindMenuKey}; options.txt already has it. */
	private static void restoreMenuKey(KeyMapping menu) {
		MenuKeyYield.unbound(false);
		menu.setKey(menu.getDefaultKey());
		KeyMapping.resetMapping();
	}

	/**
	 * Around every save of options.txt ({@code start}: before it is written, else after): while the menu key is unbound in memory
	 * for the step aside, options.txt gets its default (Right Shift), so the step aside stays this profile's own setting (a
	 * launcher copying keys between profiles carries nothing). The key lookup isn't rebuilt, so nothing else notices.
	 */
	public static void optionsSaving(boolean start) {
		ControlKeys mappings = keys;
		if (mappings == null || !MenuKeyYield.unbound()) {
			return;
		}
		try {
			KeyMapping menu = mappings.controlCenter();
			if (start) {
				// Only the key Flint left unbound is written as its default; a key the player just set is saved as it is.
				savingDefault = menu.isUnbound();
				if (savingDefault) {
					menu.setKey(menu.getDefaultKey());
				}
			} else if (savingDefault) {
				savingDefault = false;
				menu.setKey(InputConstants.UNKNOWN);
			}
		} catch (RuntimeException | LinkageError e) {
			YIELD.fail(e);
		}
	}

	/** Whether the save under way ({@link #optionsSaving}) writes the menu key's default for the step aside (put back after). */
	private static boolean savingDefault;

	/** Whether Flint watches for another mod answering its menu key now ({@link MenuKeyYield#watching}). */
	private static boolean watchingMenuKey(KeyMapping menu) {
		return !menu.isUnbound() && MenuKeyYield.watching(MenuKeyYield.choice(), MenuKeyYield.steppedAside(), menu.saveString(), menu.isDefault());
	}

	/** Whether the menu key is held now (for {@link MenuKeyYield#tick}); false before the keys exist. */
	private static boolean menuKeyDown() {
		ControlKeys mappings = keys;
		if (mappings == null || !YIELD.on()) {
			return false;
		}
		try {
			return Mc263ControlPlatform.physicallyDown(mappings.controlCenter());
		} catch (RuntimeException | LinkageError e) {
			YIELD.fail(e);
			return false;
		}
	}

	/**
	 * From the start of every {@code setScreen} (every line's screen hook): {@code opening} is about to show. When it is another
	 * mod's own screen opened on a fresh Right Shift press in game ({@link MenuKeyYield#verdict}), Flint steps aside (Other mods
	 * first: its menu key is unbound in memory, remembered, said once) or, with Flint menu chosen, the other screen is kept from
	 * opening (Flint's menu is up, or opens on that press). Returns whether to cancel the opening.
	 */
	public static boolean screenOpening(@Nullable Screen opening) {
		ControlKeys mappings = keys;
		if (opening == null || mappings == null || !KEYBINDS.on() || !YIELD.on() || !BetaFeatures.RIGHT_SHIFT_CUSTOMIZATION) {
			return false;
		}
		try {
			KeyMapping menu = mappings.controlCenter();
			if (menu.isUnbound() || ControlState.settingsIfLoaded() == null || Minecraft.getInstance().level == null
				|| !MenuKeyYield.otherModScreen(opening.getClass(), Screen.class)) {
				return false;
			}
			String bound = menu.saveString();
			MenuKeyChoice choice = MenuKeyYield.choice();
			boolean watching = MenuKeyYield.watching(choice, MenuKeyYield.steppedAside(), bound, menu.isDefault());
			boolean forced = MenuKeyYield.forced(choice, bound);
			Screen before = Mc263ControlPlatform.currentScreen();
			boolean pressNow = MenuKeyYield.freshPress(((com.flintclient.client.mixin.control.KeyMappingAccessor) menu).flint$clickCount() > 0,
				Mc263ControlPlatform.physicallyDown(menu), MenuKeyYield.downLastTick());
			MenuKeyYield.Verdict verdict = MenuKeyYield.verdict(watching, forced, pressNow, MenuKeyYield.sincePress(),
				before == null ? null : before.getClass().getName(), MenuKeyYield.menuKeyLast());
			if (verdict == MenuKeyYield.Verdict.BLOCK) {
				// Flint menu chosen: Right Shift is Flint's, so the other mod's screen stays closed on this press.
				FlintClient.LOGGER.info("Flint: Right Shift opens Flint's menu (chosen); {} stays closed", opening.getClass().getName());
				return true;
			}
			if (verdict == MenuKeyYield.Verdict.STEP_ASIDE) {
				MenuKeyYield.takeDeferred();
				unbindMenuKey(menu);
				MenuKeyYield.steppedAsideFor(MenuKeyYield.SCREEN_REF + opening.getClass().getName());
				Mc263NoticeToast.show(MenuKeyYield.NOTICE);
			}
		} catch (RuntimeException | LinkageError e) {
			YIELD.fail(e);
		}
		return false;
	}

	/** Whether another mod's own screen is what the game shows now ({@link MenuKeyYield#otherModScreen}). */
	private static boolean otherModScreenUp() {
		Screen now = Mc263ControlPlatform.currentScreen();
		return now != null && Minecraft.getInstance().level != null && MenuKeyYield.otherModScreen(now.getClass(), Screen.class);
	}

	/**
	 * From the end of every client tick (after other mods' end-of-tick work): Flint's menu, when its key was pressed this tick
	 * while Flint watches for another mod answering it. A mod that opened its own screen on the same press goes first (and Flint
	 * steps aside, {@link #screenOpening}); else the menu opens now, before the frame is drawn, so it is no later than before.
	 */
	public static void onTickEnd() {
		if (!MenuKeyYield.takeDeferred() || keys == null || !KEYBINDS.on()) {
			return;
		}
		try {
			if (Mc263ControlPlatform.currentScreen() == null && Minecraft.getInstance().gui.overlay() == null) {
				requestOpen();
			}
		} catch (RuntimeException | LinkageError e) {
			KEYBINDS.fail(e);
		}
	}

	/**
	 * From the start of {@code Minecraft.handleKeybinds}, once per tick while no screen or overlay is open:
	 * a press of the Control Center key opens it, else one of the HUD editor key opens that. Every queued
	 * click is consumed, so a burst of them opens it once, and a key still held from the last open or close
	 * does nothing until it's let go (Minecraft clicks mappings on key repeats too).
	 */
	public static void onKeybindTick() {
		ControlKeys mappings = keys;
		if (mappings == null || !KEYBINDS.on()) {
			return;
		}
		try {
			boolean open = takeClicks(mappings.controlCenter(), OPEN_KEY_HELD);
			boolean editor = takeClicks(mappings.hudEditor(), EDITOR_KEY_HELD);
			// A building mod's editor key is Right Shift too: where its editor opens, the press is that mod's, as without Flint.
			if (open && com.flintclient.client.thirdparty.AxiomEditorKey.takes(mappings.controlCenter())) {
				open = false;
			}
			if (open && GameState.inWorld() && Minecraft.getInstance().gui.screen() == null) {
				// Noted whatever the choice: another mod's screen opening a moment later is seen as its answer to this press.
				MenuKeyYield.pressed();
			}
			if (open && GameState.inWorld() && Minecraft.getInstance().gui.screen() == null
				&& com.flintclient.client.module.social.SocialNotices.takeAnswer()) {
				// A friend request's toast is up ("Press Right Shift to answer"): the key opens Friends on its Requests.
				com.flintclient.client.ui.FlintScreens.openFriendRequests();
			} else if (open && GameState.inWorld() && watchingMenuKey(mappings.controlCenter())) {
				// Right Shift may be another mod's too: its own key handling gets this tick to answer, then Flint's menu opens at the
				// tick's end (onTickEnd), before the frame, so no later than before.
				MenuKeyYield.defer();
			} else if (open && !otherModScreenUp()) {
				// (Another mod's own screen up now opened on a later key of the same moment, Shift + X say: it stays.)
				requestOpen();
			} else if (editor) {
				requestHudEditor();
			}
		} catch (RuntimeException | LinkageError e) {
			KEYBINDS.fail(e);
		}
	}

	/**
	 * Whether a key press is the Control Center key, for screens that open it themselves (the title screen).
	 * Screens are sent key repeats as presses, so a key still held since the Control Center closed (or since
	 * any screen change) doesn't count until it's let go; see {@link #onClientTick}.
	 */
	public static boolean isOpenKey(KeyEvent event) {
		ControlKeys mappings = keys;
		if (mappings == null || !KEYBINDS.on()) {
			return false;
		}
		try {
			return mappings.controlCenter().matches(event) && !OPEN_KEY_HELD.holding();
		} catch (RuntimeException | LinkageError e) {
			KEYBINDS.fail(e);
			return false;
		}
	}

	/** {@link #isOpenKey(KeyEvent)} for a mouse button, as the key can be bound to one. */
	public static boolean isOpenKey(MouseButtonEvent event) {
		ControlKeys mappings = keys;
		if (mappings == null || !KEYBINDS.on()) {
			return false;
		}
		try {
			return mappings.controlCenter().matchesMouse(event) && !OPEN_KEY_HELD.holding();
		} catch (RuntimeException | LinkageError e) {
			KEYBINDS.fail(e);
			return false;
		}
	}

	/** Right Shift over the game: in a world the HUD page (EDIT FLINT MODS, HUDS, shortcuts); elsewhere the window. */
	public static void requestOpen() {
		requestOpen(null);
	}

	/**
	 * Opens Flint's Right Shift menu, the one way it opens: over a world (no {@code parent}) the HUD page
	 * ({@link HudPageScreen}), from which EDIT FLINT MODS opens the window; otherwise, or when the HUD editor is off this
	 * session, the window itself ({@link ModMenuScreen}), and closing it returns to {@code parent} (the title screen, say).
	 */
	public static void requestOpen(@Nullable Screen parent) {
		if (!BetaFeatures.RIGHT_SHIFT_CUSTOMIZATION) {
			return;
		}
		// The Old Right Shift menu (1.0.8) opens on its HUD page over a world, as 1.0.8 did; EDIT FLINT MODS opens its window.
		if (parent == null && com.flintclient.client.control.rshift.RightShiftMenu.old() && GameState.inWorld() && HudEditor.available()) {
			requestHudEditor();
			return;
		}
		openWindow(parent);
	}

	/** Opens the window ({@link ModMenuScreen}); closing it returns to {@code parent} (the HUD page, say). */
	public static void openWindow(@Nullable Screen parent) {
		if (!BetaFeatures.RIGHT_SHIFT_CUSTOMIZATION) {
			return;
		}
		holdKeys();
		if (!OPEN.on()) {
			return;
		}
		try {
			Minecraft minecraft = Minecraft.getInstance();
			if (com.flintclient.client.control.rshift.RightShiftMenu.isWindow(minecraft.gui.screen())) {
				return;
			}
			// The Right Shift menu the player picked: the Flint menu (New UI) or the 1.0.8 window (Old UI).
			minecraft.gui.setScreen((Screen) com.flintclient.client.control.rshift.RightShiftMenu.window(parent));
		} catch (RuntimeException | LinkageError e) {
			OPEN.fail(e);
		}
	}

	/**
	 * From {@link ModMenuScreen}, when building, drawing or handling input threw: reported once and the "open" path
	 * turned off for the session, so the key can't keep reopening a screen that fails. The screen itself steps aside.
	 */
	public static void screenFailed(Throwable error) {
		OPEN.fail(error);
	}

	/** Opens the HUD page over the game; it needs a world, so elsewhere nothing happens. */
	public static void requestHudEditor() {
		if (!BetaFeatures.RIGHT_SHIFT_CUSTOMIZATION) {
			return;
		}
		holdKeys();
		if (!OPEN.on() || !GameState.inWorld() || !HudEditor.available()) {
			return;
		}
		try {
			Minecraft minecraft = Minecraft.getInstance();
			if (!com.flintclient.client.control.rshift.RightShiftMenu.isHudPage(minecraft.gui.screen())) {
				// The Old Right Shift menu's HUD page (1.0.8: logo, EDIT FLINT MODS, HUDS, shortcuts) or the 1.0.9 HUD editor.
				minecraft.gui.setScreen(com.flintclient.client.control.rshift.RightShiftMenu.old()
					? (Screen) com.flintclient.client.control.rshift.RightShiftMenu.overGame(true) : new HudPageScreen(null));
			}
		} catch (RuntimeException | LinkageError e) {
			OPEN.fail(e);
		}
	}

	/**
	 * From {@code Hud.extractRenderState}, every frame the HUD is drawn, just before chat: draws Flint's HUD.
	 * Not called while the HUD is hidden (F1) or under the loading screen. Must not allocate.
	 */
	public static void renderHud(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (!HUD.on() || com.flintclient.client.clips.pov.PovViewer.viewing) {
			return;
		}
		try {
			drawHud(graphics, deltaTracker);
		} catch (RuntimeException | LinkageError e) {
			HUD.fail(e);
		}
	}

	/** From {@code Hud.extractRenderState}, every frame: whether vanilla's effect icons should be left out. */
	public static boolean hideVanillaEffects() {
		if (!EFFECTS.on()) {
			return false;
		}
		try {
			return effectsModuleHidesVanilla();
		} catch (RuntimeException | LinkageError e) {
			EFFECTS.fail(e);
			return false;
		}
	}

	/**
	 * From the mouse hook: a click (a press) of {@code button}, numbered as {@code InputConstants} numbers
	 * them, that reached gameplay. Left and right clicks made in a world are counted for CPS.
	 */
	public static void onClick(int button) {
		if (!CLICKS.on()) {
			return;
		}
		int counted = button == InputConstants.MOUSE_BUTTON_LEFT ? CpsCounter.LEFT : button == InputConstants.MOUSE_BUTTON_RIGHT ? CpsCounter.RIGHT : -1;
		if (counted < 0) {
			return;
		}
		try {
			if (PLATFORM.gameplayHasInput()) {
				CPS.press(counted, nowMillis());
			}
		} catch (RuntimeException | LinkageError e) {
			CLICKS.fail(e);
		}
	}

	/** Recent clicks, for the CPS module: {@code cps().countLastSecond(CpsCounter.LEFT, nowMillis())}. */
	public static CpsCounter cps() {
		return CPS;
	}

	/** The clock {@link #cps()} is fed from, in milliseconds. */
	public static long nowMillis() {
		return System.nanoTime() / 1_000_000L;
	}

	/** Flint's key bindings, or null before options load or if they couldn't be created. */
	public static @Nullable ControlKeys keys() {
		return keys;
	}

	/** Minecraft-facing state and services for the Control Center screens and HUD. */
	public static ControlPlatform platform() {
		return PLATFORM;
	}

	/**
	 * Plays one of Flint's interface sounds ({@code event}, as "ui.open") at {@code volume} (0 to 1); the caller,
	 * {@code sound.MenuSounds}, decides whether it sounds. A failure here turns the sounds off instead of reaching the screen.
	 */
	public static void playMenuSound(String event, float volume) {
		if (!SOUND.on()) {
			return;
		}
		try {
			PLATFORM.playUiSound(event, volume);
		} catch (RuntimeException | LinkageError e) {
			SOUND.fail(e);
		}
	}

	/**
	 * The menu hint ({@link com.flintclient.client.control.store.MenuHint}: until the menu is first opened, on at most three
	 * launches): on the first tick with the player in a world and nothing else on screen (so never over a loading screen),
	 * Flint's small "RShift · Flint menu" toast with the key actually bound; counted and saved at once. Each tick costs a field
	 * read once it has been dealt with. A toast never takes input from the game.
	 */
	private static void tickHint() {
		// Nothing to advertise while the Right Shift customization is off.
		if (!BetaFeatures.RIGHT_SHIFT_CUSTOMIZATION || com.flintclient.client.control.store.MenuHint.settled() || !HINT.on()) {
			return;
		}
		try {
			Minecraft minecraft = Minecraft.getInstance();
			if (minecraft.level == null || minecraft.player == null || minecraft.gui.screen() != null || minecraft.gui.overlay() != null) {
				return;
			}
			ControlKeys mappings = keys;
			boolean bound = mappings != null && KEYBINDS.on() && !mappings.controlCenter().isUnbound();
			if (com.flintclient.client.control.store.MenuHint.poll(true, bound) && mappings != null) {
				minecraft.gui.toastManager().addToast(new com.flintclient.client.control.platform.Mc263HintToast(
					Mc263ControlPlatform.keyName(mappings.controlCenter()).getString()));
			}
		} catch (RuntimeException | LinkageError e) {
			HINT.fail(e);
		}
	}

	/** Consumes every queued click of {@code mapping} and answers whether they should act. */
	private static boolean takeClicks(KeyMapping mapping, ReleaseLatch held) {
		boolean clicked = false;
		while (mapping.consumeClick()) {
			clicked = true;
		}
		// An unbound mapping is clicked by any key Minecraft can't identify (scancode 0), so it never acts.
		return clicked && !mapping.isUnbound() && !held.holding();
	}

	private static void watchRelease(ReleaseLatch latch, KeyMapping mapping) {
		if (latch.holding()) {
			latch.observe(Mc263ControlPlatform.physicallyDown(mapping));
		}
	}

	// Both keys, since either may be the one still held; a key that isn't is let go at once by watchRelease.
	private static void holdKeys() {
		OPEN_KEY_HELD.arm();
		EDITOR_KEY_HELD.arm();
	}

	private static void drawHud(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		com.flintclient.client.control.platform.Mc263Overlay.render(graphics, deltaTracker);
		HudRenderer.render(com.flintclient.client.platform.Frame.of(graphics));
	}

	private static boolean effectsModuleHidesVanilla() {
		return HudRenderer.hideVanillaEffects();
	}

	private static void turnedOff(String path, Throwable error) {
		FlintClient.LOGGER.warn("Flint Control Center: the {} hook failed; it's off for the rest of this session", path, error);
	}
}
