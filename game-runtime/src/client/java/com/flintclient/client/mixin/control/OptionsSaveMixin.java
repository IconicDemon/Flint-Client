package com.flintclient.client.mixin.control;

import com.flintclient.client.control.ControlCenter;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Every save of options.txt: while Flint's menu key is unbound in memory because another mod uses Right Shift
 * ({@code feature.MenuKeyYield}), the file keeps the key's default, so the step aside is never written to options.txt
 * ({@code ControlCenter.optionsSaving}). Nothing changes otherwise.
 */
@Mixin(Options.class)
abstract class OptionsSaveMixin {
	@Inject(method = "save()V", at = @At("HEAD"))
	private void flint$beforeSave(CallbackInfo callback) {
		ControlCenter.optionsSaving(true);
	}

	@Inject(method = "save()V", at = @At("RETURN"))
	private void flint$afterSave(CallbackInfo callback) {
		ControlCenter.optionsSaving(false);
	}
}
