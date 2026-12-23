package com.flintclient.client.mixin.fx;

import com.flintclient.client.control.fx.SamplerBias;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Minecraft's Vulkan sampler is made with a level-of-detail bias of 0, always: Flint's HD cape sampler gets its bias (half a
 * mip level sharper, as on OpenGL) here, while it is made ({@link SamplerBias}). Every other sampler keeps Minecraft's 0.
 */
@Mixin(VulkanGpuSampler.class)
abstract class VulkanSamplerBiasMixin {
	@ModifyArg(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/vulkan/VkSamplerCreateInfo;mipLodBias(F)Lorg/lwjgl/vulkan/VkSamplerCreateInfo;",
		remap = false))
	private static float flint$capeBias(float minecrafts) {
		return SamplerBias.forSampler(minecrafts);
	}
}
