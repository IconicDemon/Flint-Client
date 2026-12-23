/*
 * Toast Control's rules, after ToastControl by Shadows_of_Fire (Brennan Ward) and its Fabric port by 1influence.
 * Copyright (c) 2019 Brennan Ward. MIT License: see META-INF/licenses/MIT-ToastControl.txt.
 */
package com.flintclient.client.control.platform;

import com.flintclient.client.FlintClient;
import com.flintclient.client.control.feature.Mods;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.UtilityMods.ToastControl;
import com.flintclient.client.platform.HostScreen;
import com.flintclient.client.ui.kit.KitScreen;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.AdvancementToast;
import net.minecraft.client.gui.components.toasts.RecipeToast;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.TutorialToast;
import org.joml.Matrix3x2fStack;

/**
 * Toast Control (ToastControl's rules), called from {@code ToastManagerMixin} and {@code ToastInstanceMixin}: which toasts
 * are blocked (by kind, all vanilla or all modded ones, by class, or every one), how many show at once, how long each must
 * stay, whether they slide, which side they come from (or down from the top, the newest first) and the offsets; the clear
 * key empties the screen and the queue. Flint adds the toast's own sound and a scale. The music "Now playing" toast is
 * Minecraft's own setting and is left alone. Whatever Toast Control says, a toast that isn't Flint's waits while a Flint
 * screen is open ({@link #held}). Fault-isolated.
 */
public final class Mc263Toasts {
	private static final int TOASTS = Mods.index(ToastControl.ID);
	private static final HookGuard GUARD = new HookGuard("toasts",
		(path, error) -> FlintClient.LOGGER.warn("Flint: the {} hook failed; it's off for this session", path, error));
	/** Holding toasts back behind Flint's screens ({@link #held}): its own path, so a failure there leaves Toast Control on. */
	private static final HookGuard HOLD_GUARD = new HookGuard("toasts behind Flint screens",
		(path, error) -> FlintClient.LOGGER.warn("Flint: the {} hook failed; it's off for this session", path, error));
	/** ToastControl stacks toasts 32 units apart, whatever their height. */
	private static final int SLOT_HEIGHT = 32;
	/** The blocked classes as last read, and the text they were read from. */
	private static final List<Class<?>> BLOCKED = new ArrayList<>();
	private static String blockedFrom = "";
	private static boolean clearHeld;

	private Mc263Toasts() {
	}

	/** Minecraft's toast manager, by {@code ToastManagerMixin}: how many of the toasts showing came after {@code instance}. */
	public interface Showing {
		int flint$newer(Object instance);
	}

	private static boolean on() {
		return GUARD.on() && Mods.on(TOASTS);
	}

	/** Whether {@code toast} may be queued: ToastControl's checks, in its order. */
	public static boolean allow(Toast toast) {
		if (!on()) {
			return true;
		}
		try {
			ModuleState s = Mods.state(TOASTS);
			if (s.bool(ToastControl.PRINT_CLASSES)) {
				FlintClient.LOGGER.info("Toast class: {}", toast.getClass().getName());
			}
			if (s.bool(ToastControl.BLOCK_ALL)) {
				return false;
			}
			boolean vanilla = toast.getClass().getName().startsWith("net.minecraft.");
			if (s.bool(ToastControl.BLOCK_VANILLA) && vanilla || s.bool(ToastControl.BLOCK_MODDED) && !vanilla) {
				return false;
			}
			if (s.bool(ToastControl.BLOCK_ADVANCEMENTS) && toast instanceof AdvancementToast || s.bool(ToastControl.BLOCK_RECIPES) && toast instanceof RecipeToast
				|| s.bool(ToastControl.BLOCK_SYSTEM) && toast instanceof SystemToast || s.bool(ToastControl.BLOCK_TUTORIAL) && toast instanceof TutorialToast) {
				return false;
			}
			for (Class<?> blocked : blockedClasses(s.text(ToastControl.BLOCKED_CLASSES))) {
				if (blocked.isInstance(toast)) {
					return false;
				}
			}
			return true;
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
			return true;
		}
	}

