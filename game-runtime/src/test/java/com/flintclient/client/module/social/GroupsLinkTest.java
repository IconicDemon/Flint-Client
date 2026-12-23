package com.flintclient.client.module.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.module.account.LauncherLink.LinkException;
import com.flintclient.client.module.social.FriendsClient.Notice;
import com.flintclient.client.module.social.GroupsLink.Group;
import com.flintclient.client.module.social.GroupsLink.Groups;
import com.flintclient.client.module.social.GroupsLink.InviteView;
import com.flintclient.client.module.social.GroupsLink.Message;
import com.flintclient.client.module.social.GroupsLink.SystemEvent;
import com.flintclient.client.module.social.SocialLink.Friends;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Groups and invites over the game link (groups-gamelink.md): the app's shape is read, anything else left out, groups off hides all. */
class GroupsLinkTest {
	static final String ME = "8667ba71b85a4004af54457a9734eed7";
	static final String ALEX = "ec561538f3fd461daff5086b22154bce";
	static final String KAI = "069a79f444e94726a5befca90e38aaf5";
	static final String SQUAD = "9f0c1e2d3c4b5a69788796a5b4c3d2e1";
	static final String BUILDERS = "0123456789abcdef0123456789abcdef";

	private static JsonObject json(String text) {
		return JsonParser.parseString(text).getAsJsonObject();
	}

	private static String answer(String extra) {
		return """
			{"ok":true,"phase":"ready","revision":42,"friends":[],
			 "groups":[
			  {"id":"%s","name":"Bedwars squad","icon":"🔥","role":"owner","muted":false,
			   "members":[{"uuid":"%s","name":"Steve","role":"owner","readUpTo":118},
			              {"uuid":"%s","name":"Alex","role":"admin","readUpTo":117},
			              {"uuid":"%s","name":"Kai","role":"member","readUpTo":0}],
			   "unread":2,
			   "last":{"id":118,"mine":false,"name":"Alex","kind":"text","body":"gg","sensitive":false,"attachment":null,"at":1797771600000,"system":null}},
			  {"id":"%s","name":"","icon":"","role":"member","muted":true,"members":[],"unread":5,
			   "last":{"id":7,"mine":false,"name":"Kai","kind":"system","body":"","sensitive":false,"attachment":null,"at":1,
			           "system":{"event":"added","by":"%s","byName":"Kai","uuids":["%s"],"names":["Steve"],"name":null}}}
			 ]%s}
			""".formatted(SQUAD, ME, ALEX, KAI, BUILDERS, KAI, ME, extra);
	}

	@Test
	void anAnswerWithoutGroupsMeansGroupsAreOff() {
		Friends f = SocialLink.readFriends(json("{\"phase\":\"ready\",\"friends\":[]}"), null);
		assertNull(f.groups(), "an older app, or the server's switch off: no Groups UI at all");
		assertNull(GroupsLink.read(json("{\"groups\":null}"), null));
		assertNull(GroupsLink.read(json("{\"groups\":{\"id\":\"x\"}}"), null), "not a list: off as well");
		assertEquals(0, f.badge());
	}

	@Test
	void theLiveInviteSignalIsReadOrMinusOne() {
		assertEquals(-1, SocialLink.readFriends(json("{\"phase\":\"ready\",\"friends\":[]}"), null).invitesRev(),
			"an app without the signal: the invite card only polls");
		assertEquals(7, SocialLink.readFriends(json("{\"phase\":\"ready\",\"friends\":[],\"invitesRev\":7}"), null).invitesRev());
		assertEquals(0, GroupsLink.invitesRev(json("{\"invitesRev\":0}")));
		assertEquals(-1, GroupsLink.invitesRev(json("{\"invitesRev\":\"7\"}")), "not a number");
		assertEquals(-1, GroupsLink.invitesRev(json("{\"invitesRev\":-3}")));
		assertEquals(-1, GroupsLink.invitesRev(json("{\"invitesRev\":null}")));
	}

