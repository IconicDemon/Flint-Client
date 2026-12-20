package com.flintclient.client.host;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.security.SecureRandom;
import java.util.Arrays;
import org.jspecify.annotations.Nullable;

/**
 * The address the internet sees this computer at, asked of a public STUN server (RFC 8489 Binding request over UDP): Cloudflare's
 * {@code stun.cloudflare.com:3478}, which Cloudflare documents as free and unlimited
 * (developers.cloudflare.com/realtime/turn/faq). Host with friends compares it with the router's own address to tell a router
 * that is really on the internet from one behind carrier-grade NAT. Nothing but the request (20 bytes) is sent. Worker threads.
 */
public final class Stun {
	public static final String SERVER = "stun.cloudflare.com";
	public static final int PORT = 3478;
	private static final int MAGIC = 0x2112A442;
	private static final SecureRandom RANDOM = new SecureRandom();

	private Stun() {
	}

	/** This computer's public IPv4 address as Cloudflare's STUN server sees it, or null (no answer in about 1.5 s). */
	public static @Nullable InetAddress publicIpv4() {
		return ask(true);
	}

	/** This computer's public IPv6 address as seen from outside, or null without IPv6 internet. */
	public static @Nullable InetAddress publicIpv6() {
		return ask(false);
	}

	private static @Nullable InetAddress ask(boolean v4) {
		InetAddress server = null;
		try {
			for (InetAddress a : InetAddress.getAllByName(SERVER)) {
				if (v4 ? a instanceof Inet4Address : a instanceof Inet6Address) {
					server = a;
					break;
				}
			}
		} catch (IOException | RuntimeException e) {
			return null;
		}
		if (server == null) {
			return null;
		}
		try (DatagramSocket socket = new DatagramSocket()) {
			byte[] id = new byte[12];
			RANDOM.nextBytes(id);
			byte[] request = request(id);
			byte[] buffer = new byte[512];
			int[] waits = {500, 1000};
			for (int wait : waits) {
				socket.send(new DatagramPacket(request, request.length, new InetSocketAddress(server, PORT)));
				socket.setSoTimeout(wait);
				try {
					while (true) {
						DatagramPacket in = new DatagramPacket(buffer, buffer.length);
						socket.receive(in);
						InetSocketAddress mapped = parse(Arrays.copyOf(in.getData(), in.getLength()), id);
						if (mapped != null) {
							return mapped.getAddress();
						}
					}
				} catch (SocketTimeoutException next) {
					// Once more, waiting longer.
				}
			}
		} catch (IOException | RuntimeException e) {
			return null;
		}
		return null;
	}

	/** A Binding request with transaction id {@code id} (12 bytes). */
	static byte[] request(byte[] id) {
		byte[] r = new byte[20];
		r[1] = 0x01;
		r[4] = 0x21;
		r[5] = 0x12;
		r[6] = (byte) 0xA4;
		r[7] = 0x42;
		System.arraycopy(id, 0, r, 8, 12);
		return r;
	}

	/** The (XOR-)MAPPED-ADDRESS of a Binding success response to transaction {@code id}, or null (pure, for tests). */
	static @Nullable InetSocketAddress parse(byte[] p, byte[] id) {
		if (p.length < 20 || p[0] != 0x01 || p[1] != 0x01 || readInt(p, 4) != MAGIC || !Arrays.equals(Arrays.copyOfRange(p, 8, 20), id)) {
			return null;
		}
		int length = (p[2] & 0xFF) << 8 | p[3] & 0xFF;
		int end = Math.min(p.length, 20 + length);
		InetSocketAddress plain = null;
		for (int at = 20; at + 4 <= end;) {
			int type = (p[at] & 0xFF) << 8 | p[at + 1] & 0xFF;
			int len = (p[at + 2] & 0xFF) << 8 | p[at + 3] & 0xFF;
			int v = at + 4;
			if (v + len > end) {
				break;
			}
			if ((type == 0x0020 || type == 0x0001) && len >= 8) {
				int family = p[v + 1] & 0xFF;
				int port = (p[v + 2] & 0xFF) << 8 | p[v + 3] & 0xFF;
				byte[] addr = Arrays.copyOfRange(p, v + 4, v + 4 + (family == 0x02 ? 16 : 4));
				if (family == 0x02 && len < 20) {
					addr = null;
				}
				if (addr != null) {
					if (type == 0x0020) {
						port ^= MAGIC >>> 16;
						byte[] key = new byte[16];
						System.arraycopy(p, 4, key, 0, 16);
						for (int i = 0; i < addr.length; i++) {
							addr[i] ^= key[i];
						}
					}
					try {
						InetSocketAddress found = new InetSocketAddress(InetAddress.getByAddress(addr), port);
						if (type == 0x0020) {
							return found;
						}
						plain = found;
					} catch (IOException e) {
						// Malformed.
					}
				}
			}
			at = v + (len + 3 & ~3);
		}
		return plain;
	}

	private static int readInt(byte[] p, int at) {
		return (p[at] & 0xFF) << 24 | (p[at + 1] & 0xFF) << 16 | (p[at + 2] & 0xFF) << 8 | p[at + 3] & 0xFF;
	}
}
