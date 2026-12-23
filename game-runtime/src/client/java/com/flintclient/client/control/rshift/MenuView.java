package com.flintclient.client.control.rshift;

import com.flintclient.client.ui.kit.Node;

/**
 * A page of the 1.0.9 Right Shift menu ({@link FlintMenu}): it fills the area under the top bar (Home, the mod grid, a mod's
 * page, Settings). The menu sets its bounds; the view lays out its own children in {@link #layout()}. Render thread.
 */
abstract class MenuView extends Node {
	protected final FlintMenu menu;

	protected MenuView(FlintMenu menu) {
		this.menu = menu;
	}

	/** Each time it is shown: restart the entrance motion, refresh counts. */
	void shown() {
	}

	/** Esc / Back: true when the view handled it (closed an inner layer, went back a level). */
	boolean back() {
		return false;
	}

	/** Ctrl+F: focus the view's search; false when it has none. */
	boolean focusSearch() {
		return false;
	}

	/** A letter or digit typed with nothing focused: start the view's search with it (false: the view has none). */
	boolean typeToSearch(int codepoint) {
		return false;
	}

	/** The top-bar tab this view belongs to. */
	abstract FlintMenu.Tab tab();

	/** The one page-title style of every Right Shift page (Mods, a mod's page, Settings): about 24 px caps at 1080p (r2). */
	static final com.flintclient.client.render.FontFace PAGE_TITLE = com.flintclient.client.ui.kit.ds.DsType.DISPLAY;

	/** The page container's widest, in units: 1600 px at 1080p (audit D2). */
	static final float CONTAINER_MAX = 800;

	/** The page container's width: the view less a 32 px gutter each side, at most {@link #CONTAINER_MAX}; one frame on every tab. */
	float containerWidth() {
		return Math.max(0, Math.min(CONTAINER_MAX, w - 2 * com.flintclient.client.ui.kit.ds.Ds.PAGE_MARGIN));
	}

	/** The page container's left edge: centred in the view. */
	float containerLeft() {
		return x + (w - containerWidth()) / 2;
	}
}
