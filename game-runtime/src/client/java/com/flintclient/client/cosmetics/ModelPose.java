package com.flintclient.client.cosmetics;

import com.flintclient.client.FlintLog;
import com.flintclient.client.cosmetics.CosmeticAnimation.Clip;
import com.flintclient.client.cosmetics.CosmeticAnimation.Track;
import java.util.Arrays;
import org.jspecify.annotations.Nullable;

/**
 * One worn model's pose, worked out each frame it is drawn: the clip that applies ({@link #IDLE}, or {@link #WALK},
 * {@link #FLY}, {@link #SWIM} when the model has one and the wearer does that; a change blends over {@link #BLEND_SECONDS}),
 * sampled onto the bones, and every bone's transform into its anchor part's space ({@link #bone}, 12 floats a bone, see
 * {@link Mat}). Bedrock's channels in model space: rotations keep their numbers (radians), positions are
 * {@code (x, -y, z)} pixels, scales as they are; mirrored, y and z rotations and x positions turn around. Allocation-free
 * after construction; one per drawn instance (the render thread only).
 */
public final class ModelPose {
	public static final int IDLE = 0;
	public static final int WALK = 1;
	public static final int FLY = 2;
	public static final int SWIM = 3;
	static final String[] CLIP_NAMES = CosmeticAnimation.WORN_CLIPS;
	static final double BLEND_SECONDS = 0.25;

	public final CosmeticModel model;
	/** Each bone's transform into its anchor's space (blocks), 12 floats a bone. */
	public final float[] bone;
	private final @Nullable Clip[] clips = new Clip[4];
	private final int[][] binding = new int[4][];
	private final float[] rot;
	private final float[] pos;
	private final float[] scl;
	private final float[] rotB;
	private final float[] posB;
	private final float[] scl2;
	private final float[] local = new float[12];
	/** Bones no clip moves: their transform about their parent is worked out once ({@link #rest}). */
	private final boolean[] still;
	private float @org.jspecify.annotations.Nullable [] rest;
	private final float[] scratch = new float[3];
	/**
	 * The pet seat ({@link #seat(CosmeticModel)}), applied before every root bone's transform; null: the model as it was made.
	 */
	private final float @Nullable [] seat;
	private int playing = -1;
	private int previous = -1;
	private double switchedAt;
	private double previousStart;
	private double start;

	public ModelPose(CosmeticModel model, @Nullable CosmeticAnimation animation) {
		this(model, animation, false);
	}

	/**
	 * {@code idleFromAnyClip}: when the animation has no clip named {@code idle}, its first moving clip stands in as the idle, so
	 * an animated preview (a pet in the Store) plays its real animation instead of standing still ({@link CosmeticAnimation#firstMoving}).
	 * A worn cosmetic in the world leaves this off: it plays only the clip for what the wearer is doing.
	 */
	public ModelPose(CosmeticModel model, @Nullable CosmeticAnimation animation, boolean idleFromAnyClip) {
		this(model, animation, idleFromAnyClip, null);
	}

	/**
	 * A worn model of {@code kind}: a pet sits on the right shoulder ({@link #seat(CosmeticModel)}) and plays its own animation
	 * standing in place (its first moving clip when it has no "idle"), as in the Cosmetics preview; everything else as made.
	 */
	public static ModelPose worn(CosmeticModel model, @Nullable CosmeticAnimation animation, @Nullable CosmeticKind kind) {
		boolean pet = kind == CosmeticKind.PET;
		return new ModelPose(model, animation, pet, pet ? seat(model) : null);
	}

	private ModelPose(CosmeticModel model, @Nullable CosmeticAnimation animation, boolean idleFromAnyClip, float @Nullable [] seat) {
		this.model = model;
		this.seat = seat;
		int n = model.bones;
		bone = new float[n * 12];
		rot = new float[n * 3];
		pos = new float[n * 3];
		scl = new float[n * 3];
		rotB = new float[n * 3];
		posB = new float[n * 3];
		scl2 = new float[n * 3];
		if (animation != null) {
			for (int i = 0; i < 4; i++) {
				Clip c = animation.clip(CLIP_NAMES[i]);
				if (c != null) {
					clips[i] = c;
					binding[i] = bind(model, c);
				}
			}
			if (idleFromAnyClip && clips[IDLE] == null) {
				Clip first = animation.firstMoving();
				if (first != null) {
					clips[IDLE] = first;
					binding[IDLE] = bind(model, first);
				}
			}
		}
		still = new boolean[n];
		java.util.Arrays.fill(still, true);
		for (int[] b : binding) {
			if (b != null) {
				for (int bone : b) {
					if (bone >= 0) {
						still[bone] = false;
					}
				}
			}
		}
		rest = null;
		pose(IDLE, 0, 0);
		rest = new float[n * 12];
		for (int b = 0; b < n; b++) {
			local(b);
			System.arraycopy(local, 0, rest, b * 12, 12);
		}
		playing = -1;
		pose(IDLE, 0, 0);
	}

