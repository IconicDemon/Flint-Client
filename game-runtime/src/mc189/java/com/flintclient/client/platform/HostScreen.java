package com.flintclient.client.platform;

import com.flintclient.client.render.Canvas;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import org.jspecify.annotations.Nullable;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * The engine's screen under a Flint kit screen ({@code ui.kit.KitScreen}), on Minecraft 1.8.9: a 1.8.9 {@link Screen} that
 * reads LWJGL 2's mouse and keyboard events itself (exact pointer positions, the wheel, key releases) and hands them to the
 * kit in GUI units, with each lifecycle step and a {@link Frame} to paint. The same kit screens as on 26.x run on it
 * unchanged. Platform class (see {@link Clock}). Render thread.
 */
public abstract class HostScreen extends Screen {
	/** A pointer position the QA tour set (window pixels), standing in for the real mouse; -1 when there is none. */
	private static int qaX = -1;
	private static int qaY = -1;

	private final String title;
	private boolean open;
	/** A step of the screen threw: it draws and takes nothing more and closes (see {@link #broke}). */
	private boolean broken;
	/** Readied out of sight ({@code control.rshift.MenuRehearsal}): never shown, so nothing an opening does runs. */
	private boolean rehearsal;
	private int heldButton = -1;
	private int lastX = Integer.MIN_VALUE;
	private int lastY = Integer.MIN_VALUE;

	protected HostScreen(String title) {
		this.title = title;
	}

	// ---------- what the kit screen implements ----------

	protected abstract void opened();

	protected abstract void resized();

	protected abstract void initialFocus(boolean keyboard);

	protected abstract void shown();

	protected abstract void hidden();

	protected abstract void update();

	protected abstract void closeRequested();

	protected abstract void paintBackground(Frame frame);

	protected abstract void paint(Frame frame);

	protected abstract boolean pointerDown(double x, double y, int button);

	protected abstract boolean pointerUp(double x, double y, int button);

	protected abstract boolean pointerDragged(double x, double y, int button);

	protected abstract boolean wheel(double x, double y, double amount);

	protected abstract void pointerMoved(double x, double y);

	protected abstract boolean keyDown(KeyInput key);

	protected abstract boolean keyUp(KeyInput key);

	protected abstract boolean typed(int codepoint);

	protected abstract boolean holdsInput();

	protected abstract boolean pausesGame();

	// ---------- what the kit asks of the engine ----------

	private static Minecraft mc() {
		return Minecraft.getInstance();
	}

	/** Readies the screen out of sight at the window's GUI size: its size and {@link #opened}, nothing an opening shows or plays. */
	protected final void hostRehearse() {
		rehearsal = true;
		width = Frame.windowGuiWidth();
		height = Frame.windowGuiHeight();
		try {
			opened();
		} catch (RuntimeException | LinkageError e) {
			broken = true;
			throw e;
		}
	}

	protected final boolean hostBroken() {
		return broken;
	}

	/** 1.8.9 has no narrator. */
	public static boolean hostNarrating() {
		return false;
	}

	protected final int hostWindowWidth() {
		return mc().width;
	}

	protected final int hostWindowHeight() {
		return mc().height;
	}

	protected final int hostGuiWidth() {
		return width;
	}

	protected final int hostGuiHeight() {
		return height;
	}

	protected final int hostGuiScale() {
		return Frame.windowGuiScale();
	}

	protected final int hostScaledWidth() {
		return Math.max(1, width);
	}

	protected final int hostScaledHeight() {
		return Math.max(1, height);
	}

	/** The pointer in GUI units, exactly. */
	protected final double hostMouseX() {
		int px = qaX >= 0 ? qaX : Mouse.getX();
		return px * (double) width / Math.max(1, mc().width);
	}

	protected final double hostMouseY() {
		int fromTop = qaY >= 0 ? qaY : mc().height - Mouse.getY() - 1;
		return fromTop * (double) height / Math.max(1, mc().height);
	}

	/** Text input needs nothing started on 1.8.9 (characters come with the key presses). */
	protected final void hostTextInput(boolean on) {
	}

	protected final void hostTextInputArea(int x0, int y0, int x1, int y1) {
	}

	/** 1.8.9 has no narrator. */
	protected final void hostNarrate(String text) {
	}

	protected final boolean hostInWorld() {
		return mc().world != null;
	}

	protected final boolean hostIsShown() {
		return mc().screen == this;
	}

	/** Shows {@code screen} instead (a 1.8.9 screen object, or null for the game). */
	protected final void hostShow(@Nullable Object screen) {
		Minecraft mc = mc();
		mc.openScreen((Screen) screen);
		if (mc.screen == null && mc.world != null) {
			mc.lockMouse();
		}
	}

	/** Closes the screen as the engine does (back to the game). */
	protected final void hostCloseNow() {
		hostShow(null);
	}

	protected final boolean hostClosesOnEscape() {
		return true;
	}

