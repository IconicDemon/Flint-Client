package com.flintclient.client.backdrop.live;

/**
 * The game's own title panorama (its six cube pictures, read from the running game at run time: nothing of Minecraft's is
 * shipped in Flint) laid out as {@link LivePano}'s four side faces, so the turning view's mesh draws it like Flint Live's own
 * faces. It is what the title shows on a first launch while Flint Live's scene is still being built (a slow machine), never
 * an empty title; Live fades in over it once its first picture is ready.
 *
 * <p>The game's cube, as its title draws it: picture 0 in front, 1 to the right, 2 behind, 3 to the left, 4 above (its bottom
 * edge on the front's top), 5 below (its top edge on the front's bottom), each seen from inside the cube upright. Face k of the
 * layout looks at picture k (the title view's yaw + 90 k); the rows above and below 45 degrees and the guard band come from the
 * neighbouring pictures, so there are no seams. Pure: no Minecraft classes.
 */
public final class GamePanorama {
	private GamePanorama() {
	}

	/** The face size for the game's pictures {@code side} pixels across: about one face texel per picture pixel, 512 to 1024. */
	public static int faceSize(int side) {
		return side <= 384 ? 512 : side <= 768 ? 768 : 1024;
	}

	/**
	 * The four faces (ARGB, {@link LivePano#textureWidth} × {@link LivePano#textureHeight} of {@code n}) from the six pictures
	 * {@code cube[0..5]}, each {@code side × side} ARGB, sampled bilinearly. {@code row} rows of each face are made per call of
	 * {@code yield} (null: none), so a worker can stay polite.
	 */
	public static int[][] faces(int[][] cube, int side, int n) {
		int tw = LivePano.textureWidth(n);
		int th = LivePano.textureHeight(n);
		int[][] out = new int[4][];
		double half = n * 0.5;
		for (int k = 0; k < 4; k++) {
			int[] face = new int[tw * th];
			// Face k looks at picture k: in the cube's own frame (front -z, right +x, up +y) its forward and right.
			double fx = k == 1 ? 1 : k == 3 ? -1 : 0;
			double fz = k == 0 ? -1 : k == 2 ? 1 : 0;
			double rx = -fz;
			double rz = fx;
			for (int y = 0; y < th; y++) {
				double sy = (th * 0.5 - (y + 0.5)) / half;
				for (int x = 0; x < tw; x++) {
					double sx = ((x + 0.5) - tw * 0.5) / half;
					face[y * tw + x] = sample(cube, side, fx + sx * rx, sy, fz + sx * rz);
				}
			}
			out[k] = face;
		}
		return out;
	}

	/** The cube's colour in direction (x, y, z) of its own frame (front -z, right +x, up +y). */
	static int sample(int[][] cube, int side, double x, double y, double z) {
		double ax = Math.abs(x);
		double ay = Math.abs(y);
		double az = Math.abs(z);
		int face;
		double u;
		double v;
		if (az >= ax && az >= ay) {
			if (z < 0) {
				face = 0;
				u = x / az;
			} else {
				face = 2;
				u = -x / az;
			}
			v = -y / az;
		} else if (ax >= ay) {
			if (x > 0) {
				face = 1;
				u = z / ax;
			} else {
				face = 3;
				u = -z / ax;
			}
			v = -y / ax;
		} else if (y > 0) {
			face = 4;
			u = x / ay;
			v = -z / ay;
		} else {
			face = 5;
			u = x / ay;
			v = z / ay;
		}
		// u, v in -1..1 across the picture (left to right, top to bottom): its pixels' middles.
		double px = (u + 1) * 0.5 * side - 0.5;
		double py = (v + 1) * 0.5 * side - 0.5;
		return bilinear(cube[face], side, px, py);
	}

	private static int bilinear(int[] px, int side, double x, double y) {
		int x0 = (int) Math.floor(x);
		int y0 = (int) Math.floor(y);
		double ax = x - x0;
		double ay = y - y0;
		int xa = Math.max(0, Math.min(side - 1, x0));
		int xb = Math.max(0, Math.min(side - 1, x0 + 1));
		int ya = Math.max(0, Math.min(side - 1, y0));
		int yb = Math.max(0, Math.min(side - 1, y0 + 1));
		int p00 = px[ya * side + xa];
		int p10 = px[ya * side + xb];
		int p01 = px[yb * side + xa];
		int p11 = px[yb * side + xb];
		int out = 0xFF000000;
		for (int s = 0; s <= 16; s += 8) {
			double top = ((p00 >> s) & 255) * (1 - ax) + ((p10 >> s) & 255) * ax;
			double bot = ((p01 >> s) & 255) * (1 - ax) + ((p11 >> s) & 255) * ax;
			out |= ((int) Math.round(top * (1 - ay) + bot * ay) & 255) << s;
		}
		return out;
	}
}
