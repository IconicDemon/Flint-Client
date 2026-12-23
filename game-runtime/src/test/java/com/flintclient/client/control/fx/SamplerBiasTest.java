package com.flintclient.client.control.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class SamplerBiasTest {
	@Test
	void onlyTheSamplerFlintMakesGetsItsBias() {
		assertEquals(0F, SamplerBias.forSampler(0F), "Minecraft's own samplers keep their 0");
		assertEquals(-0.5F, SamplerBias.with(-0.5F, () -> SamplerBias.forSampler(0F)), "Flint's HD cape sampler: half a level sharper");
		assertEquals(0F, SamplerBias.forSampler(0F), "and the next one Minecraft makes is as before");
		assertEquals(0F, SamplerBias.with(0F, () -> SamplerBias.forSampler(0F)), "pixel art: no bias");
	}

	@Test
	void aFailedSamplerLeavesNoBiasBehind() {
		assertThrows(IllegalStateException.class, () -> SamplerBias.with(-0.5F, () -> {
			throw new IllegalStateException("no sampler");
		}));
		assertEquals(0F, SamplerBias.forSampler(0F));
	}
}
