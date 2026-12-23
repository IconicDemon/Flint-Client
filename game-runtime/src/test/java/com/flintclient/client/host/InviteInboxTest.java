package com.flintclient.client.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** World invites reaching the game: the app's answers read, its refusals told apart, and Friends only at login. */
class InviteInboxTest {
	private static final String ALEX = "ec561538f3fd461daff5086b22154bce";
	private static final String ALEX_DASHED = "ec561538-f3fd-461d-aff5-086b22154bce";
	private static final String STRANGER = "0f0e0d0c-0b0a-4908-8706-050403020100";

	private static InviteInbox.Answer read(String json) {
		return InviteInbox.read(JsonParser.parseString(json).getAsJsonObject());
	}

	@Test
	void an_answer_with_a_join_invites_and_a_closed_note_is_read_whole() {
		InviteInbox.Answer a = read("""
			{"ok":true,"seq":4,
			 "join":{"address":"murky-sadden.us.e4mc.link","world":"Skyblock","mc":"1.21.11","fromName":"Alex","id":"k3Jd9aQ2xP"},
			 "invites":[
			  {"kind":"invite","from":"%s","fromName":"Alex","messageId":42,"id":"k3Jd9aQ2xP","world":"Skyblock",
			   "address":"murky-sadden.us.e4mc.link","mc":"1.21.11","expires":1797771600,"friendsOnly":true},
			  {"kind":"closed","from":"%s","id":"zzzzzzzzzz"}]}""".formatted(ALEX, ALEX_DASHED));
		assertEquals(4, a.seq());
		assertNotNull(a.join());
		assertEquals("murky-sadden.us.e4mc.link", a.join().address());
		assertEquals("Skyblock (Alex)", a.join().serverName());
		assertEquals(1, a.invites().size());
		InviteInbox.Invite invite = a.invites().get(0);
		assertEquals(42, invite.messageId());
		assertEquals("1.21.11", invite.mc());
		assertTrue(invite.friendsOnly());
		assertEquals(ALEX + "/k3Jd9aQ2xP", invite.key());
		assertEquals(java.util.List.of(ALEX + "/zzzzzzzzzz"), a.closed(), "a closed note names the world by the same key, dashes or not");
		assertTrue(invite.open(1_797_771_599_000L));
		assertFalse(invite.open(1_797_771_600_000L), "open until its expiry (seconds)");
	}

	@Test
	void an_older_app_s_answer_and_malformed_items_are_read_without_failing() {
		InviteInbox.Answer old = read("{\"ok\":true,\"join\":null}");
		assertNull(old.join());
		assertEquals(-1, old.seq(), "no count: the next ask sends no since");
		assertTrue(old.invites().isEmpty());
		InviteInbox.Answer bad = read("""
			{"ok":true,"seq":2,"join":{"world":"no address"},"invites":[1,"x",{"kind":"invite","from":"%s"},
			 {"kind":"invite","id":"k3Jd9aQ2xP","address":"a.b"},{"kind":"party","from":"%s","id":"k3Jd9aQ2xP"}]}"""
			.formatted(ALEX, ALEX));
		assertNull(bad.join(), "a join without an address isn't one");
		assertTrue(bad.invites().isEmpty());
		assertTrue(bad.closed().isEmpty());
		assertEquals(2, bad.seq());
	}

	@Test
	void the_app_s_refusals_become_what_the_toast_says() {
		assertEquals(InviteInbox.Outcome.CLOSED, InviteInbox.outcome("closed"));
		assertEquals(InviteInbox.Outcome.GONE, InviteInbox.outcome("not_found"));
		assertEquals(InviteInbox.Outcome.BLOCKED, InviteInbox.outcome("private"));
		assertEquals(InviteInbox.Outcome.BLOCKED, InviteInbox.outcome("invalid"));
		assertEquals(InviteInbox.Outcome.NO_PROFILE, InviteInbox.outcome("no_profile"));
		assertEquals(InviteInbox.Outcome.SIGNED_OUT, InviteInbox.outcome("signed_out"));
		assertEquals(InviteInbox.Outcome.FAILED, InviteInbox.outcome("launch"));
		assertEquals(InviteInbox.Outcome.FAILED, InviteInbox.outcome(null));
		assertEquals("This world is closed", InviteCard.said(InviteInbox.Outcome.CLOSED, "1.21.11"));
		assertEquals("Starting Minecraft 26.3 in Flint…", InviteCard.said(InviteInbox.Outcome.STARTING, "26.3"));
		assertNull(InviteCard.said(InviteInbox.Outcome.HERE, "26.3"), "the join comes back to this game: the card just leaves");
		for (InviteInbox.Outcome o : InviteInbox.Outcome.values()) {
			if (o != InviteInbox.Outcome.HERE) {
				assertNotNull(InviteCard.said(o, "1.21.1"), o.name());
			}
		}
	}

	@Test
	void friends_only_refuses_a_non_friend_at_login_and_lets_friends_in() {
		HostSession on = HostSession.liveForTest(true, Set.of(ALEX));
		String refused = on.loginRefusal("Stranger", STRANGER);
		assertNotNull(refused, "a non-friend is sent away at login");
		assertTrue(refused.contains("friends only"), refused);
		assertNull(on.loginRefusal("Alex", ALEX_DASHED), "a friend comes in (Minecraft's id has dashes, Flint's doesn't)");
		assertNull(on.loginRefusal("Alex", ALEX_DASHED.toUpperCase(java.util.Locale.ROOT)), "case doesn't matter");
		HostSession off = HostSession.liveForTest(false, Set.of(ALEX));
		assertNull(off.loginRefusal("Stranger", STRANGER), "Friends only off: anyone with the address");
		HostSession nobody = HostSession.liveForTest(true, Set.of());
		assertNotNull(nobody.loginRefusal("Alex", ALEX_DASHED), "Friends only with no friends known lets nobody in");
	}
}
