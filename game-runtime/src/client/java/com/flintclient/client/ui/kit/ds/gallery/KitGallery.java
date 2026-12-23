package com.flintclient.client.ui.kit.ds.gallery;

import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.ui.kit.ds.DsTheme;
import org.jspecify.annotations.Nullable;

/**
 * The kit gallery's switches for developers and QA tours (each a static method a tour can {@code call}). Everything here does
 * nothing unless the game was started with {@code -Dflint.kitGallery=true}: players never see the gallery.
 */
public final class KitGallery {
	/** The gallery's system property. */
	public static final boolean ENABLED = Boolean.getBoolean("flint.kitGallery");
	static @Nullable KitGalleryScreen current;

	private KitGallery() {
	}

	/** Opens the gallery in the theme {@code themeId} (an app theme id or a menu look id; "current" keeps the theme). */
	public static String open(String themeId) {
		if (!ENABLED) {
			return "off (start with -Dflint.kitGallery=true)";
		}
		if (!"current".equals(themeId)) {
			DsTheme.use(themeId);
		}
		KitGalleryScreen screen = new KitGalleryScreen();
		current = screen;
		MenuHost.show(screen);
		return "open " + DsTheme.id();
	}

	/** Shows the gallery's page {@code index} (0 Controls, 1 Fields, 2 Surfaces, 3 Feedback, 4 Type and icons). */
	public static String page(int index) {
		KitGalleryScreen screen = current;
		if (!ENABLED || screen == null) {
			return "no gallery";
		}
		screen.showPage(index);
		return "page " + index;
	}

	/** Switches the theme while the gallery is open. */
	public static String theme(String themeId) {
		if (!ENABLED) {
			return "off";
		}
		DsTheme.use(themeId);
		return DsTheme.id();
	}

	/** Scrolls the gallery's page to {@code units} from the top (instantly, for captures). */
	public static String scroll(int units) {
		KitGalleryScreen screen = current;
		if (!ENABLED || screen == null) {
			return "no gallery";
		}
		screen.scrollTo(units);
		return "scrolled " + units;
	}

	/** Opens the sample dialog, sheet or toast ("dialog", "danger", "sheet", "toast", "popover"). */
	public static String overlay(String which) {
		KitGalleryScreen screen = current;
		if (!ENABLED || screen == null) {
			return "no gallery";
		}
		return screen.overlay(which);
	}
}
