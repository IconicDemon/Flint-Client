package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.FullscreenMode;
import com.flintclient.client.control.platform.FullscreenMode.Kind;
import com.flintclient.client.control.platform.FullscreenMode.SpaceStep;
import com.flintclient.client.control.platform.MacFullscreen;
import com.mojang.blaze3d.platform.Monitor;
import com.mojang.blaze3d.platform.VideoMode;
import com.mojang.blaze3d.platform.Window;
import java.util.Optional;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWVidMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 26.1 (1.21.x and 1.19.x carry the same class as FullscreenModeMixin): Flint's Borderless fullscreen. Minecraft's
 * own code decides everything about a resolution change, as in vanilla: when it applies (F11; Video Settings' Fullscreen
 * Resolution when the screen closes: changeFullscreenVideoMode), which monitor and video mode (findBestMonitor,
 * getPreferredVidMode), and the windowed size it keeps and puts back (setMode). Flint only replaces the one GLFW call that makes
 * the window: with the switch on and that mode the screen's own ("Current", or the desktop's mode picked), it is an undecorated
 * window over the whole monitor at the desktop's resolution, as 26.x's own non-exclusive fullscreen (Alt+Tab is instant, Windows
 * composes the game like any window, so a screen capture gets every frame), exactly the monitor's bounds (GLFW's undecorated
 * window is a WS_POPUP with no frame), so Windows can promote it to independent flip instead of composing each frame a refresh
 * late; a capture still sees it. Any other mode, or the switch off: Minecraft's own exclusive call, unchanged.
 *
 * <p>The smoothing around it: the window's place (the monitor the next change picks), size (the mouse's scale) and framebuffer
 * are read back afterwards (Minecraft sets them to the picked mode before asking, and a borderless window that didn't change size
 * or place sends no event); the screen's own mode is never read from an exclusive window; Flint's switch changed while
 * fullscreen makes the window again through Minecraft's changeFullscreenVideoMode; and for a few seconds after leaving
 * exclusive, the borderless window is put back if Windows resized it. That window is Windows' only (FullscreenMode.ownWindow):
 * on Linux it is the window system's own fullscreen at the desktop's mode, and on macOS the system's full-screen Space
 * (FullscreenMode.fullscreenSpace, MacFullscreen), the only calls here that are not GLFW's.
 *
 * <p>Minecraft's own non-exclusive fullscreen here is GLFW's soft fullscreen, a window hint that never switches the display's
 * mode and can't be changed once the window exists (GLFW 3.5: "Invalid window attribute 0x00020010"), so the window is made
 * without it (SoftFullscreenMixin) and Flint makes the borderless window, as on 1.21.x.
 */
@Mixin(Window.class)
abstract class FullscreenWindowMixin {
	@Shadow
	private Optional<VideoMode> preferredFullscreenVideoMode;
	@Shadow
	private int x;
	@Shadow
	private int y;
	@Shadow
	private int width;
	@Shadow
	private int height;
	@Shadow
	private int framebufferWidth;
	@Shadow
	private int framebufferHeight;
	@Shadow
	private boolean dirty;
	@Shadow
	private int windowedX;
	@Shadow
	private int windowedY;
	@Shadow
	private int windowedWidth;
	@Shadow
	private int windowedHeight;
	@Shadow
	private boolean fullscreen;
	@Shadow
	private boolean actuallyFullscreen;

