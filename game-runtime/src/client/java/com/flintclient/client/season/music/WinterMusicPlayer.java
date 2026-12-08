package com.flintclient.client.season.music;

import com.flintclient.client.FlintLog;

/**
 * Flint's winter title music, as a playlist of streamed tracks on two voices: one leads, and a few seconds before it ends the
 * next track starts on the other voice and the two cross over (equal power, so the loudness holds through the blend: no gap,
 * no dip). Leaving the menus (joining a world) fades whatever plays out and stops it; once stopped, a tick is one test.
 *
 * <p>Counted in client ticks (20 a second, on the title screen too). The sound itself is the engine's ({@link Out}): Minecraft's
 * sound manager streams each track from the jar in the Music category, so the player's Master and Music sliders apply on top
 * of the volume given here. Platform-free; allocation-free per tick.
 */
public final class WinterMusicPlayer {
	/** The engine's side: two voices (slots 0 and 1), each one streamed track. */
	public interface Out {
		/** Starts {@code track} (1 to 5) on {@code slot} at {@code volume}; false when it couldn't. */
		boolean start(int slot, int track, float volume);

		/** The slot's volume from now on (0 to 1, before Minecraft's own sliders). */
		void volume(int slot, float volume);

		/** Whether the slot's track still plays. */
		boolean playing(int slot);

		void stop(int slot);

		/** Stops Minecraft's own menu music (once, when Flint's takes over). */
		void stopVanilla();
	}

	/** The crossover between two tracks: 5 s. */
	public static final int CROSSFADE_TICKS = 100;
	/** The first track comes in over 3 s. */
	public static final int FIRST_FADE_IN_TICKS = 60;
	/** Joining a world fades the music out over 1.5 s. */
	public static final int LEAVE_FADE_TICKS = 30;
	/** A track that ends before its time (or never started) hands over this fast: 1 s. */
	public static final int EARLY_FADE_TICKS = 20;
	/** How long a stream may take to start before "not playing" counts as ended. */
	public static final int START_GRACE_TICKS = 40;
	/** After a track couldn't start, how long before trying again: 10 s. */
	public static final int RETRY_TICKS = 200;

	private final Out out;
	private final WinterPlaylist playlist;
	/** Each track's length in ticks (index track - 1), 0 when unknown (then its end is noticed). */
	private final int[] lengthTicks;

	private final int[] track = new int[2];
	private final int[] age = new int[2];
	private final float[] fadeFrom = new float[2];
	private final float[] fadeTo = new float[2];
	private final int[] fadeAge = new int[2];
	private final int[] fadeLength = new int[2];
	private final float[] envelope = new float[2];
	private final float[] sent = new float[2];
	/** Whether the engine has said the slot's track plays (logged once per track: proof it streams). */
	private final boolean[] confirmed = new boolean[2];
	/** The leading voice's slot, -1 when nothing plays. */
	private int lead = -1;
	private boolean vanillaStopped;
	private int retryIn;
	private int lastFavourite;
	/** The player's volume last given (a fade-out keeps it). */
	private float volume;

	public WinterMusicPlayer(Out out, WinterPlaylist playlist, int[] lengthTicks) {
		this.out = out;
		this.playlist = playlist;
		this.lengthTicks = lengthTicks.clone();
	}

	/** Whether nothing plays (and nothing fades). */
	public boolean idle() {
		return track[0] == 0 && track[1] == 0;
	}

	/** The leading track (1 to 5), 0 when none. */
	public int leadTrack() {
		return lead < 0 ? 0 : track[lead];
	}

	/** The track on {@code slot}, 0 when none. */
	public int track(int slot) {
		return track[slot];
	}

	/** The slot's volume envelope now (0 to 1, before the player's volume). */
	public float envelope(int slot) {
		return envelope[slot];
	}

	/**
	 * One client tick. {@code want}: the music should play now (the season is on, Winter Music is on, out of any world, Minecraft's
	 * music audible); {@code volume} the player's Winter Music volume (0 to 1); {@code favourite} the chosen track, 0 for all.
	 */
	public void tick(boolean want, float volume, int favourite) {
		if (!want || volume <= 0) {
			vanillaStopped = false;
			retryIn = 0;
			if (idle()) {
				return;
			}
			leave();
			return;
		}
		this.volume = volume;
		if (!vanillaStopped) {
			out.stopVanilla();
			vanillaStopped = true;
		}
		if (retryIn > 0) {
			retryIn--;
		}
		if (lead < 0) {
			if (retryIn > 0) {
				return;
			}
			// Back in the menus while the last track still fades out: it fades on its voice, the new one takes the other.
			advance();
			int slot = track[0] == 0 ? 0 : track[1] == 0 ? 1 : -1;
			if (slot < 0) {
				out.stop(0);
				track[0] = 0;
				slot = 0;
			}
			int first = playlist.next(favourite);
			lastFavourite = favourite;
			if (!begin(slot, first, FIRST_FADE_IN_TICKS, volume)) {
				return;
			}
			lead = slot;
			FlintLog.LOGGER.info("Flint winter music: start track {} (slot {}, fade in {} s)", first, slot, FIRST_FADE_IN_TICKS / 20f);
		} else {
			advance();
			int other = 1 - lead;
			boolean blending = track[other] != 0;
			if (!blending) {
				int length = lengthTicks[track[lead] - 1];
				boolean picked = favourite != lastFavourite && favourite != 0 && favourite != track[lead];
				boolean ending = length > 0 && age[lead] >= length - CROSSFADE_TICKS;
				boolean endedEarly = age[lead] > START_GRACE_TICKS && !out.playing(lead);
				if (picked || ending || endedEarly) {
					crossTo(playlist.next(favourite), endedEarly ? EARLY_FADE_TICKS : CROSSFADE_TICKS, volume,
						picked ? "picked" : endedEarly ? "ended early" : "end");
				}
			}
			lastFavourite = favourite;
		}
		confirm();
		apply(volume);
	}

