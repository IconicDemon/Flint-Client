package com.flintclient.client.control.rshift;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.feature.clips.ClipInfo;
import com.flintclient.client.control.recap.Recaps;
import com.flintclient.client.platform.Texture;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;

/**
 * Recap's clip thumbnails ({@code thumb.jpg}, 320 wide): read and decoded on Recap's worker the first time a clip is shown, then
 * uploaded on the render thread (one per frame at most, so a full library never stalls a frame), and kept while the game runs
 * (a few hundred KB of GPU memory for a big library). A clip without one, or still being read, has none yet: the card draws its
 * placeholder.
 */
final class RecapThumbs {
	/** A decoded picture waiting to be uploaded. */
	private record Decoded(int width, int height, int[] argb) {
	}

	private static final Map<String, Decoded> READY = new ConcurrentHashMap<>();
	private static final Map<String, Boolean> ASKED = new ConcurrentHashMap<>();
	private static final Map<String, Thumb> TEXTURES = new HashMap<>();
	private static long uploadedFrame = -1;
	private static int serial;

	/** An uploaded thumbnail and its size. */
	record Thumb(Texture texture, int width, int height) {
	}

	private RecapThumbs() {
	}

	/** {@code clip}'s thumbnail, or null while it is read (asked for once). Render thread. */
	static @Nullable Thumb of(ClipInfo clip) {
		String key = clip.id() + "@" + clip.sizeBytes();
		Thumb thumb = TEXTURES.get(key);
		if (thumb != null) {
			return thumb;
		}
		Decoded decoded = READY.get(key);
		if (decoded != null) {
			long frame = com.flintclient.client.platform.Clock.millis() / 8;
			if (frame == uploadedFrame) {
				return null;
			}
			uploadedFrame = frame;
			READY.remove(key);
			Texture texture = Texture.upload("recap/thumb_" + serial++, decoded.width, decoded.height, decoded.argb, true);
			thumb = new Thumb(texture, decoded.width, decoded.height);
			TEXTURES.put(key, thumb);
			return thumb;
		}
		Path file = clip.thumbnail();
		if (file != null && ASKED.putIfAbsent(key, Boolean.TRUE) == null) {
			Recaps.background(() -> READY.put(key, read(file)));
		}
		return null;
	}

	/** Forgets a deleted clip's thumbnail. Render thread. */
	static void forget(ClipInfo clip) {
		String key = clip.id() + "@" + clip.sizeBytes();
		Thumb thumb = TEXTURES.remove(key);
		if (thumb != null) {
			thumb.texture().release();
		}
		READY.remove(key);
		ASKED.remove(key);
	}

	private static Decoded read(Path file) {
		try {
			BufferedImage image = javax.imageio.ImageIO.read(file.toFile());
			if (image != null) {
				int w = image.getWidth();
				int h = image.getHeight();
				int[] argb = image.getRGB(0, 0, w, h, null, 0, w);
				for (int i = 0; i < argb.length; i++) {
					argb[i] |= 0xFF000000;
				}
				return new Decoded(w, h, argb);
			}
		} catch (Exception | LinkageError e) {
			FlintLog.LOGGER.debug("Flint: couldn't read the clip thumbnail {}", file, e);
		}
		// A dark tile: the card stops asking.
		return new Decoded(2, 2, new int[] {0xFF15161A, 0xFF15161A, 0xFF15161A, 0xFF15161A});
	}
}