	@Test
	void theLiveSummaryMovesTheMeterAndKeepsTheRest() {
		assertNull(SocialLink.readFriends(json("{\"phase\":\"ready\",\"friends\":[],\"invitesRev\":3,\"invites\":null}"), null).invites(),
			"invites off or unknown: the full answer says which");
		GroupsLink.InviteSummary live = SocialLink.readFriends(json("""
			{"phase":"ready","friends":[],"invitesRev":4,"invites":{"count":3,"tiers":[{"at":5,"merit":550,"state":"locked"},
			 {"at":1,"merit":100,"state":"claimed"},{"at":3,"merit":350,"state":"ready"},{"at":0,"merit":9,"state":"ready"}]}}
			"""), null).invites();
		assertNotNull(live);
		assertEquals(3, live.count());
		assertEquals(List.of(1, 3, 5), live.tiers().stream().map(GroupsLink.Tier::tier).toList(), "sorted; a tier at 0 is dropped");
		InviteView before = GroupsLink.readInvites(json("""
			{"invites":{"enabled":true,"code":"K7QF2MZP","counted":2,"invited":[{"uuid":"%s","name":"Kai","state":"playing","playedSeconds":60}],
			 "tiers":[{"tier":1,"merit":100,"state":"claimed"},{"tier":3,"merit":350,"cosmetic":{"id":"c","name":"Ember Trail Cape"},"state":"locked"},
			 {"tier":5,"merit":550,"state":"locked"}]}}
			""".formatted(KAI)));
		InviteView after = GroupsLink.merged(before, live);
		assertEquals(3, after.counted());
		assertEquals("ready", after.tier(3).state());
		assertEquals("Ember Trail Cape", after.tier(3).cosmeticName(), "the summary has no cosmetic: the one shown stays");
		assertEquals("K7QF2MZP", after.code());
		assertEquals(1, after.invited().size(), "the people stay until the full answer comes");
		assertEquals("A reward is ready: claim it in the Flint app", GroupsLink.inviteStatus(after));
	}

	@Test
	void anEmptyListMeansGroupsAreOnWithNone() {
		Groups g = GroupsLink.read(json("{\"groups\":[]}"), null);
		assertNotNull(g);
		assertTrue(g.list().isEmpty());
		assertNull(g.chat());
	}

	@Test
	void groupsAreRead() {
		Friends f = SocialLink.readFriends(json(answer("")), null);
		Groups g = f.groups();
		assertNotNull(g);
		assertEquals(2, g.list().size());
		Group squad = g.list().get(0);
		assertEquals(SQUAD, squad.id());
		assertEquals("Bedwars squad", squad.name());
		assertEquals("🔥", squad.emoji());
		assertEquals("owner", squad.role());
		assertEquals(3, squad.members().size());
		assertEquals(117, squad.member(ALEX).readUpTo());
		assertEquals(2, squad.unread());
		assertEquals("gg", squad.last().body());
		assertEquals("Alex: gg", GroupsLink.preview(squad.last(), ME));
		Group builders = g.list().get(1);
		assertEquals("Group", builders.name(), "a group without a name still reads as one");
		assertNull(builders.emoji());
		assertEquals(GroupsLink.colorOf(BUILDERS), builders.color(), "no icon: a colour from the id");
		assertEquals("Kai added you", GroupsLink.preview(builders.last(), ME));
		assertEquals(2, f.badge(), "a muted group's unread doesn't count on the Friends button");
		assertNull(g.chat(), "no group chat asked for");
	}

	@Test
	void theStackedHeadsPutTheLastWriterFirstAndNeverThePlayer() {
		Group squad = GroupsLink.read(json(answer("")), null).list().get(0);
		List<String> heads = new ArrayList<>();
		for (GroupsLink.Member m : squad.faces(ME)) {
			heads.add(m.name());
		}
		assertEquals(List.of("Alex", "Kai"), heads);
	}

