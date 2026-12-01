package com.flintclient.client.mixin.feature;

import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Animations' "Show thrown items at once": Minecraft skips drawing a thrown item (a pearl, snowball, egg, potion, eye of ender)
 * in its first 2 ticks while it is within 3.5 blocks of the camera, so your own throw pops into view a moment late; 1.8 drew it
 * at once. The check is "younger than 2 ticks and nearer than 12.25 (3.5 squared)": with the option on, that distance is made
 * impossible, so the item draws from its first frame. Visual only.
 *
 * <p>Where the check lives differs by line: in the thrown item renderer's draw up to 1.21.1, in the projectile's (and the eye
 * of ender's) "should render at this distance" from 1.21.2 on. Each of those classes uses 12.25 for this check only, so one
 * handler on the constant covers every line (none of them has it twice).
 */
@Mixin({ThrownItemRenderer.class, ThrowableProjectile.class, EyeOfEnder.class})
public abstract class ThrownNearCameraMixin {
	@com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "*", require = 0,
		at = @org.spongepowered.asm.mixin.injection.At(value = "CONSTANT", args = "doubleValue=12.25"))
	private double flint$showAtOnce(double nearSquared) {
		return com.flintclient.client.control.platform.Mc263LegacyHands.showThrownAtOnce() ? -1.0 : nearSquared;
	}
}
