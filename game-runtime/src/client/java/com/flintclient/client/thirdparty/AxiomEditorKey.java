package com.flintclient.client.thirdparty;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/**
 * Right Shift is Axiom's key for its Editor (Axiom's own default: "Press Right-Shift to enter the Editor Mode") as well as
 * Flint's menu key. Without Flint, Right Shift in a world is Axiom's alone; with Flint, Flint's menu opened instead and
 * Axiom's Editor never came up (QA 12-16, 26.4: vanilla Fabric shows the Editor's viewport, Flint its HUD page).
 *
 * <p>With Axiom in the game and Flint's menu on that same key, the key is Axiom's in every world and every game mode, exactly
 * as without Flint: vanilla Fabric opens the Editor with it in creative and in survival, and closes it with it again (QA 12-17
 * 8:09 AM, 26.4). A creative-only rule left Flint's menu opening when the press closed the Editor and in survival (QA 8:08 AM).
 * On the title screen Right Shift still opens Flint's menu, and the pause menu's Flint Settings opens it in a world. Moving
 * Flint's menu to another key in Controls ends the sharing. Game thread.
 */
public final class AxiomEditorKey {
	/** Axiom's Editor key by its own default. */
	private static final String RIGHT_SHIFT = "key.keyboard.right.shift";
	private static final boolean AXIOM = FabricLoader.getInstance().isModLoaded("axiom");

	private AxiomEditorKey() {
	}

	/** Whether a press of Flint's menu key {@code menu} is Axiom's right now (Flint's menu then stays closed). */
	public static boolean takes(KeyMapping menu) {
		if (!AXIOM) {
			return false;
		}
		try {
			Minecraft mc = Minecraft.getInstance();
			return mc.level != null && mc.player != null && RIGHT_SHIFT.equals(menu.saveString());
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}
}
