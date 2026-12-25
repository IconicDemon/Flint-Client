package com.flintclient.client.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The Old UI title at 1.0.8's size, in half steps (sharp): 1080p draws 3 px per unit as 1.0.8's 2.9 did, never past the fit. */
class MenuScaleOldTest {
	@Test
	void the_old_title_is_its_1_0_8_size_in_half_steps() {
		assertEquals(3.0F, MenuScaleOld.forWindow(1920, 1080), 0.0001F);
		assertEquals(2.0F, MenuScaleOld.forWindow(1280, 720), 0.0001F);
		assertEquals(3.5F, MenuScaleOld.forWindow(3840, 2160), 0.0001F);
		assertEquals(3.5F, MenuScaleOld.forWindow(2560, 1440), 0.0001F);
		assertEquals(1.5F, MenuScaleOld.forWindow(854, 480), 0.0001F, "a small window: the largest half step that fits");
		assertEquals(1.0F, MenuScaleOld.forWindow(400, 200), 0.0001F, "never under one pixel per unit");
	}
}
