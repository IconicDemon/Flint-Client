package com.flintclient.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AssetGateTest {
	@Test
	void onlyThisLaunchsTokenOpensTheGate() {
		assertEquals(AssetGate.State.DONE, AssetGate.parse("a1b2 done", "a1b2", 5).state);
		assertEquals(AssetGate.State.WAIT, AssetGate.parse("a1b2 wait", "a1b2", 5).state);
		// Another launch's file, or a token that only starts the same, never counts.
		assertEquals(AssetGate.State.NONE, AssetGate.parse("ffff done", "a1b2", 5).state);
		assertEquals(AssetGate.State.NONE, AssetGate.parse("a1b2c done", "a1b2", 5).state);
		assertEquals(AssetGate.State.NONE, AssetGate.parse("", "a1b2", 5).state);
		assertEquals(AssetGate.State.NONE, AssetGate.parse("a1b2 maybe", "a1b2", 5).state);
	}

	@Test
	void aFailureCarriesTheLaunchersReason() {
		AssetGate.Read read = AssetGate.parse("a1b2 fail Could not reach Mojang", "a1b2", 5);
		assertEquals(AssetGate.State.FAIL, read.state);
		assertEquals("Could not reach Mojang", read.reason);
	}

	@Test
	void readsTheFileAndItsTime(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("gate");
		assertEquals(AssetGate.State.NONE, AssetGate.read(file, "a1b2").state, "no file yet");
		Files.write(file, "a1b2 wait\n".getBytes(StandardCharsets.UTF_8));
		AssetGate.Read read = AssetGate.read(file, "a1b2");
		assertEquals(AssetGate.State.WAIT, read.state);
		assertEquals(Files.getLastModifiedTime(file).toMillis(), read.modified);
		Files.write(file, "a1b2 done".getBytes(StandardCharsets.UTF_8));
		assertEquals(AssetGate.State.DONE, AssetGate.read(file, "a1b2").state);
	}

	@Test
	void aLaunchWithoutTheGateNeverWaits() {
		System.clearProperty("flint.assetGate");
		long began = System.nanoTime();
		AssetGate.await();
		assertEquals(true, System.nanoTime() - began < 1_000_000_000L);
	}
}
