package com.flintclient.client.ui.screen;

/**
 * Which of Flint's main menus a launch shows (1.9.1 New vs Old, {@code ui.look.title}): the 1.0.9 menu ({@link FlintTitleScreen},
 * New UI, the default) or the 1.0.8 one ({@link FlintTitleScreenOld}, Old UI). The Old UI's menu falls back to the New UI's should
 * it not fit this Minecraft. Platform-free; tests use it.
 */
public final class TitleLook {
	private TitleLook() {
	}

	/** Whether the Old UI's menu is shown: the player picked it for this launch and it runs on this Minecraft. */
	public static boolean showsOld(boolean oldPicked, boolean oldFits) {
		return oldPicked && oldFits;
	}
}
