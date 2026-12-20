package com.flintclient.legacy.cosmetics;

import com.flintclient.client.cosmetics.CosmeticKind;
import com.flintclient.client.cosmetics.CosmeticModel;
import com.flintclient.client.cosmetics.ModelItem;
import com.flintclient.client.platform.Texture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.entity.layer.EntityRenderLayer;
import net.minecraft.client.render.model.Box;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.entity.PlayerModel;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.ItemStack;
import org.lwjgl.opengl.GL11;

/**
 * The player renderer's layer for 3D cosmetics on 1.8.9 (26.3's {@code CosmeticsLayer}; added by
 * {@code mixin/cosmetics/PlayerRendererCosmeticsMixin}, after Minecraft's own): every model a player wears ({@link Worn189}) on
 * the part it hangs from, posed as that part is this frame (Minecraft has posed the model before its layers draw), and an aura
 * around the player unturned by the body. An invisible or spectating player shows none. 1.8.9 has no shield item: a shield
 * worn on an arm shows on that arm while the player blocks with a sword (1.8.9's raised guard). Also draws the wardrobe's
 * preview player's ({@link #draw} with no entity).
 */
public final class CosmeticsLayer189 implements EntityRenderLayer<ClientPlayerEntity> {
	private static final int SHIELD = indexOf(CosmeticKind.SHIELD);
	private static final int AURA = indexOf(CosmeticKind.AURA);
	private static final int PET = indexOf(CosmeticKind.PET);
	private static final int GLOVES = indexOf(CosmeticKind.GLOVES);
	private static final int HEADWEAR = indexOf(CosmeticKind.HEADWEAR);
	private static final int WINGS = indexOf(CosmeticKind.WINGS);
	private final PlayerModel model;

	public CosmeticsLayer189(PlayerModel model) {
		this.model = model;
	}

	private static int indexOf(CosmeticKind kind) {
		for (int k = 0; k < CosmeticKind.WORN.length; k++) {
			if (CosmeticKind.WORN[k] == kind) {
				return k;
			}
		}
		return -1;
	}

	@Override
	public void render(ClientPlayerEntity player, float walkProgress, float walkSpeed, float tickDelta, float bob, float yaw, float pitch, float scale) {
		if (player.isInvisible() || player.isSpectator() || !Cosmetics189.GUARD.on()) {
			return;
		}
		Worn189 worn = Cosmetics189.worn(player);
		if (worn == null) {
			return;
		}
		Entity camera = Minecraft.getInstance().getEntityRenderDispatcher().camera;
		double distSq = camera == null || Cosmetics189.inDoll() ? 0 : player.squaredDistanceTo(camera);
		if (distSq > Cosmetics189.DRAW_DISTANCE * Cosmetics189.DRAW_DISTANCE) {
			return;
		}
		boolean self = worn.id.equals(Cosmetics189.selfId());
		ItemStack chest = player.inventory.getArmor(2);
		boolean chestArmour = chest != null && chest.getItem() instanceof ArmorItem armour && armour.slot == 1;
		draw(model, worn, distSq, self, player.isSneaking(), player.isSwordBlocking(), player.inventory.getArmor(3) != null, chestArmour);
	}

