package com.flintclient.client.platform;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;

/**
 * Coverage for dark text on light surfaces. Minecraft blends a glyph's coverage straight onto what is under it, so the
 * partly covered pixels of dark text on a light surface (Ice Cream's cards) come out pale: the same text measured softer
 * there than light text on a dark surface (fewer pixels at full ink). Faces drawn in dark ink are rasterised apart
 * ({@link FontRef#dark}, names ending {@value #DARK}) and their coverage raised by {@link #LUT} ({@code 1 - (1 - c)^1.8}): a
 * half-covered pixel draws at 71%, a fully covered one stays as it is, an empty one stays empty. Faces are known by their
 * rasteriser's address ({@link #register}: FreeType's face, or stb_truetype's font info on 1.19.x, through {@link Face});
 * the bitmaps are changed as the rasteriser copies them into the glyph's image ({@code FontGammaMixin}, on every line;
 * 1.8.9's {@code TrueTypeText} raises its own the same way). Safe on any thread.
 */
public final class FontGamma {
	/** The name suffix of a dark face's font set. */
	public static final String DARK = "_d";
	/** Coverage 0-255 to the coverage drawn for dark ink. */
	public static final byte[] LUT = lut(1.8);
	private static final Set<Long> FACES = ConcurrentHashMap.newKeySet();
	private static volatile @Nullable Boolean supported;

	private FontGamma() {
	}

	static byte[] lut(double power) {
		byte[] lut = new byte[256];
		for (int c = 0; c < 256; c++) {
			lut[c] = (byte) Math.round(255.0 * (1.0 - Math.pow(1.0 - c / 255.0, power)));
		}
		return lut;
	}

	/** {@code c} (0-255) as drawn for dark ink. Pure. */
	public static int raise(int c) {
		return LUT[c & 255] & 255;
	}

	/** Whether this line raises dark faces' coverage (its {@code FontGammaMixin} was applied, which sets the property). */
	public static boolean supported() {
		Boolean known = supported;
		if (known == null) {
			// Read once text is drawn: Minecraft loaded NativeImage (and so applied the mixin) while opening its window.
			known = Boolean.getBoolean("flint.fontGamma");
			supported = known;
		}
		return known;
	}

	/** Whether {@code name} (a font set's path) is a dark face's. */
	public static boolean darkName(String name) {
		return name.endsWith(DARK);
	}

	/** A TrueType glyph provider (Minecraft's, through {@code TrueTypeFaceMixin}): its rasteriser's address, 0 once closed. */
	public interface Face {
		long flint$faceAddress();
	}

	/** Marks {@code provider}'s face as drawn in dark ink when {@code name} is a dark face's; nothing for any other provider. */
	public static void register(String name, @Nullable Object provider) {
		if (provider instanceof Face face && darkName(name)) {
			long address = face.flint$faceAddress();
			if (address != 0L) {
				FACES.add(address);
			}
		}
	}

	/** Whether the FreeType face at {@code address} draws in dark ink. */
	public static boolean darkFace(long address) {
		return !FACES.isEmpty() && FACES.contains(address);
	}

	/** Forgets every face: fonts are being reloaded and closed, and FreeType may hand their addresses to others. */
	public static void clear() {
		FACES.clear();
	}
}