	@Test
	void malformedGroupsAndMembersAreLeftOut() {
		Groups g = GroupsLink.read(json("""
			{"groups":[{"id":"nope","name":"x"},{"name":"no id"},7,
			 {"id":"%s","name":"Ok §cRed\\u0007","icon":"hello","role":"king","unread":-4,
			  "members":[{"uuid":"bad","name":"X"},{"uuid":"%s","name":""},{"uuid":"%s","name":"Alex","role":"god","readUpTo":-1},{"uuid":"%s","name":"Again"}]},
			 {"id":"%s","name":"Dup"}]}
			""".formatted(SQUAD, ALEX, ALEX, ALEX, SQUAD)), null);
		assertEquals(1, g.list().size(), "bad ids and a repeated id are left out");
		Group only = g.list().get(0);
		assertEquals("Ok Red", only.name(), "formatting codes and control characters go");
		assertEquals("", only.icon(), "words aren't an icon");
		assertEquals("member", only.role());
		assertEquals(0, only.unread());
		assertEquals(1, only.members().size());
		assertEquals("member", only.members().get(0).role());
		assertEquals(0, only.members().get(0).readUpTo());
	}

	@Test
	void aColourIconIsKept() {
		Group g = GroupsLink.read(json("{\"groups\":[{\"id\":\"" + SQUAD + "\",\"name\":\"A\",\"icon\":\"color:#30A46C\"}]}"), null).list().get(0);
		assertEquals("color:#30a46c", g.icon());
		assertNull(g.emoji());
		assertEquals(0xFF30A46C, g.color());
	}

	@Test
	void theOpenGroupsChatIsReadOnlyForTheGroupAskedAbout() {
		String chat = """
			,"groupChat":{"group":"%s","loaded":true,"more":true,"messages":[
			  {"id":120,"group":"%s","from":"%s","fromName":"Alex","kind":"text","body":"see you","sensitive":false,"at":3},
			  {"id":118,"group":"%s","from":"%s","fromName":"Alex","kind":"text","body":"gg","sensitive":true,"at":2,
			   "attachment":{"id":"00000000-0000-4000-8000-000000000009","name":"shot.png","kind":"image","type":"image/png","size":1234}},
			  {"id":119,"group":"%s","from":null,"fromName":"","kind":"system","body":"ignored","at":2,
			   "system":{"event":"renamed","by":"%s","byName":"Steve","uuids":[],"names":[],"name":"Bedwars squad"}},
			  {"id":121,"group":"%s","from":"%s","fromName":"Kai","kind":"text","body":"other group","at":4},
			  {"id":122,"group":"%s","from":"bad","kind":"text","body":"no sender"},
			  {"id":117,"group":"%s","from":"%s","fromName":"Steve","kind":"text","body":"mine","at":1,"clientId":"AB12-cd"}]}
			""".formatted(SQUAD, SQUAD, ALEX, SQUAD, ALEX, SQUAD, ME, BUILDERS, KAI, SQUAD, SQUAD, ME);
		Groups open = GroupsLink.read(json(answer(chat)), SQUAD);
		assertNotNull(open.chat());
		assertEquals(SQUAD, open.chat().group());
		assertTrue(open.chat().loaded());
		assertTrue(open.chat().more());
		List<Long> ids = open.chat().messages().stream().map(Message::id).toList();
		assertEquals(List.of(117L, 118L, 119L, 120L), ids, "oldest first; another group's and a sender-less text left out");
		Message mine = open.chat().messages().get(0);
		assertEquals("ab12-cd", mine.clientId());
		Message hidden = open.chat().messages().get(1);
		assertTrue(hidden.sensitive());
		assertNotNull(hidden.attachment());
		assertEquals("image", hidden.attachment().kind());
		Message system = open.chat().messages().get(2);
		assertTrue(system.isSystem());
		assertNull(system.from());
		assertEquals("", system.body(), "a system line is built from its event, never its body");
		assertEquals("You renamed the group to Bedwars squad", GroupsLink.systemLine(system.system(), ME));
		assertNull(GroupsLink.read(json(answer(chat)), BUILDERS).chat(), "a chat for another group than the one asked about is ignored");
		assertNull(GroupsLink.read(json(answer(chat)), null).chat());
	}

