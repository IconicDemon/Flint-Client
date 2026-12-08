package com.flintclient.client.season;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.season.Season.Id;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class SeasonTest {
	private static Id at(int year, int month, int day, int hour, int minute) {
		return Season.evaluate(Season.DEFAULT, LocalDateTime.of(year, month, day, hour, minute));
	}

	@Test
	void windowsOnTheLocalClock() {
		assertEquals(Id.OFF, at(2026, 11, 30, 23, 59));
		assertEquals(Id.WINTER, at(2026, 12, 1, 0, 0));
		assertEquals(Id.WINTER, at(2026, 12, 6, 18, 0));
		assertEquals(Id.WINTER, at(2026, 12, 23, 23, 59));
		assertEquals(Id.CHRISTMAS, at(2026, 12, 24, 0, 0));
		assertEquals(Id.CHRISTMAS, at(2026, 12, 25, 12, 0));
		assertEquals(Id.CHRISTMAS, at(2026, 12, 26, 23, 59));
		assertEquals(Id.WINTER, at(2026, 12, 27, 0, 0));
		assertEquals(Id.WINTER, at(2026, 12, 30, 23, 59));
		assertEquals(Id.NEWYEAR, at(2026, 12, 31, 0, 0));
		assertEquals(Id.NEWYEAR, at(2026, 12, 31, 23, 59));
	}

	@Test
	void wrapsOverTheYearEnd() {
		assertEquals(Id.NEWYEAR, at(2027, 1, 1, 0, 0));
		assertEquals(Id.NEWYEAR, at(2027, 1, 1, 23, 59));
		assertEquals(Id.WINTER, at(2027, 1, 2, 0, 0));
		assertEquals(Id.WINTER, at(2027, 1, 15, 9, 59));
		// Goes away by itself on January 15 at 10 AM: the old look comes back, no update.
		assertEquals(Id.OFF, at(2027, 1, 15, 10, 0));
		assertEquals(Id.OFF, at(2027, 6, 1, 12, 0));
		assertEquals(Id.OFF, at(2027, 11, 30, 12, 0));
		// Leap day is just another day.
		assertEquals(Id.OFF, at(2028, 2, 29, 12, 0));
	}

	@Test
	void priorityChristmasAndNewYearOverWinter() {
		String json = "{\"v\":1,\"enabled\":true,\"windows\":["
			+ "{\"id\":\"christmas\",\"from\":\"12-24T00:00\",\"until\":\"12-27T00:00\"},"
			+ "{\"id\":\"winter\",\"from\":\"11-01T00:00\",\"until\":\"02-01T00:00\"}]}";
		Season.Config config = Season.parse(json);
		assertNotNull(config);
		assertEquals(Id.CHRISTMAS, Season.evaluate(config, LocalDateTime.of(2026, 12, 25, 1, 0)));
		assertEquals(Id.WINTER, Season.evaluate(config, LocalDateTime.of(2027, 1, 31, 23, 0)));
		assertEquals(Id.OFF, Season.evaluate(config, LocalDateTime.of(2027, 2, 1, 0, 0)));
	}

	private static String b64(String json) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
	}

	@Test
	void configFromTheLaunchersArgument() {
		assertSame(Season.DEFAULT, Season.fromArg(null));
		assertSame(Season.DEFAULT, Season.fromArg(""));
		assertSame(Season.DEFAULT, Season.fromArg("!!not base64!!"));
		assertSame(Season.DEFAULT, Season.fromArg(b64("not json")));
		assertSame(Season.DEFAULT, Season.fromArg(b64("{\"v\":1,\"enabled\":true,\"windows\":[]}")));
		assertSame(Season.DEFAULT, Season.fromArg(b64("{\"v\":1,\"windows\":[{\"id\":\"winter\",\"from\":\"13-01T00:00\",\"until\":\"01-15T10:00\"}]}")));
		// The kill switch.
		Season.Config off = Season.fromArg(b64("{\"v\":1,\"enabled\":false,\"windows\":[]}"));
		assertFalse(off.enabled());
		assertEquals(Id.OFF, Season.evaluate(off, LocalDateTime.of(2026, 12, 25, 12, 0)));
		// A newer config: a window moved, base64url with and without padding.
		String moved = "{\"v\":1,\"enabled\":true,\"windows\":[{\"id\":\"winter\",\"from\":\"12-10T00:00\",\"until\":\"01-05T00:00\"}]}";
		Season.Config config = Season.fromArg(b64(moved));
		assertEquals(Id.OFF, Season.evaluate(config, LocalDateTime.of(2026, 12, 6, 12, 0)));
		assertEquals(Id.WINTER, Season.evaluate(config, LocalDateTime.of(2026, 12, 10, 0, 0)));
		String padded = Base64.getUrlEncoder().encodeToString(moved.getBytes(StandardCharsets.UTF_8));
		assertEquals(Id.WINTER, Season.evaluate(Season.fromArg(padded), LocalDateTime.of(2027, 1, 4, 23, 59)));
		// The default round-trips through the argument exactly.
		assertEquals(Season.DEFAULT, Season.fromArg(b64(Season.DEFAULT_JSON)));
	}

	@Test
	void previewParsing() {
		assertNull(Season.parsePreview(null, 2026));
		assertNull(Season.parsePreview("summer", 2026));
		assertNull(Season.parsePreview("winter@12-32T00:00", 2026));
		assertNull(Season.parsePreview("winter@02-30T00:00", 2026));
		Season.Preview p = Season.parsePreview("christmas@12-25T12:00", 2026);
		assertNotNull(p);
		assertEquals(Id.CHRISTMAS, p.id());
		assertEquals(LocalDateTime.of(2026, 12, 25, 12, 0), p.start());
		assertNull(Season.parsePreview("winter", 2026).start());
	}

	private static Season.State state(String preview, boolean effects, AtomicReference<LocalDateTime> wall, AtomicLong nanos) {
		return new Season.State(Season.DEFAULT, Season.parsePreview(preview, 2026), effects, wall::get, nanos::get);
	}

	@Test
	void effectsOffIsFlintsNormalLook() {
		AtomicReference<LocalDateTime> wall = new AtomicReference<>(LocalDateTime.of(2026, 12, 25, 12, 0));
		AtomicLong nanos = new AtomicLong(0);
		assertEquals(Id.CHRISTMAS, state(null, true, wall, nanos).current());
		assertEquals(Id.OFF, state(null, false, wall, nanos).current(), "Seasonal effects off: no season at all");
	}

	@Test
	void reEvaluatesEveryMinuteAndCrossesMidnight() {
		AtomicReference<LocalDateTime> wall = new AtomicReference<>(LocalDateTime.of(2026, 12, 23, 23, 59, 10));
		AtomicLong nanos = new AtomicLong(0);
		Season.State s = state(null, true, wall, nanos);
		assertEquals(Id.WINTER, s.current());
		assertEquals(Id.WINTER, s.current());
		assertEquals(1, s.evaluations(), "the same minute isn't worked out again");
		wall.set(LocalDateTime.of(2026, 12, 23, 23, 59, 59));
		nanos.addAndGet(49_000_000_000L);
		assertEquals(Id.WINTER, s.current());
		assertEquals(1, s.evaluations());
		wall.set(LocalDateTime.of(2026, 12, 24, 0, 0, 1));
		nanos.addAndGet(2_000_000_000L);
		assertEquals(Id.CHRISTMAS, s.current(), "a session that crosses midnight follows");
		assertEquals(2, s.evaluations());
		wall.set(LocalDateTime.of(2027, 1, 15, 10, 0, 0));
		nanos.addAndGet(60_000_000_000L);
		assertEquals(Id.OFF, s.current());
	}

	@Test
	void previewClockStartsAtItsTimeAndRunsOn() {
		AtomicReference<LocalDateTime> wall = new AtomicReference<>(LocalDateTime.of(2026, 12, 6, 18, 0));
		AtomicLong nanos = new AtomicLong(5_000_000_000L);
		Season.State s = state("newyear@12-31T23:59", true, wall, nanos);
		assertEquals(Id.NEWYEAR, s.current());
		assertEquals(LocalDateTime.of(2026, 12, 31, 23, 59), s.now());
		nanos.addAndGet(61_000_000_000L);
		assertEquals(LocalDateTime.of(2027, 1, 1, 0, 0, 1), s.now());
		assertEquals(Id.NEWYEAR, s.current());
		assertEquals(Id.CHRISTMAS, state("christmas@12-25T12:00", true, wall, nanos).current());
		assertEquals(Id.WINTER, state("winter", true, wall, nanos).current());
		// A named season always shows, even at a time outside its window (QA).
		assertEquals(Id.CHRISTMAS, state("christmas@06-01T12:00", true, wall, nanos).current());
		assertEquals(Id.OFF, state("off", true, wall, nanos).current());
		assertFalse(state("winter", false, wall, nanos).effects());
		assertTrue(state("winter", true, wall, nanos).effects());
	}

	@Test
	void greetings() {
		assertEquals("Christmas Eve", Season.greeting(Id.CHRISTMAS, LocalDateTime.of(2026, 12, 24, 9, 0)));
		assertEquals("Merry Christmas", Season.greeting(Id.CHRISTMAS, LocalDateTime.of(2026, 12, 25, 12, 0)));
		assertEquals("Winter Event", Season.greeting(Id.CHRISTMAS, LocalDateTime.of(2026, 12, 26, 12, 0)));
		assertEquals("Winter Event", Season.greeting(Id.WINTER, LocalDateTime.of(2026, 12, 6, 12, 0)));
		assertEquals("", Season.greeting(Id.OFF, LocalDateTime.of(2026, 12, 6, 12, 0)));
		assertEquals("2027 in 12:00:00", Season.greeting(Id.NEWYEAR, LocalDateTime.of(2026, 12, 31, 12, 0)));
		assertEquals("2027 in 1:05", Season.greeting(Id.NEWYEAR, LocalDateTime.of(2026, 12, 31, 23, 58, 55)));
		assertEquals("2027 in 1", Season.greeting(Id.NEWYEAR, LocalDateTime.of(2026, 12, 31, 23, 59, 59)));
		assertEquals("Happy New Year 2027", Season.greeting(Id.NEWYEAR, LocalDateTime.of(2027, 1, 1, 0, 0)));
		assertEquals("Happy New Year 2027", Season.greeting(Id.NEWYEAR, LocalDateTime.of(2027, 1, 1, 23, 59)));
	}
}
