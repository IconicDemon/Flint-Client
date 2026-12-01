package com.flintclient.client.clips.pov;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PovWorldTest {
	private static final long A = PovWorld.chunkKey(0, 0);
	private static final long B = PovWorld.chunkKey(-1, 5);

	@Test
	void chunkKeysRoundTrip() {
		assertEquals(-1, PovWorld.chunkX(B));
		assertEquals(5, PovWorld.chunkZ(B));
		assertEquals(-123456, PovWorld.chunkZ(PovWorld.chunkKey(7, -123456)));
	}

	/** Clip 1000..2000, saved chunks copied at 2500. Block 1 in A: 0 -> 5 at 500 (before), 5 -> 6 at 1200, 6 -> 7 at 2200 (after). */
	private static PovWorld world() {
		PovBlockLog log = new PovBlockLog(16, 8);
		log.change(1, A, 0, 5, 500);
		log.change(1, A, 5, 6, 1200);
		log.change(2, B, 0, 9, 1500);
		log.change(3, PovWorld.chunkKey(9, 9), 0, 4, 1600); // a chunk that isn't saved
		log.change(1, A, 6, 7, 2200);
		log.change(1, A, 7, 8, 2700); // after the copy: not in the snapshot, so not undone
		PovWorld w = new PovWorld("26.3", "minecraft:overworld", 1000, 2000, 6000, 6020, 0.5F, 0F, log.complete(1000));
		w.chunks.add(new PovWorld.Chunk(0, 0, 2500, new byte[] {1, 2, 3}));
		w.chunks.add(new PovWorld.Chunk(-1, 5, 2500, new byte[] {4}));
		w.changes.addAll(log.since(1000, Set.of(A, B)));
		w.events.add(new PovWorld.Event(900, 1, new byte[] {7, 8}));
		return w;
	}

	@Test
	void rollbackUndoesNewestFirstUpToEachChunksCopy() {
		List<long[]> undo = world().rollback();
		// Newest first: 6->7 (2200) back to 6, 0->9 (1500) back to 0, 5->6 (1200) back to 5. The 2700 change isn't in the copy.
		assertEquals(3, undo.size());
		assertArrayEquals(new long[] {1, 6}, undo.get(0));
		assertArrayEquals(new long[] {2, 0}, undo.get(1));
		assertArrayEquals(new long[] {1, 5}, undo.get(2));
	}

	@Test
	void duringKeepsOnlyTheClipsChanges() {
		List<PovWorld.Change> during = world().during();
		assertEquals(2, during.size());
		assertEquals(1200, during.get(0).epochMs);
		assertEquals(6, during.get(0).after);
		assertEquals(1500, during.get(1).epochMs);
	}

	@Test
	void logKnowsWhenItLostTheStart() {
		PovBlockLog log = new PovBlockLog(4, 4);
		for (int i = 1; i <= 6; i++) {
			log.change(i, A, 0, 1, i * 100L);
		}
		assertFalse(log.complete(150), "changes at 100 and 200 were pushed out");
		assertTrue(log.complete(250));
		log.change(9, A, 3, 3, 900);
		assertEquals(4, log.since(0, Set.of(A)).size(), "a change to the same state isn't logged");
	}

	@Test
	void chunksThatLoadedDuringTheClipAreKnown() {
		PovBlockLog log = new PovBlockLog(4, 4);
		log.chunkLoaded(A, 500);
		log.chunkLoaded(B, 1500);
		assertFalse(log.loadedAfter(A, 1000));
		assertTrue(log.loadedAfter(B, 1000));
		assertFalse(log.loadedAfter(B, 1600));
	}

	@Test
	void exportStepsOneVideoFramePerRenderedFrame() {
		assertEquals(600, PovExport.frames(10.0, 60));
		assertEquals(601, PovExport.frames(10.01, 60), "the last partial frame is kept");
		assertEquals(1, PovExport.frames(0, 60));
		assertEquals(0.5, PovExport.timeOf(30, 60), 1e-12);
		assertEquals(10.0, PovExport.timeOf(600, 60), 1e-12);
	}

	@Test
	void fileRoundTrips() throws IOException {
		PovWorld w = world();
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		w.write(bytes);
		PovWorld back = PovWorld.read(new ByteArrayInputStream(bytes.toByteArray()));
		assertEquals("26.3", back.gameVersion);
		assertEquals(w.dayTimeEnd, back.dayTimeEnd);
		assertEquals(0.5F, back.rain);
		assertTrue(back.exact);
		assertEquals(2, back.chunks.size());
		assertArrayEquals(new byte[] {1, 2, 3}, back.chunks.get(0).data);
		assertEquals(-1, back.chunks.get(1).x);
		assertEquals(w.changes.size(), back.changes.size());
		assertEquals(w.rollback().size(), back.rollback().size());
		assertEquals(1, back.events.size());
		assertEquals(900, back.events.get(0).epochMs);
		assertArrayEquals(new byte[] {7, 8}, back.events.get(0).data);
		assertThrows(IOException.class, () -> PovWorld.read(new ByteArrayInputStream(new byte[] {9, 9, 9})));
	}
}
