package com.flintclient.client.render;

/**
 * Lets the game's own pictures in a Flint menu (items, the player, other 3D models) fade with the layer they are on instead of
 * waiting for it and popping in at full (review 12-22). Where Minecraft draws its GUI from render states (1.21.6 and newer:
 * 1.21.10, 1.21.11, every 26.x line), an item and a picture-in-picture model (the player) end up as one textured quad from the
 * item atlas or the model's own render target, so a picture is drawn into its own target already and only the quad's colour
 * needs the layer's alpha: the mixins {@code mixin/feature/GuiFade*Mixin} note each picture's alpha as Flint submits it
 * ({@link #pending}) and hand it to that quad ({@link #color}). Where the game draws pictures straight to the screen (1.21.1,
 * 1.19.x, 1.8.9) nothing here is wired ({@link #fades()} false) and a picture still waits for its layer ({@code Frame.revealed}).
 *
 * <p>Platform-free; render thread. No allocation: a fixed table, cleared each GUI frame.
 */
public final class GuiFade {
	/** At most this many fading pictures in one frame (a Mods grid's icons, the player); more draw at full. */
	private static final int MAX = 256;
	private static final Object[] STATES = new Object[MAX];
	private static final float[] ALPHAS = new float[MAX];
	private static int count;
	/** The alpha of the picture Flint is submitting now (1: not fading). */
	private static float pending = 1.0F;
	/** Whether this game's GUI renderer takes the fade (its mixins are in). */
	private static boolean wired;

	private GuiFade() {
	}

	/** An item quad went through the GUI renderer's hook (its mixins are in): pictures fade from now on. */
	public static void wire() {
		wired = true;
	}

	/** The three hook classes ({@code GuiFadeStateMixin}, {@code GuiFadeRendererMixin}, {@code GuiFadePictureMixin}) seen in, as bits. */
	private static int hooks;
	private static final int ALL_HOOKS = 7;

	/**
	 * Flint's mixin plugin applied the fade hook class {@code mixin} (simple name) to Minecraft's GUI renderer and found every one
	 * of its handlers called ({@code ok}): once all three are in, pictures fade from the first frame of the first menu (review
	 * 12-22, round 3: waiting for the first item quad made the Home card's player pop in on the first Right Shift open, and
	 * vanish on its close, with nothing in the hotbar). Called while Minecraft's classes load; platform-free.
	 */
	public static void hooked(String mixin, boolean ok) {
		int bit = switch (mixin) {
			case "GuiFadeStateMixin" -> 1;
			case "GuiFadeRendererMixin" -> 2;
			case "GuiFadePictureMixin" -> 4;
			default -> 0;
		};
		hooks = ok ? hooks | bit : hooks & ~bit;
	}

	/** Whether the game's pictures can fade on this line (else they wait for their layer, or take {@code PictureFade}'s path). */
	public static boolean fades() {
		return wired || hooks == ALL_HOOKS;
	}

	/** The alpha of the picture about to be submitted ({@code 1} after it: not fading). */
	public static void pending(float alpha) {
		pending = alpha;
	}

	/** A picture's render state was submitted (the GUI render state's add hooks): notes it with the pending alpha. */
	public static void submitted(Object state) {
		float a = pending;
		if (a >= 0.999F || count >= MAX) {
			return;
		}
		STATES[count] = state;
		ALPHAS[count] = Math.max(0.0F, a);
		count++;
	}

	/**
	 * The colour of {@code state}'s quad: {@code white} (the game's -1) for a picture not fading, else white at its alpha in
	 * premultiplied form (the GUI draws item and model quads with premultiplied alpha: every channel times the alpha).
	 */
	public static int color(Object state, int white) {
		for (int i = count - 1; i >= 0; i--) {
			if (STATES[i] == state) {
				return premultiplied(ALPHAS[i]);
			}
		}
		return white;
	}

	/** The GUI frame was drawn: the table starts again (no state is kept past its frame). */
	public static void reset() {
		for (int i = 0; i < count; i++) {
			STATES[i] = null;
		}
		count = 0;
	}

	/** White at {@code alpha}, premultiplied (ARGB, every channel the alpha). Pure, for tests. */
	public static int premultiplied(float alpha) {
		int v = Math.round(Math.clamp(alpha, 0.0F, 1.0F) * 255);
		return v << 24 | v << 16 | v << 8 | v;
	}
}
