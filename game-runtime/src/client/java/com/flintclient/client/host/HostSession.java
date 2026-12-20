package com.flintclient.client.host;

import com.flintclient.client.FlintLog;
import com.flintclient.client.platform.WorldHost;
import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;

/**
 * Host with friends: the player's own single-player world opened to friends over the internet in one click, at an address
 * they paste into Multiplayer from any client (vanilla included), at no cost to anyone and with no relay in between.
 *
 * <p>How: Minecraft opens the world on a port (as Open to LAN does, online-mode authentication on, guests without commands);
 * then the home router is asked to forward that port for a while (UPnP IGD, else PCP, else NAT-PMP: {@link RouterPorts}), and
 * Cloudflare's free STUN server tells whether the router's address is really the internet's (not carrier-grade NAT). Friends
 * connect straight to the host: no hop is added. Without a usable IPv4 route, a global IPv6 address is offered; without either,
 * the world stays open on the home network and the panel says why and what would fix it.
 *
 * <p>It ends by itself: when the host stops, leaves the world or the game closes, the world is closed to others and the router's
 * mappings are deleted (they would lapse within {@link RouterPorts#LEASE_SECONDS} anyway). Friends-only sends away anyone who
 * isn't the host's Flint friend. One session at a time. The panel ({@code control.rshift.FlintHostScreen}) reads it every frame.
 */
public final class HostSession {
	public enum Phase {
		/** Not hosting. */
		IDLE,
		/** The world is open; the router and the address are being worked out (a few seconds). */
		OPENING,
		/** Hosting: {@link #address} works for friends (or, at {@link Route#LAN}, only on the home network). */
		LIVE,
		/** Hosting ended: {@link #ended} says why. */
		ENDED
	}

	/** How friends reach the world. */
	public enum Route {
		NONE, IPV4, IPV6, LAN
	}

	/** Whether friends outside can reach the address, as last tried. */
	public enum Reach {
		/** Not tried (or it couldn't be: the check service wasn't available and the router doesn't loop back). */
		UNKNOWN,
		/** Being tried from the internet now. */
		CHECKING,
		/** It answered as a Minecraft world ({@link #reachFromInternet()}: tried from the internet, else from inside). */
		OPEN,
		/** The internet couldn't reach it: a firewall (this computer's, or the router's) is in the way. */
		BLOCKED
	}

	/** A player in the hosted world, since {@code joinedAt} (ms). */
	public record Guest(String name, String id, long joinedAt) {
	}

	private static final HostSession INSTANCE = new HostSession();
	private static final String STOPPED = "The host stopped sharing this world.";
	private static final String FRIENDS_ONLY = "This world is open to the host's Flint friends only.";
	private static final String REMOVED = "The host removed you from this world.";
	/** While the internet can't reach the address, it is tried again this often (the player may allow Java in a firewall). */
	private static final long RECHECK_MILLIS = 20_000;
	private static final int RECHECKS = 9;

	public static HostSession get() {
		return INSTANCE;
	}

	private volatile Phase phase = Phase.IDLE;
	private volatile Route route = Route.NONE;
	private volatile @Nullable String address;
	private volatile @Nullable String alternate;
	private volatile @Nullable String local;
	private volatile String status = "";
	private volatile @Nullable String problem;
	private volatile @Nullable String method;
	private volatile boolean verified;
	private volatile Reach reach = Reach.UNKNOWN;
	private volatile boolean reachFromInternet;
	/** The internet check was tried and couldn't be made (no service, offline, or it saw another address). */
	private volatile boolean checkUnavailable;
	private volatile @Nullable InetAddress publicIpv4;
	private volatile Set<String> removed = Set.of();
	private volatile @Nullable String ended;
	private volatile long startedAt;
	private volatile boolean friendsOnly;
	private volatile Set<String> friends = Set.of();
	/** QA ONLY: with sign-in checks off for the QA's bots, the only names that may join; null in every real game. */
	private volatile @Nullable Set<String> qaGuests;
	private volatile List<Guest> guests = List.of();
	private volatile boolean voice;
	private volatile int port = -1;
	private volatile @Nullable Object world;
	private volatile boolean stopping;
	/** Which session is current: each start makes a new one, so a worker from a session stopped a moment ago stands down. */
	private final AtomicInteger generation = new AtomicInteger();
	private @Nullable Thread worker;
	/** The current session's router ports, for the shutdown hook (each worker closes its own). */
	private @Nullable RouterPorts ports;
	private boolean hooked;

