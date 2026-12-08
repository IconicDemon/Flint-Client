package com.flintclient.legacy.cosmetics;

import com.flintclient.client.cosmetics.EmotePose;
import net.minecraft.client.render.model.Model;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.entity.PlayerModel;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import org.jspecify.annotations.Nullable;

/**
 * Lays an emote ({@link EmotePose}) over the pose Minecraft 1.8.9 gave the player model, right after its
 * {@code setupAnimation} (26.3's {@code EmoteModel}): the parts it animates take its rotation and offset, and the sleeves,
 * jacket, trousers and hat (separate parts on 1.8.9) are put with them again. 1.8.9's setup never writes some of a part's
 * numbers (the arms' height, the head's and body's position and roll, the legs' roll...), and the model is shared by every
 * player drawn: so before the next setup, a model an emote moved gets back every number of the pose Minecraft gave it
 * ({@link #beforeSetup}), and nothing an emote did carries over to the next frame, the next player or after it ends. Render thread.
 */
public final class EmoteModel189 {
	private static final float[] PARTS = new float[EmotePose.PARTS * EmotePose.STRIDE];
	/** Models an emote moved last (their positions are put back before the next pose). */
	private static final java.util.Set<PlayerModel> MOVED = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
	/** Each model's pose as Minecraft gave it, before the emote went on (one array a model, kept). */
	private static final java.util.Map<PlayerModel, float[]> VANILLA = new java.util.WeakHashMap<>();
	private static @Nullable PlayerModel lastModel;
	private static ModelPart[] lastParts = new ModelPart[0];

	private EmoteModel189() {
	}

	/**
	 * Before {@code setupAnimation} poses {@code model}: if an emote moved it, every part it can move gets back the position and
	 * rotation Minecraft gave it (the arms' 2 px height, a slim model's 2.5, the legs' roll, ...), so the numbers setup doesn't
	 * write are Minecraft's again and the offsets don't pile up frame after frame.
	 */
	public static void beforeSetup(PlayerModel model) {
		if (!MOVED.remove(model)) {
			return;
		}
		float[] vanilla = VANILLA.get(model);
		if (vanilla == null) {
			return;
		}
		ModelPart[] parts = parts(model);
		for (int p = 0; p < parts.length; p++) {
			write(parts[p], vanilla, p);
		}
		copyWear(model);
	}

	/** After {@code setupAnimation} posed {@code model} for {@code entity}. */
	public static void afterSetup(PlayerModel model, Entity entity, float walkSpeed) {
		if (!(entity instanceof PlayerEntity player) || !Cosmetics189.GUARD.on()) {
			return;
		}
		Worn189 w = Cosmetics189.worn(player);
		if (w == null) {
			return;
		}
		w.motion = Cosmetics189.motion(player, walkSpeed);
		if (w.emote != null) {
			apply(model, w);
			copyWear(model);
		}
	}

	/** {@code w}'s emote on {@code model} (the wear parts follow only through {@link #copyWear}). */
	static void apply(PlayerModel model, Worn189 w) {
		if (w.emote == null) {
			return;
		}
		try {
			EmotePose pose = w.emotePose;
			pose.sample(w.emote, w.emoteSeconds, w.emoteSeconds);
			if (!pose.any()) {
				return;
			}
			ModelPart[] parts = parts(model);
			for (int p = 0; p < parts.length; p++) {
				int o = p * EmotePose.STRIDE;
				PARTS[o] = parts[p].x;
				PARTS[o + 1] = parts[p].y;
				PARTS[o + 2] = parts[p].z;
				PARTS[o + 3] = parts[p].rotationX;
				PARTS[o + 4] = parts[p].rotationY;
				PARTS[o + 5] = parts[p].rotationZ;
			}
			// Minecraft's pose, kept to be put back before the next setup.
			float[] vanilla = VANILLA.get(model);
			if (vanilla == null) {
				vanilla = new float[PARTS.length];
				VANILLA.put(model, vanilla);
			}
			System.arraycopy(PARTS, 0, vanilla, 0, PARTS.length);
			MOVED.add(model);
			pose.apply(PARTS, w.emoteWeight);
			for (int p = 0; p < parts.length; p++) {
				write(parts[p], PARTS, p);
			}
		} catch (RuntimeException | LinkageError e) {
			Cosmetics189.failed(e);
		}
	}

	/** {@code model}'s six parts (found once a model: an array a frame was an allocation for every emoting player drawn). */
	private static ModelPart[] parts(PlayerModel model) {
		if (model != lastModel) {
			lastModel = model;
			lastParts = new ModelPart[] {model.head, model.body, model.rightArm, model.leftArm, model.rightLeg, model.leftLeg};
		}
		return lastParts;
	}

	private static void write(ModelPart part, float[] from, int p) {
		int o = p * EmotePose.STRIDE;
		part.x = from[o];
		part.y = from[o + 1];
		part.z = from[o + 2];
		part.rotationX = from[o + 3];
		part.rotationY = from[o + 4];
		part.rotationZ = from[o + 5];
	}

	private static void copyWear(PlayerModel model) {
		Model.copyRotation(model.head, model.hat);
		Model.copyRotation(model.body, model.jacket);
		Model.copyRotation(model.rightArm, model.rightSleeve);
		Model.copyRotation(model.leftArm, model.leftSleeve);
		Model.copyRotation(model.rightLeg, model.rightPants);
		Model.copyRotation(model.leftLeg, model.leftPants);
	}
}
