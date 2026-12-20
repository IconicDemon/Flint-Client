package com.flintclient.client.host;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.StandardSocketOptions;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * UPnP Internet Gateway Device port mapping (UPnP Forum IGD v1/v2, WANIPConnection and WANPPPConnection): the way most home
 * routers let a program open a port for itself, as game consoles do. Found by SSDP on the local network (239.255.255.250:1900),
 * then SOAP over HTTP to the router only; nothing leaves the home network. A mapping is leased (renewed while the world is
 * hosted) and deleted when hosting stops. Worker threads.
 */
public final class Upnp {
	private static final String[] TARGETS = {
		"urn:schemas-upnp-org:device:InternetGatewayDevice:1",
		"urn:schemas-upnp-org:device:InternetGatewayDevice:2",
		"urn:schemas-upnp-org:service:WANIPConnection:1",
		"urn:schemas-upnp-org:service:WANIPConnection:2",
		"urn:schemas-upnp-org:service:WANPPPConnection:1",
	};
	private static final int HTTP_TIMEOUT_MS = 2500;

	/** A router's port-mapping service: its control URL and service type, and this computer's address toward it. */
	public record Gateway(URL control, String service, Inet4Address router, Inet4Address local) {
	}

	/** A failed SOAP action: UPnP's error code (718 the port is taken, 725 only permanent leases...), or -1. */
	public static final class UpnpException extends IOException {
		public final int code;

		UpnpException(int code, String message) {
			super(message);
			this.code = code;
		}
	}

	private Upnp() {
	}

	/** The first router answering SSDP with a port-mapping service, or null (none within {@code waitMs}). */
	public static @Nullable Gateway discover(int waitMs) {
		Set<String> locations = new LinkedHashSet<>();
		// From the address that leads to the router, out of its network adapter: a computer with a VPN, a virtual machine's
		// adapter or a second network would otherwise send the search where no router hears it.
		Inet4Address router = NetInfo.gateway();
		Inet4Address local = router == null ? null : NetInfo.localIpv4Toward(router);
		try (DatagramSocket socket = new DatagramSocket(new InetSocketAddress(local, 0))) {
			if (local != null) {
				try {
					NetworkInterface adapter = NetworkInterface.getByInetAddress(local);
					if (adapter != null) {
						socket.setOption(StandardSocketOptions.IP_MULTICAST_IF, adapter);
					}
				} catch (IOException | RuntimeException e) {
					// The system's choice of adapter, then.
				}
			}
			InetSocketAddress group = new InetSocketAddress(InetAddress.getByName("239.255.255.250"), 1900);
			// Many routers also answer a search sent straight to them.
			InetSocketAddress direct = router == null ? null : new InetSocketAddress(router, 1900);
			long end = System.currentTimeMillis() + waitMs;
			long resendAt = System.currentTimeMillis() + waitMs / 3;
			sendSearches(socket, group, direct);
			byte[] buffer = new byte[2048];
			while (true) {
				long now = System.currentTimeMillis();
				if (now >= end) {
					break;
				}
				if (now >= resendAt && locations.isEmpty()) {
					sendSearches(socket, group, direct);
					resendAt = end;
				}
				socket.setSoTimeout((int) Math.max(50, Math.min(end, resendAt) - now));
				try {
					DatagramPacket in = new DatagramPacket(buffer, buffer.length);
					socket.receive(in);
					String location = header(new String(in.getData(), 0, in.getLength(), StandardCharsets.ISO_8859_1), "location");
					if (location != null && locations.add(location)) {
						Gateway found = gateway(location);
						if (found != null) {
							return found;
						}
					}
				} catch (SocketTimeoutException tick) {
					// Look at the clock again.
				}
			}
		} catch (IOException | RuntimeException e) {
			return null;
		}
		return null;
	}

	private static void sendSearches(DatagramSocket socket, InetSocketAddress group, @Nullable InetSocketAddress direct) throws IOException {
		for (String target : TARGETS) {
			byte[] m = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: " + target + "\r\n\r\n")
				.getBytes(StandardCharsets.US_ASCII);
			socket.send(new DatagramPacket(m, m.length, group));
			if (direct != null) {
				try {
					socket.send(new DatagramPacket(m, m.length, direct));
				} catch (IOException e) {
					// The multicast search still went.
				}
			}
		}
	}

