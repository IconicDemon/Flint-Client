package com.flintclient.legacy.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.EnumSet;
import java.util.Set;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

/** The camera section's open faces are reused only for the same world and camera block, and forgotten when its blocks change. */
class OpenFaces189Test {
	@Test
	void reusedForTheSameBlockOnlyAndForgottenOnChange() {
		Object world = new Object();
		OpenFaces189.forget();
		Set<Direction> found = EnumSet.of(Direction.UP, Direction.NORTH);
		OpenFaces189.remember(world, -5, 70, 33, found);
		Set<Direction> copy = OpenFaces189.cached(world, -5, 70, 33);
		assertEquals(found, copy);
		assertNotSame(found, copy);
		copy.remove(Direction.UP);
		assertEquals(found, OpenFaces189.cached(world, -5, 70, 33), "the walk's edits don't reach the kept answer");
		assertNull(OpenFaces189.cached(world, -5, 71, 33), "another camera block");
		assertNull(OpenFaces189.cached(new Object(), -5, 70, 33), "another world");
		OpenFaces189.changed(100, 0, 100, 110, 255, 110);
		assertEquals(found, OpenFaces189.cached(world, -5, 70, 33), "a change elsewhere keeps it");
		OpenFaces189.changed(-18, 60, 30, -17, 90, 50);
		assertEquals(found, OpenFaces189.cached(world, -5, 70, 33), "a change just outside the section (x -16..-1, y 64..79, z 32..47) keeps it");
		OpenFaces189.changed(-16, 79, 47, -16, 79, 47);
		assertNull(OpenFaces189.cached(world, -5, 70, 33), "a change inside the section forgets it");
		OpenFaces189.remember(world, -5, 70, 33, EnumSet.noneOf(Direction.class));
		assertEquals(EnumSet.noneOf(Direction.class), OpenFaces189.cached(world, -5, 70, 33));
	}
}
