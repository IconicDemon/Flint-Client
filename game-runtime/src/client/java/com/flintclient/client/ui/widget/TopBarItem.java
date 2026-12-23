package com.flintclient.client.ui.widget;

import com.flintclient.client.render.Canvas;

/**
 * An item of the title screen's top bar, which the layout sizes by its own width (in units) at the canvas' scale; a window too
 * narrow for the whole bar shows its compact form.
 */
public interface TopBarItem {
	int preferredWidth(Canvas c, int square);

	/** Its width in its compact form (a narrow window's); by default the same. */
	default int compactWidth(Canvas c, int square) {
		return preferredWidth(c, square);
	}

	/** Shows its compact form ({@code on}) or its full one. */
	default void compact(boolean on) {
	}
}
