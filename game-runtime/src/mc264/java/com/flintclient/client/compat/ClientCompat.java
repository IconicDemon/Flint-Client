package com.flintclient.client.compat;

import com.flintclient.client.control.platform.Mc263Nametags;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.debug.DebugGroup;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.client.gui.components.debug.DebugScreenEntryList;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.renderer.MapRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.MapRenderState;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.CommonColors;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.DyeColor;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The client calls (dye colours, text walks, UI sounds, maps, deferred tooltips, the inventory's player, debug screen entries)
 * that 26.4 changed, the same signatures in every 26.x overlay. 26.4: a dye's colours moved to tables keyed by dye; a text
 * walk stops at 65536 characters unless asked not to; UI sounds take a holder; maps are submitted; deferred tooltips take the
 * pointer from the graphics; the inventory's player moved to the friends screen's portrait (facing the pointer from its eyes);
 * debug screen entries are keys of a client registry and their lines go in typed groups.
 */
public final class ClientCompat {
	/** The debug screen groups Flint's lines go in, one per name (a group is known by its instance). */
	private static final Map<Identifier, DebugGroup> GROUPS = new ConcurrentHashMap<>();

	private ClientCompat() {
	}

	/** A dye's colour as its textures are tinted with (a sheep's wool, a shulker box), ARGB. */
	public static int dyeColor(DyeColor dye) {
		return CommonColors.TEXTURE_TINT_COLORS.pick(dye);
	}

	/** Walks {@code text}'s pieces with their styles from {@code style}, however long it is, until {@code consumer} answers. */
	public static <T> Optional<T> visit(FormattedText text, FormattedText.StyledContentConsumer<T> consumer, Style style) {
		return text.visitUnbounded(consumer, style);
	}

	/** {@code sound} played as a UI sound (no position, the UI volume). */
	public static SimpleSoundInstance uiSound(SoundEvent sound, float pitch, float volume) {
		return SimpleSoundInstance.forUI(Holder.direct(sound), pitch, volume);
	}

	/** Submits a map (its extracted state) to be drawn with {@code pose}. */
	public static void submitMap(MapRenderer renderer, MapRenderState state, PoseStack pose, SubmitNodeCollector collector, boolean inFrame,
		int light) {
		renderer.submit(state, pose, collector, inFrame, light);
	}

	/** Draws the tooltip set for the next frame now (Minecraft draws a deferred tooltip only for screens). */
	public static void drawDeferred(GuiGraphicsExtractor graphics) {
		graphics.extractDeferredElements();
	}

	/**
	 * {@code entity} drawn in the box from ({@code x0}, {@code y0}) to ({@code x1}, {@code y1}) as the inventory draws the
	 * player, {@code size} pixels a block, facing the point ({@code mouseX}, {@code mouseY}). 26.4's portrait faces the
	 * graphics' whole-pixel pointer from the entity's eyes; this is 26.3's inventory drawing, which faces any point from the
	 * box's centre (the HUD's Player Model aims its head with it), on 26.4's graphics.
	 */
	public static void entityFollowsMouse(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, int size, float yOffset, float mouseX,
		float mouseY, LivingEntity entity) {
		float centerX = (x0 + x1) / 2.0F;
		float centerY = (y0 + y1) / 2.0F;
		float yaw = (float) Math.atan((centerX - mouseX) / 40.0F);
		float pitch = (float) Math.atan((centerY - mouseY) / 40.0F);
		Quaternionf rotation = new Quaternionf().rotateZ((float) Math.PI);
		Quaternionf cameraAngle = new Quaternionf().rotateX(pitch * 20.0F * ((float) Math.PI / 180.0F));
		rotation.mul(cameraAngle);
		EntityRenderState state = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity).createRenderState(entity, 1.0F);
		state.shadowPieces.clear();
		state.outlineColor = 0;
		if (state instanceof LivingEntityRenderState living) {
			living.bodyRot = 180.0F + yaw * 20.0F;
			living.yRot = yaw * 20.0F;
			living.xRot = living.pose != Pose.FALL_FLYING ? -pitch * 20.0F : 0.0F;
			living.boundingBoxWidth /= living.scale;
			living.boundingBoxHeight /= living.scale;
			living.scale = 1.0F;
		}
		Vector3f translation = new Vector3f(0.0F, state.boundingBoxHeight / 2.0F + yOffset, 0.0F);
		// Your picture is not you in the world: no nametag over it (as the inventory's, mixin.feature.InventoryDollMixin on 26.3).
		Mc263Nametags.picture(true);
		try {
			graphics.entity(state, size, translation, rotation, cameraAngle, x0, y0, x1, y1);
		} finally {
			Mc263Nametags.picture(false);
		}
	}

	/**
	 * Adds a debug screen entry to Minecraft's. 26.4's entries live in a client registry filled and frozen at start-up, so
	 * Flint's are added there, at the end of Minecraft's bootstrap (mixin.feature.DebugScreenEntriesInvoker): nothing is left
	 * to do now.
	 */
	public static void registerDebugEntry(Identifier id, DebugScreenEntry entry) {
	}

	public static DebugScreenEntryStatus debugStatus(DebugScreenEntryList list, Identifier id) {
		return list.getStatus(key(id));
	}

	public static void setDebugStatus(DebugScreenEntryList list, Identifier id, DebugScreenEntryStatus status) {
		list.setStatus(key(id), status);
	}

	/** Adds a line to the debug screen's group {@code group} (lines of one group are shown together, with no title). */
	public static void addDebugLine(DebugScreenDisplayer lines, Identifier group, String line) {
		lines.addToGroup(GROUPS.computeIfAbsent(group, name -> DebugGroup.Builder.titleless().build()), line);
	}

	private static ResourceKey<DebugScreenEntry> key(Identifier id) {
		return ResourceKey.create(BuiltInClientRegistries.DEBUG_SCREEN_ENTRY.key(), id);
	}
}
