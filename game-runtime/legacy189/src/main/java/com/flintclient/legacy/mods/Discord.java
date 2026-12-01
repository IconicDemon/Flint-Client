package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.MoreMods;
import com.flintclient.legacy.Flint;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.options.ServerListEntry;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;

/**
 * Discord on 1.8.9, the shared module's backend, as on every line (26.x's {@code Mc263MoreMods} Discord): every 5 seconds, what
 * you're doing goes to {@code flint-presence.json} in the game's folder, which Flint's app shows on your Discord profile (with
 * Settings › Discord on in the app); off, the file goes and the app keeps its plain activity. The same report: the version,
 * menus / Singleplayer (and the world's name) / Multiplayer (only a well-known public server's name, never an address), the
 * dimension, biome, what you ride, and Simple Discord Rich Presence's status (a screen from its list opening, or the dimension
 * message as you join a world or change dimension) and profile buttons. 1.8.9's classes have other names at run time, so the
 * screen list's newer Minecraft names match 1.8.9's title, multiplayer and world screens ({@link #screenListed}).
 */
public final class Discord extends Module {
	private static final String FILE = "flint-presence.json";

	public final Setting.Bool version = bool(MoreMods.Discord.VERSION);
	public final Setting.Bool world = bool(MoreMods.Discord.WORLD);
	public final Setting.Bool dimension = bool(MoreMods.Discord.DIMENSION);
	public final Setting.Bool biome = bool(MoreMods.Discord.BIOME);
	public final Setting.Bool riding = bool(MoreMods.Discord.RIDING);
	public final Setting.Bool server = bool(MoreMods.Discord.SERVER);
	public final Setting.Bool hypixel = bool(MoreMods.Discord.HYPIXEL_MODE);
	public final Setting.Bool logState = bool(MoreMods.Discord.LOG_STATE);
	public final Setting.Bool dimensionPresence = bool(MoreMods.Discord.DIMENSION_PRESENCE);
	public final Setting.Bool dimensionPrefix = bool(MoreMods.Discord.DIMENSION_PREFIX);
	public final Setting.Bool screenPresence = bool(MoreMods.Discord.SCREEN_PRESENCE);

	private long next;
	private String last = "";
	private String status = "Starting Minecraft";
	private Object seenScreen;
	private Object seenWorld;
	private int seenDimension = Integer.MIN_VALUE;

	public Discord() {
		super(MoreMods.Discord.ID, "discord");
		reads(MoreMods.Discord.DIMENSION_MESSAGE, MoreMods.Discord.SCREENS, MoreMods.Discord.SCREEN_MESSAGE, MoreMods.Discord.BUTTON1_LABEL,
			MoreMods.Discord.BUTTON1_URL, MoreMods.Discord.BUTTON2_LABEL, MoreMods.Discord.BUTTON2_URL);
	}

