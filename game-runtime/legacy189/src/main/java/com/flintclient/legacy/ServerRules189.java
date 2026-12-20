package com.flintclient.legacy;

import com.flintclient.client.control.feature.ServerRules;
import com.flintclient.client.control.model.ModuleRegistry;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.shared.Shared;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.ServerListEntry;
import org.jspecify.annotations.Nullable;

/**
 * 1.8.9's side of {@link ServerRules}, as on every line: where you are, told to it every tick (the server's address and the
 * brand it reports, or your own world), so the mods a server's own rules don't allow are off there (Camera on Hypixel:
 * {@link Module#enabled}), their cards say why, and a short note names the ones you have on ("Camera is off on Hypixel: its
 * rules don't allow it"), in Flint's notice. Only the mods 1.8.9 runs are named. A failure leaves the last rules in place and
 * turns this off for the session.
 */
public final class ServerRules189 {
	/** QA only: the address to count this world as (a singleplayer tour can't join Hypixel); null in play. */
	public static volatile @Nullable String qaAddress;
	private static boolean failed;
	/** The shared modules 1.8.9 has a mod for (by registry index), the only ones a note may name. */
	private static boolean[] runs;

	private ServerRules189() {
	}

	/** Each client tick (in a world or not). */
	public static void tick(Minecraft mc) {
		if (failed || !Flint.ready()) {
			return;
		}
		try {
			boolean inWorld = mc.world != null && mc.player != null;
			String qa = qaAddress;
			ServerListEntry server = mc.getCurrentServerEntry();
			String address = qa != null ? qa : server == null ? null : server.ip;
			String brand = mc.player == null ? null : mc.player.getServerBrand();
			ServerRules.update(inWorld, qa == null && mc.isIntegratedServerRunning(), address, brand);
			if (!inWorld) {
				return;
			}
			String note = ServerRules.notice(ServerRules189::turnedOn);
			if (note != null) {
				GameFolders.notice(mc, note);
				Flint.LOG.info("Flint: {}", note);
			}
		} catch (RuntimeException | LinkageError e) {
			failed = true;
			Flint.LOG.warn("Flint: the server rules hook failed; it's off for this session", e);
		}
	}

	/** Turned on by the player (whatever the server allows), and a mod 1.8.9 runs. */
	private static boolean turnedOn(int index) {
		boolean[] known = runs;
		if (known == null) {
			known = new boolean[ModuleRegistry.size()];
			for (Module m : Flint.modules().array()) {
				int i = ModuleRegistry.indexOf(m.id);
				if (i >= 0) {
					known[i] = true;
				}
			}
			runs = known;
		}
		if (index < 0 || index >= known.length || !known[index]) {
			return false;
		}
		ModuleState state = Shared.state(index);
		return state.enabled() && state.descriptor().status().usable();
	}

	/** QA: count this world as being on {@code address} ("mc.hypixel.net"), or "none" for where it really is. */
	public static String qaServer(String address) {
		qaAddress = address.equals("none") ? null : address;
		return "server rules as on " + (qaAddress == null ? "this world" : qaAddress);
	}

	/** QA: the rules now, and why {@code id} is off (or "on"). */
	public static String qaState(String id) {
		String reason = ServerRules.reason(id);
		Module m = Flint.modules().byId(id);
		return "server=" + ServerRules.serverName() + " " + id + " " + (reason == null ? "allowed" : reason) + " enabled=" + (m != null && m.enabled())
			+ " saved=" + (m != null && m.state().enabled());
	}
}