	@Unique
	private boolean flint$borderless;
	/** macOS: into the full-screen Space once setMode is done (flint$intoSpace). */
	@Unique
	private boolean flint$enterSpace;
	/** macOS: whether Flint last asked for the full-screen Space, and whether the window was in it at the last frame (flint$followSpace). */
	@Unique
	private boolean flint$spaceAsked;
	@Unique
	private boolean flint$spaceSeen;
	/** macOS: until when (System.nanoTime) the window should be in its full-screen Space after Flint asked; 0: not waiting (flint$spaceCheck). */
	@Unique
	private long flint$spaceBy;
	/** macOS: the Space was not taken with the game in the background: asked again once the game is in front. */
	@Unique
	private boolean flint$spaceLater;
	/** macOS: the Space was not taken with the game in front: Minecraft's own fullscreen for the rest of the session. */
	@Unique
	private boolean flint$spaceRefused;
	/** macOS: the Space was asked for a second time since the last setMode (FullscreenMode.spaceStep). */
	@Unique
	private boolean flint$spaceAgain;
	/** What the last setMode made (Flint's switch changed while fullscreen: made again when this would change). */
	@Unique
	private Kind flint$applied = Kind.WINDOWED;
	@Unique
	private boolean flint$switchSeen = true;
	/** The desktop's own mode of the monitor last seen (GLFW reports the exclusive mode while one is on: FullscreenMode.desktopSource). */
	@Unique
	private long flint$desktopOf;
	@Unique
	private int flint$desktopW;
	@Unique
	private int flint$desktopH;
	@Unique
	private int flint$desktopHz;
	/**
	 * Until when (System.nanoTime) the borderless window's size is checked each frame after leaving exclusive fullscreen: as the
	 * desktop's mode comes back, Windows fits the window to the monitor (2560 wide, not 2561), after the window was sized.
	 */
	@Unique
	private long flint$settleUntil;
	@Unique
	private long flint$handle;
	/** Where the borderless window's monitor was when it was made (a monitor moved in Windows' display layout: made again). */
	@Unique
	private int flint$monitorX;
	@Unique
	private int flint$monitorY;
	/** When the borderless window next checks its monitor's desktop mode (flint$followDesktop), System.nanoTime. */
	@Unique
	private long flint$nextDesktopCheck;
	/** Linux, just out of fullscreen: the place and size Minecraft asked for and the fullscreen size (flint$windowedAgain). */
	@Unique
	private int[] flint$restore;
	/** Until when (System.nanoTime) flint$windowedAgain looks; 0: not now. */
	@Unique
	private long flint$restoreUntil;
	/** Windows, exclusive fullscreen: its monitor (0: not exclusive), the mode asked, and the hold's watch (flint$holdExclusive). */
	@Unique
	private long flint$exclusiveOn;
	@Unique
	private int flint$exclusiveW;
	@Unique
	private int flint$exclusiveH;
	@Unique
	private int flint$exclusiveHz;
	@Unique
	private long flint$exclusiveWatchUntil;
	@Unique
	private long flint$exclusiveNextCheck;
	@Unique
	private int flint$exclusiveFits;

