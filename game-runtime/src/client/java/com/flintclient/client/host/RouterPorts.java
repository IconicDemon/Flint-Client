package com.flintclient.client.host;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * The ports Host with friends opens on the home router, the zero-cost way: UPnP IGD first (most home routers), then PCP, then
 * NAT-PMP. Each mapping is leased for {@link #LEASE_SECONDS} and renewed while the world is hosted, so a crash leaves nothing
 * open for long; {@link #close} deletes them at once when hosting stops or the world closes. One TCP port for Minecraft, and the
 * UDP ports of mods that need one beside it (Simple Voice Chat). Worker threads.
 */
public final class RouterPorts {
	/** How long a mapping lasts unless renewed: 20 minutes (renewed every 8). */
	public static final int LEASE_SECONDS = 1200;
	static final long RENEW_MILLIS = 8 * 60 * 1000L;
	private static final String DESCRIPTION = "Flint Client world";
	/**
	 * Where mappings without a lease (routers that only keep them until deleted) are noted while they exist: a crash can't
	 * delete them, so the next hosting does. Null: not noted.
	 */
	private static volatile @Nullable Path notes;

	public enum Method {
		UPNP("UPnP"), PCP("PCP"), NAT_PMP("NAT-PMP");

		public final String words;

		Method(String words) {
			this.words = words;
		}
	}

	/** One opened port: TCP or UDP, inside and outside, and its PCP nonce. */
	private record Port(boolean udp, int internal, int external, byte @Nullable [] nonce) {
	}

	private final Method method;
	private final Upnp.@Nullable Gateway upnp;
	private final Inet4Address router;
	private final Inet4Address local;
	private final @Nullable InetAddress external;
	private final List<Port> ports = new ArrayList<>();
	/** Whether the router would only map until deleted (UPnP error 725): {@link #close} must delete them then. */
	private final boolean permanent;
	private long renewedAt = System.currentTimeMillis();
	private boolean closed;

	private RouterPorts(Method method, Upnp.@Nullable Gateway upnp, Inet4Address router, Inet4Address local, @Nullable InetAddress external,
		boolean permanent) {
		this.method = method;
		this.upnp = upnp;
		this.router = router;
		this.local = local;
		this.external = external;
		this.permanent = permanent;
	}

	/** Where to note lease-less mappings (the game's config folder); see {@link #notes}. */
	public static void notesAt(@Nullable Path file) {
		notes = file;
	}

	public Method method() {
		return method;
	}

	/** The router's internet address as it says (may be private or carrier NAT when another NAT is in front of it), or null. */
	public @Nullable InetAddress external() {
		return external;
	}

	/** The public TCP port Minecraft was given. */
	public int externalPort() {
		return ports.isEmpty() ? -1 : ports.get(0).external();
	}

	/** This computer's address on the home network. */
	public Inet4Address local() {
		return local;
	}

	/** UDP ports opened beside the game's (inside port numbers). */
	public List<Integer> udpPorts() {
		List<Integer> out = new ArrayList<>();
		for (Port p : ports) {
			if (p.udp()) {
				out.add(p.internal());
			}
		}
		return out;
	}

	/**
	 * Opens TCP {@code gamePort} (and {@code udpPorts}, same number outside) on the router by the first method that works; null
	 * when none does (UPnP, PCP and NAT-PMP all off or absent). {@code log} hears each step.
	 */
	public static @Nullable RouterPorts open(int gamePort, List<Integer> udpPorts, Consumer<String> log) {
		Upnp.Gateway g = Upnp.discover(2000);
		if (g != null) {
			log.accept("UPnP router found (" + g.service().replace("urn:schemas-upnp-org:service:", "") + ")");
			deleteLeftovers(g, log);
			RouterPorts opened = openUpnp(g, gamePort, udpPorts, log);
			if (opened != null) {
				return opened;
			}
		} else {
			log.accept("no UPnP router answered");
		}
		Inet4Address router = NetInfo.gateway();
		Inet4Address local = router == null ? null : NetInfo.localIpv4Toward(router);
		if (router == null || local == null) {
			log.accept("no router address for PCP / NAT-PMP");
			return null;
		}
		NatPmp.Granted pcp = NatPmp.pcpMap(router, local, false, gamePort, gamePort, LEASE_SECONDS, null);
		if (pcp != null && pcp.externalPort() > 0) {
			log.accept("PCP mapped TCP " + gamePort + " -> " + pcp.externalPort());
			RouterPorts out = new RouterPorts(Method.PCP, null, router, local, pcp.external(), false);
			out.ports.add(new Port(false, gamePort, pcp.externalPort(), pcp.nonce()));
			for (int udp : udpPorts) {
				NatPmp.Granted u = NatPmp.pcpMap(router, local, true, udp, udp, LEASE_SECONDS, null);
				if (u != null && u.externalPort() == udp) {
					out.ports.add(new Port(true, udp, udp, u.nonce()));
				}
			}
			return out;
		}
		NatPmp.Granted pmp = NatPmp.natPmpMap(router, false, gamePort, gamePort, LEASE_SECONDS);
		if (pmp != null && pmp.externalPort() > 0) {
			log.accept("NAT-PMP mapped TCP " + gamePort + " -> " + pmp.externalPort());
			RouterPorts out = new RouterPorts(Method.NAT_PMP, null, router, local, NatPmp.natPmpExternal(router), false);
			out.ports.add(new Port(false, gamePort, pmp.externalPort(), null));
			for (int udp : udpPorts) {
				NatPmp.Granted u = NatPmp.natPmpMap(router, true, udp, udp, LEASE_SECONDS);
				if (u != null && u.externalPort() == udp) {
					out.ports.add(new Port(true, udp, udp, null));
				}
			}
			return out;
		}
		log.accept("PCP and NAT-PMP didn't answer");
		return null;
	}

	private static @Nullable RouterPorts openUpnp(Upnp.Gateway g, int gamePort, List<Integer> udpPorts, Consumer<String> log) {
		boolean permanent = false;
		// The game's own port outside too when it is free there, else a few others.
		List<Integer> tries = new ArrayList<>();
		tries.add(gamePort);
		for (int i = 0; i < 4; i++) {
			tries.add(ThreadLocalRandom.current().nextInt(30000, 60000));
		}
		int mapped = -1;
		for (int external : tries) {
			String holder = Upnp.mappedTo(g, false, external);
			if (holder != null && !holder.equals(g.local().getHostAddress())) {
				log.accept("UPnP port " + external + " is taken by another device");
				continue;
			}
			try {
				Upnp.addMapping(g, false, external, gamePort, permanent ? 0 : LEASE_SECONDS, DESCRIPTION);
				mapped = external;
				break;
			} catch (Upnp.UpnpException e) {
				if (!permanent && (e.code == 725 || e.code == 402 || e.code == 501)) {
					// Only permanent mappings (or no lease argument understood): one until deleted, which close() does.
					permanent = true;
					try {
						Upnp.addMapping(g, false, external, gamePort, 0, DESCRIPTION);
						mapped = external;
						break;
					} catch (java.io.IOException again) {
						log.accept("UPnP refused a permanent mapping: " + again.getMessage());
						if (!(again instanceof Upnp.UpnpException u) || u.code != 718) {
							return null;
						}
					}
				} else if (e.code == 718 || e.code == 724) {
					log.accept("UPnP: " + e.getMessage());
				} else {
					log.accept("UPnP refused: " + e.getMessage());
					return null;
				}
			} catch (java.io.IOException e) {
				log.accept("UPnP didn't answer: " + e.getMessage());
				return null;
			}
		}
		if (mapped < 0) {
			return null;
		}
		InetAddress external = Upnp.externalAddress(g);
		RouterPorts out = new RouterPorts(Method.UPNP, g, g.router(), g.local(), external, permanent);
		out.ports.add(new Port(false, gamePort, mapped, null));
		log.accept("UPnP mapped TCP " + mapped + " -> " + gamePort + (permanent ? " (until deleted)" : " (lease " + LEASE_SECONDS + " s)"));
		if (permanent) {
			out.note();
		}
		for (int udp : udpPorts) {
			try {
				String holder = Upnp.mappedTo(g, true, udp);
				if (holder != null && !holder.equals(g.local().getHostAddress())) {
					continue;
				}
				Upnp.addMapping(g, true, udp, udp, permanent ? 0 : LEASE_SECONDS, DESCRIPTION);
				out.ports.add(new Port(true, udp, udp, null));
				log.accept("UPnP mapped UDP " + udp + " (voice)");
				if (permanent) {
					out.note();
				}
			} catch (java.io.IOException e) {
				log.accept("UPnP: no UDP " + udp + ": " + e.getMessage());
			}
		}
		return out;
	}

	/** Renews the leases when due (every 8 minutes); false when the router no longer keeps the game's port. */
	public synchronized boolean renewIfDue() {
		if (closed || permanent || System.currentTimeMillis() - renewedAt < RENEW_MILLIS) {
			return true;
		}
		renewedAt = System.currentTimeMillis();
		boolean ok = true;
		for (Port p : ports) {
			boolean done = switch (method) {
				case UPNP -> {
					try {
						Upnp.addMapping(upnp, p.udp(), p.external(), p.internal(), LEASE_SECONDS, DESCRIPTION);
						yield true;
					} catch (java.io.IOException e) {
						yield false;
					}
				}
				case PCP -> NatPmp.pcpMap(router, local, p.udp(), p.internal(), p.external(), LEASE_SECONDS, p.nonce()) != null;
				case NAT_PMP -> NatPmp.natPmpMap(router, p.udp(), p.internal(), p.external(), LEASE_SECONDS) != null;
			};
			if (!p.udp()) {
				ok &= done;
			}
		}
		return ok;
	}

	/** Deletes every mapping now (each answer within about 2 s); safe to call twice. True when the router confirmed each. */
	public synchronized boolean close() {
		if (closed) {
			return true;
		}
		closed = true;
		boolean all = true;
		for (Port p : ports) {
			boolean done = switch (method) {
				case UPNP -> Upnp.deleteMapping(upnp, p.udp(), p.external());
				case PCP -> NatPmp.pcpMap(router, local, p.udp(), p.internal(), 0, 0, p.nonce()) != null;
				case NAT_PMP -> NatPmp.natPmpMap(router, p.udp(), p.internal(), 0, 0) != null;
			};
			all &= done;
		}
		if (permanent && all) {
			forget();
		}
		return all;
	}

	// ---------- lease-less mappings, noted until deleted ----------

	/** Notes this session's mappings (lease-less UPnP ones): one line each, "tcp|udp EXTERNAL CONTROL-URL SERVICE". */
	private void note() {
		Path file = notes;
		if (file == null || upnp == null) {
			return;
		}
		StringBuilder text = new StringBuilder();
		for (Port p : ports) {
			text.append(p.udp() ? "udp " : "tcp ").append(p.external()).append(' ').append(upnp.control()).append(' ').append(upnp.service()).append('\n');
		}
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, text.toString(), StandardCharsets.UTF_8);
		} catch (IOException | RuntimeException e) {
			// Not noted: such a mapping then stays until the router restarts.
		}
	}

	private static void forget() {
		Path file = notes;
		if (file != null) {
			try {
				Files.deleteIfExists(file);
			} catch (IOException | RuntimeException e) {
				// Deleted next time.
			}
		}
	}

	/** Deletes the mappings a crashed session left on this router (lease-less ones only; leased ones lapse by themselves). */
	static void deleteLeftovers(Upnp.Gateway g, Consumer<String> log) {
		Path file = notes;
		if (file == null || !Files.isRegularFile(file)) {
			return;
		}
		boolean all = true;
		try {
			for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
				String[] f = line.trim().split(" ");
				if (f.length != 4 || !f[2].equals(g.control().toString())) {
					all &= f.length != 4;
					continue;
				}
				Upnp.Gateway at = new Upnp.Gateway(URI.create(f[2]).toURL(), f[3], g.router(), g.local());
				boolean gone = Upnp.deleteMapping(at, f[0].equals("udp"), Integer.parseInt(f[1]));
				log.accept("UPnP: a mapping left by a crash, " + f[0].toUpperCase(java.util.Locale.ROOT) + " " + f[1] + (gone ? ", deleted" : ", not deleted"));
			}
		} catch (IOException | RuntimeException e) {
			return;
		}
		if (all) {
			forget();
		}
	}

	public synchronized boolean closed() {
		return closed;
	}
}
