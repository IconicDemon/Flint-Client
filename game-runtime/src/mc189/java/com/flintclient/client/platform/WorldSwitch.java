package com.flintclient.client.platform;

import com.flintclient.client.FlintLog;
import com.flintclient.client.render.Pixels;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.menu.TitleScreen;
import net.minecraft.client.gui.screen.menu.multiplayer.ConnectScreen;
import net.minecraft.client.gui.screen.menu.multiplayer.MultiplayerScreen;
import net.minecraft.client.options.ServerList;
import net.minecraft.client.options.ServerListEntry;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.world.storage.WorldSaveInfo;
import org.jspecify.annotations.Nullable;

/**
 * Switch world / Switch server from the pause menu on Minecraft 1.8.9, with the names every line uses (see the 26.x class):
 * the current world saved and left as 1.8.9's Save and Quit to Title / Disconnect does ({@code world.disconnect()}, then
 * {@code setWorld(null)}), then the picked world started directly ({@code startGame}, which waits behind "Saving world" for the
 * last world's server thread to end: MinecraftMixin) or the picked server joined through Minecraft's connection screen. Platform
 * class (see {@link Clock}). Render thread, except where a method says otherwise.
 */
public final class WorldSwitch {
	private static final long MAX_ICON_BYTES = 1L << 20;

	/** A world or saved server the player can switch to (see the 26.x class). */
	public record Target(boolean server, String id, String name, String detail, long lastPlayed, @Nullable String unavailable,
		@Nullable Pixels icon) {
	}

	private WorldSwitch() {
	}

