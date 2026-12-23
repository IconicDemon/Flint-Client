package com.flintclient.client.ui.kit;

import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.platform.HostScreen;
import com.flintclient.client.platform.KeyInput;
import com.flintclient.client.platform.Keys;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.PixelFace;
import com.flintclient.client.render.UiFont;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.FlintFrame;
import java.util.ArrayList;
import org.jspecify.annotations.Nullable;

/**
 * A screen drawn entirely by the kit: a tree of {@link Node}s at its own interface scale, with focus,
 * pointer capture, hover, tooltips, modal dialogs and text input handled here once for every control.
 *
 * <p><b>Scale.</b> The interface scale ({@link #unitScale()}, pixels per UI unit: a whole number, or a half step on Flint's own
 * screens, {@link #computeUnitScale}) comes from the window's own size, not Minecraft's GUI scale (the HUD keeps following
 * that): automatic, moved by {@link KitPrefs#uiScaleDelta()}, and limited so the screen's minimum layout fits the window
 * ({@link UiScale}). The screen is {@code window / unitScale} units, exactly (a fraction at a half step), so whatever is laid
 * out to its edges reaches the window's last pixel. Mouse positions arrive in GUI units; they are turned into physical pixels
 * exactly as the game scaled them ({@code × framebuffer width / GUI width}) and then into UI units ({@code ÷ unitScale}).
 * Drawing uses {@code Canvas.begin(frame, unitScale)}.
 *
 * <p><b>Input.</b> Every mouse handler returns true, so no click or wheel reaches the game behind. A
 * press on a control holds the pointer until that button is released; other buttons meanwhile are
 * swallowed. Keys go first to a focused node that captures keys (a key capture waiting for a key), then:
 * Escape goes to a focused node that {@linkplain Node#handlesEscape() handles it} (a field being renamed),
 * else closes the top dialog or the screen; Tab and Shift+Tab move focus (inside the top dialog while one
 * is open); the focused node gets the key; unused arrows move focus spatially. Focus from the keyboard
 * shows the focus ring and is narrated when Minecraft's narrator is on; focus from a click never shows
 * the ring.
 *
 * <p><b>Text input.</b> While a node that accepts text is focused, the game's text input is started for
 * this screen, so typed characters arrive ({@link #typed}); it stops when focus moves away and when the screen is
 * removed.
 *
 * <p>Subclasses build the tree once ({@link #build}) and place it for the current size
 * ({@link #layoutContent}); resizing keeps the tree, its focus and scroll positions. Kit screens don't
 * pause the game ({@link #pausesGame()}).
 *
 * <p>It is the same on every Minecraft line: the engine's own screen is {@link HostScreen} (a platform class), which hands
 * this class every event in GUI units and answers its questions about the window, the pointer and the narrator. Render
 * thread.
 */
public abstract class KitScreen extends HostScreen {
	private final Node root = new Node();
	private final ArrayList<Node> modals = new ArrayList<>();
	private final ArrayList<@Nullable Node> modalReturnFocus = new ArrayList<>();
	/** Closed modals still painting their exit motion ({@link Node#modalLeave()}); they take no input. */
	private final ArrayList<Node> leavingModals = new ArrayList<>();
	/** Reused for focus walks (tab order). */
	private final ArrayList<Node> focusOrder = new ArrayList<>();
	private final KitTooltip tooltip = new KitTooltip();
	private final int minWidth;
	private final int minHeight;
	private float uiScale = 1;
	private float uiWidth;
	private float uiHeight;
	private float opacity = 1.0F;
	/** The content's vertical shift in UI units (open and close animations); dialogs and tooltips stay put. */
	private float contentShift;
	/** The content's scale about the screen's middle, for open and close animations (1: none). */
	private float contentZoom = 1;
	/**
	 * A tab switch between two of Flint's full-screen menus (Right Shift's Mods to Cosmetics, Social back to Home): the screen
	 * handed over to opens with its backdrop and top bar already there and only its content coming in, the way a page change
	 * inside one menu does (owner 12-21). When the hand-over was asked for (Clock nanos; 0 none) and which way it goes.
	 */
	private static long handoffNanos;
	private static int handoffDir;
	private static final long HANDOFF_WINDOW_NANOS = 600_000_000L;
	/**
	 * The dim over the game the last Flint screen drew (ARGB with its fade in the alpha; 0 none), and the one the screen being
	 * handed over to starts from: the dim goes on from the screen left's to its own over {@link #DIM_HANDOVER_MILLIS}, never a
	 * lighter frame between them (review 12-22: the world flashed brighter on Home -> Cosmetics).
	 */
	private static int paintedDim;
	private static int handoffDim;
	private int dimFrom;
	private long dimNanos;
	public static final float DIM_HANDOVER_MILLIS = 160;
	/** The content coming in after a hand-over: when it began (Clock nanos; 0 none) and from which side. */
	private long switchNanos;
	private int switchDir;
	/** A switch's content: fade and slide length (ms) and slide (units), the same as DsMotion.PAGE_IN / PAGE_SLIDE. */
	public static final float SWITCH_MILLIS = 165;
	public static final float SWITCH_SLIDE = 8;
	private @Nullable Node focused;
	private @Nullable Node hovered;
	private @Nullable Node captured;
	/** The mouse button holding {@link #captured}; only its release ends the capture. */
	private int capturedButton;
	private boolean focusVisible;
	private boolean layoutDirty = true;
	private boolean textInput;
	private boolean built;
	private @Nullable Node hoverTipNode;
	private TextLine @Nullable [] hoverTipLines;
	private long hoverSince;
	private final float[] anchor = new float[4];
	private float mouseX = -1;
	private float mouseY = -1;
	private final PaintMeter meter = new PaintMeter();
	/** Readied out of sight ({@link #rehearseOpen}): no pointer, nothing shown or played. */
	private boolean rehearsing;

