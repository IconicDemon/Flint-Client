package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.SkinVoxels;
import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import org.jspecify.annotations.Nullable;

/**
 * 3D Skins on 1.8.9, as on every line (26.3's {@code Mc263Skins}; the geometry is the shared {@link SkinVoxels}): each pixel of a
 * skin's outer layer (hat, jacket, sleeves, trousers) becomes a small box standing out of the body; see-through pixels stay
 * empty. The same settings and defaults. Players beyond the detail distance, invisible ones and small pictures in menus keep
 * Minecraft's flat layers; a hat under a worn head or pumpkin stays flat. Your sleeves in first person take the first-person
 * voxel size. The meshes are built once per skin and settings, each into one OpenGL display list that the layer's part calls
 * in place of its flat box ({@link Skins3dRender}), so a 3D player costs six list calls a frame, as the flat one does.
 */
public final class Skins3d extends Module {
	/** Below this many screen pixels to a skin pixel (a small picture in a menu) the side faces can't be seen (as on 26.3). */
	public static final float GUI_FLAT_BELOW = 2.0F;

	public final Setting.Bool hat = bool(VisualMods.Skins3d.HAT);
	public final Setting.Bool jacket = bool(VisualMods.Skins3d.JACKET);
	public final Setting.Bool leftSleeve = bool(VisualMods.Skins3d.LEFT_SLEEVE);
	public final Setting.Bool rightSleeve = bool(VisualMods.Skins3d.RIGHT_SLEEVE);
	public final Setting.Bool leftPants = bool(VisualMods.Skins3d.LEFT_PANTS);
	public final Setting.Bool rightPants = bool(VisualMods.Skins3d.RIGHT_PANTS);
	public final Setting.Decimal voxel = decimal(VisualMods.Skins3d.VOXEL, 1000, "");
	public final Setting.Decimal head = decimal(VisualMods.Skins3d.HEAD, 1000, "");
	public final Setting.Decimal torso = decimal(VisualMods.Skins3d.TORSO, 1000, "");
	public final Setting.Decimal firstPerson = decimal(VisualMods.Skins3d.FIRST_PERSON, 1000, "");
	public final Setting.Int distance = integer(VisualMods.Skins3d.DISTANCE);
	public final Setting.Bool others = bool(VisualMods.Skins3d.OTHERS);
	public final Setting.Bool heads = bool(VisualMods.Skins3d.HEADS);
	public final Setting.Bool skullItems = bool(VisualMods.Skins3d.SKULL_ITEMS);
	public final Setting.Decimal skull = decimal(VisualMods.Skins3d.SKULL, 1000, "");

	public Skins3d() {
		super(VisualMods.Skins3d.ID, "3d_skins");
	}

	@Override
	protected void onDisable() {
		Skins3dRender.release();
	}

	/**
	 * Whether a player model is drawn in 3D: yours, or another's when Show others is on; never an invisible one; in a menu
	 * picture ({@code guiTexel} screen pixels to a skin pixel, -1 outside one) only when its pixels are big enough; in the world
	 * within {@code distance} blocks ({@code distanceSq}: the squared distance to the camera).
	 */
	public static boolean threeD(boolean mine, boolean others, boolean invisible, float guiTexel, double distanceSq, int distance) {
		if (!mine && !others || invisible) {
			return false;
		}
		if (guiTexel >= 0) {
			return guiTexel >= GUI_FLAT_BELOW;
		}
		return distanceSq <= (double) distance * distance;
	}

	/**
	 * A skin's alpha (64 by 64, row by row) from its ARGB pixels, or null when it isn't 64 by 64 (not ready yet, or not a skin:
	 * 1.8.9 turns an old 64 by 32 skin into a 64 by 64 one whose new layer areas are clear, so only its hat stands out).
	 */
	public static int @Nullable [] alpha(int[] argb, int width, int height) {
		if (width != 64 || height != 64 || argb.length < 64 * 64) {
			return null;
		}
		int[] alpha = new int[64 * 64];
		for (int i = 0; i < alpha.length; i++) {
			alpha[i] = argb[i] >>> 24;
		}
		return alpha;
	}

	/** How far (pixels) a 3D jacket at voxel size {@code voxel} stands out of the back, so a cape can hang clear of it. */
	public static float jacketDepth(float voxel) {
		return 2 * (Math.max(SkinVoxels.MIN_SCALE, voxel) - 1);
	}
}
