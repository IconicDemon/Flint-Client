package com.flintclient.client.mixin.pov;

import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** POV hides the HUD and hand (F1's state) while a recorded POV is shown, and puts it back after. */
@Mixin(Hud.class)
public interface PovHudAccessor {
	@Accessor("isHidden")
	boolean flint$hidden();

	@Accessor("isHidden")
	void flint$setHidden(boolean hidden);
}