	/** Each track's bone in {@code model} (-1: none of that name). */
	static int[] bind(CosmeticModel model, Clip clip) {
		int[] out = new int[clip.tracks().size()];
		for (int i = 0; i < out.length; i++) {
			out[i] = model.bone(clip.tracks().get(i).bone());
		}
		return out;
	}

	/** Whether any clip moves the model (a still model's pose is worked out once). */
	public boolean animated() {
		for (Clip c : clips) {
			if (c != null && !c.tracks().isEmpty()) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Poses the model for {@code state} (what the wearer does) at {@code seconds} (a clock of the instance's own, in seconds),
	 * {@code life}: seconds since the model was first shown (Molang's {@code query.life_time}).
	 */
	public void pose(int state, double seconds, double life) {
		int want = state >= 0 && state < 4 && clips[state] != null ? state : clips[IDLE] != null ? IDLE : -1;
		if (want != playing) {
			previous = playing;
			previousStart = start;
			playing = want;
			start = seconds;
			switchedAt = seconds;
		}
		reset(rot, pos, scl);
		if (playing >= 0) {
			sample(playing, seconds - start, life, rot, pos, scl);
		}
		double blend = (seconds - switchedAt) / BLEND_SECONDS;
		if (previous >= 0 && blend < 1 && blend >= 0) {
			reset(rotB, posB, scl2);
			sample(previous, seconds - previousStart, life, rotB, posB, scl2);
			float w = (float) blend;
			for (int i = 0; i < rot.length; i++) {
				rot[i] = rotB[i] + (rot[i] - rotB[i]) * w;
				pos[i] = posB[i] + (pos[i] - posB[i]) * w;
				scl[i] = scl2[i] + (scl[i] - scl2[i]) * w;
			}
		} else if (previous >= 0 && blend >= 1) {
			previous = -1;
		}
		compute();
	}

	private static void reset(float[] r, float[] p, float[] s) {
		Arrays.fill(r, 0);
		Arrays.fill(p, 0);
		Arrays.fill(s, 1);
	}

	private void sample(int which, double seconds, double life, float[] r, float[] p, float[] s) {
		Clip clip = clips[which];
		int[] bones = binding[which];
		double t = clip.time(seconds);
		for (int i = 0; i < bones.length; i++) {
			int b = bones[i];
			if (b < 0) {
				continue;
			}
			Track track = clip.tracks().get(i);
			if (track.rotation() != null) {
				track.rotation().sample(t, life, r, b * 3);
			}
			if (track.position() != null) {
				track.position().sample(t, life, p, b * 3);
			}
			if (track.scale() != null) {
				track.scale().sample(t, life, s, b * 3);
			}
		}
	}

	/** Every bone's transform from its rest data and the sampled offsets. */
	private void compute() {
		CosmeticModel m = model;
		float side = m.mirror ? -1 : 1;
		for (int b = 0; b < m.bones; b++) {
			float[] src = local;
			int at = 0;
			if (rest != null && still[b]) {
				src = rest;
				at = b * 12;
			} else {
				local(b);
			}
			int parent = m.parent[b];
			if (parent < 0 && seat != null) {
				Mat.mul(seat, 0, src, at, bone, b * 12);
			} else if (parent < 0) {
				System.arraycopy(src, at, bone, b * 12, 12);
			} else {
				Mat.mul(bone, parent * 12, src, at, bone, b * 12);
			}
		}
	}

	/** Bone {@code b}'s transform about its parent into {@link #local}, from its rest data and the sampled offsets. */
	private void local(int b) {
		CosmeticModel m = model;
		float side = m.mirror ? -1 : 1;
		{
			int i = b * 3;
			float rx = m.rotation[i] + (float) Math.toRadians(rot[i]);
			float ry = m.rotation[i + 1] + side * (float) Math.toRadians(rot[i + 1]);
			float rz = m.rotation[i + 2] + side * (float) Math.toRadians(rot[i + 2]);
			Mat.rotationZYX(rz, ry, rx, local, 0);
			float sx = scl[i];
			float sy = scl[i + 1];
			float sz = scl[i + 2];
			for (int k = 0; k < 3; k++) {
				local[k] *= sx;
				local[3 + k] *= sy;
				local[6 + k] *= sz;
			}
			float px = m.pivot[i];
			float py = m.pivot[i + 1];
			float pz = m.pivot[i + 2];
			// T(pivot + offset) · R · S · T(-pivot)
			local[9] = px + side * pos[i] / 16F - (local[0] * px + local[3] * py + local[6] * pz);
			local[10] = py - pos[i + 1] / 16F - (local[1] * px + local[4] * py + local[7] * pz);
			local[11] = pz + pos[i + 2] / 16F - (local[2] * px + local[5] * py + local[8] * pz);
		}
	}

	// ---------- the pet seat ----------

	/** Pixels (a sixteenth of a block). */
	private static final float PX = 1 / 16F;
	/** The head's side with its hat layer (half of 8 px, plus 0.5). */
	static final float HEAD_EDGE = 4.5F * PX;
	/** The room kept between the head (with its hat layer) and the nearest part of a seated pet (lead ruling 12-20: 2 px). */
	static final float HEAD_CLEARANCE = 2 * PX;
	/** The arm's outer side with its sleeve layer (the classic arm spans 4 to 8 px from the centre line, the sleeve 0.25 more). */
	static final float ARM_OUTER = 8.25F * PX;
	/** How much of the feet stays on the shoulder at least (across): they stand on it, never beside it. */
	static final float FOOTHOLD = 1 * PX;
	/** Half the arm's depth (4 px): the feet's centre stays over the shoulder front to back. */
	static final float ARM_HALF_DEPTH = 2 * PX;
	/** The head's front face (the face): no part of a seated pet comes in front of it, so it never covers the face from any side. */
	static final float FACE_Z = -4 * PX;
	/** Where the feet rest: the top of the arm's sleeve layer (0.25 px above the arm), the shoulder's top face. */
	static final float SEAT_Y = -0.25F * PX;
	/** The widest (across the shoulder, x) a seated pet is: about the arm's width (its size as sold, lead ruling 12-20). */
	static final float MAX_WIDTH = 4.5F * PX;
	/** The tallest: its top at most the top of the head with its hat layer (8.5 px above the shoulders), never above it. */
	static final float MAX_HEIGHT = 8.5F * PX + SEAT_Y;
	/** How far above its lowest point a vertex still counts as a foot (what is centred over the shoulder). */
	static final float FOOT = 0.35F * PX;

	/**
	 * Where a pet sits (owner round 8, the shared PET SEAT spec): on the right shoulder as Minecraft's own parrot does
	 * ({@code ParrotOnShoulderLayer}: on the body's turn, not the head's; {@code CosmeticsLayer} gives it the body's crouch drop
	 * without the body's lean), its feet on the shoulder's top face. Lead ruling 12-20 (the pet covered the face in the Store's
	 * turn): its nearest part {@link #HEAD_CLEARANCE} out from the head and its hat layer, its feet standing on the arm
	 * ({@link #FOOTHOLD}), nothing of it in front of the face ({@link #FACE_Z}; pushed back over the shoulder for that), its top no
	 * higher than the head's ({@link #MAX_HEIGHT}). Its size as sold: scaled evenly (its own proportions) only when it is wider
	 * than {@link #MAX_WIDTH}, taller than {@link #MAX_HEIGHT}, or can't keep the head and face clear any other way. A pet made for the
	 * left side ({@link CosmeticModel#mirror}) sits on the left the same way. The transform (12 floats, {@link Mat}) taking the
	 * model's rest pose, as made, to that seat; null for a model that hangs from anything but the body (drawn as made) or has no
	 * faces. Worked out once per model.
	 */
	public static float @Nullable [] seat(CosmeticModel model) {
		float[] known = model.petSeat;
		if (known != null) {
			return known.length == 12 ? known : null;
		}
		float[] seat = computeSeat(model);
		model.petSeat = seat == null ? new float[0] : seat;
		return seat;
	}

	private static float @Nullable [] computeSeat(CosmeticModel model) {
		if (model.quadCount == 0 || model.anchorsUsed != 1 << CosmeticModel.BODY) {
			return null;
		}
		ModelPose rest = new ModelPose(model, null);
		float minX = Float.MAX_VALUE;
		float minY = Float.MAX_VALUE;
		float minZ = Float.MAX_VALUE;
		float maxX = -Float.MAX_VALUE;
		float maxY = -Float.MAX_VALUE;
		float maxZ = -Float.MAX_VALUE;
		float[] corners = new float[model.quadCount * 12];
		int n = 0;
		for (int b = 0; b < model.bones; b++) {
			for (int q = model.quadStart[b]; q < model.quadStart[b + 1]; q++) {
				for (int c = 0; c < 4; c++) {
					int v = q * CosmeticModel.QUAD + c * 5;
					float[] p = rest.transform(b, model.quads[v], model.quads[v + 1], model.quads[v + 2]);
					corners[n++] = p[0];
					corners[n++] = p[1];
					corners[n++] = p[2];
					minX = Math.min(minX, p[0]);
					minY = Math.min(minY, p[1]);
					minZ = Math.min(minZ, p[2]);
					maxX = Math.max(maxX, p[0]);
					maxY = Math.max(maxY, p[1]);
					maxZ = Math.max(maxZ, p[2]);
				}
			}
		}
		// Model space: y down, so the feet are the largest y.
		float footMinX = Float.MAX_VALUE;
		float footMaxX = -Float.MAX_VALUE;
		float footMinZ = Float.MAX_VALUE;
		float footMaxZ = -Float.MAX_VALUE;
		for (int i = 0; i < n; i += 3) {
			if (corners[i + 1] >= maxY - FOOT) {
				footMinX = Math.min(footMinX, corners[i]);
				footMaxX = Math.max(footMaxX, corners[i]);
				footMinZ = Math.min(footMinZ, corners[i + 2]);
				footMaxZ = Math.max(footMaxZ, corners[i + 2]);
			}
		}
		float width = maxX - minX;
		float height = maxY - minY;
		if (!(width > 0) || !(height > 0)) {
			return null;
		}
		// Its size as sold (lead ruling 12-20): shrunk only past the arm's width or above the head's top, and below only when the
		// seat can't keep the head clearance and the face clear any other way (logged).
		float sized = Math.min(1, Math.min(MAX_WIDTH / width, MAX_HEIGHT / height));
		float s = sized;
		float fx = (footMinX + footMaxX) / 2;
		float fz = (footMinZ + footMaxZ) / 2;
		// Front to back (-z is the face's side): the feet over the shoulder, pushed back (at most to the arm's back half) when
		// the pet's front would pass the face.
		float ahead = fz - minZ;
		if (ahead > 0) {
			s = Math.min(s, (ARM_HALF_DEPTH - FACE_Z) / ahead);
		}
		// Across (the player's right is -x): its inner side HEAD_CLEARANCE out from the head and its hat layer, and at least
		// FOOTHOLD of its feet on the arm (it stands on the shoulder, it doesn't hang beside it). A mirrored pet: the left side.
		float inner = model.mirror ? fx - minX : maxX - fx;
		float innerFoot = model.mirror ? footMinX - minX : maxX - footMaxX;
		float in = HEAD_EDGE + HEAD_CLEARANCE;
		if (innerFoot > 0 && in + s * innerFoot > ARM_OUTER - FOOTHOLD) {
			s = Math.min(s, (ARM_OUTER - FOOTHOLD - in) / innerFoot);
		}
		if (s < sized - 1e-4F) {
			FlintLog.LOGGER.info("Flint pet seat: a pet {} x {} x {} px drawn at {} of its size (head clearance / face)",
				Math.round(width * 16), Math.round(height * 16), Math.round((maxZ - minZ) * 16), String.format(java.util.Locale.ROOT, "%.2f", s / sized));
		}
		float feet = in + s * inner;
		float tx = model.mirror ? feet : -feet;
		float tz = Math.max(0, Math.min(ARM_HALF_DEPTH, FACE_Z + s * ahead));
		float[] seat = new float[12];
		seat[0] = s;
		seat[4] = s;
		seat[8] = s;
		seat[9] = tx - s * fx;
		seat[10] = SEAT_Y - s * maxY;
		seat[11] = tz - s * fz;
		return seat;
	}

	/** Bone {@code b}'s transform of {@code (x, y, z)} into {@code out} (tests, previews). */
	public float[] transform(int b, float x, float y, float z) {
		int o = b * 12;
		scratch[0] = bone[o] * x + bone[o + 3] * y + bone[o + 6] * z + bone[o + 9];
		scratch[1] = bone[o + 1] * x + bone[o + 4] * y + bone[o + 7] * z + bone[o + 10];
		scratch[2] = bone[o + 2] * x + bone[o + 5] * y + bone[o + 8] * z + bone[o + 11];
		return scratch;
	}

	/**
	 * Whether this is a seated pet ({@link #worn}): the player renderer then draws it on the body's turn and crouch drop, without
	 * the body's lean, as Minecraft draws its shoulder parrot.
	 */
	public boolean seated() {
		return seat != null;
	}

	/** The clip being played (-1: none), for the dev tour. */
	public int playing() {
		return playing;
	}
}
