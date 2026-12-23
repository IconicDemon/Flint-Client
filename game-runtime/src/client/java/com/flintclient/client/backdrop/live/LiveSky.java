package com.flintclient.client.backdrop.live;

/**
 * The scene's sky and its light, one model for the picture and the bake: Flint's dusk, the blue hour with the brand's ember low
 * on the horizon as a flat band (by height only: no sun, disc or halo), no moon (a clean sky), a cool key from high
 * behind the viewer, a low warm light from the horizon on what stands high, the first stars, and (with the season's snow) a
 * crisp cloud deck. No glow, bloom or haze. Colours are linear RGB.
 * Platform-free and pure.
 */
public final class LiveSky {
	/** Toward the moon (normalised): high, behind and to the right of the title camera. */
	public final float[] moon = norm(0.42F, 0.70F, 0.58F);
	/** Toward the moon's side of the horizon (normalised, flat): what the sky and fog lean toward (their glow terms are off). */
	public final float[] glow = norm(0.62F, 0.0F, -0.78F);
	/** A low light from that side: the ember horizon on what stands high. */
	public final float[] emberDir = norm(0.62F, 0.16F, -0.78F);
	/** What the ember horizon still lends the peaks facing it: light on faces, nothing in the air. */
	public float[] emberLight = {0.16F, 0.085F, 0.045F};
	/** Toward the moon seen in the sky (its light is the key above: a painter's moon, placed for the picture). */
	public final float[] moonDisc = norm(0.6092F, 0.3190F, -0.7260F);
	/** The drawn moon's dark part (only used when the game has no moon picture). */
	private final float[] moonShadow;
	private static final float MOON_COS = (float) Math.cos(Math.toRadians(1.55));
	private static final float MOON_EDGE = (float) (Math.cos(Math.toRadians(1.40)) - Math.cos(Math.toRadians(1.55)));

	/** The cool key from high behind the viewer: what's left of the day in the open sky. */
	public float[] moonLight = {0.065F, 0.070F, 0.092F};
	/** The open sky's light on an upward face (the rest of the sky light: every face gets it, shaded by its side as the game shades
	 * them, and less where the sky is hidden). Blue hour: a cool, even fill. */
	public float[] skyLight = {0.165F, 0.175F, 0.23F};
	/** Whether {@link #colour} draws the moon (the reflection does; the picture draws it after, texel-sharp, see moonTexels). */
	public volatile boolean moonInSky = true;
	/**
	 * Flint's dusk: a flat gradient by height only (the same all round, no sun, no disc, no halo). From the horizon up: the
	 * brand's ember, greyed (the #B45309 / #D97706 family), a thin dusty mauve, slate blue, then indigo overhead. Written as the
	 * colours the picture shows, turned into the light the tone curve maps to them.
	 */
	public final float[] ember = fromDisplay(0xA0684A);
	public final float[] mauve = fromDisplay(0x76606A);
	public float[] horizon = fromDisplay(0x4E5678);
	public float[] high = fromDisplay(0x384068);
	public float[] zenith = fromDisplay(0x262E56);
	public float[] glowColour = {0, 0, 0};
	/** How strongly the sky lights what it can see (the bake's ambient). */
	public float ambient = 0.55F;
	/** Air: light atmospheric perspective only (the range 150 blocks off keeps about 75% of its contrast), no mist. */
	public float fogDensity = 0.0019F;
	public float mist = 0;
	public float[] fogColour = fromDisplay(0x5A5A74);
	/** How much of the glow tints the fog toward it (off). */
	public float fogGlow = 0;
	/** A crisp cloud deck (the season's snow falls only from it): blocky cells on a plane, lit by the dusk from below. */
	public volatile boolean clouds;
	/** How far the cloud deck has drifted east, in blocks (a slow wind at rest; 0 in the stills kept on disk). */
	public volatile float cloudDrift;
	/** Whether the game's moon shows. Off at Flint's dusk: in the blue hour a clean sky reads better than a small grey square. */
	public volatile boolean moonShown;
	private static final float CLOUD_Y = 92.0F;
	private static final float CLOUD_CELL = 12.0F;
	/** The deck lit by the sunset below the horizon: its underside toward the glow, and its rims facing it. */
	private final float[] cloudWarm = fromDisplay(0x9C8088);
	private final float[] cloudRim = fromDisplay(0xBC9C98);

