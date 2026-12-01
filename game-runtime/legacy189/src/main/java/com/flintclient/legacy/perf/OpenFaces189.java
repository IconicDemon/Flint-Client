package com.flintclient.legacy.perf;

import java.util.EnumSet;
import java.util.Set;
import net.minecraft.util.math.Direction;

/**
 * Minecraft 1.8.9's visibility walk starts each run (every frame while the camera turns) by flooding the camera's own chunk
 * section, 4096 blocks read, to learn which faces it can see out of: 7 % of the render thread turning in a PvP scene (JFR,
 * R20-PERF189). The answer only depends on the camera's block and that section's blocks, so it is kept until the camera moves
 * to another block, the world changes, or any block in that section changes (the world renderer's own dirty range), and the
 * walk gets a copy (it edits the set it is given). Render thread only.
 */
public final class OpenFaces189 {
	private static Object world;
	private static long pos = Long.MIN_VALUE;
	private static Set<Direction> faces;
	private static int minX;
	private static int minY;
	private static int minZ;

	private OpenFaces189() {
	}

	/** A copy of the faces known for the camera at block (x, y, z) in {@code forWorld}, or null. */
	public static Set<Direction> cached(Object forWorld, int x, int y, int z) {
		Set<Direction> known = faces;
		if (known == null || forWorld != world || pos != key(x, y, z)) {
			return null;
		}
		return known.isEmpty() ? EnumSet.noneOf(Direction.class) : EnumSet.copyOf(known);
	}

	/** What the flood found for the camera at (x, y, z). */
	public static void remember(Object forWorld, int x, int y, int z, Set<Direction> found) {
		world = forWorld;
		pos = key(x, y, z);
		faces = found.isEmpty() ? EnumSet.noneOf(Direction.class) : EnumSet.copyOf(found);
		minX = x >> 4 << 4;
		minY = y >> 4 << 4;
		minZ = z >> 4 << 4;
	}

	/** Blocks in this range changed (or are to be redrawn): forgets the answer when they touch the camera's section. */
	public static void changed(int x1, int y1, int z1, int x2, int y2, int z2) {
		if (faces != null && x2 >= minX && x1 <= minX + 15 && y2 >= minY && y1 <= minY + 15 && z2 >= minZ && z1 <= minZ + 15) {
			faces = null;
		}
	}

	/** Forget everything (a new world, the renderers reloaded). */
	public static void forget() {
		faces = null;
		world = null;
	}

	private static long key(int x, int y, int z) {
		return ((long) x & 0x3FFFFFFL) << 38 | ((long) z & 0x3FFFFFFL) << 12 | y & 0xFFFL;
	}
}
