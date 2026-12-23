package com.flintclient.client.backdrop.live;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Flint's own place for the live background: a still lake under a full moon, a spruce cabin with lit windows on its near-right
 * shore, a campfire with log seats, a jetty strung with lanterns, a workbench corner and a small market stall, a far shore of
 * dark forest with a watchtower's light and another camp's fire, and snow-capped mountains behind; behind the title camera the
 * lake runs on south to a forested shore under a rocky, snow-topped ridge, so a full turn of the view shows one place. Every
 * block is the game's own model and texture. Built here block by block (no file), the same every launch. Platform-free and pure.
 */
public final class EmberLake {
	public static final int SX = 176;
	public static final int SY = 76;
	public static final int SZ = 226;
	/**
	 * The world's depth before it grew south (behind and beside the title camera, so a full turn of the view shows one
	 * finished place). The forest's draws keep this bound, so every tree the stills show grows exactly as before.
	 */
	static final int OLD_SZ = 170;
	public static final int WATER = 20;

	private final LiveScene s;
	private final LiveTextures t;
	/** The forest's draws; once the old forest is grown it is swapped for the south's own (see {@link #southTrees}). */
	private Random rnd = new Random(0xF1_1AL);
	private final int[] height = new int[SX * SZ];
	/**
	 * The south (behind and beside the title camera): built anew. Out of every still's view, so the stills stay as they were.
	 */
	private final boolean[] south = new boolean[SX * SZ];
	/** The ground and its top block in the south as they were before it was built: the old forest's draws still read them. */
	private final int[] oldHeight = new int[SX * OLD_SZ];
	private final LiveScene.Block[] oldTop = new LiveScene.Block[SX * OLD_SZ];
	/**
	 * Outside the south, the columns whose ground moved since look 10 (the range's summits, the east edge), and their ground and
	 * top block as they were: the old forest's draws read those, so its trees in front of the cameras stay where they were.
	 */
	private final boolean[] oldDraw = new boolean[SX * OLD_SZ];
	private final int[] drawHeight = new int[SX * OLD_SZ];
	private final LiveScene.Block[] drawTop = new LiveScene.Block[SX * OLD_SZ];
	/** Where the old forest grew a trunk in the south: drawn for, never placed (the south grows its own forest). */
	private final boolean[] ghostTrunk = new boolean[SX * SZ];
	/** While true the growers draw as they always did but place nothing (a tree the south no longer has). */
	private boolean ghost;
	/** Columns where nothing grows or is placed (paths, buildings, the view's clear lane). */
	private final boolean[] reserved = new boolean[SX * SZ];
	/** The near-right bank's lawn (grass, not beach, though it is a block over the water). */
	private final boolean[] lawn = new boolean[SX * SZ];

	private LiveScene.Block grass;
	private LiveScene.Block dirt;
	private LiveScene.Block coarse;
	private LiveScene.Block podzol;
	private LiveScene.Block stone;
	private LiveScene.Block andesite;
	private LiveScene.Block gravel;
	private LiveScene.Block sand;
	private LiveScene.Block clay;
	private LiveScene.Block mud;
	private LiveScene.Block cobble;
	private LiveScene.Block mossyCobble;
	private LiveScene.Block water;
	private LiveScene.Block spruceLog;
	private LiveScene.Block darkLog;
	private LiveScene.Block spruceLeaves;
	private LiveScene.Block darkLeaves;
	private LiveScene.Block planks;
	private LiveScene.Block darkPlanks;
	private LiveScene.Block strippedLog;
	private LiveScene.Block path;
	private LiveScene.Block window;
	private LiveScene.Block shortGrass;
	private LiveScene.Block fern;
	private LiveScene.Block poppy;
	private LiveScene.Block dandelion;
	private LiveScene.Block lantern;
	private LiveScene.Block postLantern;
	private LiveScene.Block campfire;
	private LiveScene.Block fence;
	private LiveScene.Block slab;
	private LiveScene.Block darkSlab;
	private LiveScene.Block crafting;
	private LiveScene.Block smithing;
	private LiveScene.Block barrel;
	private LiveScene.Block hay;
	private LiveScene.Block pumpkin;
	private LiveScene.Block melon;
	private LiveScene.Block orangeWool;
	private LiveScene.Block whiteWool;
	private LiveScene.Block brownWool;
	private LiveScene.Block doorLow;
	private LiveScene.Block doorHigh;
	private LiveScene.Block snow;
	private LiveScene.Block grassDeep;
	private LiveScene.Block grassLight;
	private LiveScene.Block spruceLeavesDark;
	private LiveScene.Block spruceLeavesLight;
	private LiveScene.Block birchLog;
	private LiveScene.Block birchLeaves;
	private LiveScene.Block fallenLog;
	private LiveScene.Block tallGrassLow;
	private LiveScene.Block tallGrassHigh;
	private LiveScene.Block bigFernLow;
	private LiveScene.Block bigFernHigh;
	private LiveScene.Block cornflower;
	private LiveScene.Block daisy;
	private LiveScene.Block allium;
	private LiveScene.Block reeds;
	private LiveScene.Block lily;
	private LiveScene.Block stoneBricks;
	private LiveScene.Block anvil;
	private LiveScene.Block torch;
	private LiveScene.Block hangingLantern;
	private LiveScene.Block chain;
	/** The game's models, read from the same jar as the textures. */
	private final LiveModels models;
	private final Map<String, LiveScene.Block> states = new HashMap<>();

	private EmberLake(LiveTextures textures) {
		this.s = new LiveScene(SX, SY, SZ);
		this.t = textures;
		this.models = new LiveModels(textures.source(), textures);
	}

	/** The scene, its blocks read from {@code textures}' game. */
	public static LiveScene build(LiveTextures textures) {
		EmberLake e = new EmberLake(textures);
		e.blocks();
		e.terrain();
		e.camp();
		e.farShore();
		e.trees();
		e.openSouth();
		e.southTrees();
		e.foreground();
		e.plants();
		e.edgeForest();
		e.clearPlants(134, 104, 146, 115);
		e.joinFences();
		e.s.waterY = WATER + 14 / 16.0F;
		// Where the cameras stand (every menu's place; the title's view turns where it stands): faces none of them can see
		// are never made.
		LiveShots.Spot[] spots = LiveShots.Spot.values();
		float[] v = new float[spots.length * 3];
		for (int k = 0; k < spots.length; k++) {
			LiveRenderer.Camera c = LiveShots.of(spots[k]);
			v[k * 3] = c.x;
			v[k * 3 + 1] = c.y;
			v[k * 3 + 2] = c.z;
		}
		e.s.viewpoints = v;
		e.s.coarseLight = e.coarseLight();
		return e.s;
	}

	// ------------------------------------------------------------------------------------------------------------- blocks

	private int tex(String modern, String legacy) {
		return t.id("block/" + modern, "blocks/" + legacy);
	}

	private void blocks() {
		int grassTop = tex("grass_block_top", "grass_top");
		int grassSide = tex("grass_block_side", "grass_side");
		int dirtT = tex("dirt", "dirt");
		grass = s.cube("grass", grassTop, grassSide, dirtT);
		grass.tint[LiveScene.UP] = 0x7FA65C;
		sides(grass, grassSide(grassSide, 0x7FA65C));
		dirt = s.cube("dirt", dirtT);
		coarse = s.cube("coarse_dirt", tex("coarse_dirt", "coarse_dirt"));
		podzol = s.cube("podzol", tex("podzol_top", "dirt_podzol_top"), tex("podzol_side", "dirt_podzol_side"), dirtT);
		stone = s.cube("stone", tex("stone", "stone"));
		andesite = s.cube("andesite", tex("andesite", "stone_andesite"));
		gravel = s.cube("gravel", tex("gravel", "gravel"));
		sand = s.cube("sand", tex("sand", "sand"));
		clay = s.cube("clay", tex("clay", "clay"));
		mud = s.cube("mud", t.id("block/mud", "block/coarse_dirt", "blocks/coarse_dirt"));
		cobble = s.cube("cobblestone", tex("cobblestone", "cobblestone"));
		mossyCobble = s.cube("mossy_cobblestone", tex("mossy_cobblestone", "cobblestone_mossy"));
		stoneBricks = s.cube("stone_bricks", tex("stone_bricks", "stonebrick"));
		int waterT = tex("water_still", "water_still");
		if (!t.exists("block/water_still")) {
			// 1.8.9's water comes coloured blue: made grey like the newer one (the same brightness), so the tint reads the same.
			waterT = t.greyed(waterT, 0.694F);
			t.standIn("block/water_still (pre-tinted)");
		}
		water = s.water("water", waterT, 0x3F76E4);
		int spruceSide = tex("spruce_log", "log_spruce");
		int spruceTop = tex("spruce_log_top", "log_spruce_top");
		spruceLog = s.cube("spruce_log", spruceTop, spruceSide, spruceTop);
		int darkSide = tex("dark_oak_log", "log_big_oak");
		int darkTop = tex("dark_oak_log_top", "log_big_oak_top");
		darkLog = s.cube("dark_oak_log", darkTop, darkSide, darkTop);
		int spruceLeavesT = tex("spruce_leaves", "leaves_spruce");
		// The game's fancy leaves: its own texture cut out (holes, not a solid cube), in its own colours (spruce's fixed
		// needles, the default foliage for the dark oak).
		spruceLeaves = s.leaves("spruce_leaves", spruceLeavesT, 0x619961);
		int darkLeavesT = tex("dark_oak_leaves", "leaves_big_oak");
		darkLeaves = s.leaves("dark_oak_leaves", darkLeavesT, 0x48B518);
		int planksT = tex("spruce_planks", "planks_spruce");
		planks = s.cube("spruce_planks", planksT);
		int darkPlanksT = tex("dark_oak_planks", "planks_big_oak");
		darkPlanks = s.cube("dark_oak_planks", darkPlanksT);
		int strippedSide = t.id("block/stripped_spruce_log", "blocks/log_spruce");
		int strippedTop = t.id("block/stripped_spruce_log_top", "blocks/log_spruce_top");
		strippedLog = s.cube("stripped_spruce_log", strippedTop, strippedSide, strippedTop);
		// Log benches lying along x and along z: bark on top, the rings at their ends.
		LiveScene.Block benchXCube = s.cube("bench_x", strippedSide);
		benchXCube.tex[LiveScene.EAST] = strippedTop;
		benchXCube.tex[LiveScene.WEST] = strippedTop;
		LiveScene.Block benchZCube = s.cube("bench_z", strippedSide);
		benchZCube.tex[LiveScene.NORTH] = strippedTop;
		benchZCube.tex[LiveScene.SOUTH] = strippedTop;
		// The game's own lying log (its bark turned to run along it).
		benchX = state("stripped_spruce_log[axis=x]", 1, benchXCube);
		benchZ = state("stripped_spruce_log[axis=z]", 1, benchZCube);
		int ladderT = t.id("block/ladder", "blocks/ladder");
		ladder = state("ladder[facing=south]", 0, s.boxes("ladder", new LiveScene.Box(0, 0, 0, 16, 16, 1).face(LiveScene.SOUTH, ladderT, 0, 0, 16, 16)));
		int pathTop = t.id("block/dirt_path_top", "blocks/grass_path_top", "blocks/coarse_dirt");
		path = s.boxes("path", new LiveScene.Box(0, 0, 0, 16, 15, 16).all(t.id("block/dirt_path_side", "blocks/grass_path_side", "blocks/coarse_dirt"))
			.face(LiveScene.UP, pathTop, 0, 0, 16, 16));
		path.shade = 1;
		// A window: the game's glass (its frame and streaks) over the lantern-lit room behind it, on every version, so it reads
		// warm at dusk; the room's light spills out through it. (Plain clear glass showed a dim room through cold glass.)
		window = s.cube("window", litGlass());
		window.emit = new float[] {4.2F, 3.6F, 2.6F};
		window.light = new float[] {2.6F, 2.3F, 1.8F};
		window.shade = 0;
		// Short grass is "grass" before 1.20.3.
		shortGrass = s.cross("short_grass", t.id("block/short_grass", "block/grass", "blocks/tallgrass"), 0x7FA65C, 0.45F);
		fern = s.cross("fern", tex("fern", "fern"), 0x5E8E4D, 0.45F);
		poppy = s.cross("poppy", tex("poppy", "flower_rose"), 0xFFFFFF, 0.3F);
		dandelion = s.cross("dandelion", tex("dandelion", "flower_dandelion"), 0xFFFFFF, 0.3F);
		// The game's lantern (standing on a block, or hung from a chain), its light warm white: grass stays green under it.
		int lanternT = t.id("block/lantern", "blocks/glowstone");
		float[] lanternGlow = {6.0F, 5.2F, 3.8F};
		float[] lanternLight = {3.4F, 3.0F, 2.4F};
		lantern = state("lantern[hanging=false]", 0, s.boxes("lantern", lanternBoxes(lanternT, t.exists("block/lantern"), 0)));
		lantern.emit = lanternGlow;
		lantern.light = lanternLight;
		lantern.lightY = 0.3F;
		hangingLantern = state("lantern[hanging=true]", 0, lantern);
		hangingLantern.emit = lanternGlow;
		hangingLantern.light = lanternLight;
		hangingLantern.lightY = 0.35F;
		chain = renamed("iron_chain[axis=y]", "chain[axis=y]", 0, s.boxes("chain", fencePost(planksT)));
		// Fences: the game's posts, joined to their neighbours after the build (see joinFences).
		fence = state("spruce_fence", 0, s.boxes("fence", fencePost(planksT)));
		postLantern = fence;
		slab = state("spruce_slab[type=bottom]", 0.5F, s.boxes("slab", new LiveScene.Box(0, 0, 0, 16, 8, 16).all(planksT)));
		darkSlab = state("dark_oak_slab[type=bottom]", 0.5F, s.boxes("dark_slab", new LiveScene.Box(0, 0, 0, 16, 8, 16).all(darkPlanksT)));
		// The game's lit campfire: four crossed logs, the embers' strip and its two crossed flame planes.
		campfire = state("campfire[facing=south,lit=true]", 0, null);
		if (campfire == null) {
			// A game without campfires (1.8.9): the same shape from its own art, two oak logs across two more, embers of
			// netherrack under them and two crossed planes of its fire.
			int log = t.id("block/oak_log", "blocks/log_oak");
			int embers = t.id("block/netherrack", "blocks/netherrack");
			int fire = t.id("block/fire_0", "blocks/fire_layer_0");
			campfire = s.boxes("campfire",
				new LiveScene.Box(1, 0, 0, 5, 4, 16).all(log),
				new LiveScene.Box(11, 0, 0, 15, 4, 16).all(log),
				new LiveScene.Box(0, 3, 1, 16, 7, 5).all(log),
				new LiveScene.Box(0, 3, 11, 16, 7, 15).all(log),
				new LiveScene.Box(5, 0, 2, 11, 1, 14).all(embers).glow(),
				new LiveScene.Box(8, 1, 1, 8, 15, 15).all(fire).glow(),
				new LiveScene.Box(1, 1, 8, 15, 15, 8).all(fire).glow());
		}
		campfire.emit = new float[] {5.0F, 4.0F, 2.6F};
		campfire.light = new float[] {7.5F, 6.6F, 5.25F};
		// The flames' light comes from above the logs, so it reaches the seats' tops round the ring.
		campfire.lightY = 1.4F;
		// (The flames are part of the campfire's model.)
		campfireFire = null;
		int craftTop = tex("crafting_table_top", "crafting_table_top");
		int craftSide = tex("crafting_table_side", "crafting_table_side");
		int craftFront = tex("crafting_table_front", "crafting_table_front");
		crafting = s.cube("crafting_table", craftTop, craftSide, t.id("block/oak_planks", "blocks/planks_oak"));
		crafting.tex[LiveScene.SOUTH] = craftFront;
		int smithTop = t.id("block/smithing_table_top", "blocks/crafting_table_top");
		int smithSide = t.id("block/smithing_table_side", "blocks/crafting_table_side");
		smithing = s.cube("smithing_table", smithTop, smithSide, t.id("block/smithing_table_bottom", "blocks/planks_oak"));
		smithing.tex[LiveScene.SOUTH] = t.id("block/smithing_table_front", "blocks/crafting_table_front");
		bookshelf = state("bookshelf", 1, s.cube("bookshelf_cube", tex("oak_planks", "planks_oak"), tex("bookshelf", "bookshelf"), tex("oak_planks", "planks_oak")));
		barrel = s.cube("barrel", t.id("block/barrel_top", "blocks/log_spruce_top"), t.id("block/barrel_side", "blocks/log_spruce"),
			t.id("block/barrel_bottom", "blocks/log_spruce_top"));
		pumpkin = s.cube("pumpkin", tex("pumpkin_top", "pumpkin_top"), tex("pumpkin_side", "pumpkin_side"), tex("pumpkin_top", "pumpkin_top"));
		melon = s.cube("melon", tex("melon_top", "melon_top"), tex("melon_side", "melon_side"), tex("melon_top", "melon_top"));
		hay = s.cube("hay", tex("hay_block_top", "hay_block_top"), tex("hay_block_side", "hay_block_side"), tex("hay_block_top", "hay_block_top"));
		orangeWool = s.cube("orange_wool", tex("orange_wool", "wool_colored_orange"));
		whiteWool = s.cube("white_wool", tex("white_wool", "wool_colored_white"));
		brownWool = s.cube("brown_wool", tex("brown_wool", "wool_colored_brown"));
		int doorLowT = t.id("block/spruce_door_bottom", "blocks/door_spruce_lower");
		int doorHighT = t.id("block/spruce_door_top", "blocks/door_spruce_upper");
		// The game's door, set back in its wall (its panel on the room's side of the frame).
		doorLow = state("spruce_door[facing=south,half=lower,hinge=left,open=false]", 0.8F, s.boxes("door_low", new LiveScene.Box(0, 0, 13, 16, 16, 16).all(doorLowT)));
		doorHigh = state("spruce_door[facing=south,half=upper,hinge=left,open=false]", 0.8F, s.boxes("door_high", new LiveScene.Box(0, 0, 13, 16, 16, 16).all(doorHighT)));
		// The high ground: snow on the peaks.
		snow = s.cube("snow", tex("snow", "snow"));
		// Meadow grass in three greens (patches of each), so the ground isn't one flat colour.
		grassDeep = s.cube("grass_deep", grassTop, grassSide, dirtT);
		grassDeep.tint[LiveScene.UP] = 0x6A9A4E;
		sides(grassDeep, grassSide(grassSide, 0x6A9A4E));
		grassLight = s.cube("grass_light", grassTop, grassSide, dirtT);
		grassLight.tint[LiveScene.UP] = 0x8DB266;
		sides(grassLight, grassSide(grassSide, 0x8DB266));
		// Spruce needles in three shades, one per tree.
		// Spruce needles are one colour in the game, whatever the biome.
		spruceLeavesDark = spruceLeaves;
		spruceLeavesLight = spruceLeaves;
		int birchSide = tex("birch_log", "log_birch");
		int birchTop = tex("birch_log_top", "log_birch_top");
		birchLog = s.cube("birch_log", birchTop, birchSide, birchTop);
		birchLeaves = s.leaves("birch_leaves", tex("birch_leaves", "leaves_birch"), 0x80A755);
		// A fallen spruce lying along z: its rings at the ends.
		fallenLog = s.cube("fallen_log", spruceSide);
		fallenLog.tex[LiveScene.NORTH] = spruceTop;
		fallenLog.tex[LiveScene.SOUTH] = spruceTop;
		tallGrassLow = s.cross("tall_grass_low", t.id("block/tall_grass_bottom", "blocks/double_plant_grass_bottom"), 0x7FA65C, 0.5F);
		tallGrassHigh = s.cross("tall_grass_high", t.id("block/tall_grass_top", "blocks/double_plant_grass_top"), 0x7FA65C, 0.5F);
		bigFernLow = s.cross("large_fern_low", t.id("block/large_fern_bottom", "blocks/double_plant_fern_bottom"), 0x5E8E4D, 0.5F);
		bigFernHigh = s.cross("large_fern_high", t.id("block/large_fern_top", "blocks/double_plant_fern_top"), 0x5E8E4D, 0.5F);
		cornflower = s.cross("cornflower", t.id("block/cornflower", "blocks/flower_blue_orchid"), 0xFFFFFF, 0.3F);
		daisy = s.cross("oxeye_daisy", tex("oxeye_daisy", "flower_oxeye_daisy"), 0xFFFFFF, 0.3F);
		allium = s.cross("allium", tex("allium", "flower_allium"), 0xFFFFFF, 0.3F);
		// The grass's own tint (the game tints cane by the grass's colour), deepened: the cane's picture is far brighter and
		// greener than the grass's, so at night at the grass's tint it read as lit from within. This keeps it as dark as the
		// grass and plants round it.
		reeds = s.cross("sugar_cane", tex("sugar_cane", "reeds"), 0x5B7742, 0.45F);
		// A lily pad floats just on the water (its block is the air above the water's surface).
		int lilyT = tex("lily_pad", "waterlily");
		lily = s.boxes("lily_pad", new LiveScene.Box(0, -1.75F, 0, 16, -1.6F, 16).face(LiveScene.UP, lilyT, 0, 0, 16, 16));
		lily.tint[LiveScene.UP] = 0x2F7A2A;
		int anvilT = t.id("block/anvil", "blocks/anvil_base");
		int anvilTop = t.id("block/anvil_top", "blocks/anvil_top_damaged_0");
		anvil = state("anvil[facing=south]", 0.6F, s.boxes("anvil",
			new LiveScene.Box(2, 0, 2, 14, 4, 14).all(anvilT),
			new LiveScene.Box(4, 4, 3, 12, 5, 13).all(anvilT),
			new LiveScene.Box(6, 5, 4, 10, 10, 12).all(anvilT),
			new LiveScene.Box(3, 10, 0, 13, 16, 16).all(anvilT).face(LiveScene.UP, anvilTop, 3, 0, 13, 16)));
		int torchT = t.id("block/torch", "blocks/torch_on");
		torch = state("torch", 0, s.boxes("torch", new LiveScene.Box(7, 0, 7, 9, 10, 9).sides(torchT, 7, 6, 9, 16).face(LiveScene.UP, torchT, 7, 6, 9, 8).glow()));
		torch.emit = new float[] {4.4F, 3.6F, 2.2F};
		torch.light = new float[] {1.5F, 1.32F, 1.05F};
		torch.lightY = 0.7F;
	}

