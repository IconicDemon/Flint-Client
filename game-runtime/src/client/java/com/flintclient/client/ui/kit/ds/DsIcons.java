package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.FlintLog;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.MaskAtlas;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.jspecify.annotations.Nullable;

/**
 * Draws the kit's icons ({@link DsIcon}) from their atlases: one PNG per GUI scale (1-6) holding every icon at 8, 12 and 16 UI
 * units, rasterised ahead with whole-pixel strokes ({@code tools/kit_icons/make_kit_icons.mjs}). An icon is drawn at exactly its
 * pixel size, sampled nearest: crisp, with no per-icon texture and nothing uploaded while drawing (an atlas loads once, the first
 * time its scale is used). A size the atlases don't have draws the nearest smaller one, centred, never stretched.
 * Platform-free. Render thread.
 */
public final class DsIcons {
	/** The placeholder for a missing logo or picture: Tabler's cube. */
	public static final DsIcon PLACEHOLDER = DsIcon.CUBE;
	/** Atlases exist for GUI scales 1-4 (direction A); above that the scale-4 sprites draw centred, crisp, never stretched. */
	private static final int MAX_SCALE = 4;
	/** The sizes in each atlas, in units: 16, 20, 24, 28 and 32 px at GUI 2. */
	private static final int[] UNITS = {8, 10, 12, 14, 16};
	private static final Atlas[] ATLASES = new Atlas[MAX_SCALE + 1];
	private static final boolean[] FAILED = new boolean[MAX_SCALE + 1];

	private DsIcons() {
	}

	/** Whether {@code icon} is the Flint logo, which is always drawn as the real mark, never as a line icon. Pure. */
	static boolean isBrandMark(DsIcon icon) {
		return icon == DsIcon.FLINT;
	}

	/** {@code icon}, {@code size} units square, top left at ({@code x}, {@code y}) units, tinted {@code argb}. */
	public static void draw(Canvas c, DsIcon icon, float x, float y, float size, int argb) {
		int px = c.px(x);
		int py = c.px(y);
		int box = c.px(x + size) - px;
		drawPx(c, icon, px, py, box, argb);
	}

	/** {@code icon} centred on ({@code cx}, {@code cy}) units. */
	public static void drawCentered(Canvas c, DsIcon icon, float cx, float cy, float size, int argb) {
		int box = Math.round(size * c.unitScale());
		drawPx(c, icon, c.px(cx) - box / 2, c.px(cy) - box / 2, box, argb);
	}

	/**
	 * {@code icon} in a {@code box}-pixel square at ({@code px}, {@code py}) pixels. {@link DsIcon#FLINT} is never drawn from the
	 * line-icon atlas: it is the real Flint mark ({@link Canvas#mark}), three facets in the player's theme colours, {@code box}
	 * tall and centred across the square; the tint only lends its alpha (owner: never an outline logo, anywhere).
	 */
	public static void drawPx(Canvas c, DsIcon icon, int px, int py, int box, int argb) {
		if (box <= 0 || (argb >>> 24) == 0) {
			return;
		}
		if (isBrandMark(icon)) {
			int markW = MaskAtlas.markWidth(box);
			c.mark(px + (box - markW) / 2, py, box, (argb >>> 24) / 255.0F);
			return;
		}
		int scale = scaleFor(box, c.unitScale());
		Atlas atlas = atlas(scale);
		if (atlas == null) {
			return;
		}
		int slot = atlas.slotFor(box);
		int at = icon.ordinal() * UNITS.length + slot;
		int size = atlas.size[slot];
		if (atlas.u[at] < 0) {
			return;
		}
		int ox = px + (box - size) / 2;
		int oy = py + (box - size) / 2;
		c.textureRegion(atlas.texture, ox, oy, size, size, atlas.u[at], atlas.v[at], size, size, atlas.width, atlas.height, argb);
	}

	/** The atlas whose sizes hold {@code box} exactly, else the one for the canvas' scale. */
	private static int scaleFor(int box, float unitScale) {
		for (int unit : UNITS) {
			if (box % unit == 0) {
				int s = box / unit;
				if (s >= 1 && s <= MAX_SCALE && Math.abs(s - unitScale) < 1.5F) {
					return s;
				}
			}
		}
		return Math.max(1, Math.min(MAX_SCALE, Math.round(unitScale)));
	}

	private static @Nullable Atlas atlas(int scale) {
		Atlas atlas = ATLASES[scale];
		if (atlas == null && !FAILED[scale]) {
			atlas = load(scale);
			if (atlas == null) {
				FAILED[scale] = true;
			}
			ATLASES[scale] = atlas;
		}
		return atlas;
	}

