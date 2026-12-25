package com.flintclient.legacy;

import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.rshift.Catalog;
import com.flintclient.legacy.mixin.KeyBindingAccessor;
import com.flintclient.legacy.mods.Combat;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import com.flintclient.legacy.shared.Engine189;
import com.flintclient.legacy.shared.Shared;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.KeyBinding;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Flint on 1.8.9: its mods (the 1.8.9 backends of Flint's shared modules), Flint's shared settings ({@link Shared}) and its two
 * keys (the Flint menu, Right Shift; Zoom, C), both in Minecraft's own Controls under "Flint Client" and kept in step with the
 * shared settings. The mixins call in here; a mod that throws is switched off for the session (and logged once) instead of
 * taking the game down.
 */
public final class Flint {
	public static final Logger LOG = LogManager.getLogger("Flint");
	public static final String KEY_CATEGORY = "Flint Client";
	private static Modules modules;
	private static KeyBinding menuKey;
	private static KeyBinding zoomKey;
	private static final Set<String> FAULTED = new HashSet<String>();
	/** Drawing the shared HUD threw: it stays off for the session (as on every line), and the error is logged once. */
	private static boolean hudFailed;
	private static boolean[] toggleWasDown = new boolean[0];
	/** General › Profiles › Next profile (1.0.9): its key, held last tick. */
	private static boolean nextProfileWas;
	/** The codes last put in step between each key binding and its shared setting (menu, zoom). */
	private static final int[] synced = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};

	private Flint() {
	}

	static void init(Path configDir) {
		Shared.init(configDir);
		modules = new Modules();
		// The shared Right Shift catalog lists only what 1.8.9 runs (its mods' backends, the settings they honour).
		Catalog.engine(new Engine189(modules));
		keys();
		syncKeys(true);
		toggleWasDown = new boolean[modules.array().length];
		for (Module m : modules.array()) {
			m.sync();
		}
		LOG.info("Flint Client for Minecraft 1.8.9: {} mods", modules.all().size());
	}

	public static boolean ready() {
		return modules != null;
	}

	public static Modules modules() {
		return modules;
	}

	public static KeyBinding menuKey() {
		return menuKey;
	}

	public static KeyBinding zoomKey() {
		return zoomKey;
	}

	/** Flint's keys, for Minecraft's options (so they are saved in options.txt and listed in Controls). */
	public static synchronized KeyBinding[] keys() {
		if (menuKey == null) {
			// Made on first use: Minecraft may read its options before Fabric starts Flint.
			menuKey = new KeyBinding("Flint Menu", Keyboard.KEY_RSHIFT, KEY_CATEGORY);
			zoomKey = new KeyBinding("Zoom", Keyboard.KEY_C, KEY_CATEGORY);
		}
		if (!com.flintclient.client.FlintFeatures.RECAP) {
			// a release built without Recap: no Save clip key in Minecraft's Controls
			return new KeyBinding[] {menuKey, zoomKey, com.flintclient.legacy.cosmetics.Emotes189.key()};
		}
		return new KeyBinding[] {menuKey, zoomKey, com.flintclient.legacy.cosmetics.Emotes189.key(), com.flintclient.legacy.recap.Recap189.saveKey()};
	}

	/**
	 * Keeps the Zoom key binding and the shared Zoom key setting in step: a change in Minecraft's Controls goes to the shared
	 * setting, a change in Flint's menu (or a new profile) to the binding. At start-up ({@code first}) the shared setting wins, so a
	 * key chosen on another Minecraft line holds here too. (The menu's key is Minecraft's binding itself, as on every line.)
	 */
	private static void syncKeys(boolean first) {
		sync(1, zoomKey, modules.zoom.key, first);
		// Recap's Save clip key (F8), the same way.
		com.flintclient.legacy.mods.Recap recap = modules.recap;
		if (recap != null) {
			sync(2, com.flintclient.legacy.recap.Recap189.saveKey(), recap.saveKey, first);
		}
	}

	private static void sync(int i, KeyBinding binding, Setting.Key setting, boolean first) {
		int bound = binding.getKeyCode();
		int shared = setting.code();
		if (bound == shared) {
			synced[i] = bound;
			return;
		}
		if (!first && bound != synced[i]) {
			setting.set(bound);
			synced[i] = bound;
			return;
		}
		binding.setKeyCode(shared);
		KeyBinding.resetMapping();
		synced[i] = shared;
		Minecraft mc = Minecraft.getInstance();
		if (mc.options != null && !first) {
			mc.options.save();
		}
	}

	public static void save() {
		Shared.save();
	}

	/** Whether {@code key} is held (by its own input, not by a mod holding it for you). */
	public static boolean physicallyDown(KeyBinding key) {
		return key != null && ((KeyBindingAccessor) key).flint$pressed();
	}

	/** A mod failed: it is switched off for the session. */
	public static void fault(Module m, Throwable e) {
		// Logged once with its stack by the safety net, which keeps the record the QA crash sweep reads and queues the notice the
		// next tick shows ("Flint turned off Zoom after an error"); a mod only 1.8.9 has is logged once here.
		if (com.flintclient.client.control.model.ModuleRegistry.indexOf(m.id) >= 0) {
			// Off for the session only (Module.enabled reads Faults): switching it off in its state saved "off" to disk at the next
			// world leave or quit, so one stray exception turned the mod off for good.
			com.flintclient.client.control.feature.Faults.moduleFailed(m.id, "running", e);
			m.sync();
			return;
		} else if (FAULTED.add(m.id)) {
			LOG.error("Flint switched off " + m.name + " after an error", e);
		}
		m.setEnabled(false);
	}

	/** The shared HUD threw while drawing: logged once; Flint's HUD stays off for the rest of the session. */
	public static void hudFailed(Throwable e) {
		if (!hudFailed) {
			hudFailed = true;
			LOG.error("Flint's HUD failed while drawing; it's off for the rest of this session", e);
		}
	}

	/** Whether the shared HUD is drawn (it is, unless it failed this session). */
	public static boolean hudOn() {
		return !hudFailed;
	}

	/** Every client tick (before Minecraft handles input). */
	/** Whether the Right Shift menu has been readied for its first opening (ModMenuScreen.warmUp, as on the other lines). */
	private static boolean menuWarm;
	/** Whether a world was loaded at the last tick (the season panorama follows it). */
	private static boolean seasonInWorld;

	public static void tick(Minecraft mc) {
		if (!menuWarm && mc.screen != null) {
			// The first screen is up: the menu's catalog, card pictures and classes and its icon font are made ahead on
			// the warm-up thread, as on the other lines (their ControlCenter does it; 1.8.9 has its own). The first opening took
			// 110 ms here (QA R20), every later one about 5.
			menuWarm = true;
			try {
				com.flintclient.client.control.rshift.ModMenuScreen.warmUp();
				com.flintclient.client.platform.Services.warmUp(() -> {
					try {
						com.flintclient.client.platform.GlyphRaster.pixels(0xF013, 16); // reads the icon font
					} catch (RuntimeException | LinkageError e) {
						LOG.debug("Flint: couldn't read the menu's icon font ahead; the first opening does", e);
					}
				});
			} catch (RuntimeException | LinkageError e) {
				LOG.warn("Flint: couldn't ready the Right Shift menu ahead; it loads when first opened", e);
			}
		}
		// What Flint switched off or closed after an error, said once (Faults: one notice for several at once).
		String fault = com.flintclient.client.control.feature.Faults.takeNotice();
		if (fault != null) {
			try {
				GameFolders.notice(mc, fault);
			} catch (RuntimeException e) {
				LOG.debug("Flint: couldn't show a notice", e);
			}
		}
		try {
			tickMenuKey(mc);
		} catch (RuntimeException | LinkageError e) {
			LOG.warn("Flint: the Right Shift choice failed", e);
		}
		// Winter Music on the title screen and menus while the winter event is on (nothing in a world once faded out).
		WinterMusic189.tick(mc);
		// The season's Village panorama (65 MB of video memory) is freed while a world is played, decoded again when it is left.
		boolean inWorldNow = mc.world != null;
		if (inWorldNow != seasonInWorld) {
			seasonInWorld = inWorldNow;
			try {
				if (inWorldNow) {
					com.flintclient.client.season.SeasonScene.worldJoined();
					// Flint Live's two pictures too (the scene stays built for the next menu).
					com.flintclient.client.backdrop.LiveBackdrop.release();
				} else {
					com.flintclient.client.season.SeasonScene.worldLeft();
				}
			} catch (RuntimeException | LinkageError e) {
				LOG.debug("Flint: the season's panorama couldn't follow the world", e);
			}
		}
		// Packs and worlds put into the game's folders in a form it can't read (a .rar, a pack a folder down), made readable.
		try {
			GameFolders.tick(mc);
		} catch (RuntimeException | LinkageError e) {
			LOG.warn("Flint: looking after the game's folders stopped", e);
		}
		// Resource packs the Flint app added while the game runs, shown at once (.flint-packs.json, looked at once a second).
		LivePacks189.tick(mc);
		// Instant Swap: nothing unless a swap is going on (the Library closed after a mod changed, or this is a standby game).
		try {
			com.flintclient.client.module.social.InstantSwap.tick();
		} catch (RuntimeException | LinkageError e) {
			LOG.warn("Flint: Instant Swap failed", e);
		}
		if (modules == null) {
			return;
		}
		// Where you are for the server rules (before the mods sync: a mod a server keeps off goes off this tick).
		ServerRules189.tick(mc);
		com.flintclient.client.control.hud.render.HudRenderer.tick();
		// Recap: the card's settings to the clips engine (a revision compare unless they changed).
		try {
			if (com.flintclient.client.FlintFeatures.RECAP) {
				com.flintclient.legacy.recap.Recap189.tick();
			}
		} catch (RuntimeException | LinkageError e) {
			LOG.warn("Flint: Recap's settings couldn't reach its engine", e);
		}
		// GUI Scale (with the half steps 1.5, 2.5, 3.5): a change refits the GUI at once (GuiScale189, WindowScaleMixin).
		try {
			GuiScale189.poll(mc);
		} catch (RuntimeException | LinkageError e) {
			LOG.warn("Flint: GUI Scale couldn't refit the GUI", e);
		}
		// Smooth screen sharing (the shared switch): the game's GPU work behind a screen capture's while it is in a window or the
		// borderless fullscreen window (not exclusive fullscreen, as on every line); a field check unless it changed.
		com.flintclient.client.perf.GpuPriority.apply(com.flintclient.client.control.ControlState.settings().gameBool(
			com.flintclient.client.control.model.GameOptions.SMOOTH_SHARING) && (!mc.options.fullscreen || BorderlessWindow189.active()));
		Presence.tick(mc);
		StoreCapes189.tick(mc);
		// The 3D cosmetics and emotes (they hear the Store capes' lookups).
		com.flintclient.legacy.cosmetics.Cosmetics189.tick(mc);
		FriendNotices189.tick(mc);
		tickHint(mc);
		syncKeys(false);
		// The waypoints of the world or server you are in, whether Waypoints is on or not: the menu's list shows and adds them.
		com.flintclient.legacy.mods.Waypoints.refreshWorld();
		Module[] all = modules.array();
		for (Module m : all) {
			m.sync();
		}
		// Backups: the backup made after leaving a world needs ticks without one too.
		try {
			modules.backups.everyTick(mc);
		} catch (RuntimeException e) {
			fault(modules.backups, e);
		}
		// Discord: the report (and its removal when the mod is switched off) in the menus too.
		try {
			modules.discord.everyTick(mc);
		} catch (RuntimeException e) {
			fault(modules.discord, e);
		}
		if (mc.world == null || mc.player == null) {
			modules.reconnect.leftWorld();
			return;
		}
		Combat.tick();
		int nextCode = modules.general.nextProfileKey.code();
		boolean nextDown = nextCode != 0 && mc.screen == null && (nextCode > 0 ? Keyboard.isKeyDown(nextCode) : Mouse.isButtonDown(nextCode + 100));
		if (nextDown && !nextProfileWas) {
			String said = com.flintclient.client.control.rshift.ProfileCycle.next();
			if (said != null) {
				mc.gui.setOverlayMessage(said, false);
			}
		}
		nextProfileWas = nextDown;
		boolean modKeys = Shared.settings().gameBool(GameOptions.MOD_KEYS);
		// General › Notifications › Mod on/off notice (1.0.9): every mod says so.
		boolean noticeAll = Shared.settings().gameBool(GameOptions.MOD_KEY_NOTICES);
		for (int i = 0; i < all.length; i++) {
			Module m = all[i];
			int code = m.toggleKey.code();
			// Followed while a screen is open too: a key still held from closing a screen isn't a fresh press when it goes.
			boolean down = modKeys && code != 0 && (code > 0 ? Keyboard.isKeyDown(code) : Mouse.isButtonDown(code + 100));
			if (down && !toggleWasDown[i] && mc.screen == null) {
				// The saved choice (a mod a server keeps off still switches; it shows as off there).
				m.setEnabled(!m.state().enabled());
				if (noticeAll || m.toggleNotify.on()) {
					mc.gui.setOverlayMessage(m.name + (m.enabled() ? " §aon" : " §7off"), false);
				}
			}
			toggleWasDown[i] = down;
			if (m.enabled()) {
				try {
					m.tick();
				} catch (RuntimeException e) {
					fault(m, e);
				}
			}
		}
	}


	/**
	 * The menu hint ({@code store.MenuHint}: until the menu is first opened, on at most three launches): on the first tick with
	 * the player in a world and nothing on screen, the small "RShift · Flint menu" capsule with the key actually bound
	 * ({@link FriendNotices189#showHint}). A field read once it has been dealt with.
	 */
	private static void tickHint(Minecraft mc) {
		if (menuKey == null || com.flintclient.client.control.store.MenuHint.settled()) {
			return;
		}
		try {
			boolean playing = mc.world != null && mc.player != null && mc.screen == null;
			String key = com.flintclient.legacy.shared.KeyNames189.name(menuKey.getKeyCode());
			if (com.flintclient.client.control.store.MenuHint.poll(playing, !key.isEmpty())) {
				FriendNotices189.showHint(com.flintclient.client.platform.Keys.displayName(key));
			}
		} catch (RuntimeException | LinkageError e) {
			LOG.warn("Flint: the menu hint failed", e);
		}
	}
	/** After Minecraft handled this tick's input: the menu key opens the HUD page. */
	public static void afterInput(Minecraft mc) {
		if (menuKey == null) {
			return;
		}
		// Recap's Save clip key (F8).
		try {
			if (com.flintclient.client.FlintFeatures.RECAP) {
				com.flintclient.legacy.recap.Recap189.afterInput(mc);
			}
		} catch (RuntimeException | LinkageError e) {
			LOG.warn("Flint: Recap's save key failed", e);
		}
		while (menuKey.consumeClick()) {
			if (mc.screen == null && mc.world != null) {
				// Noted for MenuKeyYield: a mod that opens its own screen on this press a moment later still counts as answering it.
				com.flintclient.client.control.feature.MenuKeyYield.pressed();
			}
			if (mc.screen == null && mc.world != null && com.flintclient.client.module.social.SocialNotices.takeAnswer()) {
				// A friend request's card is up ("Press Right Shift to answer"): the key opens Friends on its Requests.
				com.flintclient.client.ui.FlintScreens.openFriendRequests();
			} else if (mc.screen == null && mc.world != null && watchingMenuKey()) {
				// Right Shift may be another mod's too: as on every line, its own handling gets the rest of this tick to answer, and
				// Flint's menu opens at the very end of the tick (onTickEnd), before the frame, so no later than before.
				com.flintclient.client.control.feature.MenuKeyYield.defer();
			} else if (mc.screen == null && mc.world != null) {
				// The Right Shift menu the player picked (RightShiftMenu: the 1.0.9 Flint menu, or the 1.0.8 HUD page).
				mc.openScreen((net.minecraft.client.gui.screen.Screen) com.flintclient.client.control.rshift.RightShiftMenu.overGame(com.flintclient.client.control.editor.HudEditor.available()));
			}
		}
		int code = menuKey.getKeyCode();
		menuDownAtEnd = code > 0 && Keyboard.isKeyDown(code);
	}

	/**
	 * The very end of every tick ({@code mixin.MenuKeyTickEnd189Mixin}, after other mods' end-of-tick work): Flint's menu, when
	 * its key was pressed this tick while Flint watches for another mod answering it ({@link #afterInput}), unless a screen came
	 * up meanwhile (that mod answered: Flint steps aside, {@link #screenOpening}).
	 */
	public static void onTickEnd(Minecraft mc) {
		if (!com.flintclient.client.control.feature.MenuKeyYield.takeDeferred()) {
			return;
		}
		try {
			if (mc.screen == null && mc.world != null) {
				// The Right Shift menu the player picked (RightShiftMenu: the 1.0.9 Flint menu, or the 1.0.8 HUD page).
				mc.openScreen((net.minecraft.client.gui.screen.Screen) com.flintclient.client.control.rshift.RightShiftMenu.overGame(com.flintclient.client.control.editor.HudEditor.available()));
			}
		} catch (RuntimeException | LinkageError e) {
			LOG.warn("Flint: couldn't open the Flint menu", e);
		}
	}

	/** A key or mouse button went down ({@code mixin.MenuKeyInput189Mixin}; buttons come as negative codes): MenuKeyYield.downEvent. */
	public static void inputDown(int code) {
		com.flintclient.client.control.feature.MenuKeyYield.downEvent(code == Keyboard.KEY_RSHIFT);
	}

	/** Whether the menu key was checked against other mods' key bindings (once, when the first screen is up). */
	private static boolean menuKeyChecked;
	/** Whether the save under way ({@link #optionsSaving}) writes the menu key's default for the step aside (put back after). */
	private static boolean savingDefault;
	/** Whether the menu key was held at the end of the last tick (a press in this tick's key events is fresh). */
	private static boolean menuDownAtEnd;

	/**
	 * Right Shift shared with another mod ({@code MenuKeyYield}), at the start of every tick: the session's tick count, the
	 * choice changed in the menu (either choice gives the menu Right Shift back), a key the player set while Flint had stepped
	 * aside (theirs: the step aside is forgotten), the step aside kept in memory (unbound this session, options.txt untouched),
	 * and once, another mod's key binding on Right Shift (Flint's menu key, at its default, steps aside as on every line).
	 */
	private static void tickMenuKey(Minecraft mc) {
		com.flintclient.client.control.feature.MenuKeyYield.tick(menuDownAtEnd);
		if (menuKey == null) {
			return;
		}
		com.flintclient.client.control.feature.MenuKeyYield.Change change = com.flintclient.client.control.feature.MenuKeyYield.poll();
		if (change != com.flintclient.client.control.feature.MenuKeyYield.Change.NONE) {
			if (com.flintclient.client.control.feature.MenuKeyYield.unbound()) {
				com.flintclient.client.control.feature.MenuKeyYield.unbound(false);
				setMenuKeyCode(Keyboard.KEY_RSHIFT);
			} else if (change == com.flintclient.client.control.feature.MenuKeyYield.Change.TAKE_BACK && menuKey.getKeyCode() == 0) {
				// Flint menu picked with no key on the menu at all: Right Shift is what was asked for (and saved).
				setMenuKeyCode(Keyboard.KEY_RSHIFT);
				if (mc.options != null) {
					mc.options.save();
				}
			}
		}
		if (com.flintclient.client.control.feature.MenuKeyYield.unbound() && menuKey.getKeyCode() != 0) {
			// Bound in Controls or in Settings while Flint had stepped aside: the player's key.
			com.flintclient.client.control.feature.MenuKeyYield.playerBoundKey(
				com.flintclient.legacy.shared.KeyNames189.name(menuKey.getKeyCode()));
		}
		if (com.flintclient.client.control.ControlState.settingsIfLoaded() == null) {
			return;
		}
		boolean firstCheck = !menuKeyChecked && mc.screen != null && mc.options != null;
		if (firstCheck) {
			menuKeyChecked = true;
			// Every mod's keys exist now: what Flint stepped aside for may have left the profile (forgotten quietly).
			com.flintclient.client.control.feature.MenuKeyYield.forgetIfGone(name -> bindingNamed(mc, name));
		}
		if (com.flintclient.client.control.feature.MenuKeyYield.unbound() && !com.flintclient.client.control.feature.MenuKeyYield.steppedAside()) {
			// Asked again (the row's reset) or forgotten: Right Shift is the menu's again.
			com.flintclient.client.control.feature.MenuKeyYield.unbound(false);
			setMenuKeyCode(Keyboard.KEY_RSHIFT);
		}
		int code = menuKey.getKeyCode();
		if (!com.flintclient.client.control.feature.MenuKeyYield.unbound() && com.flintclient.client.control.feature.MenuKeyYield.shouldUnbind(
			com.flintclient.client.control.feature.MenuKeyYield.choice(), com.flintclient.client.control.feature.MenuKeyYield.steppedAside(),
			com.flintclient.legacy.shared.KeyNames189.name(code), code == Keyboard.KEY_RSHIFT)) {
			unbindMenuKey();
		}
		if (firstCheck && watchingMenuKey()) {
			// Another mod's key binding on Right Shift; the game's own (Sneak the player put there, say) are left to Controls.
			java.util.Set<Object> game = gameBindings(mc.options);
			for (KeyBinding other : mc.options.keyBindings) {
				if (other != null && other != menuKey && other.getKeyCode() == Keyboard.KEY_RSHIFT && !isFlintKey(other) && !game.contains(other)) {
					unbindMenuKey();
					com.flintclient.client.control.feature.MenuKeyYield.steppedAsideFor(
						com.flintclient.client.control.feature.MenuKeyYield.KEY_REF + other.getName());
					FriendNotices189.show(com.flintclient.client.control.feature.MenuKeyYield.NOTICE);
					break;
				}
			}
		}
	}

	/** Whether a key binding named {@code name} exists (another mod's key still in the game). */
	private static boolean bindingNamed(Minecraft mc, String name) {
		for (KeyBinding k : mc.options.keyBindings) {
			if (k != null && name.equals(k.getName())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * The game's own key bindings: those its options object holds in its own fields (Attack, Sneak, the hotbar slots...); other
	 * mods' are only in the options' list. Read by type, whatever the fields are named.
	 */
	private static java.util.Set<Object> gameBindings(Object options) {
		java.util.Set<Object> found = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		for (Class<?> k = options.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
			for (java.lang.reflect.Field f : k.getDeclaredFields()) {
				if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
					continue;
				}
				boolean one = KeyBinding.class.isAssignableFrom(f.getType());
				boolean many = f.getType().isArray() && KeyBinding.class.isAssignableFrom(f.getType().getComponentType());
				if (!one && !many) {
					continue;
				}
				try {
					f.setAccessible(true);
					Object v = f.get(options);
					if (one && v != null) {
						found.add(v);
					} else if (many && v != null && java.lang.reflect.Array.getLength(v) <= 9) {
						// The hotbar slots (nine); the whole list (every mod's keys too) is never taken as the game's.
						for (int i = 0; i < java.lang.reflect.Array.getLength(v); i++) {
							Object e = java.lang.reflect.Array.get(v, i);
							if (e != null) {
								found.add(e);
							}
						}
					}
				} catch (RuntimeException | IllegalAccessException e) {
					// A field that can't be read: not counted.
				}
			}
		}
		return found;
	}

	private static boolean isFlintKey(KeyBinding binding) {
		for (KeyBinding own : keys()) {
			if (own == binding) {
				return true;
			}
		}
		return false;
	}

	/** Whether Flint watches for another mod answering its menu key: Other mods first, the key on Right Shift at its default. */
	private static boolean watchingMenuKey() {
		int code = menuKey == null ? 0 : menuKey.getKeyCode();
		String bound = com.flintclient.legacy.shared.KeyNames189.name(code);
		return code != 0 && com.flintclient.client.control.feature.MenuKeyYield.watching(
			com.flintclient.client.control.feature.MenuKeyYield.choice(), com.flintclient.client.control.feature.MenuKeyYield.steppedAside(),
			bound, code == Keyboard.KEY_RSHIFT);
	}

	/** Sets the menu key in memory (and Minecraft's key lookup); saving options.txt is the caller's. */
	private static void setMenuKeyCode(int code) {
		menuKey.setKeyCode(code);
		KeyBinding.resetMapping();
	}

	/** Leaves the menu key unbound in memory only: options.txt keeps Right Shift ({@link #optionsSaving}). */
	private static void unbindMenuKey() {
		setMenuKeyCode(0);
		com.flintclient.client.control.feature.MenuKeyYield.unbound(true);
	}

	/**
	 * Around every save of options.txt ({@code start}: before it is written, else after): while the menu key is unbound in memory
	 * for the step aside, the file gets its default (Right Shift), so the step aside stays this profile's own setting. The key
	 * lookup isn't rebuilt, so nothing else notices.
	 */
	public static void optionsSaving(boolean start) {
		if (menuKey == null || !com.flintclient.client.control.feature.MenuKeyYield.unbound()) {
			return;
		}
		if (start) {
			// Only the key Flint left unbound is written as its default; a key the player just set is saved as it is.
			savingDefault = menuKey.getKeyCode() == 0;
			if (savingDefault) {
				menuKey.setKeyCode(Keyboard.KEY_RSHIFT);
			}
		} else if (savingDefault) {
			savingDefault = false;
			menuKey.setKeyCode(0);
		}
	}

	/**
	 * From {@code Minecraft.openScreen}, before anything else: {@code opening} is about to show. Another mod's own screen on a
	 * fresh Right Shift press in game is that mod's answer to the key ({@code MenuKeyYield.verdict}): with Other mods first Flint
	 * steps aside (its menu key unbound in memory, remembered, said once); with Flint menu chosen, the other screen is kept from
	 * opening. Returns whether to cancel the opening.
	 */
	public static boolean screenOpening(Minecraft mc, net.minecraft.client.gui.screen.Screen opening) {
		if (opening == null || menuKey == null || mc.world == null || menuKey.getKeyCode() == 0
			|| com.flintclient.client.control.ControlState.settingsIfLoaded() == null
			|| !com.flintclient.client.control.feature.MenuKeyYield.otherModScreen(opening.getClass(), net.minecraft.client.gui.screen.Screen.class)) {
			return false;
		}
		try {
			int code = menuKey.getKeyCode();
			String bound = com.flintclient.legacy.shared.KeyNames189.name(code);
			com.flintclient.client.control.model.MenuKeyChoice choice = com.flintclient.client.control.feature.MenuKeyYield.choice();
			boolean watching = watchingMenuKey();
			boolean forced = com.flintclient.client.control.feature.MenuKeyYield.forced(choice, bound);
			net.minecraft.client.gui.screen.Screen before = mc.screen;
			boolean pressNow = com.flintclient.client.control.feature.MenuKeyYield.freshPress(((KeyBindingAccessor) menuKey).flint$clickCount() > 0,
				code > 0 && Keyboard.isKeyDown(code),
				com.flintclient.client.control.feature.MenuKeyYield.downLastTick());
			com.flintclient.client.control.feature.MenuKeyYield.Verdict verdict = com.flintclient.client.control.feature.MenuKeyYield.verdict(
				watching, forced, pressNow, com.flintclient.client.control.feature.MenuKeyYield.sincePress(),
				before == null ? null : before.getClass().getName(), com.flintclient.client.control.feature.MenuKeyYield.menuKeyLast());
			if (verdict == com.flintclient.client.control.feature.MenuKeyYield.Verdict.BLOCK) {
				LOG.info("Flint: Right Shift opens Flint's menu (chosen); {} stays closed", opening.getClass().getName());
				return true;
			}
			if (verdict == com.flintclient.client.control.feature.MenuKeyYield.Verdict.STEP_ASIDE) {
				com.flintclient.client.control.feature.MenuKeyYield.takeDeferred();
				unbindMenuKey();
				com.flintclient.client.control.feature.MenuKeyYield.steppedAsideFor(
					com.flintclient.client.control.feature.MenuKeyYield.SCREEN_REF + opening.getClass().getName());
				FriendNotices189.show(com.flintclient.client.control.feature.MenuKeyYield.NOTICE);
			}
		} catch (RuntimeException | LinkageError e) {
			LOG.warn("Flint: couldn't check a screen against the Right Shift choice", e);
		}
		return false;
	}
}