	@Test
	void systemLinesUseTheContractsWords() {
		assertEquals("Steve made the group", line("created", ALEX, "Steve", List.of(), List.of(), null));
		assertEquals("Steve added Kai and Noor", line("added", ALEX, "Steve", List.of(KAI, BUILDERS), List.of("Kai", "Noor"), null));
		assertEquals("Steve removed Kai, Noor and you", line("removed", ALEX, "Steve", List.of(KAI, BUILDERS, ME), List.of("Kai", "Noor", "Steve"), null));
		assertEquals("You left", line("left", ME, "Steve", List.of(), List.of(), null));
		assertEquals("Steve renamed the group to Squad", line("renamed", ALEX, "Steve", List.of(), List.of(), "Squad"));
		assertEquals("Steve changed the icon", line("icon", ALEX, "Steve", List.of(), List.of(), null));
		assertEquals("Steve made Kai an admin", line("admin", ALEX, "Steve", List.of(KAI), List.of("Kai"), null));
		assertEquals("Steve removed Kai as admin", line("member", ALEX, "Steve", List.of(KAI), List.of("Kai"), null));
		assertEquals("Kai is now the owner", line("owner", ALEX, "Steve", List.of(KAI), List.of("Kai"), null));
		assertEquals("You're now the owner", line("owner", ALEX, "Steve", List.of(ME), List.of("Steve"), null));
		// Named, not the subject: lowercase.
		assertEquals("Steve made you an admin", line("admin", ALEX, "Steve", List.of(ME), List.of("Steve"), null));
		assertEquals("Steve changed the group", line("pinned", ALEX, "Steve", List.of(), List.of(), null), "an event the game doesn't know");
		assertEquals("Someone left", line("left", null, "", List.of(), List.of(), null));
	}

	private static String line(String event, String by, String byName, List<String> uuids, List<String> names, String name) {
		return GroupsLink.systemLine(new SystemEvent(event, by, byName, uuids, names, name), ME);
	}

	@Test
	void previewsNeverShowAPrivateMessage() {
		GroupsLink.Last secret = new GroupsLink.Last(5, false, "Alex", "text", "", true, null, 1, null);
		assertEquals("Alex: Sent a private message", GroupsLink.preview(secret, ME));
		GroupsLink.Last picture = new GroupsLink.Last(6, true, "Steve", "text", "", false, "image", 1, null);
		assertEquals("You: Sent a picture", GroupsLink.preview(picture, ME));
		Group g = GroupsLink.read(json("""
			{"groups":[{"id":"%s","name":"A","last":{"id":1,"mine":false,"name":"Alex","kind":"text","body":"password123","sensitive":true}}]}
			""".formatted(SQUAD)), null).list().get(0);
		assertEquals("", g.last().body(), "a private message's text isn't kept even if sent");
	}