	/** The deck's cells within GRID of the origin, worked out once (the sky asks for them several times a pixel). */
	private static final int GRID = 640;
	private static volatile boolean[] grid;

	/** Whether deck cell (cx, cz) holds cloud: clumps of cells, about a third of the sky, fixed (fuller, the open sky between read as the shapes). */
	static boolean cloudAt(int cx, int cz) {
		boolean[] g = grid;
		if (g == null) {
			g = new boolean[4 * GRID * GRID];
			for (int z = -GRID; z < GRID; z++) {
				for (int x = -GRID; x < GRID; x++) {
					g[(z + GRID) * 2 * GRID + x + GRID] = cloudNoise(x, z);
				}
			}
			grid = g;
		}
		return cx >= -GRID && cx < GRID && cz >= -GRID && cz < GRID ? g[(cz + GRID) * 2 * GRID + cx + GRID] : cloudNoise(cx, cz);
	}

	private static boolean cloudNoise(int cx, int cz) {
		double n = noise(cx * 0.31, cz * 0.31) * 0.7 + noise(cx * 0.83 + 17, cz * 0.83 - 9) * 0.3;
		return n > 0.56;
	}

	private static double noise(double x, double z) {
		int x0 = (int) Math.floor(x);
		int z0 = (int) Math.floor(z);
		double tx = x - x0;
		double tz = z - z0;
		tx = tx * tx * (3 - 2 * tx);
		tz = tz * tz * (3 - 2 * tz);
		double a = hash(x0, z0);
		double b = hash(x0 + 1, z0);
		double c = hash(x0, z0 + 1);
		double d = hash(x0 + 1, z0 + 1);
		return a + (b - a) * tx + (c - a) * tz + (a - b - c + d) * tx * tz;
	}

	private static double hash(int x, int z) {
		int h = x * 374761393 + z * 668265263;
		h = (h ^ (h >>> 13)) * 1274126177;
		h ^= h >>> 16;
		return (h & 0xFFFF) / 65535.0;
	}

	/** The light (before exposure) that the picture's tone curve turns into {@code rgb} on screen. */
	static float[] fromDisplay(int rgb) {
		float[] out = new float[3];
		for (int c = 0; c < 3; c++) {
			float want = ((rgb >> (16 - 8 * c)) & 255) / 255.0F;
			float lo = 0;
			float hi = 8;
			for (int k = 0; k < 40; k++) {
				float mid = (lo + hi) * 0.5F;
				if (LiveRenderer.tone(mid) < want) {
					lo = mid;
				} else {
					hi = mid;
				}
			}
			out[c] = (lo + hi) * 0.5F / LiveRenderer.EXPOSURE;
		}
		return out;
	}

	/** The game's own moon picture (its full moon, read from the game like the blocks; null: none), drawn square, texel-sharp. */
	private int[] moonTex;
	private int moonSize;

	/** The game's moon texels (cropped to the disc, square, ARGB; null: none) and their side. */
	public int[] moonTexels() {
		return moonTex;
	}

	public int moonSide() {
		return moonSize;
	}
	private final float[] moonRight;
	private final float[] moonUp;
	/** The moon's half-width: the game draws a 32-texel tile 40 wide at a distance of 100 (0.7 degrees a texel). */
	private float moonHalf = 0.098F;

