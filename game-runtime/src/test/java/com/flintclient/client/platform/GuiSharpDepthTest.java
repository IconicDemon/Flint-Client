package com.flintclient.client.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class GuiSharpDepthTest {
	private int begins;
	private int ends;

	@BeforeEach
	void handler() {
		GuiSharp.newFrame();
		GuiSharp.segments(new GuiSharp.Segments() {
			@Override
			public void flintBegins(Object graphics) {
				begins++;
			}

			@Override
			public void flintEnds(Object graphics) {
				ends++;
			}
		});
	}

	@AfterEach
	void reset() {
		GuiSharp.segments(null);
		GuiSharp.newFrame();
	}

	@Test
	void nestedFramesSwitchOnceEachWay() {
		for (int i = 0; i < 20; i++) {
			GuiSharp.flintBegin(null);
		}
		for (int i = 0; i < 20; i++) {
			GuiSharp.flintEnd(null);
		}
		assertEquals(1, begins);
		assertEquals(1, ends);
		assertFalse(GuiSharp.flintDrawing());
	}

	@Test
	void anEndWithoutABeginChangesNothing() {
		GuiSharp.flintEnd(null);
		assertEquals(0, ends);
		GuiSharp.flintBegin(null);
		GuiSharp.flintEnd(null);
		assertEquals(1, begins);
		assertEquals(1, ends);
	}

	@Test
	void aFrameLeftOpenIsForgottenAtTheNextGuiFrame() {
		GuiSharp.flintBegin(null); // an exception skipped its end
		assertTrue(GuiSharp.flintDrawing());
		int frame = GuiSharp.frameCount();
		GuiSharp.newFrame();
		assertFalse(GuiSharp.flintDrawing());
		assertEquals(frame + 1, GuiSharp.frameCount());
		GuiSharp.flintBegin(null);
		GuiSharp.flintEnd(null);
		assertEquals(2, begins, "the pass switches again the next frame");
		assertEquals(1, ends);
	}
}