	/**
	 * Readies the atlas for the window's GUI scale before the first kit screen opens (call it at the title screen, render
	 * thread): the PNG is decoded on the warm-up thread, then uploaded once on the render thread, so a kit screen's first frame
	 * decodes and uploads nothing. Other scales still load the first time they are drawn (a GUI scale change).
	 */
	public static void warmUp() {
		int scale;
		try {
			scale = Math.max(1, Math.min(MAX_SCALE, Math.round(com.flintclient.client.platform.Frame.windowGuiRatio())));
		} catch (RuntimeException | LinkageError e) {
			return;
		}
		if (ATLASES[scale] != null || FAILED[scale]) {
			return;
		}
		com.flintclient.client.platform.Services.warmUp(() -> {
			try {
				com.flintclient.client.render.Pixels image = com.flintclient.client.platform.Images.read("textures/kit/icons-" + scale + ".png");
				if (image == null) {
					return;
				}
				int[] pixels = image.argb();
				com.flintclient.client.control.feature.CapeFrames.Layout layout = Texture.WRITE_LAYOUT;
				if (layout != com.flintclient.client.control.feature.CapeFrames.Layout.ARGB) {
					for (int i = 0; i < pixels.length; i++) {
						pixels[i] = layout.from(pixels[i]);
					}
				}
				com.flintclient.client.platform.Services.onRenderThread(() -> {
					if (ATLASES[scale] == null && !FAILED[scale]) {
						Texture texture = Texture.uploadFixed("kit/icons-" + scale + "-warm", image.width(), image.height(), pixels, false);
						Atlas atlas = index(scale, texture);
						if (atlas != null) {
							ATLASES[scale] = atlas;
						}
					}
				});
			} catch (IOException | RuntimeException | LinkageError e) {
				FlintLog.LOGGER.debug("Flint kit: couldn't ready the icon atlas ahead; it loads when first drawn", e);
			}
		});
	}

	/** Reads the atlas' index and makes its texture (Minecraft's texture manager loads the PNG the first time it is drawn). */
	private static @Nullable Atlas load(int scale) {
		Texture texture = Texture.bundled("textures/kit/icons-" + scale + ".png");
		if (texture == null) {
			FlintLog.LOGGER.warn("Flint kit: no icon atlas for scale " + scale);
			return null;
		}
		return index(scale, texture);
	}

	/** The atlas for {@code scale} drawn from {@code texture}, with where each icon is from the index beside the PNG. */
	private static @Nullable Atlas index(int scale, Texture texture) {
		String base = "textures/kit/icons-" + scale;
		try (InputStream in = DsIcons.class.getResourceAsStream("/assets/flintclient/" + base + ".txt")) {
			if (in == null) {
				return null;
			}
			DsIcon[] all = DsIcon.values();
			Atlas atlas = new Atlas(texture, scale, all.length);
			BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
			String line;
			while ((line = reader.readLine()) != null) {
				String[] parts = line.trim().split(" ");
				if (parts.length == 3 && parts[0].equals("atlas")) {
					atlas.width = Integer.parseInt(parts[1]);
					atlas.height = Integer.parseInt(parts[2]);
				} else if (parts.length == 4) {
					DsIcon icon;
					try {
						icon = DsIcon.valueOf(parts[0]);
					} catch (IllegalArgumentException unknown) {
						continue;
					}
					int size = Integer.parseInt(parts[1]);
					int slot = -1;
					for (int i = 0; i < UNITS.length; i++) {
						if (UNITS[i] * scale == size) {
							slot = i;
						}
					}
					if (slot >= 0) {
						int at = icon.ordinal() * UNITS.length + slot;
						atlas.u[at] = Integer.parseInt(parts[2]);
						atlas.v[at] = Integer.parseInt(parts[3]);
					}
				}
			}
			return atlas;
		} catch (IOException | RuntimeException e) {
			FlintLog.LOGGER.warn("Flint kit: icon atlas " + scale + " unreadable: " + e);
			return null;
		}
	}

	/** One scale's atlas: where each icon's three sizes are. */
	private static final class Atlas {
		final Texture texture;
		final int[] size = new int[UNITS.length];
		final int[] u;
		final int[] v;
		int width = 1;
		int height = 1;

		Atlas(Texture texture, int scale, int icons) {
			this.texture = texture;
			for (int i = 0; i < UNITS.length; i++) {
				size[i] = UNITS[i] * scale;
			}
			u = new int[icons * UNITS.length];
			v = new int[icons * UNITS.length];
			java.util.Arrays.fill(u, -1);
		}

		/** The largest size not over {@code box} (the smallest when every size is larger). */
		int slotFor(int box) {
			int best = 0;
			for (int i = 0; i < size.length; i++) {
				if (size[i] <= box) {
					best = i;
				}
			}
			return best;
		}
	}
}
