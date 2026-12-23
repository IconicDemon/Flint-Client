package com.flintclient.client.render;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.jspecify.annotations.Nullable;

/**
 * A screenshot file (PNG or JPEG, whatever its name says) read for the gallery: its size limits are checked before anything is
 * decoded (the file's bytes, then the header's pixel count), and a picture larger than {@code maxSide} across or down (a 5K or
 * 5120x1440 ultrawide screenshot) is read every second, third... pixel so it still shows, instead of being refused as
 * {@link PictureHeader#MAX_SIDE} refuses main menu art. Only the gallery reads this way; Flint's other pictures keep their
 * stricter limits. Platform-free; worker thread.
 *
 * @param pixels the pixels read (at most {@code maxSide} across and down)
 * @param sourceWidth the file's own width, for the viewer's "W x H" line
 * @param sourceHeight the file's own height
 */
public record ScaledPicture(Pixels pixels, int sourceWidth, int sourceHeight) {
	/** The largest file the gallery reads (as the Flint app's gallery, screenshots.rs MAX_DECODE_BYTES). */
	public static final long MAX_FILE_BYTES = 64L << 20;
	/** The most pixels a file may claim (16K by 8K): above it the picture is shown as one that can't be shown. */
	public static final long MAX_PIXELS = 16_384L * 8_192;

	/** Whether a file of {@code bytes} is over the gallery's size limit (checked before it is read). */
	public static boolean tooLarge(long bytes) {
		return bytes > MAX_FILE_BYTES;
	}

	/** Every {@code step}-th pixel keeps the longest side at most {@code maxSide}. */
	static int step(int width, int height, int maxSide) {
		int longest = Math.max(width, height);
		return Math.max(1, (longest + maxSide - 1) / maxSide);
	}

	/**
	 * {@code file}'s pixels at most {@code maxSide} across and down, or null when it is too large (file or header), isn't a
	 * picture or can't be read.
	 */
	public static @Nullable ScaledPicture read(Path file, int maxSide) throws IOException {
		if (tooLarge(Files.size(file))) {
			return null;
		}
		ImageIO.setUseCache(false);
		try (ImageInputStream in = ImageIO.createImageInputStream(file.toFile())) {
			if (in == null) {
				return null;
			}
			Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
			if (!readers.hasNext()) {
				return null;
			}
			ImageReader reader = readers.next();
			try {
				reader.setInput(in, true, true);
				int w = reader.getWidth(0);
				int h = reader.getHeight(0);
				if (w < 1 || h < 1 || (long) w * h > MAX_PIXELS) {
					return null;
				}
				ImageReadParam param = reader.getDefaultReadParam();
				int step = step(w, h, maxSide);
				if (step > 1) {
					param.setSourceSubsampling(step, step, 0, 0);
				}
				BufferedImage image = reader.read(0, param);
				int iw = image.getWidth();
				int ih = image.getHeight();
				return new ScaledPicture(new Pixels(iw, ih, image.getRGB(0, 0, iw, ih, null, 0, iw)), w, h);
			} finally {
				reader.dispose();
			}
		}
	}
}