	private HostSession() {
	}

	// ---------- what the panel shows ----------

	public Phase phase() {
		return phase;
	}

	public Route route() {
		return route;
	}

	/** What friends paste into Multiplayer (Direct Connection or Add Server), or null while unknown. */
	public @Nullable String address() {
		return address;
	}

	/** A second address (IPv6 beside IPv4, or IPv4 beside IPv6), or null. */
	public @Nullable String alternate() {
		return alternate;
	}

	/** The address on the home network. */
	public @Nullable String localAddress() {
		return local;
	}

	/** One line on what is happening now. */
	public String status() {
		return status;
	}

	/** Why friends outside can't reach the world, and what would fix it; null when they can. */
	public @Nullable String problem() {
		return problem;
	}

	/** "UPnP", "PCP", "NAT-PMP" or "IPv6": how the way in was opened. */
	public @Nullable String method() {
		return method;
	}

	/** Whether the address answered as a Minecraft world from the router's side (routers that loop back only). */
	public boolean verified() {
		return verified;
	}

	/** Whether friends outside can reach the address, as last tried. */
	public Reach reach() {
		return reach;
	}

	/** Whether {@link Reach#OPEN} or {@link Reach#BLOCKED} was seen from the internet (Flint's check service), not from inside. */
	public boolean reachFromInternet() {
		return reachFromInternet;
	}

	/**
	 * Whether the last internet check couldn't be made: Flint's check service didn't answer (not deployed, offline, blocked) or
	 * saw another address. Hosting goes on; the panel says plainly that it couldn't check.
	 */
	public boolean checkUnavailable() {
		return checkUnavailable;
	}

	public @Nullable String ended() {
		return ended;
	}

	public long startedAt() {
		return startedAt;
	}

	public List<Guest> guests() {
		return guests;
	}

	public boolean friendsOnly() {
		return friendsOnly;
	}

	/** Whether Simple Voice Chat's port was opened beside the game's. */
	public boolean voice() {
		return voice;
	}

	/** Whether this session is for the world the player is in now (a finished one for another world reads as idle). */
	public boolean forThisWorld() {
		Object now = WorldHost.world();
		return now != null && now == world;
	}

	// ---------- the player's actions (render thread) ----------

	/** Opens the world and starts working out the address; nothing when already hosting it. */
	public synchronized void start() {
		if ((phase == Phase.OPENING || phase == Phase.LIVE) && forThisWorld()) {
			return;
		}
		if (!WorldHost.canHost()) {
			ended = "Open one of your own single-player worlds first.";
			phase = Phase.ENDED;
			return;
		}
		Object now = WorldHost.world();
		int open = WorldHost.openPort();
		if (open <= 0) {
			int qaAt = qaPort();
			open = WorldHost.open(qaAt > 0 ? qaAt : freePort());
		}
		if (open <= 0) {
			// The port was taken after all: one more, from the dynamic range.
			open = WorldHost.open(randomPort());
		}
		if (open <= 0) {
			world = now;
			ended = "Minecraft couldn't open this world to other players.";
			phase = Phase.ENDED;
			return;
		}
		boolean qa = qaOfflineBots();
		boolean secure = WorldHost.secure(qa);
		if (qa) {
			FlintLog.LOGGER.warn("Flint host: QA TEST ONLY - online-mode authentication is OFF so the QA's offline bots can join (flint.qa.hostNoAuth)");
		} else if (!secure) {
			FlintLog.LOGGER.warn("Flint host: online-mode authentication couldn't be turned on; closing the world again");
			WorldHost.close(STOPPED);
			world = now;
			ended = "This world couldn't require Microsoft sign-in, so it wasn't shared.";
			phase = Phase.ENDED;
			return;
		}
		// A new session: an older worker still finishing (stopped a moment ago) stands down from here on.
		int gen = generation.incrementAndGet();
		world = now;
		port = open;
		stopping = false;
		verified = false;
		reach = Reach.UNKNOWN;
		reachFromInternet = false;
		checkUnavailable = false;
		publicIpv4 = null;
		removed = Set.of();
		qaGuests = qa ? qaGuestNames() : null;
		address = null;
		alternate = null;
		problem = null;
		method = null;
		voice = false;
		ended = null;
		route = Route.NONE;
		guests = List.of();
		startedAt = System.currentTimeMillis();
		InetAddress lan = NetInfo.localIpv4();
		local = lan == null ? "127.0.0.1:" + open : NetInfo.display(lan, open);
		status = "Opening your world to the internet…";
		phase = Phase.OPENING;
		FlintLog.LOGGER.info("Flint host: world open on port {} (online mode {})", open, qa ? "off for QA" : "on");
		hookShutdown();
		Thread before = worker;
		Thread t = new Thread(() -> run(gen, before), "Flint world host");
		t.setDaemon(true);
		worker = t;
		t.start();
	}

