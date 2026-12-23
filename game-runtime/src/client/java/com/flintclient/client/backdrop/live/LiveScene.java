package com.flintclient.client.backdrop.live;

import java.util.ArrayList;
import java.util.List;

/**
 * The live background's world: a grid of blocks (ids into its palette), each block a full cube, a leaf cube, a crossed plant,
 * a set of boxes (a lantern, a fence post, a campfire's logs) or still water. Faces are DOWN, UP, NORTH (-z), SOUTH (+z),
 * WEST (-x), EAST (+x). Platform-free and pure.
 */
public final class LiveScene {
	public static final int DOWN = 0;
	public static final int UP = 1;
	public static final int NORTH = 2;
	public static final int SOUTH = 3;
	public static final int WEST = 4;
	public static final int EAST = 5;

	public static final int CUBE = 0;
	public static final int LEAVES = 1;
	public static final int CROSS = 2;
	public static final int BOXES = 3;
	public static final int WATER = 4;
	/** The game's own model (a lantern, the campfire, stairs): its quads, baked from the jar. */
	public static final int MODEL = 5;

	/** A box of a {@link #BOXES} block, in sixteenths; a face with texture -1 isn't drawn. UVs (u0, v0, u1, v1) in sixteenths. */
	public static final class Box {
		final float x0;
		final float y0;
		final float z0;
		final float x1;
		final float y1;
		final float z1;
		final int[] tex = {-1, -1, -1, -1, -1, -1};
		final float[][] uv = new float[6][];
		boolean emissive;
		/** Rotation about the block's vertical centre line, in degrees (a campfire's crossed logs keep 0 and 90). */
		float yaw;

		public Box(float x0, float y0, float z0, float x1, float y1, float z1) {
			this.x0 = x0;
			this.y0 = y0;
			this.z0 = z0;
			this.x1 = x1;
			this.y1 = y1;
			this.z1 = z1;
		}

		/** Every face with {@code texture}, its UVs following the box's position (as a block model's default UVs). */
		public Box all(int texture) {
			for (int f = 0; f < 6; f++) {
				tex[f] = texture;
			}
			return this;
		}

		public Box face(int f, int texture, float u0, float v0, float u1, float v1) {
			tex[f] = texture;
			uv[f] = new float[] {u0, v0, u1, v1};
			return this;
		}

		public Box sides(int texture, float u0, float v0, float u1, float v1) {
			for (int f = NORTH; f <= EAST; f++) {
				face(f, texture, u0, v0, u1, v1);
			}
			return this;
		}

		public Box ends(int texture, float u0, float v0, float u1, float v1) {
			face(UP, texture, u0, v0, u1, v1);
			face(DOWN, texture, u0, v0, u1, v1);
			return this;
		}

		public Box glow() {
			emissive = true;
			return this;
		}
	}

	/** A kind of block. */
	public static final class Block {
		final String name;
		final int shape;
		int id;
		final int[] tex = new int[6];
		final int[] tint = {0xFFFFFF, 0xFFFFFF, 0xFFFFFF, 0xFFFFFF, 0xFFFFFF, 0xFFFFFF};
		final List<Box> boxes = new ArrayList<>();
		/** A {@link #MODEL} block's quads. */
		final List<LiveModels.Quad> quads = new ArrayList<>();
		/** How much light it stops (1 a full cube, about 0.6 leaves, 0 nothing). */
		float shade;
		/** Light it gives: linear RGB times strength, from its centre lifted by {@link #lightY} (null: none). */
		float[] light;
		float lightY = 0.5F;
		/** Its own faces glow by this much (linear RGB; null: they don't). */
		float[] emit;
		/** Cross plants: how far from the block's centre each plane's ends are (0.45 a flower, 0.5 tall grass). */
		float crossHalf = 0.45F;
		/** How far below its cell a cross stands (a campfire's flames stand in the logs' cell, from its floor). */
		public float crossDrop;

		Block(String name, int shape) {
			this.name = name;
			this.shape = shape;
			this.shade = shape == CUBE ? 1.0F : shape == LEAVES ? 0.62F : 0.0F;
		}

