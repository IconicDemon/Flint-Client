package com.flintclient.legacy.mods;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.feature.SkinVoxels;
import org.junit.jupiter.api.Test;

/** 3D Skins on 1.8.9: which players are drawn in 3D (the same rules as 26.3's), and which skins can be read. */
class Skins3dTest {
	@Test
	void yoursAndOthersWithinTheDetailDistanceAre3d() {
		assertTrue(Skins3d.threeD(true, false, false, -1, 0, 14));
		assertTrue(Skins3d.threeD(false, true, false, -1, 14 * 14, 14));
		assertFalse(Skins3d.threeD(false, false, false, -1, 1, 14), "others off: only you");
		assertFalse(Skins3d.threeD(false, true, false, -1, 14 * 14 + 1, 14), "beyond the detail distance: flat");
		assertFalse(Skins3d.threeD(true, true, true, -1, 0, 14), "invisible: flat");
	}

	@Test
	void menuPicturesAre3dOnlyWhenTheirPixelsAreBigEnough() {
		// The inventory's picture is 30 GUI units to a block: 1.875 screen pixels to a skin pixel at GUI scale 1, 3.75 at 2.
		assertFalse(Skins3d.threeD(true, true, false, 30 / 16F, 0, 14));
		assertTrue(Skins3d.threeD(true, true, false, 60 / 16F, 0, 14));
		// The distance doesn't apply to a picture.
		assertTrue(Skins3d.threeD(true, true, false, 60 / 16F, 1e9, 4));
	}

	@Test
	void onlyA64By64SkinIsRead() {
		assertNull(Skins3d.alpha(new int[64 * 32], 64, 32));
		assertNull(Skins3d.alpha(new int[128 * 128], 128, 128));
		int[] argb = new int[64 * 64];
		argb[5] = 0x80123456;
		int[] alpha = Skins3d.alpha(argb, 64, 64);
		assertEquals(0x80, alpha[5]);
		assertEquals(0, alpha[6]);
	}

	@Test
	void anOldSkinMadeSquareHasOnlyA3dHat() {
		// 1.8.9 turns a 64 by 32 skin into a 64 by 64 one: its top half as it was (the hat at 32,0 to 64,16), the new layer areas clear.
		int[] argb = new int[64 * 64];
		for (int y = 0; y < 16; y++) {
			for (int x = 32; x < 64; x++) {
				argb[y * 64 + x] = 0xFF00FF00;
			}
		}
		int[] alpha = Skins3d.alpha(argb, 64, 64);
		SkinVoxels.Alpha at = (x, y) -> x >= 0 && y >= 0 && x < 64 && y < 64 ? alpha[y * 64 + x] : 0;
		assertTrue(SkinVoxels.build(SkinVoxels.HAT, at, 1.18F).quads() > 0);
		assertEquals(0, SkinVoxels.build(SkinVoxels.JACKET, at, 1.15F).quads());
		assertEquals(0, SkinVoxels.build(SkinVoxels.LEFT_SLEEVE, at, 1.15F).quads());
		assertEquals(0, SkinVoxels.build(SkinVoxels.RIGHT_PANTS, at, 1.15F).quads());
	}

	@Test
	void theJacketDepthFollowsTheVoxelSize() {
		assertEquals(0.3F, Skins3d.jacketDepth(1.15F), 1e-4F);
		assertEquals(2 * (SkinVoxels.MIN_SCALE - 1), Skins3d.jacketDepth(1.001F), 1e-6F);
	}
}