	/** Whether session {@code gen} is still the one running: a stop, or a newer start, makes its worker stand down. */
	private boolean mine(int gen) {
		return !stopping && generation.get() == gen;
	}

	/** Stops hosting: friends leave, the world closes to others and the router forgets the port. */
	public synchronized void stop() {
		if (phase != Phase.OPENING && phase != Phase.LIVE) {
			return;
		}
		stopping = true;
		try {
			WorldHost.close(STOPPED);
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint host: couldn't close the world to others", e);
		}
		end("You stopped hosting. The address no longer works.");
		Thread t = worker;
		if (t != null) {
			t.interrupt();
		}
	}

	/** Friends only: anyone who isn't one of {@code friendIds} (Flint friends, ids without dashes) is sent away. */
	public void friendsOnly(boolean on, Set<String> friendIds) {
		friends = Set.copyOf(friendIds);
		friendsOnly = on;
		FlintLog.LOGGER.info("Flint host: friends only {} ({} friends)", on ? "on" : "off", friendIds.size());
	}

	/** Sends one guest away; they can't come back while this session lasts. */
	public void kick(String id) {
		java.util.HashSet<String> next = new java.util.HashSet<>(removed);
		next.add(id.toLowerCase(Locale.ROOT));
		removed = Set.copyOf(next);
		WorldHost.kick(id, REMOVED);
	}

	// ---------- the worker ----------

	private void run(int gen, @Nullable Thread before) {
		RouterPorts own = null;
		try {
			// A session stopped a moment ago may still be talking to the router: it closes its port first, so it can't delete the
			// mapping this one makes (same port, same router) after the fact.
			if (before != null && before.isAlive()) {
				before.interrupt();
				before.join(15_000);
			}
			if (!mine(gen)) {
				return;
			}
			own = open(gen);
			checkFromInternet(gen);
			int rechecks = RECHECKS;
			long nextCheck = System.currentTimeMillis() + RECHECK_MILLIS;
			while (mine(gen)) {
				if (WorldHost.world() != world) {
					endIfMine(gen, "Hosting ended when you left the world. The address no longer works.");
					break;
				}
				watchGuests(gen);
				if (reach == Reach.BLOCKED && rechecks > 0 && System.currentTimeMillis() >= nextCheck) {
					rechecks--;
					nextCheck = System.currentTimeMillis() + RECHECK_MILLIS;
					checkFromInternet(gen);
					synchronized (this) {
						if (mine(gen) && reach == Reach.BLOCKED && rechecks == 0) {
							problem = blockedWords(route, true);
						}
					}
				}
				if (own != null && !own.renewIfDue()) {
					FlintLog.LOGGER.warn("Flint host: the router stopped renewing the port");
				}
				TimeUnit.SECONDS.sleep(1);
			}
		} catch (InterruptedException e) {
			// Stopped.
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint host: hosting failed", e);
			synchronized (this) {
				if (mine(gen)) {
					problem = "Something went wrong while opening your world.";
				}
			}
		} finally {
			release(own);
		}
	}

