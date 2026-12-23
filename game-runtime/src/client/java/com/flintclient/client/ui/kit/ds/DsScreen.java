package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.UiScale;

/**
 * The base of every redesigned Flint screen: a {@link KitScreen} (focus, keyboard, tooltips, modals, narration) with the 1.0.9
 * backdrop (the menu artwork on the title screen; in a world the theme's flat dim over the game, no extra blur pass), direction
 * A's open motion (everything fades in; the {@link DsTopBar} drops 8 px over {@link DsMotion#OPEN_BAR}; the content rises 8 px
 * over {@link DsMotion#OPEN_CONTENT}, and a page can stagger its first rows with {@link #contentIn(int)}), the close motion
 * (everything fades out together over {@link DsMotion#CLOSE}, ease-in, then the screen closes), a toast host over the page,
 * and helpers for popovers, sheets and dialogs. Esc closes the top popover, sheet or dialog, then the screen.
 */
public abstract class DsScreen extends KitScreen {
	private final DsMotion.Tween appear = new DsMotion.Tween(0);
	private final DsToasts toasts = new DsToasts();
	private boolean closing;
	private boolean toastsAdded;
	private final int minW;
	private final int minH;
	/** How far (ms) an opening is already along on its first frame: the kit's ease-out is then about a third in (DsMotion.OPEN_FROM). */
	static final int OPEN_LEAD = 10;
	/** When the screen last opened (its open motion's clock). */
	private long openedNanos = com.flintclient.client.platform.Clock.nanos();

	/** {@code minWidth × minHeight}: the smallest layout in units; below it the scale steps down so the page still fits. */
	protected DsScreen(String title, int minWidth, int minHeight) {
		super(title, minWidth, minHeight);
		this.minW = minWidth;
		this.minH = minHeight;
		appear.to(1, DsMotion.OPEN_CONTENT);
	}

	/** The open progress, eased (0 → 1), for a page's own entrance (stagger its sections with {@link DsMotion#stagger}). */
	protected float enter() {
		return appear.value();
	}

	/** Milliseconds since the screen opened. */
	private float openMillis() {
		return Math.min(10_000.0F, (com.flintclient.client.platform.Clock.nanos() - openedNanos) / 1.0E6F);
	}

	/**
	 * The open progress (eased, 0 → 1) of content step {@code step} (A: header 0, then rows 1-5, {@link DsMotion#STAGGER_MS}
	 * apart; later steps move with step 5). The page as a whole already rises with step 0, so pass rows' extra
	 * {@code DsMotion.rise(contentIn(i)) - DsMotion.rise(contentIn(0))} only if you stagger them. Allocation-free.
	 */
	public float contentIn(int step) {
		float t = (openMillis() - DsMotion.stagger(step)) / (DsMotion.reduced() ? DsMotion.FAST : DsMotion.OPEN_CONTENT);
		return DsMotion.easeOut(DsMotion.clamp01(t));
	}

	/** The open progress (eased, 0 → 1) of the top bar ({@link DsTopBar} applies it itself). */
	public float barIn() {
		return DsMotion.easeOut(DsMotion.clamp01(openMillis() / DsMotion.OPEN_BAR));
	}

	/** The screen's toast host (over the page). */
	public DsToasts toasts() {
		if (!toastsAdded) {
			toastsAdded = true;
			root().add(toasts);
		}
		return toasts;
	}

	public void openDialog(DsDialog dialog) {
		dialog.show(this);
	}

	public void openSheet(DsSheet sheet) {
		sheet.open(this);
	}

	/** Opens {@code menu} in a popover under {@code anchor}, {@code width} units wide. */
	public DsPopover popover(Node anchor, Node menu, float width) {
		DsPopover popover = new DsPopover(anchor, menu, width);
		popover.open(this);
		return popover;
	}

	/**
	 * Flint's own screens size by the WINDOW HEIGHT, never Minecraft's GUI scale ({@link UiScale#flint}): {@code windowH / 540}
	 * on the nearest half step, times the Interface size setting (Smaller 0.85, Larger 1.15), at least 1.5 (small windows stay
	 * legible; 1 only at Smaller), and lowered (never under 1) only where the minimum layout wouldn't fit. 720p 1.5, 1080p 2 (the mockups 1:1), 1440p 2.5, 2160p 4, at any GUI scale, so a page takes
	 * the same share of every screen and is always about 480 to 600 units tall. Vanilla screens keep Minecraft's GUI scale.
	 */
	@Override
	protected float computeUnitScale(int windowW, int windowH) {
		if (wholeScaleOwn) {
			// A page that still chooses a whole scale of its own (and may apply a style at it) keeps it: move it to this method.
			return computeUiScale(windowW, windowH);
		}
		return UiScale.flint(Kit.prefs().uiScaleDelta(), windowW, windowH, minW, minH, com.flintclient.client.platform.Frame.backingScale());
	}

