package com.flintclient.qa;

import com.mojang.blaze3d.pipeline.RenderTarget;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

/**
 * QaPresentWatch on the GL lines: the window's back buffer read just before glfwSwapBuffers (what the swap shows): fully black
 * lines at each edge (up to DEPTH deep) and full-length black lines inside (7 rows, 7 columns sampled), the GL state put back.
 * The worst frame is written whole as a PNG. Dev only.
 */
public final class QaPresentGl {
	private static final int DEPTH = 6;
	/** A pixel this dark (each channel at most) is black: a cleared or never-drawn area, not a dark theme. */
	private static final int BLACK = 6;
	private static ByteBuffer buffer;
	private static final int[] DARK = new int[4];

	private QaPresentGl() {
	}

	public static void beforeSwap() {
		if (!QaPresentWatch.active()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		long window = GLFW.glfwGetCurrentContext();
		int[] fw = new int[1];
		int[] fh = new int[1];
		GLFW.glfwGetFramebufferSize(window, fw, fh);
		int w = fw[0];
		int h = fh[0];
		RenderTarget target = QaGame.mainRenderTarget(mc);
		QaPresentWatch.note = " gui " + mc.getWindow().getGuiScaledWidth() + "x" + mc.getWindow().getGuiScaledHeight() + " x " + mc.getWindow().getGuiScale()
			+ (mc.screen != null ? " screen " + mc.screen.width + "x" + mc.screen.height : "") + " flint ratio " + QaPresentWatch.flintRatio();
		int strips = -1;
		boolean read = w > 0 && h > 0;
		if (read) {
			int readFb = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
			int readBuf = GL11.glGetInteger(GL11.GL_READ_BUFFER);
			int pack = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
			int align = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
			// A row length or skip left set (Minecraft sets them in the world) would make glReadPixels write past the buffer.
			int rowLength = GL11.glGetInteger(GL11.GL_PACK_ROW_LENGTH);
			int skipRows = GL11.glGetInteger(GL11.GL_PACK_SKIP_ROWS);
			int skipPixels = GL11.glGetInteger(GL11.GL_PACK_SKIP_PIXELS);
			GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, 0);
			GL11.glReadBuffer(GL11.GL_BACK);
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
			GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
			GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
			GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 0);
			GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 0);
			try {
				int d = Math.min(DEPTH, Math.min(w, h));
				ensure((long) Math.max(w, h) * d * 4);
				// GL rows run bottom up: row 0 is the window's bottom line.
				DARK[1] = edgeRows(0, d, w, false);
				DARK[0] = edgeRows(h - d, d, w, true);
				DARK[2] = edgeCols(0, d, h, false);
				DARK[3] = edgeCols(w - d, d, h, true);
				strips = strips(w, h);
				if (QaPresentWatch.frame(w, h, target.width, target.height, mc.getWindow().getWidth(), mc.getWindow().getHeight(), DARK.clone(),
					strips)) {
					dump(w, h);
				}
			} finally {
				GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, align);
				GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, rowLength);
				GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, skipRows);
				GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, skipPixels);
				GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pack);
				GL11.glReadBuffer(readBuf);
				GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFb);
			}
		} else {
			QaPresentWatch.frame(w, h, target.width, target.height, mc.getWindow().getWidth(), mc.getWindow().getHeight(), null, -1);
		}
	}

	private static void ensure(long bytes) {
		if (buffer == null || buffer.capacity() < bytes) {
			if (buffer != null) {
				MemoryUtil.memFree(buffer);
			}
			buffer = MemoryUtil.memAlloc((int) bytes);
		}
	}

	private static boolean black(int i) {
		return (buffer.get(i) & 0xFF) <= BLACK && (buffer.get(i + 1) & 0xFF) <= BLACK && (buffer.get(i + 2) & 0xFF) <= BLACK;
	}

	/** Rows y0 .. y0+d-1 (w wide); how many fully black ones from the edge (the top edge when fromTop). */
	private static int edgeRows(int y0, int d, int w, boolean fromTop) {
		buffer.clear();
		GL11.glReadPixels(0, y0, w, d, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buffer);
		int n = 0;
		for (int k = 0; k < d; k++) {
			int row = fromTop ? d - 1 - k : k;
			if (!lineBlack(row * w * 4, 4, w)) {
				break;
			}
			n++;
		}
		return n;
	}

	/** Columns x0 .. x0+d-1 (h high); how many fully black ones from the edge (the right edge when fromRight). */
	private static int edgeCols(int x0, int d, int h, boolean fromRight) {
		buffer.clear();
		GL11.glReadPixels(x0, 0, d, h, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buffer);
		int n = 0;
		for (int k = 0; k < d; k++) {
			int col = fromRight ? d - 1 - k : k;
			if (!lineBlack(col * 4, d * 4, h)) {
				break;
			}
			n++;
		}
		return n;
	}

	/** count pixels from start, stride bytes apart: at least 98 % black. */
	private static boolean lineBlack(int start, int stride, int count) {
		int dark = 0;
		for (int i = 0; i < count; i++) {
			if (black(start + i * stride)) {
				dark++;
			}
		}
		return dark * 100 >= count * 98;
	}

	/**
	 * Full-height black columns and full-width black rows away from the edges: black at 25, 50 and 75 % of the other way
	 * (a black seam through the picture, not the edge lines counted above).
	 */
	private static int strips(int w, int h) {
		boolean[] col = new boolean[w];
		java.util.Arrays.fill(col, true);
		for (int q = 1; q <= 7; q++) {
			buffer.clear();
			GL11.glReadPixels(0, h * q / 8, w, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buffer);
			for (int x = 0; x < w; x++) {
				col[x] &= black(x * 4);
			}
		}
		boolean[] row = new boolean[h];
		java.util.Arrays.fill(row, true);
		for (int q = 1; q <= 7; q++) {
			buffer.clear();
			GL11.glReadPixels(w * q / 8, 0, 1, h, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buffer);
			for (int y = 0; y < h; y++) {
				row[y] &= black(y * 4);
			}
		}
		return runs(col, w) + runs(row, h);
	}

	/** Black lines in runs of 2 or more, away from the edges (a lone dark line can be a dark object in every sampled row). */
	private static int runs(boolean[] line, int n) {
		int total = 0;
		int run = 0;
		for (int i = DEPTH; i <= n - DEPTH; i++) {
			if (i < n - DEPTH && line[i]) {
				run++;
			} else {
				total += run >= 2 ? run : 0;
				run = 0;
			}
		}
		return total;
	}

	/**
	 * The frame as a 32-bit BMP (rows bottom up, as GL reads them; BGRA): written by hand, never through java.awt or ImageIO,
	 * since the first AWT use can change how Windows scales the process (the very thing this watch looks for).
	 */
	private static void dump(int w, int h) {
		ByteBuffer all = MemoryUtil.memAlloc(w * h * 4);
		try {
			GL11.glReadPixels(0, 0, w, h, GL12.GL_BGRA, GL11.GL_UNSIGNED_BYTE, all);
			byte[] pixels = new byte[w * h * 4];
			all.get(0, pixels);
			Path path = QaPresentWatch.dumpPath();
			Thread t = new Thread(() -> QaPresentWatch.writeBmp(path, w, h, pixels), "flintqa-present-dump");
			t.setDaemon(true);
			t.start();
		} finally {
			MemoryUtil.memFree(all);
		}
	}
}
