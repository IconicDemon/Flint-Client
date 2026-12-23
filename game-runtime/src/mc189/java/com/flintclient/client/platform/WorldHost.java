package com.flintclient.client.platform;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.server.integrated.LanServerPinger;
import org.apache.logging.log4j.LogManager;
import org.jspecify.annotations.Nullable;

/**
 * What Host with friends ({@code host.HostSession}) asks of Minecraft 1.8.9: the player's own world opened to other players
 * (1.8.9's Open to LAN picks the port itself), closed again by hand (1.8.9 can't), who is in it, sending a player away, and
 * online mode kept on. Same names as on every line. Platform class (see {@link Clock}).
 */
public final class WorldHost {
	private static volatile List<String[]> guests = List.of();

	private WorldHost() {
	}

	private static @Nullable IntegratedServer server() {
		Minecraft mc = Minecraft.getInstance();
		return mc == null ? null : mc.getServer();
	}

	/** The open world's name (empty when none). */
	public static String worldName() {
		try {
			IntegratedServer s = server();
			return s == null ? "" : s.getWorldName();
		} catch (RuntimeException | LinkageError e) {
			return "";
		}
	}

	public static boolean canHost() {
		Minecraft mc = Minecraft.getInstance();
		IntegratedServer server = server();
		return server != null && mc.isIntegratedServerRunning() && mc.player != null && server.isRunning();
	}

	public static @Nullable Object world() {
		IntegratedServer server = server();
		return server != null && server.isRunning() ? server : null;
	}

	/** The TCP port the world listens on for other players (Open to LAN), or -1. */
	public static int openPort() {
		IntegratedServer server = server();
		if (server == null) {
			return -1;
		}
		for (Object future : channels(server)) {
			if (future instanceof io.netty.channel.ChannelFuture f && f.channel().isOpen() && f.channel().localAddress() instanceof InetSocketAddress at) {
				return at.getPort();
			}
		}
		return -1;
	}

	/** Opens the world to other players (1.8.9 chooses the port; {@code port} is only a wish); the port, or -1. Render thread. */
	public static int open(int port) {
		IntegratedServer server = server();
		if (server == null) {
			return -1;
		}
		int already = openPort();
		if (already > 0) {
			return already;
		}
		String opened = server.publish(server.getDefaultGameMode(), false);
		try {
			return opened == null ? -1 : Integer.parseInt(opened.trim());
		} catch (NumberFormatException e) {
			return openPort();
		}
	}

	/** Closes the world to other players: everyone but the host leaves with {@code reason}; the port and the LAN announcement stop. */
	public static void close(String reason) {
		IntegratedServer server = server();
		if (server == null) {
			return;
		}
		int port = openPort();
		UUID host = hostId();
		server.executeTask(() -> {
			for (ServerPlayerEntity player : new ArrayList<>(server.getPlayerManager().getAll())) {
				if (!player.getUuid().equals(host)) {
					player.networkHandler.disconnect(reason);
				}
			}
		});
		try {
			for (Field f : server.getConnection().getClass().getDeclaredFields()) {
				if (!List.class.isAssignableFrom(f.getType()) || Modifier.isStatic(f.getModifiers())) {
					continue;
				}
				f.setAccessible(true);
				List<?> list = (List<?>) f.get(server.getConnection());
				if (list == null) {
					continue;
				}
				synchronized (list) {
					for (Object o : new ArrayList<>(list)) {
						if (o instanceof io.netty.channel.ChannelFuture future && future.channel().localAddress() instanceof InetSocketAddress at
							&& (port < 0 || at.getPort() == port)) {
							future.channel().close().syncUninterruptibly();
							list.remove(o);
						}
					}
				}
			}
			for (Field f : IntegratedServer.class.getDeclaredFields()) {
				if (!Modifier.isStatic(f.getModifiers()) && f.getType() == LanServerPinger.class) {
					f.setAccessible(true);
					Object pinger = f.get(server);
					if (pinger instanceof Thread thread) {
						thread.interrupt();
					}
					f.set(server, null);
				}
			}
		} catch (ReflectiveOperationException | RuntimeException e) {
			LogManager.getLogger("Flint").warn("Flint: couldn't close the world's port {} by hand", port, e);
		}
	}

	public static boolean secure(boolean offForQa) {
		IntegratedServer server = server();
		if (server == null) {
			return false;
		}
		server.setOnlineMode(!offForQa);
		return server.isOnlineMode();
	}

	public static boolean authenticated() {
		IntegratedServer server = server();
		return server != null && server.isOnlineMode();
	}

	public static List<String[]> guests() {
		IntegratedServer server = server();
		if (server == null) {
			guests = List.of();
			return guests;
		}
		UUID host = hostId();
		server.executeTask(() -> {
			List<String[]> now = new ArrayList<>();
			for (ServerPlayerEntity player : server.getPlayerManager().getAll()) {
				if (!player.getUuid().equals(host)) {
					now.add(new String[] {player.getGameProfile().getName(), player.getUuid().toString().replace("-", "")});
				}
			}
			guests = List.copyOf(now);
		});
		return guests;
	}

	public static void kick(String id, String reason) {
		IntegratedServer server = server();
		if (server == null) {
			return;
		}
		server.executeTask(() -> {
			for (ServerPlayerEntity player : new ArrayList<>(server.getPlayerManager().getAll())) {
				if (player.getUuid().toString().replace("-", "").equals(id)) {
					player.networkHandler.disconnect(reason);
				}
			}
		});
	}

	private static @Nullable UUID hostId() {
		Minecraft mc = Minecraft.getInstance();
		return mc.player != null ? mc.player.getUuid() : null;
	}

	private static List<Object> channels(IntegratedServer server) {
		List<Object> out = new ArrayList<>();
		try {
			Object listener = server.getConnection();
			for (Field f : listener.getClass().getDeclaredFields()) {
				if (List.class.isAssignableFrom(f.getType()) && !Modifier.isStatic(f.getModifiers())) {
					f.setAccessible(true);
					List<?> list = (List<?>) f.get(listener);
					if (list != null) {
						synchronized (list) {
							for (Object o : list) {
								if (o instanceof io.netty.channel.ChannelFuture) {
									out.add(o);
								}
							}
						}
					}
				}
			}
		} catch (ReflectiveOperationException | RuntimeException e) {
			// None known.
		}
		return out;
	}
}
