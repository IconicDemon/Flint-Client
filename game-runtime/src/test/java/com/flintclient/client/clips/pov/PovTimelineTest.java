package com.flintclient.client.clips.pov;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.junit.jupiter.api.Test;

class PovTimelineTest {
	private static final String[] SWORD = {"minecraft:diamond_sword", "", "", "", "", ""};
	private static final String[] AXE = {"minecraft:iron_axe", "", "", "", "", "minecraft:iron_helmet"};

	/** 40 ticks, 50 ms apart from clip start 1000: you walk +x, the opponent (from tick 10) faces you and swings. */
	private static PovRing fight() {
		PovRing ring = new PovRing(100);
		for (int t = 0; t < 40; t++) {
			ring.beginTick(1000 + t * 50L);
			int me = ring.id("p:me", "Me", "minecraft:player", 1, 2, true);
			ring.add(me, t * 0.25, 64, 0, 170 + t * 1F, 5, 170, 170, 1.62F, 0, 0, PovTimeline.ON_GROUND, t < 20 ? SWORD : AXE, t % 10 == 5 ? "meta" + t : null);
			if (t >= 10) {
				int opp = ring.id("p:opp", "Opp", "minecraft:player", 3, 4, false);
				ring.add(opp, 3, 64, 0, -10, 0, -10, -10, 1.27F, (t % 6) / 6F, t == 15 ? 9 : 0, PovTimeline.CROUCHING, SWORD, null);
			}
		}
		return ring;
	}

	@Test
	void cutKeepsTheClipRangeAndCountsFromTheClipStart() {
		PovTimeline tl = fight().cut(1000, 2950, "minecraft:overworld");
		assertNotNull(tl);
		assertEquals(40, tl.ticks());
		assertEquals(0, tl.tickMs(0));
		assertEquals(1950, tl.tickMs(39));
		assertEquals(1.95, tl.seconds(), 1e-9);
		assertEquals("Me", tl.actors.get(0).name, "the local player comes first");
		assertTrue(tl.actors.get(0).local);
		PovTimeline.Actor opp = tl.actor("p:opp");
		assertFalse(opp.presentAt(9));
		assertTrue(opp.presentAt(10));
		// A range that starts later is counted from its own start.
		PovTimeline later = fight().cut(1500, 2000, "minecraft:overworld");
		assertEquals(11, later.ticks());
		assertEquals(0, later.tickMs(0));
		assertNull(fight().cut(5000, 6000, "x"), "nothing recorded then");
	}

	@Test
	void ringForgetsTheOldestTicks() {
		PovRing ring = new PovRing(10);
		for (int t = 0; t < 25; t++) {
			ring.beginTick(t * 50L);
			ring.add(ring.id("p:me", "Me", "minecraft:player", 1, 2, true), t, 0, 0, 0, 0, 0, 0, 1.62F, 0, 0, 0, SWORD, null);
		}
		assertEquals(10, ring.held());
		PovTimeline tl = ring.cut(0, 10_000, "");
		assertEquals(10, tl.ticks());
		assertEquals(15, tl.local().x[0], 1e-9, "ticks 15..24 are kept");
	}

	@Test
	void sampleInterpolatesBetweenTicks() {
		PovTimeline tl = fight().cut(1000, 2950, "");
		PovTimeline.Actor me = tl.local();
		PovTimeline.Pose p = new PovTimeline.Pose();
		tl.sample(me, 125, p); // halfway between tick 2 (100 ms) and tick 3 (150 ms)
		assertTrue(p.present);
		assertEquals(2, p.tick);
		assertEquals(0.625, p.x, 1e-9);
		assertEquals(172.5F, p.yaw, 1e-4);
		assertEquals(64, p.y, 1e-9);
		// Before the first tick and after the last: clamped.
		tl.sample(me, -500, p);
		assertEquals(0, p.x, 1e-9);
		tl.sample(me, 99_999, p);
		assertEquals(39 * 0.25, p.x, 1e-9);
	}

	@Test
	void sampleIsAbsentBeforeAnActorArrives() {
		PovTimeline tl = fight().cut(1000, 2950, "");
		PovTimeline.Pose p = new PovTimeline.Pose();
		tl.sample(tl.actor("p:opp"), 300, p);
		assertFalse(p.present);
		tl.sample(tl.actor("p:opp"), 760, p);
		assertTrue(p.present);
		assertTrue(p.has(PovTimeline.CROUCHING));
		assertEquals(1.27F, p.eye, 1e-6);
	}

	@Test
	void anglesGoTheShortWayRound() {
		assertEquals(185F, PovTimeline.lerpDegrees(170, -160, 0.5F), 1e-4);
		assertEquals(-175F, PovTimeline.lerpDegrees(-160, 170, 0.5F), 1e-4);
		assertEquals(45F, PovTimeline.lerpDegrees(0, 90, 0.5F), 1e-4);
	}

