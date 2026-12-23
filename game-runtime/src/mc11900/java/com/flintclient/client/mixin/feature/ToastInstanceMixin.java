package com.flintclient.client.mixin.feature;

import com.flintclient.client.compat.Pose2D;
import com.flintclient.client.compat.v1190.ShowingToasts;
import com.flintclient.client.control.platform.Mc263Toasts;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import net.minecraft.client.sounds.SoundManager;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Toast Control on each toast (Minecraft 1.19 (1.19.0)'s ToastComponent.ToastInstance, which draws its toast and works out its
 * slide in one render call): drawn where the module puts it, kept up for Force Time whatever it wants, silent when sound is
 * off, and with Top Down every toast already showing slides in again when a new one arrives. 1.19.0 hands render the toast's
 * slot (its instance has no index: 1.19.1 added one) and places a toast on the model-view pose (its items are drawn through
 * that pose, not the GUI one), so the module places it there too. Which toasts came after this one: {@link ShowingToasts}. A
 * toast that isn't Flint's waits while a Flint screen is open ({@code Mc263Toasts.held}): not drawn, and its clocks stopped,
 * so it carries on where it was once the screen closes (1.19.0 moves a waiting toast into a free slot itself, so a held one
 * waits there).
 */
@Mixin(targets = "net.minecraft.client.gui.components.toasts.ToastComponent$ToastInstance")
abstract class ToastInstanceMixin {
	/** Toasts made so far: one more than any toast's own number means a newer one arrived. */
	@Unique
	private static int flint$made;
	/** The model-view pose as a 2D pose for Mc263Toasts.place (one: Minecraft keeps a single model-view stack). */
	@Unique
	private static @Nullable Pose2D flint$view;

	@Shadow
	@Final
	private Toast toast;
	@Shadow
	private long animationTime;
	@Shadow
	private long visibleTime;
	@Unique
	private int flint$number;
	@Unique
	private long flint$since;
	/** Held back behind a Flint screen, and since when (System.nanoTime, the clock under Minecraft's Util.getMillis). */
	@Unique
	private boolean flint$held;
	@Unique
	private long flint$heldSince;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void flint$made(CallbackInfo callback) {
		flint$number = ++flint$made;
		ShowingToasts.shown(this);
	}

	@Inject(method = "render", at = @At("HEAD"), cancellable = true)
	private void flint$restart(int screenWidth, int slot, PoseStack pose, CallbackInfoReturnable<Boolean> callback) {
		// One coming back after it waited, or a new one, comes on in its turn: one every 250 ms, the rest waiting with their clocks
		// stopped (fit review 12-22: three held toasts came back at once over the top of a 1024 x 768 window).
		boolean waits = Mc263Toasts.held(toast)
			|| (flint$held || flint$since == 0) && !Mc263Toasts.turn();
		if (waits) {
			// Neither drawn nor timed while held (its sound waits too), and it isn't done.
			if (!flint$held) {
				flint$held = true;
				flint$heldSince = System.nanoTime();
			}
			callback.setReturnValue(false);
			return;
		}
		if (flint$held) {
			// Back: its clocks move on by the time it was held, so it slides and stays as if never stopped.
			flint$held = false;
			long nanos = System.nanoTime() - flint$heldSince;
			long millis = nanos / 1_000_000L;
			if (animationTime != -1L) {
				animationTime += millis;
			}
			if (visibleTime != -1L) {
				visibleTime += millis;
			}
			if (flint$since != 0) {
				flint$since += nanos;
				// It was on screen before it waited: it slides in again (silently) rather than popping back at its place.
				Mc263Toasts.replay(toast);
				animationTime = -1L;
			}
		}
		if (flint$since == 0) {
			flint$since = System.nanoTime();
		}
		if (flint$number != flint$made) {
			flint$number = flint$made;
			if (Mc263Toasts.topDown()) {
				animationTime = -1L;
			}
		}
	}

	/** The toast is done (its slot is emptied). */
	@Inject(method = "render", at = @At("RETURN"))
	private void flint$gone(int screenWidth, int slot, PoseStack pose, CallbackInfoReturnable<Boolean> callback) {
		if (callback.getReturnValueZ()) {
			ShowingToasts.gone(this);
		}
	}

	/** Force Time: shown for at least that long, whatever the toast wants. */
	@WrapOperation(method = "render", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/gui/components/toasts/Toast;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/gui/components/toasts/ToastComponent;J)Lnet/minecraft/client/gui/components/toasts/Toast$Visibility;"))
	private Toast.Visibility flint$forced(Toast self, PoseStack pose, ToastComponent manager, long visibleMillis, Operation<Toast.Visibility> original) {
		Toast.Visibility wanted = original.call(self, pose, manager, visibleMillis);
		long forced = Mc263Toasts.forcedMillis();
		return forced > 0 && (System.nanoTime() - flint$since) / 1_000_000L <= forced ? Toast.Visibility.SHOW : wanted;
	}

	@WrapWithCondition(method = "render", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/gui/components/toasts/Toast$Visibility;playSound(Lnet/minecraft/client/sounds/SoundManager;)V"))
	private boolean flint$sound(Toast.Visibility visibility, SoundManager sounds) {
		return Mc263Toasts.slideSound(toast);
	}

	/** Where the toast is drawn: the model-view pose Minecraft moves to its slot, moved where the module puts it instead. */
	@WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(DDD)V"))
	private void flint$place(PoseStack view, double x, double y, double z, Operation<Void> original,
		@Local(argsOnly = true, ordinal = 0) int screenWidth, @Local(argsOnly = true, ordinal = 1) int slot) {
		int newer = ((Mc263Toasts.Showing) Minecraft.getInstance().getToasts()).flint$newer(this);
		float portion = toast.width() == 0 ? 1.0F : (screenWidth - (float) x) / toast.width();
		Pose2D pose = flint$view;
		if (pose == null || pose.stack() != view) {
			pose = new Pose2D(view);
			flint$view = pose;
		}
		Mc263Toasts.place(pose.sync(), toast, slot, portion, screenWidth, newer, (float) x, (float) y);
		original.call(view, 0.0, 0.0, z);
	}
}
