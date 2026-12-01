package com.flintclient.legacy.perf;

import java.util.List;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.EmptyChunk;
import net.minecraft.world.chunk.WorldChunk;

/**
 * Faster entity pass for Minecraft 1.8.9's world renderer. Vanilla walks every visible chunk section each frame (thousands at
 * view distance 12) and, for each, looks its chunk up and asks that section's entity list whether it is empty: scattered
 * memory reads that took about a fifth of the render thread in a PvP scene (JFR, R20-PERF189). Here the sections that hold
 * entities are listed once per frame from the world's own entity list (where each entity records the section it is filed in),
 * and a section not on that list gets an empty chunk instead of the lookup: its list is empty either way, so exactly the same
 * entities are drawn, in the same order. Any error turns it off for the session (vanilla's lookup from then on).
 */
public final class EntitySections189 {
	private static final SectionSet WITH_ENTITIES = new SectionSet();
	private static boolean off;
	private static boolean ready;
	private static EmptyChunk empty;
	private static ClientWorld emptyFor;

	private EntitySections189() {
	}

	/** Start of the entity pass: lists the sections that hold entities this frame. */
	public static void begin(ClientWorld world) {
		ready = false;
		if (off || world == null) {
			return;
		}
		try {
			WITH_ENTITIES.clear();
			List<Entity> entities = world.getEntities();
			for (int i = 0, n = entities.size(); i < n; i++) {
				Entity e = entities.get(i);
				if (e != null && e.inChunk) {
					WITH_ENTITIES.add(e.chunkX, e.chunkY, e.chunkZ);
				}
			}
			if (emptyFor != world) {
				empty = new EmptyChunk(world, 0, 0);
				emptyFor = world;
			}
			ready = true;
		} catch (RuntimeException | LinkageError e) {
			off = true;
			com.flintclient.client.FlintLog.LOGGER.warn("Flint: the faster entity pass is off for this session", e);
		}
	}

	/** In place of {@code world.getChunk(origin)} in the entity pass: the chunk, or an empty one when that section has no entity. */
	public static WorldChunk chunk(ClientWorld world, BlockPos origin) {
		if (ready && emptyFor == world) {
			int y = origin.getY() >> 4;
			if (y >= 0 && y < 16 && !WITH_ENTITIES.contains(origin.getX() >> 4, y, origin.getZ() >> 4)) {
				return empty;
			}
		}
		return world.getChunk(origin);
	}

	/** End of the entity pass. */
	public static void end() {
		ready = false;
	}
}