	/**
	 * Windows, while exclusive fullscreen is on (FullscreenMode.holdExclusive): each frame for a few seconds after it was made,
	 * then once a second, its window must be exactly over its monitor at the display's mode. A window left at another size or
	 * place (Windows fits windows to the smaller desktop after the mode change, and its launcher was refitted then) shows
	 * one corner of the picture or black; it is fitted back with GLFW's own call (the same monitor and mode: GLFW sets the mode
	 * if it isn't on and puts the window over the monitor), and the resize reaches Minecraft through its GLFW callbacks.
	 * Minimised or in the background: left to Windows (the desktop's mode is back until the game is in front again). At most
	 * FullscreenMode.EXCLUSIVE_FITS times per setMode, so nothing is fought over.
	 */
	@Unique
	private void flint$holdExclusive() {
		if (flint$exclusiveOn == 0L || flint$handle == 0L) {
			return;
		}
		long now = System.nanoTime();
		if (now - flint$exclusiveWatchUntil >= 0L) {
			if (now - flint$exclusiveNextCheck < 0L) {
				return;
			}
			flint$exclusiveNextCheck = now + 1_000_000_000L;
		}
		if (GLFW.glfwGetWindowMonitor(flint$handle) != flint$exclusiveOn) {
			flint$exclusiveOn = 0L;
			return;
		}
		if (GLFW.glfwGetWindowAttrib(flint$handle, GLFW.GLFW_ICONIFIED) != 0 || GLFW.glfwGetWindowAttrib(flint$handle, GLFW.GLFW_FOCUSED) == 0) {
			return;
		}
		GLFWVidMode mode = GLFW.glfwGetVideoMode(flint$exclusiveOn);
		if (mode == null) {
			return;
		}
		int[] a = new int[1];
		int[] b = new int[1];
		GLFW.glfwGetMonitorPos(flint$exclusiveOn, a, b);
		int monX = a[0];
		int monY = b[0];
		GLFW.glfwGetWindowPos(flint$handle, a, b);
		int winX = a[0];
		int winY = b[0];
		GLFW.glfwGetWindowSize(flint$handle, a, b);
		if (!FullscreenMode.exclusiveOff(winX, winY, a[0], b[0], monX, monY, mode.width(), mode.height())) {
			return;
		}
		if (flint$exclusiveFits >= FullscreenMode.EXCLUSIVE_FITS) {
			return;
		}
		flint$exclusiveFits++;
		GLFW.glfwSetWindowMonitor(flint$handle, flint$exclusiveOn, 0, 0, flint$exclusiveW, flint$exclusiveH, flint$exclusiveHz);
		int[] c = new int[1];
		int[] d = new int[1];
		GLFW.glfwGetWindowSize(flint$handle, c, d);
		GLFWVidMode after = GLFW.glfwGetVideoMode(flint$exclusiveOn);
		FullscreenMode.log("exclusive " + flint$exclusiveW + "x" + flint$exclusiveH + " fitted back over its mode (the window was " + a[0] + "x"
			+ b[0] + " at " + winX + "," + winY + " on a " + mode.width() + "x" + mode.height() + " display at " + monX + "," + monY + "); now "
			+ c[0] + "x" + d[0] + ", display " + (after == null ? "?" : after.width() + "x" + after.height()));
	}

	/**
	 * Each frame for a few seconds after leaving fullscreen on Linux (FullscreenMode.askWindowedAgain): once the window manager has
	 * the window back as a window (no longer the fullscreen size), if it isn't the size Minecraft asked for, the place and size are
	 * asked for once more. At most once per F11, and not for a maximised window: nothing is fought over.
	 */
	@Unique
	private void flint$windowedAgain() {
		if (flint$restoreUntil == 0L) {
			return;
		}
		if (System.nanoTime() - flint$restoreUntil > 0L || GLFW.glfwGetWindowMonitor(flint$handle) != 0) {
			flint$restoreUntil = 0L;
			return;
		}
		int[] w = new int[1];
		int[] h = new int[1];
		GLFW.glfwGetWindowSize(flint$handle, w, h);
		int[] r = flint$restore;
		if (w[0] == r[2] && h[0] == r[3] || w[0] == r[4] && h[0] == r[5]) {
			return; // as asked (it may still change once the window's frame is back), or not out of fullscreen yet
		}
		flint$restoreUntil = 0L;
		if (GLFW.glfwGetWindowAttrib(flint$handle, GLFW.GLFW_MAXIMIZED) != 0) {
			return;
		}
		GLFW.glfwSetWindowPos(flint$handle, r[0], r[1]);
		GLFW.glfwSetWindowSize(flint$handle, r[2], r[3]);
		FullscreenMode.log("windowed " + r[2] + "x" + r[3] + " at " + r[0] + "," + r[1] + " asked again (the window manager made it " + w[0] + "x"
			+ h[0] + ")");
	}


