package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.flintclient.client.control.model.MenuSize;
import org.junit.jupiter.api.Test;

/** General › Menu size on the 1.0.9 menu (owner 12-21: "menu size … weren't working at all"): each choice shows. */
class FlintMenuSizeTest {
	@Test
	void smallMediumLargeAreHalfStepsApartAndStayInTheWindow() {
		assertEquals(1.5F, MenuStyle.sizedScale(2F, MenuSize.SMALL.zoom(), 1920, 1080), 1e-6);
		assertEquals(2F, MenuStyle.sizedScale(2F, MenuSize.MEDIUM.zoom(), 1920, 1080), 1e-6);
		assertEquals(2.5F, MenuStyle.sizedScale(2F, MenuSize.LARGE.zoom(), 1920, 1080), 1e-6);
		assertEquals(1.25F, MenuStyle.sizedScale(1.5F, MenuSize.SMALL.zoom(), 1280, 720), 1e-6, "Small stays readable (fit 12-22)");
		assertEquals(2F, MenuStyle.sizedScale(1.5F, MenuSize.LARGE.zoom(), 1280, 720), 1e-6);
		assertEquals(2F, MenuStyle.sizedScale(2.5F, MenuSize.SMALL.zoom(), 2560, 1440), 1e-6);
		assertEquals(3.5F, MenuStyle.sizedScale(2.5F, MenuSize.LARGE.zoom(), 2560, 1440), 1e-6);
		assertEquals(1F, MenuStyle.sizedScale(1F, MenuSize.SMALL.zoom(), 854, 480), 1e-6, "never under 1");
		assertEquals(1.25F, MenuStyle.sizedScale(1F, MenuSize.LARGE.zoom(), 854, 480), 1e-6, "a 640 x 360 page still fits at 1.25");
		// 1024 x 768 (fit review 12-22): Medium 1.5, Large up to what the window holds (1.6), Small 1.25: all three differ.
		assertEquals(1.25F, MenuStyle.sizedScale(1.5F, MenuSize.SMALL.zoom(), 1024, 768), 1e-6);
		assertEquals(1.5F, MenuStyle.sizedScale(1.5F, MenuSize.MEDIUM.zoom(), 1024, 768), 1e-6);
		assertEquals(1.6F, MenuStyle.sizedScale(1.5F, MenuSize.LARGE.zoom(), 1024, 768), 1e-6);
	}
}
