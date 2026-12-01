package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.SkinVoxels;
import com.flintclient.client.control.feature.SkinVoxels.Layer;
import com.flintclient.client.control.feature.SkinVoxels.Mesh;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.legacy.Flint;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.entity.PlayerModel;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.platform.MemoryTracker;
import net.minecraft.client.render.texture.HttpTexture;
import net.minecraft.client.render.texture.Texture;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.ItemStack;
import net.minecraft.resource.Identifier;
import org.jspecify.annotations.Nullable;
import org.lwjgl.opengl.GL11;

/**
 * Minecraft 1.8.9's side of 3D Skins ({@link Skins3d}). Right before the player renderer draws a player
 * ({@code mixin/Skins3dPlayerRenderer189Mixin}), each outer-layer part of its model (hat, jacket, sleeves, trousers) is given the
 * display list of that skin's voxel mesh, or none to keep Minecraft's flat box; the part then calls that list where it would call
 * its own ({@code mixin/Skins3dModelPart189Mixin}), with its own pose, so the layers move, hide and light exactly as Minecraft's.
 * After the player, every part is put back. Your first-person arm gets its sleeve at the first-person voxel size the same way.
 *
 * <p>Built once per skin, arm width and settings: the skin's alpha (a downloaded skin's pixels are kept by its texture; a built-in
 * or wardrobe one is read back once from its texture), its eight meshes ({@link SkinVoxels}), each compiled into a display list.
 * At most two skins are built in any 8 ms (joining a crowded lobby costs a couple of builds a frame, flat layers meanwhile);
 * 48 skins of each arm width are kept, least recently drawn dropped first; all are released when the mod is switched off, the
 * settings change or the world changes. Nothing is allocated per frame. Render thread; a failure switches the mod off for the
 * session (Flint.fault), leaving every skin flat.
 */
public final class Skins3dRender {
	/** A model part that can draw a display list of Flint's in place of its own (0: its own). */
	public interface Part {
		int flint$voxels();

		void flint$voxels(int list);
	}

	private static final int MAX_SKINS = 48;
	/** Limbs and body are scaled a little in height too, so their ends don't sit flush with the body's (as on 26.3). */
	private static final float HEIGHT_SCALE = 1.035F;
	private static final int BUILDS_PER_WINDOW = 2;
	private static final long BUILD_WINDOW_NANOS = 8_000_000L;
	/** A skin whose pixels couldn't be read yet (still downloading) is tried again after this long. */
	private static final long RETRY_NANOS = 1_000_000_000L;

	static final int HAT = 0;
	static final int JACKET = 1;
	static final int LEFT_SLEEVE = 2;
	static final int RIGHT_SLEEVE = 3;
	static final int LEFT_PANTS = 4;
	static final int RIGHT_PANTS = 5;
	static final int LEFT_HAND = 6;
	static final int RIGHT_HAND = 7;
	static final int SKULL_HAT = 8;
	private static final int LISTS = 9;

	/** One skin's display lists, {@link #LISTS} in a row from {@code base}; which texture they were read from. */
	private static final class Meshes {
		final int base;
		final int glId;
		final int quads;

		Meshes(int base, int glId, int quads) {
			this.base = base;
			this.glId = glId;
			this.quads = quads;
		}

		int list(int layer) {
			return base + layer;
		}

		void release() {
			MemoryTracker.releaseLists(base, LISTS);
		}
	}

	private static final Map<Identifier, Meshes> WIDE = new LinkedHashMap<Identifier, Meshes>(16, 0.75F, true);
	private static final Map<Identifier, Meshes> SLIM = new LinkedHashMap<Identifier, Meshes>(16, 0.75F, true);
	/** Skins whose pixels weren't ready: when to try again. */
	private static final Map<Identifier, Long> RETRY = new HashMap<Identifier, Long>();
	private static final ByteBuffer READBACK = MemoryTracker.createByteBuffer(64 * 64 * 4);
	private static @Nullable ModuleState builtFor;
	private static int builtRevision = -1;
	private static @Nullable Object builtWorld;
	private static long buildWindowStart;
	private static int buildsInWindow;
	/** While a menu picture of an entity is drawn: screen pixels to a skin pixel there (-1: not in one). */
	private static float guiTexel = -1;
	private static int builtCount;

	private Skins3dRender() {
	}

	private static @Nullable Skins3d module() {
		return Flint.ready() ? Flint.modules().skins3d : null;
	}

	private static void set(ModelPart part, int list) {
		((Part) part).flint$voxels(list);
	}

