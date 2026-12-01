package com.flintclient.legacy.mixin;

import net.minecraft.client.resource.pack.ResourcePacks;
import net.minecraft.resource.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A resource pack's icon texture, once {@code bindIcon} made it (Pack Display draws it, as the Resource Packs screen does). */
@Mixin(ResourcePacks.UnopenedPack.class)
public interface UnopenedPackAccessor {
	@Accessor("iconLocation")
	Identifier flint$iconLocation();
}
