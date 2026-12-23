package com.flintclient.client.platform;

import com.flintclient.client.FlintLog;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.client.server.LanServerPinger;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

/**
 * What Host with friends ({@code host.HostSession}) asks of the game: the player's own single-player world opened to other
 * players on a port and closed again, who is in it, sending a player away, and online-mode authentication kept on. Platform
 * class (see {@link Clock}); 1.8.9 has its own. The per-version calls (opening and closing) are {@code compat.HostCompat}'s.
 */
public final class WorldHost {
	private static volatile List<String[]> guests = List.of();

	private WorldHost() {
	}

	private static @Nullable IntegratedServer server() {
		Minecraft mc = Minecraft.getInstance();
		return mc == null ? null : mc.getSingleplayerServer();
	}

	/** Whether the game is in a world of this computer (single player, not a server or Realms). Render thread. */
	/** The open world's name (empty when none). */
	public static String worldName() {
		try {
			IntegratedServer s = server();
			return s == null ? "" : s.getWorldData().getLevelName();
		} catch (RuntimeException | LinkageError e) {
			return "";
		}
	}

	public static boolean canHost() {
		Minecraft mc = Minecraft.getInstance();
		IntegratedServer server = server();
		return server != null && mc.isLocalServer() && mc.player != null && server.isRunning();
	}

	/** The running world (its server), or null: a different object once the player leaves or opens another world. */
	public static @Nullable Object world() {
		IntegratedServer server = server();
		return server != null && server.isRunning() ? server : null;
	}

	/** The port the world is open on already (Minecraft's Open to LAN), or -1. */
	public static int openPort() {
		IntegratedServer server = server();
		return server != null && server.isPublished() ? server.getPort() : -1;
	}

	/** Opens the world to other players on {@code port}, guests without commands; the port, or -1. Render thread. */
	public static int open(int port) {
		IntegratedServer server = server();
		if (server == null) {
			return -1;
		}
		if (server.isPublished()) {
			return server.getPort();
		}
		return com.flintclient.client.compat.HostCompat.publish(server, port) ? port : -1;
	}

	/** Closes the world to other players again: everyone but the host leaves with {@code reason}, nothing listens. Render thread. */
	public static void close(String reason) {
		IntegratedServer server = server();
		if (server == null || !server.isPublished()) {
			return;
		}
		int port = server.getPort();
		UUID host = hostId();
		// From this thread, as Minecraft's own unpublishing (26.2 and newer) does, and before it: each guest leaves with the
		// host's words, not "Server closed".
		for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
			if (!player.getUUID().equals(host)) {
				try {
					player.connection.disconnect(Component.literal(reason));
				} catch (RuntimeException e) {
					FlintLog.LOGGER.warn("Flint: couldn't send a guest away", e);
				}
			}
		}
		if (!com.flintclient.client.compat.HostCompat.unpublish(server)) {
			closeByHand(server, port);
		}
	}

	/** Online-mode authentication on (the default), or off when {@code offForQa} (the QA test's offline bots only). */
	public static boolean secure(boolean offForQa) {
		IntegratedServer server = server();
		if (server == null) {
			return false;
		}
		server.setUsesAuthentication(!offForQa);
		return server.usesAuthentication();
	}

	/** Whether the world checks every joining player's Microsoft account with Mojang. */
	public static boolean authenticated() {
		IntegratedServer server = server();
		return server != null && server.usesAuthentication();
	}

	/** The other players in the world: {name, id without dashes}. Any thread: the server thread refreshes it each call. */
	public static List<String[]> guests() {
		IntegratedServer server = server();
		if (server == null) {
			guests = List.of();
			return guests;
		}
		UUID host = hostId();
		server.execute(() -> {
			List<String[]> now = new ArrayList<>();
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				if (!player.getUUID().equals(host)) {
					now.add(new String[] {player.getScoreboardName(), player.getUUID().toString().replace("-", "")});
				}
			}
			guests = List.copyOf(now);
		});
		return guests;
	}

	/** Sends the player {@code id} (no dashes) away with {@code reason}. Any thread. */
	public static void kick(String id, String reason) {
		IntegratedServer server = server();
		if (server == null) {
			return;
		}
		server.execute(() -> {
			for (ServerPlayer player : new ArrayList<>(server.getPlayerList().getPlayers())) {
				if (player.getUUID().toString().replace("-", "").equals(id)) {
					player.connection.disconnect(Component.literal(reason));
				}
			}
		});
	}

	private static @Nullable UUID hostId() {
		Minecraft mc = Minecraft.getInstance();
		return mc.player != null ? mc.player.getUUID() : null;
	}

	/**
	 * Before 26.2 Minecraft can't close a world it opened to LAN: its TCP listener on {@code port} is closed here, the LAN
	 * announcement stopped and the world marked closed, found by type (the names differ at run time on 1.21.x and 1.19.x).
	 */
	static void closeByHand(IntegratedServer server, int port) {
		try {
			Object listener = server.getConnection();
			for (Field f : listener.getClass().getDeclaredFields()) {
				if (!List.class.isAssignableFrom(f.getType()) || Modifier.isStatic(f.getModifiers())) {
					continue;
				}
				f.setAccessible(true);
				List<?> list = (List<?>) f.get(listener);
				if (list == null) {
					continue;
				}
				synchronized (list) {
					for (Object o : new ArrayList<>(list)) {
						if (o instanceof io.netty.channel.ChannelFuture future && future.channel().localAddress() instanceof InetSocketAddress at
							&& at.getPort() == port) {
							future.channel().close().syncUninterruptibly();
							list.remove(o);
						}
					}
				}
			}
			for (Field f : IntegratedServer.class.getDeclaredFields()) {
				if (Modifier.isStatic(f.getModifiers())) {
					continue;
				}
				if (f.getType() == LanServerPinger.class) {
					f.setAccessible(true);
					Object pinger = f.get(server);
					if (pinger instanceof Thread thread) {
						thread.interrupt();
					}
					f.set(server, null);
				} else if (f.getType() == int.class) {
					f.setAccessible(true);
					if (f.getInt(server) == port) {
						f.setInt(server, -1);
					}
				}
			}
		} catch (ReflectiveOperationException | RuntimeException e) {
			FlintLog.LOGGER.warn("Flint: couldn't close the world's port {} by hand", port, e);
		}
	}
}
