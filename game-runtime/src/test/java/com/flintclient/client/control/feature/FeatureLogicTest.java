package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.hud.TextOut;
import org.junit.jupiter.api.Test;

/** Toggle sprint/sneak, zoom easing, freelook, chat stacking and the HUD's text writer. */
class FeatureLogicTest {
	@Test
	void aTapLatchesAToggleAndTheNextTapReleasesIt() {
		MovementToggles m = new MovementToggles();
		m.tick(true, false, true, true);
		assertTrue(m.holdSprint(), "press edge: on");
		m.tick(true, false, true, true);
		assertTrue(m.holdSprint(), "held: still on, no flicker");
		m.tick(false, false, true, true);
		m.tick(true, false, true, true);
		assertFalse(m.holdSprint(), "second tap: off");
		m.tick(false, true, true, true);
		assertTrue(m.holdSneak());
		m.tick(false, true, true, false);
		assertFalse(m.holdSneak(), "the toggle turned off lets go");
		m.tick(true, false, false, false);
		assertFalse(m.holdSprint(), "with the toggle off a press latches nothing");
	}

	@Test
	void aTapBetweenTwoTicksIsNotMissed() {
		MovementToggles m = new MovementToggles();
		// Pressed and let go within one tick (a quick tap, under 50 ms): the key is up at both ticks, but it was pressed.
		m.tick(false, false, false, true, true, true, true);
		assertTrue(m.holdSneak(), "the quick tap latches sneak");
		m.tick(false, false, false, false, true, true, true);
		assertTrue(m.holdSneak());
		m.tick(false, false, false, true, true, true, true);
		assertFalse(m.holdSneak(), "the next quick tap lets go");
		// A press seen both ways (pressed since the last tick and still held) is one tap, not two.
		m.tick(true, false, true, false, true, true, true);
		assertTrue(m.holdSprint());
		m.tick(true, false, false, false, true, true, true);
		assertTrue(m.holdSprint(), "still held: no second flip");
		// Released, then a quick tap that ends before the tick: off.
		m.tick(false, false, false, false, true, true, true);
		m.tick(false, false, true, false, true, true, true);
		assertFalse(m.holdSprint());
		// Not playing: a counted press latches nothing.
		m.tick(false, false, true, true, true, true, false);
		assertFalse(m.holdSprint());
		assertFalse(m.holdSneak());
		// A toggle that is off: presses latch nothing.
		m.tick(false, false, true, true, false, false, true);
		assertFalse(m.holdSprint());
	}

	@Test
	void aKeyHeldThroughAScreenClosingIsNotATap() {
		MovementToggles m = new MovementToggles();
		// Shift held in the inventory (shift-clicks), still held as the inventory closes: no sneak latched.
		m.tick(false, true, true, true, false);
		m.tick(false, true, true, true, false);
		m.tick(false, true, true, true, true);
		assertFalse(m.holdSneak(), "held since the screen: not a tap");
		assertTrue(m.sneakKeyDown(), "but it is held while playing");
		m.tick(false, false, true, true, true);
		m.tick(false, true, true, true, true);
		assertTrue(m.holdSneak(), "a real tap in the game latches");
		// Ctrl (sprint) held through closing a screen doesn't let go of a latched sprint either.
		m.tick(true, false, true, true, true);
		assertTrue(m.holdSprint());
		m.tick(false, false, true, true, true);
		m.tick(true, false, true, true, false);
		m.tick(true, false, true, true, true);
		assertTrue(m.holdSprint(), "pressed in a screen, held out of it: still latched");
		m.tick(false, false, true, true, true);
		m.tick(true, false, true, true, true);
		assertFalse(m.holdSprint(), "the next real tap lets go");
		assertFalse(m.sneakKeyDown());
		m.tick(false, true, true, true, false);
		assertFalse(m.sneakKeyDown(), "a screen is open: not reported as held for the HUD");
	}

	@Test
	void everyMouseButtonHasAState() {
		MouseButtons.releaseAll();
		MouseButtons.event(4, true);
		assertTrue(MouseButtons.down(4), "a side button is seen held");
		MouseButtons.event(4, false);
		assertFalse(MouseButtons.down(4));
		MouseButtons.event(3, true);
		MouseButtons.event(-1, true);
		MouseButtons.event(MouseButtons.COUNT, true);
		assertFalse(MouseButtons.down(-1) || MouseButtons.down(MouseButtons.COUNT), "out of range: ignored");
		MouseButtons.releaseAll();
		assertFalse(MouseButtons.down(3), "let go of everything");
	}

	@Test
	void zoomEasesToItsLevelAndBackExactly() {
		ZoomState z = new ZoomState();
		long ms = 1_000_000L;
		assertEquals(1, z.factor(0, 160 * ms, ZoomState.Easing.OUT_QUINTIC));
		z.set(true, 4, 0);
		assertEquals(4, z.factor(160 * ms, 160 * ms, ZoomState.Easing.OUT_QUINTIC), 1e-4);
		float mid = z.factor(80 * ms, 160 * ms, ZoomState.Easing.LINEAR);
		assertEquals(2, mid, 1e-3, "eased in log space: halfway is the geometric middle");
		assertTrue(z.scroll(1, 200 * ms));
		assertEquals(5, z.factor(400 * ms, 0, ZoomState.Easing.LINEAR), 1e-4, "one notch: 1.25 times");
		z.set(false, 4, 500 * ms);
		assertEquals(1, z.factor(700 * ms, 160 * ms, ZoomState.Easing.OUT_EXPONENTIAL), 1e-4, "back to exactly 1");
		assertFalse(z.scroll(1, 800 * ms), "no scrolling when not zoomed");
		z.set(true, 4, 900 * ms);
		assertEquals(4, z.factor(2000 * ms, 0, ZoomState.Easing.LINEAR), 1e-4, "the scroll is forgotten after a zoom ends");
		for (int i = 0; i < 40; i++) {
			z.scroll(1, 3000 * ms);
		}
		assertEquals(ZoomState.MAX, z.factor(4000 * ms, 0, ZoomState.Easing.LINEAR), 1e-3);
		for (ZoomState.Easing e : ZoomState.Easing.values()) {
			assertEquals(0, e.apply(0), 1e-6, e.name());
			assertEquals(1, e.apply(1), 1e-6, e.name());
		}
	}