	/** Opens the router's port and works out the address; returns the router ports this session keeps (closed by the caller). */
	private @Nullable RouterPorts open(int gen) {
		int game = port;
		CompletableFuture<InetAddress> stun4 = CompletableFuture.supplyAsync(Stun::publicIpv4);
		List<Integer> udp = new ArrayList<>();
		int voicePort = voicePort(game);
		if (voicePort > 0) {
			udp.add(voicePort);
		}
		RouterPorts.notesAt(configFile("flint-host-ports.txt"));
		RouterPorts opened = RouterPorts.open(game, udp, step -> FlintLog.LOGGER.info("Flint host: {}", step));
		synchronized (this) {
			if (!mine(gen)) {
				return opened;
			}
			ports = opened;
		}
		InetAddress pub4 = null;
		try {
			pub4 = stun4.get(3, TimeUnit.SECONDS);
		} catch (Exception e) {
			pub4 = null;
		}
		List<Inet6Address> v6 = NetInfo.globalIpv6();
		InetAddress seen6 = v6.isEmpty() ? null : Stun.publicIpv6();
		String v6Address = null;
		if (seen6 instanceof Inet6Address six && NetInfo.isGlobalIpv6(six)) {
			// A stable address of this computer when it has one (the outgoing one may be a short-lived privacy address).
			Inet6Address pick = v6.contains(six) ? six : v6.get(0);
			for (Inet6Address a : v6) {
				if (!a.equals(six)) {
					pick = a;
					break;
				}
			}
			v6Address = NetInfo.display(pick, game);
		}
		String v4Address = null;
		InetAddress v4 = null;
		String why = null;
		if (opened != null) {
			InetAddress external = opened.external() != null ? opened.external() : pub4;
			NetInfo.Kind kind = NetInfo.kind(external);
			if (kind == NetInfo.Kind.PUBLIC && (pub4 == null || pub4.equals(external))) {
				v4Address = NetInfo.display(external, opened.externalPort());
				v4 = external;
			} else {
				why = kind == NetInfo.Kind.CARRIER || pub4 != null && !pub4.equals(external)
					? "Your internet provider shares one public address between many homes (carrier-grade NAT), so friends can't reach your router from outside. Providers often give a public address on request; or a friend can host."
					: "Your router sits behind another router (often the provider's modem), so friends can't reach it from outside. Bridge mode on the modem fixes this; or a friend can host.";
				FlintLog.LOGGER.info("Flint host: the router's address is {} ({}), the internet sees {}: no IPv4 route", kind,
					external == null ? "unknown" : "known", pub4 == null ? "nothing" : NetInfo.kind(pub4));
				release(opened);
				opened = null;
			}
		} else {
			why = "Your router didn't let Flint open a port. Turning on UPnP in your router's settings fixes this.";
		}
		synchronized (this) {
			if (!mine(gen)) {
				return opened;
			}
			if (v4Address != null && opened != null) {
				route = Route.IPV4;
				address = v4Address;
				alternate = v6Address;
				publicIpv4 = v4;
				method = opened.method().words;
				voice = !opened.udpPorts().isEmpty();
				problem = null;
				status = "Friends can join at this address.";
			} else if (v6Address != null) {
				route = Route.IPV6;
				address = v6Address;
				method = "IPv6";
				problem = (why != null && why.contains("carrier-grade") ? "Your internet provider shares one public IPv4 address between many homes (carrier-grade NAT)." : "Your router sits behind another router.")
					+ " Friends whose internet has IPv6 can still join at this address.";
				status = "Friends with IPv6 can join at this address.";
			} else {
				route = Route.LAN;
				address = local;
				problem = why;
				status = "Only players on your home network can join for now.";
			}
			phase = Phase.LIVE;
		}
		FlintLog.LOGGER.info("Flint host: live by {} (route {}), voice port {}", method == null ? "home network only" : method, route,
			voice ? "open" : "not opened");
		qaWrite("host-address.txt", (address == null ? "" : address) + "\n" + (local == null ? "" : local) + "\n" + route + "\n");
		// Where the router loops a connection to its own public address back in, the address can be tried from here.
		if (v4Address != null) {
			long rtt = McPing.roundTripMicros(hostOf(v4Address), portOf(v4Address), 1500);
			synchronized (this) {
				if (mine(gen)) {
					verified = rtt >= 0;
					if (verified) {
						reach = Reach.OPEN;
					}
				}
			}
			FlintLog.LOGGER.info("Flint host: the address {} from inside ({})", rtt >= 0 ? "answered" : "can't be tried",
				rtt >= 0 ? rtt + " us" : "the router doesn't loop back; friends outside are unaffected");
		}
		return opened;
	}