	/**
	 * {@link UiScale#flint} rounded to a whole number, for a subclass that still overrides this to choose a whole scale (it is
	 * then used as it is). New pages override {@link #computeUnitScale} (calling super) instead.
	 */
	@Override
	protected int computeUiScale(int windowW, int windowH) {
		return Math.max(1, Math.round(UiScale.flint(Kit.prefs().uiScaleDelta(), windowW, windowH, minW, minH, com.flintclient.client.platform.Frame.backingScale())));
	}

	/** Whether a subclass overrides {@link #computeUiScale} (its own whole scale). */
	private final boolean wholeScaleOwn = overridesWholeScale(getClass());

	private static boolean overridesWholeScale(Class<?> type) {
		for (Class<?> c = type; c != null && c != DsScreen.class; c = c.getSuperclass()) {
			try {
				c.getDeclaredMethod("computeUiScale", int.class, int.class);
				return true;
			} catch (NoSuchMethodException e) {
				// not here: its superclass
			}
		}
		return false;
	}

	// ---------- room: how a page re-flows when the window is short, narrow or very wide ----------

	/**
	 * Under this many units tall the page is short (any window under about 705 px tall at 1.5: 854 x 480 is 320 units, 1366 x 768
	 * is 512; 1080p at Larger is 432): drop or shrink the hero,
	 * tighten headers, and put everything that can grow in a {@code ScrollView} so nothing is cut off or out of reach.
	 */
	public static final float SHORT_HEIGHT = 470;
	/**
	 * Under this many units wide the page is narrow (a half-screen window: 960 x 1080 is 640 units; 4:3 and 5:4 screens): one
	 * column fewer, side panels move under the content, rows wrap rather than truncate.
	 */
	public static final float NARROW_WIDTH = 720;
	/** Over this many units wide the page is very wide (a short, wide window: 1920 x 600 is 1920 units): keep content to {@link #maxContentWidth}. */
	public static final float WIDE_WIDTH = 1280;

	/** Whether the screen is under {@link #SHORT_HEIGHT} units tall now. */
	public boolean shortHeight() {
		return uiHeight() < SHORT_HEIGHT;
	}

	/** Whether the screen is under {@link #NARROW_WIDTH} units wide now. */
	public boolean narrow() {
		return uiWidth() < NARROW_WIDTH;
	}

	/** Whether the screen is over {@link #WIDE_WIDTH} units wide now. */
	public boolean wide() {
		return uiWidth() > WIDE_WIDTH;
	}

	/** The widest a page's content should be ({@link #WIDE_WIDTH} less the margins); centre it in what is left. */
	public float maxContentWidth() {
		return Math.min(uiWidth(), WIDE_WIDTH) - 2 * Ds.PAGE_MARGIN;
	}

	/**
	 * How many columns of at least {@code minWidth} units, {@code gap} apart, fit {@code width}: from 1 to {@code max}. A grid
	 * takes its column count from this on every layout, so it re-flows as the window changes. Pure.
	 */
	public static int columns(float width, float minWidth, float gap, int max) {
		return UiScale.columns(width, minWidth, gap, max);
	}

	private @org.jspecify.annotations.Nullable TooltipLook tooltip;
	private int tooltipVersion = -1;

	/** Tooltips in the theme (direction A: the raised surface, a hairline, 8 px corners); remade only when the theme changes. */
	@Override
	protected TooltipLook tooltipLook() {
		TooltipLook look = tooltip;
		if (look == null || tooltipVersion != DsTheme.version()) {
			tooltipVersion = DsTheme.version();
			look = new TooltipLook(DsTheme.TOOLTIP, DsTheme.light() ? 0 : DsTheme.LINE_STRONG, Ds.rControl(), DsTheme.tooltipText(),
				DsTheme.light() ? DsTheme.alpha(DsTheme.tooltipText(), 0.72F) : DsTheme.TEXT_2);
			tooltip = look;
		}
		return look;
	}

