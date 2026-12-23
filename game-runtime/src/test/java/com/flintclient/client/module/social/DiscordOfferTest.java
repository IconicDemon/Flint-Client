package com.flintclient.client.module.social;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.flintclient.client.module.social.DiscordOffer.Ask;
import com.flintclient.client.module.social.MenuLink.Community;
import com.flintclient.client.module.social.MenuLink.Reward;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The main menu's Discord card asks for what the Store still needs: link, then join; gone once in. */
class DiscordOfferTest {
	private static final Reward LOCKED = new Reward("190", "cape", "Flint Bound", "discord_member", "Members", "locked", false, 1);
	private static final Reward OWNED = new Reward("190", "cape", "Flint Bound", "discord_member", "Members", "owned", false, 1);

	private static Community community(String state, boolean canLink, boolean linked, boolean member, boolean pending, Reward... rewards) {
		return new Community(state, true, canLink, MenuLink.DEFAULT_INVITE, null, linked, member, pending, List.of(rewards));
	}

	@Test
	void notLinkedIsAskedToLinkFirst() {
		assertEquals(Ask.LINK, DiscordOffer.ask(community("ok", true, false, false, false, LOCKED)));
	}

	@Test
	void linkedButNotInTheServerIsAskedToJoin() {
		assertEquals(Ask.JOIN, DiscordOffer.ask(community("ok", true, true, false, false, LOCKED)));
	}

	@Test
	void noStoreSessionOrLinkingOffStillOffersTheInvite() {
		assertEquals(Ask.JOIN, DiscordOffer.ask(community("signedOut", false, false, false, false, LOCKED)));
		assertEquals(Ask.JOIN, DiscordOffer.ask(community("ok", false, false, false, false, LOCKED)));
	}

	@Test
	void joiningUnderWayShowsAsPending() {
		assertEquals(Ask.PENDING, DiscordOffer.ask(community("ok", true, false, false, true, LOCKED)));
	}

	@Test
	void inTheServerOrClaimedHidesTheCard() {
		assertEquals(Ask.NONE, DiscordOffer.ask(community("ok", true, true, true, false, LOCKED)));
		assertEquals(Ask.NONE, DiscordOffer.ask(community("ok", true, true, true, false, OWNED)));
	}

	@Test
	void nothingToOfferHidesTheCard() {
		assertEquals(Ask.NONE, DiscordOffer.ask(null));
		assertEquals(Ask.NONE, DiscordOffer.ask(community("off", true, false, false, false, LOCKED)));
		assertEquals(Ask.NONE, DiscordOffer.ask(community("ok", true, false, false, false)));
		Reward notDiscord = new Reward("191", "cape", "Event", "event_winter", "Event", "locked", false, 1);
		assertEquals(Ask.NONE, DiscordOffer.ask(community("ok", true, false, false, false, notDiscord)));
	}
}
