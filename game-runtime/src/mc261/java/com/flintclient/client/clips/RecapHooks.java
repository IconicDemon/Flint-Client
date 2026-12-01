package com.flintclient.client.clips;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.feature.clips.Clips;
import com.flintclient.client.control.feature.clips.RecapEngine;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;

import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import java.nio.file.Path;
import java.util.Locale;
import java.util.OptionalInt;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.RenderPipelines;
import org.jspecify.annotations.Nullable;

/**
 * Recap on 26.1: installs the engine and, once per frame right before the window surface is presented, grabs the finished
 * frame through the game's own GPU device (OpenGL or Vulkan alike): a linear downscale blit of the main target into a
 * capture-size texture (two halving steps first when the window is much bigger), then {@code copyTextureToBuffer} into one
 * of three mappable buffers. The copy's callback fires a frame or more later, when the GPU is done (the device polls it; the
 * render thread never waits); the mapped memory goes to the encoder thread, which releases it; the buffer is unmapped on a
 * later frame. All buffers busy = this frame isn't captured (the game's frame is never held).
 */
public final class RecapHooks {
	private static final int RING = 3;
	/** GLFW_KEY_F8 (26.1 key codes are GLFW key codes). */
	private static final int F8 = org.lwjgl.glfw.GLFW.GLFW_KEY_F8;

	private static @Nullable RecapEngine engine;
	private static boolean keyWasDown;
	private static boolean failed;
	private static @Nullable GpuTexture out;
	private static @Nullable GpuTextureView outView;
	private static @Nullable GpuTexture half;
	private static @Nullable GpuTextureView halfView;
	private static int outW;
	private static int outH;
	private static final GpuBuffer[] buffers = new GpuBuffer[RING];
	private static final GpuBuffer.MappedView[] views = new GpuBuffer.MappedView[RING];
	private static final boolean[] busy = new boolean[RING];
	private static final java.util.concurrent.atomic.AtomicIntegerArray released = new java.util.concurrent.atomic.AtomicIntegerArray(RING);
	private static int next;
	private static int bufferBytes;

	private static @Nullable GpuTexture exportTex;
	private static @Nullable GpuTextureView exportView;
	private static @Nullable GpuBuffer exportBuffer;
	private static int exportW;
	private static int exportH;

	private RecapHooks() {
	}

