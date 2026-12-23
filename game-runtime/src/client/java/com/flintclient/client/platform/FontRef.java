package com.flintclient.client.platform;

import com.flintclient.client.FlintClient;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * A font as the engine names it: Minecraft's own ({@link #MINECRAFT}), or one of Flint's bundled TrueType faces rasterised
 * for one pixel scale ({@link #bundled}). {@code render.FontFace} hands these out per scale. Platform class (see {@link Clock}).
 */
public final class FontRef {
	/** Minecraft's own (bitmap) font. */
	public static final FontRef MINECRAFT = new FontRef(FontDescription.DEFAULT);

	private final FontDescription description;
	private final Style style;
	/** How a bundled face was made (its name, file, size and scale), for {@link #dark}; null for Minecraft's font. */
	private final @Nullable String name;
	private final @Nullable String file;
	private final float size;
	private final int oversample;
	private @Nullable FontRef dark;

	private FontRef(FontDescription description) {
		this(description, null, null, 0, 0);
	}

	private FontRef(FontDescription description, @Nullable String name, @Nullable String file, float size, int oversample) {
		this.description = description;
		this.style = Style.EMPTY.withFont(description);
		this.name = name;
		this.file = file;
		this.size = size;
		this.oversample = oversample;
	}

	/**
	 * A bundled face: {@code file} (a TrueType file in Flint's assets) at {@code size} GUI units, rasterised for
	 * {@code oversample} pixels per unit, named {@code flintclient:<name>}. Its font set is made the first time it is drawn
	 * ({@link FontSets}). Render thread.
	 */
	public static FontRef bundled(String name, String file, float size, int oversample) {
		Identifier id = Identifier.fromNamespaceAndPath(FlintClient.MOD_ID, name);
		FontSets.register(id, new FontSets.Spec(file, size, oversample));
		return new FontRef(new FontDescription.Resource(id), name, file, size, oversample);
	}

	/**
	 * This face for dark ink on a light surface: the same glyphs with their coverage raised ({@link FontGamma}), a font set of
	 * its own; this font itself for Minecraft's font, a dark face already, or a line that doesn't raise coverage. Render thread.
	 */
	public FontRef dark() {
		if (dark != null) {
			return dark;
		}
		if (name == null || file == null || FontGamma.darkName(name) || !FontGamma.supported()) {
			return this;
		}
		dark = bundled(name + FontGamma.DARK, file, size, oversample);
		return dark;
	}

	/** Minecraft's own font description, for code on this engine's side of the platform classes. */
	public FontDescription description() {
		return description;
	}

	Style style() {
		return style;
	}
}
