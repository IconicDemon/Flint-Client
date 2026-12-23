package com.flintclient.client.control.model;

import com.flintclient.client.season.Season;
import java.time.LocalDateTime;

/**
 * What the menus are drawn over (Theme › Appearance › Menu background): Flint Live, a 3D place that moves its camera when a
 * menu changes; Winter, the season's turning village, offered only until January 1; or Classic, the panorama picture.
 */
public enum MenuBackground implements Labelled {
	LIVE("Flint Live"),
	WINTER("Winter"),
	CLASSIC("Classic panorama");

	private final String label;

	MenuBackground(String label) {
		this.label = label;
	}

	@Override
	public String label() {
		return label;
	}

	/** Whether {@code option} can be picked now: Winter only while {@link #winterOffered()}; the others always. */
	public static boolean offered(MenuBackground option) {
		return option != WINTER || winterOffered();
	}

	/** Whether the winter looks are on now, on the season clock (its QA preview included): December while a season is on. */
	public static boolean winterOffered() {
		Season.Id season = Season.current();
		return season != Season.Id.OFF && winterOffered(season, Season.state().now());
	}

	/** Winter looks end on January 1 at midnight, local time, whatever the season windows say after that. */
	static boolean winterOffered(Season.Id season, LocalDateTime now) {
		return season != Season.Id.OFF && now.getMonthValue() == 12;
	}
}
