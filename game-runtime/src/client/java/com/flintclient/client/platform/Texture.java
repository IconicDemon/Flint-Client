package com.flintclient.client.platform;

import com.flintclient.client.FlintClient;
import com.mojang.blaze3d.platform.NativeImage;
import java.nio.IntBuffer;
import net.minecraft.client.Minecraft;
import com.flintclient.client.compat.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/**
 * A texture Flint made and {@link Frame#blit draws} from: the mask atlas, a card picture. Made from ARGB pixels; registered
 * with Minecraft's texture manager under {@code flintclient:<path>} (one registered under the same path is replaced), and
 * freed with {@link #release}. One made by {@link #upload} can have a rectangle at its top left rewritten
 * ({@link #writeTopLeft}: an animated cape's frames). Platform class (see {@link Clock}). Render thread.
 */
public final class Texture {
	private final Identifier id;
	private final @Nullable DynamicTexture pixels;
	/** {@link #writeTopLeft}'s staging image (made at its first write, kept until {@link #release}) and its pixels as ints. */
	private @Nullable NativeImage staging;
	private @Nullable IntBuffer stagingPixels;
	/** A texture with mipmaps ({@link #uploadMipmapped}), its levels, and each level's staging image (null: none). */
	private final com.flintclient.client.compat.@Nullable AbstractTexture mip;
	private final int levels;
	private final @Nullable NativeImage @Nullable [] mipStaging;
	/** Each smaller level's pixels, kept between writes (an animated cape writes one every frame change). */
	private final int @Nullable [][] mipPixels;

	Texture(Identifier id) {
		this(id, null);
	}

	private Texture(Identifier id, @Nullable DynamicTexture pixels) {
		this(id, pixels, null, 1);
	}

	private Texture(Identifier id, @Nullable DynamicTexture pixels, com.flintclient.client.compat.@Nullable AbstractTexture mip, int levels) {
		this.id = id;
		this.pixels = pixels;
		this.mip = mip;
		this.levels = levels;
		this.mipStaging = mip == null ? null : new NativeImage[levels];
		this.mipPixels = mip == null ? null : new int[levels][];
	}

	/** Mip levels for a {@code width × height} cape texture: down to 64×32 (one pixel per unit), at most 7. */
	static int mipLevels(int width, int height) {
		int levels = 1;
		while (levels < 7 && width >> levels >= 64 && height >> levels >= 32) {
			levels++;
		}
		return levels;
	}

	/**
	 * A {@code width × height} texture of {@code argb} pixels with mipmaps, sampled as Minecraft samples its block atlas (nearest
	 * up close, the smaller levels further away): an HD cape stays pixel-sharp near and doesn't sparkle far away (one pixel on
	 * screen covering many of the texture's picked one of them, a different one each frame). Rewritten like {@link #upload}'s
	 * ({@link #writeTopLeft}: every level of the rectangle). A line that can't make one (or a texture too small for levels):
	 * {@link #upload}.
	 */
	public static Texture uploadMipmapped(String path, int width, int height, int[] argb) {
		return uploadMipmapped(path, width, height, argb, false);
	}

	/**
	 * {@link #uploadMipmapped(String, int, int, int[])}, magnified smoothly when {@code smooth} (HD art: linear up close, so its
	 * fine lines aren't jagged where the cape covers more screen pixels than it has; {@code CapeSampling} decides), else as crisp
	 * squares (pixel art). Far away both are trilinear with anisotropic filtering.
	 */
	public static Texture uploadMipmapped(String path, int width, int height, int[] argb, boolean smooth) {
		int levels = mipLevels(width, height);
		Identifier id = id(path);
		com.flintclient.client.compat.AbstractTexture mip = null;
		if (levels > 1) {
			try {
				mip = com.flintclient.client.compat.Textures.mipTexture(id.toString(), width, height, levels, smooth);
			} catch (RuntimeException | LinkageError e) {
				mip = null;
			}
		}
		if (mip == null) {
			return upload(path, width, height, argb, smooth);
		}
		com.flintclient.client.compat.Textures.register(id, mip);
		Texture texture = new Texture(id, null, mip, levels);
		int[] layout = new int[width * height];
		for (int i = 0; i < layout.length; i++) {
			layout[i] = WRITE_LAYOUT.from(argb[i]);
		}
		texture.writeLevels(layout, width, height);
		return texture;
	}