	/**
	 * Asks Flint's check service whether the address answers from the internet ({@link ReachCheck}); without the service, or when
	 * it saw another address than the one friends use, nothing changes.
	 */
	private void checkFromInternet(int gen) {
		Route r = route;
		String a = address;
		Reach before;
		synchronized (this) {
			if (a == null || r != Route.IPV4 && r != Route.IPV6 || !mine(gen)) {
				return;
			}
			before = reach;
			if (before != Reach.OPEN && before != Reach.BLOCKED) {
				reach = Reach.CHECKING;
			}
		}
		ReachCheck.Answer answer = ReachCheck.ask(portOf(a), r == Route.IPV6);
		InetAddress v4 = publicIpv4;
		boolean ours = answer != null && (r == Route.IPV4 ? v4 != null && ReachCheck.same(answer.seen(), v4) : mine6(answer.seen()));
		synchronized (this) {
			if (!mine(gen) || route != r) {
				return;
			}
			if (answer == null || !ours) {
				FlintLog.LOGGER.info("Flint host: the internet check {}", answer == null ? "isn't available" : "saw another address than the one friends use");
				reach = before == Reach.CHECKING ? Reach.UNKNOWN : before;
				checkUnavailable = true;
				qaWrite("host-reach.txt", "UNAVAILABLE\n" + (answer == null ? "no answer" : "another address") + "\n");
				return;
			}
			checkUnavailable = false;
			if (answer.reachable()) {
				reach = Reach.OPEN;
				reachFromInternet = true;
				if (r == Route.IPV4) {
					problem = null;
				}
				FlintLog.LOGGER.info("Flint host: reachable from the internet ({} ms from the check service)", answer.millis());
			} else {
				reach = Reach.BLOCKED;
				reachFromInternet = true;
				problem = blockedWords(r, false);
				FlintLog.LOGGER.info("Flint host: NOT reachable from the internet ({})", answer.reason());
			}
		}
		qaWrite("host-reach.txt", reach + "\n" + answer.reason() + "\n");
	}

	/** What to tell the host when the internet can't reach the address ({@code last}: Flint has stopped trying again). */
	static String blockedWords(Route r, boolean last) {
		boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
		String what = r == Route.IPV6 ? "This IPv6 address isn't reachable from the internet" : "Not reachable from the internet yet";
		if (last) {
			return what + ": a firewall blocks it. " + (windows ? "Allow Java in Windows Firewall, then host again." : "Allow Java in your firewall, then host again.");
		}
		return what + (windows ? ". If Windows asks about Java, choose Allow. Flint checks again by itself."
			: ": a firewall on this computer or the router blocks it. Flint checks again by itself.");
	}

	/** Whether {@code seen} is one of this computer's global IPv6 addresses. */
	private static boolean mine6(String seen) {
		for (Inet6Address a : NetInfo.globalIpv6()) {
			if (ReachCheck.same(seen, a)) {
				return true;
			}
		}
		return false;
	}

