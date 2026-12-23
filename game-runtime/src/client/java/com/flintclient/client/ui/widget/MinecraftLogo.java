package com.flintclient.client.ui.widget;

import com.flintclient.client.platform.Images;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Pixels;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import org.jspecify.annotations.Nullable;

/**
 * Minecraft's own logo for the title screen (owner 12-20: vanilla's title, centred), from the game's own picture
 * ({@code assets/minecraft/textures/gui/title/minecraft.png} in the game's jar), drawn as that version of the game draws it: the
 * 256 × 44 logo of 1.20 and later, or the two halves of the older picture side by side (274 wide), with the black outline 1.19
 * draws around it. Read and uploaded once, the first time it is drawn; nearest sampling, so at the menu's whole pixels per unit
 * every pixel of it is crisp. Render thread. Missing or unreadable: {@link #draw} answers false and the menu draws Flint's own.
 */
public final class MinecraftLogo {
	private static final String PATH = "assets/minecraft/textures/gui/title/minecraft.png";

	private static boolean read;
	private static @Nullable Texture texture;
	/**
	 * The same picture for sizes between whole pixels per texel: each texel made {@link #smoothK} × {@link #smoothK} pixels
	 * and sampled smoothly, so edges stay sharp (soft over at most one screen pixel) and no texel is wider than its neighbour
	 * (review 12-22, T9: the picture filtered as it was smeared every edge over 2-3 pixels).
	 */
	private static @Nullable Texture smooth;
	private static int smoothK = 1;
	private static int @Nullable [] pixels;
	/** The logo's picture size and how wide it shows (the old picture's right half ends before its 155 pixels do). */
	private static int texW;
	private static int texH;
	private static int shownW;
	/** The picture's size in logo pixels (= menu units at 100 %), whatever its resolution. */
	private static int logicalW;
	private static boolean outlined;

	private MinecraftLogo() {
	}

	/** The logo's width in its own pixels (= menu units at 100 %): 256, or 274 for the older picture. */
	public static int width() {
		load();
		return texture == null ? 256 : shownW;
	}

	/**
	 * Draws the logo with its top-centre at ({@code centerX}, {@code top}) px, {@code unitPx} px per logo pixel, at {@code alpha};
	 * false when the game's picture can't be had.
	 */
	public static boolean draw(Canvas c, int centerX, int top, float unitPx, float alpha) {
		load();
		Texture t = texture;
		if (t == null) {
			return false;
		}
		if (Math.abs(unitPx - Math.round(unitPx)) > 0.01F) {
			// Between whole pixels per texel (the title's own size): the pre-scaled picture, filtered, so no texel is
			// wider than its neighbour.
			Texture f = smooth();
			if (f != null) {
				t = f;
			}
		}
		int sw = t == texture ? texW : texW * smoothK;
		int sh = t == texture ? texH : texH * smoothK;
		int w = Math.round(logicalW * unitPx);
		int h = Math.round(44 * unitPx);
		int x = centerX - Math.round(shownW * unitPx / 2.0F);
		int a = Math.round(Math.clamp(alpha, 0.0F, 1.0F) * 255.0F) << 24;
		if (outlined) {
			int o = Math.max(1, Math.round(unitPx));
			int black = a;
			c.texture(t, x - o, top, w, h, sw, sh, black);
			c.texture(t, x + o, top, w, h, sw, sh, black);
			c.texture(t, x, top - o, w, h, sw, sh, black);
			c.texture(t, x, top + o, w, h, sw, sh, black);
		}
		c.texture(t, x, top, w, h, sw, sh, a | 0xFFFFFF);
		return true;
	}

	private static @Nullable Texture smooth() {
		int[] argb = pixels;
		if (smooth == null && argb != null) {
			try {
				// Each texel K × K (the picture at most 1024 wide), then sampled smoothly.
				int k = Math.max(1, Math.min(4, 1024 / Math.max(1, texW)));
				int[] big = new int[texW * k * texH * k];
				for (int y = 0; y < texH * k; y++) {
					int row = (y / k) * texW;
					int out = y * texW * k;
					for (int x = 0; x < texW * k; x++) {
						big[out + x] = argb[row + x / k];
					}
				}
				smooth = Texture.upload("title/minecraft_logo_smooth", texW * k, texH * k, big, true);
				smoothK = k;
			} catch (Exception | LinkageError e) {
				pixels = null;
			}
		}
		return smooth;
	}

	private static void load() {
		if (read) {
			return;
		}
		read = true;
		try {
			byte[] bytes;
			ClassLoader loader = MinecraftLogo.class.getClassLoader();
			try (InputStream in = loader == null ? null : loader.getResourceAsStream(PATH)) {
				if (in == null) {
					return;
				}
				ByteArrayOutputStream out = new ByteArrayOutputStream();
				in.transferTo(out);
				bytes = out.toByteArray();
			}
			Pixels picture = Images.decode(bytes);
			if (picture == null || picture.width() < 155 || picture.height() < 44) {
				return;
			}
			int pw = picture.width();
			int ph = picture.height();
			int[] src = picture.argb();
			int[] argb;
			if (ph < pw) {
				// 1.20 and later: the logo is the picture's top 44 of every 64 rows (any resolution of it).
				int lh = Math.max(1, Math.round(ph * 44.0F / 64.0F));
				argb = new int[pw * lh];
				System.arraycopy(src, 0, argb, 0, pw * lh);
				texW = pw;
				texH = lh;
				logicalW = 256;
				shownW = 256;
				outlined = false;
			} else {
				// The older square picture: "MINE" at (0, 0) and "CRAFT" at (0, 45), each 155 × 44 of every 256, side by side.
				float k = pw / 256.0F;
				int half = Math.round(155 * k);
				int lh = Math.round(44 * k);
				int second = Math.round(45 * k);
				texW = 2 * half;
				texH = lh;
				argb = new int[texW * lh];
				for (int y = 0; y < lh; y++) {
					System.arraycopy(src, y * pw, argb, y * texW, half);
					System.arraycopy(src, (y + second) * pw, argb, y * texW + half, half);
				}
				logicalW = 310;
				shownW = 274;
				// 1.19 outlines it in black; 1.8.9 doesn't.
				outlined = !com.flintclient.client.util.FlintInfo.minecraftVersion().startsWith("1.8");
			}
			texture = Texture.upload("title/minecraft_logo", texW, texH, argb, false);
			pixels = argb;
		} catch (Exception | LinkageError e) {
			texture = null;
		}
	}
}
