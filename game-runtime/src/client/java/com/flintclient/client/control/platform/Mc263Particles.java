package com.flintclient.client.control.platform;

import com.flintclient.client.FlintClient;
import com.flintclient.client.control.feature.Mods;
import com.flintclient.client.control.feature.ParticleAmounts;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.VisualMods.ParticleChanger;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import org.jspecify.annotations.Nullable;

/**
 * Particle Changer per kind of particle: its amount (none, fewer or more of it: more are made as copies of the one Minecraft makes,
 * which its own randomness spreads), its size and a tint in place of its colour. Off, or with nothing set for a kind, Minecraft's
 * own particle is untouched. Fault-isolated; looks a kind's id up once.
 */
public final class Mc263Particles {
	private static final HookGuard GUARD = new HookGuard("particles per kind",
		(path, error) -> FlintClient.LOGGER.warn("Flint: the {} hook failed; it's off for this session", path, error));
	private static final int PARTICLES = Mods.index(ParticleChanger.ID);
	private static final Map<ParticleType<?>, String> IDS = new IdentityHashMap<>();
	/** While Flint makes the extra copies (they aren't multiplied again). */
	private static boolean adding;

	private Mc263Particles() {
	}

	private static String id(ParticleOptions options) {
		ParticleType<?> type = options.getType();
		String id = IDS.get(type);
		if (id == null) {
			Object key = BuiltInRegistries.PARTICLE_TYPE.getKey(type);
			id = String.valueOf(key);
			IDS.put(type, id);
		}
		return id;
	}

	/**
	 * {@code ParticleEngine.createParticle}, before the particle is made: false leaves it out (its amount came out at none); for an
	 * amount over 100% the extra copies are made here.
	 */
	public static boolean create(ParticleEngine engine, ParticleOptions options, double x, double y, double z, double xd, double yd, double zd) {
		if (adding || !GUARD.on() || !Mods.on(PARTICLES)) {
			return true;
		}
		try {
			Map<String, Integer> amounts = Mods.state(PARTICLES).values(ParticleChanger.AMOUNTS);
			if (amounts.isEmpty()) {
				return true;
			}
			Integer percent = amounts.get(id(options));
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
					engine.createParticle(options, x, y, z, xd, yd, zd);
				}
			} finally {
				adding = false;
			}
			return true;
		} catch (RuntimeException | LinkageError e) {
			adding = false;
			GUARD.fail(e);
			return true;
		}
	}

	/** The particle {@code createParticle} made: its kind's size and tint. */
	public static void made(ParticleOptions options, @Nullable Particle particle) {
		if (particle == null || !GUARD.on() || !Mods.on(PARTICLES)) {
			return;
		}
		try {
			ModuleState s = Mods.state(PARTICLES);
			Map<String, Integer> sizes = s.values(ParticleChanger.SIZES);
			java.util.List<String> tinted = s.ids(ParticleChanger.TINTED);
			java.util.List<String> faded = s.ids(ParticleChanger.FADED);
			if (sizes.isEmpty() && tinted.isEmpty() && faded.isEmpty()) {
				return;
			}
			String id = id(options);
			Integer size = sizes.get(id);
			if (size != null && size != 100) {
				particle.scale(size / 100.0F);
			}
			if (faded.contains(id) && (Object) particle instanceof ParticleLife life) {
				life.flint$setFades(true);
			}
			if (particle instanceof SingleQuadParticle quad && tinted.contains(id)) {
				int rgb = ParticleAmounts.tint(s.rgb(ParticleChanger.TINT_COLOR), s.bool(ParticleChanger.TINT_CHROMA), System.currentTimeMillis());
				quad.setColor((rgb >> 16 & 255) / 255.0F, (rgb >> 8 & 255) / 255.0F, (rgb & 255) / 255.0F);
			}
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
		}
	}
}
