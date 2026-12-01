package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;

/**
 * 2D Items on 1.8.9 (FlatDrop's look; Flint's own code): dropped items as their flat icon with no thickness, upright and turned to
 * face you (Sprite) or keeping Minecraft's spin (Flat); block-shaped items keep their 3D model when asked; a stack as one sprite.
 * Items in hands, inventories and item frames are unchanged.
 */
public final class Items2d extends Module {
	public final Setting.Choice renderAs = option(VisualMods.Items2d.RENDER_AS);
	public final Setting.Bool blocks3d = bool(VisualMods.Items2d.BLOCKS_3D);
	public final Setting.Bool oneSprite = bool(VisualMods.Items2d.ONE_SPRITE);

	public Items2d() {
		super(VisualMods.Items2d.ID, "2d_items");
	}

	/** Whether a dropped item whose model is 3D ({@code gui3d}) is drawn flat. */
	public boolean flat(boolean gui3d) {
		return enabled() && !(gui3d && blocks3d.on());
	}

	/** Whether flat items face the camera (Sprite) rather than spin. */
	public boolean sprite() {
		return renderAs.index() == 0;
	}
}
