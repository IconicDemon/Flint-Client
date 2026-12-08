package com.flintclient.client.season.music;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.feature.Mods;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.MusicMods;
import com.flintclient.client.season.Season;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Winter Music on every line: each line's engine side ({@link WinterMusicPlayer.Out}, Minecraft's sound manager streaming the
 * tracks) calls {@link #tick} from its client tick, and its menu-music hook asks {@link #replacesVanilla}. Plays only while a
 * season is on, Winter Music is on and no world is loaded; in a world, once faded out, a tick is one test and nothing else.
 * Platform-free.
 */
public final class WinterMusic {
	/** The tracks: {@code flintclient:winter_music.1} to {@code .5} (sounds/winter/winter_1.ogg to 5, streamed). */
	public static final int TRACKS = MusicMods.WinterMusic.TRACK_NAMES.length;
	/** The tracks' lengths, made with them: "track seconds" per line. */
	private static final String LENGTHS = "/assets/flintclient/sounds/winter/lengths.txt";

	/**
	 * QA: {@code -Dflint.wintermusic.qaMuted=true} plays with Minecraft's Master volume at 0 (silent tests: the engine plays the
	 * tracks unheard, and the log shows them start, cross over and stop).
	 */
	private static final boolean QA_MUTED = Boolean.getBoolean("flint.wintermusic.qaMuted");

	private static WinterMusicPlayer player;
	private static int index = -1;
	private static boolean replacing;

	private WinterMusic() {
	}

	/**
	 * One client tick. {@code inWorld}: a world is loaded (or loading); {@code vanilla}: Minecraft's Master times Music volume
	 * (0: stay silent, as Minecraft's own music would).
	 */
	public static void tick(WinterMusicPlayer.Out out, boolean inWorld, float vanilla) {
		WinterMusicPlayer p = player;
		if (inWorld && (p == null || p.idle())) {
			replacing = false;
			return;
		}
		ModuleState state = inWorld ? null : state();
		boolean want = !inWorld && state != null && wants(vanilla > 0 || QA_MUTED, state.enabled(), Season.on(), Season.state().effects());
		replacing = want;
		if (p == null) {
			if (!want) {
				return;
			}
			p = new WinterMusicPlayer(out, new WinterPlaylist(TRACKS, System.nanoTime()), lengths());
			player = p;
		}
		float volume = state == null ? 1 : state.integer(MusicMods.WinterMusic.VOLUME) / 100f;
		int favourite = state == null ? 0 : state.integer(MusicMods.WinterMusic.TRACK);
		p.tick(want, volume, favourite);
	}

	/**
	 * Whether the music plays (out of any world): Minecraft's music audible, Winter Music on, a season on, and the season's
	 * effects on (the Flint app's "Seasonal effects" off means the old Flint: no snow, no music).
	 */
	static boolean wants(boolean audible, boolean enabled, boolean seasonOn, boolean seasonEffects) {
		return audible && enabled && seasonOn && seasonEffects;
	}

	/** Whether Flint's winter music stands in for Minecraft's menu music now (its music manager then waits). */
	public static boolean replacesVanilla() {
		return replacing;
	}

	/** The player, null before the music first played (QA reads its state). */
	public static WinterMusicPlayer player() {
		return player;
	}

	private static ModuleState state() {
		try {
			if (index < 0) {
				index = Mods.index(MusicMods.WinterMusic.ID);
			}
			return Mods.state(index);
		} catch (RuntimeException e) {
			return null;
		}
	}

	/** Each track's length in ticks from {@link #LENGTHS} (0 when unknown: its end is then noticed as it comes). */
	static int[] lengths() {
		int[] ticks = new int[TRACKS];
		// QA: -Dflint.wintermusic.qaLength=<seconds> cuts every track short, so a crossfade shows in a short run.
		double qa = 0;
		try {
			qa = Double.parseDouble(System.getProperty("flint.wintermusic.qaLength", "0"));
		} catch (NumberFormatException ignored) {
			// not a number: no QA cut
		}
		try (InputStream in = WinterMusic.class.getResourceAsStream(LENGTHS)) {
			if (in != null) {
				BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
				for (String line; (line = reader.readLine()) != null;) {
					String[] parts = line.trim().split("\\s+");
					if (parts.length < 2 || parts[0].startsWith("#")) {
						continue;
					}
					int track = Integer.parseInt(parts[0]);
					if (track >= 1 && track <= TRACKS) {
						ticks[track - 1] = (int) Math.floor(Double.parseDouble(parts[1]) * 20);
					}
				}
			}
		} catch (Exception e) {
			FlintLog.LOGGER.warn("Flint winter music: couldn't read the tracks' lengths; each track's end is noticed as it comes", e);
		}
		for (int i = 0; i < TRACKS; i++) {
			if (qa > 0) {
				ticks[i] = ticks[i] == 0 ? (int) (qa * 20) : Math.min(ticks[i], (int) (qa * 20));
			}
		}
		FlintLog.LOGGER.info("Flint winter music: {} tracks, lengths {} ticks", TRACKS, java.util.Arrays.toString(ticks));
		return ticks;
	}
}