	/**
	 * {@code argb} ({@code width × height}) in {@link #WRITE_LAYOUT} with its mipmap levels ({@link #withMips}), ready for
	 * {@link #uploadMipmappedPrepared}; null when the texture would have no levels (it is then uploaded from the argb). Pure; made
	 * on a loader thread, so the render thread only copies and uploads.
	 */
	public static int @Nullable [] prepareMipmapped(int[] argb, int width, int height) {
		if (mipLevels(width, height) <= 1) {
			return null;
		}
		int[] layout = new int[width * height];
		for (int i = 0; i < layout.length; i++) {
			layout[i] = WRITE_LAYOUT.from(argb[i]);
		}
		return withMips(layout, width, height);
	}

	/**
	 * {@link #uploadMipmapped(String, int, int, int[], boolean)} from {@link #prepareMipmapped}'s pixels: the same texture, with
	 * no per-pixel work here.
	 */
	public static Texture uploadMipmappedPrepared(String path, int width, int height, int[] prepared, boolean smooth) {
		int levels = mipLevels(width, height);
		Identifier id = id(path);
		com.flintclient.client.compat.AbstractTexture mip = null;
		if (levels > 1) {
			try {
				mip = com.flintclient.client.compat.Textures.mipTexture(id.toString(), width, height, levels, smooth);
			} catch (RuntimeException | LinkageError e) {
				mip = null;
			}
		}
		if (mip == null) {
			// no mipmapped texture on this line or GPU: the plain upload, from the top level turned back into argb
			int[] argb = new int[width * height];
			for (int i = 0; i < argb.length; i++) {
				argb[i] = toArgb(prepared[i]);
			}
			return upload(path, width, height, argb, smooth);
		}
		com.flintclient.client.compat.Textures.register(id, mip);
		Texture texture = new Texture(id, null, mip, levels);
		texture.writeLevels(prepared, width, height);
		return texture;
	}

	/** {@link #WRITE_LAYOUT}'s pixel back in {@code 0xAARRGGBB}. */
	static int toArgb(int layout) {
		if (WRITE_LAYOUT == com.flintclient.client.control.feature.CapeFrames.Layout.ARGB) {
			return layout;
		}
		return java.nio.ByteOrder.nativeOrder() == java.nio.ByteOrder.LITTLE_ENDIAN
			? layout & 0xFF00FF00 | layout >>> 16 & 0xFF | (layout & 0xFF) << 16 : layout >>> 8 | layout << 24;
	}

	/**
	 * An animated cape's frame kept on the GPU, to be copied into {@code into} ({@link #copyInto}): {@code pixels}
	 * ({@link #WRITE_LAYOUT}, the frame alone or with its levels from {@link #withMips}), {@code width × height}, with as many
	 * levels as {@code into}, each exactly what {@link #writeTopLeft} would write there. Uploaded once, keeping no staging copy.
	 * Null: {@code into} has no levels, or this line or GPU can't copy textures (frames are then written). Render thread.
	 */
	public static @Nullable Texture uploadFrame(String path, int width, int height, int[] pixels, Texture into) {
		if (into.mip == null || !com.flintclient.client.compat.Textures.canCopyMips(into.mip)) {
			return null;
		}
		Identifier id = id(path);
		// Sampled never (only copied from); made as a cape texture is, so its levels have the same sizes.
		com.flintclient.client.compat.AbstractTexture mip = com.flintclient.client.compat.Textures.mipTexture(id.toString(), width,
			height, into.levels, false);
		com.flintclient.client.compat.Textures.register(id, mip);
		Texture texture = new Texture(id, null, mip, into.levels);
		texture.writeLevels(pixels, width, height);
		NativeImage[] stagings = texture.mipStaging;
		if (stagings != null) {
			for (int l = 0; l < stagings.length; l++) {
				if (stagings[l] != null) {
					stagings[l].close();
					stagings[l] = null;
				}
			}
		}
		return texture;
	}

