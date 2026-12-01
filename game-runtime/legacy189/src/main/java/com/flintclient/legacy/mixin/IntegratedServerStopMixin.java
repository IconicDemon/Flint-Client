package com.flintclient.legacy.mixin;

import com.google.common.util.concurrent.Futures;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.minecraft.server.integrated.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Save and Quit could freeze 1.8.9 for good (vanilla's race, seen in QA right after a trip to the Nether): the button sends
 * the disconnect and then stops the integrated server, whose {@code stop()} queues "log everyone out" on the server thread and
 * waits for it with no limit. When the server thread handles the disconnect first (it lags behind after loading a dimension),
 * it stops itself as its owner logged out, leaves its loop without running the queue, saves and ends: the client then waits
 * forever on "Saving world". The wait now also ends when the server thread is gone (its own stop already logged the player
 * out); a server that is still running is waited for exactly as before.
 */
@Mixin(IntegratedServer.class)
abstract class IntegratedServerStopMixin {
	@Redirect(method = "stop", at = @At(value = "INVOKE",
		target = "Lcom/google/common/util/concurrent/Futures;getUnchecked(Ljava/util/concurrent/Future;)Ljava/lang/Object;", remap = false))
	private Object flint$waitWhileTheServerRuns(Future<?> task) {
		boolean interrupted = false;
		try {
			while (true) {
				try {
					return task.get(50, TimeUnit.MILLISECONDS);
				} catch (TimeoutException e) {
					// MinecraftServer.getThread() is server-side only: NoSuchMethodError in the client (QA 11-20). The thread by its name.
					Thread thread = com.flintclient.legacy.SavingWorldScreen189.runningServer();
					if (thread == null || !thread.isAlive()) {
						return null;
					}
				} catch (InterruptedException e) {
					// Uninterruptible, as Futures.getUnchecked: the flag is set again once the wait is over.
					interrupted = true;
				} catch (ExecutionException e) {
					// As Futures.getUnchecked: the task's failure, unchecked (the task is done, so this doesn't wait).
					return Futures.getUnchecked(task);
				}
			}
		} finally {
			if (interrupted) {
				Thread.currentThread().interrupt();
			}
		}
	}
}
