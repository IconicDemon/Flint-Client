package com.flintclient.client.control.rshift;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.FlintFrame;
import com.flintclient.client.ui.Motion;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import org.jspecify.annotations.Nullable;

/**
 * Daily Rewards, a window of its own (not part of the Right Shift menu), laid out as a daily streak page: opened from the main menu's Daily Rewards card (and
 * on Minecraft 1.8.9 from its title screen), over Flint's artwork or the game, dimmed and blurred like Flint's other menus,
 * nothing drifting or pulsing behind it. It fades and rises in over 180 ms and out over 120 ms; Escape or its close
 * button go back to where it was opened from. Same window on every Minecraft line (shared code, the Right Shift menu's look).
 * A fault while building, drawing or handling input closes it and is logged once.
 */
public final class DailyRewardsScreen extends KitScreen {
	private static final long CLOSE_TIMEOUT_MILLIS = 600;
	private static final float RISE = 12;
	private static final float DROP = 6;

	private final @Nullable Object parent;
	private final MenuMotion motion = new MenuMotion();
	private @Nullable RewardsWindow window;
	private boolean started;
	private boolean framed;
	private boolean closing;
	private boolean closed;
	private boolean failed;
	private long closingSince;

	public DailyRewardsScreen(@Nullable Object parent) {
		super("Daily Rewards", 320, 200);
		this.parent = parent;
	}

	@Override
	protected void build(Node root) {
		try {
			window = root.add(new RewardsWindow(this::closeRequested));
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
	protected void initialFocus(boolean keyboard) {
	}

	@Override
	protected void shown() {
		super.shown();
		if (started) {
			return;
		}
		started = true;
		try {
			motion.open();
			com.flintclient.client.control.sound.MenuSounds.play(com.flintclient.client.control.sound.MenuSounds.openCue(MenuParent.menu(parent)));
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}

	@Override
	protected void update() {
		if (failed || closing && Clock.millis() - closingSince > CLOSE_TIMEOUT_MILLIS) {
			finishClose();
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

	/** A fault: logged once, and the window closes (the Right Shift menu and the rest of Flint carry on). */
	private void broken(Throwable error) {
		if (!failed) {
			failed = true;
			com.flintclient.client.FlintLog.LOGGER.warn("Flint: the Daily Rewards window failed and closed", error);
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

	// ---------- drawing ----------

	@Override
	protected void paintBackground(Frame frame) {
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
			setContentZoom(motion.zoom(0.97F, 0.985F));
			if (!hostInWorld()) {
				hostPaintMenuBackdrop(c);
				c.frame().nextLayer();
			}
			if (ControlState.settings().transitionBlur() && MenuHost.menuBlurOn()) {
				c.frame().blurBehind();
			}
			float previous = c.opacity();
			c.setOpacity(previous * shown);
			c.fill(0, 0, c.px(hostGuiWidth()), c.px(hostGuiHeight()), MenuStyle.scrim(hostInWorld()));
			c.setOpacity(previous);
		} catch (RuntimeException | LinkageError e) {
			broken(e);
		}
	}


	@Override
	protected void paint(Frame frame) {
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

	/**
	 * The window: the page takes the whole screen and draws the Store's frame itself (its header row and content block,
	 * {@link RewardsPage}), so Daily Rewards looks like the in-game Store and Cosmetics.
	 */
	private static final class RewardsWindow extends Node {
		private final RewardsPage page;

		RewardsWindow(Runnable onClose) {
			page = add(new RewardsPage(onClose));
		}

		@Override
		protected void layout() {
			page.setBounds(x, y, w, h);
		}
	}
}