	/**
	 * Copies this frame ({@link #uploadFrame}) into the top left of {@code into}, every level ({@code width × height} at the top,
	 * each smaller one halved as {@link #withMips} halves), on the GPU: what {@link #writeTopLeft} with its pixels wrote, without
	 * uploading anything. Render thread, between frames.
	 */
	public void copyInto(Texture into, int width, int height) {
		com.flintclient.client.compat.AbstractTexture from = mip;
		com.flintclient.client.compat.AbstractTexture to = into.mip;
		if (from == null || to == null) {
			throw new IllegalStateException("only a frame made by uploadFrame is copied, into a mipmapped texture");
		}
		int w = width;
		int h = height;
		for (int l = 0; l < levels && l < into.levels; l++) {
			com.flintclient.client.compat.Textures.copyMip(from, to, l, w, h);
			w = Math.max(1, w / 2);
			h = Math.max(1, h / 2);
		}
	}

	/** The most levels a mipmapped texture has ({@link #mipLevels}), so the most {@link #withMips} makes. */
	private static final int MAX_LEVELS = 7;

	/**
	 * {@code frame} ({@code width × height}, {@link #WRITE_LAYOUT}) followed by each smaller level, each the one above halved
	 * exactly as {@link #writeTopLeft} would halve it ({@link #halve}), {@link #MAX_LEVELS} levels in all. Given to
	 * {@link #writeTopLeft} instead of the frame, the levels are copied, not made again: an animated cape's frames are made
	 * so on a loader thread, and a frame change on the render thread is a copy and an upload. Pure; any thread.
	 */
	public static int[] withMips(int[] frame, int width, int height) {
		int total = 0;
		for (int l = 0, w = width, h = height; l < MAX_LEVELS; l++, w = Math.max(1, w / 2), h = Math.max(1, h / 2)) {
			total += w * h;
		}
		int[] out = java.util.Arrays.copyOf(frame, total);
		int at = 0;
		int w = width;
		int h = height;
		int[] level = frame;
		for (int l = 1; l < MAX_LEVELS; l++) {
			int nw = Math.max(1, w / 2);
			int nh = Math.max(1, h / 2);
			level = halve(level, w, h, nw, nh, new int[nw * nh]);
			at += w * h;
			System.arraycopy(level, 0, out, at, nw * nh);
			w = nw;
			h = nh;
		}
		return out;
	}

	/**
	 * Writes {@code pixels} ({@link #WRITE_LAYOUT}) at the top left of every level, each level the one above halved; or, when
	 * {@code pixels} holds more than one level ({@link #withMips}), each level as given.
	 */
	private void writeLevels(int[] pixels, int width, int height) {
		com.flintclient.client.compat.AbstractTexture texture = mip;
		NativeImage[] stagings = mipStaging;
		if (texture == null || stagings == null) {
			return;
		}
		boolean prepared = pixels.length > width * height;
		int at = 0;
		int[] level = pixels;
		int w = width;
		int h = height;
		for (int l = 0; l < levels && w > 0 && h > 0; l++) {
			if (l > 0 && prepared && l < MAX_LEVELS) {
				at += w * h;
				w = Math.max(1, w / 2);
				h = Math.max(1, h / 2);
			} else if (l > 0) {
				int nw = Math.max(1, w / 2);
				int nh = Math.max(1, h / 2);
				int[][] kept = mipPixels;
				int[] into = kept == null ? null : kept[l];
				if (into == null || into.length != nw * nh) {
					into = new int[nw * nh];
					if (kept != null) {
						kept[l] = into;
					}
				}
				level = halve(level, w, h, nw, nh, into);
				w = nw;
				h = nh;
			}
			NativeImage image = stagings[l];
			if (image == null || image.getWidth() != w || image.getHeight() != h) {
				if (image != null) {
					image.close();
				}
				image = new NativeImage(w, h, false);
				stagings[l] = image;
			}
			MemoryUtil.memIntBuffer(image.getPointer(), w * h).put(0, level, prepared ? at : 0, w * h);
			com.flintclient.client.compat.Textures.writeMip(texture, image, l, 0, 0);
		}
	}