	public LiveSky() {
		// The moon picture's axes: level to the right, and up, as the sky is seen.
		float[] f = moonDisc;
		moonRight = norm(-f[2], 0, f[0]);
		moonUp = norm(moonRight[1] * f[2] - moonRight[2] * f[1], moonRight[2] * f[0] - moonRight[0] * f[2],
			moonRight[0] * f[1] - moonRight[1] * f[0]);
		// Away from the glow, across the disc: the shadow disc's centre 0.9 of a radius off.
		float gx = glow[0] - moonDisc[0] * dot(glow, moonDisc);
		float gy = glow[1] - moonDisc[1] * dot(glow, moonDisc);
		float gz = glow[2] - moonDisc[2] * dot(glow, moonDisc);
		// Toward the glow seen from the moon: mostly down and to the right.
		gy -= 0.6F;
		float gl = (float) Math.sqrt(gx * gx + gy * gy + gz * gz);
		float off = (float) Math.toRadians(1.55 * 0.62);
		moonShadow = norm(moonDisc[0] - gx / gl * off, moonDisc[1] - gy / gl * off, moonDisc[2] - gz / gl * off);
	}

	/**
	 * Takes the moon from the game: the waxing crescent (26.x keeps each phase in its own file; older versions keep all eight
	 * on one sheet, four by two). Without either the sky keeps its drawn crescent.
	 */
	public void moonFrom(LiveTextures t) {
		int[] px;
		int stride;
		int size;
		int ox = 0;
		int oy = 0;
		if (t.exists("environment/celestial/moon/full_moon")) {
			int id = t.id("environment/celestial/moon/full_moon");
			size = Math.min(t.width(id), t.height(id));
			stride = t.width(id);
			px = t.levels.get(id)[0];
		} else if (t.exists("environment/moon_phases")) {
			int id = t.id("environment/moon_phases");
			stride = t.width(id);
			size = stride / 4;
			if (t.height(id) < size * 2) {
				return;
			}
			// Phase 0, the full moon: column 0, row 0.
			ox = 0;
			oy = 0;
			px = t.levels.get(id)[0];
		} else {
			return;
		}
		int[] tile = new int[size * size];
		for (int y = 0; y < size; y++) {
			System.arraycopy(px, (oy + y) * stride + ox, tile, y * size, size);
		}
		// Only the moon itself: the square round its texels (the tile's empty part and faint wash left out).
		int x0 = size;
		int y0 = size;
		int x1 = -1;
		int y1 = -1;
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				int c = tile[y * size + x];
				int top = Math.max((c >> 16) & 255, Math.max((c >> 8) & 255, c & 255)) * (c >>> 24) / 255;
				if (top >= 50) {
					x0 = Math.min(x0, x);
					y0 = Math.min(y0, y);
					x1 = Math.max(x1, x);
					y1 = Math.max(y1, y);
				}
			}
		}
		if (x1 < 0) {
			return;
		}
		int side = Math.max(x1 - x0, y1 - y0) + 1;
		int cx = (x0 + x1 + 1) / 2 - side / 2;
		int cy = (y0 + y1 + 1) / 2 - side / 2;
		int[] moon = new int[side * side];
		for (int y = 0; y < side; y++) {
			for (int x = 0; x < side; x++) {
				int sx = cx + x;
				int sy = cy + y;
				moon[y * side + x] = sx >= 0 && sy >= 0 && sx < size && sy < size ? tile[sy * size + sx] : 0;
			}
		}
		moonSize = side;
		moonTex = moon;
		moonHalf = (float) Math.tan(Math.toRadians(side * 0.27 * 32.0 / size));
	}

	private static float dot(float[] a, float[] b) {
		return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
	}

	static float[] norm(float x, float y, float z) {
		float l = (float) Math.sqrt(x * x + y * y + z * z);
		return new float[] {x / l, y / l, z / l};
	}

	/** The sky's colour toward (dx, dy, dz) (any length), into {@code out}. */
	public void colour(float dx, float dy, float dz, float[] out) {
		colour(dx, dy, dz, out, 1.0F);
	}

	/**
	 * {@link #colour}, the cloud deck at {@code deck} of its strength (0: left out; the lake's mirrored view asks for half, so the
	 * deck's reflection never reads as pale panels on the water).
	 */
	public void colour(float dx, float dy, float dz, float[] out, float deck) {
		float l = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
		float y = dy / l;
		float hl = (float) Math.sqrt(dx * dx + dz * dz);
		float along = hl < 1e-6F ? 0 : (dx * glow[0] + dz * glow[2]) / hl;
		float e = Math.max(0, y);
		// Ember at the horizon, mauve, slate, high, zenith: by height alone.
		float r;
		float g;
		float bl;
		if (e < 0.15F) {
			float k = smooth(0.02F, 0.15F, e);
			r = lerp(ember[0], mauve[0], k);
			g = lerp(ember[1], mauve[1], k);
			bl = lerp(ember[2], mauve[2], k);
		} else if (e < 0.27F) {
			float k = smooth(0.15F, 0.27F, e);
			r = lerp(mauve[0], horizon[0], k);
			g = lerp(mauve[1], horizon[1], k);
			bl = lerp(mauve[2], horizon[2], k);
		} else {
			float a = smooth(0.27F, 0.5F, e);
			float b = smooth(0.45F, 0.95F, e);
			r = lerp(lerp(horizon[0], high[0], a), zenith[0], b);
			g = lerp(lerp(horizon[1], high[1], a), zenith[1], b);
			bl = lerp(lerp(horizon[2], high[2], a), zenith[2], b);
		}
		if (deck > 0 && clouds && dy > 0.012F * l) {
			out[0] = r;
			out[1] = g;
			out[2] = bl;
			deckOver(dx, dy, dz, e, out, deck);
			r = out[0];
			g = out[1];
			bl = out[2];
		}
		// The glow band (off: glowColour is black).
		float toward = Math.max(0, along * 0.5F + 0.5F);
		toward = toward * toward * toward;
		float low = (float) Math.exp(-e * 7.5F);
		float gl = toward * low;
		r += glowColour[0] * gl;
		g += glowColour[1] * gl;
		bl += glowColour[2] * gl;
		// The moon: the game's own tile, nothing round it.
		float m = (dx * moonDisc[0] + dy * moonDisc[1] + dz * moonDisc[2]) / l;
		if (m > 0.95F && moonInSky && moonShown && !clouds) {
			int[] mt = moonTex;
			if (mt != null) {
				if (m > 0.95F) {
					// The game's moon: a square of its texels, nearest, added to the sky as the game adds it.
					float u = (dx * moonRight[0] + dy * moonRight[1] + dz * moonRight[2]) / (l * m);
					float v = (dx * moonUp[0] + dy * moonUp[1] + dz * moonUp[2]) / (l * m);
					if (u > -moonHalf && u < moonHalf && v > -moonHalf && v < moonHalf) {
						int n = moonSize;
						int tx = Math.min(n - 1, (int) ((u / moonHalf * 0.5F + 0.5F) * n));
						int ty = Math.min(n - 1, (int) ((0.5F - v / moonHalf * 0.5F) * n));
						int c = mt[ty * n + tx];
						// Added to the sky as the game adds it: only the moon's own texels (the tile's faint wash round it is left out).
						int top = Math.max((c >> 16) & 255, Math.max((c >> 8) & 255, c & 255));
						if (top * (c >>> 24) / 255 >= 50) {
							float ka = (c >>> 24) / 255.0F / 255.0F;
							r += ((c >> 16) & 255) * ka;
							g += ((c >> 8) & 255) * ka;
							bl += (c & 255) * ka;
						}
					}
				}
			} else if (m > MOON_COS) {
				float inDisc = Math.min(1, (m - MOON_COS) / MOON_EDGE);
				float ms = (dx * moonShadow[0] + dy * moonShadow[1] + dz * moonShadow[2]) / l;
				float lit = inDisc * (1 - Math.max(0, Math.min(1, (ms - MOON_COS) / MOON_EDGE)));
				// The dark part keeps a faint earthshine.
				float k = lit * 0.97F + inDisc * 0.03F;
				r += 2.10F * k;
				g += 2.20F * k;
				bl += 2.35F * k;
			}
		}
		if (y < 0) {
			// Below the horizon (seen past the edge or reflected): the horizon, darkening.
			float d = Math.min(1, -y * 3);
			r *= 1 - 0.5F * d;
			g *= 1 - 0.5F * d;
			bl *= 1 - 0.4F * d;
		}
		out[0] = r;
		out[1] = g;
		out[2] = bl;
	}

	/** The haze's colour looking (dx, dz) along the ground: the horizon's blue, warmed a little toward the glow. */
	public void fog(float dx, float dz, float[] out) {
		float hl = (float) Math.sqrt(dx * dx + dz * dz);
		float along = hl < 1e-6F ? 0 : (dx * glow[0] + dz * glow[2]) / hl;
		float toward = Math.max(0, along * 0.5F + 0.5F);
		toward = toward * toward * toward * fogGlow;
		out[0] = fogColour[0] + glowColour[0] * toward;
		out[1] = fogColour[1] + glowColour[1] * toward;
		out[2] = fogColour[2] + glowColour[2] * toward;
	}

	/** The light the sky sends from (dx, dy, dz) (normalised), into {@code out}: the sky's colour, brighter where it glows. */
	public void radiance(float dx, float dy, float dz, float[] out) {
		colour(dx, Math.max(dy, 0.02F), dz, out);
		// Less blue than the sky itself looks: the eye greys colour at night, and green grass under a blue sky shouldn't turn teal.
		float grey = (out[0] + out[1] + out[2]) / 3;
		out[0] = (out[0] * 0.7F + grey * 0.3F) * ambient;
		out[1] = (out[1] * 0.7F + grey * 0.3F) * ambient;
		out[2] = (out[2] * 0.7F + grey * 0.3F) * ambient;
	}

	static float lerp(float a, float b, float t) {
		return a + (b - a) * t;
	}

	/**
	 * The cloud deck over the sky colour {@code rgb} toward (dx, dy, dz) (any length; {@code e}: the height of its unit
	 * vector, clamped at 0) at {@code strength} (1 in the sky, less in the lake's mirrored view): where the ray meets the
	 * plane, a cell of a fixed pattern is cloud or open sky. Lit by the sunset from below: warm grey-pink undersides toward the
	 * glow, cooler away from it, a brighter rim on the edges facing the glow; each cell a shade of its own; soft edges; it
	 * thins and takes the sky's own tint toward the horizon (never a darker, bluer shape over the pink band).
	 */
	private void deckOver(float dx, float dy, float dz, float e, float[] rgb, float strength) {
		float k = (CLOUD_Y - 26.0F) / dy;
		double px = DECK_X + dx * k - cloudDrift;
		double pz = DECK_Z + dz * k;
		double gx = px / CLOUD_CELL;
		double gz = pz / CLOUD_CELL;
		int cx = (int) Math.floor(gx);
		int cz = (int) Math.floor(gz);
		if (!cloudAt(cx, cz)) {
			return;
		}
		double fx = gx - cx;
		double fz = gz - cz;
		// Soft edges: the cloud thins over the last part of a cell beside open sky (corners rounded by the product).
		boolean openW = !cloudAt(cx - 1, cz);
		boolean openE = !cloudAt(cx + 1, cz);
		boolean openN = !cloudAt(cx, cz - 1);
		boolean openS = !cloudAt(cx, cz + 1);
		float cover = 1;
		if (openW) {
			cover *= smooth(0.0F, EDGE, (float) fx);
		}
		if (openE) {
			cover *= smooth(0.0F, EDGE, (float) (1 - fx));
		}
		if (openN) {
			cover *= smooth(0.0F, EDGE, (float) fz);
		}
		if (openS) {
			cover *= smooth(0.0F, EDGE, (float) (1 - fz));
		}
		if (cover <= 0) {
			return;
		}
		// The deck shows from well over the horizon up (low down, its far cells sat between the trees on the ridges, at the
		// treeline's height, once the view turned round), thinner low down and denser overhead.
		float opacity = smooth(0.16F, 0.34F, e) * (0.6F + 0.28F * smooth(0.3F, 0.75F, e));
		// Lit from the sunset below the horizon: warm toward the glow and low down, cool overhead and away from it.
		float hl = (float) Math.sqrt(dx * dx + dz * dz);
		float toward = hl < 1e-6F ? 0.5F : ((dx * glow[0] + dz * glow[2]) / hl) * 0.5F + 0.5F;
		float lit = (1 - smooth(0.1F, 0.8F, e)) * (0.45F + 0.55F * toward);
		// The deck's thickness wanders slowly across it (one flat tint read as paper cut-outs; a shade a cell read as tiles).
		float shade = 0.9F + 0.16F * (float) noise(gx * 0.45 + 31, gz * 0.45 - 17);
		// Lit from below by the sunset: overhead and away from the glow the sky behind it a little brighter and greyer (a lit
		// underside, never a darker blue shape); toward the glow and low down the sunset's warm grey-pink.
		float sl = (rgb[0] + rgb[1] + rgb[2]) / 3;
		float cr = lerp(lerp(rgb[0], sl, 0.4F) * 1.14F, cloudWarm[0], lit) * shade;
		float cg = lerp(lerp(rgb[1], sl, 0.4F) * 1.14F, cloudWarm[1], lit) * shade;
		float cb = lerp(lerp(rgb[2], sl, 0.4F) * 1.14F, cloudWarm[2], lit) * shade;
		// The edges facing the glow (east and north here) catch its light: a brighter rim, fading into the cell.
		float rim = 0;
		if (openE && glow[0] > 0 || openW && glow[0] < 0) {
			rim = Math.max(rim, 1 - smooth(0.0F, RIM, (float) (glow[0] > 0 ? 1 - fx : fx)));
		}
		if (openN && glow[2] < 0 || openS && glow[2] > 0) {
			rim = Math.max(rim, 1 - smooth(0.0F, RIM, (float) (glow[2] < 0 ? fz : 1 - fz)));
		}
		rim *= 0.55F * (0.4F + 0.6F * toward);
		cr = lerp(cr, cloudRim[0], rim);
		cg = lerp(cg, cloudRim[1], rim);
		cb = lerp(cb, cloudRim[2], rim);
		// Toward the horizon the air between tints it with the sky behind (the pink band shows through, not a bluer shape).
		float air = 0.5F * (1 - smooth(0.2F, 0.55F, e));
		cr = lerp(cr, rgb[0], air);
		cg = lerp(cg, rgb[1], air);
		cb = lerp(cb, rgb[2], air);
		float a = opacity * cover * strength;
		rgb[0] = lerp(rgb[0], cr, a);
		rgb[1] = lerp(rgb[1], cg, a);
		rgb[2] = lerp(rgb[2], cb, a);
	}

	/** The share of a cell its soft edge takes beside open sky, and the share its lit rim takes. */
	private static final float EDGE = 0.2F;
	private static final float RIM = 0.3F;
	/**
	 * Where the deck's fixed pattern sits over the world (blocks): chosen so no cell clump with a mirrored outline (a diamond
	 * or a cross) sits top centre of the title's resting view, behind the logo.
	 */
	static final double DECK_X = 110;
	static final double DECK_Z = 120;

	/**
	 * One pixel's sky for the deck's drift: {@code centre} (3 floats) is the ray through the pixel's middle, {@code subs}
	 * (12) four rays inside it. The sky without the deck from the middle ray (it changes slowly over a pixel), the deck from
	 * each of the four, averaged: the supersampled sky at a quarter of the cost. Into {@code out}; {@code tmp}: 3 floats.
	 */
	public void colourPixel(float[] centre, float[] subs, float[] out, float[] tmp) {
		colour(centre[0], centre[1], centre[2], tmp, 0.0F);
		float r = 0;
		float g = 0;
		float b = 0;
		for (int k = 0; k < 4; k++) {
			float dx = subs[k * 3];
			float dy = subs[k * 3 + 1];
			float dz = subs[k * 3 + 2];
			out[0] = tmp[0];
			out[1] = tmp[1];
			out[2] = tmp[2];
			float l = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
			if (clouds && dy > 0.012F * l) {
				deckOver(dx, dy, dz, Math.max(0, dy / l), out, 1.0F);
			}
			r += out[0];
			g += out[1];
			b += out[2];
		}
		out[0] = r / 4;
		out[1] = g / 4;
		out[2] = b / 4;
	}


	static float smooth(float e0, float e1, float x) {
		float t = Math.max(0, Math.min(1, (x - e0) / (e1 - e0)));
		return t * t * (3 - 2 * t);
	}
}
