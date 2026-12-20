package com.flintclient.client.host;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * A Minecraft server list ping (the status handshake every version since 1.7 answers, 1.8.9 included): whether a world answers
 * at an address, and its round trip. Host with friends uses it to check its own address, and the QA tours to measure the
 * latency a route adds. Worker threads.
 */
public final class McPing {
	private McPing() {
	}

	/** The round trip of one status ping to {@code host}:{@code port} in microseconds, or -1 when nothing answered. */
	public static long roundTripMicros(String host, int port, int timeoutMs) {
		try (Socket s = new Socket()) {
			s.setTcpNoDelay(true);
			s.connect(new InetSocketAddress(host, port), timeoutMs);
			s.setSoTimeout(timeoutMs);
			DataOutputStream out = new DataOutputStream(s.getOutputStream());
			DataInputStream in = new DataInputStream(s.getInputStream());
			ByteArrayOutputStream hs = new ByteArrayOutputStream();
			DataOutputStream h = new DataOutputStream(hs);
			h.writeByte(0x00);
			varInt(h, 47);
			byte[] name = host.getBytes(StandardCharsets.UTF_8);
			varInt(h, name.length);
			h.write(name);
			h.writeShort(port);
			varInt(h, 1);
			varInt(out, hs.size());
			out.write(hs.toByteArray());
			out.writeByte(1);
			out.writeByte(0x00);
			out.flush();
			int length = readVarInt(in);
			if (length <= 0 || length > 1 << 21) {
				return -1;
			}
			in.readFully(new byte[length]);
			long start = System.nanoTime();
			out.writeByte(9);
			out.writeByte(0x01);
			out.writeLong(start);
			out.flush();
			int pong = readVarInt(in);
			if (pong != 9 || in.readByte() != 0x01) {
				return -1;
			}
			in.readLong();
			return (System.nanoTime() - start) / 1000;
		} catch (IOException | RuntimeException e) {
			return -1;
		}
	}

	/**
	 * {@code count} pings to {@code address} ("host:port", "[v6]:port" or a host for 25565): "median 412 us, min 380 us of 10"
	 * (for QA: {@code call com.flintclient.client.host.McPing.measure 127.0.0.1:25565 10}), or why it failed.
	 */
	public static String measure(String address, int count) {
		String host = address;
		int port = 25565;
		int colon = address.lastIndexOf(':');
		if (address.startsWith("[")) {
			int end = address.indexOf(']');
			host = address.substring(1, end);
			port = end + 1 < address.length() && address.charAt(end + 1) == ':' ? Integer.parseInt(address.substring(end + 2)) : 25565;
		} else if (colon > 0) {
			host = address.substring(0, colon);
			port = Integer.parseInt(address.substring(colon + 1));
		}
		List<Long> samples = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			long t = roundTripMicros(host, port, 3000);
			if (t >= 0) {
				samples.add(t);
			}
		}
		if (samples.isEmpty()) {
			return "no answer from " + address;
		}
		Collections.sort(samples);
		return String.format(Locale.ROOT, "median %d us, min %d us, max %d us of %d", samples.get(samples.size() / 2), samples.get(0),
			samples.get(samples.size() - 1), samples.size());
	}

	private static void varInt(DataOutputStream out, int value) throws IOException {
		while ((value & ~0x7F) != 0) {
			out.writeByte(value & 0x7F | 0x80);
			value >>>= 7;
		}
		out.writeByte(value);
	}

	private static int readVarInt(DataInputStream in) throws IOException {
		int value = 0;
		for (int i = 0; i < 5; i++) {
			byte b = in.readByte();
			value |= (b & 0x7F) << 7 * i;
			if ((b & 0x80) == 0) {
				return value;
			}
		}
		throw new IOException("VarInt too long");
	}
}