	/**
	 * Draws what {@code worn} has on {@code model} (posed already), OpenGL's model view at the model's origin. A chestplate on
	 * ({@code chestArmour}): the wings sit on its back (as 1.21's Minecraft lifts the cape), the gloves are under its sleeves.
	 */
	static void draw(PlayerModel model, Worn189 worn, double distSq, boolean self, boolean sneaking, boolean blocking, boolean helmet,
		boolean chestArmour) {
		long began = System.nanoTime();
		try {
			boolean animate = distSq < Cosmetics189.ANIMATE_DISTANCE * Cosmetics189.ANIMATE_DISTANCE;
			float minArea = distSq < 12 * 12 ? 0 : distSq < 24 * 24 ? 1.5F : 4F;
			long now = System.nanoTime();
			long wall = System.currentTimeMillis();
			boolean normalize = false;
			GlStateManager.color4f(1, 1, 1, 1);
			GlStateManager.enableRescaleNormal();
			for (int k = 0; k < worn.instances.length; k++) {
				Worn189.Instance inst = worn.instances[k];
				if (inst == null || inst.pose == null || k == HEADWEAR && helmet || k == GLOVES && chestArmour) {
					continue;
				}
				CosmeticModel m = inst.pose.model;
				if (k == SHIELD && !(blocking && (m.anchorsUsed & (1 << CosmeticModel.LEFT_ARM | 1 << CosmeticModel.RIGHT_ARM)) != 0)) {
					continue;
				}
				int fit = self ? 0 : Cosmetics189.budget(Math.min(m.vertices(), CosmeticModel.LOD_QUADS * 4));
				if (fit == 2) {
					continue;
				}
				pose(inst, worn.motion, now, animate && fit == 0);
				float detail = Math.max(fit == 1 ? Math.max(minArea, 16F) : minArea, self ? 0 : m.lodArea);
				frame(inst, inst.loaded.item, wall);
				Texture texture = inst.loaded.texture;
				if (texture == null) {
					continue;
				}
				GlStateManager.bindTexture(texture.glId());
				boolean blend = inst.loaded.translucent;
				if (blend) {
					GlStateManager.enableBlend();
					GlStateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
				}
				for (int a = 0; a < CosmeticModel.ANCHORS; a++) {
					if ((m.anchorsUsed & 1 << a) == 0) {
						continue;
					}
					GlStateManager.pushMatrix();
					if (k == WINGS && chestArmour) {
						GlStateManager.translatef(0.0F, -0.053125F, 0.06875F);
					}
					if (sneaking) {
						// As Minecraft draws a sneaking player's parts (HumanoidModel.render).
						GlStateManager.translatef(0.0F, 0.2F, 0.0F);
					}
					if (k == PET && a == CosmeticModel.BODY && inst.pose.seated()) {
						// A pet sits on the shoulder as a parrot would: on the body's turn and the sneak drop, not the body's lean.
						GlStateManager.translatef(model.body.x * 0.0625F, model.body.y * 0.0625F + petDrop(model, chestArmour), model.body.z * 0.0625F);
					} else if (k != AURA || a != CosmeticModel.BODY) {
						ModelPart p = part(model, a);
						p.transform(0.0625F);
						if (a == CosmeticModel.RIGHT_ARM || a == CosmeticModel.LEFT_ARM) {
							normalize = fitArm(p, a == CosmeticModel.RIGHT_ARM, k == GLOVES);
						}
					}
					Cosmetics189.vertices += inst.draw(a, detail);
					if (normalize) {
						GlStateManager.disableNormalize();
						normalize = false;
					}
					GlStateManager.popMatrix();
				}
				if (blend) {
					GlStateManager.disableBlend();
				}
			}
			GlStateManager.disableRescaleNormal();
		} catch (RuntimeException | LinkageError e) {
			Cosmetics189.failed(e);
		}
		Cosmetics189.drawNanos += System.nanoTime() - began;
	}

	/**
	 * Your gloves on your first-person arm ({@code PlayerRendererCosmeticsMixin}, right after Minecraft drew that arm, posed as
	 * it drew it: only while the arm shows), OpenGL's model view at the model's origin: the bones that hang from that arm, as
	 * the model wears them in third person.
	 */
	public static void drawHand(PlayerModel model, ClientPlayerEntity player, boolean right) {
		if (player.isInvisible() || !Cosmetics189.GUARD.on()) {
			return;
		}
		long began = System.nanoTime();
		try {
			Worn189 worn = Cosmetics189.worn(player);
			Worn189.Instance inst = worn == null || GLOVES < 0 ? null : worn.instances[GLOVES];
			Texture texture = inst == null ? null : inst.loaded.texture;
			if (inst == null || inst.pose == null || texture == null) {
				return;
			}
			int a = right ? CosmeticModel.RIGHT_ARM : CosmeticModel.LEFT_ARM;
			if ((inst.pose.model.anchorsUsed & 1 << a) == 0) {
				return;
			}
			pose(inst, worn.motion, began, true);
			frame(inst, inst.loaded.item, System.currentTimeMillis());
			GlStateManager.color4f(1, 1, 1, 1);
			GlStateManager.bindTexture(texture.glId());
			boolean blend = inst.loaded.translucent;
			if (blend) {
				GlStateManager.enableBlend();
				GlStateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
			}
			GlStateManager.pushMatrix();
			ModelPart arm = right ? model.rightArm : model.leftArm;
			arm.transform(0.0625F);
			boolean normalize = fitArm(arm, right, true);
			Cosmetics189.vertices += inst.draw(a, 0);
			if (normalize) {
				GlStateManager.disableNormalize();
			}
			GlStateManager.popMatrix();
			if (blend) {
				GlStateManager.disableBlend();
			}
		} catch (RuntimeException | LinkageError e) {
			Cosmetics189.failed(e);
		}
		Cosmetics189.drawNanos += System.nanoTime() - began;
	}
	static void pose(Worn189.Instance inst, int motion, long now, boolean animate) {
		if (inst.pose == null || !inst.animated && inst.posedAt != Long.MIN_VALUE) {
			return;
		}
		// Never posed yet (posedAt is MIN_VALUE): posed now. "now - MIN_VALUE" overflows to a negative number, which kept every
		// model in its rest pose: animations never played, only the texture frames changed.
		if (inst.posedAt != Long.MIN_VALUE && now - inst.posedAt < 2_000_000L || inst.posedAt != Long.MIN_VALUE && (!animate || !Cosmetics189.mayPose())) {
			return;
		}
		inst.posedAt = now;
		Cosmetics189.poses++;
		double seconds = inst.seconds(now);
		inst.pose.pose(motion, seconds, seconds);
	}

