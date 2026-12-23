package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ScrollView;

/**
 * A scroll container: the kit's scrolling (wheel, drag, keyboard focus kept in view) with a 6 px bar in the theme's line colour,
 * in its own 8 px strip with the content ending 16 px before it ({@link ScrollView#GUTTER}, the one bar rule), and the edges
 * fading out over 48 px so cut-off content reads as "more below".
 */
public class DsScroll extends ScrollView {
	private int barVersion = -1;

	public DsScroll(Node content) {
		super(content);
		restyle();
		fadeEdges(Ds.S24);
	}

	/** Fades the top and bottom edges (on by default). */
	public DsScroll fade(boolean on) {
		fadeEdges(on ? Ds.S24 : 0);
		return this;
	}

	private void restyle() {
		barVersion = DsTheme.version();
		// The gutter kept while it scrolls is the kit's one rule (16 px clear, then the bar's 8 px strip), so the bar never sits on
		// the content's right edge (a card's border, say).
		flatBar(DsTheme.LINE_FOCUS, ScrollView.GUTTER, 12);
		// The content is the view minus the gutter whether or not it scrolls (the bar still shows only on overflow), so a page
		// that makes the view its column plus GUTTER keeps short lists on the column, centred, never GUTTER past it.
		steadyGutter(true);
	}

	@Override
	protected void paintOver(com.flintclient.client.render.Canvas c) {
		if (barVersion != DsTheme.version()) {
			restyle();
		}
		super.paintOver(c);
	}
}
