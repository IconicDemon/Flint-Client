package com.flintclient.client.backdrop.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The world grew south (behind and beside the title camera) so a full turn of the title view shows one finished place. What
 * every still shows must not move: the blocks in front of the cameras and the forest's trees are exactly as before, and no
 * edge of the world shows from the title camera in any direction. Built with no game art (flat stand-ins): the blocks'
 * places are the same as with it.
 */
class EmberLakeTest {
	/**
	 * The blocks in front of the cameras ({@link #forward}) and the old forest's trunks there, pinned at the look-9 art pass
	 * (the same no-art build). Before the world grew south (ebaa12259) they were 0xC2BF088BBF1DE328 and 232; the art pass
	 * thinned the cane, deepened its tint, took the young spruce at 81, 131 and the boulder at 89, 133 away and lowered the
	 * old bank west of the camera into the bay. All of that is out of the stills' view but for a few cane stalks. Look 10: the
	 * mud at the lake's waterline is coarse dirt and dirt (it read as dark slabs afloat) and the world's east edge beyond the
	 * camp rises a few blocks (the turning view saw an empty haze line there); 0x8B37EF332AD67AE8 before. Look 11 (round 4):
	 * the northern range's summits reshaped (one high summit, a saddle, a lower rock spur; no even comb), a notch in the far
	 * crest at x 113, and the east edge lowered under the eye and planted (spruce, pine, oak, birch: no dirt face with a flat
	 * top); 0xABC8610714F2F433 and 231 before. Everything else in front is pinned unchanged by {@link #KEPT}.
	 */
	private static final long FORWARD = 0x9B1D34C7EA397F3BL;
	private static final int FORWARD_TRUNKS = 256;
	/**
	 * The blocks in front of the cameras outside what look 11 reshaped on purpose ({@link #reshaped}): exactly as at look 10
	 * (the same value on 3a90a164d). The old forest's draws read the ground as it was, so no tree moved.
	 */
	private static final long KEPT = 0xF6D8BEB2BDF7CEBFL;

	private static LiveScene scene;

	@BeforeAll
	static void build() {
		scene = EmberLake.build(new LiveTextures(path -> null));
	}

	/** Whether (x, z) is in front of the cameras: everything the stills (at any width) or their lighting can reach. */
	static boolean front(int x, int z) {
		return z <= 124 || z <= 133 && x <= 150;
	}

	/** What look 11 reshaped on purpose: the northern range, the notch in its far crest, the east edge beyond the camp. */
	static boolean reshaped(int x, int z) {
		return x < 95 && z < 52 || x == 113 && z <= 12 || x >= 155 && z >= 74;
	}

	/** A checksum of the blocks in front of the cameras outside {@link #reshaped}. */
	static long kept(LiveScene s) {
		long h = 1125899906842597L;
		for (int y = 0; y < s.sy; y++) {
			for (int z = 0; z < s.sz; z++) {
				for (int x = 0; x < s.sx; x++) {
					if (!front(x, z) || reshaped(x, z)) {
						continue;
					}
					LiveScene.Block b = s.get(x, y, z);
					h = 31 * h + (b == null ? 0 : b.name.hashCode());
					h = 31 * h + ((long) y << 20 | (long) z << 10 | x);
				}
			}
		}
		return h;
	}

	/** A checksum of every block (its name, by place) in front of the cameras. */
	static long forward(LiveScene s) {
		long h = 1125899906842597L;
		for (int y = 0; y < s.sy; y++) {
			for (int z = 0; z < s.sz; z++) {
				for (int x = 0; x < s.sx; x++) {
					if (!front(x, z)) {
						continue;
					}
					LiveScene.Block b = s.get(x, y, z);
					h = 31 * h + (b == null ? 0 : b.name.hashCode());
					h = 31 * h + ((long) y << 20 | (long) z << 10 | x);
				}
			}
		}
		return h;
	}

	/** Trunks (a log standing on something not a log) in front of the cameras. */
	static int trunks(LiveScene s) {
		int n = 0;
		for (int y = 1; y < s.sy; y++) {
			for (int z = 0; z < s.sz; z++) {
				for (int x = 0; x < s.sx; x++) {
					LiveScene.Block b = s.get(x, y, z);
					LiveScene.Block under = s.get(x, y - 1, z);
					if (front(x, z) && b != null && under != null && isTrunk(b) && !isTrunk(under)) {
						n++;
					}
				}
			}
		}
		return n;
	}

	private static boolean isTrunk(LiveScene.Block b) {
		return b.name.endsWith("_log") && !b.name.startsWith("stripped");
	}

