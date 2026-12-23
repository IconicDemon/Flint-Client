package com.flintclient.legacy.ui;

import org.jspecify.annotations.Nullable;

/**
 * Minecraft 1.8.9's pause menu with Flint's strip of actions on it ({@code mixin.GameMenuScreenMixin}): where the strip is, for
 * what else draws on the menu to keep clear of it (the watermark, {@code legacy.Watermark189}).
 */
public interface PauseStripHolder {
	/** The strip's box in GUI units ({x, y, w, h}), or null while it isn't shown. */
	int @Nullable [] flint$stripBox();
}
