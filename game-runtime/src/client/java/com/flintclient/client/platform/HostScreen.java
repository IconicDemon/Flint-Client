package com.flintclient.client.platform;

import com.flintclient.client.compat.ScreenBase;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.Backdrop;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * The engine's screen under a Flint kit screen ({@code ui.kit.KitScreen}): it is Minecraft's {@link Screen} here, so
 * Minecraft opens, draws, sizes and feeds it like any other, and it hands every event on to the kit in the kit's own terms
 * (GUI units, {@link KeyInput}, a {@link Frame}). The kit implements the abstract hooks and asks the {@code host*} questions;
 * it never touches Minecraft's screen API itself. Each engine has its own (1.8.9's forwards LWJGL 2's mouse, wheel and
 * keyboard), so a kit screen is the same class on every line. Platform class (see {@link Clock}). Render thread.
 */
public abstract class HostScreen extends ScreenBase {
	/** A step of the screen threw: it draws and takes nothing more and closes (see {@link #broke}). */
	private boolean broken;
	/** Readied out of sight ({@code control.rshift.MenuRehearsal}): never shown, so nothing an opening does runs. */
	private boolean rehearsal;

	protected HostScreen(String title) {
		super(Component.literal(title));
	}

	/**
	 * A Flint screen that throws closes instead of taking the game down: Minecraft turns an exception from a screen's
	 * drawing, ticking, input or opening and closing into a crash report. The first failure is logged with its stack; the
	 * screen closes at its next tick (back to the game, or to the title screen when no world is loaded), never in the middle
	 * of the draw or event that failed.
	 */
	private void broke(String step, Throwable error) {
		if (broken) {
			return;
		}
		broken = true;
		if (rehearsal) {
			// Never shown: no notice, the rehearsal stops (it asks whether this broke).
			com.flintclient.client.FlintClient.LOGGER.debug("Flint: readying {} out of sight failed while {}", getClass().getSimpleName(), step, error);
			return;
		}
		com.flintclient.client.FlintClient.LOGGER.error("Flint: the {} screen failed while {}; it closes instead of crashing the game",
			getClass().getSimpleName(), step, error);
		// The safety net's record (the QA crash sweep reads it) and the player's toast once the screen has closed.
		String label = getTitle().getString();
		com.flintclient.client.control.feature.Faults.screenFailed(label.isBlank() || label.equals("Flint") ? "Flint menu" : label, step, error);
	}

	/** Closes a screen that broke, if it is still the one shown. */
	private void closeBroken() {
		if (minecraft != null && minecraft.gui.screen() == this) {
			minecraft.gui.setScreen(null);
		}
	}

	// ---------- what the kit screen implements ----------

	/** The screen is being opened (Minecraft set it up for the window). */
	protected abstract void opened();

	/** The window changed size while the screen was open. */
	protected abstract void resized();

	/** The screen is opening; {@code keyboard} when the last input was from the keyboard (the first control may take focus). */
	protected abstract void initialFocus(boolean keyboard);

	/** The screen was shown (opened, or returned to from another screen). */
	protected abstract void shown();

	/** The screen was removed (closed, or another screen replaced it). */
	protected abstract void hidden();

	/** Once per game tick while shown. */
	protected abstract void update();

	/** The player asked to close the screen (Escape outside the kit, or the game closing it). */
	protected abstract void closeRequested();

	/** Draws what is behind the screen. */
	protected abstract void paintBackground(Frame frame);

	/** Draws the screen. */
	protected abstract void paint(Frame frame);

	/** A mouse button went down at ({@code x}, {@code y}) GUI units; true when it was used. */
	protected abstract boolean pointerDown(double x, double y, int button);

	protected abstract boolean pointerUp(double x, double y, int button);

	protected abstract boolean pointerDragged(double x, double y, int button);

	protected abstract boolean wheel(double x, double y, double amount);

	protected abstract void pointerMoved(double x, double y);

	protected abstract boolean keyDown(KeyInput key);

	protected abstract boolean keyUp(KeyInput key);

	/** A character was typed (one Minecraft allows in text); true when it was used. */
	protected abstract boolean typed(int codepoint);

	/** True while the screen takes keys Minecraft would otherwise act on (typing, binding a key). */
	protected abstract boolean holdsInput();

	/** Whether the game pauses behind it in singleplayer. */
	protected abstract boolean pausesGame();

	// ---------- what the kit asks of the engine ----------

