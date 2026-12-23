package com.flintclient.legacy.mixin;

import com.flintclient.legacy.ToastHold189;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ToastGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft 1.8.9's achievement pop-up and tutorial hint wait behind Flint's screens ({@link ToastHold189}): not drawn while one
 * is open, and its start moved on by each frame held, so the time it has shown stands still. An achievement that came while
 * held starts its three seconds when it shows (never earlier: 1.8.9 drops one whose start lies ahead); a tutorial hint keeps
 * Minecraft's own delay before it slides in.
 */
@Mixin(ToastGui.class)
abstract class ToastHold189Mixin {
	@Shadow
	private long startTime;
	@Shadow
	private boolean tutorial;
	/** Whether the last frame held the pop-up back, and when (Minecraft.getTime, milliseconds). */
	@Unique
	private boolean flint$held;
	@Unique
	private long flint$heldAt;

	@Inject(method = "render", at = @At("HEAD"), cancellable = true)
	private void flint$hold(CallbackInfo callback) {
		long now = Minecraft.getTime();
		if (flint$held && startTime != 0L) {
			long moved = startTime + (now - flint$heldAt);
			startTime = tutorial ? moved : Math.min(moved, now);
		}
		flint$held = ToastHold189.held();
		if (flint$held) {
			flint$heldAt = now;
			callback.cancel();
		}
	}
}
