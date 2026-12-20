package com.flintclient.legacy.mixin;

import com.flintclient.legacy.StalePackets;
import com.google.common.util.concurrent.ListenableFuture;
import net.minecraft.network.PacketUtils;
import net.minecraft.util.BlockableEventLoop;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Notes each packet the network thread hands to the client thread, so a world exit can drop exactly those (StalePackets). */
@Mixin(PacketUtils.class)
public abstract class PacketTasks189Mixin {
	@Redirect(method = "ensureOnSameThread", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/util/BlockableEventLoop;executeTask(Ljava/lang/Runnable;)Lcom/google/common/util/concurrent/ListenableFuture;"))
	private static ListenableFuture<?> flint$trackPacketTask(BlockableEventLoop loop, Runnable task) {
		if (loop == net.minecraft.client.Minecraft.getInstance()) {
			// Lag Source: a packet for the game (not the built-in server) reached the network thread now.
			com.flintclient.client.control.feature.lag.NetPulse.arrived(System.nanoTime());
		}
		ListenableFuture<?> future = loop.executeTask(task);
		StalePackets.track(future);
		return future;
	}
}