	/** The classes named in {@code text} (comma separated); a name that isn't a class is logged once and skipped. */
	private static List<Class<?>> blockedClasses(String text) {
		if (!text.equals(blockedFrom)) {
			blockedFrom = text;
			BLOCKED.clear();
			for (String name : text.split(",")) {
				String trimmed = name.strip();
				if (trimmed.isEmpty()) {
					continue;
				}
				try {
					BLOCKED.add(Class.forName(trimmed, false, Mc263Toasts.class.getClassLoader()));
				} catch (ClassNotFoundException | LinkageError e) {
					FlintClient.LOGGER.error("Invalid class string provided to toast control: {}", trimmed);
				}
			}
		}
		return BLOCKED;
	}

	/** Whether a toast that appears makes its own sound. */
	public static boolean sound() {
		return !on() || Mods.state(TOASTS).bool(ToastControl.SOUND);
	}

	/** The toast whose slide Minecraft updated last (its slide sound, if any, follows straight after). Game thread. */
	private static Toast updating;

	/** Called as Minecraft updates a toast's slide, just before it may play the slide's sound. */
	public static void updating(Toast toast) {
		updating = toast;
	}

	/**
	 * Whether Minecraft's slide sound for a toast plays: Toast Control's sound on, and never for Flint's own toasts
	 * ({@link FlintToast}: a plain notice is silent, a new Friends card plays Flint's notify sound instead).
	 */
	public static boolean slideSound(Toast toast) {
		if (toast != null && toast == replaying) {
			// Coming back after it waited (behind a Flint screen or the pause menu): it slides in again without its sound again.
			replaying = null;
			return false;
		}
		if (toast instanceof FlintToast) {
			if (com.flintclient.client.control.sound.MenuSounds.LOG) {
				FlintClient.LOGGER.info("Flint menu sound: Minecraft's toast slide held back on {}", toast.getClass().getSimpleName());
			}
			return false;
		}
		return sound();
	}

	/** {@link #slideSound} for the toast Minecraft updated last ({@link #updating}). */
	public static boolean slideSound() {
		return slideSound(updating);
	}

	/**
	 * Whether a Flint screen is what the game shows now: a kit screen ({@link KitScreen}: the Right Shift menu, Friends, the
	 * Store, the Library, the HUD page, Flint's pause screen...), not one of Minecraft's and not the world.
	 */
	private static boolean flintScreen() {
		if (!HOLD_GUARD.on()) {
			return false;
		}
		try {
			return HostScreen.current() instanceof KitScreen || pauseWithStrip();
		} catch (RuntimeException | LinkageError e) {
			HOLD_GUARD.fail(e);
			return false;
		}
	}

	/**
	 * Whether {@code toast} is held back now: while a Flint screen is open, a toast that isn't Flint's own (Minecraft's
	 * advancements, recipes, tutorial hints, system and music toasts, other mods' toasts) is neither drawn nor timed, so none
	 * covers the screen's top-right controls (the profile button, Esc and X). It carries on once the screen closes, with the
	 * time it had left: an advancement still shows for its full time. Flint's own ({@link FlintToast}) keep showing. Toast
	 * Control's settings don't change this.
	 */
	public static boolean held(Toast toast) {
		return toast instanceof FlintToast ? flintModal() : flintScreen();
	}

	/** Whether a Flint dialog or sheet is open ({@link KitScreen#holdsToasts}): Flint's own toasts wait too (audit C42). */
	private static boolean flintModal() {
		if (!HOLD_GUARD.on()) {
			return false;
		}
		try {
			return HostScreen.current() instanceof KitScreen screen && screen.holdsToasts() || pauseWithStrip();
		} catch (RuntimeException | LinkageError e) {
			HOLD_GUARD.fail(e);
			return false;
		}
	}

	/**
	 * Whether Minecraft's pause menu with Flint's parts on it (the strip, the Friends card) is open: every toast waits there too,
	 * with the time it had left, and shows once the game is back (fit review 12-22: at 1024 x 768 a friend request and "Address
	 * copied" covered "Game Menu", Back to Game and the Friends card). Minecraft's bare pause menu (Vanilla chosen) is left alone.
	 */
	private static boolean pauseWithStrip() {
		Object screen = HostScreen.current();
		return screen != null && screen.getClass() == net.minecraft.client.gui.screens.PauseScreen.class
			&& !com.flintclient.client.platform.PauseHost.vanillaChosen();
	}

