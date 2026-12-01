package com.flintclient.client.control.feature.clips;

/**
 * Flint Clips' settings, as the Right Shift page edits them (immutable; {@link #normalized} clamps every field, so a value read
 * from disk or typed by the player is always safe to hand to {@link ClipService#apply}).
 *
 * @param enabled        whether the replay buffer runs at all (the card's toggle)
 * @param lengthSeconds  how much the save key keeps: 10–120 s (default 30)
 * @param resolution     capture size; {@link Resolution#NATIVE} = the window's size, capped at 2160p
 * @param fps            video frames per second: 30, 60, 120 (default 60); the game's own frame rate is never touched
 * @param quality        bitrate preset
 * @param encoder        which encoder: automatic (hardware first) or a specific one
 * @param audio          record the game's sound
 * @param audioVolume    sound level in the clip, 0–100 % (default 100)
 * @param exportPath     where Export writes; empty = the default ({@link ClipService#defaultExportDir})
 */
public record ClipSettings(boolean enabled, int lengthSeconds, Resolution resolution, int fps, Quality quality, EncoderChoice encoder,
		boolean audio, int audioVolume, String exportPath) {

	public static final int MIN_LENGTH = 10;
	public static final int MAX_LENGTH = 120;

	public static ClipSettings defaults() {
		return new ClipSettings(true, 30, Resolution.P1080, 60, Quality.HIGH, EncoderChoice.AUTO, true, 100, "");
	}

	public ClipSettings normalized() {
		int len = Math.max(MIN_LENGTH, Math.min(MAX_LENGTH, lengthSeconds));
		int f = fps <= 30 ? 30 : fps <= 60 ? 60 : 120;
		return new ClipSettings(enabled, len, resolution == null ? Resolution.P1080 : resolution, f, quality == null ? Quality.HIGH : quality,
				encoder == null ? EncoderChoice.AUTO : encoder, audio, Math.max(0, Math.min(100, audioVolume)), exportPath == null ? "" : exportPath.strip());
	}

	public ClipSettings withLength(int seconds) {
		return new ClipSettings(enabled, seconds, resolution, fps, quality, encoder, audio, audioVolume, exportPath).normalized();
	}

	public ClipSettings withExportPath(String path) {
		return new ClipSettings(enabled, lengthSeconds, resolution, fps, quality, encoder, audio, audioVolume, path).normalized();
	}

	/** Capture height presets (width follows the window's aspect, rounded to even). */
	public enum Resolution {
		P720(720), P1080(1080), P1440(1440), P2160(2160), NATIVE(0);

		public final int height;

		Resolution(int height) {
			this.height = height;
		}
	}

	/** Bitrate presets, as bits per pixel per frame of H.264 (1080p60: LOW 6 Mb/s, MEDIUM 10, HIGH 15, ULTRA 25). */
	public enum Quality {
		LOW(0.048), MEDIUM(0.08), HIGH(0.12), ULTRA(0.2);

		public final double bitsPerPixel;

		Quality(double bitsPerPixel) {
			this.bitsPerPixel = bitsPerPixel;
		}

		public long bitrate(int width, int height, int fps) {
			return Math.max(1_000_000L, Math.round((double) width * height * fps * bitsPerPixel));
		}
	}

	/** The encoder the player picked; AUTO tries hardware (NVENC, AMF, Quick Sync, Media Foundation) before software. */
	public enum EncoderChoice {
		AUTO, NVIDIA, AMD, INTEL, WINDOWS, SOFTWARE
	}
}
