package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.FullscreenMode;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.platform.Monitor;
import com.mojang.blaze3d.platform.MonitorManager;
import com.mojang.blaze3d.platform.VideoMode;
import com.mojang.blaze3d.platform.Window;
import java.util.Optional;
import org.lwjgl.sdl.SDLVideo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 26.3 (SDL): a Fullscreen Resolution the player picks really switches the display to it. Minecraft's own non-exclusive
 * fullscreen (its Exclusive Fullscreen off, which Flint's Borderless fullscreen keeps it: FullscreenSync) is a borderless window
 * at the desktop's resolution that ignores the picked mode, so a mode other than the screen's own makes this fullscreen
 * exclusive at that mode, as with Exclusive Fullscreen on (FullscreenMode); "Current" or the desktop's own mode stays borderless.
 *
 * <p>Back from exclusive to borderless, the window leaves the exclusive mode first: Minecraft sizes the borderless window from
 * the display's bounds, which until then are the exclusive mode's.
 */
@Mixin(Window.class)
abstract class FullscreenWindowMixin {
	@Shadow
	private Optional<VideoMode> preferredFullscreenVideoMode;
	@Shadow
	@Final
	private MonitorManager monitorManager;
	@Shadow
	@Final
	private long handle;
	@Shadow
	private boolean borderlessFullscreen;
	@Shadow
	private int width;
	@Shadow
	private int height;
	/**
	 * Until when (System.nanoTime) the borderless window's size is checked each frame after leaving exclusive fullscreen: as the
	 * desktop's mode comes back, Windows resizes the window (measured: 2578 × 1458 on a 2560 × 1440 screen) after it was sized.
	 */
	@Unique
	private long flint$settleUntil;

	/** Where Minecraft decides between its borderless window and a fullscreen mode: exclusive when another mode is picked. */
	@ModifyExpressionValue(method = {"useBorderlessFullscreenWindow", "applyFullscreenMode"},
		at = @At(value = "FIELD", target = "Lcom/mojang/blaze3d/platform/Window;exclusiveFullscreen:Z"))
	private boolean flint$exclusiveForPickedMode(boolean exclusive) {
		if (exclusive) {
			return true;
		}
		VideoMode picked = preferredFullscreenVideoMode.orElse(null);
		if (picked == null) {
			return false;
		}
		Monitor monitor = monitorManager.findBestMonitor((Window) (Object) this);
		if (monitor == null || !monitor.videoModes().contains(picked)) {
			// Minecraft falls back to the desktop's mode for a mode this monitor hasn't got: borderless, as for "Current".
			return false;
		}
		VideoMode desktop = monitor.currentMode();
		boolean own = FullscreenMode.screensOwn(true, picked.getWidth(), picked.getHeight(), Math.round(picked.getRefreshRate() * 100),
			desktop.getWidth(), desktop.getHeight(), Math.round(desktop.getRefreshRate() * 100));
		FullscreenMode.log(own ? "borderless at the screen's own " + desktop : "exclusive " + picked + " (picked; the screen's own is " + desktop + ")");
		return !own;
	}

	/** Leaving exclusive fullscreen for the borderless window: out of the exclusive mode before the display's bounds are read. */
	@Inject(method = "applyBorderlessFullscreenWindow", at = @At("HEAD"))
	private void flint$leaveExclusiveFirst(CallbackInfoReturnable<Boolean> cir) {
		if (SDLVideo.SDL_GetWindowFullscreenMode(handle) != null) {
			flint$settleUntil = System.nanoTime() + 3_000_000_000L;
			SDLVideo.SDL_SetWindowFullscreenMode(handle, null);
			SDLVideo.SDL_SyncWindow(handle);
		}
	}

	/**
	 * After Minecraft sized its borderless window: exactly the display's bounds (owner, 11-20). Minecraft makes it one pixel wider
	 * than the screen, which shows on a second monitor to the right; the window now never leaves its own screen.
	 */
	@Inject(method = "applyBorderlessFullscreenWindow", at = @At("RETURN"))
	private void flint$exactBounds(CallbackInfoReturnable<Boolean> cir) {
		flint$fitToDisplay();
		// Windows may move or resize it again over the next frames: checked for a few seconds (flint$settle).
		flint$settleUntil = System.nanoTime() + 3_000_000_000L;
	}

	private void flint$fitToDisplay() {
		Monitor monitor = monitorManager.findBestMonitor((Window) (Object) this);
		if (monitor == null) {
			return;
		}
		try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
			org.lwjgl.sdl.SDL_Rect bounds = org.lwjgl.sdl.SDL_Rect.malloc(stack);
			java.nio.IntBuffer w = stack.mallocInt(1);
			java.nio.IntBuffer h = stack.mallocInt(1);
			java.nio.IntBuffer x = stack.mallocInt(1);
			java.nio.IntBuffer y = stack.mallocInt(1);
			if (!SDLVideo.SDL_GetDisplayBounds(monitor.id(), bounds) || !SDLVideo.SDL_GetWindowSize(handle, w, h)
				|| !SDLVideo.SDL_GetWindowPosition(handle, x, y)) {
				return;
			}
			if (w.get(0) != bounds.w() || h.get(0) != bounds.h() || x.get(0) != bounds.x() || y.get(0) != bounds.y()) {
				SDLVideo.SDL_SetWindowSize(handle, bounds.w(), bounds.h());
				SDLVideo.SDL_SetWindowPosition(handle, bounds.x(), bounds.y());
				FullscreenMode.log("borderless fitted to the display: " + bounds.w() + "x" + bounds.h() + " at " + bounds.x() + "," + bounds.y()
					+ " (was " + w.get(0) + "x" + h.get(0) + " at " + x.get(0) + "," + y.get(0) + ")");
			}
		}
	}

	/**
	 * After Minecraft's setMode made the window exclusive: its size (the mouse's scale) as SDL has it now. Minecraft takes it from
	 * SDL's resize event, which comes a frame later; until then the mouse was scaled by the borderless window's size.
	 */
	@Inject(method = "setMode", at = @At("TAIL"))
	private void flint$exclusiveSizeNow(CallbackInfo ci) {
		if (!((Window) (Object) this).isExclusiveFullscreen()) {
			return;
		}
		try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
			java.nio.IntBuffer w = stack.mallocInt(1);
			java.nio.IntBuffer h = stack.mallocInt(1);
			if (SDLVideo.SDL_GetWindowSize(handle, w, h) && w.get(0) > 0 && h.get(0) > 0) {
				width = w.get(0);
				height = h.get(0);
			}
		}
	}

	/**
	 * Minecraft draws its borderless window one pixel narrower than the window (framebufferWidthPadding: 1 while borderless), as
	 * its window is the screen + 1. Flint's is exactly the screen (flint$fitToDisplay), so the picture fills the whole window:
	 * otherwise the framebuffer is 2559 wide on a 2560 screen and the right-most column isn't drawn.
	 */
	@Inject(method = "framebufferWidthPadding", at = @At("HEAD"), cancellable = true)
	private void flint$noWidthPadding(CallbackInfoReturnable<Integer> cir) {
		cir.setReturnValue(0);
	}

	/** When the borderless window next checks the display's bounds outside the settling seconds (flint$settle), System.nanoTime. */
	@Unique
	private long flint$nextDisplayCheck;

	/**
	 * Each frame for a few seconds after leaving exclusive fullscreen, and once a second after that while the borderless window is
	 * up: the window back to the screen's exact bounds if they changed. Windows resizes it as the desktop's mode comes back, and the
	 * player may change the desktop's resolution (or move or unplug the monitor) while the game is open: the window would keep the
	 * old size, with the game and Flint's UI in one corner or past the screen's edge.
	 */
	@Inject(method = "updateFullscreenIfChanged", at = @At("TAIL"))
	private void flint$settle(CallbackInfo ci) {
		if (!borderlessFullscreen) {
			flint$settleUntil = 0L;
			return;
		}
		long now = System.nanoTime();
		if (flint$settleUntil != 0L && now - flint$settleUntil > 0L) {
			flint$settleUntil = 0L;
		}
		if (flint$settleUntil == 0L) {
			if (now - flint$nextDisplayCheck < 0L) {
				return;
			}
			flint$nextDisplayCheck = now + 1_000_000_000L;
			if ((SDLVideo.SDL_GetWindowFlags(handle) & SDLVideo.SDL_WINDOW_MINIMIZED) != 0) {
				return;
			}
			flint$fitToDisplay();
			return;
		}
		Monitor monitor = monitorManager.findBestMonitor((Window) (Object) this);
		if (monitor == null) {
			return;
		}
		try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
			org.lwjgl.sdl.SDL_Rect bounds = org.lwjgl.sdl.SDL_Rect.malloc(stack);
			java.nio.IntBuffer w = stack.mallocInt(1);
			java.nio.IntBuffer h = stack.mallocInt(1);
			if (!SDLVideo.SDL_GetDisplayBounds(monitor.id(), bounds) || !SDLVideo.SDL_GetWindowSize(handle, w, h)) {
				return;
			}
			if (w.get(0) != bounds.w() || h.get(0) != bounds.h()) {
				SDLVideo.SDL_SetWindowSize(handle, bounds.w(), bounds.h());
				SDLVideo.SDL_SetWindowPosition(handle, bounds.x(), bounds.y());
				FullscreenMode.log("borderless resized back to " + bounds.w() + "x" + bounds.h() + " (Windows had made it " + w.get(0) + "x" + h.get(0) + ")");
			}
		}
	}
}
