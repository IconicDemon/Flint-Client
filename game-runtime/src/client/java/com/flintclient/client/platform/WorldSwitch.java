package com.flintclient.client.platform;

import com.flintclient.client.FlintLog;
import com.flintclient.client.render.Pixels;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.LevelSummary;
import org.jspecify.annotations.Nullable;

/**
 * Switch world / Switch server from the pause menu (1.0.9, owner 12-20): pick another single-player world or a saved server;
 * the current one is saved and left by Minecraft's own disconnect path (what the pause menu's Save and Quit / Disconnect runs,
 * with its chat-report draft check), then the new one is opened directly through Minecraft's own world-open flow or connection
 * screen, never through the title screen. The pause menu's dock calls {@link #label()} to show the item and {@link #open} when it
 * is pressed; the picker is {@code ui.screen.WorldSwitchScreen} (platform-free). Platform class (see {@link Clock}): 1.8.9 has
 * its own with the same names; 1.21.1 and 1.19.x patch the few calls that differ (their shared-sources.rules). Render thread,
 * except where a method says otherwise.
 */
public final class WorldSwitch {
	/** An icon file larger than this is not read (Minecraft's own are 64 × 64, a few KB). */
	private static final long MAX_ICON_BYTES = 1L << 20;

	/**
	 * A world or saved server the player can switch to: {@code id} is the world's folder or the server's address; {@code detail}
	 * the world's game mode or the server's address (blank for a bare IP, which streams shouldn't show); {@code lastPlayed} in
	 * epoch milliseconds (0 for servers); {@code unavailable} why it can't be opened from here, or null; {@code icon} its picture
	 * (world icon or server favicon), or null.
	 */
	public record Target(boolean server, String id, String name, String detail, long lastPlayed, @Nullable String unavailable,
		@Nullable Pixels icon) {
	}

	private WorldSwitch() {
	}