	private LiveScene.Block campfireFire;
	private LiveScene.Block bookshelf;
	private LiveScene.Block benchX;
	private LiveScene.Block benchZ;
	private LiveScene.Block ladder;

	/**
	 * The game's own model of a block state ({@code oak_stairs[facing=north,half=bottom,shape=straight]}), one block per state;
	 * {@code fallback} when the game has no such block (an older jar). {@code shade}: how much light it stops.
	 */
	private LiveScene.Block state(String spec, float shade, LiveScene.Block fallback) {
		LiveScene.Block known = states.get(spec);
		if (known != null) {
			return known;
		}
		List<LiveModels.Quad> quads = models.state(spec);
		if (quads.isEmpty()) {
			// The game hasn't this block: the scene shows a stand-in built from boxes (or nothing).
			t.standIn("model " + spec);
			return fallback;
		}
		// Tinted faces take the foliage's colour (lily pads, vines); nothing here is grass-tinted.
		LiveScene.Block b = s.model(spec, quads, 0x48B518, shade);
		states.put(spec, b);
		return b;
	}

	/** A block under its newer name, else under its older one (a rename: the same picture, no stand-in), else {@code fallback}. */
	private LiveScene.Block renamed(String newer, String older, float shade, LiveScene.Block fallback) {
		return state(models.state(newer).isEmpty() ? older : newer, shade, fallback);
	}

	/** Spruce stairs or dark oak stairs, as a roof is built: {@code facing} the way up, bottom or top half. */
	private LiveScene.Block stairs(String wood, String facing, boolean top, String shape) {
		return state(wood + "_stairs[facing=" + facing + ",half=" + (top ? "top" : "bottom") + ",shape=" + shape + "]", 0.8F,
			top ? darkPlanks : darkSlab);
	}

	/** Every fence joined to the fences and full blocks beside it, as the game joins them. After the build. */
	private void joinFences() {
		if (fence == null || fence.shape != LiveScene.MODEL) {
			return;
		}
		for (int y = 0; y < SY; y++) {
			for (int z = 0; z < SZ; z++) {
				for (int x = 0; x < SX; x++) {
					if (s.get(x, y, z) != fence) {
						continue;
					}
					StringBuilder spec = new StringBuilder("spruce_fence[");
					spec.append("north=").append(joins(x, y, z - 1));
					spec.append(",east=").append(joins(x + 1, y, z));
					spec.append(",south=").append(joins(x, y, z + 1));
					spec.append(",west=").append(joins(x - 1, y, z)).append(']');
					s.set(x, y, z, state(spec.toString(), 0, fence));
				}
			}
		}
	}

	private boolean joins(int x, int y, int z) {
		LiveScene.Block b = s.get(x, y, z);
		return b != null && (b == fence || b.name.startsWith("spruce_fence") || b.opaqueCube() && b != window);
	}

	private LiveScene.Box[] lanternBoxes(int tex, boolean real, float lift) {
		if (!real) {
			// A game without lanterns (1.8.9): the same size from its own art, a glowing glowstone body on a dark iron base
			// under a dark iron cap.
			int iron = t.id("block/anvil", "blocks/anvil_base");
			return new LiveScene.Box[] {
				new LiveScene.Box(5, lift + 1, 5, 11, lift + 7, 11).sides(tex, 0, 0, 6, 6).ends(tex, 0, 0, 6, 6).glow(),
				new LiveScene.Box(5, lift, 5, 11, lift + 1, 11).all(iron),
				new LiveScene.Box(6, lift + 7, 6, 10, lift + 9, 10).all(iron)
			};
		}
		return new LiveScene.Box[] {
			new LiveScene.Box(5, lift, 5, 11, lift + 7, 11).sides(tex, 0, 2, 6, 9).ends(tex, 0, 9, 6, 15).glow(),
			new LiveScene.Box(6, lift + 7, 6, 10, lift + 9, 10).sides(tex, 1, 0, 5, 2).ends(tex, 1, 10, 5, 14)
		};
	}

	private static void sides(LiveScene.Block b, int tex) {
		b.tex[LiveScene.NORTH] = tex;
		b.tex[LiveScene.SOUTH] = tex;
		b.tex[LiveScene.EAST] = tex;
		b.tex[LiveScene.WEST] = tex;
	}

