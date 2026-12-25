package com.flintclient.client.mixin;

import com.flintclient.client.FlintClient;
import com.flintclient.client.compat.McCompat;
import com.flintclient.client.platform.PauseHost;
import com.flintclient.client.ui.widget.MenuScaled;
import com.flintclient.client.ui.widget.PauseStrip;
import com.flintclient.client.ui.widget.WidgetVisibility;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft's own pause menu, which stays Minecraft's (1.0.9: buttons, order, layout and sounds untouched). Flint adds only its
 * strip of actions at the bottom ({@link PauseStrip}: Invite friends, Flint menu, Screenshots, Friends), kept clear of every
 * other control on the menu. Buttons other mods add after the menu's own set-up (Fabric's screen events) are seen at the next
 * frame: the strip is placed again whenever the menu's number of controls changes. Not while Flint lays the menu out out of
 * sight, not on the pause without a menu (F3 + Esc: no buttons), and only on the exact vanilla class.
 */
@Mixin(PauseScreen.class)
abstract class PauseScreenFlintStripMixin extends Screen {
	@Unique
	private @Nullable PauseStrip flint$strip;
	/** How many controls the menu had when the strip was last placed. */
	@Unique
	private int flint$seen = -1;

	protected PauseScreenFlintStripMixin(Component title) {
		super(title);
	}

	@Inject(method = "init", at = @At("TAIL"))
	private void flint$addStrip(CallbackInfo callback) {
		flint$strip = null;
		flint$seen = -1;
		// The Old UI's pause menu (control.PauseLook) has no strip: Flint's own pause screen, or the switch back to it.
		if (!com.flintclient.client.control.PauseLook.strip(com.flintclient.client.control.PauseLook.old())
			|| PauseHost.probing() || ((Object) this).getClass() != PauseScreen.class || !flint$hasButtons()) {
			return;
		}
		try {
			PauseStrip strip = PauseStrip.build(this);
			for (MenuScaled part : strip.parts()) {
				addRenderableWidget(part);
			}
			flint$strip = strip;
			strip.watch(() -> flint$follow());
			flint$follow();
		} catch (RuntimeException | LinkageError e) {
			flint$strip = null;
			FlintClient.LOGGER.warn("Flint: couldn't add Flint's strip to Minecraft's pause menu", e);
		}
	}

	/** Whether the menu has buttons (the pause without a menu has none). */
	@Unique
	private boolean flint$hasButtons() {
		for (GuiEventListener child : children()) {
			if (child instanceof AbstractButton) {
				return true;
			}
		}
		return false;
	}

	/** Places the strip clear of the menu's other controls, again whenever their number changed. */
	@Unique
	private void flint$follow() {
		PauseStrip strip = flint$strip;
		if (strip == null) {
			return;
		}
		int count = children().size();
		if (count == flint$seen) {
			return;
		}
		flint$seen = count;
		List<int[]> boxes = new ArrayList<>();
		for (GuiEventListener child : children()) {
			if (child instanceof AbstractWidget widget && WidgetVisibility.get(widget) && !strip.owns(widget)) {
				boxes.add(McCompat.widgetBox(widget));
			}
		}
		strip.place(boxes.toArray(new int[0][]));
	}
}