	/**
	 * macOS, while the window is in its full-screen Space: fullscreen at the screen's own mode again (Video Settings closing, Flint's
	 * switch) changes nothing, and windowed (F11) is out of the Space, where macOS puts back the window's place and size; Minecraft's
	 * own setMode would first take the window out of the Space and then make it GLFW's. A resolution the player picked (exclusive)
	 * goes Minecraft's way, which leaves the Space first. The first setMode (the window just made) is never in a Space.
	 */
	@Inject(method = "setMode", at = @At("HEAD"), cancellable = true)
	private void flint$space(CallbackInfo ci) {
		if (!FullscreenMode.fullscreenSpace() || flint$handle == 0L || !MacFullscreen.inSpace(flint$handle)) {
			return;
		}
		Window window = (Window) (Object) this;
		if (window.isFullscreen()) {
			Monitor monitor = window.findBestMonitor();
			if (monitor == null || !flint$desktop(flint$handle, monitor.getMonitor())) {
				return;
			}
			VideoMode mode = monitor.getPreferredVidMode(preferredFullscreenVideoMode);
			if (FullscreenMode.kind(true, FullscreenMode.borderlessOn(), preferredFullscreenVideoMode.isPresent(), mode.getWidth(), mode.getHeight(),
				mode.getRefreshRate(), flint$desktopW, flint$desktopH, flint$desktopHz) != Kind.BORDERLESS) {
				return;
			}
			flint$applied = Kind.BORDERLESS;
			FullscreenMode.log("fullscreen: already in the macOS full-screen Space");
			ci.cancel();
			return;
		}
		flint$applied = Kind.WINDOWED;
		flint$spaceAsked = false;
		MacFullscreen.toggle(flint$handle);
		FullscreenMode.log("windowed: out of the macOS full-screen Space (macOS puts back the window's place and size)");
		ci.cancel();
	}

	/** macOS: into the full-screen Space after Minecraft's setMode (flint$setMonitor), once it has cleared the resizable bit. */
	@Inject(method = "setMode", at = @At("RETURN"))
	private void flint$intoSpace(CallbackInfo ci) {
		if (!flint$enterSpace) {
			return;
		}
		flint$enterSpace = false;
		flint$spaceAsked = true;
		MacFullscreen.allowSpace(flint$handle);
		MacFullscreen.toggle(flint$handle);
		flint$spaceBy = System.nanoTime() + MacFullscreen.SPACE_WAIT_NANOS;
	}

	/**
	 * macOS, each frame: the Space Flint asked for is checked once its time is up (FullscreenMode.spaceStep). Not in it with the
	 * game in the background (a game started in fullscreen that is not in front, or the screen locked): asked again once the game
	 * is in front, so the window never stays a window while Minecraft's switch says fullscreen. Not in it with the game in front:
	 * asked once more, then Minecraft's own fullscreen (GLFW's, at the screen's mode) for the rest of the session, so F11 never
	 * does nothing.
	 */
	@Unique
	private void flint$spaceCheck() {
		if (flint$handle == 0L || flint$spaceBy == 0L && !flint$spaceLater) {
			return;
		}
		boolean in = MacFullscreen.inSpace(flint$handle);
		SpaceStep step = FullscreenMode.spaceStep(flint$spaceLater, flint$spaceBy != 0L && System.nanoTime() - flint$spaceBy >= 0L, in,
			fullscreen, GLFW.glfwGetWindowAttrib(flint$handle, GLFW.GLFW_FOCUSED) != 0, flint$spaceAgain);
		if (step == SpaceStep.WAIT) {
			return;
		}
		flint$spaceBy = 0L;
		flint$spaceLater = false;
		flint$spaceSeen = in;
		if (step == SpaceStep.LATER) {
			flint$spaceLater = true;
			FullscreenMode.log("fullscreen: macOS did not take the window into its full-screen Space with the game in the background; asked"
				+ " again once the game is in front");
		} else if (step == SpaceStep.ASK_AGAIN) {
			flint$spaceAsked = true;
			flint$spaceAgain = true;
			MacFullscreen.allowSpace(flint$handle);
			MacFullscreen.toggle(flint$handle);
			flint$spaceBy = System.nanoTime() + MacFullscreen.SPACE_WAIT_NANOS;
			FullscreenMode.log("fullscreen: into the macOS full-screen Space again, the game in front");
		} else if (step == SpaceStep.REFUSED) {
			flint$spaceRefused = true;
			FullscreenMode.log("fullscreen: macOS did not take the window into its full-screen Space with the game in front; Minecraft's own"
				+ " fullscreen for the rest of this session");
			dirty = true;
			((Window) (Object) this).changeFullscreenVideoMode();
		}
	}

