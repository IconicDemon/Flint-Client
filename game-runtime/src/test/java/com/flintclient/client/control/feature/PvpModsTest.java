package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.PlayerMods.Crosshair;
import com.flintclient.client.control.model.mods.PlayerMods.DamageTint;
import org.junit.jupiter.api.Test;

/**
 * Damage Tint's hurt tint (kinds, fade steps, the overlay pixels, critical hits), Crosshair's share code (round trip, junk refused,
 * keys kept) and its colour by health.
 */
class PvpModsTest {
	@Test
	void tintLastsItsTimeAndFades() {
		ModuleState s = new ModuleState(DamageTint.DESCRIPTOR);
		s.set(DamageTint.FADE, true);
		HurtTints.clear();
		HurtTints.hurt(42, 100, HurtTints.FIRE);
		assertEquals(0, HurtTints.step(s, 42, 100, 0, 10, 10, false));
		int mid = HurtTints.step(s, 42, 105, 0, 5, 10, false);
		assertTrue(mid > 0 && mid < HurtTints.STEPS, "half way it has faded part way: " + mid);
		assertEquals(HurtTints.NONE, HurtTints.step(s, 42, 110, 0, 0, 10, false));
		assertEquals(HurtTints.FIRE, HurtTints.kind(42));
		// Longer tint time: still tinted after Minecraft's own flash is over.
		s.set(DamageTint.FADE_TIME, 30);
		assertNotEquals(HurtTints.NONE, HurtTints.step(s, 42, 120, 0, 0, 10, false));
		// No fade: full strength until it ends.
		s.set(DamageTint.FADE, false);
		assertEquals(0, HurtTints.step(s, 42, 125, 0, 0, 10, false));
		assertEquals(HurtTints.NONE, HurtTints.step(s, 42, 131, 0, 0, 10, false));
	}

	@Test
	void defaultsLookLikeMinecraft() {
		ModuleState s = new ModuleState(DamageTint.DESCRIPTOR);
		HurtTints.clear();
		HurtTints.hurt(11, 0, HurtTints.FIRE);
		// Minecraft's red at 30% for its 10 ticks, at full strength throughout, whatever the kind.
		for (int t = 0; t < 10; t++) {
			assertEquals(0, HurtTints.step(s, 11, t, 0.5F, 10 - t, 10, false));
		}
		assertEquals(HurtTints.NONE, HurtTints.step(s, 11, 10, 0, 0, 10, false));
		assertEquals(0xB3FF0000, HurtTints.pixel(s, HurtTints.FIRE, 0));
	}

	@Test
	void shortTintEndsBeforeMinecraftsFlash() {
		ModuleState s = new ModuleState(DamageTint.DESCRIPTOR);
		HurtTints.clear();
		s.set(DamageTint.FADE_TIME, 4);
		HurtTints.hurt(5, 200, HurtTints.HIT);
		assertNotEquals(HurtTints.NONE, HurtTints.step(s, 5, 202, 0, 8, 10, false));
		assertEquals(HurtTints.NONE, HurtTints.step(s, 5, 206, 0, 4, 10, false));
	}

	@Test
	void hurtWithoutEventFollowsMinecraftsCountdown() {
		ModuleState s = new ModuleState(DamageTint.DESCRIPTOR);
		HurtTints.clear();
		assertEquals(0, HurtTints.step(s, 7, 50, 0, 10, 10, false));
		assertEquals(HurtTints.NONE, HurtTints.step(s, 7, 50, 0, 0, 10, false));
		assertEquals(HurtTints.HIT, HurtTints.kind(7));
	}

	@Test
	void dyingKeepsFadesOrDrops() {
		ModuleState s = new ModuleState(DamageTint.DESCRIPTOR);
		HurtTints.clear();
		assertEquals(0, HurtTints.step(s, 9, 500, 0, 0, 10, true));
		s.set(DamageTint.DYING, 2);
		assertEquals(HurtTints.NONE, HurtTints.step(s, 9, 500, 0, 10, 10, true));
		s.set(DamageTint.DYING, 1);
		assertEquals(HurtTints.NONE, HurtTints.step(s, 9, 500, 0, 0, 10, true));
	}

	@Test
	void critUpgradesOnlyTheHitJustLanded() {
		HurtTints.clear();
		HurtTints.hurt(3, 10, HurtTints.HIT);
		HurtTints.crit(3, 11);
		assertEquals(HurtTints.CRIT, HurtTints.kind(3));
		HurtTints.hurt(4, 10, HurtTints.HIT);
		HurtTints.crit(4, 20);
		assertEquals(HurtTints.HIT, HurtTints.kind(4));
	}