	/** {@code minWidth × minHeight}: the smallest layout in UI units, which the interface scale keeps in the window. */
	protected KitScreen(String title, int minWidth, int minHeight) {
		super(title);
		this.minWidth = minWidth;
		this.minHeight = minHeight;
		root.attach(this);
		meter.opening();
		if (PaintMeter.BENCH) {
			meter.benchName(getClass().getSimpleName());
		}
	}

	/** Adds the screen's nodes to {@code root}; called once, before the first layout. */
	protected abstract void build(Node root);

	/** Places the top-level nodes for a screen of {@code width × height} UI units. */
	protected abstract void layoutContent(float width, float height);

	// ---------- lifecycle ----------

	@Override
	protected final void opened() {
		updateScale();
		if (!built) {
			built = true;
			build(root);
		}
		invalidateLayout();
	}

	/** A resize keeps the tree (focus, scroll positions, text being typed); only the scale and layout change. */
	@Override
	protected void resized() {
		updateScale();
		invalidateLayout();
	}

	@Override
	protected void initialFocus(boolean keyboard) {
		// As vanilla: a screen opened from the keyboard starts with its first control focused.
		if (keyboard) {
			layoutIfNeeded();
			setFocus(FocusNav.next(collectFocusable(), null, true), true);
		}
	}

	/** Shown again (returning from another screen): a focused text field takes typing again. */
	@Override
	protected void shown() {
		textInput = false;
		updateTextInput();
		meter.opening();
	}

	@Override
	protected void hidden() {
		meter.report(getClass().getSimpleName());
		captured = null;
		if (textInput) {
			textInput = false;
			hostTextInput(false);
		}
	}

	/** Once per game tick while shown (nothing by default). */
	@Override
	protected void update() {
	}

	/** Something asked the screen to close: by default it closes at once. */
	@Override
	protected void closeRequested() {
		hostCloseNow();
	}

	// ---------- out of sight ({@code control.rshift.MenuRehearsal}) ----------

	/**
	 * Builds this screen out of sight at the window's size, as its opening would (Minecraft's set-up, {@link #build}), without
	 * showing it: no focus, sound or narration, and the pointer is nowhere. Render thread.
	 */
	public final void rehearseOpen() {
		rehearsing = true;
		hostRehearse();
	}

	/** Whether this screen is only being readied out of sight. */
	protected final boolean rehearsing() {
		return rehearsing;
	}

	/** Whether readying it failed (it is then dropped; the real opening reports a failure as always). */
	public final boolean rehearsalBroken() {
		return hostBroken();
	}

	/** Its interface scale and the shared style for it again, and its layout now (what its first frame would do first). */
	public final void rehearseLayout() {
		refreshScale();
		layoutIfNeeded();
	}

	/** Its backdrop into a silent frame ({@code Frame.silent}), as its first frame draws it (a step of its own: less per frame). */
	public final void rehearseBackdrop(Frame frame) {
		paintBackground(frame);
	}

	/**
	 * Its content into a silent frame ({@code Frame.silent}) as it looks once its opening has finished (fully shown, in place).
	 * Render thread.
	 */
	public final void rehearsePaint(Frame frame) {
		setOpacity(1);
		setContentShift(0);
		setContentZoom(1);
		paint(frame);
	}

	/**
	 * As {@link #rehearsePaint}, but only the nodes numbered {@code from} (inclusive) to {@code to} (exclusive) in drawing order
	 * draw; the rest are walked and skipped, so a screen's first paint can be spread over frames. Returns how many nodes the
	 * screen has (a slice past the end drew none). Render thread.
	 */
	/** The slowest node the last {@link #rehearsePaintSlice} drew, with its milliseconds ("" when it drew none): for the log. */
	public static String rehearsalSlowestNode() {
		return Node.sliceSlowest();
	}

	public final int rehearsePaintSlice(Frame frame, int from, int to) {
		Node.sliceOn(from, to);
		try {
			rehearsePaint(frame);
		} catch (RuntimeException | Error e) {
			// Never left on: every later paint, seen or not, draws every node.
			Node.sliceOff();
			throw e;
		}
		return Node.sliceOff();
	}

	/**
	 * Its interface scale and the shared style for it again (another screen's may have been applied since), keeping its
	 * layout when the scale and size came out the same, so a step doesn't lay the whole screen out again. Render thread.
	 */
	public final void rehearseStyle() {
		float scale = uiScale;
		float w = uiWidth;
		float h = uiHeight;
		updateScale();
		if (scale != uiScale || w != uiWidth || h != uiHeight) {
			invalidateLayout();
		}
	}

	/** Recomputes the interface scale (the preferences or window changed). */
	public void refreshScale() {
		updateScale();
		invalidateLayout();
	}

	private void updateScale() {
		int windowW = hostWindowWidth();
		int windowH = hostWindowHeight();
		uiScale = Math.max(1.0F, computeUnitScale(windowW, windowH));
		uiWidth = windowW / uiScale;
		uiHeight = windowH / uiScale;
	}

	/**
	 * The exact interface scale (pixels per unit) for a window of {@code windowW × windowH} pixels: by default
	 * {@link #computeUiScale}'s whole number. Flint's own screens ({@code DsScreen}) answer a half step from the window's height
	 * ({@link UiScale#flint}).
	 */
	protected float computeUnitScale(int windowW, int windowH) {
		return computeUiScale(windowW, windowH);
	}