	/** An HTTP-style header of an SSDP answer, by name, any case (pure, for tests). */
	static @Nullable String header(String message, String name) {
		for (String line : message.split("\r?\n")) {
			int colon = line.indexOf(':');
			if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase(name)) {
				return line.substring(colon + 1).trim();
			}
		}
		return null;
	}

	private static @Nullable Gateway gateway(String location) {
		try {
			URL url = URI.create(location).toURL();
			String xml = get(url);
			String[] service = controlOf(xml);
			if (service == null) {
				return null;
			}
			String base = tag(xml, "URLBase");
			URL control = URI.create(base != null && !base.isBlank() ? base.trim() : location).resolve(service[1].trim()).toURL();
			InetAddress router = InetAddress.getByName(url.getHost());
			if (!(router instanceof Inet4Address router4)) {
				return null;
			}
			Inet4Address local = NetInfo.localIpv4Toward(router4);
			return local == null ? null : new Gateway(control, service[0], router4, local);
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	private static final Pattern SERVICE = Pattern.compile("<service>(.*?)</service>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

	/** The WAN connection service of a device description: {type, controlURL}, WANIPConnection first (pure, for tests). */
	static String @Nullable [] controlOf(String xml) {
		String[] ppp = null;
		Matcher m = SERVICE.matcher(xml);
		while (m.find()) {
			String block = m.group(1);
			String type = tag(block, "serviceType");
			String control = tag(block, "controlURL");
			if (type == null || control == null) {
				continue;
			}
			type = type.trim();
			if (type.startsWith("urn:schemas-upnp-org:service:WANIPConnection:")) {
				return new String[] {type, control};
			}
			if (type.startsWith("urn:schemas-upnp-org:service:WANPPPConnection:") && ppp == null) {
				ppp = new String[] {type, control};
			}
		}
		return ppp;
	}

	static @Nullable String tag(String xml, String name) {
		Matcher m = Pattern.compile("<(?:\\w+:)?" + name + "(?:\\s[^>]*)?>(.*?)</(?:\\w+:)?" + name + ">", Pattern.DOTALL | Pattern.CASE_INSENSITIVE).matcher(xml);
		return m.find() ? m.group(1).trim() : null;
	}

	// ---------- actions ----------

	/** The router's own internet address (GetExternalIPAddress), or null. */
	public static @Nullable InetAddress externalAddress(Gateway g) {
		try {
			String reply = soap(g, "GetExternalIPAddress", "");
			String ip = tag(reply, "NewExternalIPAddress");
			return ip == null || ip.isBlank() ? null : InetAddress.getByName(ip.trim());
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/**
	 * Maps TCP {@code externalPort} on the router to this computer's {@code internalPort} for {@code leaseSeconds} (0: until
	 * deleted). Throws {@link UpnpException} with the router's error code when it refuses.
	 */
	public static void addMapping(Gateway g, boolean udp, int externalPort, int internalPort, int leaseSeconds, String description) throws IOException {
		soap(g, "AddPortMapping", "<NewRemoteHost></NewRemoteHost>"
			+ "<NewExternalPort>" + externalPort + "</NewExternalPort>"
			+ "<NewProtocol>" + (udp ? "UDP" : "TCP") + "</NewProtocol>"
			+ "<NewInternalPort>" + internalPort + "</NewInternalPort>"
			+ "<NewInternalClient>" + g.local().getHostAddress() + "</NewInternalClient>"
			+ "<NewEnabled>1</NewEnabled>"
			+ "<NewPortMappingDescription>" + escape(description) + "</NewPortMappingDescription>"
			+ "<NewLeaseDuration>" + leaseSeconds + "</NewLeaseDuration>");
	}

	/** The internal client a TCP port on the router is mapped to (GetSpecificPortMappingEntry), or null when it isn't mapped. */
	public static @Nullable String mappedTo(Gateway g, boolean udp, int externalPort) {
		try {
			String reply = soap(g, "GetSpecificPortMappingEntry", "<NewRemoteHost></NewRemoteHost><NewExternalPort>" + externalPort
				+ "</NewExternalPort><NewProtocol>" + (udp ? "UDP" : "TCP") + "</NewProtocol>");
			return tag(reply, "NewInternalClient");
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/** Deletes the TCP mapping of {@code externalPort}; false when the router refused or didn't answer. */
	public static boolean deleteMapping(Gateway g, boolean udp, int externalPort) {
		try {
			soap(g, "DeletePortMapping", "<NewRemoteHost></NewRemoteHost><NewExternalPort>" + externalPort + "</NewExternalPort><NewProtocol>" + (udp ? "UDP" : "TCP") + "</NewProtocol>");
			return true;
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}

	private static String escape(String s) {
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	private static String soap(Gateway g, String action, String args) throws IOException {
		String body = "<?xml version=\"1.0\"?>\r\n<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">"
			+ "<s:Body><u:" + action + " xmlns:u=\"" + g.service() + "\">" + args + "</u:" + action + "></s:Body></s:Envelope>\r\n";
		HttpURLConnection http = (HttpURLConnection) g.control().openConnection(java.net.Proxy.NO_PROXY);
		http.setConnectTimeout(HTTP_TIMEOUT_MS);
		http.setReadTimeout(HTTP_TIMEOUT_MS);
		http.setRequestMethod("POST");
		http.setDoOutput(true);
		http.setUseCaches(false);
		http.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"");
		http.setRequestProperty("SOAPAction", "\"" + g.service() + "#" + action + "\"");
		http.setRequestProperty("Connection", "close");
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		http.setFixedLengthStreamingMode(bytes.length);
		try (OutputStream out = http.getOutputStream()) {
			out.write(bytes);
		}
		int status = http.getResponseCode();
		InputStream in = status >= 400 ? http.getErrorStream() : http.getInputStream();
		String reply = in == null ? "" : read(in);
		http.disconnect();
		if (status >= 300) {
			String code = tag(reply, "errorCode");
			String text = tag(reply, "errorDescription");
			int parsed = -1;
			try {
				parsed = code == null ? -1 : Integer.parseInt(code.trim());
			} catch (NumberFormatException e) {
				parsed = -1;
			}
			throw new UpnpException(parsed, action + " refused: HTTP " + status + (code != null ? " UPnP " + code : "") + (text != null ? " " + text : ""));
		}
		return reply;
	}

	private static String get(URL url) throws IOException {
		HttpURLConnection http = (HttpURLConnection) url.openConnection(java.net.Proxy.NO_PROXY);
		http.setConnectTimeout(HTTP_TIMEOUT_MS);
		http.setReadTimeout(HTTP_TIMEOUT_MS);
		http.setRequestProperty("Connection", "close");
		try (InputStream in = http.getInputStream()) {
			return read(in);
		} finally {
			http.disconnect();
		}
	}

	private static String read(InputStream in) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buf = new byte[4096];
		int n;
		while ((n = in.read(buf)) > 0 && out.size() < 256 * 1024) {
			out.write(buf, 0, n);
		}
		return out.toString(StandardCharsets.UTF_8);
	}
}