	/**
	 * macOS, each frame: the player took the window in or out of its full-screen Space macOS's own way (the green button, Control-
	 * Command-F, the Window menu), not with F11. Minecraft's fullscreen switch follows (as F11 sets it, and the option Video Settings
	 * shows), so the next F11 does what it says instead of nothing. Flint's own way in and out changes nothing here.
	 */
	@Unique
	private void flint$followSpace() {
		if (flint$handle == 0L || !FullscreenMode.fullscreenSpace() || flint$spaceBy != 0L || flint$spaceLater) {
			return; // Flint's own request still settling (flint$spaceCheck)
		}
		boolean in = MacFullscreen.inSpace(flint$handle);
		if (in == flint$spaceSeen) {
			return;
		}
		flint$spaceSeen = in;
		if (in == flint$spaceAsked) {
			return;
		}
		flint$spaceAsked = in;
		fullscreen = in;
		actuallyFullscreen = in;
		flint$applied = in ? Kind.BORDERLESS : Kind.WINDOWED;
		net.minecraft.client.Minecraft.getInstance().options.fullscreen().set(in);
		FullscreenMode.log((in ? "fullscreen: into" : "windowed: out of") + " the macOS full-screen Space by macOS's own control; Minecraft's"
			+ " fullscreen switch follows");
	}

	/**
	 * macOS, Minecraft starting in fullscreen at the screen's own resolution (Borderless fullscreen on, no resolution picked): the
	 * window is made as a window, and Minecraft's first setMode takes it into the full-screen Space (flint$setMonitor). Made on the
	 * monitor, as vanilla makes it, the display's mode would change at start, and change back before the Space.
	 */
	@ModifyArg(method = "createWindow", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J", remap = false),
		index = 3)
	private long flint$createAsWindow(long monitor) {
		if (monitor == 0L || !FullscreenMode.fullscreenSpace() || !FullscreenMode.borderlessOn() || preferredFullscreenVideoMode.isPresent()) {
			return monitor;
		}
		FullscreenMode.log("starting in fullscreen: made as a window first, then into the macOS full-screen Space (no mode change)");
		return 0L;
	}