	/**
	 * Readies the screen out of sight at the window's GUI size: Minecraft's own set-up of a screen (its fields, other mods'
	 * hooks) and {@link #opened}, but nothing an opening shows or plays (focus, sound). Render thread.
	 */
	protected final void hostRehearse() {
		rehearsal = true;
		com.mojang.blaze3d.platform.Window window = net.minecraft.client.Minecraft.getInstance().getWindow();
		com.flintclient.client.compat.McCompat.initScreen(this, window.getGuiScaledWidth(), window.getGuiScaledHeight());
	}

	/** Whether a rehearsal of this screen broke (it is then dropped). */
	protected final boolean hostBroken() {
		return broken;
	}

	/** Whether Minecraft's narrator is switched on (a screen set up out of sight would be read out). */
	public static boolean hostNarrating() {
		net.minecraft.client.Options options = net.minecraft.client.Minecraft.getInstance().options;
		return options == null || options.narrator().get() != net.minecraft.client.NarratorStatus.OFF;
	}

	/** The window's size in pixels. */
	protected final int hostWindowWidth() {
		return minecraft.getWindow().getWidth();
	}

	protected final int hostWindowHeight() {
		return minecraft.getWindow().getHeight();
	}

	/** The screen's size in GUI units. */
	protected final int hostGuiWidth() {
		return width;
	}

	protected final int hostGuiHeight() {
		return height;
	}

	/** The window's GUI scale (pixels per GUI unit). */
	protected final int hostGuiScale() {
		return Math.max(1, minecraft.getWindow().getGuiScale());
	}

	/** The window's size in GUI units as the mouse is scaled (Minecraft's scaled width and height). */
	protected final int hostScaledWidth() {
		return Math.max(1, minecraft.getWindow().getGuiScaledWidth());
	}

	protected final int hostScaledHeight() {
		return Math.max(1, minecraft.getWindow().getGuiScaledHeight());
	}

	/** The pointer in GUI units, exactly (the draw call's arguments are whole units). */
	protected final double hostMouseX() {
		Window window = minecraft.getWindow();
		return minecraft.mouseHandler.getScaledXPos(window);
	}

	protected final double hostMouseY() {
		Window window = minecraft.getWindow();
		return minecraft.mouseHandler.getScaledYPos(window);
	}

	/** Starts or stops text input for this screen ({@code Minecraft.onTextInputFocusChange}, as {@code EditBox.setFocused} does). */
	protected final void hostTextInput(boolean on) {
		minecraft.onTextInputFocusChange(this, on);
	}

	/** Where the IME's candidate window goes (the caret), in GUI units. */
	protected final void hostTextInputArea(int x0, int y0, int x1, int y1) {
		minecraft.textInputManager().setTextInputArea(x0, y0, x1, y1);
	}

	/** Speaks {@code text} when Minecraft's narrator is on. */
	protected final void hostNarrate(String text) {
		if (minecraft.options.narrator().get().shouldNarrateSystem() && minecraft.getNarrator().isActive()) {
			minecraft.getNarrator().saySystemNow(text);
		}
	}

	/** A world is loaded (the screen is over the game, not the title screen). */
	protected final boolean hostInWorld() {
		return minecraft.level != null;
	}

	/** This screen is the one shown. */
	protected final boolean hostIsShown() {
		return minecraft.gui.screen() == this;
	}

	/** Shows {@code screen} instead (an engine screen object, or null for the game). */
	protected final void hostShow(@Nullable Object screen) {
		minecraft.gui.setScreen((Screen) screen);
	}

	/** Closes the screen as the engine does (back to the game). */
	protected final void hostCloseNow() {
		super.onClose();
	}

	/** Whether Escape closes this screen (Minecraft's own rule for it). */
	protected final boolean hostClosesOnEscape() {
		return shouldCloseOnEsc();
	}

	/** Behind a menu opened from the title screen: Flint's menu artwork, veiled as Flint's pages are. */
	protected final void hostPaintMenuBackdrop(Canvas c) {
		if (Frame.silent()) {
			// A screen readied out of sight on the title screen (control.rshift.MenuRehearsal): the background is the title's own,
			// drawn by it every frame; painting it again here would only run the background a second time in that frame.
			return;
		}
		Backdrop.paintBehindWindow(c, width, height);
	}

	/** The engine's own screen object behind {@code screen} (for screens that remember where they were opened from). */
	public static @Nullable Object current() {
		return net.minecraft.client.Minecraft.getInstance().gui.screen();
	}

	// ---------- Minecraft's screen API, handed to the kit ----------

	@Override
	protected final void init() {
		try {
			opened();
		} catch (RuntimeException | LinkageError e) {
			broke("opening", e);
		}
	}

	@Override
	protected final void repositionElements() {
		if (broken) {
			return;
		}
		try {
			resized();
		} catch (RuntimeException | LinkageError e) {
			broke("resizing", e);
		}
	}