	@Test
	void freelookTurnsItsOwnAnglesWithinVanillasPitchLimits() {
		FreelookState f = new FreelookState();
		f.start(90, 10, false);
		f.turn(100, 0, false, false);
		// Smoothness Off: the camera is where the mouse put it, frame by frame.
		f.frame(0.016F, 0);
		assertEquals(105, f.yaw(), 1e-4);
		f.turn(0, 1000, false, true);
		f.frame(0.016F, 0);
		assertEquals(-90, f.pitch(), 0.1, "held at straight up (its soft edge)");
		assertTrue(f.pitch() >= -90F, "never past it");
		f.stop();
		assertFalse(f.active());
	}

	@Test
	void repeatedChatMessagesStack() {
		ChatStack s = new ChatStack();
		Object first = new Object();
		assertNull(s.accept("hi", true));
		s.shown("hi", first);
		assertSame(first, s.accept("hi", true));
		assertEquals(2, s.count());
		Object second = new Object();
		s.shown("hi", second);
		assertNull(s.accept("other", true));
		s.shown("other", new Object());
		assertNull(s.accept("hi", true), "consecutive only: an older copy doesn't stack");
		s.shown("hi", new Object());
		assertNull(s.accept("x", false));
		s.shown("x", new Object());
		assertEquals(1, s.count());
		s.accept("other", false);
		assertEquals(2, s.count(), "any recent copy stacks when not consecutive-only");
	}

	@Test
	void aStackedMessageWrappedAfterwardsIsFoundByItsWrapper() {
		ChatStack s = new ChatStack();
		Object body = new Object();
		Object withHead = new Object();
		assertNull(s.accept("hi", true));
		s.shown("hi", body);
		s.reshown(body, withHead);
		assertSame(withHead, s.accept("hi", true), "the chat holds the wrapper (a head before the line)");
		s.reshown(new Object(), new Object());
		assertEquals(2, s.count());
	}

	@Test
	void theChatCalculatorWorksOutSums() {
		ChatCalculator.Position at = new ChatCalculator.Position(10, 64, -3);
		assertTrue(ChatCalculator.isSum("=2+2"));
		assertFalse(ChatCalculator.isSum("="), "nothing after the =");
		assertFalse(ChatCalculator.isSum("2+2"));
		// Messages that start with "=" but aren't sums go out as typed; a sum with a typo stays the calculator's.
		for (String chat : new String[] {"=)", "=D", "==>", "=]", "=o"}) {
			assertTrue(ChatCalculator.chatAfterAll(chat, ChatCalculator.solve(chat, at)), chat);
		}
		for (String sum : new String[] {"=2+2", "=2+", "=pi", "=x*2"}) {
			assertFalse(ChatCalculator.chatAfterAll(sum, ChatCalculator.solve(sum, at)), sum);
		}
		assertEquals(8, ChatCalculator.solve("=2+2*3", at).getFirst().value(), 1e-9);
		assertEquals(-4, ChatCalculator.solve("=-2^2", at).getFirst().value(), 1e-9, "a sign binds looser than a power");
		assertEquals(512, ChatCalculator.solve("=2^3^2", at).getFirst().value(), 1e-9, "powers read right to left");
		assertEquals(0.25, ChatCalculator.solve("=sin(30)^2", at).getFirst().value(), 1e-9, "degrees; the power is on the sine");
		assertEquals(4, ChatCalculator.solve("=sqrt 16", at).getFirst().value(), 1e-9);
		assertEquals(77, ChatCalculator.solve("=x+y-z", at).getFirst().value(), 1e-9, "your position");
		var two = ChatCalculator.solve("=1/3, (1+2)*4", at);
		assertEquals(2, two.size(), "commas separate sums");
		assertEquals("0.333", ChatCalculator.format(two.get(0).value(), 3));
		assertEquals("12", ChatCalculator.format(two.get(1).value(), 3));
		var bad = ChatCalculator.solve("=(1+2", at).getFirst();
		assertEquals("A bracket isn't closed", bad.error());
		assertEquals("No function called foo", ChatCalculator.solve("=foo(2)", at).getFirst().error());
		assertEquals("No finite answer", ChatCalculator.solve("=1/0", at).getFirst().error());
		assertEquals("rt(", ChatCalculator.completion("=sq"));
		assertEquals("", ChatCalculator.completion("=2+2"));
		assertEquals("-0.5", ChatCalculator.format(-0.5, 3));
		assertEquals("0", ChatCalculator.format(-0.0001, 3), "no minus zero");
	}

	@Test
	void textOutWritesNumbersWithoutAllocating() {
		char[] buffer = new char[32];
		TextOut o = new TextOut().start(buffer);
		o.text("Yaw ").fixed(-12.345, 1).text(" ").two(7).ch(':').two(42).text(" ").integer(1200);
		assertEquals("Yaw -12.3 07:42 1200", new String(buffer, 0, o.length()));
		o.start(buffer).fixed(Double.NaN, 2);
		assertEquals("—", new String(buffer, 0, o.length()));
		o.start(new char[4]).text("overflowing");
		assertEquals(4, o.length(), "never writes past the buffer");
	}
}