	/**
	 * The interface scale for a window of {@code windowW × windowH} pixels: by default the kit's automatic scale moved by
	 * the interface size setting and kept so the minimum layout fits ({@link UiScale#compute}). A screen with its own
	 * proportions to keep may choose differently.
	 */
	protected int computeUiScale(int windowW, int windowH) {
		return UiScale.compute(Kit.prefs().uiScaleDelta(), windowW, windowH, minWidth, minHeight, hostGuiScale(),
			Frame.backingScale());
	}

	/**
	 * The interface scale as a whole number (a half step rounded; at least 1): only for things made per whole scale (font
	 * preloads). Converting between units and pixels takes {@link #unitScale()}.
	 */
	public int uiScale() {
		return Math.max(1, Math.round(uiScale));
	}

	/** Pixels per UI unit exactly: a half step (1.5, 2.5 ...) on Flint's own screens at most window heights. */
	public float unitScale() {
		return uiScale;
	}

	public float uiWidth() {
		return uiWidth;
	}

	public float uiHeight() {
		return uiHeight;
	}

	public Node root() {
		return root;
	}

	/** The whole screen's opacity (open and close fades); 1 draws normally. */
	public float opacity() {
		return opacity;
	}

	/**
	 * Asks the next Flint screen to open within 0.6 s to take over as a tab switch: no fade of the backdrop or top bar, only its
	 * content fading and sliding in from {@code dir} (+1 right, -1 left, 0 rising). Call it just before showing that screen.
	 */
	public static void handoff(int dir) {
		handoffNanos = Clock.nanos();
		handoffDir = Integer.signum(dir);
		handoffDim = paintedDim;
	}

	/** True once, for the screen opening right after {@link #handoff} (it then skips its own open fade); starts the switch. */
	protected final boolean takeHandoff() {
		long at = handoffNanos;
		handoffNanos = 0;
		if (at == 0 || Clock.nanos() - at > HANDOFF_WINDOW_NANOS || Kit.reduced()) {
			return false;
		}
		switchNanos = Math.max(1, Clock.nanos());
		switchDir = handoffDir;
		dimFrom = handoffDim;
		dimNanos = dimFrom != 0 ? switchNanos : 0;
		return true;
	}

	/**
	 * The dim to draw over the game now for a screen whose own is {@code own} at full opacity {@code opacity}: during a hand-over
	 * it goes from the screen left's dim to this one's (ease-out cubic, {@link #DIM_HANDOVER_MILLIS}); else {@code own} faded by
	 * {@code opacity}. Remembered as the dim drawn ({@link #handoff} passes it on). Draw it at full opacity. No allocation.
	 */
	protected final int backdropDim(int own, float opacity) {
		int a = Math.round((own >>> 24) * Math.clamp(opacity, 0.0F, 1.0F));
		int faded = (a << 24) | (own & 0xFFFFFF);
		int dim = faded;
		if (dimNanos != 0) {
			float t = (Clock.nanos() - dimNanos) / 1.0E6F / DIM_HANDOVER_MILLIS;
			if (t >= 1 || Kit.reduced()) {
				dimNanos = 0;
			} else {
				float u = 1 - Math.max(0, t);
				dim = mixArgb(dimFrom, faded, 1 - u * u * u);
			}
		}
		paintedDim = dim;
		return dim;
	}

	/** {@code a} to {@code b} by {@code t}, channel by channel. */
	private static int mixArgb(int a, int b, float t) {
		int out = 0;
		for (int shift = 24; shift >= 0; shift -= 8) {
			int ca = (a >>> shift) & 0xFF;
			int cb = (b >>> shift) & 0xFF;
			out |= (Math.round(ca + (cb - ca) * t) & 0xFF) << shift;
		}
		return out;
	}

	/** When the running hand-over began (Clock nanos), 0 when none is running (a top bar picks up the bar left's accent line). */
	public long switchStartNanos() {
		return switchNanos;
	}

	/** How far a hand-over's content has come in (0..1, ease-out cubic); 1 when none is running. */
	public float switchIn() {
		if (switchNanos == 0) {
			return 1;
		}
		float t = (Clock.nanos() - switchNanos) / 1.0E6F / SWITCH_MILLIS;
		if (t >= 1 || Kit.reduced()) {
			switchNanos = 0;
			return 1;
		}
		float u = 1 - Math.max(0, t);
		// As a page change (DsMotion.PAGE_IN_FROM): most of the way there on the press frame, never a bare backdrop or a dim blink.
		return SWITCH_FROM + (1 - SWITCH_FROM) * (1 - u * u * u);
	}

	/** Where a hand-over's content starts on its press frame (DsMotion.PAGE_IN_FROM). */
	private static final float SWITCH_FROM = com.flintclient.client.ui.kit.ds.DsMotion.PAGE_IN_FROM;

	/** The content's sideways slide now, in units (a node that must not move with the content, the top bar, subtracts it). */
	public float switchShift() {
		float e = switchIn();
		return e >= 1 ? 0 : switchDir == 0 ? 0 : switchDir * SWITCH_SLIDE * (1 - e);
	}

	/** This frame's switch progress and content shift (read by the top bar, which stays put). */
	private float frameSwitchIn = 1;
	private float frameSwitchX;
	private float frameSwitchY;

	/** This frame's hand-over progress (1: none), as the content is drawn. */
	public float frameSwitchIn() {
		return frameSwitchIn;
	}