	/**
	 * {@code src} ({@code w × h}, four 8-bit channels a pixel in any order) as {@code nw × nh}: each pixel the average of the 2×2
	 * block above it, every channel alone, weighted by alpha (a transparent pixel adds no colour, as {@code CapeFrames} downscales).
	 * The alpha byte is the top one of {@link #WRITE_LAYOUT} on a little-endian machine.
	 */
	static int[] halve(int[] src, int w, int h, int nw, int nh, int[] out) {
		boolean alphaTop = WRITE_LAYOUT.from(0xFF000000) == 0xFF000000;
		int as = alphaTop ? 24 : 0;
		int s1 = alphaTop ? 0 : 8;
		for (int y = 0; y < nh; y++) {
			int y0 = Math.min(h - 1, y * 2);
			int y1 = Math.min(h - 1, y * 2 + 1);
			for (int x = 0; x < nw; x++) {
				int x0 = Math.min(w - 1, x * 2);
				int x1 = Math.min(w - 1, x * 2 + 1);
				int p0 = src[y0 * w + x0];
				int p1 = src[y0 * w + x1];
				int p2 = src[y1 * w + x0];
				int p3 = src[y1 * w + x1];
				if (((p0 & p1 & p2 & p3) >>> as & 0xFF) == 0xFF) {
					// All four opaque (most of a cape): the weighted average below is then (sum + 2) / 4 for every channel,
					// alpha included (255 * (sum + 2) / 1020), so two lanes at a time, no division. Same pixels
					// (TextureHalveTest), much cheaper: an HD animated cape re-halves ~128k pixels on the render thread at
					// each frame change.
					int lo = (p0 & 0x00FF00FF) + (p1 & 0x00FF00FF) + (p2 & 0x00FF00FF) + (p3 & 0x00FF00FF) + 0x00020002;
					int hi = (p0 >>> 8 & 0x00FF00FF) + (p1 >>> 8 & 0x00FF00FF) + (p2 >>> 8 & 0x00FF00FF) + (p3 >>> 8 & 0x00FF00FF) + 0x00020002;
					out[y * nw + x] = lo >>> 2 & 0x00FF00FF | (hi >>> 2 & 0x00FF00FF) << 8;
					continue;
				}
				int a0 = p0 >>> as & 0xFF;
				int a1 = p1 >>> as & 0xFF;
				int a2 = p2 >>> as & 0xFF;
				int a3 = p3 >>> as & 0xFF;
				int a = a0 + a1 + a2 + a3;
				if (a == 0) {
					// All four transparent: the average colour of those that carry one (an HD cape's edges bled by
					// CapeSampling.bleed), still transparent, so a smaller level fades out in the art's colour, not black.
					out[y * nw + x] = com.flintclient.client.control.feature.CapeSampling.transparentAverage(p0, p1, p2, p3, as, s1);
					continue;
				}
				int pixel = (a + 2) / 4 << as;
				for (int c = 0; c < 3; c++) {
					int sh = s1 + c * 8;
					int v = (p0 >>> sh & 0xFF) * a0 + (p1 >>> sh & 0xFF) * a1 + (p2 >>> sh & 0xFF) * a2 + (p3 >>> sh & 0xFF) * a3;
					pixel |= (v + a / 2) / a << sh;
				}
				out[y * nw + x] = pixel;
			}
		}
		return out;
	}

	/**
	 * A picture bundled in Flint's jar at {@code assets/flintclient/<path>}, which Minecraft's texture manager loads the first
	 * time it is drawn (its {@code .mcmeta} says how it is sampled); null when this jar doesn't carry it.
	 */
	public static @Nullable Texture bundled(String path) {
		return Texture.class.getResource("/assets/" + FlintClient.MOD_ID + "/" + path) == null ? null : new Texture(id(path));
	}

