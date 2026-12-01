package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.ReconnectPlan;
import com.flintclient.client.control.model.mods.UtilityMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.multiplayer.ConnectScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.options.ServerListEntry;

/**
 * Reconnect on 1.8.9, the shared module's backend, as on every line (26.x's {@code Mc263Reconnect}): every server connection
 * goes through {@code ConnectScreen.connect}, which says where to (ConnectScreenReconnectMixin), so a failed try at a new server
 * never sends you back to an old one; the disconnected screen gets a Reconnect button under its own, and with Auto reconnect it
 * counts down and presses it itself, a limited number of tries in a row ({@link ReconnectPlan}). Clicking the button during a
 * countdown cancels it. Half a minute in a world starts the count again. Singleplayer never connects this way, so it is never
 * reconnected to. Render thread only.
 */
public final class Reconnect extends Module {
	/** The Reconnect button's id on the disconnected screen (its own Back button is 0). */
	public static final int BUTTON_ID = 0x464C;
	private static final long STAYED_NS = 30_000_000_000L;

	public final Setting.Bool auto = bool(UtilityMods.Reconnect.AUTO);
	public final Setting.Int attempts = integer(UtilityMods.Reconnect.ATTEMPTS);
	public final Setting.Decimal delay = decimal(UtilityMods.Reconnect.DELAY, 2, " s");
	public final Setting.Bool incrementDelay = bool(UtilityMods.Reconnect.INCREMENT_DELAY);
	public final Setting.Decimal increment = decimal(UtilityMods.Reconnect.INCREMENT, 2, " s");
	public final Setting.Decimal maxDelay = decimal(UtilityMods.Reconnect.MAX_DELAY, 2, " s");

	private final ReconnectPlan plan = new ReconnectPlan();
	private String host;
	private int port;
	private ServerListEntry entry;
	private ButtonWidget button;
	private Screen shownOn;
	private Screen parent;
	/** When the countdown ends (nanoTime), or 0 when none runs. */
	private long dueAt;
	private long inWorldSince;
	private long shownSeconds = -1;

	public Reconnect() {
		super(UtilityMods.Reconnect.ID, "reconnect");
	}

	/** From {@code ConnectScreen.connect}: where this connection goes (and the saved server it was picked from, if any). */
	public void connecting(String host, int port, ServerListEntry entry) {
		this.host = host;
		this.port = port;
		this.entry = entry != null && entry.ip != null && entry.ip.toLowerCase(java.util.Locale.ROOT).startsWith(host.toLowerCase(java.util.Locale.ROOT)) ? entry : null;
	}

	/**
	 * From the disconnected screen's {@code init}: its Reconnect button below {@code belowY}, or null when Reconnect is off or
	 * there is no server to go back to.
	 */
	public ButtonWidget button(Screen screen, Screen back, int belowY) {
		if (!enabled() || host == null) {
			button = null;
			return null;
		}
		boolean fresh = shownOn != screen;
		shownOn = screen;
		parent = back;
		if (fresh) {
			double wait = auto.on() ? plan.nextDelay(attempts.value(), delay.decimal(), incrementDelay.on(), increment.decimal(), maxDelay.decimal()) : -1;
			dueAt = wait < 0 ? 0 : System.nanoTime() + (long) (wait * 1e9);
			if (dueAt == 0 && wait >= 0) {
				dueAt = 1;
			}
		}
		int y = Math.min(belowY + 4, screen.height - 24);
		button = new ButtonWidget(BUTTON_ID, screen.width / 2 - 100, y, label());
		return button;
	}

	/** The Reconnect button was clicked: cancels a running countdown (and the tries left), else connects. */
	public void pressed() {
		if (dueAt != 0) {
			dueAt = 0;
			plan.reset();
			if (button != null) {
				button.message = label();
			}
			return;
		}
		connect();
	}

	/** Each frame of the disconnected screen: the countdown, and the press when it ends. */
	public void frame(Screen screen) {
		ButtonWidget shown = button;
		if (shown == null || screen != shownOn || dueAt == 0) {
			return;
		}
		if (!enabled()) {
			dueAt = 0;
			shown.message = label();
		} else if (System.nanoTime() - dueAt >= 0) {
			plan.tried();
			connect();
		} else if (seconds() != shownSeconds) {
			shown.message = label();
		}
	}

	/** In a world (ticks while on): half a minute there starts the tries again. */
	@Override
	public void tick() {
		long now = System.nanoTime();
		if (inWorldSince == 0) {
			inWorldSince = now;
		} else if (now - inWorldSince >= STAYED_NS) {
			plan.reset();
		}
	}

	/** Out of a world: the next stay counts from its start. */
	public void leftWorld() {
		inWorldSince = 0;
	}

	@Override
	protected void onDisable() {
		dueAt = 0;
	}

	private String label() {
		if (dueAt == 0) {
			return "Reconnect";
		}
		shownSeconds = seconds();
		return "Reconnecting in " + shownSeconds + " s · Cancel";
	}

	private long seconds() {
		return Math.max(0, (dueAt - System.nanoTime() + 999_999_999L) / 1_000_000_000L);
	}

	private void connect() {
		Screen back = parent;
		if (host == null || back == null) {
			return;
		}
		dueAt = 0;
		button = null;
		shownOn = null;
		Minecraft mc = Minecraft.getInstance();
		mc.openScreen(entry != null ? new ConnectScreen(back, mc, entry) : new ConnectScreen(back, mc, host, port));
	}
}
