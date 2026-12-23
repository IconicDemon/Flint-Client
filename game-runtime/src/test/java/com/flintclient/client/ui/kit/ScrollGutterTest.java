package com.flintclient.client.ui.kit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * One scroll bar rule everywhere (owner-eye #11): a 6 px bar centred in its own 8 px strip inside the view, the content
 * ending 16 px before that strip. A screen's own flat bar can ask for more room, never less, so no bar jams against a card.
 * Units are half a design pixel.
 */
class ScrollGutterTest {
	private static final class Box extends Node {
		Box(float h) {
			this.h = h;
		}

		@Override
		public float prefWidth() {
			return 0;
		}

		@Override
		public float prefHeight(float width) {
			return h;
		}
	}

	@Test
	void theRuleIsSixEightAndSixteenPixels() {
		assertEquals(3, ScrollView.BAR, 1e-6F);
		assertEquals(4, ScrollView.BAR_SLOT, 1e-6F);
		assertEquals(8, ScrollView.BAR_GAP, 1e-6F);
		assertEquals(ScrollView.BAR_GAP + ScrollView.BAR_SLOT, ScrollView.GUTTER, 1e-6F);
	}

	@Test
	void theBarSitsInItsStripInsideTheViewWithClearSpaceBeforeIt() {
		Column column = new Column(0);
		Box row = column.add(new Box(300));
		ScrollView view = new ScrollView(column);
		view.setBounds(40, 0, 200, 50);
		float barLeft = view.barLeft();
		assertEquals(40 + 200 - 3.5F, barLeft, 1e-4F, "centred in the 8 px strip at the right edge");
		assertTrue(barLeft + ScrollView.BAR <= 40 + 200, "inside the view (and so inside its panel)");
		float contentRight = row.x() + row.width();
		assertEquals(view.contentRight(), contentRight, 1e-4F);
		assertTrue(barLeft - contentRight >= ScrollView.BAR_GAP, "16 px clear between the content and the bar");
		assertSame(view, view.hit(40 + 200 - 1, 20), "a press on the bar reaches it");
	}

	@Test
	void aScreensFlatBarKeepsAtLeastTheSameGutter() {
		Column column = new Column(0);
		Box row = column.add(new Box(300));
		// A page that asked for a 3-unit gutter (the bar used to sit 2–3 px from its tiles).
		ScrollView thin = new ScrollView(column).flatBar(0xFF808080, 3, 20);
		thin.setBounds(0, 0, 200, 50);
		assertEquals(200 - ScrollView.GUTTER, row.width(), 1e-4F, "the gutter is the rule's, not the page's thinner one");
		assertTrue(thin.barLeft() - (row.x() + row.width()) >= ScrollView.BAR_GAP);

		Column wideColumn = new Column(0);
		Box wideRow = wideColumn.add(new Box(300));
		ScrollView wide = new ScrollView(wideColumn).flatBar(0xFF808080, 20, 20);
		wide.setBounds(0, 0, 200, 50);
		assertEquals(180, wideRow.width(), 1e-4F, "a page may keep more room than the rule");

		Column shortColumn = new Column(0);
		Box shortRow = shortColumn.add(new Box(20));
		ScrollView still = new ScrollView(shortColumn).flatBar(0xFF808080, 3, 20);
		still.setBounds(0, 0, 200, 50);
		assertEquals(200, shortRow.width(), 1e-4F, "nothing to scroll: a flat bar keeps no gutter");
	}

	@Test
	void aSteadyGutterKeepsTheContentWidthWhetherOrNotItScrolls() {
		// A page makes the view its 300-unit column plus the gutter: rows must sit on the column, short list or long.
		float view = 300 + ScrollView.GUTTER;
		for (float rows : new float[] {20, 900}) {
			Column column = new Column(0);
			Box row = column.add(new Box(rows));
			ScrollView scroll = new ScrollView(column).flatBar(0xFF808080, ScrollView.GUTTER, 12).steadyGutter(true);
			scroll.setBounds(10, 0, view, 200);
			assertEquals(300, row.width(), 1e-4F, rows + " units of rows: the content is the column");
			assertEquals(10, row.x(), 1e-4F);
		}
	}

	@Test
	void theKitsScrollAlwaysKeepsItsGutter() {
		Column shortColumn = new Column(0);
		Box shortRow = shortColumn.add(new Box(20));
		com.flintclient.client.ui.kit.ds.DsScroll scroll = new com.flintclient.client.ui.kit.ds.DsScroll(shortColumn);
		scroll.setBounds(0, 0, 200 + ScrollView.GUTTER, 50);
		assertEquals(200, shortRow.width(), 1e-4F, "a short list in a DsScroll is laid out as if it scrolled");
		assertTrue(!scroll.model().scrollable(), "and the bar doesn't show");
	}
}
