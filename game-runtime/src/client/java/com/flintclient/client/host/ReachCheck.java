package com.flintclient.client.host;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import org.jspecify.annotations.Nullable;

/**
 * The hosted address tried from the internet, as a friend's Multiplayer list would: Flint's free check service (a Cloudflare
 * Worker, services/world-host) connects back to the address this request comes from, at the hosted port, and asks for the
 * world's status. Only the port is sent, and the service connects to no one but the caller, so it can't be pointed at anyone
 * else. The request goes over IPv4 for an IPv4 address (IPv6 for an IPv6 one), so the service sees the same address friends use.
 *
 * <p>Many home routers don't loop a connection to their own public address back in, so the computer can't try its address
 * itself; this answers "can friends reach it" (or "a firewall is blocking it") wherever the router is. Without the service
 * (not deployed yet, offline, a firewall in the way) {@link #ask} is null and the panel just doesn't claim either way.
 */
public final class ReachCheck {
	/** The check service; {@code -Dflint.host.check=URL} for a local one (tests). */
	public static final String ENDPOINT = "https://flint-world-host.dc2007.workers.dev/v1/probe";
	private static final int CONNECT_MILLIS = 4000;
	private static final int READ_MILLIS = 12000;
	private static final int MAX_RESPONSE = 32 * 1024;
	private static final Pattern REACHABLE = Pattern.compile("\"reachable\"\\s*:\\s*(true|false)");
	private static final Pattern IP = Pattern.compile("\"ip\"\\s*:\\s*\"([0-9A-Fa-f:.]{2,45})\"");
	private static final Pattern MS = Pattern.compile("\"ms\"\\s*:\\s*(\\d{1,6})");
	private static final Pattern REASON = Pattern.compile("\"reason\"\\s*:\\s*\"([a-z_]{1,32})\"");

	/**
	 * The service's answer: whether {@code seen}, the address it saw this request come from, answered at the port as a Minecraft
	 * world ({@code millis} its round trip from the service), and if not, why ("refused", "timeout", "not_minecraft").
	 */
	public record Answer(boolean reachable, String seen, long millis, String reason) {
	}

	private ReachCheck() {
	}

	static URI endpoint() {
		return URI.create(System.getProperty("flint.host.check", ENDPOINT));
	}

	/** The service's answer for this computer's {@code port}, over IPv6 when {@code ipv6}; null when it can't be asked. */
	public static @Nullable Answer ask(int port, boolean ipv6) {
		try {
			return ask(endpoint(), port, ipv6);
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	static @Nullable Answer ask(URI endpoint, int port, boolean ipv6) throws IOException {
		String host = endpoint.getHost();
		boolean tls = "https".equalsIgnoreCase(endpoint.getScheme());
		if (host == null || !tls && !"http".equalsIgnoreCase(endpoint.getScheme())) {
			return null;
		}
		int servicePort = endpoint.getPort() > 0 ? endpoint.getPort() : tls ? 443 : 80;
		InetAddress target = pick(InetAddress.getAllByName(host), ipv6);
		if (target == null) {
			return null;
		}
		try (Socket raw = new Socket(Proxy.NO_PROXY)) {
			raw.connect(new InetSocketAddress(target, servicePort), CONNECT_MILLIS);
			raw.setSoTimeout(READ_MILLIS);
			Socket s = raw;
			if (tls) {
				SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(raw, host, servicePort, true);
				SSLParameters params = ssl.getSSLParameters();
				params.setEndpointIdentificationAlgorithm("HTTPS");
				params.setServerNames(List.of(new SNIHostName(host)));
				ssl.setSSLParameters(params);
				ssl.startHandshake();
				s = ssl;
			}
			String path = (endpoint.getRawPath() == null || endpoint.getRawPath().isEmpty() ? "/" : endpoint.getRawPath()) + "?port=" + port;
			String request = "GET " + path + " HTTP/1.1\r\nHost: " + host + (endpoint.getPort() > 0 ? ":" + servicePort : "")
				+ "\r\nUser-Agent: Flint-Host-Check/1\r\nAccept: application/json\r\nConnection: close\r\n\r\n";
			OutputStream out = s.getOutputStream();
			out.write(request.getBytes(StandardCharsets.US_ASCII));
			out.flush();
			return parse(readAll(s.getInputStream()));
		}
	}

	/** The first address of the wanted family. */
	static @Nullable InetAddress pick(InetAddress[] all, boolean ipv6) {
		for (InetAddress a : all) {
			if (ipv6 ? a instanceof Inet6Address : a instanceof Inet4Address) {
				return a;
			}
		}
		return null;
	}

	private static byte[] readAll(InputStream in) throws IOException {
		ByteArrayOutputStream buf = new ByteArrayOutputStream();
		byte[] chunk = new byte[4096];
		for (int n; (n = in.read(chunk)) > 0;) {
			buf.write(chunk, 0, n);
			if (buf.size() > MAX_RESPONSE) {
				throw new IOException("response too long");
			}
		}
		return buf.toByteArray();
	}

	/** An HTTP response's answer: a 200 with the service's JSON, else null. */
	static @Nullable Answer parse(byte[] response) {
		String text = new String(response, StandardCharsets.ISO_8859_1);
		int split = text.indexOf("\r\n\r\n");
		if (split < 0 || !text.matches("(?s)HTTP/1\\.[01] 200\\b.*")) {
			return null;
		}
		String head = text.substring(0, split).toLowerCase(Locale.ROOT);
		String body = text.substring(split + 4);
		if (head.contains("\ntransfer-encoding: chunked")) {
			body = unchunk(body);
			if (body == null) {
				return null;
			}
		}
		body = new String(body.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
		Matcher reachable = REACHABLE.matcher(body);
		Matcher ip = IP.matcher(body);
		if (!reachable.find() || !ip.find()) {
			return null;
		}
		Matcher ms = MS.matcher(body);
		Matcher reason = REASON.matcher(body);
		return new Answer(Boolean.parseBoolean(reachable.group(1)), ip.group(1), ms.find() ? Long.parseLong(ms.group(1)) : -1,
			reason.find() ? reason.group(1) : "");
	}

	private static @Nullable String unchunk(String body) {
		StringBuilder out = new StringBuilder();
		int at = 0;
		while (true) {
			int eol = body.indexOf("\r\n", at);
			if (eol < 0) {
				return null;
			}
			String size = body.substring(at, eol).trim();
			int semi = size.indexOf(';');
			int n;
			try {
				n = Integer.parseInt(semi >= 0 ? size.substring(0, semi) : size, 16);
			} catch (NumberFormatException e) {
				return null;
			}
			if (n == 0) {
				return out.toString();
			}
			if (eol + 2 + n > body.length()) {
				return null;
			}
			out.append(body, eol + 2, eol + 2 + n);
			at = eol + 2 + n + 2;
		}
	}

	/** Whether {@code seen} (the service's text form) is {@code expected}. */
	static boolean same(String seen, InetAddress expected) {
		// Address literals only (never a name to look up).
		if (!seen.matches("\\d{1,3}(\\.\\d{1,3}){3}") && !seen.contains(":")) {
			return false;
		}
		try {
			return InetAddress.getByName(seen).equals(expected);
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}
}