	@Test
	void overlayPixelsHoldEachKindsColour() {
		ModuleState s = new ModuleState(DamageTint.DESCRIPTOR);
		// Minecraft's own red at 30%: alpha keeps 70% of the entity's colour.
		assertEquals(0xB3FF0000, HurtTints.pixel(s, HurtTints.HIT, 0));
		s.set(DamageTint.PER_TYPE, true);
		assertEquals(s.rgb(DamageTint.FIRE_COLOR), HurtTints.pixel(s, HurtTints.FIRE, 0) & 0xFFFFFF);
		assertTrue(HurtTints.pixel(s, HurtTints.FIRE, 15) >>> 24 > HurtTints.pixel(s, HurtTints.FIRE, 0) >>> 24, "fades toward the entity's own colour");
		long before = HurtTints.look(s);
		s.set(DamageTint.MAGIC_COLOR, 0x123456);
		assertNotEquals(before, HurtTints.look(s));
		assertEquals(HurtTints.KINDS, DamageTint.TYPE_COLORS.size());
	}

	@Test
	void shareCodeRoundTripsTheDesign() {
		ModuleState a = new ModuleState(Crosshair.DESCRIPTOR);
		a.set(Crosshair.TYPE, 3);
		a.set(Crosshair.COLOR, 0x00FF88);
		a.set(Crosshair.GAP, 7);
		a.set(Crosshair.DOT, true);
		a.set(Crosshair.HEALTH, CrosshairHealth.TARGET);
		a.set(Crosshair.EDIT_KEY, "key.keyboard.k");
		String code = CrosshairCode.encode(a);
		assertTrue(code.startsWith(CrosshairCode.PREFIX) && code.length() < 200, code);
		ModuleState b = new ModuleState(Crosshair.DESCRIPTOR);
		b.set(Crosshair.WIDTH, 40);
		b.set(Crosshair.EDIT_KEY, "key.keyboard.j");
		assertTrue(CrosshairCode.apply("  " + code + "\n", b));
		assertEquals(3, b.option(Crosshair.TYPE));
		assertEquals(0x00FF88, b.rgb(Crosshair.COLOR));
		assertEquals(7, b.integer(Crosshair.GAP));
		assertTrue(b.bool(Crosshair.DOT));
		assertEquals(Crosshair.WIDTH.defaultValue(), b.integer(Crosshair.WIDTH), "what the code leaves out is the default");
		assertEquals("key.keyboard.j", b.text(Crosshair.EDIT_KEY), "your own key stays");
		assertEquals(CrosshairCode.encode(a).length(), code.length());
	}

	@Test
	void shareCodeRefusesJunk() {
		ModuleState b = new ModuleState(Crosshair.DESCRIPTOR);
		b.set(Crosshair.GAP, 9);
		assertFalse(CrosshairCode.apply("hello", b));
		assertFalse(CrosshairCode.apply(CrosshairCode.PREFIX + "!!!", b));
		assertFalse(CrosshairCode.apply(CrosshairCode.PREFIX + "AAAA", b));
		assertFalse(CrosshairCode.apply(null, b));
		assertNull(CrosshairCode.read(CrosshairCode.PREFIX + "x".repeat(5000)));
		assertEquals(9, b.integer(Crosshair.GAP), "a code that isn't one changes nothing");
		// The default design's code puts every setting back.
		assertTrue(CrosshairCode.apply(CrosshairCode.encode(new ModuleState(Crosshair.DESCRIPTOR)), b));
		assertEquals(Crosshair.GAP.defaultValue(), b.integer(Crosshair.GAP));
	}

	@Test
	void healthColourRunsFromFullToLow() {
		ModuleState s = new ModuleState(Crosshair.DESCRIPTOR);
		s.set(Crosshair.COLOR, 0xFFFFFF);
		assertEquals(0xFFFFFF, CrosshairHealth.rgb(s, 1));
		assertEquals(s.rgb(Crosshair.HEALTH_MID), CrosshairHealth.rgb(s, 0.5F));
		assertEquals(s.rgb(Crosshair.HEALTH_LOW), CrosshairHealth.rgb(s, 0));
		assertEquals(s.rgb(Crosshair.HEALTH_LOW), CrosshairHealth.rgb(s, -3));
	}
}
