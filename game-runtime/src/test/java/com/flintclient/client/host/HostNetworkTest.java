package com.flintclient.client.host;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Host with friends' network pieces against fake routers and recorded answers: nothing leaves this computer. */
class HostNetworkTest {
	private static final String DESCRIPTION = """
		<?xml version="1.0"?><root xmlns="urn:schemas-upnp-org:device-1-0"><device><deviceList><device><deviceList><device>
		<serviceList><service><serviceType>urn:schemas-upnp-org:service:WANCommonInterfaceConfig:1</serviceType>
		<controlURL>/ctl/CmnIfCfg</controlURL></service><service>
		<serviceType>urn:schemas-upnp-org:service:WANIPConnection:1</serviceType><controlURL>/ctl/IPConn</controlURL>
		</service></serviceList></device></deviceList></device></deviceList></device></root>""";

	@Test
	void ssdpHeadersAndTheWanServiceAreRead() {
		String answer = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=120\r\nLocation: http://192.168.1.1:5000/rootDesc.xml\r\nST: x\r\n\r\n";
		assertEquals("http://192.168.1.1:5000/rootDesc.xml", Upnp.header(answer, "location"));
		assertArrayEquals(new String[] {"urn:schemas-upnp-org:service:WANIPConnection:1", "/ctl/IPConn"}, Upnp.controlOf(DESCRIPTION));
		assertNull(Upnp.controlOf("<root><service><serviceType>urn:other</serviceType><controlURL>/x</controlURL></service></root>"));
	}

