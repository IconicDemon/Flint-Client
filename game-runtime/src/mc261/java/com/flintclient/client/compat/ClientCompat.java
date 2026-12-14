package com.flintclient.client.compat;

import com.flintclient.client.mixin.feature.DebugScreenEntriesInvoker;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Optional;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.client.gui.components.debug.DebugScreenEntryList;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.MapRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.MapRenderState;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.DyeColor;

/**
 * The client calls (dye colours, text walks, UI sounds, maps, deferred tooltips, the inventory's player, debug screen entries)
 * that 26.4 changed, the same signatures in every 26.x overlay. Here, on 26.1 to 26.3, each is Minecraft's own call. The
 * legacy lines map these calls back to Minecraft's (src/mc12111/shared-sources.rules), so they have no copy of this class.
 */
public final class ClientCompat {
	private ClientCompat() {
	}

	/** A dye's colour as its textures are tinted with (a sheep's wool, a shulker box), ARGB. */
	public static int dyeColor(DyeColor dye) {
		return dye.getTextureDiffuseColor();
	}

	/** Walks {@code text}'s pieces with their styles from {@code style}, however long it is, until {@code consumer} answers. */
	public static <T> Optional<T> visit(FormattedText text, FormattedText.StyledContentConsumer<T> consumer, Style style) {
		return text.visit(consumer, style);
	}

	/** {@code sound} played as a UI sound (no position, the UI volume). */
	public static SimpleSoundInstance uiSound(SoundEvent sound, float pitch, float volume) {
		return SimpleSoundInstance.forUI(sound, pitch, volume);
	}

	/** Submits a map (its extracted state) to be drawn with {@code pose}. */
	public static void submitMap(MapRenderer renderer, MapRenderState state, PoseStack pose, SubmitNodeCollector collector, boolean inFrame,
		int light) {
		renderer.render(state, pose, collector, inFrame, light);
	}

	/** Draws the tooltip set for the next frame now (Minecraft draws a deferred tooltip only for screens). */
	public static void drawDeferred(GuiGraphicsExtractor graphics) {
		graphics.extractDeferredElements(0, 0, 0);
	}

	/**
	 * {@code entity} drawn in the box from ({@code x0}, {@code y0}) to ({@code x1}, {@code y1}) as the inventory draws the
	 * player, {@code size} pixels a block, facing the point ({@code mouseX}, {@code mouseY}).
	 */
	public static void entityFollowsMouse(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, int size, float yOffset, float mouseX,
		float mouseY, LivingEntity entity) {
		InventoryScreen.extractEntityInInventoryFollowsMouse(graphics, x0, y0, x1, y1, size, yOffset, mouseX, mouseY, entity);
	}

	/** Adds a debug screen entry to Minecraft's (once). */
	public static void registerDebugEntry(Identifier id, DebugScreenEntry entry) {
		DebugScreenEntriesInvoker.flint$register(id, entry);
	}

	public static DebugScreenEntryStatus debugStatus(DebugScreenEntryList list, Identifier id) {
		return list.getStatus(id);
	}

	public static void setDebugStatus(DebugScreenEntryList list, Identifier id, DebugScreenEntryStatus status) {
		list.setStatus(id, status);
	}

	/** Adds a line to the debug screen's group {@code group} (lines of one group are shown together). */
	public static void addDebugLine(DebugScreenDisplayer lines, Identifier group, String line) {
		lines.addToGroup(group, line);
	}
}