		public boolean opaqueCube() {
			return shape == CUBE;
		}
	}

	public final int sx;
	public final int sy;
	public final int sz;
	final short[] grid;
	final List<Block> palette = new ArrayList<>();
	/** The water's surface height (world y), for the reflection. */
	public float waterY = Float.NaN;
	/**
	 * Every place a camera stands (x, y, z triples), or null: anywhere. A full block's face that turns its back on all of them
	 * (and on their reflections in the water) by more than {@link LiveMesh#VIEW_MARGIN} is never seen, so never made.
	 */
	public float[] viewpoints;
	/**
	 * Columns (x + z * sx) whose faces are seen only far off and small (no menu's still shows them): their light is baked at
	 * half the texels a block. Null: all full.
	 */
	public boolean[] coarseLight;

	public LiveScene(int sx, int sy, int sz) {
		this.sx = sx;
		this.sy = sy;
		this.sz = sz;
		this.grid = new short[sx * sy * sz];
		palette.add(new Block("air", -1));
	}

	public Block cube(String name, int all) {
		return cube(name, all, all, all);
	}

	public Block cube(String name, int top, int side, int bottom) {
		Block b = new Block(name, CUBE);
		b.tex[UP] = top;
		b.tex[DOWN] = bottom;
		for (int f = NORTH; f <= EAST; f++) {
			b.tex[f] = side;
		}
		return add(b);
	}

	public Block leaves(String name, int texture, int tint) {
		Block b = new Block(name, LEAVES);
		for (int f = 0; f < 6; f++) {
			b.tex[f] = texture;
			b.tint[f] = tint;
		}
		return add(b);
	}

	public Block cross(String name, int texture, int tint, float half) {
		Block b = new Block(name, CROSS);
		for (int f = 0; f < 6; f++) {
			b.tex[f] = texture;
			b.tint[f] = tint;
		}
		b.crossHalf = half;
		return add(b);
	}

	public Block boxes(String name, Box... boxes) {
		Block b = new Block(name, BOXES);
		for (Box box : boxes) {
			b.boxes.add(box);
		}
		return add(b);
	}

	/** The game's model of a block state (from {@link LiveModels}); {@code shade}: how much light it stops (a slab 0.5, stairs 0.75). */
	public Block model(String name, List<LiveModels.Quad> quads, int tint, float shade) {
		Block b = new Block(name, MODEL);
		b.quads.addAll(quads);
		for (int f = 0; f < 6; f++) {
			b.tint[f] = tint;
			b.tex[f] = quads.isEmpty() ? 0 : quads.get(0).tex;
		}
		b.shade = shade;
		return add(b);
	}

	public Block water(String name, int texture, int tint) {
		Block b = new Block(name, WATER);
		for (int f = 0; f < 6; f++) {
			b.tex[f] = texture;
			b.tint[f] = tint;
		}
		return add(b);
	}

	private Block add(Block b) {
		b.id = palette.size();
		palette.add(b);
		return b;
	}

	int idOf(Block b) {
		return b.id;
	}

	public boolean inside(int x, int y, int z) {
		return x >= 0 && y >= 0 && z >= 0 && x < sx && y < sy && z < sz;
	}

	public void set(int x, int y, int z, Block b) {
		if (inside(x, y, z)) {
			grid[(y * sz + z) * sx + x] = (short) (b == null ? 0 : idOf(b));
		}
	}

	public Block get(int x, int y, int z) {
		if (!inside(x, y, z)) {
			return null;
		}
		int id = grid[(y * sz + z) * sx + x];
		return id == 0 ? null : palette.get(id);
	}

	int raw(int x, int y, int z) {
		return grid[(y * sz + z) * sx + x];
	}

	public boolean empty(int x, int y, int z) {
		return get(x, y, z) == null;
	}

	/** The top non-air block's y in a column (or -1). */
	public int top(int x, int z) {
		for (int y = sy - 1; y >= 0; y--) {
			Block b = get(x, y, z);
			if (b != null && b.shape != CROSS) {
				return y;
			}
		}
		return -1;
	}
}
