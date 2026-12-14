package com.flintclient.client.control.platform.sound;

import com.flintclient.client.control.model.mods.SoundPhysicsSettings;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What a block sounds like to Sound Physics, the kind its reflectivity and occlusion are set by. Minecraft 26.4 made block
 * sounds data: a block names a sound set ({@link BlockState#getSounds()}, a registry key fixed in code; a data pack can
 * change the set's sounds, not which set a block has), where 26.3 gave it a {@code SoundType}. Each 26.3 type has the set
 * of the same name (AMETHYST is AMETHYST_BLOCK), and the sets whose blocks had another type on 26.3 take that one
 * ({@link #AS_ON_26_3}), so every block keeps the reflectivity and occlusion it had on 26.3.
 */
final class SoundKinds {
	/**
	 * The sound sets of {@code SoundPhysicsSettings.SOUND_TYPES} (26.3's SoundType names), in its order. Twisting vines had a
	 * type of its own that no block used (they sounded like weeping vines on 26.3 too), and 26.4 dropped it: no set (null).
	 */
	private static final List<ResourceKey<BlockSoundSet>> SETS = Arrays.asList(BlockSoundSets.WOOD, BlockSoundSets.GRAVEL,
		BlockSoundSets.GRASS, BlockSoundSets.LILY_PAD, BlockSoundSets.STONE, BlockSoundSets.METAL, BlockSoundSets.GLASS, BlockSoundSets.WOOL,
		BlockSoundSets.SAND, BlockSoundSets.SNOW, BlockSoundSets.POWDER_SNOW, BlockSoundSets.LADDER, BlockSoundSets.ANVIL,
		BlockSoundSets.SLIME_BLOCK, BlockSoundSets.HONEY_BLOCK, BlockSoundSets.WET_GRASS, BlockSoundSets.CORAL_BLOCK, BlockSoundSets.BAMBOO,
		BlockSoundSets.BAMBOO_SAPLING, BlockSoundSets.SCAFFOLDING, BlockSoundSets.SWEET_BERRY_BUSH, BlockSoundSets.CROP, BlockSoundSets.HARD_CROP,
		BlockSoundSets.VINE, BlockSoundSets.NETHER_WART, BlockSoundSets.LANTERN, BlockSoundSets.STEM, BlockSoundSets.NYLIUM,
		BlockSoundSets.FUNGUS, BlockSoundSets.ROOTS, BlockSoundSets.SHROOMLIGHT, BlockSoundSets.WEEPING_VINES, null, BlockSoundSets.SOUL_SAND,
		BlockSoundSets.SOUL_SOIL, BlockSoundSets.BASALT, BlockSoundSets.WART_BLOCK, BlockSoundSets.NETHERRACK, BlockSoundSets.NETHER_BRICKS,
		BlockSoundSets.NETHER_SPROUTS, BlockSoundSets.NETHER_ORE, BlockSoundSets.BONE_BLOCK, BlockSoundSets.NETHERITE_BLOCK,
		BlockSoundSets.ANCIENT_DEBRIS, BlockSoundSets.LODESTONE, BlockSoundSets.CHAIN, BlockSoundSets.NETHER_GOLD_ORE,
		BlockSoundSets.GILDED_BLACKSTONE, BlockSoundSets.CANDLE, BlockSoundSets.AMETHYST_BLOCK, BlockSoundSets.AMETHYST_CLUSTER,
		BlockSoundSets.SMALL_AMETHYST_BUD, BlockSoundSets.MEDIUM_AMETHYST_BUD, BlockSoundSets.LARGE_AMETHYST_BUD, BlockSoundSets.TUFF,
		BlockSoundSets.CALCITE, BlockSoundSets.DRIPSTONE_BLOCK, BlockSoundSets.POINTED_DRIPSTONE, BlockSoundSets.COPPER,
		BlockSoundSets.CAVE_VINES, BlockSoundSets.SPORE_BLOSSOM, BlockSoundSets.AZALEA, BlockSoundSets.FLOWERING_AZALEA,
		BlockSoundSets.MOSS_CARPET, BlockSoundSets.MOSS, BlockSoundSets.BIG_DRIPLEAF, BlockSoundSets.SMALL_DRIPLEAF, BlockSoundSets.ROOTED_DIRT,
		BlockSoundSets.HANGING_ROOTS, BlockSoundSets.AZALEA_LEAVES, BlockSoundSets.SCULK_SENSOR, BlockSoundSets.SCULK_CATALYST,
		BlockSoundSets.SCULK, BlockSoundSets.SCULK_VEIN, BlockSoundSets.SCULK_SHRIEKER, BlockSoundSets.GLOW_LICHEN, BlockSoundSets.DEEPSLATE,
		BlockSoundSets.DEEPSLATE_BRICKS, BlockSoundSets.DEEPSLATE_TILES, BlockSoundSets.POLISHED_DEEPSLATE, BlockSoundSets.FROGLIGHT,
		BlockSoundSets.FROGSPAWN, BlockSoundSets.MANGROVE_ROOTS, BlockSoundSets.MUDDY_MANGROVE_ROOTS, BlockSoundSets.MUD,
		BlockSoundSets.MUD_BRICKS, BlockSoundSets.PACKED_MUD, BlockSoundSets.HANGING_SIGN, BlockSoundSets.NETHER_WOOD_HANGING_SIGN,
		BlockSoundSets.BAMBOO_WOOD_HANGING_SIGN, BlockSoundSets.BAMBOO_WOOD, BlockSoundSets.NETHER_WOOD, BlockSoundSets.CHERRY_WOOD,
		BlockSoundSets.CHERRY_SAPLING, BlockSoundSets.CHERRY_LEAVES, BlockSoundSets.CHERRY_WOOD_HANGING_SIGN, BlockSoundSets.CHISELED_BOOKSHELF,
		BlockSoundSets.SUSPICIOUS_SAND, BlockSoundSets.SUSPICIOUS_GRAVEL, BlockSoundSets.DECORATED_POT, BlockSoundSets.DECORATED_POT_CRACKED);
	/**
	 * Sets whose blocks had another type on 26.3, with that type: fire and soul fire sounded like wool and every ice like glass
	 * (26.4's new ice blocks are the same ice: brittle ice, ice crystals, icicles, packed ice bricks); the large and medium
	 * amethyst buds had each other's types (26.4 gave each its own set).
	 */
	private static final Map<ResourceKey<BlockSoundSet>, String> AS_ON_26_3 = Map.of(BlockSoundSets.FIRE, "WOOL", BlockSoundSets.ICE, "GLASS",
		BlockSoundSets.PACKED_ICE, "GLASS", BlockSoundSets.BLUE_ICE, "GLASS", BlockSoundSets.FROSTED_ICE, "GLASS", BlockSoundSets.BRITTLE_ICE,
		"GLASS", BlockSoundSets.ICE_CRYSTAL, "GLASS", BlockSoundSets.ICICLE, "GLASS", BlockSoundSets.LARGE_AMETHYST_BUD, "MEDIUM_AMETHYST_BUD",
		BlockSoundSets.MEDIUM_AMETHYST_BUD, "LARGE_AMETHYST_BUD");
	/** Each kind → its place in {@code SoundPhysicsSettings.SOUND_TYPES} (its reflectivity and occlusion settings). */
	static final Map<Object, Integer> INDICES = new IdentityHashMap<>();

	static {
		for (int i = 0; i < SETS.size(); i++) {
			if (SETS.get(i) != null) {
				INDICES.put(SETS.get(i), i);
			}
		}
		List<String> types = Arrays.asList(SoundPhysicsSettings.SOUND_TYPES);
		AS_ON_26_3.forEach((set, type) -> INDICES.put(set, types.indexOf(type)));
	}

	private SoundKinds() {
	}

	/** What {@code state} sounds like (the sound thread asks for every block a ray meets: no allocation, the key is kept). */
	static Object of(BlockState state) {
		return state.getSounds().orElse(null);
	}
}
