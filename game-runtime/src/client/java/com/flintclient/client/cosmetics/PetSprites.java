package com.flintclient.client.cosmetics;

import com.flintclient.client.platform.Frame;
import com.flintclient.client.platform.Texture;
import java.util.IdentityHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * How every line's 3D renderer draws a pet (or any 3D cosmetic) on its own in a screen, for {@link PetPreview}: the model's
 * idle loop rendered off the game's thread into one atlas at the box's own pixel size ({@link ModelCosmetics#motion},
 * {@link ModelThumbnails#motion}: nearest sampling, crisp), one cell a frame by the wall clock, so drawing it costs one textured
 * quad and nothing is uploaded while it plays. The side it is seen from is rounded to {@link #YAW_STEP} degrees, each side a loop
 * of its own; while a new side is being made, the nearest one made before keeps playing (a preview player turned by the mouse
 * never blinks). Render thread; platform-free (only {@link Frame} and {@link Texture}, which every line has).
 */
public final class PetSprites {
	/** Cells are made in steps of this many pixels (a box resized by a pixel or two reuses its frames). */
	static final int CELL_STEP = 16;
	static final int MIN_CELL = 48;
	static final int MAX_CELL = 320;
	/** The side a model is seen from is rounded to this many degrees. */
	static final int YAW_STEP = 15;
	/** The atlas each model last drew (by its identity): drawn while another side or size is being made. */
	private static final Map<ModelItem, ModelCosmetics.Thumb<Texture>> LAST = new IdentityHashMap<>();

	private PetSprites() {
	}

	/** The cell size a box of {@code w × h} pixels is drawn from. */
	static int cell(int w, int h) {
		int side = Math.min(w, h);
		int c = (side + CELL_STEP - 1) / CELL_STEP * CELL_STEP;
		return Math.max(MIN_CELL, Math.min(MAX_CELL, c));
	}

	/** {@code yaw} rounded to {@link #YAW_STEP} degrees, in [0, 360). */
	static int yaw(float yaw) {
		int y = Math.round(yaw / YAW_STEP) * YAW_STEP;
		return Math.floorMod(y, 360);
	}

	/**
	 * Draws {@code item}'s animated preview from {@code s}'s models, fitted and centred in the box ({@code x}, {@code y},
	 * {@code w}, {@code h}) of {@code frame}, its feet on the box's bottom edge, at {@code millis} (the wall clock; 0: its first
	 * frame, held). False until the first of its atlases is up. Render thread.
	 */
	public static boolean draw(ModelCosmetics<Texture> s, @Nullable ModelItem item, Frame frame, int x, int y, int w, int h, float yaw,
		long millis) {
		if (item == null || item.geometry() == null || w <= 0 || h <= 0) {
			return false;
		}
		int cell = cell(w, h);
		ModelCosmetics.Thumb<Texture> t = s.motion(item, cell, yaw(yaw));
		if (t.state() != ModelCosmetics.UPLOADED || t.texture == null) {
			ModelCosmetics.Thumb<Texture> last = LAST.get(item);
			if (last == null || last.state() != ModelCosmetics.UPLOADED || last.texture == null) {
				return false;
			}
			t = last;
		} else {
			if (LAST.size() > 64) {
				LAST.clear();
			}
			LAST.put(item, t);
		}
		Texture texture = t.texture;
		if (texture == null) {
			return false;
		}
		int side = Math.min(w, h);
		int c = t.cellAt(millis);
		int size = t.size;
		frame.blit(texture, x + (w - side) / 2, y + h - side, (c % t.columns) * size, (c / t.columns) * size, side, side, size, size,
			t.atlasWidth(), t.atlasHeight(), -1);
		return true;
	}
}
