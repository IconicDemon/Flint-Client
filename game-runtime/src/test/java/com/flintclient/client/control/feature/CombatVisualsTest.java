package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.PlayerMods.DamageTint;
import com.flintclient.client.control.model.mods.PlayerMods.Hitbox;
import com.flintclient.client.control.model.mods.VisualMods.ParticleChanger;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Particles per kind (amounts, tint), Damage Tint's worked-out kinds and mace row, and the new settings' defaults (today's look). */
class CombatVisualsTest {
	@Test
	void amountsMakeTheirShare() {
		assertEquals(0, ParticleAmounts.copies(0, 0.0));
		assertEquals(1, ParticleAmounts.copies(100, 0.99));
		assertEquals(2, ParticleAmounts.copies(200, 0.5));
		assertEquals(3, ParticleAmounts.copies(250, 0.1));
		assertEquals(2, ParticleAmounts.copies(250, 0.9));
		assertEquals(1, ParticleAmounts.copies(30, 0.1));
		assertEquals(0, ParticleAmounts.copies(30, 0.5));
	}

	@Test
	void tintIsTheColourUnlessChroma() {
		assertEquals(0x00AAFF, ParticleAmounts.tint(0xFF00AAFF, false, 1234));
		assertEquals(ParticleAmounts.tint(0, true, 1000), ParticleAmounts.tint(0x123456, true, 5000));
	}

	@Test
	void guessedKinds() {
		assertEquals(HurtTints.PROJECTILE, HurtTints.guess(true, true, true, true, true));
		assertEquals(HurtTints.HIT, HurtTints.guess(false, true, false, true, false));
		assertEquals(HurtTints.FALL, HurtTints.guess(false, false, true, true, false));
		assertEquals(HurtTints.FIRE, HurtTints.guess(false, false, false, true, true));
		assertEquals(HurtTints.MAGIC, HurtTints.guess(false, false, false, false, true));
		assertEquals(HurtTints.HIT, HurtTints.guess(false, false, false, false, false));
	}

	@Test
	void maceHasItsOwnRowAndColour() {
		ModuleState s = new ModuleState(DamageTint.DESCRIPTOR);
		s.set(DamageTint.PER_TYPE, true);
		s.set(DamageTint.MACE_COLOR, 0x00FF00);
		assertEquals(8, HurtTints.MACE);
		assertEquals(0x00FF00, HurtTints.rgb(s, HurtTints.MACE));
		assertEquals(0x00FF00, HurtTints.pixel(s, HurtTints.MACE, 0) & 0xFFFFFF);
	}

	@Test
	void newSettingsKeepTodaysLook() {
		ModuleState hitbox = new ModuleState(Hitbox.DESCRIPTOR);
		assertEquals(0, hitbox.option(Hitbox.SHOW));
		assertFalse(hitbox.bool(Hitbox.DRAW_OVER));
		assertFalse(hitbox.bool(Hitbox.REMEMBER));
		assertEquals(0F, hitbox.decimal(Hitbox.EYE_WIDTH));
		for (Hitbox.Group group : Hitbox.GROUPS) {
			assertEquals(0F, hitbox.decimal(group.width()));
		}
		ModuleState particles = new ModuleState(ParticleChanger.DESCRIPTOR);
		assertTrue(particles.values(ParticleChanger.AMOUNTS).isEmpty());
		assertTrue(particles.ids(ParticleChanger.TINTED).isEmpty());
		assertTrue(particles.ids(ParticleChanger.FADED).isEmpty());
		assertTrue(particles.set(ParticleChanger.AMOUNTS, Map.of("minecraft:crit", 300)));
		assertEquals(300, particles.values(ParticleChanger.AMOUNTS).get("minecraft:crit"));
	}
}