	@Test
	void swingWrapsLikeMinecraftsAttackAnim() {
		// attack goes 5/6 at tick 17 then 0 at tick 18: halfway it is past the end of the swing, wrapped (11/12 - not 5/12).
		PovTimeline tl = fight().cut(1000, 2950, "");
		PovTimeline.Pose p = new PovTimeline.Pose();
		tl.sample(tl.actor("p:opp"), 17 * 50 + 25, p);
		assertEquals(11F / 12F, p.attack, 1e-5);
		tl.sample(tl.actor("p:opp"), 15 * 50, p);
		assertEquals(9, p.hurt);
	}

	@Test
	void equipmentChangesAreKeptOnlyWhenTheyHappen() {
		PovTimeline tl = fight().cut(1000, 2950, "");
		PovTimeline.Actor me = tl.local();
		assertEquals("minecraft:diamond_sword", me.item(0, PovTimeline.MAINHAND));
		assertEquals("minecraft:diamond_sword", me.item(19, PovTimeline.MAINHAND));
		assertEquals("minecraft:iron_axe", me.item(20, PovTimeline.MAINHAND));
		assertEquals("minecraft:iron_helmet", me.item(25, PovTimeline.HEAD));
		assertEquals("", me.item(5, PovTimeline.HEAD));
		// Six slots at the first tick, then two changes at tick 20.
		assertEquals(PovTimeline.SLOTS + 2, me.equipTicks.size());
	}

	@Test
	void metadataKeyframesStartComplete() {
		// Keyframes at ticks 5, 15, 25, 35 (clip times). A clip from tick 10 starts with tick 5's keyframe.
		PovTimeline tl = fight().cut(1500, 2950, "");
		PovTimeline.Actor me = tl.local();
		assertEquals("meta5", me.metaAt(0));
		assertEquals("meta5", me.metaAt(4));
		assertEquals("meta15", me.metaAt(5));
		assertEquals("meta35", me.metaAt(29));
		assertEquals("", tl.actor("p:opp").metaAt(20), "never had one");
	}

	@Test
	void fileRoundTrips() throws IOException {
		PovTimeline tl = fight().cut(1000, 2950, "minecraft:the_nether");
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		tl.write(bytes);
		PovTimeline back = PovTimeline.read(new ByteArrayInputStream(bytes.toByteArray()));
		assertEquals("minecraft:the_nether", back.dimension);
		assertEquals(1000, back.startEpochMs);
		assertEquals(tl.ticks(), back.ticks());
		assertEquals(tl.actors.size(), back.actors.size());
		PovTimeline.Pose a = new PovTimeline.Pose();
		PovTimeline.Pose b = new PovTimeline.Pose();
		for (PovTimeline.Actor x : tl.actors) {
			PovTimeline.Actor y = back.actor(x.key);
			assertEquals(x.name, y.name);
			assertEquals(x.local, y.local);
			assertEquals(x.uuidMost, y.uuidMost);
			for (int ms = 0; ms < 2000; ms += 17) {
				tl.sample(x, ms, a);
				back.sample(y, ms, b);
				assertEquals(a.present, b.present);
				assertEquals(a.x, b.x, 1e-12);
				assertEquals(a.yaw, b.yaw, 1e-6);
				assertEquals(a.attack, b.attack, 1e-6);
				assertEquals(a.flags, b.flags);
			}
			assertEquals(x.item(30, PovTimeline.MAINHAND), y.item(30, PovTimeline.MAINHAND));
			assertEquals(x.metaAt(30), y.metaAt(30));
		}
		// 40 ticks x 2 players: a few KB.
		assertTrue(bytes.size() < 4096, "compact: " + bytes.size());
	}

	@Test
	void refusesAnotherFile() {
		assertThrows(IOException.class, () -> PovTimeline.read(new ByteArrayInputStream(new byte[] {1, 2, 3, 4})));
	}

	@Test
	void playbackTimesSmoothFrameJitter() {
		// Ticks as a client stamps them: two in one frame (1 ms apart), then a 99 ms gap, and so on.
		int[] raw = new int[40];
		for (int t = 1; t < raw.length; t++) {
			raw[t] = raw[t - 1] + (t % 2 == 1 ? 1 : 99);
		}
		double[] play = PovTimeline.smooth(raw);
		for (int t = 5; t < 35; t++) {
			double step = play[t] - play[t - 1];
			assertTrue(step > 40 && step < 60, "tick " + t + " step " + step);
		}
		// A steady stretch is unchanged.
		int[] steady = new int[20];
		for (int t = 0; t < steady.length; t++) {
			steady[t] = t * 50;
		}
		double[] same = PovTimeline.smooth(steady);
		for (int t = 0; t < steady.length; t++) {
			assertEquals(steady[t], same[t], 1e-9);
		}
	}

	@Test
	void playbackFollowsTheRealPaceWithoutJitter() {
		// A client's stamps: bursts (two ticks 1 ms apart, then a 99 ms gap), and a stretch where the game ran 5% slow.
		int[] raw = new int[400];
		for (int t = 1; t < raw.length; t++) {
			int step = t >= 150 && t < 250 ? 105 : 100;
			raw[t] = raw[t - 1] + (t % 2 == 1 ? 1 : step - 1);
		}
		double[] play = PovTimeline.smooth(raw);
		for (int t = 12; t < raw.length - 12; t++) {
			double step = play[t] - play[t - 1];
			assertTrue(step > 44 && step < 58, "tick " + t + " step " + step);
		}
		// The slow stretch plays slower, and the clip ends when it really ended (no drift).
		assertTrue(play[220] - play[219] > play[100] - play[99] + 1);
		assertEquals(raw[raw.length - 1], play[play.length - 1], 30);
		assertEquals(raw[200], play[200], 30);
	}

