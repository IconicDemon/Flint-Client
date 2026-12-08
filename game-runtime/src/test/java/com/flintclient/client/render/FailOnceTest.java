package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FailOnceTest {
	@Test
	void onUntilTheFirstFailureWhichReportsOnce() {
		FailOnce flag = new FailOnce(false);
		assertFalse(flag.failed());
		assertTrue(flag.fail(), "the first failure is reported");
		assertTrue(flag.failed());
		assertFalse(flag.fail(), "a later failure is not reported again");
		assertTrue(flag.failed());
	}

	@Test
	void offFromTheStartNeverReports() {
		FailOnce flag = new FailOnce(true);
		assertTrue(flag.failed());
		assertFalse(flag.fail());
	}

	@Test
	void oneFeaturesFailureLeavesAnotherOn() {
		FailOnce renderQuality = new FailOnce(false);
		FailOnce gui = new FailOnce(false);
		gui.fail();
		assertFalse(renderQuality.failed());
		renderQuality.fail();
		assertTrue(gui.failed());
		assertTrue(renderQuality.failed());
	}
}
