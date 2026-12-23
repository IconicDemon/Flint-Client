package com.flintclient.client;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class PseudoTargetsTest {
	private static final String YGG = "com.mojang.authlib.yggdrasil.YggdrasilMinecraftSessionService";
	private static final String SERVICES = "com.mojang.authlib.services.MinecraftServicesSessionService";

	private static boolean keep(String target, Set<String> present) {
		return FlintMixinPlugin.pseudoTargetPresent(target, FlintMixinPlugin.AUTHLIB_JOIN_TARGETS, present::contains);
	}

	@Test
	void authlibWithJoinServerInYggdrasilKeepsOnlyThatTarget() {
		// authlib 7.x / 9.x: 1.21.x, 26.1.x, 26.2
		Set<String> present = Set.of(YGG);
		assertTrue(keep(YGG, present));
		assertFalse(keep(SERVICES, present));
	}

	@Test
	void authlibWithJoinServerInServicesKeepsOnlyThatTarget() {
		// authlib 10.x / 13.x: 26.3, 26.4.x
		Set<String> present = Set.of(SERVICES);
		assertTrue(keep(SERVICES, present));
		assertFalse(keep(YGG, present));
	}

	@Test
	void bothPresentKeepsBoth() {
		Set<String> present = Set.of(YGG, SERVICES);
		assertTrue(keep(YGG, present));
		assertTrue(keep(SERVICES, present));
	}

	@Test
	void aLookupThatFindsNothingKeepsBothSoTheRetryIsNeverLost() {
		Set<String> present = Set.of();
		assertTrue(keep(YGG, present));
		assertTrue(keep(SERVICES, present));
	}

	@Test
	void theTargetListMatchesTheMixinsDeclaredTargets() {
		assertTrue(FlintMixinPlugin.AUTHLIB_JOIN_TARGETS.contains(YGG));
		assertTrue(FlintMixinPlugin.AUTHLIB_JOIN_TARGETS.contains(SERVICES));
	}
}
