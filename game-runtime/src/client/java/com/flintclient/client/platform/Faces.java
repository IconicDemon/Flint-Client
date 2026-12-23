package com.flintclient.client.platform;

import com.flintclient.client.module.account.AccountSkin;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.world.entity.player.PlayerSkin;

/**
 * The players the menus show: the signed-in player (the header: their name, id and face) and other players by UUID (the
 * Friends screen), each as their skin's face with its hat layer. Platform class (see {@link Clock}).
 */
public final class Faces {
	private Faces() {
	}

	/** The signed-in player's name. */
	public static String ownName() {
		return AccountSkin.username();
	}

	/** The signed-in player's UUID, 32 lowercase hex digits. */
	public static String ownId() {
		return com.flintclient.client.module.account.AccountSwitcher.currentId();
	}

	/** The signed-in player's face, {@code size} pixels square at ({@code x}, {@code y}) in the frame's pixel space. */
	public static void own(Frame frame, int x, int y, int size) {
		own(frame, x, y, size, -1);
	}

	/** {@link #own(Frame, int, int, int)} tinted by {@code argb} (its alpha fades the face: a scroll view's edge, a fading card). */
	public static void own(Frame frame, int x, int y, int size, int argb) {
		// A face fades with its layer (its tint's alpha times the layer's, Frame.fadeTint) on top of the caller's own fading.
		if (Frame.silent() || Frame.reveal() <= 0.01F) {
			return;
		}
		face(frame, AccountSkin.current(), x, y, size, Frame.fadeTint(argb));
	}

	/**
	 * Another player's face by UUID (either spelling), looked up as Minecraft looks up any player's skin; their default skin's
	 * until it has loaded.
	 */
	public static void of(Frame frame, String uuid, int x, int y, int size) {
		of(frame, uuid, x, y, size, -1);
	}

	/** {@link #of(Frame, String, int, int, int)} tinted by {@code argb} (its alpha fades the face). */
	public static void of(Frame frame, String uuid, int x, int y, int size, int argb) {
		if (Frame.silent() || Frame.reveal() <= 0.01F) {
			return;
		}
		face(frame, AccountSkin.of(uuid), x, y, size, Frame.fadeTint(argb));
	}

	/** A face with its hat layer, tinted by {@code argb} (-1: as it is). Each line's rules draw it their way. */
	private static void face(Frame frame, PlayerSkin skin, int x, int y, int size, int argb) {
		PlayerFaceExtractor.extractRenderState(frame.graphics(), skin, x, y, size, argb);
	}
}