	/**
	 * Minecraft's test for moving a waiting toast onto the screen, so a toast {@link #held} stays in the queue (no slot, no
	 * sound) until the Flint screen closes; Minecraft's own test unchanged otherwise.
	 */
	public static <T extends Toast> Predicate<T> unlessHeld(Predicate<T> show) {
		if (!flintScreen()) {
			// One column: a vanilla toast waits (a few seconds) while a Flint card showing can't take its width.
			return Mc263NoticeToast.columnReady() ? show : toast -> toast instanceof FlintToast && show.test(toast);
		}
		// A Flint screen is open: only Flint's own toasts may come on, and not while a Flint dialog or sheet is open.
		if (flintModal()) {
			return toast -> false;
		}
		return toast -> toast instanceof FlintToast && show.test(toast);
	}

	/** How many toasts may show at once: Toast Count, or Minecraft's {@code vanilla}. */
	public static int slots(int vanilla) {
		return on() ? Mods.state(TOASTS).integer(ToastControl.TOAST_COUNT) : vanilla;
	}

	/** How long a toast is kept on screen whatever it wants, in milliseconds (Force Time's ticks); 0 for not at all. */
	public static long forcedMillis() {
		return on() ? Mods.state(TOASTS).integer(ToastControl.FORCE_TIME) * 50L : 0L;
	}

	/** Whether the toasts come down from the top, the newest first (each new one starting the others' slide again). */
	public static boolean topDown() {
		return on() && Mods.state(TOASTS).bool(ToastControl.TOP_DOWN);
	}

	/**
	 * Moves the pose for a toast the way ToastControl places it, in place of Minecraft's translate to
	 * {@code (vanillaX, vanillaY)}: from the right (or the left), sliding in unless No slide, at its slot 32 units apart, or
	 * down from the top at its place among the toasts showing ({@code newer} of them came after it); then the offsets, and
	 * Flint's scale about the screen's side. On Flint's main menu every toast starts below its top bar (the account and the
	 * icons at the top right, where toasts slide in).
	 */
	public static void place(Matrix3x2fStack pose, Toast toast, int slot, float portion, int screenWidth, int newer, float vanillaX, float vanillaY) {
		// Under the top bar of Flint's main menu and of every Flint screen (the Right Shift menu, Friends...): no toast covers Esc,
		// the close button or the tabs.
		if (!(toast instanceof FlintToast)) {
			long now = System.currentTimeMillis();
			// The widest one showing (a system toast is as wide as its words, an advancement 160).
			int w = toast.width();
			vanillaWidth = now - vanillaAt < 250 ? Math.max(vanillaWidth, w) : w;
			vanillaAt = now;
		}
		int inset = Math.max(com.flintclient.client.ui.screen.FlintTitleScreen.toastInset(), kitToastTop());
		if (inset > 0) {
			pose.translate(0, inset);
		}
		// Flint's toast scale (fit review 12-22): every toast, Minecraft's too, at the same pixels per unit from the window, so
		// the column keeps one width and one grid of slots.
		float layer = layer();
		placedLayer = layer;
		float right = right();
		if (!on()) {
			vanilla(pose, right, layer, screenWidth, vanillaX, vanillaY);
			return;
		}
		try {
			ModuleState s = Mods.state(TOASTS);
			float visibility = s.bool(ToastControl.NO_SLIDE) ? 1.0F : portion;
			boolean left = s.bool(ToastControl.START_LEFT);
			int width = toast.width();
			float x;
			float y;
			if (s.bool(ToastControl.TOP_DOWN)) {
				x = left ? 0.0F : right - width;
				y = (newer - 1) * toast.height() + toast.height() * visibility;
			} else if (left) {
				x = -width + width * visibility;
				y = slot * SLOT_HEIGHT;
			} else {
				x = right - width * visibility;
				y = slot * SLOT_HEIGHT;
			}
			float scale = s.decimal(ToastControl.SCALE) * layer;
			float corner = left ? 0.0F : right;
			pose.translate(corner + s.integer(ToastControl.X_OFFSET), s.integer(ToastControl.Y_OFFSET));
			if (scale != 1.0F) {
				pose.scale(scale, scale);
			}
			pose.translate(x - corner, y);
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
			vanilla(pose, right, layer, screenWidth, vanillaX, vanillaY);
		}
	}

	/** Minecraft's own place ({@code vanillaX}, {@code vanillaY}), on Flint's toast scale from the screen's right edge. */
	private static void vanilla(Matrix3x2fStack pose, float right, float layer, int screenWidth, float vanillaX, float vanillaY) {
		pose.translate(right, 0);
		if (layer != 1.0F) {
			pose.scale(layer, layer);
		}
		pose.translate(vanillaX - screenWidth, vanillaY);
	}

