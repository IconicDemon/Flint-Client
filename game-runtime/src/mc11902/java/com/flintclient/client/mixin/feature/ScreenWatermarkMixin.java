package com.flintclient.client.mixin.feature;

import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Minecraft 1.19.x draws the Flint watermark from {@code ScreenContainerFrameMixin}, whose wrapper replaces GameRenderer's call
 * to Screen.render: a second hook on that call found nothing left to hook and never ran (round 12). Kept empty so the shared
 * mixin list holds.
 */
@Mixin(GameRenderer.class)
abstract class ScreenWatermarkMixin {
}