	@Test
	void upnpMapsRenewsAndDeletesAgainstAFakeRouter() throws Exception {
		List<String> actions = new ArrayList<>();
		HttpServer router = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		router.createContext("/ctl/IPConn", exchange -> {
			String action = exchange.getRequestHeaders().getFirst("SOAPAction");
			String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			actions.add(action.replaceAll(".*#", "").replace("\"", "") + (body.contains("<NewProtocol>UDP") ? " UDP" : ""));
			String reply;
			int status = 200;
			if (action.contains("GetExternalIPAddress")) {
				reply = "<NewExternalIPAddress>203.0.113.7</NewExternalIPAddress>";
			} else if (action.contains("AddPortMapping") && body.contains("<NewExternalPort>25565<")) {
				status = 500;
				reply = "<UPnPError><errorCode>718</errorCode><errorDescription>ConflictInMappingEntry</errorDescription></UPnPError>";
			} else {
				reply = "";
			}
			byte[] bytes = ("<s:Envelope><s:Body>" + reply + "</s:Body></s:Envelope>").getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(status, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		router.start();
		try {
			Inet4Address loop = (Inet4Address) InetAddress.getByName("127.0.0.1");
			Upnp.Gateway g = new Upnp.Gateway(URI.create("http://127.0.0.1:" + router.getAddress().getPort() + "/ctl/IPConn").toURL(),
				"urn:schemas-upnp-org:service:WANIPConnection:1", loop, loop);
			assertEquals("203.0.113.7", Upnp.externalAddress(g).getHostAddress());
			Upnp.UpnpException taken = assertThrows(Upnp.UpnpException.class, () -> Upnp.addMapping(g, false, 25565, 25565, 1200, "Flint"));
			assertEquals(718, taken.code);
			Upnp.addMapping(g, false, 41000, 25565, 1200, "Flint & <friends>");
			Upnp.addMapping(g, true, 24454, 24454, 1200, "Flint");
			assertTrue(Upnp.deleteMapping(g, false, 41000));
			assertEquals(List.of("GetExternalIPAddress", "AddPortMapping", "AddPortMapping", "AddPortMapping UDP", "DeletePortMapping"), actions);

			// A crash left a lease-less mapping on this router (and one on another): the next hosting deletes this router's.
			actions.clear();
			java.nio.file.Path notes = java.nio.file.Files.createTempFile("flint-host-ports", ".txt");
			try {
				java.nio.file.Files.writeString(notes, "tcp 41000 " + g.control() + " " + g.service() + "\nudp 24454 " + g.control() + " " + g.service()
					+ "\ntcp 25565 http://192.0.2.1:5000/ctl " + g.service() + "\n");
				RouterPorts.notesAt(notes);
				List<String> said = new ArrayList<>();
				RouterPorts.deleteLeftovers(g, said::add);
				assertEquals(List.of("DeletePortMapping", "DeletePortMapping UDP"), actions);
				assertEquals(2, said.size());
				assertTrue(java.nio.file.Files.exists(notes), "the other router's mapping stays noted");
				java.nio.file.Files.writeString(notes, "tcp 41000 " + g.control() + " " + g.service() + "\n");
				RouterPorts.deleteLeftovers(g, said::add);
				assertFalse(java.nio.file.Files.exists(notes), "nothing left to note");
			} finally {
				RouterPorts.notesAt(null);
				java.nio.file.Files.deleteIfExists(notes);
			}
		} finally {
			router.stop(0);
		}
	}

	@Test
	void pcpAndNatPmpAnswersAreRead() throws Exception {
		byte[] nonce = new byte[12];
		for (int i = 0; i < 12; i++) {
			nonce[i] = (byte) (i + 1);
		}
		byte[] req = NatPmp.pcpRequest((Inet4Address) InetAddress.getByName("192.168.1.20"), false, 25565, 25565, 1200, nonce);
		assertEquals(60, req.length);
		assertEquals(2, req[0]);
		assertEquals(1, req[1]);
		assertEquals(6, req[36]);
		// The router's answer: the same nonce, port 25565 granted on 203.0.113.7 for 1200 s.
		byte[] reply = new byte[60];
		reply[0] = 2;
		reply[1] = (byte) 0x81;
		reply[6] = 0x04;
		reply[7] = (byte) 0xB0;
		System.arraycopy(nonce, 0, reply, 24, 12);
		reply[36] = 6;
		reply[42] = (byte) (25565 >> 8);
		reply[43] = (byte) 25565;
		reply[54] = (byte) 0xFF;
		reply[55] = (byte) 0xFF;
		reply[56] = (byte) 203;
		reply[57] = 0;
		reply[58] = 113;
		reply[59] = 7;
		NatPmp.Granted granted = NatPmp.pcpParse(reply, nonce);
		assertNotNull(granted);
		assertEquals(25565, granted.externalPort());
		assertEquals(1200, granted.lifetimeSeconds());
		assertEquals("203.0.113.7", granted.external().getHostAddress());
		reply[3] = 2;
		assertNull(NatPmp.pcpParse(reply, nonce), "a PCP error result");
		byte[] pmp = {0, (byte) 130, 0, 0, 0, 0, 0, 9, 0x63, (byte) 0xDD, (byte) 0xA0, 0x10, 0, 0, 0x04, (byte) 0xB0};
		NatPmp.Granted mapped = NatPmp.natPmpParse(pmp);
		assertEquals(0xA010, mapped.externalPort());
		assertEquals(1200, mapped.lifetimeSeconds());
	}

	@Test
	void stunXorMappedAddressIsDecoded() throws Exception {
		byte[] id = new byte[12];
		for (int i = 0; i < 12; i++) {
			id[i] = (byte) (0x10 + i);
		}
		byte[] request = Stun.request(id);
		assertEquals(20, request.length);
		// A success answer with XOR-MAPPED-ADDRESS 203.0.113.7:54321.
		byte[] p = new byte[32];
		p[0] = 0x01;
		p[1] = 0x01;
		p[3] = 12;
		System.arraycopy(request, 4, p, 4, 16);
		p[20] = 0x00;
		p[21] = 0x20;
		p[23] = 8;
		p[25] = 0x01;
		int xport = 54321 ^ 0x2112;
		p[26] = (byte) (xport >> 8);
		p[27] = (byte) xport;
		byte[] ip = {(byte) 203, 0, 113, 7};
		byte[] cookie = {0x21, 0x12, (byte) 0xA4, 0x42};
		for (int i = 0; i < 4; i++) {
			p[28 + i] = (byte) (ip[i] ^ cookie[i]);
		}
		InetSocketAddress mapped = Stun.parse(p, id);
		assertEquals("203.0.113.7", mapped.getAddress().getHostAddress());
		assertEquals(54321, mapped.getPort());
		byte[] other = id.clone();
		other[0] ^= 1;
		assertNull(Stun.parse(p, other), "another transaction's answer");
	}

	@Test
	void addressesAreSortedAndShownAsFriendsTypeThem() throws Exception {
		assertEquals(NetInfo.Kind.PRIVATE, NetInfo.kind(InetAddress.getByName("192.168.1.20")));
		assertEquals(NetInfo.Kind.PRIVATE, NetInfo.kind(InetAddress.getByName("172.20.0.1")));
		assertEquals(NetInfo.Kind.CARRIER, NetInfo.kind(InetAddress.getByName("100.72.3.4")));
		assertEquals(NetInfo.Kind.PUBLIC, NetInfo.kind(InetAddress.getByName("81.2.69.160")));
		assertEquals(NetInfo.Kind.OTHER, NetInfo.kind(InetAddress.getByName("127.0.0.1")));
		assertEquals("81.2.69.160", NetInfo.display(InetAddress.getByName("81.2.69.160"), 25565));
		assertEquals("81.2.69.160:41000", NetInfo.display(InetAddress.getByName("81.2.69.160"), 41000));
		Inet6Address v6 = (Inet6Address) InetAddress.getByName("2a02:8070:0:0:0:0:0:1");
		assertEquals("[2a02:8070::1]:41000", NetInfo.display(v6, 41000));
		assertTrue(NetInfo.isGlobalIpv6(v6));
		assertFalse(NetInfo.isGlobalIpv6((Inet6Address) InetAddress.getByName("fe80::1")));
		assertFalse(NetInfo.isGlobalIpv6((Inet6Address) InetAddress.getByName("2001:0:4136:e378::1")), "Teredo");
		assertEquals("2a02:8070::1", HostSession.hostOf("[2a02:8070::1]:41000"));
		assertEquals(41000, HostSession.portOf("[2a02:8070::1]:41000"));
		assertEquals(25565, HostSession.portOf("81.2.69.160"));
		assertEquals(41000, HostSession.portOf("81.2.69.160:41000"));
	}

	@Test
	void theRouterIsFoundInEachSystemsRouteTable() {
		List<String> windows = List.of("Network Destination        Netmask          Gateway       Interface  Metric",
			"          0.0.0.0          0.0.0.0      192.168.1.254     192.168.1.20     35",
			"          0.0.0.0          0.0.0.0        10.0.0.1          10.0.0.5     25");
		assertEquals("10.0.0.1", NetInfo.windowsGatewayFrom(windows));
		List<String> linux = List.of("Iface\tDestination\tGateway \tFlags\tRefCnt\tUse\tMetric\tMask",
			"eth0\t00000000\t0101A8C0\t0003\t0\t0\t100\t00000000", "eth0\t0001A8C0\t00000000\t0001\t0\t0\t100\t00FFFFFF");
		assertEquals("192.168.1.1", NetInfo.linuxGatewayFrom(linux));
	}

	@Test
	void onlyTheQaRunnerCanTurnSignInChecksOff() {
		String script = System.getProperty("flintqa.script");
		String off = System.getProperty("flint.qa.hostNoAuth");
		String at = System.getProperty("flint.qa.hostPort");
		String bots = System.getProperty("flint.qa.hostGuests");
		try {
			System.clearProperty("flintqa.script");
			System.setProperty("flint.qa.hostNoAuth", "true");
			System.setProperty("flint.qa.hostPort", "41234");
			assertFalse(HostSession.qaOfflineBots(), "never outside a QA tour");
			assertEquals(-1, HostSession.qaPort(), "a real game picks its own port");
			// A player who types the QA runner's property into the launcher's JVM arguments: their game has no QA tour mod.
			System.setProperty("flintqa.script", "tour.txt");
			assertFalse(HostSession.qaRun(), "the property alone isn't a QA game");
			assertFalse(HostSession.qaOfflineBots(), "sign-in checks stay on without the QA tour mod");
			assertEquals(-1, HostSession.qaPort());
			// The tour mod's presence is a class lookup (the QA runner's games have it; the e2e tests prove that path).
			assertTrue(HostSession.present("no.such.Klass", "java.lang.String"));
			assertFalse(HostSession.present("com.flintclient.qa.FlintQa", "com.flintclient.qa.legacy.FlintQa"),
				"the unit tests run without the QA tour mod");
			System.clearProperty("flint.qa.hostGuests");
			assertTrue(HostSession.qaGuestNames().isEmpty(), "no list: nobody may join a QA world with sign-in off");
			System.setProperty("flint.qa.hostGuests", "FlintGuest, Second");
			assertEquals(java.util.Set.of("FlintGuest", "Second"), HostSession.qaGuestNames());
		} finally {
			restore("flintqa.script", script);
			restore("flint.qa.hostNoAuth", off);
			restore("flint.qa.hostPort", at);
			restore("flint.qa.hostGuests", bots);
		}
	}

	private static void restore(String key, String value) {
		if (value == null) {
			System.clearProperty(key);
		} else {
			System.setProperty(key, value);
		}
	}

	@Test
	void aClosedPortAnswersNoPing() throws IOException {
		assertEquals(-1, McPing.roundTripMicros("127.0.0.1", 1, 300));
	}

	@Test
	void theInternetCheckSendsOnlyThePortAndReadsTheAnswer() throws Exception {
		List<String> asked = new ArrayList<>();
		// A stand-in for the check service on loopback: chunked (no length) for one port, a fixed length for the other.
		HttpServer service = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		service.createContext("/v1/probe", exchange -> {
			asked.add(exchange.getRequestURI().toString());
			boolean open = exchange.getRequestURI().getQuery().equals("port=25565");
			byte[] body = (open ? "{\"ip\":\"203.0.113.7\",\"port\":25565,\"reachable\":true,\"ms\":41}"
				: "{\"ip\":\"203.0.113.7\",\"port\":40000,\"reachable\":false,\"reason\":\"timeout\"}").getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("content-type", "application/json");
			exchange.sendResponseHeaders(200, open ? 0 : body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		service.start();
		try {
			URI url = URI.create("http://127.0.0.1:" + service.getAddress().getPort() + "/v1/probe");
			ReachCheck.Answer open = ReachCheck.ask(url, 25565, false);
			assertNotNull(open);
			assertTrue(open.reachable());
			assertEquals("203.0.113.7", open.seen());
			assertEquals(41, open.millis());
			ReachCheck.Answer shut = ReachCheck.ask(url, 40000, false);
			assertNotNull(shut);
			assertFalse(shut.reachable());
			assertEquals("timeout", shut.reason());
			assertEquals(List.of("/v1/probe?port=25565", "/v1/probe?port=40000"), asked, "only the port is sent");
			assertTrue(ReachCheck.same(open.seen(), InetAddress.getByName("203.0.113.7")));
			assertNull(ReachCheck.ask(url, 25565, true), "no IPv6 address for the service: not asked");
		} finally {
			service.stop(0);
		}
		assertNull(ReachCheck.parse("HTTP/1.1 429 Too Many Requests\r\ncontent-length: 2\r\n\r\n{}".getBytes(StandardCharsets.US_ASCII)));
		assertNull(ReachCheck.parse("HTTP/1.1 200 OK\r\n\r\n{\"error\":\"x\"}".getBytes(StandardCharsets.US_ASCII)));
		assertFalse(ReachCheck.same("example", InetAddress.getByName("203.0.113.7")), "never a name to look up");
		assertTrue(HostSession.blockedWords(HostSession.Route.IPV4, false).startsWith("Not reachable from the internet yet"));
	}

	@Test
	void removedGuestsAndStrangersAreSentAwayFriendsStay() {
		java.util.Set<String> friends = java.util.Set.of("0f1e2d3c4b5a69788796a5b4c3d2e1f0");
		java.util.Set<String> none = java.util.Set.of();
		assertNull(HostSession.sendAway("0F1E2D3C4B5A69788796A5B4C3D2E1F0", none, true, friends), "a Flint friend stays (any case)");
		assertTrue(HostSession.sendAway("f1e7a0000000400080000000000beef0", none, true, friends).contains("friends only"));
		assertNull(HostSession.sendAway("f1e7a0000000400080000000000beef0", none, false, friends), "Friends only off: anyone signed in");
		String removed = HostSession.sendAway("0f1e2d3c4b5a69788796a5b4c3d2e1f0", java.util.Set.of("0f1e2d3c4b5a69788796a5b4c3d2e1f0"), true, friends);
		assertTrue(removed != null && removed.contains("removed you"), "Remove keeps even a friend out for the session");
	}
}