	/**
	 * Pixels per unit every toast is drawn at ({@link NoticeCard#toastPixels}): from the window as Flint's menus, never
	 * Minecraft's GUI scale (at Auto on 1024 x 768 a Flint card took 55 % of the window), about a third of it at most.
	 */
	public static int pixels() {
		var window = Minecraft.getInstance().getWindow();
		return com.flintclient.client.render.NoticeCard.toastPixels(window.getWidth(), window.getHeight());
	}

	/** {@link #pixels} on the GUI's pose: the scale {@link #place} gives every toast, over the exact GUI scale. */
	private static float layer() {
		return pixels() / Math.max(0.0001F, com.flintclient.client.platform.Frame.windowGuiRatio());
	}

	/** The screen's right edge in GUI units, exactly (Minecraft's GUI-scaled width is rounded up, past the edge). */
	private static float right() {
		return Minecraft.getInstance().getWindow().getWidth() / Math.max(0.0001F, com.flintclient.client.platform.Frame.windowGuiRatio());
	}

	/** The scale {@link #place} gave the toast drawn now (1 before any): Flint's cards undo it and draw on whole pixels. */
	private static float placedLayer = 1.0F;

	/** {@link #placedLayer}. */
	static float placedLayer() {
		return placedLayer;
	}

	/** When the last toast came on (System.nanoTime in milliseconds, 0: none yet), for {@link #turn}. */
	private static long cameOnAt;
	/** The toast coming back after it waited, whose slide in again is silent ({@link #slideSound}). */
	private static Toast replaying;

	/**
	 * Whether a toast that waited (behind a Flint screen or the pause menu) or is new may come on now: one every
	 * {@link com.flintclient.client.render.NoticeCard#RELEASE_MILLIS} (fit review 12-22: three held toasts came back at once over
	 * the top of a 1024 x 768 window). The rest wait their turn, their clocks stopped. Game thread.
	 */
	public static boolean turn() {
		// Milliseconds on the clock under Minecraft's (never 0 once running).
		long now = Math.max(1, System.nanoTime() / 1_000_000L);
		if (!com.flintclient.client.render.NoticeCard.turn(cameOnAt, now)) {
			return false;
		}
		cameOnAt = now;
		return true;
	}

	/** {@code toast} comes back after it waited: its slide in again makes no sound ({@link #slideSound}). */
	public static void replay(Toast toast) {
		replaying = toast;
	}

	/** When a toast that isn't Flint's was last placed on screen (wall clock). */
	private static volatile long vanillaAt;
	/** The widest toast that isn't Flint's on screen, GUI units (placed in the same 250 ms). */
	private static volatile int vanillaWidth = 160;

	/**
	 * The width Flint's cards take while {@link #vanillaShowing()}: the widest vanilla toast's, never under Minecraft's 160
	 * ({@code Mc263NoticeToast#COLUMN_W}, which the cards' slots are sized for, so a wider column only has room to spare).
	 */
	public static float vanillaWidth() {
		return Math.max(Mc263NoticeToast.COLUMN_W, vanillaWidth);
	}

	/**
	 * Whether a toast that isn't Flint's (an advancement, a recipe, a tutorial hint, another mod's) is on screen now: Flint's
	 * cards then take its column ({@code Mc263NoticeToast#COLUMN_W}, flush right) so the stack has one width and one edge.
	 */
	public static boolean vanillaShowing() {
		return System.currentTimeMillis() - vanillaAt < 250;
	}

	/** {@link KitScreen#toastTop} of the Flint screen shown now, or 0. */
	private static int kitToastTop() {
		if (!HOLD_GUARD.on()) {
			return 0;
		}
		try {
			return HostScreen.current() instanceof KitScreen screen ? screen.toastTop() : 0;
		} catch (RuntimeException | LinkageError e) {
			HOLD_GUARD.fail(e);
			return 0;
		}
	}

	/** Each client tick: the clear key, pressed while playing, removes every toast showing and waiting. */
	public static void tick() {
		if (!on()) {
			clearHeld = false;
			return;
		}
		try {
			boolean down = Mc263Features.gameplay() && Mc263Features.keyHeld(Mods.state(TOASTS).text(ToastControl.CLEAR_KEY));
			if (down && !clearHeld) {
				Minecraft.getInstance().gui.toastManager().clear();
			}
			clearHeld = down;
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
		}
	}
}
