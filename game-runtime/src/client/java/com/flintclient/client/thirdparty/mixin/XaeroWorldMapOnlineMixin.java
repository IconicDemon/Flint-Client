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
 * Xaero's World Map, when installed: its update check on the loading screen reads the answer Flint fetched ahead
 * ({@link XaeroOnline}) when there is one; otherwise the World Map connects itself, as always. If a later World Map checks
 * differently, this does nothing.
 */
@Pseudo
@Mixin(targets = "xaero.map.misc.Internet", remap = false)
abstract class XaeroWorldMapOnlineMixin {
	@WrapOperation(method = "checkModVersion", at = @At(value = "INVOKE", target = "Ljava/net/URL;openConnection()Ljava/net/URLConnection;", remap = false),
		require = 0, remap = false)
	private static URLConnection flint$readAhead(URL url, Operation<URLConnection> original) {
		URLConnection ahead = XaeroOnline.answer(url);
		return ahead != null ? ahead : original.call(url);
	}
}