	/** "Switch world" in single player, "Switch server" on a server, or null where switching isn't offered (Realms, demo). */
	public static @Nullable String label() {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.world == null || mc.player == null || mc.isDemo()) {
			return null;
		}
		if (mc.isIntegratedServerRunning()) {
			return "Switch world";
		}
		return mc.getCurrentServerEntry() != null && !mc.isConnectedToRealms() ? "Switch server" : null;
	}

	/** Whether the player is on a server now (not their own world). */
	public static boolean onServer() {
		Minecraft mc = Minecraft.getInstance();
		return !mc.isIntegratedServerRunning() && mc.getCurrentServerEntry() != null;
	}

	/** Opens the picker over the pause screen {@code pauseScreen} (Back returns to it); nothing where switching isn't offered. */
	public static void open(Object pauseScreen) {
		String label = label();
		if (label == null) {
			return;
		}
		Minecraft.getInstance().openScreen(new com.flintclient.client.ui.screen.WorldSwitchScreen(pauseScreen, label, onServer()));
	}

	/** QA: opens the picker over the screen shown now (the pause menu); its title, or null when switching isn't offered. */
	public static @Nullable String qaOpen() {
		Minecraft mc = Minecraft.getInstance();
		String label = label();
		if (label != null) {
			open(mc.screen);
		}
		return label;
	}

	/** The folder of the world you are in, or the address of the server, or "". */
	public static String current() {
		Minecraft mc = Minecraft.getInstance();
		IntegratedServer server = mc.getServer();
		if (server != null && mc.isIntegratedServerRunning()) {
			String folder = server.getWorldSaveName();
			return folder == null ? "" : folder;
		}
		ServerListEntry entry = mc.getCurrentServerEntry();
		return entry == null || entry.ip == null ? "" : entry.ip;
	}

	/** The player's other worlds, last played first, with their icons (where a world has one). Worker thread reads them. */
	public static CompletableFuture<List<Target>> worlds() {
		Minecraft mc = Minecraft.getInstance();
		String here = mc.isIntegratedServerRunning() ? current() : "";
		File saves = new File(mc.gameDir, "saves");
		return CompletableFuture.supplyAsync(() -> {
			List<WorldSaveInfo> all;
			try {
				all = new ArrayList<>(mc.getWorldStorageSource().getAll());
			} catch (Exception e) {
				throw new IllegalStateException(e.getMessage() == null ? "Couldn't read the saves folder" : e.getMessage(), e);
			}
			all.sort(Comparator.comparingLong(WorldSaveInfo::getLastPlayed).reversed());
			List<Target> out = new ArrayList<>();
			for (WorldSaveInfo info : all) {
				String id = info.getSaveName();
				if (id == null || id.equals(here)) {
					continue;
				}
				String name = info.getName() == null || info.getName().isBlank() ? id : info.getName();
				out.add(new Target(false, id, name, mode(info), info.getLastPlayed(), null,
					picture(saves.toPath().resolve(id).resolve("icon.png"))));
			}
			return out;
		});
	}

	/** The saved servers (servers.dat, in the player's order) but the one you are on, with their favicons. Worker thread. */
	public static CompletableFuture<List<Target>> servers() {
		Minecraft mc = Minecraft.getInstance();
		String here = onServer() ? current() : "";
		return CompletableFuture.supplyAsync(() -> {
			ServerList list = new ServerList(mc);
			list.load();
			List<Target> out = new ArrayList<>();
			for (int i = 0; i < list.size(); i++) {
				ServerListEntry entry = list.get(i);
				if (entry == null || entry.ip == null || entry.ip.trim().isEmpty() || entry.ip.equalsIgnoreCase(here)) {
					continue;
				}
				String name = entry.name == null || entry.name.trim().isEmpty() ? entry.ip : entry.name;
				out.add(new Target(true, entry.ip, name, shownAddress(entry.ip), 0, null, favicon(entry)));
			}
			return out;
		});
	}

	/** Switches to {@code target}: this world saved and left as Save and Quit does, then the target opened directly. */
	public static void go(Target target, Object back) {
		Minecraft mc = Minecraft.getInstance();
		long start = System.nanoTime();
		String from = current();
		if (mc.world != null) {
			mc.world.disconnect();
		}
		mc.setWorld(null);
		FlintLog.LOGGER.info("Flint: Switch: left {} in {} ms; now {} {}", from.isEmpty() ? "the world" : from,
			(System.nanoTime() - start) / 1_000_000, target.server() ? "joining" : "opening", target.id());
		if (target.server()) {
			ServerListEntry entry = saved(mc, target.id());
			if (entry == null) {
				entry = new ServerListEntry(target.name(), target.id(), false);
			}
			// Where a failed connection's Back goes: the server list, as after Disconnect.
			mc.openScreen(new ConnectScreen(new MultiplayerScreen(new TitleScreen()), mc, entry));
		} else {
			String id = target.id();
			String name = target.name();
			Runnable begin = () -> {
				mc.startGame(id, name, null);
				// 1.8.9's startGame ends with openScreen(null), which with no world yet is the title screen until the world's
				// login lands (then Minecraft's terrain screen): "Loading world" stands there instead, so the title never shows.
				if (mc.world == null) {
					mc.openScreen(new Loading());
				}
			};
			// The last world's server thread saves after setWorld(null) returns: the new world starts once it has ended, behind
			// "Saving world" (as MinecraftMixin's guard does for every startGame).
			Thread last = com.flintclient.legacy.SavingWorldScreen189.runningServer();
			if (last != null) {
				com.flintclient.legacy.SavingWorldScreen189.open(last, begin);
			} else {
				begin.run();
			}
		}
	}

	/** Minecraft's "Loading world" on its dirt background, between startGame and the world's login (its terrain screen). */
	private static final class Loading extends net.minecraft.client.gui.screen.Screen {
		@Override
		public void render(int mouseX, int mouseY, float tickDelta) {
			renderBackground(0);
			String text = net.minecraft.client.resource.language.I18n.translate("menu.loadingLevel");
			drawCenteredString(textRenderer, "menu.loadingLevel".equals(text) ? "Loading world" : text, width / 2, height / 2 - 4, 0xFFFFFF);
			super.render(mouseX, mouseY, tickDelta);
		}
	}

	private static @Nullable ServerListEntry saved(Minecraft mc, String address) {
		ServerList list = new ServerList(mc);
		list.load();
		for (int i = 0; i < list.size(); i++) {
			ServerListEntry entry = list.get(i);
			if (entry != null && address.equals(entry.ip)) {
				return entry;
			}
		}
		return null;
	}

	private static String mode(WorldSaveInfo info) {
		if (info.isHardcore()) {
			return "Hardcore";
		}
		String key = info.getGameMode() == null ? "" : info.getGameMode().getKey();
		return key == null || key.isEmpty() ? "" : Character.toUpperCase(key.charAt(0)) + key.substring(1).toLowerCase(Locale.ROOT);
	}

	private static @Nullable Pixels picture(Path file) {
		try {
			if (!Files.isRegularFile(file) || Files.size(file) > MAX_ICON_BYTES) {
				return null;
			}
			return Images.decode(Files.readAllBytes(file));
		} catch (Exception | LinkageError e) {
			return null;
		}
	}

	private static @Nullable Pixels favicon(ServerListEntry entry) {
		try {
			String icon = entry.getIcon();
			if (icon == null || icon.isEmpty()) {
				return null;
			}
			byte[] png = Base64.getMimeDecoder().decode(icon);
			return png.length > MAX_ICON_BYTES ? null : Images.decode(png);
		} catch (Exception | LinkageError e) {
			return null;
		}
	}

	static String shownAddress(String ip) {
		String host = ip.trim();
		int colon = host.lastIndexOf(':');
		String bare = colon > 0 && host.indexOf(':') == colon ? host.substring(0, colon) : host;
		boolean numeric = bare.matches("[0-9.]+") || bare.contains(":") || bare.startsWith("[");
		return numeric ? "" : host.toLowerCase(Locale.ROOT);
	}
}