	/** Logs once per track when the engine first reports it playing (until then, one engine query a tick per new voice). */
	private void confirm() {
		for (int slot = 0; slot < 2; slot++) {
			if (track[slot] != 0 && !confirmed[slot] && age[slot] <= START_GRACE_TICKS && out.playing(slot)) {
				confirmed[slot] = true;
				FlintLog.LOGGER.info("Flint winter music: track {} playing in the sound engine (slot {}, after {} ticks)", track[slot], slot, age[slot]);
			}
		}
	}

	/** The music fades out over {@link #LEAVE_FADE_TICKS} (a world was joined, or it was switched off), then stops. */
	private void leave() {
		for (int slot = 0; slot < 2; slot++) {
			if (track[slot] == 0) {
				continue;
			}
			if (fadeTo[slot] != 0 || fadeLength[slot] > LEAVE_FADE_TICKS) {
				fade(slot, 0, Math.min(LEAVE_FADE_TICKS, remaining(slot)));
			}
		}
		if (lead >= 0) {
			FlintLog.LOGGER.info("Flint winter music: fade out (left the menus) over {} s", LEAVE_FADE_TICKS / 20f);
			lead = -1;
		}
		advance();
		apply(volume);
	}

	private int remaining(int slot) {
		if (fadeTo[slot] == 0 && fadeLength[slot] > 0) {
			return Math.max(1, fadeLength[slot] - fadeAge[slot]);
		}
		return LEAVE_FADE_TICKS;
	}

	private boolean begin(int slot, int next, int fadeIn, float volume) {
		track[slot] = next;
		age[slot] = 0;
		envelope[slot] = 0;
		fadeFrom[slot] = 0;
		fadeTo[slot] = 1;
		fadeAge[slot] = 0;
		fadeLength[slot] = fadeIn;
		sent[slot] = 0;
		confirmed[slot] = false;
		boolean started;
		try {
			started = out.start(slot, next, 0);
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint winter music: couldn't start track {}", next, e);
			started = false;
		}
		if (!started) {
			track[slot] = 0;
			retryIn = RETRY_TICKS;
			return false;
		}
		return true;
	}

	private void crossTo(int next, int ticks, float volume, String why) {
		int from = lead;
		int to = 1 - lead;
		if (!begin(to, next, ticks, volume)) {
			return;
		}
		fade(from, 0, ticks);
		lead = to;
		FlintLog.LOGGER.info("Flint winter music: crossfade track {} -> {} over {} s ({})", track[from], next, ticks / 20f, why);
	}

	private void fade(int slot, float to, int ticks) {
		fadeFrom[slot] = envelope[slot];
		fadeTo[slot] = to;
		fadeAge[slot] = 0;
		fadeLength[slot] = Math.max(1, ticks);
	}

	/** Moves both voices one tick on: their age and their fade (equal-power curves), and frees a voice faded out. */
	private void advance() {
		for (int slot = 0; slot < 2; slot++) {
			if (track[slot] == 0) {
				continue;
			}
			age[slot]++;
			if (fadeAge[slot] < fadeLength[slot]) {
				fadeAge[slot]++;
				envelope[slot] = curve(fadeFrom[slot], fadeTo[slot], (float) fadeAge[slot] / fadeLength[slot]);
			} else {
				envelope[slot] = fadeTo[slot];
			}
			if (fadeTo[slot] == 0 && fadeAge[slot] >= fadeLength[slot]) {
				int was = track[slot];
				out.stop(slot);
				track[slot] = 0;
				envelope[slot] = 0;
				if (slot == lead) {
					lead = -1;
				}
				FlintLog.LOGGER.info("Flint winter music: stop track {} (slot {})", was, slot);
			}
		}
	}

	/**
	 * Equal-power fade: a voice coming in follows sin, one going out cos, so the two together keep the loudness through the
	 * crossover.
	 */
	static float curve(float from, float to, float t) {
		if (t >= 1) {
			return to;
		}
		if (to > from) {
			return from + (to - from) * (float) Math.sin(t * Math.PI / 2);
		}
		return to + (from - to) * (float) Math.cos(t * Math.PI / 2);
	}

	private void apply(float volume) {
		for (int slot = 0; slot < 2; slot++) {
			if (track[slot] == 0) {
				continue;
			}
			float v = envelope[slot] * volume;
			if (v != sent[slot]) {
				sent[slot] = v;
				out.volume(slot, v);
			}
		}
	}

	/** Stops everything at once (the game closes). */
	public void stopAll() {
		for (int slot = 0; slot < 2; slot++) {
			if (track[slot] != 0) {
				out.stop(slot);
				track[slot] = 0;
				envelope[slot] = 0;
			}
		}
		lead = -1;
	}
}
