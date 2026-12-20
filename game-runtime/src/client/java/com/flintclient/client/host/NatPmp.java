package com.flintclient.client.host;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.security.SecureRandom;
import java.util.Arrays;
import org.jspecify.annotations.Nullable;

/**
 * Port mapping by PCP (RFC 6887) and its predecessor NAT-PMP (RFC 6886): the router's own protocols on UDP 5351, which Apple
 * AirPort, AVM Fritz!Box, OpenWrt (miniupnpd), pfSense, OPNsense and many others answer when UPnP is off or absent. Only
 * the router is spoken to. Worker threads.
 */
public final class NatPmp {
	public static final int PORT = 5351;
	private static final SecureRandom RANDOM = new SecureRandom();

	/** A mapping the router granted: its public address (when it said), the public port, and how long it lasts. */
	public record Granted(@Nullable InetAddress external, int externalPort, int lifetimeSeconds, byte @Nullable [] nonce) {
	}

	private NatPmp() {
	}

	// ---------- PCP (version 2) ----------

	/**
	 * A PCP MAP of TCP {@code internalPort} (asking for {@code suggestedPort} outside) for {@code lifetime} seconds, from
	 * {@code local}; with {@code nonce} (the one a mapping was made with) to renew or, at lifetime 0, delete it. Null when the
	 * router doesn't speak PCP or refused.
	 */
	public static @Nullable Granted pcpMap(Inet4Address router, Inet4Address local, boolean udp, int internalPort, int suggestedPort, int lifetime,
		byte @Nullable [] nonce) {
		byte[] n = nonce != null ? nonce : new byte[12];
		if (nonce == null) {
			RANDOM.nextBytes(n);
		}
		byte[] req = pcpRequest(local, udp, internalPort, suggestedPort, lifetime, n);
		byte[] reply = exchange(router, req, 60);
		return reply == null ? null : pcpParse(reply, n);
	}

	static byte[] pcpRequest(Inet4Address local, boolean udp, int internalPort, int suggestedPort, int lifetime, byte[] nonce) {
		byte[] r = new byte[60];
		r[0] = 2;
		r[1] = 1;
		putInt(r, 4, lifetime);
		mapped(r, 8, local.getAddress());
		System.arraycopy(nonce, 0, r, 24, 12);
		r[36] = (byte) (udp ? 17 : 6);
		r[40] = (byte) (internalPort >> 8);
		r[41] = (byte) internalPort;
		r[42] = (byte) (suggestedPort >> 8);
		r[43] = (byte) suggestedPort;
		// The suggested external address: any IPv4 (::ffff:0.0.0.0).
		mapped(r, 44, new byte[4]);
		return r;
	}

	/** A PCP MAP success response to {@code nonce}, or null (pure, for tests). */
	static @Nullable Granted pcpParse(byte[] p, byte[] nonce) {
		if (p.length < 60 || p[0] != 2 || (p[1] & 0xFF) != 0x81 || p[3] != 0 || !Arrays.equals(Arrays.copyOfRange(p, 24, 36), nonce)) {
			return null;
		}
		int lifetime = readInt(p, 4);
		int port = (p[42] & 0xFF) << 8 | p[43] & 0xFF;
		InetAddress external = null;
		try {
			byte[] a = Arrays.copyOfRange(p, 44, 60);
			boolean v4 = true;
			for (int i = 0; i < 10; i++) {
				v4 &= a[i] == 0;
			}
			v4 &= a[10] == (byte) 0xFF && a[11] == (byte) 0xFF;
			external = InetAddress.getByAddress(v4 ? Arrays.copyOfRange(a, 12, 16) : a);
		} catch (IOException e) {
			external = null;
		}
		return new Granted(external, port, lifetime, nonce);
	}

	// ---------- NAT-PMP (version 0) ----------

	/** The router's public address by NAT-PMP, or null. */
	public static @Nullable InetAddress natPmpExternal(Inet4Address router) {
		byte[] reply = exchange(router, new byte[] {0, 0}, 12);
		if (reply == null || reply.length < 12 || reply[0] != 0 || (reply[1] & 0xFF) != 128 || reply[2] != 0 || reply[3] != 0) {
			return null;
		}
		try {
			return InetAddress.getByAddress(Arrays.copyOfRange(reply, 8, 12));
		} catch (IOException e) {
			return null;
		}
	}

	/** A NAT-PMP TCP mapping (lifetime 0 with suggested port 0 deletes it), or null. */
	public static @Nullable Granted natPmpMap(Inet4Address router, boolean udp, int internalPort, int suggestedPort, int lifetime) {
		byte[] r = new byte[12];
		r[1] = (byte) (udp ? 1 : 2);
		r[4] = (byte) (internalPort >> 8);
		r[5] = (byte) internalPort;
		r[6] = (byte) (suggestedPort >> 8);
		r[7] = (byte) suggestedPort;
		putInt(r, 8, lifetime);
		byte[] reply = exchange(router, r, 16);
		return reply == null ? null : natPmpParse(reply);
	}

	static @Nullable Granted natPmpParse(byte[] p) {
		if (p.length < 16 || p[0] != 0 || (p[1] & 0xFF) != 130 && (p[1] & 0xFF) != 129 || p[2] != 0 || p[3] != 0) {
			return null;
		}
		int port = (p[10] & 0xFF) << 8 | p[11] & 0xFF;
		return new Granted(null, port, readInt(p, 12), null);
	}

	// ---------- the exchange ----------

	/** Sends {@code request} to the router's port 5351 and waits for an answer (250 ms, then 500 and 1000: under 2 s). */
	private static byte @Nullable [] exchange(Inet4Address router, byte[] request, int expect) {
		try (DatagramSocket socket = new DatagramSocket()) {
			socket.connect(new InetSocketAddress(router, PORT));
			byte[] buffer = new byte[1100];
			for (int wait : new int[] {250, 500, 1000}) {
				socket.send(new DatagramPacket(request, request.length));
				socket.setSoTimeout(wait);
				try {
					DatagramPacket in = new DatagramPacket(buffer, buffer.length);
					socket.receive(in);
					if (in.getLength() >= Math.min(expect, 4)) {
						return Arrays.copyOf(in.getData(), in.getLength());
					}
				} catch (SocketTimeoutException next) {
					// Again, waiting longer.
				}
			}
		} catch (IOException | RuntimeException e) {
			// An ICMP "port unreachable" (no such service) ends up here.
		}
		return null;
	}

	private static void mapped(byte[] r, int at, byte[] v4) {
		r[at + 10] = (byte) 0xFF;
		r[at + 11] = (byte) 0xFF;
		System.arraycopy(v4, 0, r, at + 12, 4);
	}

	private static void putInt(byte[] r, int at, int v) {
		r[at] = (byte) (v >>> 24);
		r[at + 1] = (byte) (v >>> 16);
		r[at + 2] = (byte) (v >>> 8);
		r[at + 3] = (byte) v;
	}

	private static int readInt(byte[] p, int at) {
		return (p[at] & 0xFF) << 24 | (p[at + 1] & 0xFF) << 16 | (p[at + 2] & 0xFF) << 8 | p[at + 3] & 0xFF;
	}
}
