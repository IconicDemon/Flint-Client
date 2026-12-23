package com.flintclient.client.control.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The Store's first set-up runs on a worker: the render thread's tick gets null until it is done, never waits for it. */
class StoreStartTest {
	@TempDir
	Path dir;

	@AfterEach
	void reset() {
		StoreStart.resetForTest();
	}

	private static void await(CountDownLatch done) throws InterruptedException {
		if (!done.await(10, TimeUnit.SECONDS)) {
			throw new AssertionError("the worker never finished");
		}
	}

	@Test
	void theTickGetsNullUntilTheWorkerIsDoneThenTheSameParts() throws Exception {
		CountDownLatch release = new CountDownLatch(1);
		CountDownLatch done = new CountDownLatch(1);
		AtomicInteger runs = new AtomicInteger();
		AtomicReference<Thread> ranOn = new AtomicReference<>();
		StoreStart.Parts made = new StoreStart.Parts(new StoreHandoff(dir), new AssetCache(dir.resolve("cache")));
		java.util.function.Supplier<StoreStart.Parts> work = () -> {
			runs.incrementAndGet();
			ranOn.set(Thread.currentThread());
			try {
				release.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			done.countDown();
			return made;
		};
		assertNull(StoreStart.poll(work), "not ready: the tick returns at once");
		assertNull(StoreStart.poll(work));
		release.countDown();
		await(done);
		StoreStart.Parts got = null;
		for (int i = 0; i < 200 && got == null; i++) {
			got = StoreStart.poll(work);
			Thread.sleep(10);
		}
		assertSame(made, got);
		assertSame(made, StoreStart.poll(work));
		assertNotNull(ranOn.get());
		assertNotEquals(Thread.currentThread(), ranOn.get(), "made on the worker, not the caller's thread");
		assertEquals(1, runs.get(), "made once");
	}

	@Test
	void aFailureIsThrownToTheCallerOnceDone() throws Exception {
		CountDownLatch done = new CountDownLatch(1);
		java.util.function.Supplier<StoreStart.Parts> work = () -> {
			done.countDown();
			throw new IllegalStateException("no handoff");
		};
		StoreStart.poll(work);
		await(done);
		Thread.sleep(50);
		assertThrows(CompletionException.class, () -> {
			for (int i = 0; i < 200; i++) {
				StoreStart.poll(work);
				Thread.sleep(10);
			}
		});
	}
}
