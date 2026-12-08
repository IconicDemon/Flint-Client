package com.flintclient.legacy.mixin;

import com.google.common.collect.ImmutableSet;
import java.util.Set;
import net.minecraft.client.resource.pack.BuiltInResourcePack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The built-in pack also answers for Flint's namespace, from this jar's assets (it already reads the jar's classpath). 1.8.9 has no
 * mod resource loading, so without this Flint's sounds.json and its sound files (the menus' sounds, Winter Music's streamed
 * tracks) stay unknown to the sound manager. A resource pack can still replace them, as on every other line.
 */
@Mixin(BuiltInResourcePack.class)
public abstract class BuiltInPackNamespaces189Mixin {
	private static Set<String> flint$namespaces;

	@Inject(method = "getNamespaces", at = @At("RETURN"), cancellable = true)
	private void flint$addFlint(CallbackInfoReturnable<Set<String>> cir) {
		Set<String> vanilla = cir.getReturnValue();
		if (vanilla.contains("flintclient")) {
			return;
		}
		if (flint$namespaces == null) {
			flint$namespaces = ImmutableSet.<String>builder().addAll(vanilla).add("flintclient").build();
		}
		cir.setReturnValue(flint$namespaces);
	}
}