	/** Behind a menu opened without a world: Flint's artwork, as on every line (its theme's colour until it is decoded). */
	protected final void hostPaintMenuBackdrop(Canvas c) {
		if (Frame.silent()) {
			// A screen readied out of sight on the title screen (control.rshift.MenuRehearsal): the background is the title's own,
			// drawn by it every frame; painting it again here would only run the background a second time in that frame.
			return;
		}
		com.flintclient.client.ui.Backdrop.paintBehindWindow(c, width, height);
	}

	/** The engine's own screen object shown now (for screens that remember where they were opened from). */
	public static @Nullable Object current() {
		return mc().screen;
	}

	/** The QA tour's pointer (window pixels; -1, -1 hands the pointer back to the mouse). */
	public static void qaPointer(int x, int y) {
		qaX = x;
		qaY = y;
	}

	public String title() {
		return title;
	}

	// ---------- 1.8.9's screen API, handed to the kit ----------

	@Override
	public final void init() {
		try {
			if (!open) {
				open = true;
				Keyboard.enableRepeatEvents(true);
				shown();
				opened();
				initialFocus(false);
			} else if (!broken) {
				resized();
			}
		} catch (RuntimeException | LinkageError e) {
			broke(e);
		}
	}

	@Override
	public final void removed() {
		if (open) {
			open = false;
			Keyboard.enableRepeatEvents(false);
			heldButton = -1;
			// Never allowed to stop the screen that replaces it.
			try {
				hidden();
			} catch (RuntimeException | LinkageError e) {
				broke(e);
			}
		}
	}

	/**
	 * A Flint screen that throws closes instead of taking the game down (Minecraft turns an exception from a screen into a
	 * crash): logged once (MenuHost.screenFailed), and shut at the end of the frame or tick it failed in.
	 */
	private void broke(Throwable error) {
		if (broken) {
			return;
		}
		broken = true;
		MenuHost.screenFailed(error);
		com.flintclient.client.control.feature.Faults.screenFailed(screenLabel(title), "running", error);
	}

	/** How the player knows the screen, for the notice ("Flint menu closed" over "It ran into a problem"). */
	static String screenLabel(@Nullable String title) {
		return title == null || title.isBlank() || title.equals("Flint") ? "Flint menu" : title;
	}

	/** After a step: a screen that broke closes now that the step is over. */
	private void closeIfBroken() {
		if (broken && mc().screen == this) {
			hostShow(null);
		}
	}

	@Override
	public final void tick() {
		if (broken) {
			closeIfBroken();
			return;
		}
		try {
			update();
		} catch (RuntimeException | LinkageError e) {
			broke(e);
		}
		closeIfBroken();
	}

	@Override
	public final void render(int mouseX, int mouseY, float tickDelta) {
		if (broken) {
			return;
		}
		try {
			if (com.flintclient.client.control.feature.Faults.qaFailScreen) {
				throw com.flintclient.client.control.feature.Faults.qaFailure(getClass().getSimpleName());
			}
			Frame frame = Frame.get();
			paintBackground(frame);
			paint(frame);
			// Other mods' buttons on this screen (hostSetGuests), drawn by themselves over it.
			for (int i = 0; i < guests.size(); i++) {
				drawGuest(i, null, mouseX, mouseY, tickDelta);
			}
		} catch (RuntimeException | LinkageError e) {
			broke(e);
		}
	}

	// ---------- other mods' buttons ----------

	/** Buttons of other mods shown on this screen as themselves (Flint's pause screen: their pause buttons), in GUI units. */
	private final java.util.List<Object> guests = new java.util.ArrayList<>();
	private java.util.function.Consumer<Object> guestPress = button -> {
	};

	/** Shows {@code buttons} (1.8.9 buttons another screen made) on this screen: drawn by themselves, pressed as themselves. */
	protected final void hostSetGuests(java.util.List<Object> buttons, java.util.function.Consumer<Object> press) {
		guests.clear();
		guestAt.clear();
		guests.addAll(buttons);
		guestPress = press;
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
		return host.guestClicked(at[0] + box[2] * at[2] / 2.0, at[1] + box[3] * at[2] / 2.0, 0);
	}

	/** For the QA tours' real clicks: the middle of the shown screen's guest {@code index} in GUI units, or null. */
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

	/** No mod layer on 1.8.9 (see PauseHost.layer). */
	protected final void hostLayerAnchor(int x, int y) {
	}

	/** No mod layer on 1.8.9. */
	protected final void hostSetLayer(@Nullable Object screen, double guiScale) {
	}

