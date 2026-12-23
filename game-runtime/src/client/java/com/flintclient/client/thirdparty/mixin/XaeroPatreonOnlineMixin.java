package com.flintclient.client.thirdparty.mixin;

import com.flintclient.client.thirdparty.XaeroOnline;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.net.URL;
import java.net.URLConnection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * XaeroLib (bundled with Xaero's Minimap and World Map), when installed: its supporter list, read from Xaero's server while the
 * mods initialise, comes from the copy Flint fetched ahead ({@link XaeroOnline}) when there is one, so the start doesn't wait
 * for the network; otherwise XaeroLib connects itself. Same request, same handling by XaeroLib. If a later XaeroLib reads it
 * differently, this does nothing.
 */
@Pseudo
@Mixin(targets = "xaero.lib.patreon.Patreon", remap = false)
abstract class XaeroPatreonOnlineMixin {
	@WrapOperation(method = "checkPatreon", at = @At(value = "INVOKE", target = "Ljava/net/URL;openConnection()Ljava/net/URLConnection;", remap = false),
		require = 0, remap = false)
	private static URLConnection flint$readAhead(URL url, Operation<URLConnection> original) {
		URLConnection ahead = XaeroOnline.answer(url);
		return ahead != null ? ahead : original.call(url);
	}
}
