package com.flintclient.client.season.music;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class WinterMusicPlayerTest {
	/** The engine, recorded: which track each slot plays, its volume, and whether it still plays. */
	static final class FakeOut implements WinterMusicPlayer.Out {
		final int[] track = new int[2];
		final float[] volume = new float[2];
		final boolean[] playing = new boolean[2];
		final List<String> events = new ArrayList<>();
		int vanillaStops;
		boolean refuse;

		@Override
		public boolean start(int slot, int t, float v) {
			if (refuse) {
				events.add("refused " + t);
				return false;
			}
			assertFalse(playing[slot], "a voice is never started over one still playing");
			track[slot] = t;
			volume[slot] = v;
			playing[slot] = true;
			events.add("start " + t + "@" + slot);
			return true;
		}

		@Override
		public void volume(int slot, float v) {
			volume[slot] = v;
		}

		@Override
		public boolean playing(int slot) {
			return playing[slot];
		}

		@Override
		public void stop(int slot) {
			playing[slot] = false;
			volume[slot] = 0;
			events.add("stop " + track[slot] + "@" + slot);
		}

		@Override
		public void stopVanilla() {
			vanillaStops++;
		}

		int playingCount() {
			return (playing[0] ? 1 : 0) + (playing[1] ? 1 : 0);
		}

		float total() {
			return (playing[0] ? volume[0] : 0) + (playing[1] ? volume[1] : 0);
		}

		/** The loudness of the two together (equal power: the square root of the sum of squares). */
		float power() {
			float a = playing[0] ? volume[0] : 0;
			float b = playing[1] ? volume[1] : 0;
			return (float) Math.sqrt(a * a + b * b);
		}
	}

	private static final int LENGTH = 600;

	private static WinterMusicPlayer player(FakeOut out) {
		return new WinterMusicPlayer(out, new WinterPlaylist(5, 42), new int[] {LENGTH, LENGTH, LENGTH, LENGTH, LENGTH});
	}

	@Test
	void aShuffledRoundPlaysEveryTrackOnceAndNeverRepeatsAtTheSeam() {
		WinterPlaylist playlist = new WinterPlaylist(5, 7);
		int previous = 0;
		for (int round = 0; round < 200; round++) {
			Set<Integer> seen = new HashSet<>();
			for (int i = 0; i < 5; i++) {
				int t = playlist.next(0);
				assertTrue(t >= 1 && t <= 5);
				assertNotEquals(previous, t, "never the same track twice in a row");
				seen.add(t);
				previous = t;
			}
			assertEquals(5, seen.size(), "every track once per round");
		}
	}

	@Test
	void aFavouriteIsPlayedAgainAndAgain() {
		WinterPlaylist playlist = new WinterPlaylist(5, 7);
		for (int i = 0; i < 10; i++) {
			assertEquals(3, playlist.next(3));
		}
	}

	@Test
	void theFirstTrackFadesInAndStopsVanillaOnce() {
		FakeOut out = new FakeOut();
		WinterMusicPlayer player = player(out);
		player.tick(true, 0.33f, 0);
		assertEquals(1, out.playingCount());
		assertEquals(1, out.vanillaStops);
		float before = 0;
		for (int i = 0; i < WinterMusicPlayer.FIRST_FADE_IN_TICKS; i++) {
			player.tick(true, 0.33f, 0);
			assertTrue(out.volume[0] >= before, "the fade in only rises");
			before = out.volume[0];
		}
		assertEquals(0.33f, out.volume[0], 1e-6f, "the player's volume once faded in");
		assertEquals(1, out.vanillaStops, "Minecraft's music is stopped once, not every tick");
	}

	@Test
	void tracksCrossOverWithNoGapAndEqualPower() {
		FakeOut out = new FakeOut();
		WinterMusicPlayer player = player(out);
		int crossfades = 0;
		Set<Integer> played = new HashSet<>();
		int lastLead = 0;
		for (int tick = 0; tick < LENGTH * 6; tick++) {
			player.tick(true, 1f, 0);
			assertTrue(out.playingCount() >= 1, "never silent: tick " + tick);
			if (tick > WinterMusicPlayer.FIRST_FADE_IN_TICKS) {
				assertEquals(1f, out.power(), 0.02f, "the loudness holds through the crossover: tick " + tick);
			}
			if (out.playingCount() == 2) {
				assertTrue(out.total() >= 0.99f, "the blend never dips: tick " + tick);
			}
			int lead = player.leadTrack();
			if (lead != lastLead) {
				if (lastLead != 0) {
					crossfades++;
				}
				played.add(lead);
				lastLead = lead;
			}
		}
		assertTrue(crossfades >= 5, "a crossover at each track's end, " + crossfades);
		assertEquals(5, played.size(), "all five tracks come round");
	}

	@Test
	void theCrossoverStartsFiveSecondsBeforeTheEnd() {
		FakeOut out = new FakeOut();
		WinterMusicPlayer player = player(out);
		int firstTwo = -1;
		for (int tick = 0; tick < LENGTH; tick++) {
			player.tick(true, 1f, 0);
			if (out.playingCount() == 2 && firstTwo < 0) {
				firstTwo = tick;
			}
		}
		assertEquals(LENGTH - WinterMusicPlayer.CROSSFADE_TICKS, firstTwo, 1);
		assertEquals(WinterMusicPlayer.CROSSFADE_TICKS, 100, "5 s at 20 ticks a second");
	}

	@Test
	void joiningAWorldFadesOutInOneAndAHalfSecondsThenCostsNothing() {
		FakeOut out = new FakeOut();
		WinterMusicPlayer player = player(out);
		for (int i = 0; i < 200; i++) {
			player.tick(true, 0.5f, 0);
		}
		float before = out.volume[0];
		int ticks = 0;
		while (!player.idle()) {
			player.tick(false, 0.5f, 0);
			assertTrue(out.total() <= before + 1e-6f, "it only falls");
			before = out.total();
			ticks++;
			assertTrue(ticks <= WinterMusicPlayer.LEAVE_FADE_TICKS, "stopped within 1.5 s");
		}
		assertEquals(WinterMusicPlayer.LEAVE_FADE_TICKS, ticks, 1);
		assertEquals(0, out.playingCount());
		int events = out.events.size();
		for (int i = 0; i < 1000; i++) {
			player.tick(false, 0.5f, 0);
		}
		assertEquals(events, out.events.size(), "nothing at all in a world");
	}

	@Test
	void leavingInTheMiddleOfACrossoverStopsBoth() {
		FakeOut out = new FakeOut();
		WinterMusicPlayer player = player(out);
		for (int i = 0; i < LENGTH - 50; i++) {
			player.tick(true, 1f, 0);
		}
		assertEquals(2, out.playingCount());
		for (int i = 0; i <= WinterMusicPlayer.LEAVE_FADE_TICKS; i++) {
			player.tick(false, 1f, 0);
		}
		assertEquals(0, out.playingCount());
		assertTrue(player.idle());
	}

	@Test
	void backInTheMenusItStartsAgainAndStopsVanillaAgain() {
		FakeOut out = new FakeOut();
		WinterMusicPlayer player = player(out);
		player.tick(true, 1f, 0);
		for (int i = 0; i < 10; i++) {
			player.tick(false, 1f, 0);
		}
		// Back before the fade-out finished: the old voice fades on, a new one takes the free slot.
		player.tick(true, 1f, 0);
		assertEquals(2, out.vanillaStops);
		assertEquals(2, out.playingCount());
		for (int i = 0; i < 100; i++) {
			player.tick(true, 1f, 0);
		}
		assertEquals(1, out.playingCount());
	}

	@Test
	void pickingAFavouriteCrossesOverToIt() {
		FakeOut out = new FakeOut();
		WinterMusicPlayer player = player(out);
		player.tick(true, 1f, 0);
		int first = player.leadTrack();
		int favourite = first == 4 ? 2 : 4;
		player.tick(true, 1f, favourite);
		assertEquals(favourite, player.leadTrack());
		assertEquals(2, out.playingCount(), "the old one fades out under it");
		for (int i = 0; i < LENGTH * 3; i++) {
			player.tick(true, 1f, favourite);
			assertTrue(out.playingCount() >= 1);
		}
		assertEquals(favourite, player.leadTrack(), "the favourite plays on, crossing into itself");
	}

	@Test
	void aTrackThatEndsEarlyHandsOverAtOnce() {
		FakeOut out = new FakeOut();
		WinterMusicPlayer player = new WinterMusicPlayer(out, new WinterPlaylist(5, 3), new int[5]);
		for (int i = 0; i < 100; i++) {
			player.tick(true, 1f, 0);
		}
		int first = player.leadTrack();
		out.playing[0] = false;
		player.tick(true, 1f, 0);
		assertNotEquals(first, player.leadTrack());
		assertEquals(1, out.playingCount());
	}

	@Test
	void volumeZeroOrUnwantedPlaysNothing() {
		FakeOut out = new FakeOut();
		WinterMusicPlayer player = player(out);
		player.tick(true, 0f, 0);
		player.tick(false, 1f, 0);
		assertTrue(out.events.isEmpty());
		assertEquals(0, out.vanillaStops, "Minecraft's music is left alone");
	}

	@Test
	void aTrackThatCannotStartIsRetriedLaterNotEveryTick() {
		FakeOut out = new FakeOut();
		out.refuse = true;
		WinterMusicPlayer player = player(out);
		for (int i = 0; i < WinterMusicPlayer.RETRY_TICKS; i++) {
			player.tick(true, 1f, 0);
		}
		assertEquals(1, out.events.size(), "tried once, then waits: " + out.events);
	}

	@Test
	void theCurvesAreEqualPower() {
		for (int i = 0; i <= 20; i++) {
			float t = i / 20f;
			float in = WinterMusicPlayer.curve(0, 1, t);
			float outGain = WinterMusicPlayer.curve(1, 0, t);
			assertEquals(1f, in * in + outGain * outGain, 1e-4f);
		}
	}

	@Test
	void seasonalEffectsOffMeansNoMusic() {
		assertTrue(WinterMusic.wants(true, true, true, true));
		assertFalse(WinterMusic.wants(true, true, true, false), "the app's Seasonal effects off: the old Flint, no music");
		assertFalse(WinterMusic.wants(true, false, true, true), "Winter Music switched off");
		assertFalse(WinterMusic.wants(true, true, false, true), "off the event");
		assertFalse(WinterMusic.wants(false, true, true, true), "Minecraft's music at 0");
		FakeOut out = new FakeOut();
		WinterMusicPlayer player = player(out);
		for (int i = 0; i < 400; i++) {
			player.tick(WinterMusic.wants(true, true, true, false), 0.33f, 0);
		}
		assertTrue(out.events.isEmpty(), "nothing starts: " + out.events);
		assertEquals(0, out.vanillaStops, "Minecraft's own menu music is left alone");
	}

	@Test
	void seasonalEffectsTurnedOffMidTrackFadeOut() {
		FakeOut out = new FakeOut();
		WinterMusicPlayer player = player(out);
		for (int i = 0; i < 200; i++) {
			player.tick(WinterMusic.wants(true, true, true, true), 0.33f, 0);
		}
		assertEquals(1, out.playingCount());
		float before = out.total();
		int ticks = 0;
		while (!player.idle()) {
			player.tick(WinterMusic.wants(true, true, true, false), 0.33f, 0);
			assertTrue(out.total() <= before + 1e-6f, "it only falls");
			before = out.total();
			ticks++;
			assertTrue(ticks <= WinterMusicPlayer.LEAVE_FADE_TICKS, "faded out and stopped within 1.5 s");
		}
		assertEquals(0, out.playingCount());
		assertTrue(out.events.get(out.events.size() - 1).startsWith("stop "));
	}
}