	/** This frame's hand-over shift of the content, x and y in units. */
	public float frameSwitchX() {
		return frameSwitchX;
	}

	public float frameSwitchY() {
		return frameSwitchY;
	}

	/** The content's rise now, in units (a hand-over with no side rises 4 units). */
	private float switchRise() {
		float e = switchIn();
		return e >= 1 || switchDir != 0 ? 0 : 4 * (1 - e);
	}

	public void setOpacity(float opacity) {
		this.opacity = Math.clamp(opacity, 0.0F, 1.0F);
	}

	/**
	 * Moves everything but dialogs and tooltips down by {@code units} (snapped to whole pixels), for open
	 * and close animations; pointer input follows the shift, so nothing needs a new layout.
	 */
	public void setContentShift(float units) {
		this.contentShift = units;
	}

	/** The current {@link #setContentShift} in units (a node that must not move with the content subtracts it). */
	public float contentShift() {
		return contentShift;
	}

	/**
	 * Scales everything but dialogs and tooltips about the screen's middle (a window growing into place). Pointer input
	 * doesn't follow it, so it is only for brief animations.
	 */
	public void setContentZoom(float scale) {
		this.contentZoom = scale;
	}

	/** The shift in whole pixels, and in UI units after snapping. */
	private int shiftPx() {
		return Math.round(contentShift * uiScale);
	}

	/** A pointer's y in the coordinates of whatever takes input now (the content is shifted; dialogs aren't). */
	private float localY(double guiY) {
		return toUiY(guiY) - (modals.isEmpty() ? (float) shiftPx() / uiScale : 0);
	}

	/** The font setting ({@link UiFont#version}) the layout was made in. */
	private int laidOutFont = UiFont.version();

	void invalidateLayout() {
		layoutDirty = true;
	}

	private void layoutIfNeeded() {
		// The font setting changed since the last layout: every width was measured in the other font.
		if (laidOutFont != UiFont.version()) {
			laidOutFont = UiFont.version();
			layoutDirty = true;
		}
		if (!layoutDirty) {
			return;
		}
		layoutDirty = false;
		long began = System.nanoTime();
		root.setBounds(0, 0, uiWidth, uiHeight);
		layoutContent(uiWidth, uiHeight);
		for (int i = 0; i < modals.size(); i++) {
			modals.get(i).setBounds(0, 0, uiWidth, uiHeight);
		}
		for (int i = 0; i < leavingModals.size(); i++) {
			leavingModals.get(i).setBounds(0, 0, uiWidth, uiHeight);
		}
		OpenCost.layout(System.nanoTime() - began);
	}

	/** False ignores (and swallows) all input, for example while a closing animation runs. */
	protected boolean acceptsInput() {
		return true;
	}

	// ---------- coordinates ----------

	/** GUI units (from Minecraft's mouse events) to UI units. */
	public float toUiX(double guiX) {
		return (float) (guiX * hostWindowWidth() / hostScaledWidth() / uiScale);
	}

	public float toUiY(double guiY) {
		return (float) (guiY * hostWindowHeight() / hostScaledHeight() / uiScale);
	}

	/** Where the IME's candidate window goes (the caret), in UI units; from a focused text field's drawing. */
	public void setTextInputArea(float x0, float y0, float x1, float y1) {
		// UI units to GUI units: window pixels per GUI unit are the window over its GUI size (a fraction at a half-step scale).
		float k = (float) uiScale * hostScaledWidth() / Math.max(1, hostWindowWidth());
		hostTextInputArea(Math.round(x0 * k), Math.round(y0 * k), Math.round(x1 * k), Math.round(y1 * k));
	}

	// ---------- state for nodes ----------

	public @Nullable Node hovered() {
		return hovered;
	}

	public @Nullable Node focused() {
		return focused;
	}

	public @Nullable Node captured() {
		return captured;
	}

	/** The pointer in UI units (updated every frame and on every mouse event). */
	public float mouseX() {
		return mouseX;
	}

	public float mouseY() {
		return mouseY;
	}

	/** True while focus came from the keyboard (the focus ring shows). */
	public boolean focusVisible() {
		return focusVisible;
	}

	/** True while a focused node takes every key (a key capture waiting for a key). */
	public boolean capturingKeys() {
		return focused != null && focused.capturesKeys();
	}

	/** True while a text field has focus (typing must not trigger shortcuts). */
	public boolean typing() {
		return textInput;
	}

	/**
	 * Typing in a field or waiting for a key to bind: Minecraft then leaves keys it would otherwise take
	 * for itself alone ({@code Minecraft.handleGlobalKeyPress} skips the friends key; screenshot and
	 * fullscreen keys still act first, as on Minecraft's own Key Binds screen). Screen's own hook from 26.3 on; on older
	 * versions nothing asks.
	 */
	@Override
	protected boolean holdsInput() {
		return textInput || capturingKeys();
	}

	/** Kit screens sit over a live game, as the inventory does; a subclass that should pause overrides this. */
	@Override
	protected boolean pausesGame() {
		return false;
	}

	/** Moves focus to {@code node} as a click would (no focus ring). */
	public void focus(@Nullable Node node) {
		setFocus(node, false);
	}

	/** Moves focus to {@code node} as the keyboard would: ring, scrolled into view, narrated. */
	public void focusFromKeyboard(@Nullable Node node) {
		setFocus(node, true);
	}

