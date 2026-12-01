package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

class StreamerMaskTest {
	private static final String H = StreamerMask.HIDDEN;

	@Test
	void textWithNothingToHideIsTheSameString() {
		String text = "Welcome to the lobby, have fun";
		assertSame(text, StreamerMask.apply(text, "play.example.net", true));
		String version = "Running Minecraft 1.21.11 and 1.8.9";
		assertSame(version, StreamerMask.apply(version, "play.example.net", true));
	}

	@Test
	void serverAddressAndItsOtherNamesAreHidden() {
		assertEquals("Join us at " + H + "!", StreamerMask.apply("Join us at play.example.net!", "play.example.net:25565", false));
		assertEquals(H + " | store: " + H, StreamerMask.apply("www.example.net | store: store.Example.NET", "play.example.net", false));
		assertEquals("IP " + H, StreamerMask.apply("IP play.example.net:25566", "Play.Example.net", false));
		// Another server's name is left alone when only the server is hidden.
		String other = "Vote at othersite.org";
		assertSame(other, StreamerMask.apply(other, "play.example.net", false));
	}

	@Test
	void anIpServerIsHiddenEvenWhenOtherAddressesStay() {
		assertEquals("Connected to " + H, StreamerMask.apply("Connected to 203.0.113.7:25565", "203.0.113.7:25565", false));
		String other = "Proxy 198.51.100.4";
		assertSame(other, StreamerMask.apply(other, "203.0.113.7", false));
	}

	@Test
	void anyIpAndEmailWithTheChatFilter() {
		assertEquals("my ip is " + H + " lol", StreamerMask.apply("my ip is 192.168.1.20 lol", null, true));
		assertEquals("ping " + H + " now", StreamerMask.apply("ping 10.0.0.1:25565 now", null, true));
		assertEquals("mail " + H + " please", StreamerMask.apply("mail Steve.Builder+mc@gmail.com please", null, true));
		// Not addresses: versions, decimals, a 4-part number with a part over 255.
		String text = "TPS 19.98, version 1.21.11, build 300.1.2.3";
		assertSame(text, StreamerMask.apply(text, null, true));
	}

	@Test
	void formattedTextKeepsItsColours() {
		java.util.function.UnaryOperator<String> mask = t -> StreamerMask.apply(NameMask.apply(t, java.util.Map.of("Steve", "You")), "play.example.net",
			false);
		assertEquals("§7[VIP] §aYou", StreamerMask.applyFormatted("§7[VIP] §aSteve", mask));
		assertEquals("§e" + H, StreamerMask.applyFormatted("§eplay.example.net", mask));
		// An address split across colours is hidden whole.
		assertEquals("§eIP: " + H, StreamerMask.applyFormatted("§eIP: play.§6example.net", mask));
		String untouched = "§cHealth §f20";
		assertSame(untouched, StreamerMask.applyFormatted(untouched, mask));
	}

	@Test
	void hostAndBaseDomain() {
		assertEquals("play.example.net", StreamerMask.host(" Play.Example.net:25565 "));
		assertNull(StreamerMask.host("localhost"));
		assertNull(StreamerMask.host("Singleplayer"));
		assertNull(StreamerMask.host(null));
		assertEquals("example.net", StreamerMask.baseDomain("mc.play.example.net"));
		assertEquals("example.co.uk", StreamerMask.baseDomain("play.example.co.uk"));
		assertEquals("example.net", StreamerMask.baseDomain("example.net"));
	}
}
