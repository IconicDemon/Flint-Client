package com.flintclient.legacy.pov;

import com.flintclient.client.clips.pov.PovExport;
import com.flintclient.client.control.feature.clips.ClipService;
import com.flintclient.client.control.feature.clips.ClipSettings;
import com.flintclient.client.control.feature.clips.Clips;
import com.flintclient.client.control.feature.clips.FrameSink;
import com.flintclient.legacy.Flint;
import com.flintclient.legacy.mixin.pov.PovMinecraftAccess;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.pipeline.RenderTarget;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/**
 * A POV exported as a video, rendered offline: frame after frame at the clip's frame rate, each drawn into its own render target
 * at the export size (every chunk mesh built first, so no frame shows a half-built world), read back and pushed into the clip
 * engine's encoder ({@link ClipService#beginFrames}), whose bounded queue paces the render to the encoder. ReplayMod's video
 * export works the same way on 1.8.9 (its render loop drives {@code EntityRenderer} into a framebuffer frame by frame and waits
 * for every chunk, {@code ChunkLoadingRenderGlobal}). A few frames per window frame, so the window keeps answering and shows the
 * progress; Esc cancels. Render thread.
 */
final class PovExport189 {
	/** How long one window frame may spend rendering export frames. */
	private static final long BUDGET_NANOS = 40_000_000L;

	private final PovSession189 session;
	private final FrameSink sink;
	private final RenderTarget target;
	private final ByteBuffer pixels;
	private final int width;
	private final int height;
	private final int fps;
	private final int frames;
	private final double startMs;
	private int frame;
	private CompletableFuture<Path> ending;
	private String result;

	private PovExport189(PovSession189 session, FrameSink sink, int width, int height, int fps) {
		this.session = session;
		this.sink = sink;
		this.width = width;
		this.height = height;
		this.fps = fps;
		this.startMs = session.timeMs();
		frames = PovExport.frames(session.durationMs() / 1000.0, fps);
		target = new RenderTarget(width, height, true);
		pixels = BufferUtils.createByteBuffer(width * height * 4);
	}

	static PovExport189 start(PovSession189 session) {
		ClipService service = Clips.service();
		if (service == null) {
			throw new IllegalStateException("Export needs the Recap engine, which isn't running in this game");
		}
		ClipSettings settings = service.settings();
		int height = settings.resolution() == ClipSettings.Resolution.NATIVE ? Minecraft.getInstance().height
			: settings.resolution().height;
		Minecraft mc = Minecraft.getInstance();
		int width = Math.max(2, (int) Math.round(height * (mc.width / (double) Math.max(1, mc.height))) & ~1);
		height &= ~1;
		int fps = settings.fps();
		Path dir = service.exportDir();
		String name = (session.clipTitle + " - " + session.who().name + " POV").replaceAll("[\\\\/:*?\"<>|]", "_");
		Path out = dir.resolve(name + ".mp4");
		for (int i = 2; Files.exists(out); i++) {
			out = dir.resolve(name + " (" + i + ").mp4");
		}
		try {
			Files.createDirectories(dir);
		} catch (java.io.IOException e) {
			throw new IllegalStateException("Couldn't make the export folder " + dir);
		}
		FrameSink sink = service.beginFrames(new FrameSink.Spec(width, height, fps, out, settings.quality(),
			PovSoundMix189.forExport(session, out, fps, PovExport.frames(session.durationMs() / 1000.0, fps))));
		return new PovExport189(session, sink, width, height, fps);
	}

	/** Renders export frames for up to the budget; then waits on the encoder's end without blocking. */
	void step() {
		if (ending != null || result != null) {
			return;
		}
		com.flintclient.client.control.feature.clips.Clips.povExportBeat();
		Minecraft mc = Minecraft.getInstance();
		PovMinecraftAccess access = (PovMinecraftAccess) mc;
		RenderTarget main = access.flint$povRenderTarget();
		int w = mc.width;
		int h = mc.height;
		long until = System.nanoTime() + BUDGET_NANOS;
		try {
			access.flint$povSetRenderTarget(target);
			mc.width = width;
			mc.height = height;
			target.bindWrite(true);
			while (frame < frames && System.nanoTime() < until) {
				// Exactly one video frame of clip time per rendered frame (PovExport.timeOf), never the wall clock.
				session.seek(PovExport.timeOf(frame, fps) * 1000.0);
				session.draw(true);
				target.bindWrite(true);
				// The engine's frame copy reads Minecraft's render target, which is this export's own (same size) meanwhile.
				PovExport.Grabber grabber = PovExport.grabber;
				if (grabber != null) {
					if (!grabber.grab(sink, width, height)) {
						fail("Export couldn't read a frame");
						break;
					}
					target.bindWrite(true);
				} else {
					pixels.clear();
					GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
					GL11.glReadPixels(0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
					pixels.rewind();
					sink.pushFrame(pixels, true);
				}
				frame++;
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			fail("Export interrupted");
		} catch (RuntimeException e) {
			Flint.LOG.warn("Flint: POV export failed", e);
			fail("Export failed: " + e.getMessage());
		} finally {
			access.flint$povSetRenderTarget(main);
			mc.width = w;
			mc.height = h;
			main.bindWrite(true);
		}
		if (frame >= frames && result == null && ending == null) {
			ending = sink.end();
			ending.whenComplete((path, error) -> result = error != null ? "Export failed: " + error.getMessage() : "Exported to " + path);
			target.destroyBuffers();
			session.seek(startMs);
		}
	}

	private void fail(String why) {
		result = why;
		sink.cancel();
		target.destroyBuffers();
	}

	double progress() {
		return ending != null ? 0.9 + 0.1 * sink.progress() : 0.9 * frame / (double) frames;
	}

	boolean finished() {
		return result != null;
	}

	String result() {
		return result;
	}

	void cancel() {
		if (result == null) {
			result = "Export cancelled";
			sink.cancel();
			if (ending == null) {
				target.destroyBuffers();
			}
		}
	}
}
