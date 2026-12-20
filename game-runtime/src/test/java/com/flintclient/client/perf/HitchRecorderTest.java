package com.flintclient.client.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HitchRecorderTest {
	@Test
	void pausesAreToldFromConcurrentCycles() {
		// Generational ZGC (Java 21+): pauses and cycles are separate collectors
		assertTrue(HitchRecorder.isPause("ZGC Minor Pauses", "end of GC pause"));
		assertTrue(HitchRecorder.isPause("ZGC Major Pauses", "end of GC pause"));
		assertFalse(HitchRecorder.isPause("ZGC Minor Cycles", "end of GC cycle"));
		assertFalse(HitchRecorder.isPause("ZGC Major Cycles", "end of GC cycle"));
		// G1: young and full collections stop the program; the concurrent cycle only in its remark and cleanup pauses
		assertTrue(HitchRecorder.isPause("G1 Young Generation", "end of minor GC"));
		assertTrue(HitchRecorder.isPause("G1 Old Generation", "end of major GC"));
		assertTrue(HitchRecorder.isPause("G1 Concurrent GC", "end of concurrent GC pause"));
		assertFalse(HitchRecorder.isPause("G1 Concurrent GC", "end of concurrent GC"));
		assertFalse(HitchRecorder.isPause("Shenandoah Cycles", "end of GC cycle"));
		assertTrue(HitchRecorder.isPause("Shenandoah Pauses", "end of GC pause"));
	}

	@Test
	void onlyHeapPoolsCount() {
		assertTrue(HitchRecorder.isHeapPool("G1 Eden Space"));
		assertTrue(HitchRecorder.isHeapPool("G1 Old Gen"));
		assertTrue(HitchRecorder.isHeapPool("ZGC Young Generation"));
		assertTrue(HitchRecorder.isHeapPool("ZGC Old Generation"));
		assertFalse(HitchRecorder.isHeapPool("Metaspace"));
		assertFalse(HitchRecorder.isHeapPool("Compressed Class Space"));
		assertFalse(HitchRecorder.isHeapPool("CodeHeap 'non-nmethods'"));
	}

	@Test
	void theFirstOwnFrameNamesWhoseCodeItWas() {
		StackTraceElement[] stack = {
			new StackTraceElement("org.lwjgl.opengl.GL11C", "nglReadPixels", null, -2),
			new StackTraceElement("java.lang.Thread", "run", null, 1),
			new StackTraceElement("net.minecraft.client.renderer.GameRenderer", "render", "GameRenderer.java", 900),
		};
		assertEquals("renderer.GameRenderer.render", HitchRecorder.topOwnFrame(stack));
		assertEquals("?", HitchRecorder.topOwnFrame(new StackTraceElement[0]));
		assertEquals("Plain", HitchRecorder.shortClass("Plain"));
	}

	@Test
	void theVerdictNamesWhatHeldTheFrame() {
		StackTraceElement[] none = new StackTraceElement[0];
		// collections stopped the game for most of it
		assertEquals("garbage collection pause", HitchRecorder.verdict(300, 200, 0, false, false, -1, 250, false, null, null, null, none));
		// an allocation stall named by the collector
		assertTrue(HitchRecorder.verdict(300, 0, 280, true, true, 10, 0, true, null, null, Thread.State.RUNNABLE, none).contains("allocation stall"));
		// the whole game held, short collections inside it (a safepoint that was slow to reach, or the computer busy): not "GC"
		String held = HitchRecorder.verdict(483, 23, 0, false, false, -1, 420, false, null, null, null, none);
		assertTrue(held.startsWith("the whole game was held 420 ms (collection pauses 23 ms of it)"), held);
		// no look and the game not held: unknown, with the pauses said
		assertEquals("unknown (no look; collection pauses were 23 ms of it)", HitchRecorder.verdict(483, 23, 0, false, false, -1, 0, false, null, null, null, none));
		assertEquals("unknown (too short for a look)", HitchRecorder.verdict(300, 0, 0, false, false, -1, 0, false, null, null, null, none));
		// the render thread's own work, or a lock
		StackTraceElement[] busy = { new StackTraceElement("net.minecraft.client.Minecraft", "runTick", null, 1) };
		assertEquals("busy on the render thread in client.Minecraft.runTick", HitchRecorder.verdict(900, 0, 0, false, false, 95, 0, true, null, null, Thread.State.RUNNABLE, busy));
		assertEquals("waiting for a lock held by \"Flint settings writer\"",
			HitchRecorder.verdict(900, 0, 0, false, false, 2, 0, true, "java.lang.Object@1", "Flint settings writer", Thread.State.BLOCKED, busy));
		// ready to run Java code but given almost no CPU: the computer, not the game
		assertTrue(HitchRecorder.verdict(900, 0, 0, false, false, 3, 0, true, null, null, Thread.State.RUNNABLE, busy)
			.startsWith("the computer didn't run the render thread (it was ready in client.Minecraft.runTick but got 3% of a core)"));
	}

	@Test
	void aFrameIsStampedWithoutAllocating() {
		// warm up (the first frame starts the watcher), then a million frames allocate nothing on this thread
		HitchRecorder.frame();
		com.sun.management.ThreadMXBean bean = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
		long before = bean.getCurrentThreadAllocatedBytes();
		for (int i = 0; i < 1_000_000; i++) {
			HitchRecorder.frame();
		}
		long allocated = bean.getCurrentThreadAllocatedBytes() - before;
		// a few KB of class loading and compilation at most: a per-frame allocation would be 16 MB or more
		assertTrue(allocated < 65_536, "allocated " + allocated + " bytes");
	}
}
