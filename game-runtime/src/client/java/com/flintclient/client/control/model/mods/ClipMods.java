package com.flintclient.client.control.model.mods;

import com.flintclient.client.control.feature.clips.ClipSettings;
import com.flintclient.client.control.feature.clips.Clips;
import com.flintclient.client.control.model.BoolSetting;
import com.flintclient.client.control.model.Category;
import com.flintclient.client.control.model.IconId;
import com.flintclient.client.control.model.IntSetting;
import com.flintclient.client.control.model.KeySetting;
import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.OptionSetting;
import com.flintclient.client.control.model.SettingDescriptor;
import com.flintclient.client.control.model.TextSetting;
import org.jspecify.annotations.Nullable;

/**
 * Recap (the clips engine's {@code flint_clips}): Flint's instant replay. While it is on, the last moments of play are kept (video
 * and the game's sound); the Save clip key (F8) keeps them as a clip in Recap's library, which the Right Shift menu opens (its
 * top-right button). A clip plays in Flint's own player; Export writes it to the export folder ({@link #EXPORT_PATH}, empty:
 * Recap's own folder). The capture itself is the clips engine's ({@code control.feature.clips.ClipService}); this is what the
 * player chooses, handed to the engine by {@link #settings}.
 */
public final class ClipMods {
	private ClipMods() {
	}

	public static final class Recap {
		public static final String ID = Clips.MOD_ID;

		public static final KeySetting SAVE_KEY = new KeySetting("saveClipKey", "Save clip", "Keeps the last moments as a clip",
			"key.keyboard.f8");
		public static final IntSetting LENGTH = new IntSetting("clipSeconds", "Clip length", "How far back a saved clip reaches", 30,
			ClipSettings.MIN_LENGTH, ClipSettings.MAX_LENGTH, 5, " s");

		/** The video's height (its width follows the window's shape): the usual sizes, or the window's own (Native, up to 4K). */
		public static final OptionSetting RESOLUTION = new OptionSetting("resolution", "Resolution",
			"Native records at the window's own size, up to 4K", 1, "720p", "720p", "1080p", "1080p", "1440p", "1440p", "2160p", "4K",
			"native", "Native");
		/** {@link #RESOLUTION}'s choices in the engine's terms. */
		public static final ClipSettings.Resolution[] RESOLUTIONS = {ClipSettings.Resolution.P720, ClipSettings.Resolution.P1080,
			ClipSettings.Resolution.P1440, ClipSettings.Resolution.P2160, ClipSettings.Resolution.NATIVE};
		public static final OptionSetting FPS = new OptionSetting("fps", "Frame rate", "The clip's frames a second; the game's own never change",
			1, "30", "30 FPS", "60", "60 FPS", "120", "120 FPS");
		public static final int[] FPS_VALUES = {30, 60, 120};
		/** The bitrate: how sharp fast motion stays, against the clip's size. */
		public static final OptionSetting QUALITY = new OptionSetting("quality", "Quality",
			"Higher keeps fast fights sharper and makes larger clips", 2, "low", "Light", "medium", "Balanced", "high", "High", "ultra", "Ultra");
		public static final ClipSettings.Quality[] QUALITIES = {ClipSettings.Quality.LOW, ClipSettings.Quality.MEDIUM, ClipSettings.Quality.HIGH,
			ClipSettings.Quality.ULTRA};
		/** Who encodes: Auto picks the graphics card's encoder when there is one. */
		public static final OptionSetting ENCODER = new OptionSetting("encoder", "Encoder",
			"Auto uses your graphics card's video encoder when it has one, so the game keeps every frame", 0, "auto", "Auto", "nvidia",
			"NVIDIA NVENC", "amd", "AMD AMF", "intel", "Intel Quick Sync", "windows", "Media Foundation", "software", "Software (x264)");
		public static final ClipSettings.EncoderChoice[] ENCODERS = ClipSettings.EncoderChoice.values();

		/** While a screen share or stream encodes on the graphics card (Discord, OBS...): Lighter records 30 FPS meanwhile. */
		public static final OptionSetting WHILE_SHARING = new OptionSetting("whileSharing", "While screen sharing",
			"Lighter records 30 FPS while Discord or OBS shares your screen, so both stay smooth; the clip keeps every second", 0, "lighter", "Lighter (30 FPS)", "keep",
			"Keep quality");

		public static final BoolSetting GAME_AUDIO = new BoolSetting("gameAudio", "Game sound", "The game's sound in clips", true);
		public static final IntSetting AUDIO_VOLUME = new IntSetting("gameAudioVolume", "Sound volume", "In the clip, not in the game", 100, 0, 100,
			5, "%");

		public static final BoolSetting SAVED_NOTICE = new BoolSetting("savedNotice", "Clip saved notice",
			"A small notice when a clip is kept; never while Streamer Mode is on", true);

		/** Where Export writes; empty: Recap's own folder. Checked as it is pasted ({@code control.recap.ExportPath}). */
		public static final TextSetting EXPORT_PATH = new TextSetting("exportPath", "Export folder",
			"Paste a folder; it saves by itself. The arrow goes back to Recap's own folder", "", 400);

		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Recap", "Save the last moments of play, with sound")
			.keywords("clip", "clips", "replay", "instant replay", "medal", "record", "recording", "video", "highlight", "shadowplay", "pov")
			.icon(IconId.GAUGE).category(Category.UTILITY)
			.section("Saving", SAVE_KEY, LENGTH, SAVED_NOTICE)
			.section("Video", RESOLUTION, FPS, QUALITY, ENCODER, WHILE_SHARING)
			.section("Sound", GAME_AUDIO, AUDIO_VOLUME)
			.section("Export", EXPORT_PATH)
			.note("Clips stay in Recap's library: the Recap button at the top right of the Right Shift menu opens it, and Export writes a "
				+ "clip to your export folder.")
			.build();

		private Recap() {
		}

		/** The engine's settings for {@code module} (the card's switch is {@code enabled}). */
		public static ClipSettings settings(ModuleState module) {
			return new ClipSettings(module.enabled(), module.integer(LENGTH), RESOLUTIONS[index(module.option(RESOLUTION), RESOLUTIONS.length)],
				FPS_VALUES[index(module.option(FPS), FPS_VALUES.length)], QUALITIES[index(module.option(QUALITY), QUALITIES.length)],
				ENCODERS[index(module.option(ENCODER), ENCODERS.length)], module.bool(GAME_AUDIO), module.integer(AUDIO_VOLUME),
				module.text(EXPORT_PATH)).normalized();
		}

		/** A clip's size in bytes, roughly, for a {@code width × height} video: its bitrate (and 192 kbit/s of sound) for its length. */
		public static long estimateBytes(ModuleState module, int width, int height) {
			ClipSettings s = settings(module);
			double bits = s.quality().bitrate(width, height, s.fps()) + (s.audio() ? 192_000 : 0);
			return Math.round(bits / 8.0 * s.lengthSeconds());
		}

		private static int index(int i, int n) {
			return i < 0 ? 0 : i >= n ? n - 1 : i;
		}

		/** Why {@code setting} changes nothing as the module is set now, or null. Allocation-free. */
		public static @Nullable String inactiveReason(ModuleState module, SettingDescriptor<?> setting) {
			if (setting == AUDIO_VOLUME) {
				return module.bool(GAME_AUDIO) ? null : "Turn on Game sound first";
			}
			return null;
		}
	}
}