	@Test
	void soundTimesMapBackThroughTheTicks() {
		// A laggy stretch: ticks 50 ms apart, then three 150 ms ticks, then 50 ms again.
		int[] raw = new int[20];
		for (int t = 1; t < raw.length; t++) {
			raw[t] = raw[t - 1] + (t >= 8 && t < 11 ? 150 : 50);
		}
		PovTimeline tl = new PovTimeline("x", 1_000_000L, raw);
		for (int t = 0; t < raw.length; t++) {
			assertEquals(tl.tickMs(t), tl.playMsAt(1_000_000L + raw[t]), 1e-6, "tick " + t);
		}
		// Half way through a long tick is half way through its playback tick; and back again.
		assertEquals((tl.tickMs(9) + tl.tickMs(10)) / 2, tl.playMsAt(1_000_000L + raw[9] + 75), 1e-6);
		for (long wall = 1_000_000L; wall < 1_000_000L + raw[raw.length - 1]; wall += 7) {
			assertEquals(wall, tl.wallMs(tl.playMsAt(wall)), 1.0, "wall " + wall);
		}
	}

	@Test
	void otherPlayersCameraRunsThroughTheServerTargets() throws IOException {
		int[] raw = new int[20];
		for (int t = 0; t < raw.length; t++) {
			raw[t] = t * 50;
		}
		PovTimeline tl = new PovTimeline("x", 0L, raw);
		PovTimeline.Actor a = new PovTimeline.Actor("p:o", "O", "minecraft:player", 1, 2, false, raw.length);
		for (int t = 0; t < raw.length; t++) {
			a.set(t, 0, 64, 0, 0, 0, 0, 0, 1.62F, 0, 0, 0);
		}
		// Targets every 2 ticks, turning 10 degrees each across the wrap, then a teleport.
		for (int k = 0; k <= 8; k++) {
			a.cameraKey(k * 2, k, 64, 0, 170 + k * 10, k);
		}
		a.cameraKey(18, 500, 64, 0, 250, 8);
		tl.actors.add(a);
		PovTimeline.Pose p = new PovTimeline.Pose();
		assertTrue(tl.camera(a, 100, p));
		assertEquals(1.0, p.x, 1e-9); // on a key: its value, when it arrived (no lag)
		assertEquals(180.0, p.yaw, 1e-3);
		tl.camera(a, 150, p);
		assertEquals(1.5, p.x, 0.05); // between keys: on the way to the next one
		assertEquals(185.0, ((p.yaw % 360) + 360) % 360, 0.5);
		tl.camera(a, 850, p);
		assertEquals(8.0, p.x, 1e-9); // a teleport is a cut, not a curve
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		tl.write(bytes);
		PovTimeline back = PovTimeline.read(new ByteArrayInputStream(bytes.toByteArray()));
		assertEquals(10, back.actors.get(0).cameraKeys());
		assertTrue(back.camera(back.actors.get(0), 150, p));
		assertEquals(1.5, p.x, 0.05);
	}

	@Test
	void ownHudStateRidesInTheExtraSlots() {
		PovRing ring = new PovRing(40);
		int me = ring.id("p:me", "Me", "minecraft:player", 1, 2, true);
		String[] slots = new String[PovTimeline.SLOTS];
		for (int t = 0; t < 20; t++) {
			ring.beginTick(1000 + t * 50L);
			slots[PovTimeline.MAINHAND] = "minecraft:diamond_sword";
			slots[PovTimeline.HOTBAR] = "minecraft:diamond_sword";
			slots[PovTimeline.HOTBAR + 2] = t < 10 ? "" : "minecraft:golden_apple";
			slots[PovTimeline.HUD] = PovTimeline.hud(t < 10 ? 20 : 14, 5F, 7, 0.25F, t < 10 ? 0 : 2);
			ring.add(me, 0, 64, 0, 0, 0, 0, 0, 1.62F, 0, 0, 0, slots.clone(), null);
		}
		PovTimeline tl = ring.cut(1000, 1950, "");
		PovTimeline.Actor a = tl.local();
		float[] early = PovTimeline.hud(a.item(3, PovTimeline.HUD));
		float[] late = PovTimeline.hud(a.item(15, PovTimeline.HUD));
		assertEquals(20, early[0], 0);
		assertEquals(0, early[4], 0);
		assertEquals(14, late[0], 0);
		assertEquals(7, late[2], 0);
		assertEquals(0.25F, late[3], 0);
		assertEquals(2, late[4], 0);
		assertEquals("", a.item(3, PovTimeline.HOTBAR + 2));
		assertEquals("minecraft:golden_apple", a.item(15, PovTimeline.HOTBAR + 2));
		assertNull(PovTimeline.hud(""));
	}
}