	/** Every outer-layer part back to Minecraft's flat box. */
	public static void clear(PlayerModel model) {
		set(model.hat, 0);
		set(model.jacket, 0);
		set(model.leftSleeve, 0);
		set(model.rightSleeve, 0);
		set(model.leftPants, 0);
		set(model.rightPants, 0);
	}

	/**
	 * Before the player renderer draws {@code player} ({@code distanceSq} from the camera): its skin's lists on the outer
	 * layers it shows in 3D, Minecraft's boxes on the rest.
	 */
	public static void apply(PlayerModel model, ClientPlayerEntity player, double distanceSq) {
		Skins3d mod = module();
		if (mod == null || !mod.enabled()) {
			clear(model);
			return;
		}
		try {
			Minecraft mc = Minecraft.getInstance();
			boolean mine = player == mc.player;
			if (!Skins3d.threeD(mine, mod.others.on(), player.isInvisible(), guiTexel, distanceSq, mod.distance.value())) {
				clear(model);
				return;
			}
			Meshes m = meshes(mod, mc, player.getSkinTextureLocation(), "slim".equals(player.getModelType()));
			if (m == null) {
				clear(model);
				return;
			}
			// A head or pumpkin worn over the hat: the flat hat stays under it.
			ItemStack helmet = player.getArmor(3);
			boolean headWorn = helmet != null && !(helmet.getItem() instanceof ArmorItem);
			set(model.hat, mod.hat.on() && !headWorn ? m.list(HAT) : 0);
			set(model.jacket, mod.jacket.on() ? m.list(JACKET) : 0);
			set(model.leftSleeve, mod.leftSleeve.on() ? m.list(LEFT_SLEEVE) : 0);
			set(model.rightSleeve, mod.rightSleeve.on() ? m.list(RIGHT_SLEEVE) : 0);
			set(model.leftPants, mod.leftPants.on() ? m.list(LEFT_PANTS) : 0);
			set(model.rightPants, mod.rightPants.on() ? m.list(RIGHT_PANTS) : 0);
		} catch (RuntimeException | LinkageError e) {
			clear(model);
			Flint.fault(mod, e);
		}
	}

	/** Before your first-person arm is drawn: its sleeve at the first-person voxel size ({@code right}: the right arm). */
	public static void firstPerson(PlayerModel model, ClientPlayerEntity player, boolean right) {
		Skins3d mod = module();
		set(model.leftSleeve, 0);
		set(model.rightSleeve, 0);
		if (mod == null || !mod.enabled()) {
			return;
		}
		try {
			Meshes m = meshes(mod, Minecraft.getInstance(), player.getSkinTextureLocation(), "slim".equals(player.getModelType()));
			if (m == null) {
				return;
			}
			if (right) {
				set(model.rightSleeve, mod.rightSleeve.on() ? m.list(RIGHT_HAND) : 0);
			} else {
				set(model.leftSleeve, mod.leftSleeve.on() ? m.list(LEFT_HAND) : 0);
			}
		} catch (RuntimeException | LinkageError e) {
			clear(model);
			Flint.fault(mod, e);
		}
	}

	// ---------- player heads ----------

	/** The texture the skull being drawn bound last (its skin, for a player head). */
	private static @Nullable Identifier skullTexture;
	/** How deep in drawing a head item (held, in a slot, dropped, worn) we are. */
	private static int headItems;

	/** From the skull renderer: the texture it binds. */
	public static void skullTexture(Identifier texture) {
		skullTexture = texture;
	}

	/** Around a player head drawn as an item or worn on a head. */
	public static void headItem(boolean start) {
		headItems = Math.max(0, headItems + (start ? 1 : -1));
	}

	/**
	 * Right before a skull's model is drawn ({@code type} 3: a player head; {@code stage} -1: not being mined; {@code distanceSq}
	 * from the camera, for a placed one): its skin's voxel hat on the model's hat part, as 3D player heads and 3D head items ask.
	 * True when it set one ({@link #skullDone} then puts the flat hat back).
	 */
	public static boolean skull(net.minecraft.client.render.model.Model model, int type, int stage, double distanceSq) {
		Skins3d mod = module();
		Identifier skin = skullTexture;
		if (mod == null || !mod.enabled() || type != 3 || stage >= 0 || skin == null
			|| !(model instanceof net.minecraft.client.render.model.block.entity.HumanoidSkullModel)) {
			return false;
		}
		try {
			if (!mod.heads.on() || (headItems > 0 ? !mod.skullItems.on() : distanceSq > (double) mod.distance.value() * mod.distance.value())) {
				return false;
			}
			Meshes m = meshes(mod, Minecraft.getInstance(), skin, false);
			if (m == null) {
				return false;
			}
			set(((com.flintclient.legacy.mixin.Skins3dSkullModel189Accessor) model).flint$hat(), m.list(SKULL_HAT));
			return true;
		} catch (RuntimeException | LinkageError e) {
			Flint.fault(mod, e);
			return false;
		}
	}