	/** Silent: Flint's controls never play Minecraft's click (sound map: only the cues in {@link DsSound}). */
	@Override
	protected void playClick() {
	}

	@Override
	protected void closeRequested() {
		if (closing) {
			return;
		}
		if (DsMotion.reduced()) {
			finishClose();
			return;
		}
		closing = true;
		// The close shows on its press frame (review 12-22): the panels drop to 60 % at once, then are gone within 90 ms
		// (ease-out cubic, as a page change), never a frame or two at full first.
		appear.cubic().snap(Math.min(appear.value(), DsMotion.CLOSE_FROM));
		appear.to(0, DsMotion.CLOSE_FAST);
	}

	/** Closes now, with no exit motion (the screen is replaced by another). */
	protected void finishClose() {
		closing = false;
		super.closeRequested();
	}

	@Override
	protected void shown() {
		super.shown();
		if (!closing) {
			openedNanos = com.flintclient.client.platform.Clock.nanos();
			if (takeHandoff()) {
				// A tab switch from another Flint menu: the backdrop and bar are there at once; only the content comes in
				// (KitScreen.switchIn), as a page change inside one menu does.
				openedNanos -= 10_000_000_000L;
				appear.entryCurve().snap(1);
				return;
			}
			// The opening shows on its first frame (review 12-22): about a third in, its rise and the bar's drop that far along.
			openedNanos -= OPEN_LEAD * 1_000_000L;
			appear.entryCurve().snap(0);
			appear.to(1, DsMotion.OPEN_CONTENT).lead(OPEN_LEAD);
		}
	}

	/**
	 * The dim (and blur) behind follow this frame's opening or closing, not the frame before's: the backdrop is drawn before
	 * {@link #paint}, so it read the opacity the last frame left (review 12-22, round 3: an opening's first frame drew no dim at
	 * all, a close's first frame the full dim under panels already at 60 %).
	 */
	@Override
	protected void paintBackground(Frame frame) {
		setOpacity(appear.value());
		super.paintBackground(frame);
	}

	@Override
	protected void paint(Frame frame) {
		float t = appear.value();
		if (closing && appear.done()) {
			// paintBackground began this frame's Flint drawing: end it here too (as WindowScreen does), or the shape atlas keeps
			// batching new shapes with no upload until another Flint frame ends, and in a world with no HUD mods none does (a
			// Friends card then drew without its panel, edge or shadow).
			com.flintclient.client.ui.FlintFrame.end();
			finishClose();
			return;
		}
		setOpacity(t);
		// A: the content rises 8 px as it fades in (the top bar undoes this and drops instead); nothing moves when closing.
		setContentShift(closing ? 0 : DsMotion.rise(contentIn(0)));
		if (toastsAdded && (toasts.width() != uiWidth() || toasts.height() != uiHeight())) {
			toasts.setBounds(0, 0, uiWidth(), uiHeight());
		}
		// Theme › Appearance › Glass over the game: this frame's surfaces see-through (DsGlass); solid again after it.
		if (hostInWorld() && DsGlass.wanted()) {
			DsTheme.glassOn(glassOverBlur());
		}
		try {
			super.paint(frame);
		} finally {
			DsTheme.glassOff();
		}
	}

	/**
	 * Whether this screen's glass is over the blurred game (the menu's blur is on): clearer glass and a lighter dim; otherwise
	 * denser glass over the sharp game. A screen that never blurs (the HUD page) says false.
	 */
	protected boolean glassOverBlur() {
		return DsGlass.blurred();
	}

	@Override
	protected void paintBackdrop(Canvas c) {
		if (!hostInWorld()) {
			super.paintBackdrop(c);
			return;
		}
		// To the window's last pixel whatever the scale (GUI units times a half-step GUI scale can fall a pixel short). After a
		// hand-over from another Flint screen the dim goes on from that screen's (KitScreen.backdropDim): no lighter frame.
		c.fill(0, 0, Math.max(c.px(hostGuiWidth()), hostWindowWidth()) + c.scale(),
			Math.max(c.px(hostGuiHeight()), hostWindowHeight()) + c.scale(), backdropDim(DsTheme.DIM, opacity()));
	}

	@Override
	protected boolean minecraftFont() {
		return false;
	}
}
