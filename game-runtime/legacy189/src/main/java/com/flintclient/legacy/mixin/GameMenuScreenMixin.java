package com.flintclient.legacy.mixin;

import com.flintclient.client.compat.McCompat;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.mc.GuiGraphicsExtractor;
import com.flintclient.client.mc.MouseButtonEvent;
import com.flintclient.client.ui.widget.MenuScaled;
import com.flintclient.client.ui.widget.PauseStrip;
import com.flintclient.legacy.shared.Shared;
import com.flintclient.legacy.ui.PauseStripHolder;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.ConfirmScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.GameMenuScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.options.ServerListEntry;
import org.apache.logging.log4j.LogManager;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft 1.8.9's own pause menu, which stays Minecraft's (1.0.9: buttons, order, layout and sounds untouched), as on every
 * line:
 * <ul>
 * <li>Flint's strip of actions at the bottom ({@link PauseStrip}: Invite friends, Flint menu, Screenshots, Friends), clear of
 * every button on the menu, Minecraft's and other mods'. 1.8.9's buttons aren't Flint's widgets, so the strip is drawn after
 * the menu and takes its clicks first; it is placed again whenever the number of buttons changes.</li>
 * <li>Server leave confirmation (General › Confirm before leaving): on a server, Disconnect asks "Leave the server?" first; Yes
 * leaves as Disconnect does, No comes back to the pause menu. Single player leaves at once.</li>
 * </ul>
 */
@Mixin(GameMenuScreen.class)
public abstract class GameMenuScreenMixin extends Screen implements PauseStripHolder {
	/** Minecraft 1.8.9's id for the pause menu's Disconnect (Save and Quit to Title in single player). */
	@Unique
	private static final int DISCONNECT = 1;
	@Unique
	private static final int CONFIRM_ID = 31_102_011;
	/** Set while the confirmed Disconnect runs, so it goes through. */
	@Unique
	private static boolean flint$confirmed;

	@Unique
	private @Nullable PauseStrip flint$strip;
	/** How many buttons the menu had when the strip was last placed. */
	@Unique
	private int flint$seen = -1;

	/**
	 * The Old UI's pause menu ({@code control.PauseLook}, the 1.0.8 look) with Minecraft's own menu chosen over Flint's pause
	 * screen: a "Flint Pause Screen" button at the top right to go back.
	 */
	@Unique
	private static final int FLINT_PAUSE = 31_102_012;

	@Inject(method = "init", at = @At("TAIL"))
	private void flint$addStrip(CallbackInfo ci) {
		flint$strip = null;
		flint$seen = -1;
		if (com.flintclient.client.platform.PauseHost.probing() || ((Object) this).getClass() != GameMenuScreen.class
			|| buttons.isEmpty()) {
			return;
		}
		boolean old = com.flintclient.client.control.PauseLook.old();
		if (com.flintclient.client.control.PauseLook.vanillaSwitch(old)) {
			buttons.add(new ButtonWidget(FLINT_PAUSE, width - 6 - 110, 6, 110, 20, "Flint Pause Screen"));
		}
		if (!com.flintclient.client.control.PauseLook.strip(old)) {
			return;
		}
		try {
			PauseStrip strip = PauseStrip.build(this);
			flint$strip = strip;
			strip.watch(() -> flint$follow());
			flint$follow();
		} catch (RuntimeException | LinkageError e) {
			flint$strip = null;
			LogManager.getLogger("Flint").warn("Flint: couldn't add Flint's strip to Minecraft's pause menu", e);
		}
	}

	/** Places the strip clear of the menu's buttons, again whenever their number changed (other mods add theirs late). */
	@Unique
	private void flint$follow() {
		PauseStrip strip = flint$strip;
		if (strip == null || buttons.size() == flint$seen) {
			return;
		}
		flint$seen = buttons.size();
		List<int[]> boxes = new ArrayList<>();
		for (ButtonWidget button : buttons) {
			if (button.visible) {
				boxes.add(McCompat.widgetBox(button));
			}
		}
		strip.place(boxes.toArray(new int[0][]));
	}

	@Inject(method = "render", at = @At("TAIL"))
	private void flint$paintStrip(int mouseX, int mouseY, float tickDelta, CallbackInfo ci) {
		PauseStrip strip = flint$strip;
		if (strip == null) {
			return;
		}
		try {
			GuiGraphicsExtractor graphics = GuiGraphicsExtractor.get();
			graphics.nextStratum();
			for (MenuScaled part : strip.parts()) {
				if (part.visible) {
					part.paintInner(graphics, mouseX, mouseY, tickDelta);
				}
			}
		} catch (RuntimeException | LinkageError e) {
			flint$strip = null;
			LogManager.getLogger("Flint").warn("Flint: the pause menu's strip stopped", e);
		}
	}

	/** A click on the strip is its own (it lies clear of the menu's buttons); any other goes to the menu as before. */
	@Override
	protected void mouseClicked(int mouseX, int mouseY, int button) {
		PauseStrip strip = flint$strip;
		if (strip != null) {
			try {
				for (MenuScaled part : strip.parts()) {
					if (part.visible && part.active
						&& part.mouseClicked(new MouseButtonEvent(mouseX + 0.5, mouseY + 0.5, button), false)) {
						return;
					}
				}
			} catch (RuntimeException | LinkageError e) {
				flint$strip = null;
				LogManager.getLogger("Flint").warn("Flint: the pause menu's strip stopped", e);
			}
		}
		super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	public int @Nullable [] flint$stripBox() {
		PauseStrip strip = flint$strip;
		return strip == null ? null : strip.guiBox();
	}

	@Inject(method = "buttonClicked", at = @At("HEAD"), cancellable = true)
	private void flint$confirmLeave(ButtonWidget button, CallbackInfo ci) {
		if (button.id == FLINT_PAUSE) {
			// Old UI: back to Flint's pause screen, remembered (the menu shown next goes through PauseHost.swap).
			ci.cancel();
			com.flintclient.client.platform.PauseHost.remember(false);
			Minecraft.getInstance().openScreen(new GameMenuScreen());
			return;
		}
		if (button.id != DISCONNECT || flint$confirmed || !flint$asks()) {
			return;
		}
		ci.cancel();
		Minecraft mc = Minecraft.getInstance();
		ServerListEntry server = mc.getCurrentServerEntry();
		GameMenuScreen pause = (GameMenuScreen) (Object) this;
		mc.openScreen(new ConfirmScreen((yes, id) -> {
			if (yes) {
				((GameMenuScreenMixin) (Object) pause).flint$leave(button);
			} else {
				mc.openScreen(pause);
			}
		}, "Leave the server?", server == null ? "" : server.name, CONFIRM_ID));
	}

	/** Disconnect, as the pause menu's own button does it. */
	@Unique
	private void flint$leave(ButtonWidget button) {
		flint$confirmed = true;
		try {
			buttonClicked(button);
		} catch (Exception e) {
			Minecraft.getInstance().openScreen(null);
		} finally {
			flint$confirmed = false;
		}
	}

	/** On a server (not single player or LAN hosted here) with the setting on. */
	@Unique
	private static boolean flint$asks() {
		try {
			Minecraft mc = Minecraft.getInstance();
			return !mc.isIntegratedServerRunning() && mc.getCurrentServerEntry() != null && Shared.settings().gameBool(GameOptions.LEAVE_CONFIRM);
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}
}