	/** The id of a texture of Flint's at {@code path} (not necessarily registered yet). */
	static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(FlintClient.MOD_ID, path);
	}

	/**
	 * A {@code width × height} texture of {@code argb} pixels (row by row), uploaded and registered as {@code flintclient:<path>};
	 * {@code smooth} samples it with linear filtering, clamped at its edges (a picture drawn a little larger or smaller than
	 * its size), otherwise nearest.
	 */
	public static Texture upload(String path, int width, int height, int[] argb, boolean smooth) {
		NativeImage image = new NativeImage(width, height, false);
		// Row by row into the image's memory in its layout: a 2048×1024 HD cape in a few milliseconds (a pixel at a time took
		// several times that on the render thread, the moment a cape was picked).
		IntBuffer ints = MemoryUtil.memIntBuffer(image.getPointer(), width * height);
		int[] row = new int[width];
		for (int y = 0; y < height; y++) {
			int at = y * width;
			for (int x = 0; x < width; x++) {
				row[x] = WRITE_LAYOUT.from(argb[at + x]);
			}
			ints.put(at, row, 0, width);
		}
		Identifier id = id(path);
		Pixels texture = new Pixels(id, image, smooth);
		com.flintclient.client.compat.Textures.register(id, texture);
		return new Texture(id, texture);
	}

	/**
	 * A {@code width × height} texture of {@code pixels} already in {@link #WRITE_LAYOUT} (row by row), registered as
	 * {@code flintclient:<path>} and sampled as they are: one copy and one upload, and no CPU copy kept, for a picture that is
	 * never written again (a Cosmetics tile's picture, an animated cape's frames side by side).
	 */
	public static Texture uploadFixed(String path, int width, int height, int[] pixels) {
		return uploadFixed(path, width, height, pixels, false);
	}

	/** {@link #uploadFixed(String, int, int, int[])}, sampled smoothly when {@code smooth} (a picture drawn larger or smaller). */
	public static Texture uploadFixed(String path, int width, int height, int[] pixels, boolean smooth) {
		NativeImage image = new NativeImage(width, height, false);
		MemoryUtil.memIntBuffer(image.getPointer(), width * height).put(0, pixels, 0, width * height);
		Identifier id = id(path);
		Pixels texture = new Pixels(id, image, smooth);
		// Uploaded: only uploading it again would read the CPU copy, which nothing does.
		texture.setPixels(new NativeImage(1, 1, false));
		com.flintclient.client.compat.Textures.register(id, texture);
		return new Texture(id, null);
	}

	/**
	 * Writes {@code width × height} pixels at the top left of this texture (made by {@link #upload}, at least that large) and
	 * uploads only that rectangle. {@code pixels} are row by row in the layout of {@code NativeImage}'s memory (R, G, B, A
	 * bytes read as this machine's ints: {@code CapeFrames.Layout.RGBA_BYTES}), so this is one copy into a staging image made
	 * at the first write and reused. Render thread, between frames (not inside a render pass).
	 */
	/** The layout {@link #writeTopLeft} takes. */
	public static final com.flintclient.client.control.feature.CapeFrames.Layout WRITE_LAYOUT = com.flintclient.client.control.feature.CapeFrames.Layout.RGBA_BYTES;

	public void writeTopLeft(int[] pixels, int width, int height) {
		if (mip != null) {
			writeLevels(pixels, width, height);
			return;
		}
		DynamicTexture texture = this.pixels;
		if (texture == null) {
			throw new IllegalStateException("only a texture made by upload can be written");
		}
		NativeImage image = staging;
		IntBuffer ints = stagingPixels;
		if (image == null || ints == null || image.getWidth() != width || image.getHeight() != height) {
			if (image != null) {
				image.close();
			}
			image = new NativeImage(width, height, false);
			ints = MemoryUtil.memIntBuffer(image.getPointer(), width * height);
			staging = image;
			stagingPixels = ints;
		}
		ints.put(0, pixels, 0, width * height);
		com.flintclient.client.compat.Textures.writeImage(texture, image, 0, 0);
	}

	/** Minecraft's id for it, for code on this engine's side of the platform classes. */
	public Identifier id() {
		return id;
	}

	/** Frees the texture (drawing it afterwards draws Minecraft's missing texture). */
	public void release() {
		Minecraft.getInstance().getTextureManager().release(id);
		NativeImage image = staging;
		staging = null;
		stagingPixels = null;
		if (image != null) {
			image.close();
		}
		NativeImage[] stagings = mipStaging;
		if (stagings != null) {
			for (int l = 0; l < stagings.length; l++) {
				if (stagings[l] != null) {
					stagings[l].close();
					stagings[l] = null;
				}
			}
		}
	}

	/** A texture of pixels, sampled smoothly (linear, clamped at its edges) or as they are. */
	private static final class Pixels extends DynamicTexture {
		Pixels(Identifier id, NativeImage image, boolean smooth) {
			super(id::toString, image);
			if (smooth) {
				this.sampler = com.flintclient.client.compat.McCompat.linearClampSampler();
			}
		}
	}
}
