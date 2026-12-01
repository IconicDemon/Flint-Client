package com.flintclient.legacy.mixin;

import com.flintclient.client.control.feature.EnchantLevels;
import com.flintclient.legacy.Flint;
import com.flintclient.legacy.mods.Glint;
import net.minecraft.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Glint's numbers for enchantment levels on 1.8.9: "Sharpness 5" for "Sharpness V" in tooltips when it is on. */
@Mixin(Enchantment.class)
abstract class EnchantLevel189Mixin {
	@Inject(method = "getName(I)Ljava/lang/String;", at = @At("RETURN"), cancellable = true, require = 0)
	private void flint$numericLevel(int level, CallbackInfoReturnable<String> cir) {
		if (!Flint.ready()) {
			return;
		}
		Glint glint = Flint.modules().glint;
		try {
			if (glint.enabled() && glint.numericLevels.on() && cir.getReturnValue() != null) {
				cir.setReturnValue(EnchantLevels.numericName(cir.getReturnValue(), level));
			}
		} catch (RuntimeException e) {
			Flint.fault(glint, e);
		}
	}
}