	/** After the head's model: its flat hat back. */
	public static void skullDone(net.minecraft.client.render.model.Model model) {
		set(((com.flintclient.legacy.mixin.Skins3dSkullModel189Accessor) model).flint$hat(), 0);
	}

	/** From the inventory's picture of an entity:its size (GUI units to a block) while it is drawn, or -1 after. */
	public static void guiPicture(float pixelsPerBlock) {
		guiTexel = pixelsPerBlock < 0 ? -1 : pixelsPerBlock / 16.0F;
	}

	/** Whether a menu picture of an entity is being drawn (the inventory's doll, Flint's player model on the HUD). */
	public static boolean inGuiPicture() {
		return guiTexel >= 0;
	}

	/**
	 * How far (pixels) {@code player}'s 3D jacket stands out of their back now, so a cape can hang clear of it; 0 while it is flat
	 * for them ({@code distanceSq}: their squared distance to the camera).
	 */
	public static float jacketDepth(ClientPlayerEntity player, double distanceSq) {
		Skins3d mod = module();
		if (mod == null || !mod.enabled() || !mod.jacket.on()) {
			return 0;
		}
		boolean mine = player == Minecraft.getInstance().player;
		if (!Skins3d.threeD(mine, mod.others.on(), player.isInvisible(), guiTexel, distanceSq, mod.distance.value())) {
			return 0;
		}
		return Skins3d.jacketDepth(mod.voxel.decimal());
	}

	/** How many skins have been built this session (for QA). */
	public static int built() {
		return builtCount;
	}

	/** How many skins' meshes are kept now (for QA). */
	public static int kept() {
		return WIDE.size() + SLIM.size();
	}

	/** Every list released (the mod switched off, the settings or the world changed). */
	public static void release() {
		for (Meshes m : WIDE.values()) {
			m.release();
		}
		for (Meshes m : SLIM.values()) {
			m.release();
		}
		WIDE.clear();
		SLIM.clear();
		RETRY.clear();
	}

	private static @Nullable Meshes meshes(Skins3d mod, Minecraft mc, Identifier skin, boolean slim) {
		ModuleState settings = mod.state();
		if (settings != builtFor || settings.revision() != builtRevision || mc.world != builtWorld) {
			release();
			builtFor = settings;
			builtRevision = settings.revision();
			builtWorld = mc.world;
		}
		Texture texture = mc.getTextureManager().get(skin);
		if (texture == null) {
			return null;
		}
		Map<Identifier, Meshes> cache = slim ? SLIM : WIDE;
		Meshes m = cache.get(skin);
		if (m != null) {
			// The same texture (the wardrobe's own skin keeps its name across changes): the built lists stand.
			if (texture.getGlId() == m.glId) {
				return m;
			}
			cache.remove(skin);
			m.release();
		}
		long now = System.nanoTime();
		Long retry = RETRY.get(skin);
		if (retry != null && now < retry) {
			return null;
		}
		if (now - buildWindowStart > BUILD_WINDOW_NANOS) {
			buildWindowStart = now;
			buildsInWindow = 0;
		}
		if (buildsInWindow >= BUILDS_PER_WINDOW) {
			return null;
		}
		int glId = texture.getGlId();
		int[] alpha = pixels(texture, glId);
		if (alpha == null) {
			if (RETRY.size() > 256) {
				RETRY.clear();
			}
			RETRY.put(skin, now + RETRY_NANOS);
			return null;
		}
		RETRY.remove(skin);
		buildsInWindow++;
		m = build(alpha, slim, glId, mod);
		cache.put(skin, m);
		while (cache.size() > MAX_SKINS) {
			Iterator<Meshes> eldest = cache.values().iterator();
			eldest.next().release();
			eldest.remove();
		}
		builtCount++;
		Flint.LOG.debug("Flint: 3D Skins built {} {} ({} quads)", skin, slim ? "slim" : "wide", m.quads);
		return m;
	}

