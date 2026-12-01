package com.flintclient.client.control.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.platform.FullscreenMode.DesktopSource;
import com.flintclient.client.control.platform.FullscreenMode.Kind;
import org.junit.jupiter.api.Test;

class FullscreenModeTest {
	@Test
	void currentIsTheScreensOwn() {
		assertTrue(FullscreenMode.borderless(true, false, 1920, 1080, 180, 2560, 1440, 200), "\"Current\" stays borderless");
	}

	@Test
	void theDesktopsOwnModePickedStaysBorderless() {
		assertTrue(FullscreenMode.borderless(true, true, 2560, 1440, 200, 2560, 1440, 200));
	}

	@Test
	void anotherResolutionOrRefreshIsRealFullscreen() {
		assertFalse(FullscreenMode.borderless(true, true, 1920, 1080, 180, 2560, 1440, 200), "another resolution");
		assertFalse(FullscreenMode.borderless(true, true, 2560, 1440, 144, 2560, 1440, 200), "the same resolution at another refresh rate");
	}

	@Test
	void borderlessOffIsAlwaysExclusive() {
		assertFalse(FullscreenMode.borderless(false, false, 2560, 1440, 200, 2560, 1440, 200));
		assertFalse(FullscreenMode.borderless(false, true, 1920, 1080, 180, 2560, 1440, 200));
	}

	@Test
	void kindFollowsMinecraftsFullscreenFlagFirst() {
		assertEquals(Kind.WINDOWED, FullscreenMode.kind(false, true, true, 1920, 1080, 180, 2560, 1440, 200), "windowed whatever is picked");
		assertEquals(Kind.WINDOWED, FullscreenMode.kind(false, false, false, 2560, 1440, 200, 2560, 1440, 200));
		assertEquals(Kind.BORDERLESS, FullscreenMode.kind(true, true, false, 2560, 1440, 200, 2560, 1440, 200), "F11 at Current");
		assertEquals(Kind.EXCLUSIVE, FullscreenMode.kind(true, true, true, 1920, 1080, 180, 2560, 1440, 200),
			"F11 after a mode was picked while windowed: that mode");
		assertEquals(Kind.EXCLUSIVE, FullscreenMode.kind(true, false, false, 2560, 1440, 200, 2560, 1440, 200),
			"switch off: Minecraft's exclusive at Current");
	}

	@Test
	void togglingTheSwitchWhileFullscreenReappliesOnlyWhenTheKindChanges() {
		// Borderless at Current, switch turned off: exclusive at the desktop's mode now.
		Kind applied = FullscreenMode.kind(true, true, false, 2560, 1440, 200, 2560, 1440, 200);
		assertTrue(FullscreenMode.reapply(applied, FullscreenMode.kind(true, false, false, 2560, 1440, 200, 2560, 1440, 200)));
		// Exclusive at Current (switch off), switch turned on: borderless again.
		assertTrue(FullscreenMode.reapply(Kind.EXCLUSIVE, FullscreenMode.kind(true, true, false, 2560, 1440, 200, 2560, 1440, 200)));
		// Exclusive at a picked 1920x1080: exclusive either way, so no needless display switch.
		assertFalse(FullscreenMode.reapply(Kind.EXCLUSIVE, FullscreenMode.kind(true, true, true, 1920, 1080, 180, 2560, 1440, 200)));
		assertFalse(FullscreenMode.reapply(Kind.EXCLUSIVE, FullscreenMode.kind(true, false, true, 1920, 1080, 180, 2560, 1440, 200)));
		// Windowed: nothing now, the next F11 decides.
		assertFalse(FullscreenMode.reapply(Kind.WINDOWED, Kind.BORDERLESS));
		assertFalse(FullscreenMode.reapply(Kind.BORDERLESS, Kind.WINDOWED));
		assertFalse(FullscreenMode.reapply(Kind.BORDERLESS, Kind.BORDERLESS));
	}

	@Test
	void theDesktopModeIsNeverReadFromAnExclusiveWindow() {
		assertEquals(DesktopSource.LIVE, FullscreenMode.desktopSource(false, false), "windowed or borderless: GLFW's mode is the desktop's");
		assertEquals(DesktopSource.LIVE, FullscreenMode.desktopSource(false, true));
		assertEquals(DesktopSource.KEPT, FullscreenMode.desktopSource(true, true), "exclusive: the mode kept from before");
		assertEquals(DesktopSource.MINECRAFTS_RECORD, FullscreenMode.desktopSource(true, false),
			"started in fullscreen (exclusive at creation): Minecraft's record of the monitor");
	}
}
