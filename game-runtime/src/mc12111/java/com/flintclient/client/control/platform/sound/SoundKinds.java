package com.flintclient.client.control.platform.sound;

import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What a block sounds like to Sound Physics, the kind its reflectivity and occlusion are set by: up to 26.3, Minecraft's
 * {@link SoundType} (26.4 made block sounds data, src/mc264's copy keys them by sound set). The same in every overlay up to
 * 26.3 and 1.21.x.
 */
final class SoundKinds {
	/** Minecraft's sound types, in {@code SoundPhysicsSettings.SOUND_TYPES} order (named in code: 1.21.x is obfuscated). */
	private static final SoundType[] TYPES = {SoundType.WOOD, SoundType.GRAVEL, SoundType.GRASS, SoundType.LILY_PAD, SoundType.STONE, SoundType.METAL,
		SoundType.GLASS, SoundType.WOOL, SoundType.SAND, SoundType.SNOW, SoundType.POWDER_SNOW, SoundType.LADDER, SoundType.ANVIL,
		SoundType.SLIME_BLOCK, SoundType.HONEY_BLOCK, SoundType.WET_GRASS, SoundType.CORAL_BLOCK, SoundType.BAMBOO, SoundType.BAMBOO_SAPLING,
		SoundType.SCAFFOLDING, SoundType.SWEET_BERRY_BUSH, SoundType.CROP, SoundType.HARD_CROP, SoundType.VINE, SoundType.NETHER_WART,
		SoundType.LANTERN, SoundType.STEM, SoundType.NYLIUM, SoundType.FUNGUS, SoundType.ROOTS, SoundType.SHROOMLIGHT, SoundType.WEEPING_VINES,
		SoundType.TWISTING_VINES, SoundType.SOUL_SAND, SoundType.SOUL_SOIL, SoundType.BASALT, SoundType.WART_BLOCK, SoundType.NETHERRACK,
		SoundType.NETHER_BRICKS, SoundType.NETHER_SPROUTS, SoundType.NETHER_ORE, SoundType.BONE_BLOCK, SoundType.NETHERITE_BLOCK,
		SoundType.ANCIENT_DEBRIS, SoundType.LODESTONE, SoundType.CHAIN, SoundType.NETHER_GOLD_ORE, SoundType.GILDED_BLACKSTONE, SoundType.CANDLE,
		SoundType.AMETHYST, SoundType.AMETHYST_CLUSTER, SoundType.SMALL_AMETHYST_BUD, SoundType.MEDIUM_AMETHYST_BUD, SoundType.LARGE_AMETHYST_BUD,
		SoundType.TUFF, SoundType.CALCITE, SoundType.DRIPSTONE_BLOCK, SoundType.POINTED_DRIPSTONE, SoundType.COPPER, SoundType.CAVE_VINES,
		SoundType.SPORE_BLOSSOM, SoundType.AZALEA, SoundType.FLOWERING_AZALEA, SoundType.MOSS_CARPET, SoundType.MOSS, SoundType.BIG_DRIPLEAF,
		SoundType.SMALL_DRIPLEAF, SoundType.ROOTED_DIRT, SoundType.HANGING_ROOTS, SoundType.AZALEA_LEAVES, SoundType.SCULK_SENSOR,
		SoundType.SCULK_CATALYST, SoundType.SCULK, SoundType.SCULK_VEIN, SoundType.SCULK_SHRIEKER, SoundType.GLOW_LICHEN, SoundType.DEEPSLATE,
		SoundType.DEEPSLATE_BRICKS, SoundType.DEEPSLATE_TILES, SoundType.POLISHED_DEEPSLATE, SoundType.FROGLIGHT, SoundType.FROGSPAWN,
		SoundType.MANGROVE_ROOTS, SoundType.MUDDY_MANGROVE_ROOTS, SoundType.MUD, SoundType.MUD_BRICKS, SoundType.PACKED_MUD, SoundType.HANGING_SIGN,
		SoundType.NETHER_WOOD_HANGING_SIGN, SoundType.BAMBOO_WOOD_HANGING_SIGN, SoundType.BAMBOO_WOOD, SoundType.NETHER_WOOD, SoundType.CHERRY_WOOD,
		SoundType.CHERRY_SAPLING, SoundType.CHERRY_LEAVES, SoundType.CHERRY_WOOD_HANGING_SIGN, SoundType.CHISELED_BOOKSHELF,
		SoundType.SUSPICIOUS_SAND, SoundType.SUSPICIOUS_GRAVEL, SoundType.DECORATED_POT, SoundType.DECORATED_POT_CRACKED};
	/** Each kind → its place in {@code SoundPhysicsSettings.SOUND_TYPES} (its reflectivity and occlusion settings). */
	static final Map<Object, Integer> INDICES = new IdentityHashMap<>();

	static {
		for (int i = 0; i < TYPES.length; i++) {
			INDICES.put(TYPES[i], i);
		}
	}

	private SoundKinds() {
	}

	/** What {@code state} sounds like (the sound thread asks for every block a ray meets: no allocation). */
	static Object of(BlockState state) {
		return state.getSoundType();
	}
}
