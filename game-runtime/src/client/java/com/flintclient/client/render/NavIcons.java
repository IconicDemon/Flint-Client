package com.flintclient.client.render;

import com.flintclient.client.platform.Images;
import com.flintclient.client.platform.Texture;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Flint's 16 × 16 pixel nav icons ({@code textures/gui/navicons/<name>.png}: the title's top bar squares, the pause screen's
 * Partnered Servers tile), each uploaded once and kept. Platform-free, so the pause screen's tiles can use them on every line.
 * Render thread.
 */
public final class NavIcons {
	private static final Map<String, @Nullable Texture> ICONS = new HashMap<>();

	private NavIcons() {
	}

	/** The icon {@code name} as a texture, or null when it can't be read (the caller then draws its own stand-in). */
	public static @Nullable Texture get(String name) {
		if (ICONS.containsKey(name)) {
			return ICONS.get(name);
		}
		Texture texture = null;
		try (InputStream in = NavIcons.class.getResourceAsStream("/assets/flintclient/textures/gui/navicons/" + name + ".png")) {
			if (in != null) {
				ByteArrayOutputStream out = new ByteArrayOutputStream();
				in.transferTo(out);
				Pixels pixels = Images.decode(out.toByteArray());
				if (pixels != null && pixels.width() == 16 && pixels.height() == 16) {
					texture = Texture.upload("navicons/" + name, 16, 16, pixels.argb(), false);
				}
			}
		} catch (Exception | LinkageError e) {
			texture = null;
		}
		ICONS.put(name, texture);
		return texture;
	}
}
