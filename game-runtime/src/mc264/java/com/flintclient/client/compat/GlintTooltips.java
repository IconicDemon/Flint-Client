package com.flintclient.client.compat;

/**
 * 26.4's slot tooltips are {@code Tooltip} objects a slot widget builds again each frame it shows one, right before handing
 * it to the graphics ({@code SlotWidget.updateTooltip}; an item display widget likewise): Glint styles the tooltips built
 * there, the ones 26.3's container screen drew for the hovered slot. Others (built once, ahead, by a screen) are left alone,
 * since Glint's icons are placed for the tooltip whose lines it saw last. Render thread only.
 */
public final class GlintTooltips {
	private static int building;

	private GlintTooltips() {
	}

	/** A slot or item widget starts building the tooltip it shows this frame. */
	public static void begin() {
		building++;
	}

	public static void end() {
		if (building > 0) {
			building--;
		}
	}

	/** Whether the item tooltip being built now is one a widget shows this frame. */
	public static boolean building() {
		return building > 0;
	}
}
