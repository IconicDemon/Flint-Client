package com.flintclient.client.control.rshift;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.editor.HudEditor;
import com.flintclient.client.control.model.ToggleKeyLogic;
import com.flintclient.client.platform.KeyInput;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.DsMotion;
import com.flintclient.client.ui.kit.ds.DsScreen;
import com.flintclient.client.ui.kit.ds.DsSound;
import org.jspecify.annotations.Nullable;

/**
 * The HUD editor (1.0.9, direction A): the live game with every HUD mod editable in place (drag to move, the wheel or the
 * corner handle to scale, Shift+click or a right-drag to select several; see {@link HudEditor}), and over it the kit's
 * controls ({@link HudPage}): the floating toolbar (Undo, Redo, Snap, Grid, Done), the HUD mods panel (on screen, with an eye
 * each, and Add), the selected mod's card (Settings, X, Y, Scale) and the shortcuts panel under "?".
 *
 * <p>It opens from the Flint menu's HUD editor tab or button ({@code FlintMenu.openHudEditor()}, which passes the menu as
 * {@code parent}) or straight over the game from the "Open HUD editor" key ({@code parent} null). Done, Escape (once the
 * shortcuts panel and the selection are closed) and the menu key (a fresh press, never while typing) save and return to
 * {@code parent}: the menu it came from, or the game. It doesn't pause the game; Flint's HUD is drawn by the editor while it is
 * open. If drawing the editor fails, it closes at the next tick (see {@link HudEditor}). Render thread.
 */
public final class HudPageScreen extends DsScreen implements MenuParent {
	/** The smallest layout (units): 1280 x 720 at GUI scale 2; below it the kit's scale steps down. */
	private static final int MIN_WIDTH = 640;
	private static final int MIN_HEIGHT = 360;

	private final @Nullable Object parent;
	private final HudEditor editor;
	private final ToggleKeyLogic toggleKey = new ToggleKeyLogic();
	private @Nullable HudPage page;
	private boolean opened;
	/**
	 * The closing fade (1 while open): the page and the dim fade out together over {@link DsMotion#CLOSE}, ease-in (the kit's
	 * menu close), then the step that leaves runs.
	 */
	private final DsMotion.Tween closing = new DsMotion.Tween(1);
	/** The step that leaves, run once the closing fade ends (null while not closing). */
	private @Nullable Runnable leaveAfterFade;
	/** The closing fade's guard: a key pressed during it goes on to the game, and it can't outlast {@link MenuClose#TIMEOUT_MILLIS}. */
	private final MenuClose fade = new MenuClose();

	public HudPageScreen(@Nullable Object parent) {
		super("HUD editor", MIN_WIDTH, MIN_HEIGHT);
		this.parent = parent;
		// The player found the menu: the "RShift · Flint menu" hint isn't shown again (not when it is only readied out of sight).
		if (!MenuRehearsal.constructing()) {
			com.flintclient.client.control.store.MenuHint.opened();
		}
		this.editor = new HudEditor(this, parent, ControlState.layout());
		editor.exitWith(this::fadeOut);
	}

	/**
	 * The Right Shift menu's own scale, General › Menu size included (fit review 12-22: the editor's bar was the same at Small
	 * and Large while every other tab followed it). The HUD itself keeps Minecraft's GUI scale; only the bar and panels change.
	 */
	@Override
	protected float computeUnitScale(int windowW, int windowH) {
		return MenuStyle.sizedScale(super.computeUnitScale(windowW, windowH), MenuStyle.menuZoom(), windowW, windowH);
	}

	/** The HUD editor is the game's own HUD: Flint's toasts keep showing over it, where they show in game. */
	@Override
	protected boolean toastsOverPage() {
		return true;
	}

	/**
	 * Leaving: the page fades out, then {@code leave} runs. Straight back to the game it plays the close cue; back to the menu it
	 * came from it plays nothing (the menu's own page change is the one sound).
	 */
	private void fadeOut(Runnable leave) {
		boolean already = leaveAfterFade != null;
		leaveAfterFade = leave;
		if (already) {
			// Asked again while fading (the game closing the screen, say): the same fade, one sound at most.
			return;
		}
		fade.begin(com.flintclient.client.platform.Clock.millis());
		closing.exitCurve().to(0, DsMotion.CLOSE);
		if (parent == null) {
			DsSound.close();
		}
	}

	/**
	 * Ends the closing fade now and leaves (when the page is still the screen shown: a screen that replaced it, a death screen
	 * or a chest the server opened, is never closed by a late leave).
	 */
	private void leaveNow() {
		Runnable leave = leaveAfterFade;
		leaveAfterFade = null;
		fade.end();
		if (leave != null && hostIsShown()) {
			leave.run();
		}
	}

	/** Where leaving goes (the game, when null). */
	@Override
	public @Nullable Object returnTo() {
		return parent;
	}

	/** Readied out of sight (MenuRehearsal): drawn as it looks once open, nothing played. */
	void rehearsed() {
		opened = true;
	}

	HudEditor editor() {
		return editor;
	}

	/** The selected mod's "Settings": saves, then opens the menu (its page for the mod); leaving it comes back here. */
	void openWindow() {
		editor.prepareToLeave();
		MenuHost.openWindow(this);
	}

	/** Another screen from the editor: saves first, and that screen comes back here. */
	void openScreen(Object screen) {
		editor.prepareToLeave();
		hostShow(screen);
	}

