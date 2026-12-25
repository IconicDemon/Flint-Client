package com.flintclient.client.control.rshift;

import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.ui.kit.Node;
import org.jspecify.annotations.Nullable;

/**
 * The Old UI Library (Settings › Appearance › Right Shift: Old UI): the 1.0.8 Library's look, a window of its own (as
 * Discover and Cosmetics are), opened from the Old Right Shift menu's Library tile: mods, resource packs and shaders for
 * this game's profile, from Modrinth or CurseForge, through the Flint app ({@link ClassicLibraryPage}). Only the look is
 * 1.0.8's: searches, installs, removals and pictures go through today's {@code LibraryLink}, and the 1.0.9 fixes hold
 * (installs on their own threads, Enter searches at once, a refused install keeps Install off, Minecraft's toasts wait
 * while it is open, advert sentences dropped, remote text fit for the UI face, the menu named by its real key, the
 * interface sounds). A mod added or taken out works after a restart: the page offers Restart now (once a session in a
 * pop-up, then in its header). The New UI Library is {@link FlintLibraryScreen}; this class never changes it.
 */
public final class ClassicLibraryScreen extends WindowScreen {
	private final ClassicLibraryPage page;

	/** The Old UI Library over {@code parent} (any screen object, as {@link FlintLibraryScreen} takes; Esc returns to it). */
	public ClassicLibraryScreen(@Nullable Object parent) {
		super("Library", parent, 1320, 820);
		this.page = new ClassicLibraryPage(this, MenuHost::show);
	}

	/** Shows the Old UI Library over {@code parent} (Esc returns to it). */
	public static void open(@Nullable Object parent) {
		MenuHost.show(new ClassicLibraryScreen(parent));
	}

	/** Shows the Old UI Library over the screen shown now (Esc returns to it). */
	public static void openLibrary() {
		open(com.flintclient.client.platform.HostScreen.current());
	}

	@Override
	protected Node content() {
		return page;
	}

	@Override
	protected void step() {
		page.step();
		// Minecraft's toasts wait while the Library is open (1.0.9; the page also marks this from its own frame).
		LibraryToasts.shown();
	}

	@Override
	protected void initialFocus(boolean keyboard) {
		// Typing searches at once.
		focus(page.searchField());
	}
}