	/** "Switch world" in single player, "Switch server" on a server, or null where switching isn't offered (Realms, demo). */
	public static @Nullable String label() {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.level == null || mc.player == null || mc.isDemo()) {
			return null;
		}
		if (mc.isLocalServer()) {
			return "Switch world";
		}
		ServerData server = mc.getCurrentServer();
		return server != null && !server.isRealm() ? "Switch server" : null;
	}

	/** Whether the player is on a server now (not their own world): the picker opens on the servers then. */
	public static boolean onServer() {
		Minecraft mc = Minecraft.getInstance();
		return !mc.isLocalServer() && mc.getCurrentServer() != null;
	}

	/** Opens the picker over the pause screen {@code pauseScreen} (Back returns to it); nothing where switching isn't offered. */
	public static void open(Object pauseScreen) {
		String label = label();
		if (label == null) {
			return;
		}
		Minecraft.getInstance().gui.setScreen(new com.flintclient.client.ui.screen.WorldSwitchScreen(pauseScreen, label, onServer()));
	}

	/** QA: opens the picker over the screen shown now (the pause menu); its title, or null when switching isn't offered. */
	public static @Nullable String qaOpen() {
		Minecraft mc = Minecraft.getInstance();
		String label = label();
		if (label != null) {
			open(mc.gui.screen());
		}
		return label;
	}

	/** The folder of the world you are in, or the address of the server, or "" (the picker leaves it out; QA checks it). */
	public static String current() {
		Minecraft mc = Minecraft.getInstance();
		IntegratedServer server = mc.getSingleplayerServer();
		if (server != null && mc.isLocalServer()) {
			Path folder = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName();
			return folder == null ? "" : folder.toString();
		}
		ServerData data = mc.getCurrentServer();
		return data == null || data.ip == null ? "" : data.ip;
	}

	/**
	 * The player's other worlds, last played first, with their icons: Minecraft's own world list (read on its worker), the
	 * pictures decoded on a worker. Fails with the reason when the saves folder can't be read.
	 */
	public static CompletableFuture<List<Target>> worlds() {
		Minecraft mc = Minecraft.getInstance();
		String here = mc.isLocalServer() ? current() : "";
		LevelStorageSource source = mc.getLevelSource();
		LevelStorageSource.LevelCandidates candidates;
		try {
			candidates = source.findLevelCandidates();
		} catch (Exception e) {
			return CompletableFuture.failedFuture(e);
		}
		// The world open in this game is left out before Minecraft summarises the list: this game holds its session.lock,
		// and reading it would log a warning with a full stack trace (OverlappingFileLockException) on every opening.
		if (!here.isEmpty()) {
			List<LevelStorageSource.LevelDirectory> keep = new ArrayList<>();
			for (LevelStorageSource.LevelDirectory d : candidates.levels()) {
				if (!d.directoryName().equals(here)) {
					keep.add(d);
				}
			}
			candidates = new LevelStorageSource.LevelCandidates(keep);
		}
		return source.loadLevelSummaries(candidates).thenApplyAsync(summaries -> {
			List<LevelSummary> sorted = new ArrayList<>(summaries);
			sorted.sort(Comparator.comparingLong(LevelSummary::getLastPlayed).reversed());
			List<Target> out = new ArrayList<>();
			for (LevelSummary summary : sorted) {
				if (summary.getLevelId().equals(here)) {
					continue;
				}
				out.add(new Target(false, summary.getLevelId(), summary.getLevelName(), mode(summary), summary.getLastPlayed(),
					unavailable(summary), picture(summary.getIcon())));
			}
			return out;
		});
	}

	/** The saved servers (servers.dat, in the player's order) but the one you are on, with their favicons. Read on a worker. */
	public static CompletableFuture<List<Target>> servers() {
		Minecraft mc = Minecraft.getInstance();
		String here = onServer() ? current() : "";
		return CompletableFuture.supplyAsync(() -> {
			ServerList list = new ServerList(mc);
			list.load();
			List<Target> out = new ArrayList<>();
			for (int i = 0; i < list.size(); i++) {
				ServerData data = list.get(i);
				if (data == null || data.ip == null || data.ip.isBlank() || data.ip.equalsIgnoreCase(here)) {
					continue;
				}
				String name = data.name == null || data.name.isBlank() ? data.ip : data.name;
				out.add(new Target(true, data.ip, name, shownAddress(data.ip), 0, null, favicon(data)));
			}
			return out;
		});
	}

	/**
	 * Switches to {@code target}: Minecraft's chat-report draft check first (as the pause menu's buttons ask; {@code back} is the
	 * picker, where keeping a draft returns), then this world saved and left the vanilla way, then the target opened directly.
	 */
	public static void go(Target target, Object back) {
		Minecraft mc = Minecraft.getInstance();
		Screen from = back instanceof Screen screen ? screen : null;
		mc.getReportingContext().draftReportHandled(mc, from, () -> switchNow(mc, target), true);
	}

	private static void switchNow(Minecraft mc, Target target) {
		long start = System.nanoTime();
		String from = current();
		leave(mc);
		FlintLog.LOGGER.info("Flint: Switch: left {} in {} ms; now {} {}", from.isEmpty() ? "the world" : from,
			(System.nanoTime() - start) / 1_000_000, target.server() ? "joining" : "opening", target.id());
		if (target.server()) {
			// The saved entry: its resource-pack choice carries over.
			ServerData data = saved(mc, target.id());
			if (data == null) {
				data = new ServerData(target.name(), target.id(), ServerData.Type.OTHER);
			}
			// Where a failed connection's Back goes: the server list, as after Disconnect.
			Screen back = new JoinMultiplayerScreen(new TitleScreen());
			ServerAddress address = ServerAddress.parseString(target.id());
			ConnectScreen.startConnecting(back, mc, address, data, false, null);
		} else {
			// Cancelled (a backup question answered No, a world that won't open): the world list, as Singleplayer shows it.
			mc.createWorldOpenFlows().openWorld(target.id(), () -> mc.gui.setScreen(new SelectWorldScreen(new TitleScreen())));
		}
	}

	private static @Nullable ServerData saved(Minecraft mc, String address) {
		ServerList list = new ServerList(mc);
		list.load();
		for (int i = 0; i < list.size(); i++) {
			ServerData data = list.get(i);
			if (data != null && address.equals(data.ip)) {
				return data;
			}
		}
		return null;
	}

	/**
	 * Leaves the world or server as the pause menu's Save and Quit / Disconnect does, without its screen after: the client level
	 * disconnected, then Minecraft's disconnect, which in single player shows "Saving world" until the world's server has saved
	 * and stopped.
	 */
	private static void leave(Minecraft mc) {
		boolean local = mc.isLocalServer();
		if (mc.level != null) {
			mc.level.disconnect(ClientLevel.DEFAULT_QUIT_MESSAGE);
		}
		if (local) {
			mc.disconnectWithSavingScreen();
		} else {
			mc.disconnectWithProgressScreen();
		}
	}

	/** "Creative", "Hardcore"... as Minecraft names the mode. Worker thread. */
	private static String mode(LevelSummary summary) {
		try {
			return summary.isHardcore() ? "Hardcore" : summary.getGameMode().getShortDisplayName().getString();
		} catch (RuntimeException e) {
			return "";
		}
	}

	/** Why a world can't be opened from here, or null. Worker thread. */
	private static @Nullable String unavailable(LevelSummary summary) {
		if (summary.isLocked()) {
			return "Open in another game";
		}
		if (summary.requiresManualConversion()) {
			return "Open it from Singleplayer to convert it first";
		}
		return null;
	}

	/** A world's icon.png, or null. Worker thread. */
	private static @Nullable Pixels picture(@Nullable Path file) {
		try {
			if (file == null || !Files.isRegularFile(file) || Files.size(file) > MAX_ICON_BYTES) {
				return null;
			}
			return Images.decode(Files.readAllBytes(file));
		} catch (Exception | LinkageError e) {
			return null;
		}
	}

	/** A saved server's favicon, or null. Worker thread. */
	private static @Nullable Pixels favicon(ServerData data) {
		try {
			byte[] png = data.getIconBytes();
			return png == null || png.length > MAX_ICON_BYTES ? null : Images.decode(png);
		} catch (Exception | LinkageError e) {
			return null;
		}
	}

	/** The address as shown under a server's name: a host name as typed, nothing for a bare IP (streams shouldn't show it). */
	static String shownAddress(String ip) {
		String host = ip.trim();
		int colon = host.lastIndexOf(':');
		String bare = colon > 0 && host.indexOf(':') == colon ? host.substring(0, colon) : host;
		boolean numeric = bare.matches("[0-9.]+") || bare.contains(":") || bare.startsWith("[");
		return numeric ? "" : host.toLowerCase(Locale.ROOT);
	}
}
