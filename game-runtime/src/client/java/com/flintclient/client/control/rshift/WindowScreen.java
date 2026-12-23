package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.d;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.FlintFrame;
import com.flintclient.client.ui.Motion;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import org.jspecify.annotations.Nullable;

/**
 * A window of Flint's own over the main menu or the game, as Daily Rewards is ({@link DailyRewardsScreen}): the Right Shift
 * menu's look and Minecraft's font, a back button at the window's top left (outside it), the content in one block sized to
 * the screen. It fades and rises in over 180 ms and out over 120 ms; Escape or the back button go back to where it was
 * opened from. A fault while building, drawing or handling input closes it and is logged once. Same window on every
 * Minecraft line. Subclasses give the content ({@link #content}) and may tick ({@link #step}).
 */
abstract class WindowScreen extends KitScreen {
	private static final long CLOSE_TIMEOUT_MILLIS = 600;
	private static final float RISE = 12;
	private static final float DROP = 6;

	private final @Nullable Object parent;
	private final MenuMotion motion = new MenuMotion();
	private final float maxW;
	private final float maxH;
	private @Nullable Window window;
	private boolean started;
	private boolean framed;
	private boolean closing;
	private boolean closed;
	private boolean failed;
	private long closingSince;

	/** {@code maxW × maxH}: the block's largest size in design pixels. */
	WindowScreen(String title, @Nullable Object parent, float maxW, float maxH) {
		super(title, 320, 200);
		this.parent = parent;
		this.maxW = maxW;
		this.maxH = maxH;
	}

	/** The window's content, placed in its block. */
	protected abstract Node content();

	/** Once per game tick while shown. */
	protected void step() {
	}

	/**
	 * Whether the content draws its own window (the Cosmetics wardrobe's layout: its own title row, tabs and close
	 * button): no block, no back button, the content gets the whole screen.
	 */
	protected boolean bare() {
		return false;
	}

	/** Goes back to where the window was opened from (as Escape or the back button). */
	final void closeWindow() {
		closeRequested();
	}

	/** The screen this window goes back to. */
	protected final @Nullable Object parent() {
		return parent;
	}

