package com.flintclient.legacy.mixin;

import com.flintclient.legacy.mods.Glint;
import net.minecraft.client.render.entity.ItemRenderer;
import net.minecraft.client.render.model.block.BakedModel;
import net.minecraft.resource.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Glint on items (held, dropped, in menus): off, or the glint's brightness in Glint's colour (Default leaves Minecraft's). */
@Mixin(ItemRenderer.class)
abstract class GlintItem189Mixin {
	@Inject(method = "renderEnchantmentGlint", at = @At("HEAD"), cancellable = true)
	private void flint$off(BakedModel model, CallbackInfo ci) {
		if (!Glint.drawn(false)) {
			ci.cancel();
		}
	}

	@ModifyArg(method = "renderEnchantmentGlint", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/render/texture/TextureManager;bind(Lnet/minecraft/resource/Identifier;)V", ordinal = 0))
	private Identifier flint$texture(Identifier vanilla) {
		return Glint.texture(false, vanilla);
	}

	@ModifyArg(method = "renderEnchantmentGlint", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/render/entity/ItemRenderer;render(Lnet/minecraft/client/render/model/block/BakedModel;I)V"), index = 1)
	private int flint$color(int vanilla) {
		int rgb = Glint.color(false);
		return rgb < 0 ? vanilla : 0xFF000000 | rgb;
	}
}
