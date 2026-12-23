package com.flintclient.client.control.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.platform.FullscreenMode.DesktopSource;
import com.flintclient.client.control.platform.FullscreenMode.Kind;
import com.flintclient.client.control.platform.FullscreenMode.SpaceStep;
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
	void onlyWindowsGetsFlintsOwnBorderlessWindow() {
		assertTrue(FullscreenMode.ownWindow("Windows 11"));
		assertTrue(FullscreenMode.ownWindow("Windows 10"));
		assertFalse(FullscreenMode.ownWindow("Linux"), "Linux: the window manager's fullscreen (Mutter/KWin keep an undecorated screen-sized window fullscreen)");
		assertFalse(FullscreenMode.ownWindow("Mac OS X"), "macOS: the system's fullscreen, over the menu bar and the Dock");
		assertFalse(FullscreenMode.ownWindow("FreeBSD"));
	}

	@Test
	void onlyMacMinimisesTheSystemsFullscreenOnFocusLoss() {
		assertFalse(FullscreenMode.minimiseOnFocusLoss("Linux"), "Alt+Tab leaves the game fullscreen behind the other window");
		assertTrue(FullscreenMode.minimiseOnFocusLoss("Mac OS X"), "GLFW keeps a fullscreen window above the menu bar on macOS");
		assertFalse(FullscreenMode.minimiseOnFocusLoss("Windows 11"));
	}

	@Test
	void onlyMacGetsTheSystemsFullScreenSpace() {
		assertTrue(FullscreenMode.fullscreenSpace("Mac OS X"), "GLFW's monitor fullscreen switches a Retina panel to a non-Retina mode");
		assertTrue(FullscreenMode.fullscreenSpace("Darwin"));
		assertFalse(FullscreenMode.fullscreenSpace("Linux"));
		assertFalse(FullscreenMode.fullscreenSpace("Windows 11"));
	}

	@Test
	void linuxAsksForTheWindowedSizeAgainAfterFullscreen() {
		assertTrue(FullscreenMode.askWindowedAgain("Linux"), "GNOME puts back its own record of the window, a title bar shorter");
		assertTrue(FullscreenMode.askWindowedAgain("FreeBSD"));
		assertFalse(FullscreenMode.askWindowedAgain("Windows 11"));
		assertFalse(FullscreenMode.askWindowedAgain("Mac OS X"));
	}

	@Test
	void theDesktopModeIsNeverReadFromAnExclusiveWindow() {
		assertEquals(DesktopSource.LIVE, FullscreenMode.desktopSource(false, false), "windowed or borderless: GLFW's mode is the desktop's");
		assertEquals(DesktopSource.LIVE, FullscreenMode.desktopSource(false, true));
		assertEquals(DesktopSource.KEPT, FullscreenMode.desktopSource(true, true), "exclusive: the mode kept from before");
		assertEquals(DesktopSource.MINECRAFTS_RECORD, FullscreenMode.desktopSource(true, false),
			"started in fullscreen (exclusive at creation): Minecraft's record of the monitor");
	}

	// FullscreenMode.spaceStep(later, timeUp, inSpace, fullscreen, focused, askedAgain)

	@Test
	void aSpaceTakenIsDoneOnceItsTimeIsUp() {
		assertEquals(SpaceStep.WAIT, FullscreenMode.spaceStep(false, false, false, true, true, false), "macOS still sliding the window in");
		assertEquals(SpaceStep.WAIT, FullscreenMode.spaceStep(false, false, true, true, true, false), "in it, but judged when the time is up");
		assertEquals(SpaceStep.DONE, FullscreenMode.spaceStep(false, true, true, true, true, false));
	}

	@Test
	void aSpaceNotTakenWithTheGameInFrontIsAskedOnceMoreThenFallsBackToMinecraftsFullscreen() {
		assertEquals(SpaceStep.ASK_AGAIN, FullscreenMode.spaceStep(false, true, false, true, true, false), "a request lost at start");
		assertEquals(SpaceStep.REFUSED, FullscreenMode.spaceStep(false, true, false, true, true, true), "F11 never does nothing");
	}

	@Test
	void aSpaceNotTakenInTheBackgroundIsAskedAgainOnceTheGameIsInFront() {
		assertEquals(SpaceStep.LATER, FullscreenMode.spaceStep(false, true, false, true, false, false), "the screen locked, or another app in front");
		assertEquals(SpaceStep.WAIT, FullscreenMode.spaceStep(true, false, false, true, false, false), "still in the background");
		assertEquals(SpaceStep.ASK_AGAIN, FullscreenMode.spaceStep(true, false, false, true, true, false), "in front now");
		assertEquals(SpaceStep.DONE, FullscreenMode.spaceStep(false, true, true, true, true, true), "taken the second time");
	}

	@Test
	void aSpaceUndoneAtOnceInTheBackgroundIsAskedAgainToo() {
		// 26.2 on the owner's M2 with the screen locked: in the Space for a frame, then out again.
		assertEquals(SpaceStep.WAIT, FullscreenMode.spaceStep(false, false, true, true, false, false));
		assertEquals(SpaceStep.LATER, FullscreenMode.spaceStep(false, true, false, true, false, false));
	}

	@Test
	void startingInFullscreenInTheBackgroundGoesIntoTheSpaceOnceInFront() {
		// Made as a window, the Space asked at the first setMode while the game is still loading behind the launcher.
		assertEquals(SpaceStep.LATER, FullscreenMode.spaceStep(false, true, false, true, false, false));
		assertEquals(SpaceStep.ASK_AGAIN, FullscreenMode.spaceStep(true, false, false, true, true, false));
		assertEquals(SpaceStep.REFUSED, FullscreenMode.spaceStep(false, true, false, true, true, true), "in front, asked twice, still not taken");
	}

	@Test
	void windowedAgainOrPutInByThePlayerEndsTheWait() {
		assertEquals(SpaceStep.DONE, FullscreenMode.spaceStep(false, false, false, false, true, false), "F11 again before the time was up");
		assertEquals(SpaceStep.DONE, FullscreenMode.spaceStep(true, false, false, false, false, false), "windowed while waiting for the front");
		assertEquals(SpaceStep.DONE, FullscreenMode.spaceStep(true, false, true, true, true, false), "the green button clicked meanwhile");
	}

	@Test
	void exclusiveFullscreenIsKeptOnALowModeOnWindowsOnly() {
		assertTrue(FullscreenMode.holdExclusive("Windows 11"));
		assertFalse(FullscreenMode.holdExclusive("Linux"));
		assertFalse(FullscreenMode.holdExclusive("Mac OS X"));
	}

	@Test
	void anExclusiveWindowOffItsModeIsFittedBack() {
		assertFalse(FullscreenMode.exclusiveOff(0, 0, 1024, 576, 0, 0, 1024, 576), "exactly over the mode");
		assertFalse(FullscreenMode.exclusiveOff(2560, 0, 800, 600, 2560, 0, 800, 600), "a second monitor's mode");
		assertTrue(FullscreenMode.exclusiveOff(0, 0, 2560, 1440, 0, 0, 1024, 576), "still the desktop's size: one corner shows");
		assertTrue(FullscreenMode.exclusiveOff(0, 0, 1080, 660, 0, 0, 1024, 576), "held at a larger minimum");
		assertTrue(FullscreenMode.exclusiveOff(-8, -31, 1024, 576, 0, 0, 1024, 576), "moved off the monitor's corner");
		assertFalse(FullscreenMode.exclusiveOff(0, 0, 0, 0, 0, 0, 1024, 576), "unknown size: left alone");
		assertFalse(FullscreenMode.exclusiveOff(0, 0, 1024, 576, 0, 0, 0, 0), "unknown mode: left alone");
	}
}
