package com.flintclient.legacy.mods;

import com.flintclient.client.control.hud.render.HudLooks;
import com.flintclient.legacy.mixin.InteractionManagerAccessor;
import com.flintclient.legacy.module.HudBackend;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.BlockState;
import net.minecraft.client.ClientPlayerInteractionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.HitResult;

/**
 * The block Minecraft outlines (within your reach, never through a wall): its item as middle-click picks it, its name, and how
 * far it is mined. A block made to pass for another is named as the one it passes for unless you are in creative or spectator
 * (a trapped chest as a chest, a silverfish block as its stone), as 26.x's {@code BlockCamouflage} does. The shared view draws
 * it. The 1.8.9 backend of Block Indicator.
 */
public final class BlockIndicator extends HudBackend {
	private static final HudLooks.Block LOOK = new HudLooks.Block();
	private static BlockState lastState;
	private static boolean lastSeesThrough;

	public BlockIndicator() {
		super("block_indicator", "blockindicator");
	}

	/** What to show, or null with no block outlined. Allocates only when the block looked at changes. */
	public static HudLooks.Block look() {
		Minecraft mc = Minecraft.getInstance();
		LocalClientPlayerEntity p = mc.player;
		HitResult hit = mc.crosshairTarget;
		if (mc.world == null || p == null || hit == null || hit.type != HitResult.Type.BLOCK || hit.getPos() == null) {
			return null;
		}
		BlockPos pos = hit.getPos();
		BlockState state = mc.world.getBlockState(pos);
		Block block = state.getBlock();
		if (block.getMaterial() == Material.AIR) {
			return null;
		}
		boolean seesThrough = p.abilities.creativeMode || p.isSpectator();
		if (state != lastState || seesThrough != lastSeesThrough) {
			lastState = state;
			lastSeesThrough = seesThrough;
			ItemStack icon = seesThrough ? null : disguise(block, block.getMetadataFromState(state));
			if (icon == null) {
				icon = pick(mc, block, pos);
			}
			LOOK.icon = icon;
			LOOK.name = icon != null ? icon.getHoverName() : block.getName();
		}
		LOOK.percent = -1;
		ClientPlayerInteractionManager im = mc.interactionManager;
		if (im != null && im.isMiningBlock()) {
			InteractionManagerAccessor at = (InteractionManagerAccessor) im;
			if (pos.equals(at.flint$miningTarget())) {
				LOOK.percent = Math.max(0, Math.min(100, Math.round(at.flint$miningProgress() * 100)));
			}
		}
		return LOOK;
	}

	/** The block as middle-click picks it (Minecraft's own rule), or null when it has no item. */
	private static ItemStack pick(Minecraft mc, Block block, BlockPos pos) {
		Item item = block.getPickItem(mc.world, pos);
		if (item == null) {
			return null;
		}
		Block metaFrom = item instanceof BlockItem && !block.hasPickItemMetadata() ? Block.byItem(item) : block;
		return new ItemStack(item, 1, metaFrom.getPickItemMetadata(mc.world, pos));
	}

	/** What a disguised block passes for, or null when it isn't one. */
	private static ItemStack disguise(Block block, int meta) {
		if (block == Blocks.TRAPPED_CHEST) {
			return new ItemStack(Blocks.CHEST);
		}
		if (block == Blocks.MONSTER_EGG) {
			switch (meta) {
				case 1:
					return new ItemStack(Blocks.COBBLESTONE);
				case 2:
				case 3:
				case 4:
				case 5:
					return new ItemStack(Blocks.STONE_BRICKS, 1, meta - 2);
				default:
					return new ItemStack(Blocks.STONE);
			}
		}
		return null;
	}
}