	private void watchGuests(int gen) {
		List<String[]> now = WorldHost.guests();
		Map<String, Long> since = new HashMap<>();
		for (Guest g : guests) {
			since.put(g.id(), g.joinedAt());
		}
		List<Guest> next = new ArrayList<>();
		for (String[] p : now) {
			Long at = since.get(p[1]);
			if (at == null) {
				FlintLog.LOGGER.info("Flint host: {} joined", p[0]);
				at = System.currentTimeMillis();
			}
			Set<String> onlyBots = qaGuests;
			if (onlyBots != null && !onlyBots.contains(p[0])) {
				FlintLog.LOGGER.warn("Flint host: QA TEST ONLY - {} isn't the test's bot; sent away", p[0]);
				WorldHost.kick(p[1], "This is a test world.");
				continue;
			}
			String away = sendAway(p[1], removed, friendsOnly, friends);
			if (away != null) {
				FlintLog.LOGGER.info("Flint host: {} {}", p[0], away.equals(REMOVED) ? "was removed by the host; sent away again"
					: "isn't a Flint friend; sent away (friends only)");
				WorldHost.kick(p[1], away);
				continue;
			}
			next.add(new Guest(p[0], p[1], at));
		}
		for (Guest g : guests) {
			boolean still = false;
			for (Guest n : next) {
				still |= n.id().equals(g.id());
			}
			if (!still) {
				FlintLog.LOGGER.info("Flint host: {} left", g.name());
			}
		}
		synchronized (this) {
			if (mine(gen)) {
				guests = List.copyOf(next);
			}
		}
	}

	/**
	 * What guest {@code id} (no dashes) is told when sent away, or null to let them stay: the host removed them this session, or
	 * Friends only is on and they aren't one of {@code friends}.
	 */
	static @Nullable String sendAway(String id, Set<String> removed, boolean friendsOnly, Set<String> friends) {
		String key = id.toLowerCase(Locale.ROOT);
		if (removed.contains(key)) {
			return REMOVED;
		}
		return friendsOnly && !friends.contains(key) ? FRIENDS_ONLY : null;
	}

	private synchronized void end(String why) {
		ended = why;
		phase = Phase.ENDED;
		route = Route.NONE;
		guests = List.of();
		stopping = true;
		FlintLog.LOGGER.info("Flint host: ended ({})", why);
		qaWrite("host-ended.txt", why + "\n");
	}

	/** Ends session {@code gen} unless a newer one (or a stop) came first. */
	private synchronized void endIfMine(int gen, String why) {
		if (mine(gen)) {
			end(why);
		}
	}

	/** The shutdown hook: the current session's router ports (a worker closes its own when it stops). */
	private void closePorts() {
		RouterPorts p;
		synchronized (this) {
			p = ports;
		}
		release(p);
	}

	/** Deletes {@code p}'s router mappings (safe twice) and forgets them as the current session's. */
	private void release(@Nullable RouterPorts p) {
		if (p == null) {
			return;
		}
		synchronized (this) {
			if (ports == p) {
				ports = null;
			}
		}
		if (!p.closed()) {
			boolean all = p.close();
			FlintLog.LOGGER.info("Flint host: router port {} {}", p.externalPort(), all ? "closed" : "closing unconfirmed (it lapses by itself)");
		}
	}

	private synchronized void hookShutdown() {
		if (hooked) {
			return;
		}
		hooked = true;
		Runtime.getRuntime().addShutdownHook(new Thread(this::closePorts, "Flint world host cleanup"));
	}

	// ---------- helpers ----------

