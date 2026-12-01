package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.Features;
import com.flintclient.client.control.feature.HitConfirm;
import com.flintclient.client.control.feature.ParticleAmounts;
import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleManager;
import net.minecraft.client.entity.particle.Particle;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.ArmorStandEntity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.entity.particle.ParticleType;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Vec3d;

/**
 * Particle Changer on 1.8.9: critical and enchanted hit particles times the multipliers. 1.8.9 makes both through one call (an
 * emitter on the entity hit, from your own attack or the server's hit animation), so each emitter Minecraft makes is made that many
 * times. Always sharpness and Always crits, as on the other lines, wait for the server to confirm the hit: your swing notes the
 * target, and the particles come with the server's hurt for it ({@link HitConfirm}), so holograms, NPCs and armour stands never get
 * them. Also the first-person filters (eating crumbs, potion swirls, see-through near your eyes) and each kind's amount, size and
 * tint, as on the other lines.
 */
public final class ParticleChanger extends Module {
	/** A particle that can be told its kind fades out (mixin.ParticleOpacity189Mixin). */
	public interface Fading {
		void flint$setFades(boolean fades);
	}

	public final Setting.Int crits = integer(VisualMods.ParticleChanger.CRITS);
	public final Setting.Int sharpness = integer(VisualMods.ParticleChanger.SHARPNESS);
	public final Setting.Bool alwaysSharpness = bool(VisualMods.ParticleChanger.ALWAYS_SHARPNESS);
	public final Setting.Bool alwaysCrit = bool(VisualMods.ParticleChanger.ALWAYS_CRIT);
	public final Setting.Int eating = integer(VisualMods.ParticleChanger.EATING);
	public final Setting.Int effects = integer(VisualMods.ParticleChanger.EFFECTS);
	public final Setting.Int filterDistance = integer(VisualMods.ParticleChanger.FILTER_DISTANCE);
	public final Setting.Bool opacityOn = bool(VisualMods.ParticleChanger.OPACITY_ON);
	public final Setting.Int opacity = integer(VisualMods.ParticleChanger.OPACITY);
	public final Setting.Int opacityDistance = integer(VisualMods.ParticleChanger.OPACITY_DISTANCE);
	/** While Flint makes a kind's extra copies (they aren't multiplied again). */
	private boolean adding;

	private final HitConfirm hits = new HitConfirm();
	private Object hitsWorld;

	public ParticleChanger() {
		super(VisualMods.ParticleChanger.ID, "particle_changer");
		reads(VisualMods.ParticleChanger.AMOUNTS, VisualMods.ParticleChanger.SIZES, VisualMods.ParticleChanger.TINTED,
			VisualMods.ParticleChanger.TINT_COLOR, VisualMods.ParticleChanger.TINT_CHROMA, VisualMods.ParticleChanger.FADED);
	}

	/** How many emitters of {@code type} to make in all for the one Minecraft makes (1 for other kinds). */
	public int emitters(ParticleType type) {
		if (type == ParticleType.CRIT) {
			return crits.value();
		}
		if (type == ParticleType.CRIT_MAGIC) {
			return sharpness.value();
		}
		return 1;
	}

	/** You attacked {@code target} (from the interaction manager). */
	public void attacked(PlayerEntity player, Entity target) {
		if (!enabled() || player == null || target == null) {
			return;
		}
		int extras = 0;
		if (target instanceof LivingEntity && !(target instanceof ArmorStandEntity)) {
			ItemStack held = player.inventory.getSelectedItem();
			if (alwaysSharpness.on() && held != null && held.hasEnchantments()) {
				extras |= HitConfirm.SHARPNESS;
			}
			// A real critical hit already shows its own crit particles.
			boolean realCrit = player.fallDistance > 0 && !player.onGround && !player.isClimbing() && !player.isInWater() && player.vehicle == null;
			if (alwaysCrit.on() && !realCrit) {
				extras |= HitConfirm.CRIT;
			}
		}
		hitsWorld = player.world;
		hits.swung(target.getNetworkId(), Features.nowMs(), extras);
	}

	/** The server's entity event {@code id} for {@code e} (2: it was hurt). */
	public void event(LivingEntity e, byte id) {
		if (id != 2 || !enabled() || e == null || e.world == null || !e.world.isClient) {
			return;
		}
		if (e.world != hitsWorld) {
			hits.reset();
			return;
		}
		int extras = hits.landed(e.getNetworkId(), Features.nowMs());
		Minecraft mc = Minecraft.getInstance();
		if ((extras & HitConfirm.SHARPNESS) != 0) {
			mc.particleManager.addEmitter(e, ParticleType.CRIT_MAGIC);
			qaSharpBursts++;
		}
		if ((extras & HitConfirm.CRIT) != 0) {
			mc.particleManager.addEmitter(e, ParticleType.CRIT);
			qaCritBursts++;
		}
	}

	/** The id a kind of particle is set under ({@code minecraft:magicCrit}). */
	private static String id(ParticleType type) {
		return "minecraft:" + type.getKey();
	}

	/**
	 * {@code ParticleManager.addParticle}, before particle {@code typeId} is made at ({@code x}, {@code y}, {@code z}): false leaves
	 * it out (the first-person filter, or its kind's amount); a kind shown more often gets its extra copies here.
	 */
	public boolean create(ParticleManager manager, int typeId, double x, double y, double z, double xd, double yd, double zd, int[] params) {
		if (adding || !enabled()) {
			return true;
		}
		ParticleType type = ParticleType.byId(typeId);
		if (type == null) {
			return true;
		}
		if (!visible(type, x, y, z)) {
			return false;
		}
		java.util.Map<String, Integer> amounts = state().values(VisualMods.ParticleChanger.AMOUNTS);
		Integer percent = amounts.isEmpty() ? null : amounts.get(id(type));
		if (percent == null || percent == 100) {
			return true;
		}
		int copies = ParticleAmounts.copies(percent, Math.random());
		if (copies <= 0) {
			return false;
		}
		adding = true;
		try {
			for (int i = 1; i < copies; i++) {
				manager.addParticle(typeId, x, y, z, xd, yd, zd, params);
			}
		} finally {
			adding = false;
		}
		return true;
	}