	private static Meshes build(int[] alpha, boolean slim, int glId, Skins3d mod) {
		SkinVoxels.Alpha at = (x, y) -> x >= 0 && y >= 0 && x < 64 && y < 64 ? alpha[y * 64 + x] : 0;
		float limbs = mod.voxel.decimal();
		float torso = mod.torso.decimal();
		float head = mod.head.decimal();
		float hand = mod.firstPerson.decimal();
		Layer left = slim ? SkinVoxels.LEFT_SLEEVE_SLIM : SkinVoxels.LEFT_SLEEVE;
		Layer right = slim ? SkinVoxels.RIGHT_SLEEVE_SLIM : SkinVoxels.RIGHT_SLEEVE;
		Mesh[] meshes = new Mesh[LISTS];
		meshes[HAT] = SkinVoxels.build(SkinVoxels.HAT, at, head, head, head, 64, 64);
		meshes[JACKET] = SkinVoxels.build(SkinVoxels.JACKET, at, torso, HEIGHT_SCALE, limbs, 64, 64);
		meshes[LEFT_SLEEVE] = limb(left, at, limbs);
		meshes[RIGHT_SLEEVE] = limb(right, at, limbs);
		meshes[LEFT_PANTS] = limb(SkinVoxels.LEFT_PANTS, at, limbs);
		meshes[RIGHT_PANTS] = limb(SkinVoxels.RIGHT_PANTS, at, limbs);
		meshes[LEFT_HAND] = limb(left, at, hand);
		meshes[RIGHT_HAND] = limb(right, at, hand);
		float skull = mod.skull.decimal();
		meshes[SKULL_HAT] = SkinVoxels.build(SkinVoxels.HAT, at, skull, skull, skull, 64, 64);
		int base = MemoryTracker.getLists(LISTS);
		int quads = 0;
		for (int i = 0; i < LISTS; i++) {
			compile(base + i, meshes[i]);
			if (i < LEFT_HAND) {
				quads += meshes[i].quads();
			}
		}
		return new Meshes(base, glId, quads);
	}

	private static Mesh limb(Layer layer, SkinVoxels.Alpha alpha, float scale) {
		return SkinVoxels.build(layer, alpha, scale, HEIGHT_SCALE, scale, 64, 64);
	}

	/** Face normals in the model's space (y down), by {@link SkinVoxels.Face} ordinal. */
	private static final float[][] NORMALS = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};

	/** {@code mesh} into display list {@code list}, as Minecraft compiles a part's boxes (positions, texture, normals). */
	private static void compile(int list, Mesh mesh) {
		GL11.glNewList(list, GL11.GL_COMPILE);
		int quads = mesh.quads();
		if (quads > 0) {
			Tesselator tesselator = Tesselator.getInstance();
			BufferBuilder b = tesselator.getBuffer();
			b.begin(GL11.GL_QUADS, DefaultVertexFormat.ENTITY);
			float[] p = mesh.positions();
			float[] t = mesh.textures();
			for (int q = 0; q < quads; q++) {
				float[] n = NORMALS[mesh.face(q)];
				for (int k = 0; k < 4; k++) {
					int pi = q * 12 + k * 3;
					int ti = q * 8 + k * 2;
					b.vertex(p[pi], p[pi + 1], p[pi + 2]).texture(t[ti], t[ti + 1]).normal(n[0], n[1], n[2]).nextVertex();
				}
			}
			tesselator.end();
		}
		GL11.glEndList();
	}

	/**
	 * The skin's alpha (64 by 64), or null when it can't be had yet: a downloaded skin's pixels are kept by its texture; any other
	 * (Minecraft's built-in ones, the wardrobe's) is read back once from its OpenGL texture.
	 */
	private static int @Nullable [] pixels(Texture texture, int glId) {
		if (texture instanceof HttpTexture) {
			BufferedImage image = ((com.flintclient.legacy.mixin.Skins3dHttpTexture189Accessor) texture).flint$image();
			if (image == null) {
				return null;
			}
			int w = image.getWidth();
			int h = image.getHeight();
			if (w != 64 || h != 64) {
				return null;
			}
			return Skins3d.alpha(image.getRGB(0, 0, w, h, null, 0, w), w, h);
		}
		if (glId <= 0) {
			return null;
		}
		GlStateManager.bindTexture(glId);
		int w = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
		int h = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
		if (w != 64 || h != 64) {
			return null;
		}
		READBACK.clear();
		GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, READBACK);
		int[] alpha = new int[64 * 64];
		for (int i = 0; i < alpha.length; i++) {
			alpha[i] = READBACK.get(i * 4 + 3) & 0xFF;
		}
		return alpha;
	}
}
