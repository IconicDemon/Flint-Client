package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263Toasts;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.Deque;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Toast Control on Minecraft 1.21.1's ToastComponent (what 1.21.2 renamed ToastManager): blocked toasts are never queued,
 * and as many toasts show at once as Toast Count says (Minecraft's 5 slots otherwise). The sound is ToastInstanceMixin's.
 * While a Flint screen is open, the other toasts stay queued ({@code Mc263Toasts.held}).
 */
@Mixin(ToastComponent.class)
abstract class ToastManagerMixin implements Mc263Toasts.Showing {
	@Shadow
	@Final
	private List<?> visible;

	@Inject(method = "addToast", at = @At("HEAD"), cancellable = true)
	private void flint$filter(Toast toast, CallbackInfo callback) {
		if (!Mc263Toasts.allow(toast)) {
			callback.cancel();
		}
	}

	/** A toast held back behind a Flint screen stays queued (render moves waiting toasts onto the screen): no slot yet. */
	@WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Ljava/util/Deque;removeIf(Ljava/util/function/Predicate;)Z"))
	private boolean flint$hold(Deque<Toast> queued, Predicate<Toast> show, Operation<Boolean> original) {
		return original.call(queued, Mc263Toasts.unlessHeld(show));
	}

	@com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = {"freeSlots", "findFreeIndex"}, at = @org.spongepowered.asm.mixin.injection.At(value = "CONSTANT", args = "intValue=5"), require = 0)
	private int flint$slots(int vanilla) {
		return Mc263Toasts.slots(vanilla);
	}

	@Override
	public int flint$newer(Object instance) {
		int at = visible.indexOf(instance);
		return at < 0 ? 0 : visible.size() - 1 - at;
	}
}
