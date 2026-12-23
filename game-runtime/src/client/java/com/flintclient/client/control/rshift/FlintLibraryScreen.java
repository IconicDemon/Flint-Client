package com.flintclient.client.control.rshift;

import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.DsScreen;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsTopBar;
import com.flintclient.client.ui.screen.ScreenshotsScreen;
import org.jspecify.annotations.Nullable;

/**
 * The in-game Library (1.0.9, direction A), opened from the Right Shift menu's Library tile, the pause screen and the main
 * menu: mods, resource packs and shaders for this game's profile, from Modrinth or CurseForge, through the Flint app
 * ({@link LibraryPage}). It is the media screen ({@link ScreenshotsScreen}) opened on its Library page: under the kit's one top
 * bar ({@link DsTopBar}) the tabs are the Library and the Screenshots gallery, changed with the kit's page motion. A mod added
 * or taken out works after a restart: the page offers Restart now (once a session in a dialog, then in its restart strip).
 * Offered where {@link MenuHost#libraryOffered} says. Esc or the bar's close button return to where it was opened from.
 * Opening and closing play the menu's open and close cues.
 *
 * <p>The page is one flat, opaque surface (the theme's page colour) over the whole window, in a world and on the title
 * screen alike: no world, item frames, weather or menu art shows through the Library.
 */
public final class FlintLibraryScreen extends ScreenshotsScreen {
	public FlintLibraryScreen(@Nullable Object parent) {
		super(parent, true);
	}

	/** Opens the Library over the screen shown now (Esc returns to it). */
	public static void openLibrary() {
		MenuHost.show(new FlintLibraryScreen(com.flintclient.client.platform.HostScreen.current()));
	}

	/** The Library page for the media screen {@code host}. */
	public static Node page(DsScreen host) {
		return new LibraryPage(host, MenuHost::show);
	}

	/** Takes the page's answers from the Flint app (render thread, every frame). */
	public static void step(Node page) {
		if (page instanceof LibraryPage library) {
			library.step();
			LibraryToasts.shown();
		}
	}

	/** The page's search field (typing searches at once). */
	public static @Nullable Node searchField(Node page) {
		return page instanceof LibraryPage library ? library.searchField() : null;
	}

	/** An opaque page over the whole window (to its last pixel at any scale), fading in and out with the screen. */
	@Override
	protected void paintBackdrop(Canvas c) {
		float previous = c.opacity();
		c.setOpacity(previous * opacity());
		c.fill(0, 0, Math.max(c.px(hostGuiWidth()), hostWindowWidth()) + c.scale(),
			Math.max(c.px(hostGuiHeight()), hostWindowHeight()) + c.scale(), DsTheme.BG | 0xFF000000);
		c.setOpacity(previous);
	}
}