	static void frame(Worn189.Instance inst, ModelItem item, long wall) {
		int frames = item.frames();
		float scale = 1F / frames;
		int frame = 0;
		if (frames > 1) {
			long cycle = item.cycleMs();
			long t = cycle <= 0 ? 0 : wall % cycle;
			while (frame < frames - 1 && t >= item.frameMs(frame)) {
				t -= item.frameMs(frame);
				frame++;
			}
		}
		inst.frameScale = scale;
		inst.frameV = frame * scale;
	}

	/**
	 * Models are made on Steve's 4 px arms. On a narrower arm (Alex's 3 px, a slim skin), gloves are narrowed to it from the arm's
	 * inner side (where Minecraft's two arm shapes meet the body), so they sit on the arm, not a pixel out in the air; anything else
	 * on an arm (a shield) moves in to its middle, as Minecraft moves a held item. True when it narrowed: normals are normalized
	 * then (OpenGL's rescale doesn't undo an uneven scale) until the caller turns that off.
	 */
	static boolean fitArm(ModelPart arm, boolean right, boolean gloves) {
		if (arm.boxes == null || arm.boxes.isEmpty()) {
			return false;
		}
		Box box = arm.boxes.get(0);
		float width = box.maxX - box.minX;
		if (!(width > 0 && width < 4)) {
			return false;
		}
		float inner = (right ? box.maxX : box.minX) * 0.0625F;
		if (!gloves) {
			GlStateManager.translatef((right ? 1 : -1) * (4 - width) / 32.0F, 0.0F, 0.0F);
			return false;
		}
		GlStateManager.translatef(inner, 0.0F, 0.0F);
		GlStateManager.scalef(width / 4.0F, 1.0F, 1.0F);
		GlStateManager.translatef(-inner, 0.0F, 0.0F);
		GlStateManager.enableNormalize();
		return true;
	}

	/**
	 * How far a seated pet goes down from its seat on a classic arm's sleeve (blocks): half a pixel on a slim arm, whose top is
	 * that much lower; three quarters of a pixel up with a chestplate, onto its shoulder pad (Minecraft's armour is a pixel out).
	 */
	static float petDrop(PlayerModel model, boolean chestArmour) {
		if (chestArmour) {
			return -0.75F * 0.0625F;
		}
		ModelPart arm = model.rightArm;
		Box box = arm.boxes == null || arm.boxes.isEmpty() ? null : arm.boxes.get(0);
		return box != null && box.maxX - box.minX < 4 ? 0.5F * 0.0625F : 0.0F;
	}

	static ModelPart part(PlayerModel model, int anchor) {
		return switch (anchor) {
			case CosmeticModel.HEAD -> model.head;
			case CosmeticModel.RIGHT_ARM -> model.rightArm;
			case CosmeticModel.LEFT_ARM -> model.leftArm;
			case CosmeticModel.RIGHT_LEG -> model.rightLeg;
			case CosmeticModel.LEFT_LEG -> model.leftLeg;
			default -> model.body;
		};
	}

	@Override
	public boolean colorsWhenDamaged() {
		return true;
	}
}
