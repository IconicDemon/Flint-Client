package com.flintclient.client.host;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * What the host's computer knows about its own network, for Host with friends: its address on the home network, its router
 * (the default gateway), its global IPv6 addresses, and what kind an address is (private, carrier NAT, public). Pure JDK, the
 * same on every Minecraft line and OS. Worker threads only (the gateway lookup may run a system command).
 */
public final class NetInfo {
	private NetInfo() {
	}

	/** The computer's own IPv4 address on the network that leads to the internet (no packet is sent), or null offline. */
	public static @Nullable Inet4Address localIpv4() {
		try (DatagramSocket probe = new DatagramSocket()) {
			// Connecting a UDP socket only picks the route; nothing goes out.
			probe.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[] {1, 1, 1, 1}), 53));
			InetAddress local = probe.getLocalAddress();
			return local instanceof Inet4Address v4 && !local.isAnyLocalAddress() ? v4 : null;
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/** The computer's own IPv4 address on the network of {@code peer} (the router), or null. */
	public static @Nullable Inet4Address localIpv4Toward(InetAddress peer) {
		try (DatagramSocket probe = new DatagramSocket()) {
			probe.connect(new InetSocketAddress(peer, 9));
			InetAddress local = probe.getLocalAddress();
			return local instanceof Inet4Address v4 && !local.isAnyLocalAddress() ? v4 : null;
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/** Global (internet) IPv6 addresses of this computer's interfaces that are up: 2000::/3, not Teredo or 6to4. */
	public static List<Inet6Address> globalIpv6() {
		List<Inet6Address> out = new ArrayList<>();
		try {
			for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
				if (!nif.isUp() || nif.isLoopback() || nif.isVirtual() || nif.isPointToPoint()) {
					continue;
				}
				for (InetAddress a : Collections.list(nif.getInetAddresses())) {
					if (a instanceof Inet6Address v6 && isGlobalIpv6(v6)) {
						out.add(v6);
					}
				}
			}
		} catch (IOException | RuntimeException e) {
			// No IPv6 then.
		}
		return out;
	}

	/** Whether {@code a} is a global unicast IPv6 address another home can reach (2000::/3 less Teredo and 6to4). */
	public static boolean isGlobalIpv6(Inet6Address a) {
		byte[] b = a.getAddress();
		if ((b[0] & 0xE0) != 0x20) {
			return false;
		}
		boolean teredo = b[0] == 0x20 && b[1] == 0x01 && b[2] == 0 && b[3] == 0;
		boolean sixToFour = b[0] == 0x20 && b[1] == 0x02;
		boolean documentation = b[0] == 0x20 && b[1] == 0x01 && (b[2] & 0xFF) == 0x0D && (b[3] & 0xFF) == 0xB8;
		return !teredo && !sixToFour && !documentation;
	}

	/** Kinds of IPv4 address, as far as reaching it from another home goes. */
	public enum Kind {
		/** On the internet: another home can reach it. */
		PUBLIC,
		/** A home network's own (10/8, 172.16/12, 192.168/16): a second router is in the way. */
		PRIVATE,
		/** The internet provider's shared network (100.64/10, RFC 6598): carrier-grade NAT. */
		CARRIER,
		/** Loopback, link-local, unspecified, multicast or reserved. */
		OTHER
	}

	public static Kind kind(@Nullable InetAddress a) {
		if (!(a instanceof Inet4Address)) {
			return Kind.OTHER;
		}
		byte[] b = a.getAddress();
		int o0 = b[0] & 0xFF;
		int o1 = b[1] & 0xFF;
		if (o0 == 10 || o0 == 172 && o1 >= 16 && o1 <= 31 || o0 == 192 && o1 == 168) {
			return Kind.PRIVATE;
		}
		if (o0 == 100 && o1 >= 64 && o1 <= 127) {
			return Kind.CARRIER;
		}
		if (o0 == 0 || o0 == 127 || o0 == 169 && o1 == 254 || o0 >= 224 || o0 == 192 && o1 == 0 && (b[2] & 0xFF) == 2
			|| o0 == 198 && (o1 == 18 || o1 == 19) || o0 == 198 && o1 == 51 && (b[2] & 0xFF) == 100 || o0 == 203 && o1 == 0 && (b[2] & 0xFF) == 113) {
			return Kind.OTHER;
		}
		return Kind.PUBLIC;
	}

	// ---------- the router ----------

	/**
	 * The default gateway (the home router) for IPv4, or null: the OS's routing table (Windows {@code route print}, Linux
	 * {@code /proc/net/route}, macOS {@code route -n get default}); else the local address's .1, the usual router address.
	 */
	public static @Nullable Inet4Address gateway() {
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		Inet4Address found = null;
		try {
			if (os.contains("win")) {
				found = windowsGateway();
			} else if (os.contains("mac") || os.contains("darwin")) {
				found = macGateway();
			} else {
				found = linuxGateway();
			}
		} catch (IOException | RuntimeException e) {
			found = null;
		}
		if (found != null) {
			return found;
		}
		Inet4Address local = localIpv4();
		if (local == null) {
			return null;
		}
		byte[] b = local.getAddress();
		b[3] = 1;
		try {
			return (Inet4Address) InetAddress.getByAddress(b);
		} catch (IOException e) {
			return null;
		}
	}

	private static final Pattern WINDOWS_ROUTE = Pattern.compile("^\\s*0\\.0\\.0\\.0\\s+0\\.0\\.0\\.0\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+)\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+)\\s+(\\d+)\\s*$");

	/** Parses {@code route print -4 0.0.0.0}: the default route with the lowest metric (pure, for tests). */
	static @Nullable String windowsGatewayFrom(List<String> lines) {
		String best = null;
		int metric = Integer.MAX_VALUE;
		for (String line : lines) {
			Matcher m = WINDOWS_ROUTE.matcher(line);
			if (m.matches()) {
				int value = Integer.parseInt(m.group(3));
				if (value < metric) {
					metric = value;
					best = m.group(1);
				}
			}
		}
		return best;
	}

	private static @Nullable Inet4Address windowsGateway() throws IOException {
		String windir = System.getenv().getOrDefault("SystemRoot", "C:\\Windows");
		List<String> lines = run(windir + "\\System32\\route.exe", "print", "-4", "0.0.0.0");
		return v4(windowsGatewayFrom(lines));
	}

	private static @Nullable Inet4Address macGateway() throws IOException {
		for (String line : run("/sbin/route", "-n", "get", "default")) {
			String t = line.trim();
			if (t.startsWith("gateway:")) {
				return v4(t.substring("gateway:".length()).trim());
			}
		}
		return null;
	}

	/** Parses {@code /proc/net/route}: the default route's gateway (little-endian hex), lowest metric (pure, for tests). */
	static @Nullable String linuxGatewayFrom(List<String> lines) {
		String best = null;
		int metric = Integer.MAX_VALUE;
		for (String line : lines) {
			String[] f = line.trim().split("\\s+");
			if (f.length < 7 || !f[1].equals("00000000") || f[2].equals("00000000")) {
				continue;
			}
			try {
				long g = Long.parseLong(f[2], 16);
				int value = Integer.parseInt(f[6]);
				if (value < metric) {
					metric = value;
					best = (g & 0xFF) + "." + (g >> 8 & 0xFF) + "." + (g >> 16 & 0xFF) + "." + (g >> 24 & 0xFF);
				}
			} catch (NumberFormatException e) {
				// Not a route line.
			}
		}
		return best;
	}

	private static @Nullable Inet4Address linuxGateway() throws IOException {
		Path table = Path.of("/proc/net/route");
		return Files.isReadable(table) ? v4(linuxGatewayFrom(Files.readAllLines(table))) : null;
	}

	private static @Nullable Inet4Address v4(@Nullable String text) {
		if (text == null || !text.matches("\\d+\\.\\d+\\.\\d+\\.\\d+")) {
			return null;
		}
		try {
			InetAddress a = InetAddress.getByName(text);
			return a instanceof Inet4Address v4 ? v4 : null;
		} catch (IOException e) {
			return null;
		}
	}

	private static List<String> run(String... command) throws IOException {
		Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
		List<String> lines = new ArrayList<>();
		try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
			String line;
			while ((line = r.readLine()) != null && lines.size() < 400) {
				lines.add(line);
			}
		} finally {
			try {
				if (!p.waitFor(3, TimeUnit.SECONDS)) {
					p.destroyForcibly();
				}
			} catch (InterruptedException e) {
				p.destroyForcibly();
				Thread.currentThread().interrupt();
			}
		}
		return lines;
	}

	/** {@code a} as a friend types it: an IPv4 address as is, an IPv6 one in brackets; with {@code :port} unless 25565. */
	public static String display(InetAddress a, int port) {
		String host = a instanceof Inet6Address ? "[" + compact((Inet6Address) a) + "]" : a.getHostAddress();
		return port == 25565 ? host : host + ":" + port;
	}

	/** An IPv6 address in its short form (the longest run of zero groups as ::), without a zone. */
	static String compact(Inet6Address a) {
		byte[] b = a.getAddress();
		int[] g = new int[8];
		for (int i = 0; i < 8; i++) {
			g[i] = (b[2 * i] & 0xFF) << 8 | b[2 * i + 1] & 0xFF;
		}
		int bestStart = -1;
		int bestLen = 0;
		for (int i = 0; i < 8;) {
			if (g[i] != 0) {
				i++;
				continue;
			}
			int j = i;
			while (j < 8 && g[j] == 0) {
				j++;
			}
			if (j - i > bestLen && j - i >= 2) {
				bestStart = i;
				bestLen = j - i;
			}
			i = j;
		}
		StringBuilder s = new StringBuilder();
		for (int i = 0; i < 8; i++) {
			if (i == bestStart) {
				s.append(i == 0 ? "::" : ":");
				i += bestLen - 1;
				continue;
			}
			s.append(Integer.toHexString(g[i]));
			if (i < 7) {
				s.append(':');
			}
		}
		return s.toString();
	}
}