	/** Essential has no 1.8.9 Fabric build: no stand-ins for it (thirdparty/EssentialMenus). */
	protected final boolean hostSetEssentialAnchors(String[] keys, float[] boxes) {
		return false;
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

	/** A left click on a guest button presses it; true when one took it. */
	private boolean guestClicked(double x, double y, int button) {
		if (button != 0) {
			return false;
		}
		for (Object guest : guests) {
			double[] local = toGuest(guest, x, y);
			if (((net.minecraft.client.gui.widget.ButtonWidget) guest).mouseClicked(mc(), (int) Math.floor(local[0]), (int) Math.floor(local[1]))) {
				guestPress.accept(guest);
				return true;
			}
		}
		return false;
	}

	@Override
	public final boolean shouldPauseGame() {
		return pausesGame();
	}

	@Override
	public void handleMouse() {
		if (broken) {
			closeIfBroken();
			return;
		}
		try {
			mouse();
		} catch (RuntimeException | LinkageError e) {
			broke(e);
		}
		closeIfBroken();
	}

	private void mouse() {
		Minecraft mc = mc();
		FrameInput.handledMouse();
		int ex = Mouse.getEventX();
		int ey = Mouse.getEventY();
		double x = ex * (double) width / Math.max(1, mc.width);
		double y = (mc.height - ey - 1) * (double) height / Math.max(1, mc.height);
		int button = Mouse.getEventButton();
		if (button >= 0) {
			if (Mouse.getEventButtonState()) {
				if (heldButton < 0) {
					heldButton = button;
				}
				if (!guestClicked(x, y, button)) {
					pointerDown(x, y, button);
				}
			} else {
				if (button == heldButton) {
					heldButton = -1;
				}
				pointerUp(x, y, button);
			}
		} else if (ex != lastX || ey != lastY) {
			if (heldButton >= 0) {
				pointerDragged(x, y, heldButton);
			} else {
				pointerMoved(x, y);
			}
		}
		lastX = ex;
		lastY = ey;
		int dWheel = Mouse.getEventDWheel();
		if (dWheel != 0) {
			// LWJGL 2 counts 120 a notch on every OS (less for a trackpad): notches, as the newer engines hand them over.
			wheel(x, y, com.flintclient.client.ui.kit.WheelStep.fromLwjgl2(dWheel));
		}
	}

	@Override
	public void handleKeyboard() {
		Minecraft mc = mc();
		if (mc.screen != this) {
			// Closed by an earlier key of this tick: Screen.handleInputs still reads every queued key into the screen it began
			// with, so what follows goes where it would have gone (the game, or the screen shown now) instead of being lost.
			handOnEvent(mc);
			return;
		}
		if (broken) {
			closeIfBroken();
			return;
		}
		try {
			keyboard();
		} catch (RuntimeException | LinkageError e) {
			broke(e);
		}
		closeIfBroken();
	}

	private void keyboard() {
		int key = Keyboard.getEventKey();
		if (Keyboard.getEventKeyState()) {
			keyPressed(Keyboard.getEventCharacter(), key);
		} else if (key != 0) {
			keyUp(KeyInput.of(key));
		}
		mc().handleGuiKeyBindings();
	}

	/** A key press with its character (1.8.9 sends both at once): the key to the kit, then the character as typing. */
	@Override
	protected void keyPressed(char chr, int key) {
		boolean used = key != 0 && keyDown(KeyInput.of(key));
		Minecraft mc = mc();
		if (mc.screen != this) {
			// The key closed the screen without using it (a menu fading out leaves at the next key): the game has it, as the newer
			// lines' keyboard handler gives it, so Esc opens the pause menu and E the inventory at the first press.
			if (!used && key != 0 && mc.screen == null && mc.world != null) {
				gameKey(mc, key, true);
			}
			return;
		}
		if (chr >= ' ' && SharedConstants.isValidChatChar(chr)) {
			typed(chr);
		}
	}

	/** The current keyboard event, for a screen that has already closed: to the screen shown now, else to the game. */
	private static void handOnEvent(Minecraft mc) {
		Screen now = mc.screen;
		if (now != null) {
			now.handleKeyboard();
			return;
		}
		int key = Keyboard.getEventKey() == 0 ? Keyboard.getEventCharacter() + 256 : Keyboard.getEventKey();
		mc.handleGuiKeyBindings();
		if (mc.world != null) {
			gameKey(mc, key, Keyboard.getEventKeyState());
		}
	}

	/** A key as 1.8.9's game loop takes it with no screen open: its key bindings, and Escape pauses. */
	private static void gameKey(Minecraft mc, int key, boolean down) {
		net.minecraft.client.options.KeyBinding.set(key, down);
		if (down) {
			net.minecraft.client.options.KeyBinding.click(key);
			if (key == Keyboard.KEY_ESCAPE) {
				mc.pauseGame();
			}
		}
	}

	/** A click in whole GUI units (Minecraft's own path, used by the QA tour; real input arrives through {@link #handleMouse}). */
	@Override
	protected void mouseClicked(int mouseX, int mouseY, int button) {
		if (!guestClicked(mouseX, mouseY, button)) {
			pointerDown(mouseX + 0.5, mouseY + 0.5, button);
		}
	}

	@Override
	protected void mouseReleased(int mouseX, int mouseY, int button) {
		pointerUp(mouseX + 0.5, mouseY + 0.5, button);
	}

	@Override
	protected void mouseDragged(int mouseX, int mouseY, int button, long time) {
		pointerDragged(mouseX + 0.5, mouseY + 0.5, button);
	}

	/** The wheel, as the QA tour turns it (notches; positive is up). */
	public void scrolled(int notches) {
		wheel(hostMouseX(), hostMouseY(), notches);
	}

	/** Whether the screen takes keys the game would otherwise act on (typing, binding a key). */
	public boolean capturesKeys() {
		return holdsInput();
	}
}