	/**
	 * The port to open on: Minecraft's usual 25565 when nothing on this computer answers there (friends then type the address
	 * alone), else one from the dynamic range. Only a connection to this computer is tried: nothing is opened to check.
	 */
	static int freePort() {
		try (Socket s = new Socket()) {
			s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), 25565), 150);
		} catch (IOException e) {
			return 25565;
		}
		return randomPort();
	}

	static int randomPort() {
		return java.util.concurrent.ThreadLocalRandom.current().nextInt(49152, 65000);
	}

	/**
	 * Simple Voice Chat's UDP port when it is installed (its server config's {@code port}, 24454 by default, -1 for the game's),
	 * so voice works for friends too; -1 without it.
	 */
	static int voicePort(int gamePort) {
		try {
			net.fabricmc.loader.api.FabricLoader loader = net.fabricmc.loader.api.FabricLoader.getInstance();
			if (!loader.isModLoaded("voicechat")) {
				return -1;
			}
			Path config = loader.getConfigDir().resolve("voicechat").resolve("voicechat-server.properties");
			int voice = 24454;
			if (Files.isReadable(config)) {
				Properties p = new Properties();
				try (var in = Files.newBufferedReader(config, StandardCharsets.UTF_8)) {
					p.load(in);
				}
				voice = Integer.parseInt(p.getProperty("port", "24454").trim());
			}
			return voice == -1 ? gamePort : voice > 0 && voice < 65536 ? voice : -1;
		} catch (IOException | RuntimeException | LinkageError e) {
			return -1;
		}
	}

	/** A file in the game's config folder, or null outside a Fabric game (tests). */
	static @Nullable Path configFile(String name) {
		try {
			return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve(name);
		} catch (RuntimeException | LinkageError e) {
			return null;
		}
	}

	static String hostOf(String address) {
		if (address.startsWith("[")) {
			return address.substring(1, address.indexOf(']'));
		}
		int colon = address.lastIndexOf(':');
		return colon > 0 ? address.substring(0, colon) : address;
	}

	static int portOf(String address) {
		int close = address.lastIndexOf(']');
		int colon = address.lastIndexOf(':');
		return colon > close ? Integer.parseInt(address.substring(colon + 1)) : 25565;
	}

	/**
	 * QA ONLY: while sign-in checks are off for the QA's bots, only the names in {@code -Dflint.qa.hostGuests} (comma-separated)
	 * may stay, so a QA world reachable from the internet for a minute admits nobody else; empty (nobody) when not given.
	 */
	static Set<String> qaGuestNames() {
		java.util.HashSet<String> names = new java.util.HashSet<>();
		for (String n : System.getProperty("flint.qa.hostGuests", "").split(",")) {
			if (!n.isBlank()) {
				names.add(n.trim());
			}
		}
		return Set.copyOf(names);
	}

	/** The QA tour mod's entry classes (the modern lines', 1.8.9's): only the QA runner puts that jar in a game. */
	private static final String[] QA_HARNESS = {"com.flintclient.qa.FlintQa", "com.flintclient.qa.legacy.FlintQa"};

	/**
	 * QA ONLY: a QA tour game, which takes both the QA runner's {@code -Dflintqa.script} and its tour mod in the game. A player's
	 * game never has that mod, so typing the property into the launcher's JVM arguments turns nothing on.
	 */
	static boolean qaRun() {
		return System.getProperty("flintqa.script") != null && present(QA_HARNESS);
	}

	/** Whether any of the classes {@code names} can be found (none is initialised). */
	static boolean present(String... names) {
		for (String n : names) {
			try {
				Class.forName(n, false, HostSession.class.getClassLoader());
				return true;
			} catch (ClassNotFoundException | LinkageError e) {
				// not this one
			}
		}
		return false;
	}

	/**
	 * QA ONLY: the QA test's offline bots can't pass Mojang's sign-in check, so a QA tour game ({@link #qaRun}) may turn it off
	 * for its own world with {@code -Dflint.qa.hostNoAuth=true}. Never in a real game.
	 */
	static boolean qaOfflineBots() {
		return qaRun() && Boolean.getBoolean("flint.qa.hostNoAuth");
	}

	/** QA ONLY: the port a QA game hosts on ({@code -Dflint.qa.hostPort}), so a test never takes 25565 from another game; else -1. */
	static int qaPort() {
		return qaRun() ? Integer.getInteger("flint.qa.hostPort", -1) : -1;
	}

	/** QA ONLY: a file in the QA run's folder for the test's other game to read (the address it joins). */
	private static void qaWrite(String name, String text) {
		String out = System.getProperty("flintqa.out");
		if (out == null || System.getProperty("flintqa.script") == null) {
			return;
		}
		try {
			Files.writeString(Path.of(out).resolve(name), text, StandardCharsets.UTF_8);
		} catch (IOException | RuntimeException e) {
			// The test notices.
		}
	}
}
