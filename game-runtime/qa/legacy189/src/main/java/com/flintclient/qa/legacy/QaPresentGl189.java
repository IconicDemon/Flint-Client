package com.flintclient.qa.legacy;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;

/**
 * QaPresentWatch189's GL side on 1.8.9: from the head of Minecraft.updateDisplay (the picture finished in the window's back
 * buffer), fully black lines at each edge and full-length black lines inside, the GL state put back; the worst frame written
 * whole. The same checks as the modern QaPresentGl. Dev only.
 */
public final class QaPresentGl189 {
	private static final int DEPTH = 6;
	private static final int BLACK = 6;
	private static ByteBuffer buffer;

	private QaPresentGl189() {
	}

	public static void beforePresent() {
		if (!QaPresentWatch189.active()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		int w = Display.getWidth();
		int h = Display.getHeight();
		int tW = mc.getRenderTarget() != null ? mc.getRenderTarget().width : 0;
		int tH = mc.getRenderTarget() != null ? mc.getRenderTarget().height : 0;
		if (w <= 0 || h <= 0) {
			QaPresentWatch189.frame(w, h, tW, tH, mc.width, mc.height, null, -1);
			return;
		}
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
			ensure(Math.max(w, h) * d * 4);
			int[] dark = new int[4];
			dark[1] = edgeRows(0, d, w, false);
			dark[0] = edgeRows(h - d, d, w, true);
			dark[2] = edgeCols(0, d, h, false);
			dark[3] = edgeCols(w - d, d, h, true);
			int strips = strips(w, h);
			if (QaPresentWatch189.frame(w, h, tW, tH, mc.width, mc.height, dark, strips)) {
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
	}

	private static void ensure(int bytes) {
		if (buffer == null || buffer.capacity() < bytes) {
			buffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
		}
	}

	private static boolean black(int i) {
		return (buffer.get(i) & 0xFF) <= BLACK && (buffer.get(i + 1) & 0xFF) <= BLACK && (buffer.get(i + 2) & 0xFF) <= BLACK;
	}

	private static void read(int x, int y, int w, int h) {
		buffer.clear();
		buffer.limit(w * h * 4);
		GL11.glReadPixels(x, y, w, h, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buffer);
	}

	private static int edgeRows(int y0, int d, int w, boolean fromTop) {
		read(0, y0, w, d);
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

	private static int edgeCols(int x0, int d, int h, boolean fromRight) {
		read(x0, 0, d, h);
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

	private static boolean lineBlack(int start, int stride, int count) {
		int dark = 0;
		for (int i = 0; i < count; i++) {
			if (black(start + i * stride)) {
				dark++;
			}
		}
		return dark * 100 >= count * 98;
	}

	private static int strips(int w, int h) {
		boolean[] col = new boolean[w];
		Arrays.fill(col, true);
		for (int q = 1; q <= 7; q++) {
			read(0, h * q / 8, w, 1);
			for (int x = 0; x < w; x++) {
				col[x] &= black(x * 4);
			}
		}
		boolean[] row = new boolean[h];
		Arrays.fill(row, true);
		for (int q = 1; q <= 7; q++) {
			read(w * q / 8, 0, 1, h);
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

	/** The frame as a 32-bit BMP written by hand (no java.awt or ImageIO, which could change the process's DPI handling). */
	private static void dump(int w, int h) {
		ByteBuffer all = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
		GL11.glReadPixels(0, 0, w, h, GL12.GL_BGRA, GL11.GL_UNSIGNED_BYTE, all);
		byte[] pixels = new byte[w * h * 4];
		all.get(0, pixels);
		Path path = QaPresentWatch189.dumpPath();
		Thread t = new Thread(() -> QaPresentWatch189.writeBmp(path, w, h, pixels), "flintqa-present-dump");
		t.setDaemon(true);
		t.start();
	}
}