	private void setFocus(@Nullable Node node, boolean keyboard) {
		focusVisible = keyboard && node != null;
		if (node != focused) {
			Node old = focused;
			focused = node;
			if (old != null) {
				old.focusChanged(false);
			}
			if (node != null) {
				node.focusChanged(true);
			}
			updateTextInput();
			if (node != null && keyboard) {
				narrate(node);
			}
		}
		if (node != null && keyboard) {
			for (Node p = node.parent; p != null; p = p.parent) {
				p.reveal(node);
			}
		}
	}

	private void updateTextInput() {
		boolean wanted = focused != null && focused.acceptsText() && focused.enabled();
		if (wanted != textInput) {
			textInput = wanted;
			hostTextInput(wanted);
		}
	}

	/** Narrates {@code node} again (its state changed while focused), when the narrator is on. */
	public void announce(Node node) {
		narrate(node);
	}

	/** Speaks the node's name and state when Minecraft's narrator is on (built only then). */
	private void narrate(Node node) {
		String text = node.narration();
		if (!text.isEmpty()) {
			hostNarrate(text);
		}
	}

	/** A node was removed or hidden: drop any focus, hover or capture inside it. */
	void forget(Node node) {
		if (focused != null && node.contains(focused)) {
			setFocus(null, false);
		}
		if (hovered != null && node.contains(hovered)) {
			hovered = null;
		}
		if (captured != null && node.contains(captured)) {
			captured = null;
		}
		if (hoverTipNode != null && node.contains(hoverTipNode)) {
			hoverTipNode = null;
		}
	}

	/** Called when a control is activated: silent ({@link Kit#clickSound}), unless a subclass changes it. */
	protected void playClick() {
		Kit.clickSound();
	}

	// ---------- modals ----------

	/**
	 * Whether Flint's own toasts (friends' notices, Recap's card) wait now: a dialog or sheet (a modal with a scrim) is open over
	 * this screen, or the screen is a dialog itself ({@code FlintHostScreen} says so). They carry on, with the time they had left,
	 * once it closes, so nothing draws over a modal's scrim (audit C42).
	 */
	public boolean holdsToasts() {
		return holdsToastsNow() || topBarBottom() > 0 && !toastsOverPage();
	}

	/**
	 * Whether Flint's toasts show over this screen's page under its top bar. By default not (fit review 12-22: at 1024 x 768 a
	 * friend request and "Address copied" covered the Mods page's search, Filter and a row of tiles): on a screen with Flint's
	 * top bar they wait, with the time they had left, and show once it closes. The HUD editor shows them (it is the game's HUD).
	 */
	protected boolean toastsOverPage() {
		return false;
	}

	private static @Nullable KitScreen menuMemoScreen;
	private static long menuMemoAt;
	private static boolean menuMemo;

	/**
	 * Whether one of Flint's menus with its top bar (Right Shift, Cosmetics, the Store, Social) is what the game shows; not the
	 * HUD editor, which is the game's HUD. Under one, Minecraft's chat, hotbar and status bars are not drawn (fit review 12-22: at
	 * 1366 x 768 the hotbar sat over the Armor card, at 1024 x 768 over the Mods tiles); they are back the moment it closes.
	 * Asked by the HUD hooks several times a frame: the answer is kept for a tenth of a second per screen. Render thread.
	 */
	public static boolean flintMenuOpen() {
		if (!(HostScreen.current() instanceof KitScreen screen)) {
			menuMemoScreen = null;
			return false;
		}
		long now = Clock.millis();
		if (screen != menuMemoScreen || now - menuMemoAt > 100) {
			menuMemoScreen = screen;
			menuMemoAt = now;
			menuMemo = screen.topBarBottom() > 0 && !screen.toastsOverPage();
		}
		return menuMemo;
	}

	/** The screen's top bar, as last found ({@link #toastTop}). */
	private com.flintclient.client.ui.kit.ds.@org.jspecify.annotations.Nullable DsTopBar toastBar;

	/**
	 * Where toasts start on this screen, in Minecraft's GUI units: under its top bar (and a small gap), so no toast covers the
	 * bar's controls (Esc, close, the tabs); 0 for a screen without one. Both lines' toasts use it (audit P1-2).
	 */
	public int toastTop() {
		com.flintclient.client.ui.kit.ds.DsTopBar bar = toastBar;
		if (bar == null || !bar.visible()) {
			bar = findTopBar(root);
			toastBar = bar;
		}
		if (bar == null || !bar.visible()) {
			return 0;
		}
		double units = bar.y() + bar.height() + com.flintclient.client.ui.kit.ds.Ds.S8;
		return (int) Math.ceil(units * unitScale() / Math.max(0.0001, com.flintclient.client.platform.Frame.windowGuiRatio()));
	}

	/** The bottom of this screen's top bar in its own units (0 without one): popovers never open over it. */
	public float topBarBottom() {
		com.flintclient.client.ui.kit.ds.DsTopBar bar = toastBar;
		if (bar == null || !bar.visible()) {
			bar = findTopBar(root);
			toastBar = bar;
		}
		return bar == null || !bar.visible() ? 0 : bar.y() + bar.height();
	}

