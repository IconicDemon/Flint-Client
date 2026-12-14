package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.fx.SharpGuiGl;
import com.flintclient.client.platform.GuiSharp;
import com.flintclient.client.render.SharpGui;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.Window;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sharp half-step GUI scaling on 26.4 ({@link SharpGui}, {@link GuiSharp}): at 0.5, 1.5, 2.5 or 3.5 the batched GUI draws go into
 * a target {@code guiWidth * whole} x {@code guiHeight * whole} (the next whole scale), which the area filter shrinks onto the
 * window. Flint's own draws and the crosshair (it inverts the colour behind it) go straight onto the window, in order: whatever
 * went into the target before them is shrunk onto the window first. The same happens before Minecraft's menu blur, so the blur
 * sees everything drawn under it. At a whole scale, under another backend (VulkanMod) or after a failure, nothing changes. The
 * projection stays the GUI's size ({@link GuiRendererScaleMixin}), so it fills the larger target exactly; clips are converted
 * to the target's pixels there too. Render thread.
 */
@Mixin(GuiRenderer.class)
abstract class GuiRendererSharpMixin {
	@Unique
	private static final Identifier FLINT$CROSSHAIR = Identifier.withDefaultNamespace("pipeline/crosshair");
	@Unique
	private static final Identifier FLINT$VIGNETTE = Identifier.withDefaultNamespace("pipeline/vignette");
	@Unique
	private static RenderTarget flint$big;
	/** Whether the target holds nothing (cleared since anything was drawn into it): no clear needed. */
	@Unique
	private static boolean flint$clean;

	@Shadow
	@Final
	private List<?> draws;

	@Unique
	private boolean flint$active;
	@Unique
	private boolean flint$dirty;
	@Unique
	private RenderTarget flint$main;

	@Shadow
	protected abstract void executeDrawRange(Supplier<String> label, RenderTarget target, GpuBufferSlice transforms, int start, int end);

	@Inject(method = "draw", at = @At("HEAD"))
	private void flint$sharpBegin(CallbackInfo callback) {
		flint$active = false;
		flint$dirty = false;
		flint$main = null;
		int whole = GuiSharp.drawScale();
		if (whole <= 0 || draws.isEmpty()) {
			return;
		}
		try {
			Window window = Minecraft.getInstance().getWindow();
			int w = SharpGui.targetSize(window.getGuiScaledWidth(), whole);
			int h = SharpGui.targetSize(window.getGuiScaledHeight(), whole);
			if (w <= window.getWidth() || h <= window.getHeight()) {
				return; // not larger (a GUI size the window clamped): straight at the fraction, as before
			}
			if (flint$big == null) {
				flint$big = new TextureTarget("Flint sharp GUI", w, h, com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM, null);
				flint$clean = false;
			} else if (flint$big.width != w || flint$big.height != h) {
				flint$big.resize(w, h);
				flint$clean = false;
			}
			if (!flint$clean) {
				if (!SharpGuiGl.clear(flint$id(flint$big), w, h)) {
					return;
				}
				flint$clean = true;
			}
			flint$active = true;
		} catch (RuntimeException | LinkageError e) {
			GuiSharp.fail(e);
		}
	}

	@Redirect(method = "draw", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;executeDrawRange(Ljava/util/function/Supplier;Lcom/mojang/blaze3d/pipeline/RenderTarget;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;II)V"))
	private void flint$sharpRange(GuiRenderer self, Supplier<String> label, RenderTarget main, GpuBufferSlice transforms, int start, int end) {
		if (!flint$active) {
			executeDrawRange(label, main, transforms, start, end);
			return;
		}
		flint$main = main;
		int i = start;
		while (i < end) {
			boolean onWindow = flint$onWindow(i);
			int j = i + 1;
			while (j < end && flint$onWindow(j) == onWindow) {
				j++;
			}
			if (GuiSharp.timing()) {
				GuiDrawSharpAccessor first = (GuiDrawSharpAccessor) draws.get(i);
				GuiSharp.traceRun(onWindow, first.flint$pipeline() == null ? null : first.flint$pipeline().getLocation(), first.flint$scissor(), j - i);
			}
			if (onWindow) {
				flint$flush(true);
				executeDrawRange(label, main, transforms, i, j);
			} else {
				// Marked first: if the draw throws, the next frame clears what it left rather than shrinking it onto the window.
				flint$dirty = true;
				flint$clean = false;
				GuiSharp.drawingInto(flint$big.width, flint$big.height);
				try {
					executeDrawRange(label, flint$big, transforms, i, j);
				} finally {
					GuiSharp.drawingInto(0, 0);
				}
			}
			i = j;
		}
	}

	@Inject(method = "draw", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;processBlurEffect()V"))
	private void flint$sharpBeforeBlur(CallbackInfo callback) {
		flint$flush(true);
	}

	@Inject(method = "draw", at = @At("RETURN"))
	private void flint$sharpEnd(CallbackInfo callback) {
		// The last shrink of the frame: the target is cleared when the next frame begins, not twice.
		if (flint$active) {
			flint$flush(false);
			GuiSharp.frameTimed();
		}
		flint$active = false;
		flint$main = null;
		GuiSharp.newFrame();
	}

	@Unique
	private boolean flint$onWindow(int index) {
		GuiDrawSharpAccessor draw = (GuiDrawSharpAccessor) draws.get(index);
		var pipeline = draw.flint$pipeline();
		return GuiSharp.drawsOnWindow(pipeline, pipeline == null ? null : flint$location(pipeline.getLocation()), draw.flint$scissor());
	}

	/**
	 * 26.4 builds the GUI pipelines from variants, all named {@code pipeline/gui_<variant>}: the crosshair and the vignette are
	 * {@code pipeline/gui_crosshair} and {@code pipeline/gui_vignette} where 26.3's were {@code pipeline/crosshair} and
	 * {@code pipeline/vignette} (the others kept their names). Given the names {@link SharpGui#drawsAgainstScreen} knows them by.
	 */
	@Unique
	private static Identifier flint$location(Identifier location) {
		if (Identifier.DEFAULT_NAMESPACE.equals(location.getNamespace())) {
			String path = location.getPath();
			if (path.equals("pipeline/gui_crosshair")) {
				return FLINT$CROSSHAIR;
			}
			if (path.equals("pipeline/gui_vignette")) {
				return FLINT$VIGNETTE;
			}
		}
		return location;
	}

	/** What went into the target so far, shrunk onto the window; the target cleared for what follows ({@code clear}). */
	@Unique
	private void flint$flush(boolean clear) {
		if (!flint$active || !flint$dirty || flint$main == null) {
			return;
		}
		flint$dirty = false;
		RenderTarget main = flint$main;
		if (!SharpGuiGl.composite(flint$id(flint$big), flint$big.width, flint$big.height, flint$id(main), main.width, main.height)
			|| clear && !SharpGuiGl.clear(flint$id(flint$big), flint$big.width, flint$big.height)) {
			flint$active = false;
			GuiSharp.fail(new IllegalStateException("the GUI filter couldn't run"));
		} else if (clear) {
			flint$clean = true;
		}
	}

	@Unique
	private static int flint$id(RenderTarget target) {
		return com.flintclient.client.control.fx.GlHandles.textureId(target.getColorTexture());
	}
}