	@Test
	void whatTheStillsShowIsAsBefore() {
		assertEquals(FORWARD_TRUNKS, trunks(scene));
		assertEquals(Long.toHexString(FORWARD), Long.toHexString(forward(scene)));
	}

	@Test
	void onlyWhatWasMeantChanged() {
		assertEquals(Long.toHexString(KEPT), Long.toHexString(kept(scene)));
	}

	@Test
	void noFlatCrestOnAnySkyline() {
		// All round the title camera: no bare crest runs level for more than four columns against the sky (a wall's top, a
		// cut-off peak). Look 10 had eight such runs (the northern comb at the world's height cap, the east edge).
		List<String> runs = SkylineRule.flatRuns(scene, 5);
		assertTrue(runs.isEmpty(), "flat crests: " + runs);
	}

	@Test
	void theEastEdgeIsForestNotAWall() {
		// Beyond the camp the ground stays under the eye (only crowns stand over the horizon), its top is grass or podzol, its
		// height changes every few columns, and it is wooded.
		int trunks = 0;
		List<String> bad = new ArrayList<>();
		for (int z = 78; z <= 127; z++) {
			for (int x = 157; x < scene.sx; x++) {
				int g = ground(x, z);
				if (g > EmberLake.EDGE_TOP) {
					bad.add(x + "," + z + " ground " + g);
				}
				for (int y = 1; y < scene.sy; y++) {
					LiveScene.Block b = scene.get(x, y, z);
					LiveScene.Block under = scene.get(x, y - 1, z);
					if (b != null && under != null && isTrunk(b) && !isTrunk(under)) {
						trunks++;
					}
				}
			}
		}
		int run = 1;
		for (int z = 79; z <= 127; z++) {
			run = ground(scene.sx - 1, z) == ground(scene.sx - 1, z - 1) ? run + 1 : 1;
			if (run > 5) {
				bad.add("level edge at z " + z);
			}
		}
		assertTrue(bad.isEmpty(), "east edge: " + bad);
		assertTrue(trunks >= 40, "trees on the east edge: " + trunks);
	}

	/** The highest bare block (not a tree, not water) in the column. */
	private static int ground(int x, int z) {
		for (int y = scene.sy - 1; y > 0; y--) {
			LiveScene.Block b = scene.get(x, y, z);
			if (b != null && b.shape == LiveScene.CUBE && !b.name.endsWith("_log") && b.name.indexOf("water") < 0) {
				return y;
			}
		}
		return 0;
	}

	@Test
	void noEdgeOfTheWorldShowsFromTheTitleCamera() {
		LiveRenderer.Camera c = LiveShots.of(LiveShots.Spot.TITLE);
		List<String> open = new ArrayList<>();
		// Every column on the world's south, east and west edges behind and beside the camera: the line from the eye over its
		// top must pass under something nearer (the edge sits behind a crest or trees).
		List<int[]> edge = new ArrayList<>();
		for (int x = 0; x < scene.sx; x++) {
			edge.add(new int[] {x, scene.sz - 1});
		}
		for (int z = 137; z < scene.sz; z++) {
			edge.add(new int[] {0, z});
			edge.add(new int[] {scene.sx - 1, z});
		}
		for (int[] e : edge) {
			int top = scene.top(e[0], e[1]) + 1;
			double ex = e[0] + 0.5;
			double ez = e[1] + 0.5;
			double dist = Math.hypot(ex - c.x, ez - c.z);
			boolean hidden = false;
			for (double k = 0.02; k < 0.97 && !hidden; k += 0.004) {
				int x = (int) Math.floor(c.x + (ex - c.x) * k);
				int z = (int) Math.floor(c.z + (ez - c.z) * k);
				double lineY = c.y + (top - c.y) * k;
				hidden = scene.top(x, z) + 1 > lineY + 0.5;
			}
			// Or the edge is itself a crest well over the eye: the view passes over it into the sky, never past the world.
			if (!hidden && top < c.y + 2) {
				open.add(e[0] + "," + e[1] + " (" + Math.round(dist) + " blocks)");
			}
		}
		assertTrue(open.isEmpty(), "edge columns seen from the title camera: " + open);
	}

	@Test
	void theSouthIsBuiltAllRound() {
		// Behind the camera there is land and forest (the south grew), not the open channel to the edge it was.
		int trees = 0;
		for (int z = 150; z < scene.sz; z++) {
			for (int x = 0; x < scene.sx; x++) {
				int top = scene.top(x, z);
				LiveScene.Block b = top < 0 ? null : scene.get(x, top, z);
				if (b != null && b.shape == LiveScene.LEAVES) {
					trees++;
				}
			}
		}
		assertTrue(trees > 1500, "leafy columns in the south: " + trees);
	}
}