	@Test
	void seenByNamesTheMembersWhoReadItNeverThePlayer() {
		Group squad = GroupsLink.read(json(answer("")), null).list().get(0);
		assertEquals("Seen by everyone", GroupsLink.seenBy(squad, 0, ME));
		assertEquals("Seen by Alex", GroupsLink.seenBy(squad, 117, ME), "Alex read up to 117, Kai nothing");
		assertEquals("Seen by Steve", GroupsLink.seenBy(squad, 118, KAI), "as Kai: Steve read 118, Alex not yet");
		assertEquals("Sent", GroupsLink.seenBy(squad, 118, ME), "the player's own read is never counted");
		Group big = GroupsLink.read(json("""
			{"groups":[{"id":"%s","name":"B","members":[{"uuid":"%s","name":"Me","readUpTo":9},{"uuid":"%s","name":"Alex","readUpTo":9},
			 {"uuid":"%s","name":"Kai","readUpTo":9},{"uuid":"%s","name":"Noor","readUpTo":9},{"uuid":"%s","name":"Late","readUpTo":1}]}]}
			""".formatted(SQUAD, ME, ALEX, KAI, BUILDERS, "11111111111111111111111111111111")), null).list().get(0);
		assertEquals("Seen by Alex, Kai and 1 more", GroupsLink.seenBy(big, 5, ME));
		assertEquals("Seen by Alex and Kai", GroupsLink.seenBy(GroupsLink.read(json("""
			{"groups":[{"id":"%s","name":"B","members":[{"uuid":"%s","name":"Alex","readUpTo":9},{"uuid":"%s","name":"Kai","readUpTo":9},
			 {"uuid":"%s","name":"Late","readUpTo":1}]}]}
			""".formatted(SQUAD, ALEX, KAI, BUILDERS)), null).list().get(0), 5, ME));
	}

	@Test
	void theInviteLineUsesTheServersAmounts() {
		InviteView locked = GroupsLink.readInvites(json("""
			{"invites":{"enabled":true,"code":"A","counted":1,"tiers":[{"tier":1,"merit":50,"state":"claimed"},
			 {"tier":3,"merit":150,"cosmetic":{"id":"c","name":"Flint Ember Cape"},"state":"locked"},{"tier":5,"merit":300,"state":"locked"}]}}
			"""));
		assertEquals("Next at 3 friends: 150 Merits + Flint Ember Cape", GroupsLink.inviteStatus(locked));
		InviteView ready = GroupsLink.readInvites(json("{\"invites\":{\"enabled\":true,\"tiers\":[{\"tier\":1,\"merit\":5,\"state\":\"ready\"}]}}"));
		assertEquals("A reward is ready: claim it in the Flint app", GroupsLink.inviteStatus(ready));
		InviteView done = GroupsLink.readInvites(json("{\"invites\":{\"enabled\":true,\"tiers\":[{\"tier\":1,\"merit\":5,\"state\":\"claimed\"}]}}"));
		assertEquals("All invite rewards claimed", GroupsLink.inviteStatus(done));
	}

	@Test
	void eachMeterStopSaysWhatItGivesOrWhereItStands() {
		InviteView view = GroupsLink.readInvites(json("""
			{"invites":{"enabled":true,"code":"A","counted":3,"tiers":[{"tier":1,"merit":100,"state":"claimed"},
			 {"tier":3,"merit":350,"state":"ready"},{"tier":5,"merit":550,"state":"locked"}]}}
			"""));
		assertEquals("Claimed", GroupsLink.tierLine(view.tier(1)));
		assertEquals("Ready", GroupsLink.tierLine(view.tier(3)));
		assertEquals("550 Merits", GroupsLink.tierLine(view.tier(5)), "the server's amount, never one written in the game");
		assertEquals("", GroupsLink.tierLine(view.tier(2)), "no tier at that count: nothing under the stop");
		assertEquals("1 Merit", GroupsLink.tierLine(GroupsLink.readInvites(json("""
			{"invites":{"enabled":true,"counted":0,"tiers":[{"tier":1,"merit":1,"state":"locked"}]}}
			""")).tier(1)), "one: the singular");
		assertEquals("Next at 1 friend: 1 Merit", GroupsLink.inviteStatus(GroupsLink.readInvites(json("""
			{"invites":{"enabled":true,"counted":0,"tiers":[{"tier":1,"merit":1,"state":"locked"}]}}
			"""))), "one: the singular");
		assertEquals("Next at 5 friends: 550 Merits", GroupsLink.inviteStatus(GroupsLink.readInvites(json("""
			{"invites":{"enabled":true,"counted":3,"tiers":[{"tier":1,"merit":100,"state":"claimed"},{"tier":3,"merit":350,"state":"claimed"},
			 {"tier":5,"merit":550,"state":"locked"}]}}
			"""))));
	}