	/** Shown, first or again (back from the menu): the key that opened it closes it only once let go. */
	@Override
	protected void shown() {
		super.shown();
		toggleKey.opened(MenuHost.openKeyHeld());
		editor.shown();
		closing.snap(1);
		if (!opened) {
			opened = true;
			// Straight over the game (its own key): the open cue. From the menu, the menu's tab or button already sounded.
			if (parent == null) {
				DsSound.open();
			}
		}
		if (page != null) {
			page.shown();
		}
	}

	/** The open fade times the closing fade: one opacity for the page, its controls and the editor's marks. */
	@Override
	public void setOpacity(float opacity) {
		// (Null only while the kit's own constructor runs, before this screen's fields exist.)
		super.setOpacity(closing == null ? opacity : opacity * closing.value());
	}

	/** No zoom: the selection's marks stay exactly on the HUD drawn under them (the page fades only). */
	@Override
	public void setContentZoom(float scale) {
		super.setContentZoom(1);
	}

	/** No rise either (the kit's open motion moves the content 8 px): the marks never slide off the HUD under them. */
	@Override
	public void setContentShift(float units) {
		super.setContentShift(0);
	}

	@Override
	protected boolean acceptsInput() {
		return leaveAfterFade == null && super.acceptsInput();
	}

	@Override
	protected void build(Node root) {
		editor.build(root);
		page = root.add(new HudPage(this));
	}

	@Override
	protected void layoutContent(float width, float height) {
		editor.layout(width, height);
		if (page != null) {
			page.setBounds(0, 0, width, height);
		}
	}

	/** Nothing is focused at first, so the menu key closes again straight away. */
	@Override
	protected void initialFocus(boolean keyboard) {
	}

	/**
	 * The editing surface in GUI units: the light dim and the grid (fading with the page as it opens and closes), the HUD mods
	 * drawn live at full strength (Minecraft's own HUD is part of what is arranged here), the guides while dragging. No blur.
	 */
	/** The HUD page never blurs the game (its HUD is what is arranged): its glass is the denser kind, over the sharp game. */
	@Override
	protected boolean glassOverBlur() {
		return false;
	}

	@Override
	protected void paintBackdrop(Canvas c) {
		if (leaveAfterFade != null && closing.done()) {
			leaveNow();
			return;
		}
		// The open fade (the kit's) times the closing fade, read now: the backdrop is drawn before the page sets its opacity.
		editor.paint(c, hostGuiWidth(), hostGuiHeight(), enter() * closing.value());
	}

	@Override
	protected boolean keyDown(KeyInput event) {
		if (leaveAfterFade != null) {
			// Fading out: the menu key does nothing more; any other key leaves now and is the game's (Esc opens the pause menu,
			// E the inventory), as if the page had already gone.
			if (MenuClose.press(MenuHost.isOpenKeyRelease(event), false) == MenuClose.Press.LEAVE_NOW) {
				leaveNow();
				return hostIsShown();
			}
			return true;
		}
		if (toggleKey.keyPressed(MenuHost.isOpenKey(event), typing() || hasModal(), capturingKeys())) {
			editor.saveAndClose();
			return true;
		}
		if (acceptsInput() && editor.keyPressed(event)) {
			return true;
		}
		return super.keyDown(event);
	}

	/** "?" (on any keyboard layout: the character typed) shows or hides the shortcuts panel, unless a field is being typed in. */
	@Override
	protected boolean typed(int codepoint) {
		if (codepoint == '?' && acceptsInput() && !typing() && !hasModal() && page != null) {
			page.toggleShortcuts();
			return true;
		}
		return super.typed(codepoint);
	}

	@Override
	protected boolean keyUp(KeyInput event) {
		if (MenuHost.isOpenKeyRelease(event)) {
			toggleKey.keyReleased(true);
		}
		return super.keyUp(event);
	}

	@Override
	protected boolean pointerDown(double x, double y, int button) {
		// The open key bound to a mouse button other than the two the editor uses closes it too.
		if (button != Kit.LEFT_BUTTON && button != Kit.RIGHT_BUTTON
			&& toggleKey.keyPressed(MenuHost.isOpenButton(x, y, button), typing() || hasModal(), capturingKeys())) {
			editor.saveAndClose();
			return true;
		}
		return super.pointerDown(x, y, button);
	}

	@Override
	protected boolean pointerUp(double x, double y, int button) {
		if (MenuHost.isOpenButtonRelease(x, y, button)) {
			toggleKey.keyReleased(true);
		}
		boolean used = super.pointerUp(x, y, button);
		// After a click on a control (Undo, a row, a switch), the arrow keys go back to nudging the selected mod: the pointer
		// leaves no focus behind, except in a box being typed in. Keyboard focus (Tab) is left alone.
		Node f = focused();
		if (f != null && !focusVisible() && !f.acceptsText() && captured() == null) {
			focus(null);
		}
		return used;
	}

	/** Escape: the page's own layers (the shortcuts panel, the Add list), then the editor's (a drag, the selection), then leave. */
	@Override
	protected void onEscape() {
		if (page == null || !page.escape()) {
			editor.requestLeave();
		}
	}

	/** Any other way of closing goes the editor's way out (saved, back to {@code parent}). */
	@Override
	protected void closeRequested() {
		editor.requestLeave();
	}

	@Override
	protected void hidden() {
		super.hidden();
		editor.removed();
	}

	@Override
	protected void update() {
		super.update();
		editor.tick();
		// A fade that frames haven't finished (none are drawn under a resource reload) still ends: never an invisible page
		// holding the keys and the mouse.
		if (leaveAfterFade != null && fade.overdue(com.flintclient.client.platform.Clock.millis())) {
			leaveNow();
		}
	}
}
