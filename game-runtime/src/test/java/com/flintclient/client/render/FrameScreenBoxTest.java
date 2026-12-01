package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import com.flintclient.client.platform.Frame;
import org.joml.Matrix3x2f;
import org.junit.jupiter.api.Test;

/**
 * Frame.screenBox: a box in the canvas's pixels, as the pose places it on the screen in GUI units. The Discord card's player
 * (Minecraft draws it apart from the pose) is given this box; it had been given the box's own pixels over the GUI scale, so a
 * card drawn at another size (drawn at its own origin under a moved pose) put the player in the top-left corner.
 */
class FrameScreenBoxTest {
	@Test
	void theCanvasAloneIsItsPixelsOverTheGuiScale() {
		Matrix3x2f pose = new Matrix3x2f().scale(1.0F / 3, 1.0F / 3);
		int[] box = new int[4];
		Frame.screenBox(pose, 300, 600, 90, 150, box);
		assertArrayEquals(new int[] {100, 200, 130, 250}, box);
	}

	@Test
	void aPartDrawnAtAnotherSizeIsWhereItsPoseMovesIt() {
		// A card at (1500, 900) pixels drawn at its own origin (FlintButton.paintScaled: pushOffset), GUI scale 2.
		Matrix3x2f pose = new Matrix3x2f().scale(0.5F, 0.5F).translate(1500, 900);
		int[] box = new int[4];
		Frame.screenBox(pose, 10, -20, 60, 120, box);
		assertArrayEquals(new int[] {755, 440, 785, 500}, box);
	}

	@Test
	void aZoomScalesTheBoxAboutItsCentre() {
		// The blend between the menus: zoomed 1.1 about (1000, 500) pixels, GUI scale 1.
		Matrix3x2f pose = new Matrix3x2f().translate(1000, 500).scale(1.1F, 1.1F).translate(-1000, -500);
		int[] box = new int[4];
		Frame.screenBox(pose, 900, 400, 200, 200, box);
		assertArrayEquals(new int[] {890, 390, 1110, 610}, box);
	}
}
