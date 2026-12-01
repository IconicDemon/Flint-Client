package com.flintclient.legacy.ui;

/**
 * Where the dev-only QA tour mod (qa/legacy189, never shipped) listens to the HUD's crosshair draws (GameGuiMixin). Its
 * hooks live in that mod's jar, not in this runtime; with no QA mod loaded nothing is set and the HUD does nothing extra.
 */
public final class QaCrosshair {
	private QaCrosshair() {
	}

	/** What the QA mod does around the crosshair draw. */
	public interface Listener {
		/** Just before the crosshair would be drawn ({@code shown}: Minecraft would draw it). */
		void beforeDraw(boolean shown);

		/** Right after Minecraft's crosshair is drawn ({@code end} false), and at the end of the HUD ({@code end} true). */
		void afterDraw(boolean end);
	}

	/** Set by the QA mod; null in play. */
	public static volatile Listener listener;
}
