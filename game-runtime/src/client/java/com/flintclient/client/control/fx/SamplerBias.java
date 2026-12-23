package com.flintclient.client.control.fx;

/**
 * A level-of-detail bias for the next sampler Flint makes, on a backend whose samplers take one only when made. Minecraft's
 * Vulkan backend (26.2 and later) makes every sampler with {@code mipLodBias} 0 and can't change it afterwards, so HD capes,
 * which are half a level sharper on OpenGL ({@code glSamplerParameterf} on the sampler made), were drawn half a mip level
 * softer on Vulkan (bug 8, 1.0.9: the owner plays 26.4 on Vulkan). Flint sets the bias here around its own
 * {@code createSampler} call; the {@code VulkanSamplerBiasMixin} of each 26.x line reads it while that sampler is made.
 * Minecraft's own samplers are made with nothing set (0, as before). Render thread only (samplers are made there).
 */
public final class SamplerBias {
	private static float pending;

	private SamplerBias() {
	}

	/** Makes {@code make}'s sampler with {@code bias} on a backend that takes it at creation (Vulkan); OpenGL ignores it here. */
	public static <T> T with(float bias, java.util.function.Supplier<T> make) {
		pending = bias;
		try {
			return make.get();
		} finally {
			pending = 0F;
		}
	}

	/** The bias for the sampler being made: {@code minecrafts} (Minecraft's own, 0) unless Flint set one for it. */
	public static float forSampler(float minecrafts) {
		float bias = pending;
		return bias != 0F ? bias : minecrafts;
	}
}