	@Override
	protected void build(Node root) {
		try {
			window = root.add(new Window(content(), this::closeRequested, maxW, maxH, bare()));
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}

	@Override
	protected void layoutContent(float width, float height) {
		if (window != null) {
			window.setBounds(0, 0, width, height);
		}
	}

	@Override
	protected int computeUiScale(int windowW, int windowH) {
		return MenuStyle.apply(windowW, windowH);
	}

	@Override
	protected float tooltipScale() {
		return MenuStyle.tooltipScale();
	}

	@Override
	protected TooltipLook tooltipLook() {
		return MenuStyle.tooltipLook();
	}

	@Override
	protected int minecraftFontScale() {
		return MenuStyle.pixelScale();
	}

	@Override
	protected void shown() {
		super.shown();
		if (started) {
			return;
		}
		started = true;
		try {
			if (takeHandoff()) {
				// A tab switch from another Flint menu: the window is there at once, only its content comes in (KitScreen.switchIn).
				motion.settle();
				return;
			}
			motion.open();
			com.flintclient.client.control.sound.MenuSounds.play(com.flintclient.client.control.sound.MenuSounds.openCue(MenuParent.menu(parent)));
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}

	/** Gone: the menu blur's full strength back (its fade set a share of it, paintBackdrop). */
	@Override
	protected void hidden() {
		super.hidden();
		com.flintclient.client.platform.Frame.blurShare(1.0F);
	}

	@Override
	protected void update() {
		if (failed || closing && Clock.millis() - closingSince > CLOSE_TIMEOUT_MILLIS) {
			finishClose();
			return;
		}
		try {
			step();
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}

	@Override
	protected void closeRequested() {
		if (closing) {
			return;
		}
		closing = true;
		closingSince = Clock.millis();
		motion.close();
		try {
			com.flintclient.client.control.sound.MenuSounds.play(com.flintclient.client.control.sound.MenuSounds.closeCue(MenuParent.menu(parent)));
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}

	private void finishClose() {
		closing = false;
		closed = false;
		if (hostIsShown()) {
			hostShow(parent);
		}
	}

	/** A fault: logged once, and the window closes (the rest of Flint carries on). */
	protected final void broken(Throwable error) {
		if (!failed) {
			failed = true;
			com.flintclient.client.FlintLog.LOGGER.warn("Flint: the {} window failed and closed", getClass().getSimpleName(), error);
		}
	}

	@Override
	protected boolean acceptsInput() {
		return !failed && motion.opening();
	}

	@Override
	protected void onEscape() {
		closeRequested();
	}

	/**
	 * Fading out, a key closes the window now and goes on to what is underneath (MenuClose), instead of being swallowed by a
	 * window that is already leaving; it never turns the close round.
	 */
	@Override
	protected boolean keyDown(com.flintclient.client.platform.KeyInput event) {
		if (closing && !failed && MenuClose.press(MenuHost.isOpenKeyRelease(event), false) == MenuClose.Press.LEAVE_NOW) {
			finishClose();
			return hostIsShown();
		}
		return super.keyDown(event);
	}

	@Override
	protected void paintBackground(com.flintclient.client.platform.Frame frame) {
		try {
			super.paintBackground(frame);
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}

	/** What is behind the window (blurred when that's on), dimmed with the fade. */
	@Override
	protected void paintBackdrop(Canvas c) {
		try {
			boolean first = !framed;
			framed = true;
			MenuStyle.applyTheme(ControlState.settings().menuTheme());
			if (motion.advance(first ? 0 : Motion.frameSeconds())) {
				closed = true;
			}
			float shown = motion.shown();
			setOpacity(shown);
			setContentShift(motion.offset(MenuStyle.r(RISE), MenuStyle.r(DROP)));
			setContentZoom(motion.zoom(1F, 0.985F));
			if (!hostInWorld()) {
				hostPaintMenuBackdrop(c);
				c.frame().nextLayer();
			}
			if (ControlState.settings().transitionBlur() && MenuHost.menuBlurOn()) {
				// The blur eases with the window's fade, as the dim does (full again once it is gone: hidden).
				com.flintclient.client.platform.Frame.blurShare(shown);
				c.frame().blurBehind();
			}
			// After a hand-over the dim goes on from the screen left's (KitScreen.backdropDim): no lighter frame between them.
			c.fill(0, 0, c.px(hostGuiWidth()), c.px(hostGuiHeight()), backdropDim(MenuStyle.scrim(hostInWorld()), shown));
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}

	@Override
	protected void paint(com.flintclient.client.platform.Frame frame) {
		if (closed || failed) {
			FlintFrame.end();
			finishClose();
			return;
		}
		try {
			super.paint(frame);
		} catch (RuntimeException | LinkageError e) {
			FlintFrame.end();
			broken(e);
		}
	}

	/** Shows {@code url} after Minecraft's link confirmation, which comes back to this window. */
	protected final void openLink(String url) {
		try {
			MenuHost.openLink(this, url);
		} catch (RuntimeException | LinkageError e) {
			com.flintclient.client.FlintLog.LOGGER.warn("Flint: couldn't open {}", url, e);
		}
	}

	/** The window: a back button at its top left, outside it, and the content's block, kept in proportion. */
	private static final class Window extends Node {
		private static final float BACK = 44;
		private static final float GAP = 14;
		private static final float EDGE = 24;

		private final Parts.Square back;
		private final Node page;
		private final float maxW;
		private final float maxH;
		private final boolean bare;
		private float winX;
		private float winY;
		private float winW;
		private float winH;

		Window(Node page, Runnable onClose, float maxW, float maxH, boolean bare) {
			this.maxW = maxW;
			this.maxH = maxH;
			this.bare = bare;
			back = add(new Parts.Square(Glyph.CHEVRON_LEFT, "Back", onClose));
			back.setVisible(!bare);
			this.page = add(page);
		}

		@Override
		protected void layout() {
			if (bare) {
				winX = x;
				winY = y;
				winW = w;
				winH = h;
				page.setBounds(x, y, w, h);
				return;
			}
			float side = d(BACK) + d(GAP);
			winW = Math.min(w - 2 * d(EDGE) - 2 * side, d(maxW));
			winX = x + (w - winW) / 2;
			winH = Math.max(Math.min(d(460), h - 2 * d(EDGE)), Math.min(d(maxH), h - 2 * d(EDGE)));
			winY = y + (h - winH) / 2;
			back.setBounds(winX - side, winY, d(BACK), d(BACK));
			page.setBounds(winX, winY, winW, winH);
		}

		@Override
		protected void paint(Canvas c) {
			if (bare) {
				return;
			}
			MenuStyle.block(c, winX, winY, winW, winH, MenuStyle.radius(), 0, 0);
		}
	}
}