	/** Every client tick, on or off (Flint.tick): the status events, and the report every 5 seconds (its removal when off). */
	public void everyTick(Minecraft mc) {
		if (enabled()) {
			events(mc);
		}
		long now = System.currentTimeMillis();
		if (now < next) {
			return;
		}
		next = now + 5_000;
		Path file = mc.gameDir.toPath().resolve(FILE);
		if (!enabled()) {
			if (!last.isEmpty()) {
				last = "";
				try {
					Files.deleteIfExists(file);
				} catch (IOException ignored) {
					// The app keeps the plain activity.
				}
			}
			return;
		}
		String json = report(mc);
		if (json.equals(last)) {
			return;
		}
		last = json;
		if (logState.on()) {
			Flint.LOG.info("Sent state to discord: {}", json);
		}
		Thread writer = new Thread(() -> {
			try {
				Path partial = file.resolveSibling(FILE + ".part");
				Files.write(partial, json.getBytes(StandardCharsets.UTF_8));
				Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (IOException ignored) {
				// The next change tries again.
			}
		}, "Flint Discord report");
		writer.setDaemon(true);
		writer.start();
	}

	/** Simple Discord Rich Presence's events: a listed screen opening, joining a world or changing dimension. */
	private void events(Minecraft mc) {
		Screen screen = mc.screen;
		if (screen != seenScreen) {
			seenScreen = screen;
			if (screen != null && screenPresence.on() && screenListed(screen, state().text(MoreMods.Discord.SCREENS))) {
				status = state().text(MoreMods.Discord.SCREEN_MESSAGE);
			}
		}
		int dim = mc.player == null ? Integer.MIN_VALUE : mc.player.dimension;
		if (mc.world != seenWorld || dim != seenDimension) {
			seenWorld = mc.world;
			seenDimension = dim;
			if (mc.world != null && mc.player != null && dimensionPresence.on()) {
				status = dimensionMessage(state().text(MoreMods.Discord.DIMENSION_MESSAGE), dimensionPrefix.on(), dim, mc.player.getName(),
					String.valueOf(mc.player.getUuid()));
			}
		}
	}

	private String report(Minecraft mc) {
		IntegratedServer local = mc.getServer();
		ServerListEntry entry = mc.getCurrentServerEntry();
		String place = mc.world == null ? "menus" : local != null ? "singleplayer" : "multiplayer";
		String worldName = local != null && world.on() ? local.getWorldName() : null;
		String dim = null;
		String biomeName = null;
		String vehicle = null;
		if (mc.world != null && mc.player != null) {
			if (dimension.on() && !dimensionPresence.on()) {
				dim = dimensionName(mc.player.dimension);
			}
			if (biome.on()) {
				Biome b = mc.world.getBiome(new BlockPos(mc.player));
				biomeName = b == null ? null : b.name;
			}
			if (riding.on() && mc.player.vehicle != null) {
				vehicle = mc.player.vehicle.getName();
			}
		}
		Report r = new Report();
		r.version = version.on() ? "1.8.9" : null;
		r.place = place;
		r.world = worldName;
		r.address = entry == null ? null : entry.ip;
		r.showServer = server.on();
		r.hypixel = hypixel.on();
		r.status = dimensionPresence.on() || screenPresence.on() ? status : null;
		r.button1Label = state().text(MoreMods.Discord.BUTTON1_LABEL);
		r.button1Url = state().text(MoreMods.Discord.BUTTON1_URL);
		r.button2Label = state().text(MoreMods.Discord.BUTTON2_LABEL);
		r.button2Url = state().text(MoreMods.Discord.BUTTON2_URL);
		r.dimension = dim;
		r.biome = biomeName;
		r.riding = vehicle;
		return r.json();
	}

	/** What the report says, from plain values (tested without a game). */
	public static final class Report {
		public String version;
		/** "menus", "singleplayer" or "multiplayer". */
		public String place;
		public String world;
		public String address;
		public boolean showServer;
		public boolean hypixel;
		public String status;
		public String button1Label = "";
		public String button1Url = "";
		public String button2Label = "";
		public String button2Url = "";
		public String dimension;
		public String biome;
		public String riding;

		public String json() {
			JsonObject out = new JsonObject();
			if (version != null) {
				out.addProperty("version", version);
			}
			if ("menus".equals(place)) {
				out.addProperty("state", "In the menus");
			} else if ("singleplayer".equals(place)) {
				out.addProperty("state", "Singleplayer");
				if (world != null) {
					out.addProperty("world", world);
				}
			} else if ("multiplayer".equals(place)) {
				out.addProperty("state", "Multiplayer");
				// Never the address: a private server's IP is the owner's. Only a well-known public server is named.
				String name = showServer ? publicServerName(address) : null;
				if (name != null) {
					out.addProperty("server", name);
				} else if (hypixel && "Hypixel".equals(publicServerName(address))) {
					out.addProperty("server", "Hypixel");
				}
			}
			if (status != null) {
				out.addProperty("status", status);
			}
			JsonArray buttons = new JsonArray();
			button(buttons, button1Label.trim(), button1Url);
			button(buttons, button2Label.trim(), button2Url);
			if (buttons.size() > 0) {
				out.add("buttons", buttons);
			}
			if (dimension != null) {
				out.addProperty("dimension", dimension);
			}
			if (biome != null) {
				out.addProperty("biome", biome);
			}
			if (riding != null) {
				out.addProperty("riding", riding);
			}
			return out.toString();
		}
	}

	/** "Overworld", "Nether", "The End" (1.8.9 numbers the dimensions -1, 0, 1). */
	static String dimensionName(int id) {
		return id == -1 ? "Nether" : id == 1 ? "The End" : "Overworld";
	}

	/** Newer Minecraft's id path for 1.8.9 dimension {@code id}. */
	static String dimensionPath(int id) {
		return id == -1 ? "the_nether" : id == 1 ? "the_end" : "overworld";
	}

	/** The dimension message with its variables filled in, "In " in front when asked (as every line). */
	public static String dimensionMessage(String template, boolean prefix, int dim, String playerName, String playerUuid) {
		String path = dimensionPath(dim);
		String message = template.replace("{{dimension.name}}", dimensionName(dim)).replace("{{dimension.identifier}}", "minecraft:" + path)
			.replace("{{dimension.namespace}}", "minecraft").replace("{{dimension.path}}", path).replace("{{player.uuid}}", playerUuid)
			.replace("{{player.name}}", playerName);
		return prefix ? "In " + message : message;
	}

	/**
	 * Whether {@code screen} is one the list names: by class (a subclass counts), or, as 1.8.9's classes have other names at run
	 * time, newer Minecraft's title, multiplayer and world screens by their simple names (Flint's main menu is the title screen).
	 */
	static boolean screenListed(Screen screen, String classes) {
		for (String name : classes.split(",")) {
			String trimmed = name.trim();
			if (trimmed.isEmpty()) {
				continue;
			}
			for (Class<?> type = screen.getClass(); type != null; type = type.getSuperclass()) {
				if (type.getName().equals(trimmed)) {
					return true;
				}
			}
			String simple = trimmed.substring(trimmed.lastIndexOf('.') + 1);
			if (simple.equals("TitleScreen") && (screen instanceof net.minecraft.client.gui.screen.menu.TitleScreen
				|| screen instanceof com.flintclient.client.mc.TitleScreen)
				|| simple.equals("JoinMultiplayerScreen") && screen instanceof net.minecraft.client.gui.screen.menu.multiplayer.MultiplayerScreen
				|| simple.equals("SelectWorldScreen") && screen instanceof net.minecraft.client.gui.screen.menu.world.SelectWorldScreen) {
				return true;
			}
		}
		return false;
	}

	private static final Map<String, String> PUBLIC_SERVERS = new LinkedHashMap<String, String>();

	static {
		String[] pairs = {"hypixel.net", "Hypixel", "minemen.club", "Minemen Club", "cubecraft.net", "CubeCraft", "hivemc.com", "The Hive",
			"playhive.com", "The Hive", "wynncraft.com", "Wynncraft", "2b2t.org", "2b2t", "manacube.com", "ManaCube", "mc-complex.com",
			"Complex Gaming", "jartexnetwork.com", "JartexNetwork", "pika-network.net", "PikaNetwork", "lunar.gg", "Lunar Network", "pvp.land",
			"PvP Land", "mccentral.org", "MCCentral", "bedwarspractice.club", "Bedwars Practice", "blocksmc.com", "BlocksMC", "mineplex.com",
			"Mineplex", "purpleprison.org", "Purple Prison", "opblocks.com", "OPBlocks", "herobrine.org", "Herobrine.org", "minehut.com",
			"Minehut", "ranked.gg", "Ranked"};
		for (int i = 0; i < pairs.length; i += 2) {
			PUBLIC_SERVERS.put(pairs[i], pairs[i + 1]);
		}
	}

	/** The public name of a well-known server at {@code address} (any subdomain, any port); null for every other server. */
	public static String publicServerName(String address) {
		if (address == null) {
			return null;
		}
		String host = address.trim().toLowerCase(Locale.ROOT);
		int colon = host.lastIndexOf(':');
		if (colon >= 0 && host.indexOf(':') == colon) {
			host = host.substring(0, colon);
		}
		while (host.endsWith(".")) {
			host = host.substring(0, host.length() - 1);
		}
		for (Map.Entry<String, String> s : PUBLIC_SERVERS.entrySet()) {
			if (host.equals(s.getKey()) || host.endsWith("." + s.getKey())) {
				return s.getValue();
			}
		}
		return null;
	}

	private static void button(JsonArray buttons, String label, String url) {
		String address = url.trim();
		if (label.isEmpty() || !(address.startsWith("https://") || address.startsWith("http://"))) {
			return;
		}
		JsonObject b = new JsonObject();
		b.addProperty("label", label);
		b.addProperty("url", address);
		buttons.add(b);
	}
}
