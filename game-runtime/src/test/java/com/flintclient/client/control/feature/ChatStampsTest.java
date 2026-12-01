package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ChatStampsTest {
	@Test
	void theTimeInEachBracketStyle() {
		assertEquals("[14:05]", ChatStamps.wrap("14:05", ChatStamps.SQUARE));
		assertEquals("(2:05 PM)", ChatStamps.wrap("2:05 PM", ChatStamps.ROUND));
		assertEquals("14:05:09", ChatStamps.wrap("14:05:09", ChatStamps.NONE));
		assertEquals("[14:05]", ChatStamps.wrap("14:05", 7), "an unknown choice is square");
	}

	@Test
	void aCopiedMessageLosesOnlyItsOwnStamp() {
		assertEquals("<Steve> hi", ChatStamps.strip("[14:05] <Steve> hi", ChatStamps.SQUARE));
		assertEquals("<Steve> hi", ChatStamps.strip("(2:05 PM) <Steve> hi", ChatStamps.ROUND));
		assertEquals("<Steve> hi", ChatStamps.strip("14:05:09 <Steve> hi", ChatStamps.NONE));
		assertEquals("[VIP] Steve: hi", ChatStamps.strip("[VIP] Steve: hi", ChatStamps.SQUARE), "a server's rank isn't a stamp");
		assertEquals("(party) hi", ChatStamps.strip("(party) hi", ChatStamps.ROUND));
	}

	@Test
	void theTextStartsAfterAStampOfAnyStyle() {
		assertEquals(8, ChatStamps.after("[14:05] from steve: hi"));
		assertEquals(10, ChatStamps.after("(2:05 pm) to steve: hi"));
		assertEquals(6, ChatStamps.after("14:05 from steve: hi"));
		assertEquals(0, ChatStamps.after("from steve: hi"));
		assertEquals(0, ChatStamps.after("[vip] steve: hi"));
	}

	@Test
	void theSessionMarkerLineCarriesTheTime() {
		assertEquals("----- Session started at 14:05 -----", ChatStamps.sessionLine("14:05"));
		assertEquals(0, ChatStamps.after(ChatStamps.sessionLine("14:05")), "the marker isn't read as a stamped message");
	}
}