	private static com.flintclient.client.ui.kit.ds.@org.jspecify.annotations.Nullable DsTopBar findTopBar(Node node) {
		if (node instanceof com.flintclient.client.ui.kit.ds.DsTopBar bar) {
			return bar;
		}
		for (int i = 0; i < node.childCount(); i++) {
			com.flintclient.client.ui.kit.ds.DsTopBar found = findTopBar(node.child(i));
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private boolean holdsToastsNow() {
		for (Node modal : modals) {
			if (modal.modalScrim() != 0) {
				return true;
			}
		}
		return false;
	}

	/** Shows {@code modal} over everything (with a scrim); focus moves into it and returns when it closes. */
	public void showModal(Node modal) {
		leavingModals.remove(modal);
		modalReturnFocus.add(focused);
		modals.add(modal);
		modal.parent = null;
		modal.attach(this);
		modal.setBounds(0, 0, uiWidth, uiHeight);
		captured = null;
		Node first = modal instanceof Dialog dialog ? dialog.initialFocus() : null;
		if (first == null || !first.canFocus()) {
			focusOrder.clear();
			modal.collectFocusable(focusOrder);
			first = focusOrder.isEmpty() ? null : focusOrder.getFirst();
		}
		setFocus(first, focusVisible);
	}

	public void closeModal(Node modal) {
		int index = modals.indexOf(modal);
		if (index < 0) {
			return;
		}
		forget(modal);
		modals.remove(index);
		Node back = modalReturnFocus.remove(index);
		if (modal.modalLeave()) {
			leavingModals.add(modal);
		} else {
			modal.attach(null);
		}
		boolean keyboard = focusVisible;
		setFocus(back != null && back.screen == this && back.canFocus() ? back : null, keyboard);
	}

	public boolean hasModal() {
		return !modals.isEmpty();
	}

	private Node scope() {
		return modals.isEmpty() ? root : modals.getLast();
	}

	/** Where input goes now: the top dialog over the screen, else its root (QA tours find their buttons here). */
	public Node inputRoot() {
		return scope();
	}

	private ArrayList<Node> collectFocusable() {
		focusOrder.clear();
		scope().collectFocusable(focusOrder);
		return focusOrder;
	}

	// ---------- drawing ----------

	@Override
	protected void paintBackground(Frame frame) {
		FlintFrame.begin(frame.target());
		Canvas c = Canvas.begin(frame);
		try {
			paintBackdrop(c);
		} finally {
			c.end();
		}
	}

	/**
	 * Behind the screen, in GUI units: the menu artwork with the page veil on the title screen, or a dim
	 * over the game that fades with the screen's opacity (no blur pass).
	 */
	protected void paintBackdrop(Canvas c) {
		if (!hostInWorld()) {
			hostPaintMenuBackdrop(c);
		} else {
			c.fill(0, 0, c.px(hostGuiWidth()), c.px(hostGuiHeight()), backdropDim(Tokens.DIM, opacity));
		}
	}

	@Override
	protected void paint(Frame frame) {
		meter.begin();
		long began = System.nanoTime();
		try {
			paintScreen(frame);
		} finally {
			meter.painted(began, System.nanoTime());
		}
	}

	private void paintScreen(Frame frame) {
		Canvas c = Canvas.begin(frame, uiScale);
		int font = PixelFace.begin(fontMode(minecraftFont()));
		try {
			layoutIfNeeded();
			updatePointer();
			c.setOpacity(opacity);
			// The open and close fades are a layer: the game's own pictures (items, faces, the player) wait until it is all there.
			c.setReveal(opacity);
			// A tab switch's content (handoff): fading and sliding in under a top bar that stays put (DsTopBar undoes it).
			frameSwitchIn = switchIn();
			frameSwitchX = switchShift();
			frameSwitchY = switchRise();
			if (frameSwitchIn < 1) {
				c.setOpacity(opacity * frameSwitchIn);
				// The content's own game pictures (the player, items) wait for it too, never at full over a clear page.
				c.setReveal(opacity * frameSwitchIn);
			}
			int shiftX = c.px(frameSwitchX);
			int shift = shiftPx() + c.px(frameSwitchY);
			boolean shifted = shift != 0 || shiftX != 0;
			if (shifted) {
				// Through the canvas, so scroll views clip exactly where the shifted content is.
				c.pushOffset(shiftX, shift);
			}
			boolean zoomed = Math.abs(contentZoom - 1) > 0.0005F;
			if (zoomed) {
				c.pushZoom(contentZoom, c.px(uiWidth) / 2.0F, c.px(uiHeight) / 2.0F);
			}
			root.paintTree(c);
			if (zoomed) {
				c.popOffset();
			}
			if (shifted) {
				c.popOffset();
			}
			c.setOpacity(opacity);
			c.setReveal(opacity);
			// Scrims cover the window to its last pixel whatever the scale (a fraction of a unit left over at a half step).
			int fullW = Math.max(c.px(uiWidth), hostWindowWidth()) + c.scale();
			int fullH = Math.max(c.px(uiHeight), hostWindowHeight()) + c.scale();
			for (int i = 0; i < modals.size(); i++) {
				frame.nextLayer();
				int scrim = modals.get(i).modalScrim();
				if ((scrim >>> 24) != 0) {
					c.fill(0, 0, fullW, fullH, scrim);
				}
				modals.get(i).paintTree(c);
			}
			for (int i = 0; i < leavingModals.size(); i++) {
				Node leaving = leavingModals.get(i);
				if (leaving.modalGone()) {
					leavingModals.remove(i--);
					leaving.attach(null);
					continue;
				}
				frame.nextLayer();
				int scrim = leaving.modalScrim();
				if ((scrim >>> 24) != 0) {
					c.fill(0, 0, fullW, fullH, scrim);
				}
				leaving.paintTree(c);
			}
			int tips = PixelFace.begin(fontMode(minecraftFont() || minecraftTooltips()));
			try {
				paintTooltip(c, frame);
			} finally {
				PixelFace.end(tips);
			}
		} finally {
			PixelFace.end(font);
			c.end();
			// Even when a paint throws: an unended Flint frame leaves the shape atlas batching with no upload (a second end, as a
			// screen's own failure path makes, does nothing).
			FlintFrame.end();
		}
	}

	/** Hover from the pointer's exact position (the draw call's arguments are whole GUI units). */
	private void updatePointer() {
		if (rehearsing) {
			mouseX = -1_000_000;
			mouseY = -1_000_000;
			hovered = null;
			return;
		}
		mouseX = toUiX(hostMouseX());
		mouseY = localY(hostMouseY());
		if (captured != null) {
			hovered = captured.containsPoint(mouseX, mouseY) ? captured : null;
		} else {
			hovered = scope().hit(mouseX, mouseY);
		}
	}

	private void paintTooltip(Canvas c, Frame frame) {
		Node tip = null;
		TextLine[] lines = null;
		if (focused != null && focusVisible && focused.tooltipLines() != null) {
			// Keyboard focus shows the tooltip at once.
			tip = focused;
			lines = focused.tooltipLines();
		} else if (hovered != null && captured == null && hovered.tooltipLines() != null) {
			long now = Clock.millis();
			// The delay restarts for another control, or another part of one (each swatch has its own).
			if (hovered != hoverTipNode || hovered.tooltipLines() != hoverTipLines) {
				hoverTipNode = hovered;
				hoverTipLines = hovered.tooltipLines();
				hoverSince = now;
			}
			if (now - hoverSince >= Kit.TOOLTIP_DELAY_MILLIS) {
				tip = hovered;
				lines = hovered.tooltipLines();
			}
		} else {
			hoverTipNode = null;
		}
		if (tip != null && lines != null && lines.length > 0) {
			frame.nextLayer();
			tip.tooltipAnchor(anchor);
			float k = tooltipScale();
			tooltip.paint(c, k == 1 ? lines : scaled(lines, k), anchor[0], anchor[1], anchor[2], anchor[3], uiWidth, uiHeight, k, tooltipLook());
		}
	}

	/**
	 * How much larger than the kit's own tooltips are on this screen (1: as the kit draws them). A screen whose type is
	 * sized its own way (the Right Shift menu) keeps its tooltips as readable as its rows.
	 */
	protected float tooltipScale() {
		return 1;
	}

	/** A tooltip's panel ({@code radius} in the kit's units, before {@link #tooltipScale}), its edge, and its first and other lines. */
	public record TooltipLook(int fill, int border, float radius, int title, int text) {
	}

	/** How this screen's tooltips look: the kit's own (a dark panel, a faint edge, a bright title over muted lines). */
	protected TooltipLook tooltipLook() {
		return new TooltipLook(Tokens.TOOLTIP_FILL, Tokens.TOOLTIP_BORDER, 4, Tokens2.TEXT, Tokens2.muted());
	}

	/**
	 * Whether every piece of text on this screen is drawn in Minecraft's own font, Flint's faces standing in at their sizes;
	 * measured the same way while it handles input, so a caret lands where it is drawn. The font setting's choice
	 * ({@link UiFont}) unless a screen keeps a font of its own.
	 */
	protected boolean minecraftFont() {
		return UiFont.minecraft();
	}

	/** Whether this screen's tooltips are in Minecraft's font even though the rest of it is not (see {@link #minecraftFont()}). */
	protected boolean minecraftTooltips() {
		return false;
	}

	/**
	 * The pixel scale Minecraft's font is drawn at on this screen, the same for every piece of text, or
	 * {@link PixelFace#BY_SIZE} for each piece at the scale nearest its own size.
	 */
	protected int minecraftFontScale() {
		return PixelFace.BY_SIZE;
	}

	private int fontMode(boolean minecraft) {
		return minecraft ? minecraftFontScale() : PixelFace.OFF;
	}

	private TextLine @Nullable [] scaledSource;
	private TextLine[] scaledLines = new TextLine[0];
	private float scaledBy;
	/** The scale {@link #scaledLines}' face was sized for. */
	private float scaledAt;

	/**
	 * {@code lines} with their type {@code k} times the kit's tooltip size, its em the whole pixels it is drawn at on this screen
	 * ({@code ScaledFont#atPixels}: one face for the window sizes that round alike, not one per window size); remade only when
	 * the text, size or scale changes.
	 */
	private TextLine[] scaled(TextLine[] lines, float k) {
		float at = unitScale();
		boolean same = lines == scaledSource || scaledLines.length == lines.length && k == scaledBy;
		for (int i = 0; same && lines != scaledSource && i < lines.length; i++) {
			same = lines[i].text().equals(scaledLines[i].text());
		}
		if (!same || k != scaledBy || at != scaledAt) {
			com.flintclient.client.render.FontFace face = com.flintclient.client.render.ScaledFont.atPixels(
				com.flintclient.client.render.FlintFonts.LABEL, 5.2F * k, at);
			scaledLines = new TextLine[lines.length];
			for (int i = 0; i < lines.length; i++) {
				scaledLines[i] = new TextLine(face, lines[i].text());
			}
			scaledBy = k;
			scaledAt = at;
		}
		scaledSource = lines;
		return scaledLines;
	}

	// ---------- input ----------

	/** A mouse button went down at ({@code x}, {@code y}) GUI units. */
	@Override
	protected boolean pointerDown(double x, double y, int button) {
		int font = PixelFace.begin(fontMode(minecraftFont()));
		try {
			return clicked(x, y, button);
		} finally {
			PixelFace.end(font);
		}
	}

	private boolean clicked(double x, double y, int button) {
		if (!acceptsInput()) {
			return true;
		}
		float mx = toUiX(x);
		float my = localY(y);
		if (captured != null) {
			if (button != capturedButton) {
				// Another button during a drag: swallowed, so the drag goes on.
				return true;
			}
			// The held button pressed again: its release was missed, so that capture ends first.
			Node old = captured;
			captured = null;
			old.mouseUp(mx, my, button);
		}
		if (focused != null && focused.capturesKeys() && focused.captureMouseButton(button)) {
			return true;
		}
		Node target = scope().hit(mx, my);
		focusVisible = false;
		if (target == null) {
			if (modals.isEmpty()) {
				setFocus(null, false);
				clickedOutside(mx, my, button);
			}
			return true;
		}
		Node focusTarget = target;
		while (focusTarget != null && !focusTarget.canFocus()) {
			focusTarget = focusTarget.parent;
		}
		setFocus(focusTarget, false);
		if (target.enabled() && target.mouseDown(mx, my, button)) {
			captured = target;
			capturedButton = button;
		}
		return true;
	}

	/**
	 * A press of any button that hit no interactive node while no dialog is open (focus was just cleared).
	 * That includes the non-interactive parts of the screen's own window (its background, labels), not
	 * only the space outside it, so a subclass that closes on a click outside checks the point against
	 * its window's bounds (UI units, content coordinates).
	 */
	protected void clickedOutside(float x, float y, int button) {
	}

	@Override
	protected boolean pointerUp(double x, double y, int button) {
		Node node = captured;
		if (node == null || button != capturedButton) {
			return true;
		}
		captured = null;
		if (acceptsInput()) {
			node.mouseUp(toUiX(x), localY(y), button);
		}
		return true;
	}

	@Override
	protected boolean pointerDragged(double x, double y, int button) {
		int font = PixelFace.begin(fontMode(minecraftFont()));
		try {
			if (captured != null && acceptsInput()) {
				captured.mouseDrag(toUiX(x), localY(y));
			}
			return true;
		} finally {
			PixelFace.end(font);
		}
	}

	@Override
	protected boolean wheel(double x, double y, double scrollY) {
		if (!acceptsInput() || scrollY == 0) {
			return true;
		}
		float mx = toUiX(x);
		float my = localY(y);
		for (Node node = scope().deepest(mx, my); node != null; node = node.parent) {
			if (node.scroll(mx, my, scrollY)) {
				return true;
			}
		}
		// Nothing on the way up took it: a layer drawn over another (the HUD page over the HUD editor) passes the wheel to
		// what a click there would reach.
		for (Node node = scope().hit(mx, my); node != null; node = node.parent) {
			if (node.scroll(mx, my, scrollY)) {
				break;
			}
		}
		return true;
	}

	@Override
	protected void pointerMoved(double x, double y) {
		mouseX = toUiX(x);
		mouseY = localY(y);
	}

	@Override
	protected boolean keyDown(KeyInput event) {
		int font = PixelFace.begin(fontMode(minecraftFont()));
		try {
			return pressed(event);
		} finally {
			PixelFace.end(font);
		}
	}

	/** A key was let go (nothing by default). */
	@Override
	protected boolean keyUp(KeyInput event) {
		return false;
	}

	private boolean pressed(KeyInput event) {
		if (!acceptsInput()) {
			return true;
		}
		if (focused != null && focused.capturesKeys()) {
			focused.keyDown(event);
			return true;
		}
		if (event.isEscape()) {
			if (focused == null || !focused.enabled() || !focused.handlesEscape() || !focused.keyDown(event)) {
				escape();
			}
			return true;
		}
		if (event.key() == Keys.TAB) {
			focusVisible = true;
			setFocus(FocusNav.next(collectFocusable(), focused, !event.hasShiftDown()), true);
			return true;
		}
		if (focused != null && focused.enabled() && focused.keyDown(event)) {
			return true;
		}
		int dx = event.isLeft() ? -1 : event.isRight() ? 1 : 0;
		int dy = event.isUp() ? -1 : event.isDown() ? 1 : 0;
		if (dx != 0 || dy != 0) {
			ArrayList<Node> order = collectFocusable();
			Node next = focused == null ? FocusNav.next(order, null, dx + dy > 0) : FocusNav.spatial(order, focused, dx, dy);
			if (next != null) {
				setFocus(next, true);
			} else if (focused != null) {
				// At the edge: keep focus, but show where it is.
				setFocus(focused, true);
			}
			return true;
		}
		return false;
	}

	/** Escape: closes the top dialog (cancelling it), otherwise {@link #onEscape()}. */
	private void escape() {
		if (!modals.isEmpty()) {
			Node top = modals.getLast();
			if (top instanceof Dialog dialog) {
				dialog.cancel();
			} else if (!top.modalEscape()) {
				closeModal(top);
			}
			return;
		}
		onEscape();
	}

	/** Escape with nothing else to close: closes the screen. */
	protected void onEscape() {
		if (hostClosesOnEscape()) {
			closeRequested();
		}
	}

	/** A character the game allows in text was typed. */
	@Override
	protected boolean typed(int codepoint) {
		int font = PixelFace.begin(fontMode(minecraftFont()));
		try {
			if (acceptsInput() && focused != null && focused.acceptsText() && focused.enabled()) {
				return focused.charTyped(codepoint);
			}
			return acceptsInput() && focused == null && modals.isEmpty() && typedUnfocused(codepoint);
		} finally {
			PixelFace.end(font);
		}
	}

	/**
	 * A character typed while nothing has focus and no dialog is open: a screen with a search may start it ("type to
	 * search"). Nothing by default.
	 */
	protected boolean typedUnfocused(int codepoint) {
		return false;
	}
}