	/** The particle {@code addParticle} made: its kind's size and tint. */
	public void made(int typeId, Particle particle) {
		if (particle == null || !enabled()) {
			return;
		}
		java.util.Map<String, Integer> sizes = state().values(VisualMods.ParticleChanger.SIZES);
		java.util.List<String> tinted = state().ids(VisualMods.ParticleChanger.TINTED);
		java.util.List<String> faded = state().ids(VisualMods.ParticleChanger.FADED);
		if (sizes.isEmpty() && tinted.isEmpty() && faded.isEmpty()) {
			return;
		}
		ParticleType type = ParticleType.byId(typeId);
		if (type == null) {
			return;
		}
		String id = id(type);
		Integer size = sizes.get(id);
		if (size != null && size != 100) {
			particle.multiplySize(size / 100.0F);
		}
		if (faded.contains(id) && (Object) particle instanceof Fading) {
			((Fading) (Object) particle).flint$setFades(true);
		}
		if (tinted.contains(id)) {
			int rgb = ParticleAmounts.tint(state().rgb(VisualMods.ParticleChanger.TINT_COLOR), state().bool(VisualMods.ParticleChanger.TINT_CHROMA),
				System.currentTimeMillis());
			particle.setColor((rgb >> 16 & 255) / 255.0F, (rgb >> 8 & 255) / 255.0F, (rgb & 255) / 255.0F);
		}
	}

	/**
	 * The first-person filter, as on the other lines: in first person, eating and item crumbs and (within 2 blocks) potion swirls
	 * in the filter area (your face, your body, or that many blocks ahead) show only their share.
	 */
	private boolean visible(ParticleType type, double x, double y, double z) {
		Minecraft mc = Minecraft.getInstance();
		Entity camera = mc.getCamera();
		if (camera == null || mc.options.perspective != 0) {
			return true;
		}
		String key = type.getKey();
		boolean crumbs = "iconcrack".equals(key);
		boolean swirls = "spell".equals(key) || "instantSpell".equals(key) || "mobSpell".equals(key) || "mobSpellAmbient".equals(key);
		if (!crumbs && !swirls || !inFilterArea(camera, filterDistance.value(), x, y, z)) {
			return true;
		}
		if (crumbs) {
			return !filtered(eating.value());
		}
		return camera.squaredDistanceTo(x, y, z) >= 4.0 || !filtered(effects.value());
	}

	private static boolean filtered(int visibility) {
		double keep = visibility >= 100 ? 1 : visibility <= 0 ? 0 : visibility <= 50 ? (visibility / 100.0) * (visibility / 100.0) : visibility / 100.0;
		return keep < 1 && (keep <= 0 || Math.random() >= keep);
	}

	/** Whether ({@code x}, {@code y}, {@code z}) is in the filter area: 1 your face, 2 your body, more that many blocks ahead too. */
	private static boolean inFilterArea(Entity camera, int distance, double x, double y, double z) {
		Vec3d view = camera.getRotationVector(1.0F);
		double viewLength = Math.sqrt(view.x * view.x + view.z * view.z);
		if (viewLength < 1.0E-4) {
			return distance >= 1 && camera.squaredDistanceTo(x, y, z) < 1.0;
		}
		if (distance <= 0) {
			return false;
		}
		double lookX = view.x / viewLength;
		double lookZ = view.z / viewLength;
		double deltaX = x - camera.x;
		double deltaZ = z - camera.z;
		double forward = deltaX * lookX + deltaZ * lookZ;
		double side = deltaX * lookZ - deltaZ * lookX;
		if (Math.abs(side) > 0.85) {
			return false;
		}
		double feetY = camera.y;
		boolean inBodyBlock = forward >= -0.75 && forward <= 0.85;
		double eyeOffset = y - (camera.y + camera.getEyeHeight());
		boolean inFace = inBodyBlock && eyeOffset >= -0.9 && eyeOffset <= 0.75;
		if (distance == 1) {
			return inFace;
		}
		boolean inBody = inBodyBlock && y >= feetY - 1.1 && y <= feetY + 2.1;
		if (distance == 2) {
			return inFace || inBody;
		}
		double reach = 0.85 + distance - 2.0;
		boolean ahead = forward > 0.85 && forward <= reach && y >= feetY - 1.1 && y <= feetY + 2.1;
		return inFace || inBody || ahead;
	}

	/**
	 * Particle opacity: {@code alpha} for a particle at camera-relative ({@code dx}, {@code dy}, {@code dz}), see-through near your
	 * eyes in first person when asked.
	 */
	public float alpha(double dx, double dy, double dz, float alpha) {
		if (!enabled() || !opacityOn.on() || opacity.value() >= 100) {
			return alpha;
		}
		Minecraft mc = Minecraft.getInstance();
		int distance = opacityDistance.value();
		if (mc.options.perspective != 0 || distance <= 0 || dx * dx + dy * dy + dz * dz > (double) distance * distance) {
			return alpha;
		}
		return alpha * opacity.value() / 100.0F;
	}

	private static int qaSharpBursts;
	private static int qaCritBursts;

	/** QA: how many Always sharpness and Always crits bursts confirmed hits have shown. */
	public static String qaHitParticles() {
		return "sharpBursts=" + qaSharpBursts + " critBursts=" + qaCritBursts;
	}
}
