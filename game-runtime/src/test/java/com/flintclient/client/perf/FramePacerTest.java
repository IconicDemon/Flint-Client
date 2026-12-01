package com.flintclient.client.perf;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.Test;

class FramePacerTest {
	/**
	 * How late a 1 ms wait wakes on this machine right now (mean of 40, in ms). On a normal PC it is well under 1 ms;
	 * when the CPU is saturated (e.g. an antivirus scan holding every core) it is several ms, and then no frame pacer
	 * can hold 120 FPS, so a timing result says nothing about the code.
	 */
	private static double waitLatenessMs() {
		long late = 0;
		for (int i = 0; i < 40; i++) {
			long t = System.nanoTime();
			LockSupport.parkNanos(1_000_000L);
			late += Math.max(0, System.nanoTime() - t - 1_000_000L);
		}
		return late / 40.0 / 1e6;
	}

	/** 60 frames at a 120 FPS cap take half a second: the deadlines don't drift by the waits' lateness (lenient: a busy PC). */
	@Test
	void theCapIsReachedNotUndershot() {
		double lateness = waitLatenessMs();
		assumeTrue(lateness < 3.0, "Skipped: this PC's waits run " + String.format("%.1f", lateness)
			+ " ms late on average (CPU saturated), so frame timing can't be judged here");
		FramePacer.limit(120);
		long start = System.nanoTime();
		for (int i = 0; i < 60; i++) {
			FramePacer.limit(120);
		}
		double seconds = (System.nanoTime() - start) / 1e9;
		assertTrue(seconds >= 0.47 && seconds < 0.75, "60 frames at 120 FPS took " + seconds + " s (waits " + lateness + " ms late)");
	}
}
