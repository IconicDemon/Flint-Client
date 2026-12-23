package com.flintclient.client.control.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.season.Season;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/** The Winter menu background is offered until January 1 only; a saved Winter then reads as Flint Live. */
class MenuBackgroundTest {
	/** Whether Winter is offered at local time {@code now}, on the built-in season windows. */
	private static boolean offeredAt(int year, int month, int day, int hour, int minute) {
		LocalDateTime now = LocalDateTime.of(year, month, day, hour, minute);
		return MenuBackground.winterOffered(Season.evaluate(Season.DEFAULT, now), now);
	}

	@Test
	void winterEndsOnJanuaryFirst() {
		assertFalse(offeredAt(2026, 11, 30, 23, 59));
		assertTrue(offeredAt(2026, 12, 1, 0, 0));
		assertTrue(offeredAt(2026, 12, 20, 20, 45));
		assertTrue(offeredAt(2026, 12, 25, 12, 0));
		assertTrue(offeredAt(2026, 12, 31, 23, 59));
		// The season windows run on to January 15; the winter looks don't.
		assertFalse(offeredAt(2027, 1, 1, 0, 0));
		assertFalse(offeredAt(2027, 1, 10, 12, 0));
		assertFalse(offeredAt(2027, 6, 1, 12, 0));
	}

	@Test
	void seasonOffMeansNoWinter() {
		assertFalse(MenuBackground.winterOffered(Season.Id.OFF, LocalDateTime.of(2026, 12, 20, 12, 0)));
	}

	@Test
	void flintLiveIsTheDefault() {
		assertEquals(MenuBackground.LIVE, GameOptions.MENU_BACKGROUND.defaultValue());
		assertEquals("Flint Live", MenuBackground.LIVE.label());
	}

	@Test
	void anOptionNoLongerOfferedDisappearsAndFallsBack() {
		AtomicBoolean winter = new AtomicBoolean(true);
		ChoiceSetting<MenuBackground> choice = new ChoiceSetting<>("menuBackground", "Menu background", null,
			MenuBackground.class, MenuBackground.LIVE, o -> o != MenuBackground.WINTER || winter.get());
		assertEquals(List.of(MenuBackground.LIVE, MenuBackground.WINTER, MenuBackground.CLASSIC), choice.options());
		assertEquals(MenuBackground.WINTER, choice.offeredOr(MenuBackground.WINTER));

		winter.set(false);
		assertEquals(List.of(MenuBackground.LIVE, MenuBackground.CLASSIC), choice.options());
		assertEquals(MenuBackground.LIVE, choice.offeredOr(MenuBackground.WINTER));
		assertEquals(MenuBackground.CLASSIC, choice.offeredOr(MenuBackground.CLASSIC));
		// The saved value itself is kept (parsing still reads it); only what it means now changes.
		assertEquals(MenuBackground.WINTER, choice.parse(new com.google.gson.JsonPrimitive("winter")));
	}
}
