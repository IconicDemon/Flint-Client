package com.flintclient.client.mixin.fx;

import java.util.List;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.PostPass;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Color Saturation's post chain passes, for its uniforms (control/fx/ColorGrade on 1.21.1 and 1.19). */
@Mixin(PostChain.class)
public interface ColorGradeChainAccessor {
	@Accessor("passes")
	List<PostPass> flint$gradePasses();
}
