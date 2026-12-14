package com.flintclient.qa.mixin;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** QA on 26.4: the command tree the server sent, which 26.4 keeps inside the connection's SuggestionBox. Dev only. */
@Mixin(CommandBox.class)
public interface CommandBoxAccessor {
	@Accessor("dispatcher")
	CommandDispatcher<?> flintqa$dispatcher();
}