	@Test
	void theBadgeColourIsStable() {
		assertEquals(GroupsLink.colorOf(SQUAD), GroupsLink.colorOf(SQUAD));
		int hash = 0;
		for (char c : SQUAD.toCharArray()) {
			hash = hash * 31 + c;
		}
		assertEquals(GroupsLink.PALETTE[Math.floorMod(hash, 10)], GroupsLink.colorOf(SQUAD));
	}

	@Test
	void theInviteMeterFillsAThirdPerStep() {
		assertEquals(0F, GroupsLink.meterFill(0), 1e-6);
		assertEquals(1 / 3F, GroupsLink.meterFill(1), 1e-6);
		assertEquals(0.5F, GroupsLink.meterFill(2), 1e-6);
		assertEquals(2 / 3F, GroupsLink.meterFill(3), 1e-6);
		assertEquals(1F, GroupsLink.meterFill(5), 1e-6);
		assertEquals(1F, GroupsLink.meterFill(9), 1e-6);
		assertEquals(0F, GroupsLink.meterFill(-2), 1e-6);
		assertEquals(39, GroupsLink.minutesToGo(3600, 1260));
		assertEquals(1, GroupsLink.minutesToGo(3600, 3599));
		assertEquals(0, GroupsLink.minutesToGo(3600, 3700));
	}

	@Test
	void invitesAreRead() {
		InviteView v = GroupsLink.readInvites(json("""
			{"ok":true,"invites":{"enabled":true,"code":"K7QF2MZP","link":"https://flintclient.com/invite/K7QF2MZP","neededSeconds":3600,
			 "claimDays":7,"counted":2,
			 "invited":[{"uuid":"%s","name":"Kai","at":1,"state":"playing","playedSeconds":1260,"reason":null},
			            {"uuid":"%s","name":"Alt1","at":1,"state":"not_counted","playedSeconds":0,"reason":"same_device"},
			            {"uuid":"bad","name":"X"}],
			 "tiers":[{"tier":3,"merit":150,"cosmetic":{"id":"c1","name":"Flint Ember Cape"},"state":"ready"},
			          {"tier":1,"merit":50,"cosmetic":null,"state":"claimed"},
			          {"tier":5,"merit":300,"cosmetic":null,"state":"weird"}],
			 "canEnterCode":false,"invitedBy":"Steve"}}
			""".formatted(KAI, ALEX)));
		assertNotNull(v);
		assertTrue(v.enabled());
		assertEquals("K7QF2MZP", v.code());
		assertEquals(2, v.counted());
		assertEquals(2, v.invited().size());
		assertEquals("39 min to go", GroupsLink.invitedLine(v.invited().get(0), v.neededSeconds()));
		assertEquals("Same computer as you", GroupsLink.invitedLine(v.invited().get(1), v.neededSeconds()));
		assertEquals(List.of(1, 3, 5), v.tiers().stream().map(GroupsLink.Tier::tier).toList(), "in tier order");
		assertEquals("Flint Ember Cape", v.tier(3).cosmeticName());
		assertEquals(150, v.tier(3).merit(), "amounts come from the server");
		assertEquals("locked", v.tier(5).state(), "an unknown state is locked");
		assertEquals(1, v.ready());
		assertEquals("Steve", v.invitedBy());
		InviteView off = GroupsLink.readInvites(json("{\"ok\":true,\"invites\":{\"enabled\":false,\"code\":\"X\"}}"));
		assertFalse(off.enabled(), "invites off: show nothing");
		assertNull(GroupsLink.readInvites(json("{\"ok\":true}")), "an older app");
		InviteView noLink = GroupsLink.readInvites(json("{\"invites\":{\"enabled\":true,\"code\":\"AB\",\"link\":\"javascript:alert(1)\"}}"));
		assertEquals("", noLink.link(), "only an https address is kept");
	}