	@Override
	protected final void setInitialFocus() {
		if (broken || rehearsal) {
			return;
		}
		try {
			initialFocus(minecraft.getLastInputType().isKeyboard());
		} catch (RuntimeException | LinkageError e) {
			broke("opening", e);
		}
	}

	@Override
	public final void added() {
		if (rehearsal) {
			return;
		}
		try {
			shown();
		} catch (RuntimeException | LinkageError e) {
			broke("opening", e);
		}
	}

	@Override
	public final void removed() {
		// Always asked (it lets go of what the screen holds), and never allowed to stop the screen that replaces it.
		try {
			hidden();
		} catch (RuntimeException | LinkageError e) {
			broke("closing", e);
		}
	}

	@Override
	public final void tick() {
		if (broken) {
			closeBroken();
			return;
		}
		try {
			update();
		} catch (RuntimeException | LinkageError e) {
			broke("ticking", e);
		}
	}

	@Override
	public final void onClose() {
		if (broken) {
			closeBroken();
			return;
		}
		try {
			closeRequested();
		} catch (RuntimeException | LinkageError e) {
			broke("closing", e);
			closeBroken();
		}
	}

	@Override
	public final void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		if (!broken) {
			Frame.holdBlur(drawnUnder());
			try {
				paintBackground(Frame.of(graphics));
			} catch (RuntimeException | LinkageError e) {
				broke("drawing its background", e);
			} finally {
				Frame.holdBlur(false);
			}
		}
		// As Screen.extractBackground: subtitles stay readable under the screen.
		com.flintclient.client.compat.McCompat.hud().extractDeferredSubtitles();
	}

	@Override
	public final void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		if (broken) {
			return;
		}
		Frame.holdBlur(drawnUnder());
		try {
			if (com.flintclient.client.control.feature.Faults.qaFailScreen) {
				throw com.flintclient.client.control.feature.Faults.qaFailure(getClass().getSimpleName());
			}
			paint(Frame.of(graphics));
			// Other mods' widgets on this screen (hostSetGuests), drawn by themselves over it: their own look, hover and tooltip.
			for (int i = 0; i < guests.size(); i++) {
				drawGuest(i, graphics, mouseX, mouseY, partialTick);
			}
			if (layer != null) {
				com.flintclient.client.compat.McCompat.drawScreenScaled(layer, graphics, layerGuiScale, mouseX, mouseY, partialTick);
			}
		} catch (RuntimeException | LinkageError e) {
			broke("drawing", e);
		} finally {
			Frame.holdBlur(false);
		}
	}

	/**
	 * Whether another screen draws this one under itself now: Minecraft's friends list (26.2 and later) draws the screen it
	 * was opened over, then blurs it. This screen's own blur stays off then ({@link Frame#holdBlur}), one blur a frame.
	 */
	private boolean drawnUnder() {
		return minecraft != null && minecraft.gui.screen() != this;
	}

	// ---------- other mods' widgets ----------

	/** Widgets of other mods shown on this screen as themselves (Flint's pause screen: their pause buttons), in GUI units. */
	private final java.util.List<Object> guests = new java.util.ArrayList<>();

	/** Shows {@code widgets} (Minecraft widgets another screen made) on this screen: drawn by themselves, clicked as themselves. */
	protected final void hostSetGuests(java.util.List<Object> widgets, java.util.function.Consumer<Object> press) {
		guests.clear();
		guestAt.clear();
		guests.addAll(widgets);
		guestPress = press;
	}

	private java.util.function.Consumer<Object> guestPress = widget -> {
	};

	private boolean layerClicked(double x, double y, int button) {
		Object shown = layer;
		return shown != null && com.flintclient.client.compat.McCompat.clickScreenScaled(shown, x, y, button, layerGuiScale);
	}

	/** Where the layer is anchored (GUI units), for the QA tours. */
	private int layerAnchorX;
	private int layerAnchorY;

	/** Notes the point the layer hangs from (the bottom centre of the column it sits under), for {@link #qaClickLayer}. */
	protected final void hostLayerAnchor(int x, int y) {
		layerAnchorX = x;
		layerAnchorY = y;
	}

	/** For the QA tours: a left click on the shown screen's mod layer, ({@code dx}, {@code dy}) of its own units from its anchor. */
	public static boolean qaClickLayer(int dx, int dy) {
		Object shown = current();
		if (!(shown instanceof HostScreen host) || host.layer == null) {
			return false;
		}
		double k = host.layerGuiScale / Math.max(1, host.hostGuiScale());
		return host.layerClicked(host.layerAnchorX + dx * k, host.layerAnchorY + dy * k, Keys.MOUSE_LEFT);
	}

	/** For the QA tours: a left click at the middle of the shown screen's guest {@code index}, through the same hit test as the mouse. */
	public static boolean qaClickGuest(int index) {
		Object shown = current();
		if (!(shown instanceof HostScreen host) || index >= host.guests.size()) {
			return false;
		}
		Object guest = host.guests.get(index);
		int[] box = com.flintclient.client.compat.McCompat.widgetBox(guest);
		float[] at = host.guestAt.getOrDefault(guest, new float[] {box[0], box[1], 1.0F});
		return host.guestClicked(at[0] + box[2] * at[2] / 2.0, at[1] + box[3] * at[2] / 2.0, Keys.MOUSE_LEFT);
	}

	/**
	 * For the QA tours' real clicks: the middle of the shown screen's guest {@code index} in GUI units (where the pointer goes
	 * before a press through Minecraft's own mouse handler), or null.
	 */
	public static double @Nullable [] qaGuestPoint(int index) {
		Object shown = current();
		if (!(shown instanceof HostScreen host) || index >= host.guests.size()) {
			return null;
		}
		Object guest = host.guests.get(index);
		int[] box = com.flintclient.client.compat.McCompat.widgetBox(guest);
		float[] at = host.guestAt.getOrDefault(guest, new float[] {box[0], box[1], 1.0F});
		return new double[] {at[0] + box[2] * at[2] / 2.0, at[1] + box[3] * at[2] / 2.0};
	}

	/** For the QA tours' real clicks: the point ({@code dx}, {@code dy}) of the layer's own units from its anchor, in GUI units, or null. */
	public static double @Nullable [] qaLayerPoint(int dx, int dy) {
		Object shown = current();
		if (!(shown instanceof HostScreen host) || host.layer == null) {
			return null;
		}
		double k = host.layerGuiScale / Math.max(1, host.hostGuiScale());
		return new double[] {host.layerAnchorX + dx * k, host.layerAnchorY + dy * k};
	}

	/** Another mod's own layer drawn over this screen (Replay Mod's controls), at {@link #layerGuiScale}. */
	private @org.jspecify.annotations.Nullable Object layer;
	private double layerGuiScale = 1.0;

	/**
	 * Shows {@code screen} (a mod's layer, drawn and clicked as itself) as if the GUI scale were {@code guiScale} (pixels per
	 * unit), so it comes out at Flint's size; null for none.
	 */
	protected final void hostSetLayer(@org.jspecify.annotations.Nullable Object screen, double guiScale) {
		layer = screen;
		layerGuiScale = guiScale;
	}

	/** The stand-ins Essential lays its menu out against ({@link #hostSetEssentialAnchors}) and the boxes they were made for. */
	private final java.util.List<net.minecraft.client.gui.components.AbstractWidget> essentialAnchors = new java.util.ArrayList<>();
	private int @Nullable [] essentialBoxes;

	/**
	 * With Essential in the game: invisible stand-ins of Minecraft's buttons with the texts {@code keys} over {@code boxes} (x, y,
	 * width, height for each, GUI units) among this screen's controls, in place of the last ones (thirdparty/EssentialMenus#anchor).
	 * True when they changed, so Essential's menu is laid out against them again. Without Essential nothing (false).
	 */
	protected final boolean hostSetEssentialAnchors(String[] keys, float[] boxes) {
		if (!com.flintclient.client.thirdparty.EssentialMenus.present()) {
			return false;
		}
		int[] rounded = new int[boxes.length];
		for (int i = 0; i < boxes.length; i++) {
			rounded[i] = Math.round(boxes[i]);
		}
		if (java.util.Arrays.equals(rounded, essentialBoxes) && !essentialAnchors.isEmpty() && children().contains(essentialAnchors.get(0))) {
			return false;
		}
		for (net.minecraft.client.gui.components.AbstractWidget old : essentialAnchors) {
			removeWidget(old);
		}
		essentialAnchors.clear();
		essentialBoxes = rounded;
		for (int i = 0; i < keys.length && i * 4 + 3 < boxes.length; i++) {
			Object made = com.flintclient.client.thirdparty.EssentialMenus.anchor(keys[i], boxes[i * 4], boxes[i * 4 + 1], boxes[i * 4 + 2],
				boxes[i * 4 + 3]);
			if (made instanceof net.minecraft.client.gui.components.AbstractWidget anchor) {
				essentialAnchors.add(addWidget(anchor));
			}
		}
		return true;
	}

	/** Each guest's place: its top left (GUI units) and its scale; a guest not placed is drawn where and as it is. */
	private final java.util.Map<Object, float[]> guestAt = new java.util.IdentityHashMap<>();

	/** Draws guest {@code index} at ({@code x}, {@code y}) and {@code scale} times its size (its pointer mapped back to it). */
	protected final void hostPlaceGuest(int index, float x, float y, float scale) {
		guestAt.put(guests.get(index), new float[] {x, y, scale});
	}

	/** The pointer at ({@code x}, {@code y}) in guest {@code guest}'s own units. */
	private double[] toGuest(Object guest, double x, double y) {
		float[] at = guestAt.get(guest);
		if (at == null) {
			return new double[] {x, y};
		}
		int[] box = com.flintclient.client.compat.McCompat.widgetBox(guest);
		return new double[] {(x - at[0]) / at[2] + box[0], (y - at[1]) / at[2] + box[1]};
	}

	private void drawGuest(int index, Object graphics, int mouseX, int mouseY, float partialTick) {
		Object guest = guests.get(index);
		int[] box = com.flintclient.client.compat.McCompat.widgetBox(guest);
		float[] at = guestAt.getOrDefault(guest, new float[] {box[0], box[1], 1.0F});
		double[] local = toGuest(guest, mouseX, mouseY);
		com.flintclient.client.compat.McCompat.drawWidgetAt(guest, graphics, at[0], at[1], at[2], (int) Math.floor(local[0]), (int) Math.floor(local[1]), partialTick);
	}

	/**
	 * A left click on a guest widget presses it (its own action, sound and state); true when one took it. The left button is the
	 * engine's own number for it ({@link Keys#MOUSE_LEFT}: 1 on 26.3's SDL, 0 on GLFW), as a real click carries it: owner round 6,
	 * Flashback's buttons took the QA tours' clicks (button 0) but not a real mouse on 26.3.
	 */
	private boolean guestClicked(double x, double y, int button) {
		if (button != Keys.MOUSE_LEFT) {
			return false;
		}
		for (Object guest : guests) {
			net.minecraft.client.gui.components.AbstractWidget widget = (net.minecraft.client.gui.components.AbstractWidget) guest;
			double[] local = toGuest(guest, x, y);
			if (com.flintclient.client.compat.GameCompat.visible(widget) && widget.active && widget.isMouseOver(local[0], local[1])) {
				guestPress.accept(widget);
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		try {
			return !broken && (guestClicked(event.x(), event.y(), event.button()) || layerClicked(event.x(), event.y(), event.button())
				|| pointerDown(event.x(), event.y(), event.button()));
		} catch (RuntimeException | LinkageError e) {
			broke("handling a click", e);
			return true;
		}
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		try {
			return !broken && pointerUp(event.x(), event.y(), event.button());
		} catch (RuntimeException | LinkageError e) {
			broke("handling a click", e);
			return true;
		}
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		try {
			return !broken && pointerDragged(event.x(), event.y(), event.button());
		} catch (RuntimeException | LinkageError e) {
			broke("handling a drag", e);
			return true;
		}
	}

	@Override
	public final boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		try {
			return !broken && wheel(x, y, scrollY);
		} catch (RuntimeException | LinkageError e) {
			broke("handling the wheel", e);
			return true;
		}
	}

	@Override
	public final void mouseMoved(double x, double y) {
		if (broken) {
			return;
		}
		try {
			pointerMoved(x, y);
		} catch (RuntimeException | LinkageError e) {
			broke("following the pointer", e);
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (broken) {
			// It is closing (broke() asked for it): nothing reaches the kit any more.
			return false;
		}
		try {
			return keyDown(KeyInput.of(event));
		} catch (RuntimeException | LinkageError e) {
			broke("handling a key", e);
			return true;
		}
	}

	@Override
	public boolean keyReleased(KeyEvent event) {
		try {
			return !broken && keyUp(KeyInput.of(event));
		} catch (RuntimeException | LinkageError e) {
			broke("handling a key", e);
			return true;
		}
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		try {
			return !broken && event.isAllowedChatCharacter() && typed(event.codepoint());
		} catch (RuntimeException | LinkageError e) {
			broke("handling typing", e);
			return true;
		}
	}

	/** Minecraft's hook from 26.3 on (older versions never ask). */
	public final boolean isInputCaptured() {
		return !broken && holdsInput();
	}

	@Override
	public final boolean isPauseScreen() {
		return pausesGame();
	}

	/** The screen's own narration says only its title; the kit narrates focus itself. */
	@Override
	protected final boolean shouldNarrateNavigation() {
		return false;
	}
}