	/**
	 * The grass block's side as the game draws it: its side texture with the fringe overlay on top in the grass's own colour
	 * (the same green as the top, so the edge is never brighter or limier than the grass).
	 */
	private int grassSide(int sideT, int tint) {
		if (!t.exists("block/grass_block_side_overlay")) {
			return sideT;
		}
		int ov = t.id("block/grass_block_side_overlay");
		int w = t.width(sideT);
		int h = t.height(sideT);
		int[] base = t.levels.get(sideT)[0];
		int[] over = t.levels.get(ov)[0];
		int ow = t.width(ov);
		int oh = t.height(ov);
		float tr = ((tint >> 16) & 255) / 255.0F;
		float tg = ((tint >> 8) & 255) / 255.0F;
		float tb = (tint & 255) / 255.0F;
		int[] px = new int[w * h];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int c = base[y * w + x];
				int o = over[(y * oh / h) * ow + x * ow / w];
				float k = (o >>> 24) / 255.0F;
				int r = Math.round(((o >> 16) & 255) * tr * k + ((c >> 16) & 255) * (1 - k));
				int g = Math.round(((o >> 8) & 255) * tg * k + ((c >> 8) & 255) * (1 - k));
				int b = Math.round((o & 255) * tb * k + (c & 255) * (1 - k));
				px[y * w + x] = 0xFF000000 | r << 16 | g << 8 | b;
			}
		}
		return t.add(px, w, h);
	}

	private LiveScene.Box[] fencePost(int tex) {
		return new LiveScene.Box[] {new LiveScene.Box(6, 0, 6, 10, 16, 10).all(tex)};
	}

	/**
	 * A lit window, all the game's own art: its glass block over the room behind it, an oak-plank wall in its lantern's warm
	 * light. Nothing drawn by Flint.
	 */
	private int litGlass() {
		int glass = t.id("block/glass", "blocks/glass");
		int wall = t.id("block/oak_planks", "blocks/planks_oak");
		int w = t.width(glass);
		int h = t.height(glass);
		int[] over = t.levels.get(glass)[0];
		int[] under = t.levels.get(wall)[0];
		int ww = t.width(wall);
		int wh = t.height(wall);
		int[] px = new int[w * h];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int u = under[(y * wh / h) * ww + x * ww / w];
				// The room in lantern light (the game's block light, warm below full).
				float r = ((u >> 16) & 255) * 1.0F;
				float g = ((u >> 8) & 255) * 0.86F;
				float b = (u & 255) * 0.66F;
				int o = over[y * w + x];
				float a = (o >>> 24) / 255.0F;
				// The glass's frame and streaks as the night outside lights them (dim: they don't glow, the room does).
				r = r * (1 - a) + ((o >> 16) & 255) * a * 0.42F;
				g = g * (1 - a) + ((o >> 8) & 255) * a * 0.42F;
				b = b * (1 - a) + (o & 255) * a * 0.42F;
				px[y * w + x] = 0xFF000000 | Math.min(255, (int) r) << 16 | Math.min(255, (int) g) << 8 | Math.min(255, (int) b);
			}
		}
		return t.add(px, w, h);
	}

	// ------------------------------------------------------------------------------------------------------------ terrain

	private static double hash(int x, int z, int seed) {
		long h = x * 374761393L + z * 668265263L + seed * 2147483647L;
		h = (h ^ (h >>> 13)) * 1274126177L;
		h ^= h >>> 16;
		return (h & 0xFFFFFF) / (double) 0xFFFFFF;
	}

	private static double noise(double x, double z, int seed) {
		int x0 = (int) Math.floor(x);
		int z0 = (int) Math.floor(z);
		double fx = x - x0;
		double fz = z - z0;
		fx = fx * fx * (3 - 2 * fx);
		fz = fz * fz * (3 - 2 * fz);
		double a = hash(x0, z0, seed);
		double b = hash(x0 + 1, z0, seed);
		double c = hash(x0, z0 + 1, seed);
		double d = hash(x0 + 1, z0 + 1, seed);
		return a + (b - a) * fx + (c - a) * fz + (a - b - c + d) * fx * fz;
	}

	private static double fbm(double x, double z, int seed, int octaves) {
		double sum = 0;
		double amp = 0.5;
		double f = 1;
		for (int o = 0; o < octaves; o++) {
			sum += amp * noise(x * f, z * f, seed + o * 31);
			f *= 2;
			amp *= 0.5;
		}
		return sum;
	}

	/** The beach round the lake: 1 within a wider ellipse than the lake's, falling to 0 some ten blocks out. */
	static double lakeRing(double x, double z) {
		double dx = (x - 98) / (46.0 * 1.22);
		double dz = (z - 104) / (30.0 * 1.3);
		double wobble = (fbm(x * 0.05, z * 0.05, 7, 3) - 0.5) * 0.55 + (fbm(x * 0.13, z * 0.13, 8, 2) - 0.5) * 0.25;
		double d = Math.sqrt(dx * dx + dz * dz) + wobble;
		return Math.max(0, Math.min(1, (1.0 - d) / 0.3));
	}

	/** How much (x, z) is lake: 1 inside, falling to 0 over its shore. */
	static double lake(double x, double z) {
		// An irregular ellipse, longer across the view.
		double cx = 98;
		double cz = 104;
		double dx = (x - cx) / 46.0;
		double dz = (z - cz) / 30.0;
		double wobble = (fbm(x * 0.05, z * 0.05, 7, 3) - 0.5) * 0.55 + (fbm(x * 0.17, z * 0.17, 77, 2) - 0.5) * 0.14;
		double d = Math.sqrt(dx * dx + dz * dz) + wobble;
		return Math.max(0, Math.min(1, (1.0 - d) / 0.22));
	}

	/**
	 * The range behind the far shore, its height over the plain at (x, z): three ridges, back to front (the high range, a
	 * middle ridge, the foothills), each a crest that wanders in depth with uneven peaks along it (ridged noise), cut by
	 * gullies. No two peaks alike, and the ridges overlap into one skyline.
	 */
	static double mountains(double x, double z) {
		double h = ridge(x, z, 9, 26, 40, 71);
		h = Math.max(h, ridge(x + 53, z, 27, 17, 26, 77));
		h = Math.max(h, ridge(x + 131, z, 43, 12, 12, 83));
		if (h > 1) {
			// Gullies and spurs down the faces, deepest high up.
			double g = 1 - Math.abs(fbm(x * 0.075, z * 0.075, 63, 3) * 2 - 1);
			h += (g - 0.55) * Math.min(1, h / 14) * 8;
		}
		return Math.max(0, h);
	}

	/**
	 * The high range's crest west of x {@link #NORTH_X1} (seen from the title camera between about 315 and 345 degrees, the top
	 * left of the title's own view): left to the noise, five or six peaks of one height stood in a row (the world's ceiling
	 * flattened them), a comb. Each column across the back ridge is scaled so its crest follows {@link #northCrest}: one
	 * dominant summit, a saddle joining two middle peaks, lower peaks at uneven spacing with uneven shoulders. A rock spur
	 * stands in front of the joined peaks, under the snow line. East of x {@link #NORTH_X1} nothing changes.
	 */
	private static void northSummits(double[] mt) {
		for (int x = 0; x < NORTH_X1; x++) {
			double crest = 0;
			int at = 0;
			for (int z = 0; z < 34; z++) {
				if (mt[z * SX + x] > crest) {
					crest = mt[z * SX + x];
					at = z;
				}
			}
			if (crest < 1) {
				continue;
			}
			double plain = 22.5 + (fbm(x * 0.035, at * 0.035, 1, 4) - 0.5) * 5;
			double want = northCrest(x) - plain;
			double blend = smooth(NORTH_X1 - 14, NORTH_X1, x);
			double k = want / crest * (1 - blend) + blend;
			for (int z = 0; z < 40; z++) {
				// The back ridge only: the middle ridge's front (z 30 on) keeps its own height.
				double share = 1 - smooth(24, 36, z);
				mt[z * SX + x] *= 1 + (k - 1) * share;
			}
		}
		// The rock spur: a ragged knoll in front of the joined peaks, its top under the snow line (rock, never snow).
		for (int z = 20; z < 50; z++) {
			for (int x = 36; x < 70; x++) {
				double dx = (x - 53) / 9.0;
				double dz = (z - 33) / 6.5;
				double d = Math.sqrt(dx * dx + dz * dz) + (fbm(x * 0.21, z * 0.21, 281, 2) - 0.5) * 0.35;
				if (d < 1) {
					double rise = 29 * Math.pow(1 - d, 1.25) + (hash(x, z, 282) - 0.5) * 1.6;
					int i = z * SX + x;
					mt[i] = Math.max(mt[i], rise);
				}
			}
		}
	}

	/** The north crest is shaped west of this x; it blends back to the noise's own over the 14 columns before. */
	static final int NORTH_X1 = 92;

	/** The wanted crest height of the high range at x (west of {@link #NORTH_X1}), by key points, the slopes a little uneven. */
	static double northCrest(double x) {
		// x, height: a low western peak, the long west shoulder of the dominant summit (a knoll on it), the summit, a short
		// steep east side, two middle peaks joined by a saddle, a drop, a lower peak, then the range's own crest again.
		double[] k = {0, 57, 4, 60, 7, 62.5, 11, 59, 15, 56, 20, 58.5, 24, 60, 28, 64, 31, 67, 34, 70, 37, 67.5, 40, 64.5, 44, 60, 47, 63.5,
			50, 62, 52.5, 61, 55, 61.5, 57.5, 62.5, 60, 60, 64, 57, 67, 56, 71, 59, 74, 61, 77.5, 58.5, 81, 61.5, 84.5, 58.5, 88, 59.5, 92, 58};
		double y = k[k.length - 1];
		for (int i = 0; i + 3 < k.length; i += 2) {
			if (x >= k[i] && x <= k[i + 2]) {
				double t = (x - k[i]) / (k[i + 2] - k[i]);
				y = k[i + 1] + (k[i + 3] - k[i + 1]) * t;
				break;
			}
		}
		// The slopes are not even lines: a ridged wave of about a block.
		return y + (1 - Math.abs(fbm(x * 0.31, 2.7, 283, 2) * 2 - 1) - 0.5) * 1.4;
	}

	private static double ridge(double x, double z, double zc, double depth, double peak, int seed) {
		double crestZ = zc + (fbm(x * 0.017, 0.5, seed, 3) - 0.5) * 18;
		// Along the crest: ridged noise, sharp peaks and saddles between, squared so the peaks are few and uneven.
		double along = 1 - Math.abs(fbm(x * 0.024, 3.7, seed + 1, 4) * 2 - 1);
		double crest = peak * (0.24 + 1.0 * along * along * along);
		double d = Math.abs(z - crestZ) / (depth * (0.75 + 0.5 * fbm(x * 0.03, 9.1, seed + 2, 2)));
		if (d >= 1) {
			return 0;
		}
		double prof = 1 - d;
		return crest * Math.pow(prof, 1.55);
	}

	/** The range's summits widened: nothing high stands more than about a block over the ground a block out. */
	private static double[] widen(double[] mt) {
		for (int pass = 0; pass < 28; pass++) {
			double[] next = mt.clone();
			for (int z = 1; z < SZ - 1; z++) {
				for (int x = 1; x < SX - 1; x++) {
					int i = z * SX + x;
					double m = Math.max(Math.max(mt[i - 1], mt[i + 1]), Math.max(mt[i - SX], mt[i + SX]));
					if (m > 10 && m - 1.1 > next[i]) {
						next[i] = m - 1.1;
					}
				}
			}
			mt = next;
		}
		return mt;
	}

	/** The ground before the south was built, over the plain's height {@code plain} (range included). */
	private static int oldGround(int x, int z, double plain, double lk) {
		// The camera's shore, gently up toward the viewer.
		double h = plain + Math.max(0, (z - 150) / 26.0) * 2;
		h = shoreAndCamp(h, x, z, lk);
		int hi = (int) Math.round(Math.min(SY - 6, h));
		// Open water before the title camera (it stands off the near shore, the lake round its feet).
		if (z >= 127 && x >= 88 && x <= 121) {
			hi = Math.min(hi, WATER - 2 - (int) (fbm(x * 0.1, z * 0.1, 9, 2) * 1.5));
		}
		// Nothing level with the water's surface: a block there reads as a plank afloat. Under it, or a step over it.
		if (hi == WATER) {
			hi = lk > 0 ? WATER - 1 : WATER + 1;
		}
		return hi;
	}

	private void terrain() {
		// The range, its summits widened: nothing high stands more than about a block over the ground a block out, so no peak
		// is a needle (each is a slope of at least a block in per block up).
		double[] mt = new double[SX * SZ];
		for (int z = 0; z < SZ; z++) {
			for (int x = 0; x < SX; x++) {
				mt[z * SX + x] = mountains(x, z);
			}
		}
		// The range as it was before its summits were shaped (look 11): the old forest's draws still read that ground, so the
		// trees in front of the cameras grow where they always did.
		double[] mtOld = widen(mt.clone());
		northSummits(mt);
		mt = widen(mt);
		// One notch in the range's far crest at x 113 (its top ran level for five columns against the sky, top centre-left of
		// the title's view): a block lower there.
		for (int z = 2; z <= 8; z++) {
			mt[z * SX + 113] -= 1.2;
		}
		// The south: behind the title camera and beside it (out of every still's view; see southGround).
		for (int z = 0; z < SZ; z++) {
			for (int x = 0; x < SX; x++) {
				// Also the old bank west of the camera (x 61-87, z 127-136), out of the title's still on every width: left as it
				// was, it ran into the bay as a narrow raised strip of dirt (a pillar in the water when the view turns there).
				south[z * SX + x] = (z > 136 || x >= 156 && z >= 128 || z >= 127 && x > 60 && x < 88) && !seenByMenus(x, z);
			}
		}
		boolean[] oldLawn = new boolean[SX * OLD_SZ];
		for (int z = 0; z < SZ; z++) {
			for (int x = 0; x < SX; x++) {
				int i = z * SX + x;
				// The plain: rolling, gentler on the camera's side of the lake.
				double base = 22.5 + (fbm(x * 0.035, z * 0.035, 1, 4) - 0.5) * (z > 124 ? 2.4 : 5);
				double plain = base + mt[i];
				double lk = lake(x, z);
				if (z < OLD_SZ) {
					// The ground as it was before the south was built (all of it outside the south).
					int hi = oldGround(x, z, plain, lk);
					// And before the range's summits were shaped: what the old forest's draws read.
					oldHeight[i] = oldGround(x, z, base + mtOld[i], lk);
					drawHeight[i] = oldHeight[i] + (int) Math.round(eastEdgeLook10(x, z));
					// The world's east edge beyond the camp rises a little, never past EDGE_TOP (under the title camera's eye: only
					// the edge forest's crowns stand over the horizon there; the old forest's draws still read the old ground).
					height[i] = edgeGround(x, z, hi);
				}
				if (south[i]) {
					height[i] = southGround(x, z, plain, lk);
					if (z < OLD_SZ) {
						drawHeight[i] = southGround(x, z, plain, lk, eastEdgeLook10(x, z));
					}
				}
			}
		}
		// The near-right bank (the title view's bottom right): level grass to the water, all of it facing the moon (no dark
		// walls toward the camera).
		for (int z = 115; z < 141; z++) {
			double edge = 121.5 + (fbm(z * 0.21, 3.3, 41, 2) - 0.5) * 3.2 + (fbm(z * 0.6, 7.7, 42, 2) - 0.5) * 2.2 - Math.max(0, z - 120) * 0.12;
			for (int x = 119; x <= 136; x++) {
				if (x < edge) {
					continue;
				}
				int hh = WATER + 1;
				int i = z * SX + x;
				oldLawn[i] = true;
				if (oldHeight[i] < hh || oldHeight[i] <= WATER) {
					oldHeight[i] = hh;
				}
				if (south[i]) {
					// The south's shore is its own (the bank no longer runs on in a straight raised edge behind the camera).
					continue;
				}
				lawn[i] = true;
				if (height[i] < hh || height[i] <= WATER) {
					height[i] = hh;
				}
				if (drawHeight[i] < hh || drawHeight[i] <= WATER) {
					drawHeight[i] = hh;
				}
			}
		}
		// No lone block standing over a southern summit (a one-block needle read as a stray block on the peak): a column stands
		// at most one over the highest of its four neighbours.
		int[] before = height.clone();
		for (int z = 1; z < SZ - 1; z++) {
			for (int x = 1; x < SX - 1; x++) {
				int i = z * SX + x;
				if (south[i] && before[i] > WATER + 2) {
					int m = Math.max(Math.max(before[i - 1], before[i + 1]), Math.max(before[i - SX], before[i + SX]));
					height[i] = Math.min(before[i], m + 1);
				}
			}
		}
		// Outside the south, where the ground moved since look 10 (the range's summits, the east edge): the old forest's draws
		// read the ground and top block as they were, so every tree in front of the cameras stands where it did.
		// (The south's own ground there as it was too: a column's top block reads its neighbours.)
		int[] was = height.clone();
		System.arraycopy(drawHeight, 0, was, 0, SX * OLD_SZ);
		for (int z = 0; z < OLD_SZ; z++) {
			for (int x = 0; x < SX; x++) {
				int i = z * SX + x;
				if (south[i]) {
					continue;
				}
				int h = was[i];
				drawTop[i] = top(x, z, h, h - lowest(was, SZ, x, z, h), lawn[i], shoreOld(x, z, h), false);
				int now = height[i];
				oldDraw[i] = h != now || drawTop[i] != top(x, z, now, now - lowest(height, SZ, x, z, now), lawn[i], shoreOld(x, z, now), false);
			}
		}
		// The south's ground as it was, its top block as it was: what the old forest's draws read there.
		oldGround = true;
		for (int z = 0; z < OLD_SZ; z++) {
			for (int x = 0; x < SX; x++) {
				int i = z * SX + x;
				if (south[i]) {
					int h = oldHeight[i];
					oldTop[i] = top(x, z, h, h - lowest(oldHeight, OLD_SZ, x, z, h), oldLawn[i], shoreOld(x, z, h), false);
				}
			}
		}
		oldGround = false;
		for (int z = 0; z < SZ; z++) {
			for (int x = 0; x < SX; x++) {
				int h = height[z * SX + x];
				int low = lowest(height, SZ, x, z, h);
				int from = Math.max(0, Math.min(h - 3, low - 2));
				int drop = h - low;
				boolean inSouth = south[z * SX + x];
				boolean shore = inSouth ? h <= WATER + 2 && (shoreOld(x, z, h) || bayRing(x, z) > 0.25) : shoreOld(x, z, h);
				// The south's far ground (seen small, through the haze) in broad patches, not block by block: fewer faces.
				boolean far = inSouth && Math.hypot(x + 0.5 - CAM_X, z + 0.5 - CAM_Z) > SOUTH_NEAR;
				// The snow line wavers; on a cliff the stone shows through. The south's peaks use the same line as their tops (the
				// drifts under a snowy top too, so a slope is not white treads over bare rock risers: even bands).
				double snowLine = snowLine(x, z, far);
				LiveScene.Block topBlock = top(x, z, h, drop, lawn[z * SX + x], shore, far);
				// Under the south's bare tops the riser below is rock as well (a step of rock over a dirt band read as a terrace).
				boolean rockBelow = inSouth && !shore && h > 24 && bare(topBlock);
				for (int y = from; y <= h; y++) {
					LiveScene.Block b;
					if (y == h) {
						b = topBlock;
					} else if (rockBelow) {
						b = y > 34 ? farRock(x, y, z) : lowRock(x, y, z);
					} else if (y >= h - 2 && h < 36) {
						b = h < WATER ? gravel : dirt;
					} else if (y >= snowLine + 3 && y >= h - 1 && drop <= 2) {
						// Drifts on the ledges just under a snowy top.
						b = snow;
					} else if (far) {
						b = fbm(x * 0.06, z * 0.06 + y * 0.1, 17, 2) < 0.62 ? stone : andesite;
					} else {
						b = hash(x, y * 7 + z, 17) < 0.8 ? stone : andesite;
					}
					s.set(x, y, z, b);
				}
				for (int y = h + 1; y <= WATER; y++) {
					s.set(x, y, z, water);
				}
			}
		}
	}

	/** The land round the lake sunk to its beach and bed, and the camp's level ground, over the plain's height {@code h}. */
	private static double shoreAndCamp(double h, int x, int z, double lk) {
		// The land round the lake sinks to a low beach (no bank wall), its height wandering a block or two along the shore
		// so the edge never runs straight, then rises to the plain.
		double ring = lakeRing(x, z);
		double beach = WATER + 1.4 + (fbm(x * 0.09, z * 0.09, 43, 2) - 0.5) * 2.6;
		h = h * (1 - ring * 0.8) + beach * ring * 0.8;
		if (lk > 0) {
			double bed = WATER - 1 - lk * 4 - fbm(x * 0.1, z * 0.1, 9, 2) * 1.5;
			h = h * (1 - lk) + bed * lk;
		}
		// The camp's ground: level, sloping gently down to the lake and the meadow round it.
		double ox = Math.max(0, Math.max(campEdgeX(z) - x, x - 152));
		double oz = Math.max(0, Math.max(92 - z, z - campEdgeZ(x)));
		double outside = Math.sqrt(ox * ox + oz * oz);
		double flat = 1 - smooth(0, 7, outside);
		return h * (1 - flat) + CAMP_Y * flat;
	}

	/** The lowest of (x, z)'s ground and its four neighbours' (within the first {@code rows} rows of {@code heights}). */
	private static int lowest(int[] heights, int rows, int x, int z, int h) {
		int low = h;
		for (int k = 0; k < 4; k++) {
			int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0);
			int nz = z + (k == 2 ? 1 : k == 3 ? -1 : 0);
			if (nx >= 0 && nz >= 0 && nx < SX && nz < rows) {
				low = Math.min(low, heights[nz * SX + nx]);
			}
		}
		return low;
	}

	/** Whether ground {@code h} at (x, z) is the lake's own low shore. */
	private static boolean shoreOld(int x, int z, int h) {
		return h <= WATER + 2 && (lake(x, z) > 0 || lakeRing(x, z) > 0.25);
	}

	/**
	 * The south's columns seen only far off from the title camera (past {@link #SOUTH_NEAR}), with nothing but the south within
	 * 8 columns (a merged face reaches 8 from its middle): their light is baked at half the texels (the first build stays as
	 * quick as it was). Nothing any menu's still shows.
	 */
	private boolean[] coarseLight() {
		// Columns not in the south, summed over every rectangle from the corner (a box's count in four reads).
		int[] sum = new int[(SX + 1) * (SZ + 1)];
		for (int z = 0; z < SZ; z++) {
			for (int x = 0; x < SX; x++) {
				sum[(z + 1) * (SX + 1) + x + 1] = (south[z * SX + x] ? 0 : 1) + sum[z * (SX + 1) + x + 1] + sum[(z + 1) * (SX + 1) + x]
					- sum[z * (SX + 1) + x];
			}
		}
		boolean[] out = new boolean[SX * SZ];
		for (int z = 0; z < SZ; z++) {
			for (int x = 0; x < SX; x++) {
				if (!south[z * SX + x] || Math.hypot(x + 0.5 - CAM_X, z + 0.5 - CAM_Z) <= SOUTH_NEAR) {
					continue;
				}
				int x0 = Math.max(0, x - 8);
				int z0 = Math.max(0, z - 8);
				int x1 = Math.min(SX, x + 9);
				int z1 = Math.min(SZ, z + 9);
				int others = sum[z1 * (SX + 1) + x1] - sum[z0 * (SX + 1) + x1] - sum[z1 * (SX + 1) + x0] + sum[z0 * (SX + 1) + x0];
				out[z * SX + x] = others == 0;
			}
		}
		return out;
	}

	/**
	 * Whether a menu's still (any place but the title's, on a window up to 32:9 wide, with a few degrees to spare) looks over
	 * the column (x, z): the multiplayer view's left edge reaches the west behind the title camera. Those columns stay as
	 * they were, so the stills do too.
	 */
	static boolean seenByMenus(int x, int z) {
		for (LiveShots.Spot spot : LiveShots.Spot.values()) {
			if (spot == LiveShots.Spot.TITLE) {
				continue;
			}
			LiveRenderer.Camera c = LiveShots.of(spot);
			double dx = x + 0.5 - c.x;
			double dz = z + 0.5 - c.z;
			double dist = Math.hypot(dx, dz);
			// Yaw 0 looks toward -z, turning right toward +x.
			double yaw = Math.toDegrees(Math.atan2(dx, -dz));
			double off = Math.abs(((yaw - c.yaw) % 360 + 540) % 360 - 180);
			double half = Math.toDegrees(Math.atan(Math.tan(Math.toRadians(c.fov / 2)) * 32 / 9));
			if (off <= half + 3 + Math.toDegrees(Math.atan(0.75 / Math.max(1, dist)))) {
				return true;
			}
		}
		return false;
	}

	/** Whether (x, z) is the new south (false while the old ground's blocks are worked out: they stay as they were). */
	private boolean inSouth(int x, int z) {
		return !oldGround && south[z * SX + x];
	}

	private boolean oldGround;

	/** The top block of the ground {@code h} at (x, z), {@code drop} over its lowest neighbour. */
	private LiveScene.Block top(int x, int z, int h, int drop, boolean isLawn, boolean shore, boolean far) {
		double snowLine = snowLine(x, z, inSouth(x, z) && far);
		boolean rocky = h > 44 || drop >= 2 && h > 30;
		if (h < WATER) {
			return fbm(x * 0.07, z * 0.07, 11, 2) < 0.45 ? gravel : sand;
		} else if (isLawn) {
			return meadow(x, z);
		} else if (far && !shore) {
			// Far: the same blocks in broad patches (a face spans many blocks), seen small through the haze. Snow as the
			// northern range's: on the gentler tops over the wandering line, never on a steep face (the rock shows there).
			// A rock rib stays rock up to the summit's own cap.
			if (h > 36 && h < snowLine + 9 && inSouth(x, z) && southRib(x, z)) {
				return farRock(x, h, z);
			} else if (h >= snowLine && drop <= 1 || h >= snowLine + 6 && drop <= 2) {
				return snow;
			} else if (h > 36 || drop >= 2 && h > 25) {
				// Rock as the northern range's: stone and andesite block by block, gravel in the clefts, so a face reads as rock
				// at any distance (broad patches of one block came out as smooth flat faces).
				return farRock(x, h, z);
			} else if (southStep(x, z, h, drop)) {
				return stepRock(x, h, z);
			}
			double n = fbm(x * 0.045, z * 0.045, 67, 2);
			return n < 0.42 ? grassDeep : n > 0.62 ? grassLight : grass;
		} else if (shore) {
			// The lake's edge: grass down to the water in most places, between them ragged runs of coarse dirt, podzol
			// and mud (no brighter than the grass), sand only in a few small coves. Never one pale line.
			double edge = fbm(x * 0.09, z * 0.09, 47, 2) + (hash(x, z, 48) - 0.5) * 0.2;
			double kind = fbm(x * 0.13, z * 0.13, 13, 2) + (hash(x, z, 49) - 0.5) * 0.12;
			return h > WATER + 1 || edge > 0.5 ? meadow(x, z)
				: kind < 0.45 ? coarse : kind < 0.72 ? (inSouth(x, z) ? podzol : bankMix(x, z)) : hash(x, z, 50) < 0.25 ? sand : podzol;
		} else if (h >= snowLine + 6 || h >= snowLine && drop <= 2) {
			return snow;
		} else if (rocky) {
			double r = hash(x, z, 14);
			return r < 0.55 ? stone : r < 0.85 ? andesite : gravel;
		} else if (inSouth(x, z) && southStep(x, z, h, drop)) {
			return stepRock(x, h, z);
		} else if (drop >= 3) {
			return hash(x, z, 15) < 0.6 ? coarse : stone;
		} else if (z < 76 && hash(x, z, 16) < 0.35) {
			return podzol;
		}
		return meadow(x, z);
	}

	/**
	 * The snow line at (x, z). The south's far peaks are lower than the northern range's, so their snow lies 15 lower; there
	 * it also wanders more (about 5 blocks either way, a finer wave over the broad one), so no two peaks wear one level cap.
	 */
	private static double snowLine(int x, int z, boolean southFar) {
		double line = 57 + (fbm(x * 0.07, z * 0.07, 65, 2) - 0.5) * 6;
		if (southFar) {
			line += -15 + (fbm(x * 0.21, z * 0.21, 66, 2) - 0.5) * 5 + (hash(x, z, 67) - 0.5) * 1.5;
		}
		return line;
	}

	/**
	 * The bank's low edge at the water: coarse dirt and dirt mixed block by block, the colours of the dirt bank over it
	 * (nothing grows on them, as on the mud before). Mud's dark side read as a level slab afloat at the waterline (one dark
	 * strip many blocks long); a stone block there read as a lone placed block.
	 */
	private LiveScene.Block bankMix(int x, int z) {
		return hash(x, z, 51) < 0.55 ? coarse : dirt;
	}

	/** A far rock block: stone and andesite mixed block by block, gravel where the noise dips (clefts). */
	private LiveScene.Block farRock(int x, int y, int z) {
		double r = hash(x, y * 7 + z, 14);
		return fbm(x * 0.15, z * 0.15 + y * 0.05, 15, 2) < 0.3 ? gravel : r < 0.6 ? stone : andesite;
	}

	/**
	 * Whether the south's ground at (x, z) is a step up its slopes whose riser shows bare ground: on the ridge and hills, in
	 * patches, so a slope seen from the low title camera is not one wall of grass blocks' dirt sides stacked in terraces.
	 */
	private static boolean southStep(int x, int z, int h, int drop) {
		return drop >= 1 && h > 24 && fbm(x * 0.09, z * 0.09, 16, 2) + (hash(x, z, 20) - 0.5) * 0.12 > 0.19;
	}

	/**
	 * A step's bare riser: coarse dirt, gravel or rock (its tread, the block behind it, stays grass). Low risers, seen near
	 * through the trees, are never plain stone: at night a lone stone block among dark dirt reads as a pale speck.
	 */
	private LiveScene.Block stepRock(int x, int h, int z) {
		double k = fbm(x * 0.13, z * 0.13, 18, 2) + (hash(x, z, 19) - 0.5) * 0.25;
		if (k < 0.38) {
			return coarse;
		} else if (k < 0.5) {
			return gravel;
		}
		return h > 34 ? farRock(x, h, z) : lowRock(x, h, z);
	}

	/** Low rock on the south's near slopes: andesite and cobblestone, no plain stone (see {@link #stepRock}). */
	private LiveScene.Block lowRock(int x, int y, int z) {
		return hash(x, y * 7 + z, 21) < 0.55 ? andesite : cobble;
	}

	/** Whether {@code b} is one of the far south's rock or bare-ground tops (the blocks under it are rock too, not dirt). */
	private boolean bare(LiveScene.Block b) {
		return b == stone || b == andesite || b == cobble || b == gravel || b == coarse;
	}

	// ---------------------------------------------------------------------------------------------------------------- south

	/** The title camera's place on the ground (the bay round it, the south's distances). */
	private static final double CAM_X = 105;
	private static final double CAM_Z = 134;
	/** How far from the title camera the south's plants grow. */
	private static final double SOUTH_PLANTS = 34;
	/** Past this from the title camera the south's ground is laid in broad patches (fewer faces). */
	private static final double SOUTH_NEAR = 36;

	/**
	 * How far (x, z) is out of the bay behind the title camera: under 1 is water. An uneven half-ellipse round the camera, the
	 * lake's own south end: its shore wanders a few blocks and curves back north to the lake's sides.
	 */
	static double bayDistance(double x, double z) {
		// Narrower on the east, where it meets the near-right bank's lawn (its shore runs on from the lawn's edge).
		double dx = (x - CAM_X) / (x > CAM_X ? 17.0 : 28.0);
		double dz = (z - CAM_Z) / 31.0;
		double wobble = (fbm(x * 0.08, z * 0.08, 201, 2) - 0.5) * 0.34 + (fbm(x * 0.21, z * 0.21, 202, 2) - 0.5) * 0.12;
		return Math.sqrt(dx * dx + dz * dz) + wobble;
	}

	/** How much (x, z) is the bay's beach: 1 at the water, falling to 0 well inland (a low shore, no bank). */
	static double bayRing(double x, double z) {
		return Math.max(0, Math.min(1, (1.42 - bayDistance(x, z)) / 0.42));
	}

	/**
	 * The south's ground at (x, z) (the plain's height {@code plain} there): the bay behind the camera with its beach, a meadow
	 * rising to a forest, a forested ridge that closes the southern horizon with a few snowy tops, hills to the east and a
	 * lower ridge to the west wrapping round into it. Every edge of the world sits behind a crest.
	 */
	private static int southGround(int x, int z, double plain, double lk) {
		return southGround(x, z, plain, lk, eastEdge(x, z));
	}

	/** The south's ground with the east edge {@code edge} at (x, z). */
	private static int southGround(int x, int z, double plain, double lk, double edge) {
		// The meadow lies low behind the bay (the eye sees across it) and rises gently toward the forest.
		double h = plain - 0.8 * smooth(50, 70, x) + smooth(150, 196, z) * 4.5;
		// The far shapes, the highest wins (where two meet, one ridge runs into the other).
		h += Math.max(Math.max(southRidge(x, z), edge), Math.max(eastHills(x, z), westRidge(x, z)));
		if (h > 38) {
			// Ribs and gullies down the high faces (as the northern range), so the tops are rock and snow, not smooth snow.
			double g = 1 - Math.abs(fbm(x * 0.12, z * 0.08, 263, 3) * 2 - 1);
			h += (g - 0.5) * Math.min(1, (h - 38) / 10) * 9;
			// Uneven steps: about a block either way a column, so a slope's contour steps never run on as even rings (white
			// treads over shaded risers, a stepped pyramid); a rock rib stands a block proud of the slope beside it.
			h += (hash(x, z, 271) - 0.5) * 1.8 * Math.min(1, (h - 38) / 6);
			if (southRib(x, z)) {
				h += 1;
			}
		}
		// The lake's own shore where the south meets it (as before), and the camp's ground.
		h = shoreAndCamp(h, x, z, lk);
		// The bay: the land sinks to a low beach round it (never a bank wall), then its bed.
		double ring = bayRing(x, z);
		double beach = WATER + 1.2 + (fbm(x * 0.09, z * 0.09, 203, 2) - 0.5) * 1.0;
		h = h * (1 - ring) + beach * ring;
		double bay = Math.max(0, Math.min(1, (1 - bayDistance(x, z)) / 0.28));
		if (bay > 0) {
			double bed = WATER - 1 - bay * 3 - fbm(x * 0.1, z * 0.1, 9, 2) * 1.5;
			h = h * (1 - bay) + bed * bay;
		}
		int hi = (int) Math.round(Math.min(SY - 6, h));
		if (hi == WATER) {
			hi = bay > 0 || lk > 0 ? WATER - 1 : WATER + 1;
		}
		return hi;
	}

	/**
	 * The southern ridge over the meadow: a crest wandering in depth, uneven peaks along it (ridged noise) and two summits
	 * over the snow line, its back falling away behind the crest so the world's edge never shows.
	 */
	static double southRidge(double x, double z) {
		double crestZ = 205 + (fbm(x * 0.019, 1.5, 211, 3) - 0.5) * 12;
		double along = 1 - Math.abs(fbm(x * 0.028, 4.1, 212, 4) * 2 - 1);
		// Peaks and saddles of clearly different heights (never one level top), lower in the saddles than before so the
		// summits stand as mountains over forested foothills, not over one wall.
		double crest = 10 + 15 * along * along * along;
		// Two summits, off the view's middle (south-west and south-east), over the snow line, and a lower one between them:
		// each a sharp top with uneven shoulders (one side longer than the other, a ridged wave along them), as the northern
		// range's peaks, never a rounded dome.
		crest += summit(x, 52, 11, 12, 20) + summit(x, 150, 10, 12, 9) + summit(x, 100, 5, 9, 11) + summit(x, 36, 2.5, 4, 3);
		crest += (1 - Math.abs(fbm(x * 0.09, 6.3, 214, 2) * 2 - 1) - 0.5) * 3;
		// A finer ridged wave along the crest: no shoulder runs level for more than a few columns.
		crest += (1 - Math.abs(fbm(x * 0.23, 8.1, 215, 2) * 2 - 1) - 0.5) * 2.6;
		double front = 40 * (0.8 + 0.4 * fbm(x * 0.03, 9.7, 213, 2));
		double d = z <= crestZ ? (crestZ - z) / front : (z - crestZ) / 13.0;
		if (d >= 1) {
			return 0;
		}
		// Concave: the foot rises gently (the forest's ground, the step faces short), the upper slopes steepen to the rock.
		return crest * Math.pow(1 - d, z <= crestZ ? 1.9 : 1.25);
	}

	/** Where rock ribs run down the southern summits' faces (x of each rib's line; it wanders a little with z). */
	private static final int[] RIBS = {44, 56, 62, 97, 104, 145, 155};

	/**
	 * Whether (x, z) is on a rock rib down a southern summit's north face (toward the title camera): a narrow band along the
	 * fall line, rock up to the top's snow, so the slope reads as rock and snow sheets rather than even white steps.
	 */
	static boolean southRib(int x, int z) {
		if (z < 170 || z > 212) {
			return false;
		}
		for (int r : RIBS) {
			double line = r + (fbm(z * 0.12, r * 0.37, 291, 2) - 0.5) * 4;
			if (Math.abs(x + 0.5 - line) < 0.8) {
				return true;
			}
		}
		return false;
	}

	/**
	 * A summit's rise along the crest at {@code x}: {@code height} at {@code x0}, falling to nothing {@code west} blocks to the
	 * west and {@code east} to the east, steepest at the top (a sharp summit, the shoulders uneven).
	 */
	private static double summit(double x, double x0, double height, double west, double east) {
		double k = Math.max(0, 1 - (x < x0 ? (x0 - x) / west : (x - x0) / east));
		return height * Math.pow(k, 1.6);
	}

	/**
	 * The rolling forested hills east of the camp, rising toward the world's east edge and running south into the ridge. Their
	 * crest steps up and down a block or three every few blocks (a level top edge read as a terrace wall between the trees).
	 */
	static double eastHills(double x, double z) {
		double rise = smooth(142, 172, x) * (1 - 0.2 * smooth(171, 176, x));
		double rolls = 9 + 9 * fbm(z * 0.045, x * 0.03, 221, 3) + (fbm(z * 0.19, x * 0.13, 225, 2) - 0.5) * 7;
		return rise * rolls * smooth(126, 150, z);
	}

	/**
	 * A low rise along the world's east edge beyond the camp, the edge forest's ground (see {@link #edgeForest}): it steps
	 * unevenly, a block to four, every two to four columns. Kept under the title camera's eye (EDGE_TOP): a higher rise read
	 * as a dirt wall with a flat top behind the camp's trees.
	 */
	static double eastEdge(double x, double z) {
		double rise = smooth(160, 175, x);
		// Steps of uneven length along the edge (a cell of 2-4 columns, each its own height).
		double along = z + (fbm(z * 0.11, 3.1, 241, 2) - 0.5) * 6;
		int cell = (int) Math.floor(along / 3.0);
		double top = 1 + Math.floor(hash(cell, 7, 242) * 4);
		return rise * top * smooth(88, 100, z);
	}

	/** The east edge's ground never rises past this (the title camera's eye is at 24.4). */
	static final int EDGE_TOP = 25;

	/**
	 * The old ground {@code hi} at (x, z) with the east edge beyond the camp: toward the world's edge it goes to a level of its
	 * own per step (2-4 columns along the edge), 21 to {@link #EDGE_TOP}, each step two or three blocks off the one before (no
	 * level run, no wall: the edge forest's crowns, not its ground, meet the sky).
	 */
	static int edgeGround(int x, int z, int hi) {
		double w = smooth(160, 175, x) * smooth(76, 88, z);
		if (w <= 0) {
			return hi;
		}
		double along = z + (fbm(z * 0.11, 3.1, 241, 2) - 0.5) * 6;
		int cell = (int) Math.floor(along / 3.0);
		int level = 0;
		for (int k = 0; k <= cell; k++) {
			level = (level + 2 + (int) (hash(k, 7, 242) * 2)) % 5;
		}
		return (int) Math.round(hi + (EDGE_TOP - 4 + level - hi) * w);
	}

	/** The east edge as it was at look 10 (what the old forest's draws read there). */
	private static double eastEdgeLook10(double x, double z) {
		double rise = smooth(163, 175, x);
		double top = 5 + 4 * fbm(z * 0.09, 3.1, 241, 2) + (fbm(z * 0.3, 1.7, 242, 2) - 0.5) * 3;
		return rise * top * smooth(92, 106, z);
	}

	/**
	 * The lower western ridge along the world's west edge, south of the old forest: forested, its crest ridged and uneven, kept
	 * under the snow (a smooth snowy hump there read as a dome).
	 */
	static double westRidge(double x, double z) {
		double rise = smooth(36, 5, x) * (1 - 0.2 * smooth(5, 0, x));
		double along = 1 - Math.abs(fbm(z * 0.04, 2.9, 231, 3) * 2 - 1);
		double knots = (fbm(z * 0.17, x * 0.11, 232, 2) - 0.5) * 6;
		return rise * (9 + 6 * along * along + knots) * smooth(158, 178, z);
	}

	/** The meadow's grass at (x, z): three greens in soft patches. */
	private LiveScene.Block meadow(int x, int z) {
		// Worn ground round the camp: coarse dirt and podzol in a few small soft patches, so its lawn isn't one green sheet.
		if (x >= 120 && x <= 154 && z >= 90 && z <= 132) {
			double w = fbm(x * 0.2, z * 0.2, 71, 2) + (hash(x, z, 72) - 0.5) * 0.08;
			if (w > 0.6) {
				return w > 0.68 ? coarse : podzol;
			}
		}
		// Broad patches plus a finer mottle, so the ground near a camera isn't one flat green either.
		double n = fbm(x * 0.09, z * 0.09, 67, 3) * 0.7 + fbm(x * 0.35, z * 0.35, 69, 2) * 0.3 + (hash(x, z, 68) - 0.5) * 0.12;
		return n < 0.40 ? grassDeep : n > 0.60 ? grassLight : grass;
	}

	/** Any of the meadow's grasses. */
	private boolean isGrass(LiveScene.Block b) {
		return b == grass || b == grassDeep || b == grassLight;
	}

	private static double smooth(double e0, double e1, double v) {
		double k = Math.max(0, Math.min(1, (v - e0) / (e1 - e0)));
		return k * k * (3 - 2 * k);
	}

	private int ground(int x, int z) {
		return height[Math.max(0, Math.min(SZ - 1, z)) * SX + Math.max(0, Math.min(SX - 1, x))];
	}

	private void reserve(int x0, int z0, int x1, int z1) {
		for (int z = Math.max(0, z0); z <= Math.min(SZ - 1, z1); z++) {
			for (int x = Math.max(0, x0); x <= Math.min(SX - 1, x1); x++) {
				reserved[z * SX + x] = true;
			}
		}
	}

	/** Makes (x0..x1, z0..z1) flat at {@code y} (grass on top), filling below and clearing above. */
	/** Where the camp's level ground starts toward the lake (west), wandering with the shore. */
	static int campEdgeX(int z) {
		return 124 + (int) Math.round(fbm(z * 0.23, 5.5, 101, 2) * 8);
	}

	/** Where the camp's level ground ends toward the camera (south), wandering. */
	static int campEdgeZ(int x) {
		return 120 + (int) Math.round(fbm(x * 0.21, 8.5, 103, 2) * 9);
	}

	private void flatten(int x0, int z0, int x1, int z1, int y) {
		for (int z = z0; z <= z1; z++) {
			for (int x = x0; x <= x1; x++) {
				for (int yy = y - 4; yy <= y; yy++) {
					s.set(x, yy, z, yy == y ? meadow(x, z) : dirt);
				}
				for (int yy = y + 1; yy < SY; yy++) {
					s.set(x, yy, z, null);
				}
				height[z * SX + x] = y;
				if (z < OLD_SZ) {
					oldDraw[z * SX + x] = false;
				}
			}
		}
	}

	// --------------------------------------------------------------------------------------------------------------- camp

	/** The camp's ground height. */
	static final int CAMP_Y = 21;

	private void camp() {
		// The camp sits on the near-right shore.
		// Level ground with a ragged edge toward the water (no straight bank), the stall and the paths always on it.
		for (int z = 92; z <= 130; z++) {
			for (int x = 124; x <= 152; x++) {
				boolean onPath = x >= 125 && z >= 96 && z <= 113;
				if (onPath || x >= campEdgeX(z) && z <= campEdgeZ(x)) {
					flatten(x, z, x, z, CAMP_Y);
				}
			}
		}
		reserve(126, 88, 156, 126);
		cabin(136, 96);
		// Paths: the door to the fire, the fire to the jetty and to the stall.
		for (int z = 104; z <= 108; z++) {
			pathAt(140, z);
			if (z % 2 == 0) {
				pathAt(141, z);
			}
		}
		for (int x = 127; x <= 136; x++) {
			pathAt(x, 111);
			if (x % 3 != 0) {
				pathAt(x, 112);
			}
		}
		for (int z = 102; z <= 110; z++) {
			pathAt(128, z);
			if (z % 3 != 1) {
				pathAt(129, z);
			}
		}
		// The fire before the door, its stone ring and log seats.
		int fx = 140;
		int fz = 110;
		s.set(fx, CAMP_Y + 1, fz, campfire);
		s.set(fx, CAMP_Y + 2, fz, campfireFire);
		for (int k = -1; k <= 1; k++) {
			s.set(fx + k, CAMP_Y, fz - 2, hash(k, 1, 3) < 0.5 ? cobble : mossyCobble);
			s.set(fx + k, CAMP_Y, fz + 2, hash(k, 2, 3) < 0.5 ? cobble : mossyCobble);
			s.set(fx - 2, CAMP_Y, fz + k, hash(k, 3, 3) < 0.5 ? cobble : mossyCobble);
			s.set(fx + 2, CAMP_Y, fz + k, hash(k, 4, 3) < 0.5 ? cobble : mossyCobble);
		}
		// Log benches either side of the fire (none between it and the camera), the ring of ground round it kept clear.
		// (Both lying along x: each shows the camera its long stripped side, so they match.)
		for (int x = 3; x <= 5; x++) {
			s.set(fx + x, CAMP_Y + 1, fz, benchX);
			s.set(fx - x, CAMP_Y + 1, fz, benchX);
		}
		// Workbench corner (Settings): a lean-to on the cabin's east side.
		int wx = 146;
		int wz = 97;
		// A plank floor under the lean-to, and a second lantern hung over the anvil so it reads.
		for (int x = wx - 1; x <= wx + 3; x++) {
			for (int z = wz - 1; z <= wz + 7; z++) {
				if (isGrass(s.get(x, CAMP_Y, z)) || s.get(x, CAMP_Y, z) == path) {
					s.set(x, CAMP_Y, z, planks);
				}
			}
		}
		s.set(wx + 1, CAMP_Y + 3, wz + 2, hangingLantern);
		s.set(wx, CAMP_Y + 1, wz + 1, crafting);
		s.set(wx, CAMP_Y + 1, wz + 2, smithing);
		// The anvil a step forward of the tables (staggered, not lined up).
		s.set(wx + 1, CAMP_Y + 1, wz + 4, anvil);
		for (int z = wz - 1; z <= wz + 7; z++) {
			if (z == wz - 1 || z == wz + 7) {
				for (int y = CAMP_Y + 1; y <= CAMP_Y + 3; y++) {
					s.set(wx + 3, y, z, fence);
				}
			}
			// The roof runs in under the cabin's eave (no crack of sky between them).
			for (int x = wx - 1; x <= wx + 3; x++) {
				if (s.empty(x, CAMP_Y + 4, z)) {
					s.set(x, CAMP_Y + 4, z, darkSlab);
				}
			}
		}
		s.set(wx + 3, CAMP_Y + 1, wz, fence);
		s.set(wx + 3, CAMP_Y + 2, wz, lantern);
		reserve(wx - 1, wz - 2, wx + 6, wz + 8);
		// Market stall (Store): orange and white canopy, crates and a lantern, west of the cabin (clear of the title view's
		// line to the cabin and the fire).
		int mx = 126;
		int mz = 98;
		for (int x = mx; x <= mx + 4; x++) {
			for (int z = mz; z <= mz + 3; z++) {
				s.set(x, CAMP_Y + 4, z, (x - mx) % 2 == 0 ? orangeWool : brownWool);
			}
		}
		for (int y = CAMP_Y + 1; y <= CAMP_Y + 3; y++) {
			s.set(mx, y, mz, fence);
			s.set(mx + 4, y, mz, fence);
			s.set(mx, y, mz + 3, fence);
			s.set(mx + 4, y, mz + 3, fence);
		}
		s.set(mx + 1, CAMP_Y + 1, mz + 1, barrel);
		s.set(mx + 2, CAMP_Y + 1, mz + 1, hay);
		s.set(mx + 3, CAMP_Y + 1, mz + 1, barrel);
		// The counter along the front with produce on it; crates and the lantern behind.
		s.set(mx + 1, CAMP_Y + 1, mz + 3, melon);
		s.set(mx + 2, CAMP_Y + 1, mz + 3, barrel);
		s.set(mx + 3, CAMP_Y + 1, mz + 3, pumpkin);
		// The lantern on the counter's middle barrel, level with the produce either side.
		s.set(mx + 2, CAMP_Y + 2, mz + 3, lantern);
		for (int x = mx - 1; x <= mx + 5; x++) {
			for (int z = mz - 1; z <= mz + 4; z++) {
				if (s.get(x, CAMP_Y, z) != null && s.empty(x, CAMP_Y + 1, z) == false && s.get(x, CAMP_Y + 1, z).shape == LiveScene.CROSS) {
					s.set(x, CAMP_Y + 1, z, null);
				}
			}
		}
		reserve(mx - 2, mz - 2, mx + 6, mz + 5);
		// A short landing stage off the camp's shore (kept short and unlit: the title's middle, where its buttons sit, stays
		// open lake).
		int jz = 110;
		for (int x = 122; x <= 126; x++) {
			for (int z = jz; z <= jz + 2; z++) {
				if (s.get(x, WATER + 1, z) == null) {
					s.set(x, WATER + 1, z, slab);
				}
			}
			if (x == 122) {
				// Posts under the far end.
				for (int y = WATER - 2; y <= WATER; y++) {
					s.set(x, y, jz - 1, fence);
					s.set(x, y, jz + 3, fence);
				}
			}
		}
		reserve(102, jz - 3, 128, jz + 5);
		// Lanterns lighting the paths.
		s.set(143, CAMP_Y + 1, 106, fence);
		s.set(143, CAMP_Y + 2, 106, lantern);
		s.set(131, CAMP_Y + 1, 113, fence);
		s.set(131, CAMP_Y + 2, 113, lantern);
	}

	private void pathAt(int x, int z) {
		if (isGrass(s.get(x, CAMP_Y, z))) {
			s.set(x, CAMP_Y, z, path);
		}
	}

	/** A spruce cabin: log corners, plank walls, lit windows, a door facing the fire, a stepped roof and a chimney. */
	private void cabin(int x0, int z0) {
		int w = 8;
		int d = 7;
		int y0 = CAMP_Y + 1;
		int wallH = 4;
		for (int x = x0 - 1; x <= x0 + w + 1; x++) {
			for (int z = z0 - 1; z <= z0 + d + 1; z++) {
				s.set(x, CAMP_Y, z, x >= x0 && x <= x0 + w && z >= z0 && z <= z0 + d ? cobble : s.get(x, CAMP_Y, z));
			}
		}
		for (int y = y0; y < y0 + wallH; y++) {
			for (int x = x0; x <= x0 + w; x++) {
				for (int z = z0; z <= z0 + d; z++) {
					boolean edgeX = x == x0 || x == x0 + w;
					boolean edgeZ = z == z0 || z == z0 + d;
					if (!edgeX && !edgeZ) {
						continue;
					}
					LiveScene.Block b = edgeX && edgeZ ? spruceLog : planks;
					s.set(x, y, z, b);
				}
			}
		}
		// Windows: front (facing the camera, +z) two, and the west side two.
		for (int y = y0 + 1; y <= y0 + 2; y++) {
			s.set(x0 + 2, y, z0 + d, window);
			s.set(x0 + 6, y, z0 + d, window);
			s.set(x0, y, z0 + 2, window);
			s.set(x0, y, z0 + 5, window);
		}
		// The door, front, between the windows.
		s.set(x0 + 4, y0, z0 + d, doorLow);
		s.set(x0 + 4, y0 + 1, z0 + d, doorHigh);
		// A lantern each side of the door, hung from the eaves.
		s.set(x0 + 3, y0 + 3, z0 + d + 1, hangingLantern);
		s.set(x0 + 5, y0 + 3, z0 + d + 1, hangingLantern);
		// The room seen through the windows: bookshelves along the back and the far side, lanterns standing on them.
		for (int x = x0 + 1; x <= x0 + w - 1; x++) {
			s.set(x, y0, z0 + 1, bookshelf);
			s.set(x, y0 + 1, z0 + 1, bookshelf);
		}
		for (int z = z0 + 2; z <= z0 + d - 2; z++) {
			s.set(x0 + w - 1, y0, z, bookshelf);
			s.set(x0 + w - 1, y0 + 1, z, bookshelf);
		}
		s.set(x0 + 2, y0 + 2, z0 + 1, lantern);
		s.set(x0 + 6, y0 + 2, z0 + 1, lantern);
		s.set(x0 + w - 1, y0 + 2, z0 + 4, lantern);
		// Roof: dark oak stairs rising from the front and back eaves to a ridge along x, as a player builds one.
		int top = y0 + wallH;
		LiveScene.Block upNorth = stairs("dark_oak", "north", false, "straight");
		LiveScene.Block upSouth = stairs("dark_oak", "south", false, "straight");
		for (int step = 0; step <= (d + 2) / 2; step++) {
			int zf = z0 + d + 1 - step;
			int zb = z0 - 1 + step;
			if (zf < zb) {
				break;
			}
			for (int x = x0 - 1; x <= x0 + w + 1; x++) {
				if (zf == zb) {
					s.set(x, top + step, zf, darkSlab);
					continue;
				}
				s.set(x, top + step, zf, upNorth);
				s.set(x, top + step, zb, upSouth);
				// Under the stairs (inside the gables): planks, so no sky shows through the roof.
				if (step > 0 && x > x0 - 1 && x < x0 + w + 1) {
					s.set(x, top + step - 1, zf, darkPlanks);
					s.set(x, top + step - 1, zb, darkPlanks);
				}
			}
		}
		// Gable ends.
		for (int step = 1; step <= (d + 2) / 2; step++) {
			for (int z = z0 + step; z <= z0 + d - step; z++) {
				s.set(x0, top + step - 1, z, planks);
				s.set(x0 + w, top + step - 1, z, planks);
			}
		}
		// Chimney at the back right.
		for (int y = CAMP_Y; y <= top + 6; y++) {
			s.set(x0 + w - 1, y, z0 + 1, y > top + 3 ? stoneBricks : cobble);
		}
	}

	// ---------------------------------------------------------------------------------------------------------- far shore

	private void farShore() {
		// A wooden watchtower on the far-left point: four log legs, a railed platform, a pitched roof, lanterns under it.
		int tx = 85;
		int tz = 63;
		int gy = Math.max(ground(tx, tz), Math.max(ground(tx + 3, tz + 3), Math.max(ground(tx + 3, tz), ground(tx, tz + 3))));
		int deck = gy + 8;
		for (int dx = 0; dx <= 3; dx += 3) {
			for (int dz = 0; dz <= 3; dz += 3) {
				for (int y = ground(tx + dx, tz + dz) - 1; y < deck + 4; y++) {
					s.set(tx + dx, y, tz + dz, spruceLog);
				}
			}
		}
		for (int dx = -1; dx <= 4; dx++) {
			for (int dz = -1; dz <= 4; dz++) {
				boolean edge = dx == -1 || dx == 4 || dz == -1 || dz == 4;
				s.set(tx + dx, deck, tz + dz, edge ? darkSlab : planks);
				if (edge && s.empty(tx + dx, deck + 1, tz + dz)) {
					s.set(tx + dx, deck + 1, tz + dz, fence);
				}
			}
		}
		// The roof: a pyramid of spruce stairs, each ring a step in, the corners the game's outer stairs.
		int roof = deck + 4;
		for (int ring = 0; ring <= 3; ring++) {
			int lo = -2 + ring;
			int hi = 5 - ring;
			for (int dx = lo; dx <= hi; dx++) {
				for (int dz = lo; dz <= hi; dz++) {
					boolean w = dx == lo;
					boolean e = dx == hi;
					boolean n = dz == lo;
					boolean so = dz == hi;
					if (!(w || e || n || so)) {
						if (ring == 3) {
							continue;
						}
						s.set(tx + dx, roof + ring, tz + dz, ring == 0 ? null : planks);
						continue;
					}
					LiveScene.Block b;
					if (n && w) {
						b = stairs("spruce", "east", false, "outer_right");
					} else if (n && e) {
						b = stairs("spruce", "south", false, "outer_right");
					} else if (so && e) {
						b = stairs("spruce", "west", false, "outer_right");
					} else if (so && w) {
						b = stairs("spruce", "north", false, "outer_right");
					} else if (n) {
						b = stairs("spruce", "south", false, "straight");
					} else if (so) {
						b = stairs("spruce", "north", false, "straight");
					} else if (w) {
						b = stairs("spruce", "east", false, "straight");
					} else {
						b = stairs("spruce", "west", false, "straight");
					}
					s.set(tx + dx, roof + ring, tz + dz, b);
				}
			}
		}
		// Lanterns hung under the roof at the front corners, and one at the ladder's foot.
		s.set(tx, deck + 3, tz + 3, null);
		s.set(tx + 3, deck + 3, tz + 3, null);
		s.set(tx + 1, deck + 3, tz + 3, hangingLantern);
		s.set(tx + 2, deck + 3, tz, hangingLantern);
		// Flint's banner hung from the front eave, over the rail, in the lanterns' light.
		banner(tx + 1, deck + 1, tz + 5);
		// A ladder up the front right leg to the deck.
		for (int y = ground(tx + 3, tz + 4) + 1; y < deck; y++) {
			s.set(tx + 3, y, tz + 4, ladder);
		}
		s.set(tx + 4, gy + 1, tz + 5, fence);
		s.set(tx + 4, gy + 2, tz + 5, lantern);
		reserve(tx - 4, tz - 4, tx + 7, tz + 8);
		// Another camp's fire on the far shore, and a lantern by the water.
		int cx = 96;
		int cz = 72;
		int cy = ground(cx, cz);
		s.set(cx, cy + 1, cz, campfire);
		s.set(cx, cy + 2, cz, campfireFire);
		reserve(cx - 4, cz - 4, cx + 4, cz + 4);
		s.set(cx + 3, cy + 1, cz + 2, fence);
		s.set(cx + 3, cy + 2, cz + 2, lantern);
		// A little jetty on the left shore with its lantern.
		for (int z = 100; z <= 108; z++) {
			s.set(53 + (z > 104 ? 1 : 0), WATER + 1, z, slab);
		}
		s.set(55, WATER + 1, 108, fence);
		s.set(55, WATER + 2, 108, lantern);
	}

	/** Flint's colours on the banner: ink cloth, ember marks. */
	private static final int BANNER_INK = 0x1D1E23;
	private static final int BANNER_EMBER = 0xE8790F;

	/**
	 * Flint's own banner, the game's banner cloth (20 × 40 texels, hanging 2.5 blocks) in Flint's colours: ink, an ember
	 * diamond and an ember border, composed from the game's own banner masks. Its top-left cell is (x, yBottom + 2, z), facing
	 * south; it spans x and x + 1, and yBottom to yBottom + 2 (the lowest cell holds the cloth's last 8 texels, at its top).
	 */
	private void banner(int x, int yBottom, int z) {
		int base = t.id("entity/banner/base");
		int rhombus = t.id("entity/banner/rhombus");
		int border = t.id("entity/banner/border");
		if (t.width(base) < 22 || t.width(rhombus) != t.width(base) || t.width(border) != t.width(base)) {
			return;
		}
		int tw = t.width(base);
		int k = tw / 64;
		int[] b = t.levels.get(base)[0];
		int[] r = t.levels.get(rhombus)[0];
		int[] e = t.levels.get(border)[0];
		int cw = 20 * k;
		int ch = 40 * k;
		int[] cloth = new int[cw * ch];
		// Newer packs mask a pattern by its alpha; older ones are opaque, the pattern white on black (the grey is the mask).
		int[][] masks = {r, e};
		boolean[] opaque = {opaque(r, tw, k, cw, ch), opaque(e, tw, k, cw, ch)};
		for (int v = 0; v < ch; v++) {
			for (int u = 0; u < cw; u++) {
				int i = (v + k) * tw + u + k;
				float grey = (b[i] & 255) / 255.0F;
				int c = shade(BANNER_INK, grey);
				for (int m = 0; m < masks.length; m++) {
					int p = masks[m][i];
					float a = (opaque[m] ? p & 255 : p >>> 24) / 255.0F;
					if (a > 0) {
						c = mix(c, shade(BANNER_EMBER, opaque[m] ? grey : grey * (p & 255) / 255.0F), a);
					}
				}
				cloth[v * cw + u] = 0xFF000000 | c;
			}
		}
		// Six cells: two columns (10 texels each, the cloth centred on the line between them), rows of 16, 16 and 8 texels.
		int[] rowTop = {0, 16, 32};
		int[] rowH = {16, 16, 8};
		int edge = t.add(new int[] {0xFF000000 | BANNER_INK}, 1, 1);
		for (int col = 0; col < 2; col++) {
			for (int row = 0; row < 3; row++) {
				int sw = 10 * k;
				int sh = rowH[row] * k;
				int[] part = new int[sw * sh];
				for (int v = 0; v < sh; v++) {
					System.arraycopy(cloth, (rowTop[row] * k + v) * cw + col * sw, part, v * sw, sw);
				}
				int id = t.add(part, sw, sh);
				float x0 = col == 0 ? 6 : 0;
				float x1 = col == 0 ? 16 : 10;
				float y0 = row == 2 ? 8 : 0;
				LiveScene.Box cell = new LiveScene.Box(x0, y0, 0, x1, 16, 1).all(edge).face(LiveScene.SOUTH, id, 0, 0, 16, 16)
					.face(LiveScene.NORTH, id, 16, 0, 0, 16);
				s.set(x + col, yBottom + 2 - row, z, s.boxes("flint_banner_" + col + row, cell));
			}
		}
	}

	/** Whether every texel of the cloth (w × h at (k, k) in a texture tw wide) is fully opaque. */
	private static boolean opaque(int[] px, int tw, int k, int w, int h) {
		for (int v = 0; v < h; v++) {
			for (int u = 0; u < w; u++) {
				if (px[(v + k) * tw + u + k] >>> 24 != 255) {
					return false;
				}
			}
		}
		return true;
	}

	private static int shade(int rgb, float k) {
		int r = Math.min(255, Math.round((rgb >> 16 & 255) * k));
		int g = Math.min(255, Math.round((rgb >> 8 & 255) * k));
		int b = Math.min(255, Math.round((rgb & 255) * k));
		return r << 16 | g << 8 | b;
	}

	private static int mix(int a, int b, float t) {
		int r = Math.round((a >> 16 & 255) * (1 - t) + (b >> 16 & 255) * t);
		int g = Math.round((a >> 8 & 255) * (1 - t) + (b >> 8 & 255) * t);
		int bl = Math.round((a & 255) * (1 - t) + (b & 255) * t);
		return r << 16 | g << 8 | bl;
	}

	// -------------------------------------------------------------------------------------------------------------- trees

	private void trees() {
		// Keep the view across the lake clear in front of the title camera.
		for (int z = 0; z < SZ; z++) {
			for (int x = 0; x < SX; x++) {
				if (z > 130 && x > 86 && x < 126 || x >= 110 && x <= 142 && z >= 113) {
					reserved[z * SX + x] = true;
				}
			}
		}
		// Trees that frame the camp: birches and a dark oak beside the cabin, tall spruces behind it.
		birch(133, CAMP_Y + 1, 93, 6);
		// (A spruce stood at 122, 93: out of the Store's view now; its draws are kept so the forest grows the same.)
		rnd.nextInt(2);
		rnd.nextInt(2);
		rnd.nextInt(2);
		birch(150, CAMP_Y + 1, 108, 6);
		darkOak(155, ground(155, 99) + 1, 99);
		spruce(147, CAMP_Y + 1, 90, 15, spruceLeaves);
		spruce(141, CAMP_Y + 1, 89, 12, spruceLeavesDark);
		spruce(129, CAMP_Y + 1, 89, 12, spruceLeavesLight);
		for (int k = 0; k < 3400; k++) {
			int x = 2 + rnd.nextInt(SX - 4);
			int z = 2 + rnd.nextInt(OLD_SZ - 4);
			if (reserved[z * SX + x]) {
				continue;
			}
			// In the south the old ground decides (the draws stay as they were) and the tree is not grown (the south grows its own).
			int i = z * SX + x;
			ghost = south[i];
			int g = ghost ? oldHeight[i] : oldDraw[i] ? drawHeight[i] : ground(x, z);
			LiveScene.Block on = ghost ? oldTop[i] : oldDraw[i] ? drawTop[i] : s.get(x, g, z);
			if (g <= WATER + 1 || g > 44 || on == null || !(isGrass(on) || on == podzol)) {
				continue;
			}
			// Three depth layers: the far slopes thin toward the tree line, the far shore dense with clearings, the near side
			// sparse.
			double density;
			if (z < 52) {
				density = 0.22 * (g < 36 ? 1 : 0.45);
			} else if (z < 94) {
				density = fbm(x * 0.05, z * 0.05, 71, 2) > 0.6 ? 0.03 : 0.32;
			} else if (z > 128) {
				density = 0.10;
			} else {
				density = 0.17;
			}
			density *= 0.6 + fbm(x * 0.08, z * 0.08, 21, 2) * 0.9;
			if (rnd.nextDouble() > density || !roomFor(x, z, z < 52 ? 2 : 3)) {
				continue;
			}
			LiveScene.Block leaves = shade(x, z);
			double r = rnd.nextDouble();
			// Where the ground moved since look 10 the tree grows on the ground as it is now, if that still takes a tree (its draws
			// are made either way).
			if (oldDraw[i]) {
				int now = ground(x, z);
				LiveScene.Block top = s.get(x, now, z);
				if (now > WATER + 1 && now <= 44 && top != null && (isGrass(top) || top == podzol) && s.empty(x, now + 1, z)) {
					g = now;
				} else {
					ghost = true;
				}
			}
			boolean nearCamp = x > 112 && z > 84 && z < 138;
			if (nearCamp && r < 0.35) {
				birch(x, g + 1, z, 5 + rnd.nextInt(3));
			} else if (nearCamp && r < 0.5) {
				darkOak(x, g + 1, z);
			} else if (z < 88 && z > 52 && r < 0.06) {
				megaSpruce(x, g + 1, z);
			} else if (r < 0.26) {
				pine(x, g + 1, z, 7 + rnd.nextInt(5), leaves);
			} else if (r < 0.46) {
				youngSpruce(x, g + 1, z, leaves);
			} else {
				spruce(x, g + 1, z, 5 + rnd.nextInt(z < 52 ? 4 : 6), leaves);
			}
			ghost = false;
		}
		ghost = false;
		// (A tall spruce and a young one stood on the bank west of the title camera, at 85, 136 and 81, 131: out of every
		// still's view, but the turning view met the tall one up close, standing in the water on a dirt pillar. Gone; they
		// were the forest's last draws, so nothing else grows differently.)
	}

	/** One of the three needle shades, by place (a tree keeps one). */
	private LiveScene.Block shade(int x, int z) {
		double h = hash(x, z, 73);
		return h < 0.34 ? spruceLeavesDark : h < 0.72 ? spruceLeaves : spruceLeavesLight;
	}

	private boolean roomFor(int x, int z, int r) {
		for (int dz = -r; dz <= r; dz++) {
			for (int dx = -r; dx <= r; dx++) {
				int xx = x + dx;
				int zz = z + dz;
				if (xx < 0 || zz < 0 || xx >= SX || zz >= SZ) {
					continue;
				}
				if (south[zz * SX + xx] || zz < OLD_SZ && oldDraw[zz * SX + xx] ? ghostTrunk[zz * SX + xx] : isLog(s.get(xx, ground(xx, zz) + 1, zz))) {
					return false;
				}
			}
		}
		return true;
	}

	private boolean isLog(LiveScene.Block b) {
		return b == spruceLog || b == darkLog || b == birchLog;
	}

	/** A tree's block; for a tree the south no longer has, only its trunk noted (so the old forest keeps its spacing). */
	private void put(int x, int y, int z, LiveScene.Block b) {
		if (!ghost) {
			s.set(x, y, z, b);
		}
		// A trunk the old forest's spacing reads from its note: every ghost's, and every tree's where the ground moved.
		if (isLog(b) && x >= 0 && z >= 0 && x < SX && z < SZ && (ghost || z < OLD_SZ && oldDraw[z * SX + x])) {
			ghostTrunk[z * SX + x] = true;
		}
	}

	/**
	 * The south's own forest (its own draws, after every old one): a few birches and young spruces on the meadow behind the
	 * bay, a spruce forest from the meadow's far edge up the ridge's lower slopes, thinning toward the tops, and the east
	 * hills and the west ridge wooded the same way. Nothing tall close to the title camera.
	 */
	private void southTrees() {
		rnd = new Random(0x50_71L);
		for (int k = 0; k < 5200; k++) {
			int x = 3 + rnd.nextInt(SX - 7);
			int z = 125 + rnd.nextInt(SZ - 4 - 125);
			int i = z * SX + x;
			double pick = rnd.nextDouble();
			double r = rnd.nextDouble();
			if (!south[i] || reserved[i]) {
				continue;
			}
			int g = ground(x, z);
			LiveScene.Block on = s.get(x, g, z);
			if (g <= WATER + 1 || g > 42 || on == null || !(isGrass(on) || on == podzol)) {
				continue;
			}
			double dc = Math.hypot(x + 0.5 - CAM_X, z + 0.5 - CAM_Z);
			if (dc < 17) {
				continue;
			}
			boolean east = x >= 150;
			boolean west = x <= 28;
			// A tree here and there round the camera; beyond, the forest down to the far shore, dense on the low ground; up the
			// ridge thinner and lower, so the ridge and its snowy tops show over it as the far range shows over the far shore's
			// forest; bare toward the tops.
			boolean side = east || west;
			boolean high = !side && g > 27;
			boolean meadowTree = dc < 34 && !side;
			// Up the ridge the trees thin toward the rock (none past about 42).
			double density = meadowTree ? 0.02 : high ? 0.12 * (1 - smooth(34, 43, g)) : 0.17;
			if (side) {
				density = Math.max(density, 0.14 * smooth(east ? 147 : 31, east ? 156 : 22, x));
			}
			density *= 0.6 + fbm(x * 0.08, z * 0.08, 241, 2) * 0.9;
			if (pick > density || !roomFor(x, z, high ? 2 : 3)) {
				continue;
			}
			LiveScene.Block leaves = shade(x, z);
			if (meadowTree) {
				if (r < 0.5) {
					birch(x, g + 1, z, 5 + rnd.nextInt(3));
				} else {
					youngSpruce(x, g + 1, z, leaves);
				}
			} else if (high) {
				// Mixed heights up the slopes, so the tree line is ragged, never one level.
				if (r < 0.4) {
					youngSpruce(x, g + 1, z, leaves);
				} else if (r < 0.8) {
					spruce(x, g + 1, z, 5 + rnd.nextInt(3), leaves);
				} else {
					spruce(x, g + 1, z, 8 + rnd.nextInt(3), leaves);
				}
			} else if (!side) {
				// The low forest along the far shore: under the ridge's line.
				if (r < 0.15) {
					pine(x, g + 1, z, 6 + rnd.nextInt(3), leaves);
				} else if (r < 0.55) {
					youngSpruce(x, g + 1, z, leaves);
				} else {
					spruce(x, g + 1, z, 5 + rnd.nextInt(4), leaves);
				}
			} else if (east && r < 0.22) {
				birch(x, g + 1, z, 5 + rnd.nextInt(3));
			} else if (r < 0.26) {
				pine(x, g + 1, z, 7 + rnd.nextInt(5), leaves);
			} else if (r < 0.42) {
				youngSpruce(x, g + 1, z, leaves);
			} else {
				spruce(x, g + 1, z, 5 + rnd.nextInt(6), leaves);
			}
		}
	}

	/**
	 * The forest along the world's east edge beyond the camp (x 160 on, z 78-156): spruces and dark oaks 6 to 10 blocks tall
	 * rooted on its grass, close enough that their crowns make the horizon there (the edge's ground stays under the eye, so no
	 * bare face of it shows). Its own draws after everything else, so nothing else grows differently.
	 */
	private void edgeForest() {
		// Its ground is grass and podzol all over (a step's top read as bare rock or dirt, a wall's top).
		for (int z = 74; z < 128; z++) {
			for (int x = 157; x < SX; x++) {
				int g = ground(x, z);
				LiveScene.Block b = s.get(x, g, z);
				if (g > WATER + 1 && b != null && b.shape == LiveScene.CUBE && !isGrass(b) && b != podzol && !reserved[z * SX + x]) {
					s.set(x, g, z, hash(x, z, 295) < 0.3 ? podzol : grassDeep);
				}
			}
		}
		Random kept = rnd;
		rnd = new Random(0xED_6EL);
		for (int z = 78; z <= 156; z += 2) {
			for (int x = 160; x <= 173; x += 2) {
				int tx = x + rnd.nextInt(2);
				int tz = z + rnd.nextInt(2);
				double pick = rnd.nextDouble();
				double r = rnd.nextDouble();
				// Thinner where it starts beside the camp, dense toward the edge; never two trunks side by side.
				double density = 0.18 + 0.5 * smooth(160, 168, tx);
				if (pick > density || reserved[tz * SX + tx] || !roomFor(tx, tz, 2) || logNear(tx, tz)) {
					continue;
				}
				int g = ground(tx, tz);
				LiveScene.Block on = s.get(tx, g, tz);
				if (g <= WATER + 1 || g > 30 || on == null || !(isGrass(on) || on == podzol)) {
					continue;
				}
				if (!s.empty(tx, g + 1, tz) && s.get(tx, g + 1, tz).shape != LiveScene.CROSS) {
					continue;
				}
				LiveScene.Block leaves = shade(tx, tz);
				if (r < 0.24) {
					darkOak(tx, g + 1, tz);
				} else if (r < 0.32) {
					birch(tx, g + 1, tz, 6 + rnd.nextInt(2));
				} else if (r < 0.5) {
					pine(tx, g + 1, tz, 7 + rnd.nextInt(4), leaves);
				} else {
					spruce(tx, g + 1, tz, 6 + rnd.nextInt(5), leaves);
				}
			}
		}
		rnd = kept;
		// Undergrowth along the very edge, two to four blocks of needles over the ground: between the trunks the eye meets the
		// forest's dark, never the sky past the world's end (its ember band showed through the gaps as lit windows).
		for (int z = 78; z <= 156; z++) {
			for (int x = 170; x < SX; x++) {
				if (hash(x, z, 293) > 0.25 + 0.75 * smooth(170, 173, x)) {
					continue;
				}
				int g = ground(x, z);
				int tall = 2 + (int) Math.floor(hash(x / 2, z / 2, 294) * 3);
				for (int y = g + 1; y <= g + tall; y++) {
					if (s.empty(x, y, z)) {
						s.set(x, y, z, shade(x, z));
					}
				}
			}
		}
	}

	/** A trunk standing within a column of (x, z), whatever grew it (the south's own forest included). */
	private boolean logNear(int x, int z) {
		for (int dz = -1; dz <= 1; dz++) {
			for (int dx = -1; dx <= 1; dx++) {
				int xx = x + dx;
				int zz = z + dz;
				if (xx >= 0 && zz >= 0 && xx < SX && zz < SZ && isLog(s.get(xx, ground(xx, zz) + 1, zz))) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Opens the south for its own growth: it was kept clear for the old view's lane, now its trees, reeds and plants may grow
	 * (never right round the title camera).
	 */
	private void openSouth() {
		for (int z = 0; z < SZ; z++) {
			for (int x = 0; x < SX; x++) {
				int i = z * SX + x;
				if (south[i]) {
					reserved[i] = Math.hypot(x + 0.5 - CAM_X, z + 0.5 - CAM_Z) < 18;
				}
			}
		}
	}

	/**
	 * A spruce as the game grows one: a trunk of {@code h}, its needles in rows from just over the top downward, each row a
	 * square without its corners, the rows widening one step at a time and falling back (0, 1, 0, 1, 2, 1, 2, 3...).
	 */
	private void spruce(int x, int y, int z, int h, LiveScene.Block leaves) {
		for (int k = 0; k < h; k++) {
			put(x, y + k, z, spruceLog);
		}
		int attach = y + h;
		int radius = h >= 8 ? 3 : 2;
		int offset = h >= 7 ? 1 + rnd.nextInt(2) : rnd.nextInt(2);
		int rows = h - 1 - rnd.nextInt(2);
		int r = rnd.nextInt(2);
		int maxR = 1;
		int start = 0;
		for (int l = offset; l >= -rows; l--) {
			layer(x, attach + l, z, r, leaves);
			if (r >= maxR) {
				r = start;
				start = 1;
				maxR = Math.min(maxR + 1, radius);
			} else {
				r++;
			}
		}
	}

	/** A pine as the game grows one: a tall bare trunk, a small crown of needle rows at the top. */
	private void pine(int x, int y, int z, int h, LiveScene.Block leaves) {
		// Grown as the game grows a spruce (rows tapering from a wide skirt to the tip, never a bare pole with a tuft), its
		// choices taken from the place; the one draw is kept so the rest of the forest grows the same.
		rnd.nextInt(2);
		for (int k = 0; k < h; k++) {
			put(x, y + k, z, spruceLog);
		}
		int attach = y + h;
		int radius = h >= 8 ? 3 : 2;
		int pick = hash(x, z, 61) < 0.5 ? 0 : 1;
		int offset = h >= 7 ? 1 + pick : pick;
		int rows = h - 1 - (hash(x, z, 62) < 0.5 ? 0 : 1);
		int r = hash(x, z, 63) < 0.5 ? 0 : 1;
		int maxR = 1;
		int start = 0;
		for (int l = offset; l >= -rows; l--) {
			layer(x, attach + l, z, r, leaves);
			if (r >= maxR) {
				r = start;
				start = 1;
				maxR = Math.min(maxR + 1, radius);
			} else {
				r++;
			}
		}
	}

	/** One row of needles: a square of radius {@code r} without its corners (one block when 0), into the air only. */
	private void layer(int x, int y, int z, int r, LiveScene.Block b) {
		for (int dz = -r; dz <= r; dz++) {
			for (int dx = -r; dx <= r; dx++) {
				if (r > 0 && Math.abs(dx) == r && Math.abs(dz) == r) {
					continue;
				}
				if (s.empty(x + dx, y, z + dz)) {
					put(x + dx, y, z + dz, b);
				}
			}
		}
	}

	/** A young spruce, as the game grows its smallest. */
	private void youngSpruce(int x, int y, int z, LiveScene.Block leaves) {
		spruce(x, y, z, 4 + rnd.nextInt(2), leaves);
	}

	/** A birch: a white trunk and a round crown. */
	private void birch(int x, int y, int z, int h) {
		for (int k = 0; k < h; k++) {
			put(x, y + k, z, birchLog);
		}
		int top = y + h;
		for (int dy = -3; dy <= 0; dy++) {
			int r = dy >= -1 ? 1 : 2;
			for (int dz = -r; dz <= r; dz++) {
				for (int dx = -r; dx <= r; dx++) {
					boolean corner = Math.abs(dx) == r && Math.abs(dz) == r;
					if (corner && (dy == 0 || dy == -3 || hash(x + dx, z + dz, dy + 80) < 0.5)) {
						continue;
					}
					// The lowest ring ragged too, so the crown never reads as one flat slab from below.
					boolean rim = Math.abs(dx) == r || Math.abs(dz) == r;
					if (rim && dy == -3 && hash(x + dx, z + dz, 84) < 0.4) {
						continue;
					}
					if (s.empty(x + dx, top + dy, z + dz)) {
						put(x + dx, top + dy, z + dz, birchLeaves);
					}
				}
			}
		}
	}

	private void megaSpruce(int x, int y, int z) {
		int h = 18 + rnd.nextInt(8);
		for (int k = 0; k < h; k++) {
			for (int dx = 0; dx <= 1; dx++) {
				for (int dz = 0; dz <= 1; dz++) {
					put(x + dx, y + k, z + dz, spruceLog);
				}
			}
		}
		int top = y + h;
		for (int k = 0; k < 2; k++) {
			for (int dx = 0; dx <= 1; dx++) {
				for (int dz = 0; dz <= 1; dz++) {
					put(x + dx, top + k, z + dz, spruceLeavesDark);
				}
			}
		}
		for (int k = 0; k < h - 6; k++) {
			int yy = top - 1 - k;
			int r = Math.min(1 + k / 3, 5);
			if (k % 3 == 2) {
				r = Math.max(1, r - 1);
			}
			for (int dz = -r; dz <= r + 1; dz++) {
				for (int dx = -r; dx <= r + 1; dx++) {
					double cx = dx - 0.5;
					double cz = dz - 0.5;
					if (cx * cx + cz * cz <= (r + 0.6) * (r + 0.6) && s.empty(x + dx, yy, z + dz)) {
						put(x + dx, yy, z + dz, spruceLeavesDark);
					}
				}
			}
		}
	}

	private void darkOak(int x, int y, int z) {
		int h = 5 + rnd.nextInt(3);
		for (int k = 0; k < h; k++) {
			put(x, y + k, z, darkLog);
		}
		int top = y + h;
		for (int dy = -2; dy <= 1; dy++) {
			int r = dy == 1 ? 2 : dy == -2 ? 3 : 4;
			for (int dz = -r; dz <= r; dz++) {
				for (int dx = -r; dx <= r; dx++) {
					int d2 = dx * dx + dz * dz;
					if (d2 > r * r + 1 || rnd.nextDouble() < 0.08) {
						continue;
					}
					// A ragged crown, as the game grows one: the rim of each layer bitten into, the top in lumps.
					if (d2 > (r - 1) * (r - 1) && hash(x + dx, z + dz, 90 + dy) < (dy == -2 ? 0.55 : 0.4)) {
						continue;
					}
					if (s.empty(x + dx, top + dy, z + dz)) {
						put(x + dx, top + dy, z + dz, darkLeaves);
					}
					if (dy == 1 && hash(x + dx, z + dz, 95) < 0.3 && s.empty(x + dx, top + 2, z + dz)) {
						put(x + dx, top + 2, z + dz, darkLeaves);
					}
				}
			}
		}
	}

	private void ring(int x, int y, int z, int r, LiveScene.Block b) {
		for (int dz = -r; dz <= r; dz++) {
			for (int dx = -r; dx <= r; dx++) {
				if (Math.abs(dx) + Math.abs(dz) > r + (r > 1 ? 1 : 0)) {
					continue;
				}
				if (s.empty(x + dx, y, z + dz)) {
					s.set(x + dx, y, z + dz, b);
				}
			}
		}
	}

	// --------------------------------------------------------------------------------------------------------- foreground

	/**
	 * The title view's near shore: a path winding to the camp, boulders, a fallen log, reeds and lily pads at the water's
	 * edge. Before the plants, which grow round them.
	 */
	private void foreground() {
		// (No path across the near bank: the title's lower right stays plain grass.)
		// (A boulder stood by the old shore at 89, 133: the bay behind the camera sank that ground under the water, leaving one
		// stone afloat at the surface. Gone.)
		// A lantern on a post on the near bank, by the cabin's corner.
		int py = ground(126, 121) + 1;
		s.set(126, py, 121, fence);
		s.set(126, py + 1, 121, lantern);
		reserve(122, 120, 127, 125);
		// Reeds and lily pads in clumps all round the shore, so the waterline never runs as one straight edge.
		for (int z = 40; z < SZ - 1; z++) {
			for (int x = 1; x < SX - 1; x++) {
				if (reserved[z * SX + x]) {
					continue;
				}
				int g = ground(x, z);
				double clump = fbm(x * 0.16, z * 0.16, 94, 2);
				// Cane in loose stands, half as many as there are good spots, unevenly spaced and of uneven height (mostly one or
				// two blocks, now and then three), so the shore never shows a row of the same stalks.
				if (g == WATER + 1 && s.get(x, WATER + 1, z) != null && waterBeside(x, z) && hash(x, z, 95) < (clump > 0.48 ? 0.3 : 0.04)
					&& hash(x / 3, z / 3, 93) > 0.3) {
					double th = hash(x, z, 96);
					int tall = th < 0.45 ? 1 : th < 0.82 ? 2 : 3;
					for (int k = 1; k <= tall; k++) {
						if (s.empty(x, g + k, z)) {
							s.set(x, g + k, z, reeds);
						}
					}
				} else if (g < WATER && s.get(x, WATER, z) == water && s.empty(x, WATER + 1, z) && nearShore(x, z, 3)
					&& hash(x, z, 97) < (clump > 0.45 ? 0.32 : 0.05)) {
					s.set(x, WATER + 1, z, lily);
				}
			}
		}
	}

	/** Takes the grass and flowers off a patch (round the fire: nothing between its light and the benches). */
	private void clearPlants(int x0, int z0, int x1, int z1) {
		for (int z = z0; z <= z1; z++) {
			for (int x = x0; x <= x1; x++) {
				for (int y = CAMP_Y + 1; y <= CAMP_Y + 2; y++) {
					LiveScene.Block b = s.get(x, y, z);
					if (b != null && b != campfireFire && b.shape == LiveScene.CROSS) {
						s.set(x, y, z, null);
					}
				}
			}
		}
	}

	private boolean waterBeside(int x, int z) {
		return s.get(x + 1, WATER, z) == water || s.get(x - 1, WATER, z) == water || s.get(x, WATER, z + 1) == water
			|| s.get(x, WATER, z - 1) == water;
	}

	private boolean nearShore(int x, int z, int r) {
		for (int dz = -r; dz <= r; dz++) {
			for (int dx = -r; dx <= r; dx++) {
				if (ground(x + dx, z + dz) > WATER) {
					return true;
				}
			}
		}
		return false;
	}

	// ------------------------------------------------------------------------------------------------------------- plants

	/** How far (x, z) is from the nearest camera place, across the ground. */
	private static double nearestCamera(int x, int z) {
		double best = Double.MAX_VALUE;
		for (LiveShots.Spot spot : LiveShots.Spot.values()) {
			LiveRenderer.Camera c = LiveShots.of(spot);
			best = Math.min(best, Math.hypot(x + 0.5 - c.x, z + 0.5 - c.z));
		}
		return best;
	}

	private void plants() {
		for (int z = 1; z < SZ - 1; z++) {
			for (int x = 1; x < SX - 1; x++) {
				int g = ground(x, z);
				if (g <= WATER || g > 44) {
					continue;
				}
				LiveScene.Block on = s.get(x, g, z);
				if (!isGrass(on) && on != podzol) {
					continue;
				}
				// The south's far ground is seen small and through the haze: plants only on its nearer part.
				if (south[z * SX + x] && Math.hypot(x + 0.5 - CAM_X, z + 0.5 - CAM_Z) > SOUTH_PLANTS) {
					continue;
				}
				if (!s.empty(x, g + 1, z) || (x >= 145 && x <= 151 && z >= 95 && z <= 105)) {
					continue;
				}
				// The near-right bank: only a little short grass and a flower or two (a tall stalk there is a black blot over the cabin).
				if (x >= 118 && x <= 137 && z >= 114 && z <= 141) {
					double k = hash(x, z, 46);
					// Low grass in clumps (denser where the patch noise is high), so the bank reads as a lawn, not a sheet.
					double clump = fbm(x * 0.18, z * 0.18, 47, 2);
					double near = nearestCamera(x, z);
					if (near > 10 && k < 0.12 + clump * 0.3 || near > 4.5 && k < 0.04 + clump * 0.08) {
						s.set(x, g + 1, z, near <= 10 ? shortGrass : k < 0.018 ? dandelion : k < 0.03 ? cornflower : k < 0.04 ? poppy : k < 0.06 ? fern : shortGrass);
					}
					continue;
				}
				double r = hash(x, z, 41);
				double patch = fbm(x * 0.12, z * 0.12, 43, 2);
				boolean nearCamp = x > 122 && x < 154 && z > 90 && z < 130;
				// Round every camera's place nothing grows (a stalk at the lens fills the frame), and nothing tall or bright close
				// to it (a flower a few blocks away is a blot of colour).
				double near = nearestCamera(x, z);
				if (near < 4.5) {
					continue;
				}
				boolean closeUp = near < 10;
				double grassChance = nearCamp ? 0.10 : 0.12 + patch * 0.32;
				// Flowers in small drifts on the meadows.
				double drift = fbm(x * 0.2, z * 0.2, 45, 2);
				if (!nearCamp && near > 16 && drift > 0.62 && r < 0.22) {
					double f = hash(x, z, 44);
					s.set(x, g + 1, z, f < 0.3 ? poppy : f < 0.55 ? dandelion : f < 0.75 ? cornflower : f < 0.9 ? daisy : allium);
				} else if (r < grassChance) {
					double k = hash(x, z, 42);
					if (closeUp) {
						s.set(x, g + 1, z, k < 0.85 ? shortGrass : fern);
					} else if (k < 0.16 && s.empty(x, g + 2, z)) {
						s.set(x, g + 1, z, tallGrassLow);
						s.set(x, g + 2, z, tallGrassHigh);
					} else if (k < 0.24 && s.empty(x, g + 2, z)) {
						s.set(x, g + 1, z, bigFernLow);
						s.set(x, g + 2, z, bigFernHigh);
					} else {
						s.set(x, g + 1, z, k < 0.8 ? shortGrass : fern);
					}
				}
			}
		}
	}
}
