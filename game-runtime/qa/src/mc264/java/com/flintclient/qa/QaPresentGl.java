package com.flintclient.qa;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.renderpearl.api.device.GpuSurface;
import net.minecraft.client.Minecraft;

/**
 * QaPresentWatch on 26.4 (named as the GL lines' hook, which this replaces): the window surface's configured size (the swapchain
 * the frame is copied to) against the window's client area, the main target and Minecraft's window size, just before present.
 * The default backend is Vulkan, so the pixels aren't read here; the sizes say whether any of the window is left uncovered.
 */
public final class QaPresentGl {
	private QaPresentGl() {
	}

	public static void beforeSwap() {
		if (!QaPresentWatch.active()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		GpuSurface surface = mc.windowSurface();
		int sW = 0;
		int sH = 0;
		if (surface != null) {
			var conf = surface.currentConfiguration();
			if (conf.isPresent()) {
				sW = conf.get().width();
				sH = conf.get().height();
			}
		}
		RenderTarget target = QaGame.mainRenderTarget(mc);
		QaPresentWatch.note = " gui " + mc.getWindow().getGuiScaledWidth() + "x" + mc.getWindow().getGuiScaledHeight() + " x " + mc.getWindow().getGuiScale()
			+ (QaGame.screen(mc) != null ? " screen " + QaGame.screen(mc).width + "x" + QaGame.screen(mc).height : "") + " flint ratio " + QaPresentWatch.flintRatio();
		QaPresentWatch.frame(sW, sH, target.width, target.height, mc.getWindow().getWidth(), mc.getWindow().getHeight(), null, -1);
	}
}
