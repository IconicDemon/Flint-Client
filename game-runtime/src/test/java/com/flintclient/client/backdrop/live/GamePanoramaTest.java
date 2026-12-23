package com.flintclient.client.backdrop.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * The game's own title panorama laid out as the turning view's faces (what a first launch shows while Live's scene builds):
 * each face looks at the game's picture of its side, the rows above and below come from the top and bottom pictures the way
 * the game's cube joins them, and the faces meet without a seam.
 */
class GamePanoramaTest {
	private static final int SIDE = 64;

	/** Six pictures of one flat colour each (red channel = the picture's number x 40). */
	private static int[][] flatCube() {
		int[][] cube = new int[6][SIDE * SIDE];
		for (int k = 0; k < 6; k++) {
			java.util.Arrays.fill(cube[k], 0xFF000000 | (k * 40) << 16);
		}
		return cube;
	}

	private static int picture(int argb) {
		return ((argb >> 16) & 255) / 40;
	}

	@Test
	void faceSizesFollowThePictures() {
		assertEquals(512, GamePanorama.faceSize(256), "1.8.9's 256 px pictures");
		assertEquals(1024, GamePanorama.faceSize(1024), "the newer lines' 1024 px pictures");
		assertEquals(768, GamePanorama.faceSize(512));
	}

	@Test
	void eachFaceLooksAtItsSidesPictureWithTheTopAndBottomAboveAndBelow() {
		int n = 64;
		int tw = LivePano.textureWidth(n);
		int th = LivePano.textureHeight(n);
		int[][] faces = GamePanorama.faces(flatCube(), SIDE, n);
		for (int k = 0; k < 4; k++) {
			assertEquals(tw * th, faces[k].length);
			assertEquals(k, picture(faces[k][th / 2 * tw + tw / 2]), "face " + k + "'s middle is picture " + k);
			// The face is drawn 8 % taller than 90 degrees: its top rows look past 45 degrees up, into the top picture.
			assertEquals(4, picture(faces[k][tw / 2]), "face " + k + "'s top middle is the top picture");
			assertEquals(5, picture(faces[k][(th - 1) * tw + tw / 2]), "face " + k + "'s bottom middle is the bottom picture");
			// Its guard band (past 45 degrees sideways) is the neighbour's picture: the next to the right, the last to the left.
			assertEquals((k + 1) % 4, picture(faces[k][th / 2 * tw + tw - 1]), "face " + k + "'s right guard");
			assertEquals((k + 3) % 4, picture(faces[k][th / 2 * tw]), "face " + k + "'s left guard");
		}
	}

	/**
	 * A cube whose every pixel's colour encodes the direction it is seen in, under the game's layout (picture 0 in front, 1
	 * right, 2 behind, 3 left, 4 above with its bottom edge on the front, 5 below with its top edge on the front).
	 */
	private static int[][] directionCube() {
		int[][] cube = new int[6][SIDE * SIDE];
		for (int k = 0; k < 6; k++) {
			for (int y = 0; y < SIDE; y++) {
				for (int x = 0; x < SIDE; x++) {
					double u = (x + 0.5) / SIDE * 2 - 1;
					double v = (y + 0.5) / SIDE * 2 - 1;
					double[] d = switch (k) {
						case 0 -> new double[] {u, -v, -1};
						case 1 -> new double[] {1, -v, u};
						case 2 -> new double[] {-u, -v, 1};
						case 3 -> new double[] {-1, -v, -u};
						case 4 -> new double[] {u, 1, -v};
						default -> new double[] {u, -1, v};
					};
					cube[k][y * SIDE + x] = encode(d);
				}
			}
		}
		return cube;
	}

	/** A direction as a colour: its yaw's cosine (red) and sine (green), smooth all round, and its elevation (blue). */
	private static int encode(double[] d) {
		double yaw = Math.atan2(d[0], -d[2]);
		double up = Math.toDegrees(Math.atan2(d[1], Math.hypot(d[0], d[2])));
		int r = (int) Math.round(127.5 + 127 * Math.cos(yaw));
		int g = (int) Math.round(127.5 + 127 * Math.sin(yaw));
		int b = (int) Math.round((up + 90) / 180 * 255);
		return 0xFF000000 | r << 16 | g << 8 | b;
	}

	@Test
	void theFacesSeeEachDirectionWhereTheGamesCubeShowsIt() {
		int n = 96;
		int tw = LivePano.textureWidth(n);
		int th = LivePano.textureHeight(n);
		int[][] faces = GamePanorama.faces(directionCube(), SIDE, n);
		int worst = 0;
		for (int k = 0; k < 4; k++) {
			double yaw0 = Math.toRadians(90.0 * k);
			for (int y = 2; y < th - 2; y += 3) {
				for (int x = 2; x < tw - 2; x += 3) {
					double sx = ((x + 0.5) - tw * 0.5) / (n * 0.5);
					double sy = (th * 0.5 - (y + 0.5)) / (n * 0.5);
					// The face's forward and right at yaw 90 k (front -z, right +x).
					double fx = Math.sin(yaw0);
					double fz = -Math.cos(yaw0);
					double[] d = {fx + sx * Math.cos(yaw0), sy, fz + sx * Math.sin(yaw0)};
					int want = encode(d);
					int got = faces[k][y * tw + x];
					int dr = Math.abs(((want >> 16) & 255) - ((got >> 16) & 255));
					int dg = Math.abs(((want >> 8) & 255) - ((got >> 8) & 255));
					int db = Math.abs((want & 255) - (got & 255));
					worst = Math.max(worst, Math.max(dr, Math.max(dg, db)));
				}
			}
		}
		// Bilinear sampling of 64 px pictures: a few levels at most.
		assertTrue(worst <= 6, "every face pixel shows its own direction (worst " + worst + " of 255)");
	}

	@Test
	void neighbouringFacesMeetWithoutASeam() {
		int n = 96;
		int tw = LivePano.textureWidth(n);
		int th = LivePano.textureHeight(n);
		int[][] faces = GamePanorama.faces(directionCube(), SIDE, n);
		for (int k = 0; k < 4; k++) {
			int[] a = faces[k];
			int[] b = faces[(k + 1) % 4];
			for (int y = LivePano.GUARD; y < th - LivePano.GUARD; y += 7) {
				// Face k's last picture column (90 degrees right) is face k+1's first.
				int right = a[y * tw + LivePano.GUARD + n - 1];
				int left = b[y * tw + LivePano.GUARD];
				assertTrue(Math.abs((right & 255) - (left & 255)) <= 4, "faces " + k + "/" + (k + 1) + " row " + y);
			}
		}
	}
}
