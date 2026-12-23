package com.flintclient.client.control.rshift;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.sound.MenuSounds;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.DsScreen;
import org.jspecify.annotations.Nullable;

/**
 * Daily Rewards, a window of its own (not part of the Right Shift menu): opened from the main menu's Daily Rewards card (and
 * on Minecraft 1.8.9 from its title screen), a dialog card ({@link RewardsPage}) over Flint's artwork or the game, blurred
 * where the menu blur is on and dimmed by the kit. It opens and closes with the kit's motion ({@link DsScreen}); Escape or
 * its close button go back to where it was opened from, with the open and close cues the sound code picks for that place.
 * Same window on every Minecraft line (shared code). A fault while building, drawing or handling input closes it (the
 * engine screen's safety net) and is logged once.
 */
public final class DailyRewardsScreen extends DsScreen {
	/** The smallest layout in units (854 × 480 at GUI 2 still fits; below that the scale steps down). */
	private static final int MIN_W = 420;
	private static final int MIN_H = 240;

	private final @Nullable Object parent;
	private boolean started;
	private boolean leaving;

	public DailyRewardsScreen(@Nullable Object parent) {
		super("Daily Rewards", MIN_W, MIN_H);
		this.parent = parent;
	}

	/**
	 * QA tours: opens Daily Rewards over whatever is shown (Close goes back to it). With {@code DailyRewards.qaDemo} first, it
	 * shows a made-up state instead of the account's.
	 */
	public static String qaOpen() {
		MenuHost.show(new DailyRewardsScreen(com.flintclient.client.platform.HostScreen.current()));
		return "daily rewards open";
	}

	@Override
	protected void build(Node root) {
		root.add(new RewardsPage(this::closeRequested));
	}

	@Override
	protected void layoutContent(float width, float height) {
		Node root = root();
		for (int i = 0; i < root.childCount(); i++) {
			if (root.child(i) instanceof RewardsPage page) {
				page.setBounds(0, 0, width, height);
			}
		}
	}

	/** Opened with the mouse or the keyboard, nothing is focused until the player moves focus (as before). */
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
		MenuSounds.play(MenuSounds.openCue(MenuParent.menu(parent)));
	}

	@Override
	protected void closeRequested() {
		if (!leaving) {
			leaving = true;
			MenuSounds.play(MenuSounds.closeCue(MenuParent.menu(parent)));
		}
		super.closeRequested();
	}

	/** Back to where it was opened from (the title screen, the pause menu, the game). */
	@Override
	protected void finishClose() {
		if (hostIsShown()) {
			hostShow(parent);
		}
	}

	/** In a world: the one menu blur (when it is on), then the kit's dim; on the title screen, the menu artwork. */
	@Override
	protected void paintBackdrop(Canvas c) {
		if (hostInWorld() && ControlState.settings().transitionBlur() && MenuHost.menuBlurOn()) {
			c.frame().blurBehind();
		}
		super.paintBackdrop(c);
	}
}