	@Test
	void actionsCarryTheContractsKeys() throws LinkException {
		JsonObject send = GroupsLink.sendAction(SQUAD, "gg", false, "c-1");
		assertEquals("groupSend", send.get("kind").getAsString());
		assertEquals(SQUAD, send.get("group").getAsString());
		assertEquals("c-1", send.get("clientId").getAsString());
		assertFalse(GroupsLink.historyAction(SQUAD, 0).has("before"), "the latest page");
		assertEquals(118, GroupsLink.historyAction(SQUAD, 118).get("before").getAsLong());
		Message sent = GroupsLink.sent(json("""
			{"ok":true,"message":{"id":130,"group":"%s","from":"%s","fromName":"Steve","kind":"text","body":"gg","at":5,"clientId":"c-1"}}
			""".formatted(SQUAD, ME)), SQUAD);
		assertEquals(130, sent.id());
		assertThrows(LinkException.class, () -> GroupsLink.sent(json("{\"ok\":true}"), SQUAD));
		assertThrows(LinkException.class, () -> GroupsLink.sent(json("""
			{"message":{"id":130,"group":"%s","from":"%s","kind":"text","body":"gg"}}
			""".formatted(BUILDERS, ME)), SQUAD), "another group's message isn't this send's");
		GroupsLink.Page page = GroupsLink.page(json("""
			{"ok":true,"complete":true,"messages":[{"id":3,"group":"%s","from":"%s","kind":"text","body":"b"},
			 {"id":2,"group":"%s","from":"%s","kind":"text","body":"a"}]}
			""".formatted(SQUAD, ALEX, SQUAD, ALEX)), SQUAD);
		assertTrue(page.complete());
		assertEquals(List.of(2L, 3L), page.messages().stream().map(Message::id).toList());
		GroupsLink.Redeemed got = GroupsLink.redeemed(json("{\"tier\":3,\"merit\":150,\"cosmetic\":\"Flint Ember Cape\"}"), 3);
		assertEquals(150, got.merit());
		assertEquals("Flint Ember Cape", got.cosmetic());
	}

	@Test
	void newGroupMessagesBecomeOneNoticeAGroup() {
		Friends before = SocialLink.readFriends(json(answer("")), null);
		String later = answer("").replace("\"unread\":2", "\"unread\":4").replace("\"id\":118,", "\"id\":121,")
			.replace("\"unread\":5", "\"unread\":9").replace("\"id\":7,", "\"id\":9,");
		Friends after = SocialLink.readFriends(json(later), null);
		List<Notice> notices = FriendsClient.changes(before, after);
		assertEquals(1, notices.size(), "the muted group (and its system line) says nothing");
		Notice n = notices.get(0);
		assertEquals(Notice.Kind.GROUP_MESSAGE, n.kind());
		assertEquals("Bedwars squad", n.name());
		assertEquals(SQUAD, n.group());
		assertEquals(ALEX, n.friend(), "the writer's face");
		assertEquals("2 new messages", n.subtitle(), "short enough for a 1280x720 card; the face shows who wrote last");
		assertFalse(n.subtitle().contains("gg"), "never a message's own text");
		assertTrue(SocialNotices.wanted(Notice.Kind.GROUP_MESSAGE, false, true), "group messages follow the Messages switch");
		assertFalse(SocialNotices.wanted(Notice.Kind.GROUP_MESSAGE, true, false));
		assertEquals(List.of(), FriendsClient.changes(SocialLink.readFriends(json("{\"phase\":\"ready\"}"), null), after),
			"groups turned on aren't news");
	}
}
