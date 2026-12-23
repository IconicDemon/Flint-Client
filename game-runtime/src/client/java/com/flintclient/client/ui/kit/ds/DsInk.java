package com.flintclient.client.ui.kit.ds;

/**
 * A text colour role, resolved from {@link DsTheme} when drawn (so text follows a theme switch while its screen is open).
 */
public enum DsInk {
	TEXT,
	TEXT_2,
	TEXT_3,
	TEXT_4,
	ACCENT_TEXT,
	ACCENT_INK,
	DANGER,
	WARNING,
	SUCCESS,
	MERIT;

	/** The colour now. */
	public int argb() {
		return switch (this) {
			case TEXT -> DsTheme.TEXT;
			case TEXT_2 -> DsTheme.TEXT_2;
			case TEXT_3 -> DsTheme.TEXT_3;
			case TEXT_4 -> DsTheme.TEXT_4;
			case ACCENT_TEXT -> DsTheme.ACCENT_TEXT;
			case ACCENT_INK -> DsTheme.ACCENT_INK;
			case DANGER -> DsTheme.DANGER;
			case WARNING -> DsTheme.WARNING;
			case SUCCESS -> DsTheme.SUCCESS;
			case MERIT -> DsTheme.MERIT;
		};
	}
}
