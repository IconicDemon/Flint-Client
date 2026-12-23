package com.flintclient.client.control.store;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.chrono.IsoChronology;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.FormatStyle;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * Daily rewards' days as the Store and the launcher keep them: a reward day runs from 4:00 PM to 4:00 PM Pacific all year
 * (America/Los_Angeles, daylight saving counted), and the reward day of a moment is the Los Angeles date of that moment plus
 * 8 hours. One claim per player per reward day, so a 3 PM and a 5 PM claim on one local date are two reward days. The reset
 * shows in the player's own time (4:00 PM in California, 7:00 PM in New York, 1:00 AM in Paris in winter). When the server
 * names the reward day ({@code reward_date}) that day is used, so the game and the launcher can't disagree. Pure JDK, so it
 * is tested.
 */
public final class RewardDay {
	/** The Store's clock for reward days. */
	public static final ZoneId ZONE = ZoneId.of("America/Los_Angeles");
	/** A reward day is the Los Angeles date this long after the moment: it opens at 4:00 PM the day before. */
	private static final long SHIFT_MILLIS = 8 * 3_600_000L;
	private static final DateTimeFormatter TWELVE = DateTimeFormatter.ofPattern("h:mm a", Locale.US);
	private static final DateTimeFormatter TWENTY_FOUR = DateTimeFormatter.ofPattern("HH:mm", Locale.US);

	private RewardDay() {
	}

	/** The reward day open at {@code millis} (epoch ms): the Los Angeles date of {@code millis} + 8 h. */
	public static LocalDate at(long millis) {
		return Instant.ofEpochMilli(millis + SHIFT_MILLIS).atZone(ZONE).toLocalDate();
	}

	/** When reward day {@code day} opens: 4:00 PM Pacific the day before, in epoch ms. */
	public static long start(LocalDate day) {
		return day.atStartOfDay(ZONE).toInstant().toEpochMilli() - SHIFT_MILLIS;
	}

	/** When reward day {@code day} ends and the next opens: 4:00 PM Pacific on {@code day}, in epoch ms. */
	public static long end(LocalDate day) {
		return start(day.plusDays(1));
	}

	/** When the next reward day opens after {@code millis}: the next 4:00 PM Pacific, in epoch ms. */
	public static long nextReset(long millis) {
		return end(at(millis));
	}

	/**
	 * As {@link #nextReset(long)}, but from the server's reward day when it sent one (its {@code reward_date}), so a computer
	 * clock that is a little off can't move the reset. A server day already over by this clock falls back to the clock.
	 */
	public static long nextReset(@Nullable LocalDate serverDay, long millis) {
		if (serverDay != null) {
			long end = end(serverDay);
			if (end > millis) {
				return end;
			}
		}
		return nextReset(millis);
	}

	/** A {@code reward_date} as the server writes it ("2026-12-21"), or null when missing or unreadable. */
	public static @Nullable LocalDate parse(@Nullable String text) {
		if (text == null || !text.matches("\\d{4}-\\d{2}-\\d{2}")) {
			return null;
		}
		try {
			return LocalDate.parse(text);
		} catch (RuntimeException e) {
			return null;
		}
	}

	/**
	 * The next reset as the player's clock shows it: "4:00 PM", or "16:00" where the computer writes times on a 24-hour
	 * clock. The computer's time zone, so a daylight-saving change ahead is counted.
	 */
	public static String resetTime(long millis) {
		return resetTime(null, millis);
	}

	/** As {@link #resetTime(long)}, from the server's reward day when it sent one. */
	public static String resetTime(@Nullable LocalDate serverDay, long millis) {
		return resetTime(serverDay, millis, ZoneId.systemDefault(), Locale.getDefault(Locale.Category.FORMAT));
	}

	/**
	 * As {@link #resetTime(long)}, in {@code zone}, on the clock {@code locale} uses (12 or 24 hours), written in plain
	 * digits and AM/PM as the rest of Flint's English text (every glyph in Flint's fonts).
	 */
	public static String resetTime(long millis, ZoneId zone, Locale locale) {
		return resetTime(null, millis, zone, locale);
	}

	/** As {@link #resetTime(long, ZoneId, Locale)}, from the server's reward day when it sent one. */
	public static String resetTime(@Nullable LocalDate serverDay, long millis, ZoneId zone, Locale locale) {
		return (twelveHour(locale) ? TWELVE : TWENTY_FOUR).format(Instant.ofEpochMilli(nextReset(serverDay, millis)).atZone(zone));
	}

	/** Whether {@code locale} writes times on a 12-hour clock (its short time pattern has an hour of h or K). */
	static boolean twelveHour(Locale locale) {
		try {
			String pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(null, FormatStyle.SHORT, IsoChronology.INSTANCE, locale);
			return pattern.replaceAll("'[^']*'", "").matches(".*[hK].*");
		} catch (RuntimeException e) {
			return true;
		}
	}
}
