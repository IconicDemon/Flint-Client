package com.flintclient.client.cosmetics.platform;

import com.flintclient.client.cosmetics.EmotePose;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;

/**
 * Lays an emote ({@link EmotePose}) over the pose Minecraft gave the player model, right after {@code setupAnim}: the parts it
 * animates take its rotation and offset (their sleeves, jacket, trousers and hat are their children and follow). The model is
 * Minecraft's shared one, posed again for every player drawn, so nothing carries over to the next. Render thread.
 */
public final class EmoteModel {
	private static final float[] PARTS = new float[EmotePose.PARTS * EmotePose.STRIDE];
	private static PlayerModel lastModel;
	private static ModelPart[] lastParts = new ModelPart[0];
	/**
	 * Models an emote moved: put back to rest before Minecraft poses them again (1.19's and 1.21.1's setup leaves the head's
	 * roll and offset and the legs' spread as they were, and the model is shared by every player drawn).
	 */
	private static final java.util.Set<Object> MOVED = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

	/** Before Minecraft poses {@code model} (setupAnim's head): an emote's last pose on it taken off. */
	public static void beforeSetup(PlayerModel model) {
		if (MOVED.remove(model)) {
			model.head.resetPose();
			model.body.resetPose();
			model.rightArm.resetPose();
			model.leftArm.resetPose();
			model.rightLeg.resetPose();
			model.leftLeg.resetPose();
		}
	}

	/** Whether an emote posed {@code model} this time (since its setupAnim began). */
	public static boolean moved(Object model) {
		return MOVED.contains(model);
	}

	private EmoteModel() {
	}

	public static void apply(PlayerModel model, AvatarRenderState state) {
		Worn w = ((CosmeticsState) state).flint$worn();
		if (w == null || w.emote == null || !Mc263Cosmetics.GUARD.on()) {
			return;
		}
		try {
			EmotePose pose = w.emotePose;
			pose.sample(w.emote, w.emoteSeconds, w.emoteSeconds);
			if (!pose.any()) {
				return;
			}
			if (model != lastModel) {
				lastModel = model;
				lastParts = new ModelPart[] {model.head, model.body, model.rightArm, model.leftArm, model.rightLeg, model.leftLeg};
			}
			ModelPart[] parts = lastParts;
			for (int p = 0; p < parts.length; p++) {
				read(parts[p], p);
			}
			pose.apply(PARTS, w.emoteWeight);
			for (int p = 0; p < parts.length; p++) {
				write(parts[p], p);
			}
			MOVED.add(model);
		} catch (RuntimeException | LinkageError e) {
			Mc263Cosmetics.failed(e);
		}
	}

	private static void read(ModelPart part, int p) {
		int o = p * EmotePose.STRIDE;
		PARTS[o] = part.x;
		PARTS[o + 1] = part.y;
		PARTS[o + 2] = part.z;
		PARTS[o + 3] = part.xRot;
		PARTS[o + 4] = part.yRot;
		PARTS[o + 5] = part.zRot;
	}

	private static void write(ModelPart part, int p) {
		int o = p * EmotePose.STRIDE;
		part.x = PARTS[o];
		part.y = PARTS[o + 1];
		part.z = PARTS[o + 2];
		part.xRot = PARTS[o + 3];
		part.yRot = PARTS[o + 4];
		part.zRot = PARTS[o + 5];
	}
}