	/** While Flint's borderless window is up it counts as fullscreen, so switching again doesn't take it for the windowed size. */
	@Redirect(method = "setMode", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwGetWindowMonitor(J)J", remap = false))
	private long flint$monitorNow(long handle) {
		return flint$borderless ? 1L : GLFW.glfwGetWindowMonitor(handle);
	}

	@Redirect(method = "setMode", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSetWindowMonitor(JJIIIII)V", remap = false))
	private void flint$setMonitor(long handle, long monitor, int x, int y, int width, int height, int refreshRate) {
		flint$handle = handle;
		flint$exclusiveOn = 0L;
		flint$spaceAsked = false;
		flint$spaceBy = 0L;
		flint$spaceLater = false;
		flint$spaceAgain = false;
		boolean switchOn = FullscreenMode.borderlessOn();
		flint$switchSeen = switchOn;
		Kind kind = monitor == 0 ? Kind.WINDOWED : flint$desktop(handle, monitor) ? FullscreenMode.kind(true, switchOn,
			preferredFullscreenVideoMode.isPresent(), width, height, refreshRate, flint$desktopW, flint$desktopH, flint$desktopHz) : Kind.EXCLUSIVE;
		flint$applied = kind;
		if (kind == Kind.BORDERLESS && FullscreenMode.fullscreenSpace() && !flint$spaceRefused) {
			// macOS: the system's full-screen Space at the screen's own resolution, entered once setMode is done (flint$intoSpace).
			if (GLFW.glfwGetWindowMonitor(handle) != 0) {
				// Made fullscreen at creation (Minecraft started in fullscreen): a window again first, at Minecraft's windowed place.
				GLFW.glfwSetWindowMonitor(handle, 0, windowedX, windowedY, windowedWidth, windowedHeight, GLFW.GLFW_DONT_CARE);
			}
			flint$enterSpace = true;
			flint$readBack(handle);
			FullscreenMode.log("fullscreen: into the macOS full-screen Space at the screen's own " + flint$desktopW + "x" + flint$desktopH + "@"
				+ flint$desktopHz + " (no mode change)");
			return;
		}
		if (kind == Kind.BORDERLESS && !FullscreenMode.ownWindow()) {
			// Linux: the window system's own fullscreen at the desktop's mode, which GLFW makes without a mode change.
			if (flint$borderless) {
				GLFW.glfwSetWindowAttrib(handle, GLFW.GLFW_DECORATED, GLFW.GLFW_TRUE);
				flint$borderless = false;
			}
			GLFW.glfwSetWindowAttrib(handle, GLFW.GLFW_AUTO_ICONIFY, FullscreenMode.minimiseOnFocusLoss() ? GLFW.GLFW_TRUE : GLFW.GLFW_FALSE);
			GLFW.glfwSetWindowMonitor(handle, monitor, 0, 0, flint$desktopW, flint$desktopH, flint$desktopHz);
			flint$readBack(handle);
			FullscreenMode.log("fullscreen at the screen's own " + flint$desktopW + "x" + flint$desktopH + "@" + flint$desktopHz
				+ " (the window system's, no mode change); window " + this.width + "x" + this.height + ", framebuffer " + framebufferWidth + "x"
				+ framebufferHeight);
			return;
		}
		GLFW.glfwSetWindowAttrib(handle, GLFW.GLFW_AUTO_ICONIFY, GLFW.GLFW_TRUE);
		if (kind == Kind.BORDERLESS) {
			int[] left = new int[1];
			int[] top = new int[1];
			if (GLFW.glfwGetWindowMonitor(handle) != 0) {
				// From exclusive fullscreen: back to a window first (the desktop's mode comes back with it).
				flint$settleUntil = System.nanoTime() + 3_000_000_000L;
				GLFW.glfwGetMonitorPos(monitor, left, top);
				GLFW.glfwSetWindowMonitor(handle, 0, left[0], top[0], flint$desktopW, flint$desktopH, GLFW.GLFW_DONT_CARE);
			}
			GLFW.glfwGetMonitorPos(monitor, left, top);
			flint$monitorX = left[0];
			flint$monitorY = top[0];
			if (!flint$borderless) {
				GLFW.glfwSetWindowAttrib(handle, GLFW.GLFW_DECORATED, GLFW.GLFW_FALSE);
			}
			GLFW.glfwSetWindowMonitor(handle, 0, left[0], top[0], flint$desktopW, flint$desktopH, GLFW.GLFW_DONT_CARE);
			flint$borderless = true;
			flint$readBack(handle);
			FullscreenMode.log("borderless at the screen's own " + flint$desktopW + "x" + flint$desktopH + "@" + flint$desktopHz + "; window "
				+ this.width + "x" + this.height + " at " + this.x + "," + this.y + ", framebuffer " + framebufferWidth + "x" + framebufferHeight);
			return;
		}
		if (flint$borderless) {
			GLFW.glfwSetWindowAttrib(handle, GLFW.GLFW_DECORATED, GLFW.GLFW_TRUE);
			flint$borderless = false;
		}
		long wasOn = GLFW.glfwGetWindowMonitor(handle);
		int[] fullW = new int[1];
		int[] fullH = new int[1];
		GLFW.glfwGetWindowSize(handle, fullW, fullH);
		GLFW.glfwSetWindowMonitor(handle, monitor, x, y, width, height, refreshRate);
		flint$restoreUntil = 0L;
		if (monitor == 0 && wasOn != 0 && FullscreenMode.askWindowedAgain()) {
			flint$restore = new int[] {x, y, width, height, fullW[0], fullH[0]};
			flint$restoreUntil = System.nanoTime() + 3_000_000_000L;
		}
		flint$readBack(handle);
		flint$exclusiveOn = monitor != 0 && FullscreenMode.holdExclusive() ? monitor : 0L;
		flint$exclusiveW = width;
		flint$exclusiveH = height;
		flint$exclusiveHz = refreshRate;
		flint$exclusiveFits = 0;
		flint$exclusiveWatchUntil = System.nanoTime() + FullscreenMode.EXCLUSIVE_WATCH_NANOS;
		if (monitor != 0) {
			GLFWVidMode now = GLFW.glfwGetVideoMode(monitor);
			FullscreenMode.log("exclusive " + width + "x" + height + "@" + refreshRate + "; display " + (now == null ? "?"
				: now.width() + "x" + now.height() + "@" + now.refreshRate()) + ", window " + this.width + "x" + this.height + ", framebuffer "
				+ framebufferWidth + "x" + framebufferHeight);
		} else {
			FullscreenMode.log("windowed " + this.width + "x" + this.height + " at " + this.x + "," + this.y);
		}
	}

	/**
	 * Each frame: Flint's switch changed while fullscreen (flint$followSwitch); and for a few seconds after leaving exclusive
	 * fullscreen, the borderless window back to its size if Windows changed it (the resize reaches Minecraft through its own GLFW
	 * size callbacks, as any resize does).
	 */
	@Inject(method = "updateFullscreenIfChanged", at = @At("TAIL"))
	private void flint$frame(CallbackInfo ci) {
		flint$followSwitch();
		flint$followDesktop();
		flint$windowedAgain();
		flint$spaceCheck();
		flint$followSpace();
		flint$holdExclusive();
		if (flint$settleUntil == 0L) {
			return;
		}
		if (!flint$borderless || System.nanoTime() > flint$settleUntil) {
			flint$settleUntil = 0L;
			return;
		}
		int[] w = new int[1];
		int[] h = new int[1];
		GLFW.glfwGetWindowSize(flint$handle, w, h);
		if (w[0] != flint$desktopW || h[0] != flint$desktopH) {
			int[] left = new int[1];
			int[] top = new int[1];
			GLFW.glfwGetMonitorPos(flint$desktopOf, left, top);
			GLFW.glfwSetWindowMonitor(flint$handle, 0, left[0], top[0], flint$desktopW, flint$desktopH, GLFW.GLFW_DONT_CARE);
			FullscreenMode.log("borderless resized back to " + (flint$desktopW) + "x" + flint$desktopH + " (Windows had made it " + w[0] + "x" + h[0] + ")");
		}
	}

	/**
	 * Flint's Borderless switch changed while fullscreen: when that changes what the window is (FullscreenMode.reapply), it is made
	 * again through Minecraft's own path, as Video Settings closing does (changeFullscreenVideoMode: setMode, then the resize).
	 */
	@Unique
	private void flint$followSwitch() {
		boolean switchOn = FullscreenMode.borderlessOn();
		if (switchOn == flint$switchSeen) {
			return;
		}
		flint$switchSeen = switchOn;
		Window window = (Window) (Object) this;
		if (!window.isFullscreen() || flint$applied == Kind.WINDOWED || flint$desktopOf == 0) {
			return;
		}
		Monitor monitor = window.findBestMonitor();
		if (monitor == null) {
			return;
		}
		VideoMode mode = monitor.getPreferredVidMode(preferredFullscreenVideoMode);
		Kind wanted = FullscreenMode.kind(true, switchOn, preferredFullscreenVideoMode.isPresent(), mode.getWidth(), mode.getHeight(),
			mode.getRefreshRate(), flint$desktopW, flint$desktopH, flint$desktopHz);
		if (FullscreenMode.reapply(flint$applied, wanted)) {
			FullscreenMode.log("Borderless fullscreen switched " + (switchOn ? "on" : "off") + " while fullscreen: " + flint$applied + " -> " + wanted);
			dirty = true;
			window.changeFullscreenVideoMode();
		}
	}

	/**
	 * Once a second while the borderless window is up: the player changed the desktop's resolution in Windows (or Linux), moved
	 * the monitor in the display layout, or unplugged it. The window was made at the old desktop size, so it would stay that size
	 * (Flint's whole UI and the game in one corner, or past the screen's edge with clicks landing off what is drawn); it is made
	 * again through Minecraft's own path (changeFullscreenVideoMode: setMode, then the resize), which reads the live desktop mode.
	 * Minimised: checked once it is back.
	 */
	@Unique
	private void flint$followDesktop() {
		if (!flint$borderless || flint$desktopOf == 0L || flint$handle == 0L) {
			return;
		}
		long now = System.nanoTime();
		if (now - flint$nextDesktopCheck < 0L) {
			return;
		}
		flint$nextDesktopCheck = now + 1_000_000_000L;
		Window window = (Window) (Object) this;
		if (!window.isFullscreen() || GLFW.glfwGetWindowAttrib(flint$handle, GLFW.GLFW_ICONIFIED) != 0) {
			return;
		}
		boolean connected = false;
		org.lwjgl.PointerBuffer monitors = GLFW.glfwGetMonitors();
		if (monitors != null) {
			for (int i = monitors.position(); i < monitors.limit(); i++) {
				connected |= monitors.get(i) == flint$desktopOf;
			}
		}
		String why;
		if (!connected) {
			why = "its monitor is gone";
		} else {
			GLFWVidMode live = GLFW.glfwGetVideoMode(flint$desktopOf);
			int[] left = new int[1];
			int[] top = new int[1];
			GLFW.glfwGetMonitorPos(flint$desktopOf, left, top);
			if (live == null || (live.width() == flint$desktopW && live.height() == flint$desktopH && left[0] == flint$monitorX
				&& top[0] == flint$monitorY)) {
				return;
			}
			why = "the desktop is now " + live.width() + "x" + live.height() + " at " + left[0] + "," + top[0] + " (was " + flint$desktopW
				+ "x" + flint$desktopH + " at " + flint$monitorX + "," + flint$monitorY + ")";
		}
		FullscreenMode.log("borderless made again: " + why);
		if (!connected) {
			flint$desktopOf = 0L;
		}
		flint$settleUntil = 0L;
		dirty = true;
		window.changeFullscreenVideoMode();
	}

	/** The desktop's mode of {@code monitor} into the fields (FullscreenMode.desktopSource). False when there is none. */
	@Unique
	private boolean flint$desktop(long handle, long monitor) {
		switch (FullscreenMode.desktopSource(GLFW.glfwGetWindowMonitor(handle) != 0, flint$desktopOf == monitor)) {
			case LIVE: {
				GLFWVidMode desktop = GLFW.glfwGetVideoMode(monitor);
				if (desktop == null) {
					return false;
				}
				flint$keepDesktop(monitor, desktop.width(), desktop.height(), desktop.refreshRate());
				return true;
			}
			case MINECRAFTS_RECORD: {
				// Made exclusive at creation (Minecraft started in fullscreen): its record of the monitor is from before that.
				Monitor record = ((Window) (Object) this).findBestMonitor();
				if (record == null || record.getMonitor() != monitor) {
					return false;
				}
				VideoMode desktop = record.getCurrentMode();
				flint$keepDesktop(monitor, desktop.getWidth(), desktop.getHeight(), desktop.getRefreshRate());
				return true;
			}
			default:
				return true;
		}
	}

	@Unique
	private void flint$keepDesktop(long monitor, int w, int h, int hz) {
		flint$desktopOf = monitor;
		flint$desktopW = w;
		flint$desktopH = h;
		flint$desktopHz = hz;
	}

	/** The window's place (while not on a monitor), size (the mouse's scale) and framebuffer as they really are now. */
	@Unique
	private void flint$readBack(long handle) {
		int[] w = new int[1];
		int[] h = new int[1];
		if (GLFW.glfwGetWindowMonitor(handle) == 0) {
			GLFW.glfwGetWindowPos(handle, w, h);
			this.x = w[0];
			this.y = h[0];
		}
		GLFW.glfwGetWindowSize(handle, w, h);
		if (w[0] > 0 && h[0] > 0) {
			this.width = w[0];
			this.height = h[0];
		}
		GLFW.glfwGetFramebufferSize(handle, w, h);
		if (w[0] > 0 && h[0] > 0) {
			framebufferWidth = w[0];
			framebufferHeight = h[0];
		}
	}
}
