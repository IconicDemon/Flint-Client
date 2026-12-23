package com.flintclient.client.module.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.module.social.FriendsClient.Notice;
import com.flintclient.client.render.NoticeCard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class SocialNoticesTest {
	private static final String ALEX = "0123456789abcdef0123456789abcdef";

	@AfterEach
	void openGate() {
		SocialNotices.setGate(null);
	}

	@Test
	void messagesFollowTheirOwnSwitchAndTheRestFollowFriendRequests() {
		for (Notice.Kind kind : Notice.Kind.values()) {
			boolean message = kind == Notice.Kind.MESSAGE || kind == Notice.Kind.GROUP_MESSAGE;
			assertEquals(message, SocialNotices.wanted(kind, false, true), kind + " with only messages on");
			assertEquals(!message, SocialNotices.wanted(kind, true, false), kind + " with only friend requests on");
			assertTrue(SocialNotices.wanted(kind, true, true));
			assertFalse(SocialNotices.wanted(kind, false, false));
		}
		assertFalse(SocialNotices.anyOn(false, false), "nothing on: Flint isn't asked while playing");
		assertTrue(SocialNotices.anyOn(false, true));
		assertTrue(SocialNotices.anyOn(true, false));
	}

	@Test
	void theGateHoldsEveryNoticeBackAndAFailingGateDoesToo() {
		Notice request = Notice.of(Notice.Kind.REQUEST, "Alex", ALEX, 1);
		assertTrue(SocialNotices.shows(request, true, false));
		SocialNotices.setGate(notice -> false);
		assertFalse(SocialNotices.shows(request, true, true), "held back (a Streamer Mode)");
		SocialNotices.setGate(notice -> {
			throw new IllegalStateException("broken");
		});
		assertFalse(SocialNotices.shows(request, true, true), "a gate that fails never lets a notice through");
		SocialNotices.setGate(null);
		assertTrue(SocialNotices.shows(request, true, false));
		assertFalse(SocialNotices.shows(Notice.of(Notice.Kind.MESSAGE, "Alex", ALEX, 1), true, false), "messages off: no card");
	}

	@Test
	void aCardSaysWhoOverWhatHappenedAndMessagesAddUp() {
		Notice one = Notice.of(Notice.Kind.MESSAGE, "NotSpyKing", ALEX, 1);
		assertEquals("NotSpyKing", one.name());
		assertEquals("Sent you a message", one.subtitle());
		assertEquals("NotSpyKing sent you a message", one.text());
		Notice more = NoticeCard.merge(one, Notice.of(Notice.Kind.MESSAGE, "NotSpyKing", ALEX, 2));
		assertEquals(3, more.count());
		assertEquals("Sent you 3 messages", more.subtitle());
		assertEquals("Wants to be friends", Notice.of(Notice.Kind.REQUEST, "Alex", ALEX, 1).subtitle());
		assertEquals("Alex accepted your friend request", Notice.of(Notice.Kind.ACCEPTED, "Alex", ALEX, 1).text());
		assertEquals("Alex is online", Notice.of(Notice.Kind.ONLINE, "Alex", ALEX, 1).text());
		Notice online = Notice.of(Notice.Kind.ONLINE, "Alex", ALEX, 1);
		assertEquals(online, NoticeCard.merge(online, online), "only messages add up");
	}
}