	/**
	 * POV export (offline, never the live game): copies the main render target as drawn so far, scaled to {@code w x h}, into
	 * {@code sink} and waits for the GPU to finish the copy (a fence, the recorded commands submitted first). False when the
	 * target isn't there. Set as POV's grabber: {@code PovExport.grabber = RecapHooks::grabInto}.
	 */
	public static boolean grabInto(com.flintclient.client.control.feature.clips.FrameSink sink, int w, int h) {
		RenderTarget main = com.flintclient.client.compat.McCompat.mainRenderTarget();
		if (main == null || main.getColorTextureView() == null || w <= 0 || h <= 0) {
			return false;
		}
		var device = RenderSystem.getDevice();
		if (exportTex == null || exportW != w || exportH != h) {
			if (exportView != null) {
				exportView.close();
			}
			if (exportTex != null) {
				exportTex.close();
			}
			if (exportBuffer != null) {
				exportBuffer.close();
			}
			int usage = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT;
			exportTex = device.createTexture(() -> "Flint Recap export", usage, TextureFormat.RGBA8, w, h, 1, 1);
			exportView = device.createTextureView(exportTex);
			exportBuffer = device.createBuffer(() -> "Flint Recap export readback", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, (long) w * h * 4);
			exportW = w;
			exportH = h;
		}
		RenderPipeline blit = RenderPipelines.TRACY_BLIT;
		if (blit == null) {
			return false;
		}
		CommandEncoder encoder = device.createCommandEncoder();
		draw(encoder, blit, main.getColorTextureView(), exportView);
		encoder.copyTextureToBuffer(exportTex, exportBuffer, 0, () -> {
		}, 0);
		com.mojang.blaze3d.buffers.GpuFence fence = encoder.createFence();
		try {
			fence.awaitCompletion(Long.MAX_VALUE);
		} finally {
			fence.close();
		}
		boolean bottomUp = !String.valueOf(device.getBackendName()).toLowerCase(Locale.ROOT).contains("vulkan");
		try (GpuBuffer.MappedView view = RenderSystem.getDevice().createCommandEncoder().mapBuffer(exportBuffer, true, false)) {
			sink.pushFrame(view.data(), bottomUp);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
		return true;
	}

	/** From client start-up. */
	public static void install() {
		try {
			Path game = FabricLoader.getInstance().getGameDir();
			engine = RecapEngine.install(game, FabricLoader.getInstance().getConfigDir().resolve("flintclient"), "26.1", RecapHooks::server);
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Recap: couldn't start", e);
		}
	}

	private static String server() {
		Minecraft mc = Minecraft.getInstance();
		ServerData data = mc.getCurrentServer();
		if (data != null) {
			return data.ip;
		}
		return mc.hasSingleplayerServer() ? "singleplayer" : "";
	}

	/** Render thread, right before the frame is presented. */
	public static void beforePresent() {
		RecapEngine e = engine;
		if (e == null || failed) {
			return;
		}
		try {
			Minecraft mc = Minecraft.getInstance();
			e.tick(mc.level != null && !Clips.povExporting());
			watchKey(e);
			reclaim();
			RenderTarget main = com.flintclient.client.compat.McCompat.mainRenderTarget();
			if (main == null || main.getColorTexture() == null) {
				return;
			}
			if (!e.due(System.nanoTime(), main.width, main.height)) {
				return;
			}
			capture(e, main);
		} catch (RuntimeException | LinkageError ex) {
			failed = true;
			FlintLog.LOGGER.warn("Recap: frame capture turned off", ex);
			e.unsupported("Frame capture failed: " + ex);
		}
	}

	private static void watchKey(RecapEngine e) {
		if (Clips.keyHandledByUi) {
			return;
		}
		int key = Clips.saveKey >= 0 ? Clips.saveKey : F8;
		boolean down = Minecraft.getInstance().isWindowActive() && com.flintclient.client.compat.McCompat.keyDown(key);
		if (down && !keyWasDown) {
			e.saveLast().whenComplete((clip, err) -> {
				if (err == null) {
					FlintLog.LOGGER.info("Recap: clip saved: {}", clip.video());
				}
			});
		}
		keyWasDown = down;
	}

	/** Unmaps buffers whose memory the encoder has finished with. */
	private static void reclaim() {
		for (int i = 0; i < RING; i++) {
			if (busy[i] && released.get(i) == 1) {
				GpuBuffer.MappedView v = views[i];
				views[i] = null;
				if (v != null) {
					v.close();
				}
				released.set(i, 0);
				busy[i] = false;
			}
		}
	}

	private static void capture(RecapEngine e, RenderTarget main) {
		int w = e.width();
		int h = e.height();
		int slot = -1;
		for (int i = 0; i < RING; i++) {
			int s = (next + i) % RING;
			if (!busy[s]) {
				slot = s;
				break;
			}
		}
		if (slot < 0) {
			return;
		}
		next = (slot + 1) % RING;
		ensure(w, h);
		if (out == null || outW != w || outH != h) {
			return;
		}
		RenderPipeline blit = RenderPipelines.TRACY_BLIT;
		if (blit == null) {
			return;
		}
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		GpuTextureView source = main.getColorTextureView();
		if (main.width >= w * 3 && main.height >= h * 3) {
			if (half == null) {
				int usage = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT;
				half = RenderSystem.getDevice().createTexture(() -> "Flint Recap capture (half)", usage, TextureFormat.RGBA8, w * 2, h * 2, 1, 1);
				halfView = RenderSystem.getDevice().createTextureView(half);
			}
			draw(encoder, blit, source, halfView);
			source = halfView;
		}
		draw(encoder, blit, source, outView);
		int s = slot;
		long nanos = System.nanoTime();
		boolean bottomUp = !RenderSystem.getDevice().getBackendName().toLowerCase(Locale.ROOT).contains("vulkan");
		busy[s] = true;
		released.set(s, 0);
		GpuTexture color = out;
		GpuBuffer buffer = buffers[s];
		encoder.copyTextureToBuffer(color, buffer, 0, () -> {
			if (buffer.isClosed()) {
				busy[s] = false;
				return;
			}
			GpuBuffer.MappedView view = RenderSystem.getDevice().createCommandEncoder().mapBuffer(buffer, true, false);
			views[s] = view;
			RecapEngine en = engine;
			if (en == null) {
				released.set(s, 1);
				return;
			}
			en.submit(view.data(), w, h, bottomUp, nanos, () -> released.set(s, 1));
		}, 0);
	}

	private static void draw(CommandEncoder encoder, RenderPipeline blit, GpuTextureView from, GpuTextureView to) {
		try (RenderPass pass = encoder.createRenderPass(() -> "Flint Recap capture", to, OptionalInt.empty())) {
			pass.setPipeline(blit);
			RenderSystem.bindDefaultUniforms(pass);
			pass.bindTexture("InSampler", from, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
			pass.draw(0, 3);
		}
	}

	private static void ensure(int w, int h) {
		if (out != null && outW == w && outH == h) {
			return;
		}
		// all buffers must be idle before they are replaced; a busy one is left to finish (its frame is dropped)
		for (int i = 0; i < RING; i++) {
			if (busy[i]) {
				return;
			}
		}
		free();
		var device = RenderSystem.getDevice();
		int usage = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT;
		out = device.createTexture(() -> "Flint Recap capture", usage, TextureFormat.RGBA8, w, h, 1, 1);
		outView = device.createTextureView(out);
		outW = w;
		outH = h;
		bufferBytes = w * h * 4;
		for (int i = 0; i < RING; i++) {
			buffers[i] = device.createBuffer(() -> "Flint Recap readback", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, bufferBytes);
		}
	}

	private static void free() {
		if (outView != null) {
			outView.close();
		}
		if (out != null) {
			out.close();
		}
		if (halfView != null) {
			halfView.close();
		}
		if (half != null) {
			half.close();
		}
		out = null;
		outView = null;
		half = null;
		halfView = null;
		for (int i = 0; i < RING; i++) {
			if (buffers[i] != null) {
				buffers[i].close();
				buffers[i] = null;
			}
		}
	}
}