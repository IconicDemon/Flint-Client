package com.flintclient.client.control.rshift;

import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.ui.kit.Node;
import org.jspecify.annotations.Nullable;

/**
 * The in-game Library, a window of its own (as Discover and Cosmetics are), opened from the Right Shift menu's Library tile
 * and the main menu's Utilities: mods, resource packs and shaders for this game's profile, from Modrinth or CurseForge, through
 * the Flint app ({@link LibraryPage}). A mod added or taken out works after a restart: the page offers Restart now (once a
 * session in a pop-up, then in its header). Offered where {@link MenuHost#libraryOffered} says (every line with Restart now).
 */
public final class FlintLibraryScreen extends WindowScreen {
	private final LibraryPage page;

	public FlintLibraryScreen(@Nullable Object parent) {
		super("Library", parent, 1320, 820);
		this.page = new LibraryPage(this, MenuHost::show);
	}

	@Override
	protected Node content() {
		return page;
	}

	@Override
	protected void step() {
		page.step();
	}

	@Override
	protected void initialFocus(boolean keyboard) {
		// Typing searches at once.
		focus(page.searchField());
	}
}
