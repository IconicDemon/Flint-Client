package com.flintclient.client.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/** Even frame pacing hands over the input that came in during its wait right after the wait (as Minecraft's own wait does). */
class FramePacerEventsTest {
	@Test
	void eventsArePolledOnceRightAfterAWait() {
		AtomicInteger polls = new AtomicInteger();
		AtomicLong polledAt = new AtomicLong();
		// Start the frame now (no cap resets the deadline): another test's frame 10-20 ms ago would count as "a little
		// late" and keep its cadence, leaving little or nothing of this frame to wait for on a slow machine.
		FramePacer.limit(0);
		long start = System.nanoTime();
		FramePacer.limit(100, () -> {
			polls.incrementAndGet();
			polledAt.set(System.nanoTime());
		});
		long end = System.nanoTime();
		assertEquals(1, polls.get(), "one event poll after the wait");
		// After the wait (most of the 10 ms frame), not before it.
		assertTrue(polledAt.get() - start > 5_000_000L, "polled " + (polledAt.get() - start) / 1e6 + " ms into the wait");
		assertTrue(end - polledAt.get() < 5_000_000L, "polled at the end of the wait");
	}

	@Test
	void noWaitNoExtraPoll() {
		AtomicInteger polls = new AtomicInteger();
		// Unlimited: Minecraft's flipFrame already polled; nothing waited, nothing to hand over.
		FramePacer.limit(0, polls::incrementAndGet);
		assertEquals(0, polls.get());
		// A late frame (longer than the cap's frame time): no wait, no poll.
		FramePacer.limit(1000);
		long t = System.nanoTime();
		while (System.nanoTime() - t < 5_000_000L) {
			Thread.onSpinWait();
		}
		FramePacer.limit(1000, polls::incrementAndGet);
		assertEquals(0, polls.get());
	}
}
