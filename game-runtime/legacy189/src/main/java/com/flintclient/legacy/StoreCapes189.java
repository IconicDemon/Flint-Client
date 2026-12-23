package com.flintclient.legacy;

import com.flintclient.client.control.feature.CapeChoices;
import com.flintclient.client.control.feature.CapeFrames;
import com.flintclient.client.control.feature.OfflineIdentities;
import com.flintclient.client.control.feature.StoreCapes;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.store.AssetCache;
import com.flintclient.client.control.store.StoreCosmeticsClient;
import com.flintclient.client.control.store.StoreEndpoint;
import com.flintclient.client.control.store.StoreHandoff;
import com.flintclient.client.control.store.StoreStart;
import com.flintclient.legacy.shared.Shared;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Session;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.client.render.texture.TextureUtil;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.resource.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * Minecraft 1.8.9's side of the shared {@link StoreCapes}: once a second, you and the players in the world (nearest first) and
 * the "Flint Store capes" setting; every tick, finished textures uploaded as 1.8.9 dynamic textures; and the cape location a
 * player's cape layer binds ({@code mixin/ClientPlayerEntityMixin}). Same rules as the newer lines: an equipped Store cape
 * takes the place of the Minecraft cape, the wearer's own "Cape" skin part still hides it, and with the setting off only
 * Minecraft's capes are drawn. 1.8.9 has no elytra. A failure turns Store capes off for the session, never the game.
 *
 * <p>Animated capes: 1.8.9 may write a texture while it draws (no render passes), so a cape is brought to the wall clock's frame
 * just before its layer binds it ({@link #cape}): only capes being drawn are advanced, and only when the frame changed. The
 * frame is uploaded into the cape's rectangle of the same texture with {@code glTexSubImage2D} (1.8.9's TextureUtil, through
 * its one shared upload buffer: no allocation).
 */
public final class StoreCapes189 {
	private static final int EVERY = 20;
	/** The handoff is looked at every this many ticks (one stat); a change asks at once, updating every tick until answered. */
	private static final int HANDOFF_EVERY = 1;
	private static final int UPLOADS = 2;
	private static final int MAX_PLAYERS = 200;
	private static final List<UUID> WANTED = new ArrayList<>();
	/** A player's UUID in the world to the account their cosmetics are looked up as (offline-mode servers only). */
	private static final java.util.Map<UUID, UUID> ALIASES = new java.util.HashMap<>();
	private static final List<PlayerEntity> NEAR = new ArrayList<>();
	private static @Nullable StoreCapes<Cape> capes;
	/** The one-frame mip chain TextureUtil.upload takes (its frame set just before each upload). */
	private static final int[][] FRAME = new int[1][];
	private static boolean failed;
	private static int ticks;
	private static @Nullable StoreHandoff handoff;
	private static long equipRevision;
	/** {@link #handoffChanged} found the file changed: {@link #handoff} reads what it says. */
	private static boolean handoffPolled;

	private StoreCapes189() {
	}

	/** A Store cape's texture: where the texture manager knows it, and the texture itself (for animated capes' frames). */
	private record Cape(Identifier id, DynamicTexture texture, com.flintclient.client.platform.Texture view, int levels, boolean smooth) {
	}

	/** Mip levels for a {@code width × height} cape texture: down to 64×32 (one pixel per unit), at most 7. */
	static int mipLevels(int width, int height) {
		int levels = 1;
		while (levels < 7 && width >> levels >= 64 && height >> levels >= 32) {
			levels++;
		}
		return levels;
	}

	/**
	 * Uploads {@code pixels} ({@code width × height}) at the top left of the bound texture, with its smaller levels, each the one
	 * above halved (alpha-weighted 2x2 averages: a few hundred microseconds for an HD frame; Minecraft's own generateMipmaps
	 * blends with gamma per pixel and took about 30 ms a frame).
	 */
	private static void uploadLevels(int[] pixels, int width, int height, int levels, boolean smooth) {
		int[][] chain = new int[levels][];
		chain[0] = pixels;
		for (int l = 1; l < levels; l++) {
			chain[l] = halve(chain[l - 1], Math.max(1, width >> (l - 1)), Math.max(1, height >> (l - 1)));
		}
		// smooth: HD art, magnified linearly (CapeSampling); else pixel art, nearest up close.
		TextureUtil.upload(chain, width, height, 0, 0, smooth, false);
		capeFiltering(smooth);
	}

	/** The most anisotropic samples a cape texture takes (the GPU's own limit, if lower). */
	private static final float CAPE_ANISOTROPY = 8;
	/** The GPU's anisotropic filtering limit (0: not asked yet, 1: none). */
	private static float maxAnisotropy;

	/**
	 * The bound cape texture (its levels just uploaded, which sets nearest filtering between the levels): nearest up close, and
	 * further away trilinear with anisotropic filtering. A cape is mostly seen at a slant, where a plain mip level is picked for
	 * the steepest direction and the whole cape went soft; anisotropic filtering keeps it sharp along the slant, and blending
	 * the levels keeps it from sparkling. A GPU without anisotropic filtering keeps the filtering it had.
	 */
	private static void capeFiltering(boolean smooth) {
		if (maxAnisotropy == 0) {
			maxAnisotropy = org.lwjgl.opengl.GLContext.getCapabilities().GL_EXT_texture_filter_anisotropic ? Math.max(1, org.lwjgl.opengl.GL11.glGetFloat(0x84FF)) : 1;
		}
		float anisotropy = Math.min(CAPE_ANISOTROPY, maxAnisotropy);
		if (anisotropy > 1) {
			org.lwjgl.opengl.GL11.glTexParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL11.GL_TEXTURE_MIN_FILTER, 0x2703);
			org.lwjgl.opengl.GL11.glTexParameterf(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, 0x84FE, anisotropy);
		}
		// HD art: half a level sharper far away (GL_TEXTURE_LOD_BIAS), its fine lines kept; pixel art as it was.
		org.lwjgl.opengl.GL11.glTexParameterf(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, 0x8501, smooth ? -0.5F : 0F);
	}

	/** 0: not asked yet; 1: OpenGL 4.3's glCopyImageSubData; 2: ARB_copy_image's; 3: neither (frames are written). */
	private static int copyImage;

	/** Whether the GPU copies textures (OpenGL 4.3 or ARB_copy_image): animated frames are then kept on it. */
	static boolean canCopy() {
		if (copyImage == 0) {
			org.lwjgl.opengl.ContextCapabilities caps = org.lwjgl.opengl.GLContext.getCapabilities();
			copyImage = caps.OpenGL43 ? 1 : caps.GL_ARB_copy_image ? 2 : 3;
		}
		return copyImage < 3;
	}

	/** Copies {@code w × h} at the top left of {@code level} from one texture to the same place in another, on the GPU. */
	private static void copyImage(int from, int into, int level, int w, int h) {
		if (copyImage == 1) {
			org.lwjgl.opengl.GL43.glCopyImageSubData(from, org.lwjgl.opengl.GL11.GL_TEXTURE_2D, level, 0, 0, 0, into, org.lwjgl.opengl.GL11.GL_TEXTURE_2D,
				level, 0, 0, 0, w, h, 1);
		} else {
			org.lwjgl.opengl.ARBCopyImage.glCopyImageSubData(from, org.lwjgl.opengl.GL11.GL_TEXTURE_2D, level, 0, 0, 0, into,
				org.lwjgl.opengl.GL11.GL_TEXTURE_2D, level, 0, 0, 0, w, h, 1);
		}
	}

	/** {@code src} ({@code w × h} ARGB) halved: each pixel the alpha-weighted average of the 2x2 block above it. */
	static int[] halve(int[] src, int w, int h) {
		int nw = Math.max(1, w >> 1);
		int nh = Math.max(1, h >> 1);
		int[] out = new int[nw * nh];
		for (int y = 0; y < nh; y++) {
			int y0 = Math.min(h - 1, y * 2) * w;
			int y1 = Math.min(h - 1, y * 2 + 1) * w;
			for (int x = 0; x < nw; x++) {
				int x0 = Math.min(w - 1, x * 2);
				int x1 = Math.min(w - 1, x * 2 + 1);
				int p0 = src[y0 + x0];
				int p1 = src[y0 + x1];
				int p2 = src[y1 + x0];
				int p3 = src[y1 + x1];
				int a0 = p0 >>> 24;
				int a1 = p1 >>> 24;
				int a2 = p2 >>> 24;
				int a3 = p3 >>> 24;
				int a = a0 + a1 + a2 + a3;
				if (a == 0) {
					// All four transparent: the average colour of those that carry one (an HD cape's bled edges), alpha 0,
					// so a smaller level fades out in the art's colour, not black.
					out[y * nw + x] = com.flintclient.client.control.feature.CapeSampling.transparentAverage(p0, p1, p2, p3, 24, 0);
					continue;
				}
				int pixel = (a + 2) / 4 << 24;
				for (int sh = 0; sh < 24; sh += 8) {
					int v = (p0 >>> sh & 0xFF) * a0 + (p1 >>> sh & 0xFF) * a1 + (p2 >>> sh & 0xFF) * a2 + (p3 >>> sh & 0xFF) * a3;
					pixel |= (v + a / 2) / a << sh;
				}
				out[y * nw + x] = pixel;
			}
		}
		return out;
	}

	/** 1.8.9's textures: a dynamic texture of the pixels, registered with the texture manager under {@code flintclient:<name>}. */
	private static final StoreCapes.Textures<Cape> TEXTURES = new StoreCapes.Textures<>() {
		@Override
		public Cape upload(String name, int width, int height, int[] argb) {
			return upload(name, width, height, argb, false);
		}

		@Override
		public Cape upload(String name, int width, int height, int[] argb, boolean smooth) {
			DynamicTexture texture = new DynamicTexture(width, height);
			System.arraycopy(argb, 0, texture.getPixels(), 0, width * height);
			texture.upload();
			// With mipmaps: an HD cape stays pixel-sharp up close and doesn't sparkle far away (Minecraft's own entity textures
			// have none; a 64x32 cape needs none).
			int levels = mipLevels(width, height);
			if (levels > 1) {
				TextureUtil.prepare(texture.getGlId(), levels - 1, width, height);
				uploadLevels(argb.clone(), width, height, levels, smooth);
			}
			Identifier id = new Identifier("flintclient", name);
			Minecraft.getInstance().getTextureManager().register(id, texture);
			return new Cape(id, texture, com.flintclient.client.platform.Texture.ofGl(texture.getGlId()), levels, smooth);
		}

		@Override
		public void write(Cape cape, int[] pixels, int width, int height) {
			// Bound on the active unit, where the cape layer binds it next anyway; the same parameters the texture was made with.
			GlStateManager.bindTexture(cape.texture().getGlId());
			if (cape.levels() > 1) {
				uploadLevels(pixels, width, height, cape.levels(), cape.smooth());
				return;
			}
			FRAME[0] = pixels;
			try {
				TextureUtil.upload(FRAME, width, height, 0, 0, false, false);
			} finally {
				FRAME[0] = null;
			}
		}

		@Override
		public @Nullable Cape uploadFrame(String name, int[] pixels, int width, int height, Cape into) {
			// Once per frame, at its first showing: every frame change after that is a copy on the GPU (show), nothing uploaded.
			// Its levels exactly what write uploads into the cape's texture; a 1x1 CPU copy (it is only copied from, and 1.8.9's
			// DynamicTexture would otherwise keep every frame twice on the heap). A GPU without glCopyImageSubData writes frames.
			if (!canCopy()) {
				return null;
			}
			DynamicTexture texture = new DynamicTexture(1, 1);
			int levels = into.levels();
			TextureUtil.prepare(texture.getGlId(), levels - 1, width, height);
			if (levels > 1) {
				uploadLevels(pixels, width, height, levels, into.smooth());
			} else {
				FRAME[0] = pixels;
				try {
					TextureUtil.upload(FRAME, width, height, 0, 0, false, false);
				} finally {
					FRAME[0] = null;
				}
			}
			Identifier id = new Identifier("flintclient", name);
			Minecraft.getInstance().getTextureManager().register(id, texture);
			return new Cape(id, texture, com.flintclient.client.platform.Texture.ofGl(texture.getGlId()), levels, into.smooth());
		}

		@Override
		public void show(Cape frame, Cape into, int width, int height) {
			// Every level's frame rectangle, GPU to GPU: what write would have uploaded.
			int w = width;
			int h = height;
			for (int l = 0; l < frame.levels() && l < into.levels(); l++) {
				copyImage(frame.texture().getGlId(), into.texture().getGlId(), l, w, h);
				w = Math.max(1, w >> 1);
				h = Math.max(1, h >> 1);
			}
		}

		@Override
		public void release(Cape cape) {
			Minecraft.getInstance().getTextureManager().close(cape.id());
		}

		@Override
		public CapeFrames.Layout frameLayout() {
			return CapeFrames.Layout.ARGB;
		}

		@Override
		public Cape uploadPreview(String name, int width, int height) {
			// The Cosmetics window's preview player only: no mipmaps, linear and clamped (its frames are made at the size it shows).
			DynamicTexture texture = new DynamicTexture(width, height);
			GlStateManager.bindTexture(texture.getGlId());
			FRAME[0] = texture.getPixels();
			try {
				TextureUtil.upload(FRAME, width, height, 0, 0, true, true);
			} finally {
				FRAME[0] = null;
			}
			Identifier id = new Identifier("flintclient", name);
			Minecraft.getInstance().getTextureManager().register(id, texture);
			return new Cape(id, texture, com.flintclient.client.platform.Texture.ofGl(texture.getGlId()), 1, true);
		}

		@Override
		public void writePreview(Cape cape, int[] pixels, int width, int height) {
			GlStateManager.bindTexture(cape.texture().getGlId());
			FRAME[0] = pixels;
			try {
				TextureUtil.upload(FRAME, width, height, 0, 0, true, true);
			} finally {
				FRAME[0] = null;
			}
		}
	};

	/** The capes service, or null while its first set-up still runs on its worker ({@link StoreStart}). */
	private static @Nullable StoreCapes<Cape> service(Minecraft mc) {
		StoreCapes<Cape> service = capes;
		if (service == null) {
			StoreHandoff h = handoff;
			Path cache = mc.gameDir.toPath().resolve("flint").resolve("cache").resolve("cosmetics");
			AssetCache files;
			if (h == null) {
				// The handoff read, the asset cache and the HTTP client are made on a worker (they stalled the title screen).
				StoreStart.Parts parts = StoreStart.first(FabricLoader.getInstance().getGameDir(), cache);
				if (parts == null) {
					return null;
				}
				h = parts.handoff();
				equipRevision = h.equipRevision();
				handoff = h;
				files = parts.files();
			} else {
				files = AssetCache.forGame(h.assetCacheDir(), cache);
			}
			StoreEndpoint endpoint = h.endpoint();
			service = new StoreCapes<>(new StoreCosmeticsClient(endpoint, StoreCosmeticsClient.http()), files, TEXTURES,
				StoreCapes.loaderThread());
			Flint.LOG.info("Flint Store capes: using " + endpoint);
			capes = service;
			StoreCapes.share(service);
			// The Cosmetics window's preview player draws Store capes textures (an animated cape playing) through Flint's Texture.
			com.flintclient.client.control.rshift.CosmeticShelf.capeTextures(o -> o instanceof Cape cape ? cape.view() : null);
		}
		return service;
	}

	/** Every client tick. */
	static void tick(Minecraft mc) {
		if (failed) {
			return;
		}
		try {
			StoreCapes<Cape> service = service(mc);
			if (service == null) {
				return;
			}
			service.upload(UPLOADS);
			++ticks;
			boolean soon = service.refreshing() || ticks % HANDOFF_EVERY == 0 && handoffChanged();
			if (ticks % EVERY != 0 && !soon) {
				return;
			}
			Session session = mc.getSession();
			UUID account = session == null || session.getProfile() == null ? null : session.getProfile().getId();
			UUID self = account;
			ClientPlayerEntity player = mc.player;
			long now = System.nanoTime();
			ALIASES.clear();
			// An offline-mode server gives every player a name-based UUID: yours is looked up as your account, another
			// player's as the account of their name once Flint proves that account is playing (OfflineIdentities).
			OfflineIdentities ids = OfflineIdentities.get();
			ids.begin(now, account, player == null ? null : player.getUuid(), player == null ? null : player.getGameProfile().getName());
			if (player != null) {
				self = player.getUuid();
				UUID as = ids.account(self, player.getGameProfile().getName(), now);
				if (as != null) {
					ALIASES.put(self, as);
					self = as;
				}
			}
			WANTED.clear();
			if (self != null) {
				WANTED.add(self);
			}
			// "Other players' cosmetics" off: you alone, and nobody else is looked up.
			boolean others = Shared.settings().gameBool(GameOptions.OTHERS_COSMETICS);
			if (player != null && mc.world != null && others) {
				NEAR.clear();
				for (PlayerEntity other : mc.world.players) {
					if (other != player) {
						NEAR.add(other);
					}
				}
				NEAR.sort(Comparator.comparingDouble(other -> other.squaredDistanceTo(player)));
				for (int i = 0; i < NEAR.size() && WANTED.size() < MAX_PLAYERS; i++) {
					PlayerEntity other = NEAR.get(i);
					UUID id = other.getUuid();
					UUID as = ids.account(id, other.getGameProfile().getName(), now);
					if (as != null) {
						ALIASES.put(id, as);
						id = as;
					}
					WANTED.add(id);
				}
				NEAR.clear();
			}
			ids.tick(now);
			service = handoff(mc, service, self);
			service.alias(ALIASES);
			service.update(now, Shared.settings().gameBool(GameOptions.STORE_CAPES), others, WANTED, self);
		} catch (RuntimeException | LinkageError e) {
			failed = true;
			Flint.LOG.warn("Flint: Store capes failed; they're off for this session", e);
			StoreCapes<Cape> service = capes;
			if (service != null) {
				try {
					service.clear();
				} catch (RuntimeException | LinkageError ignored) {
					// Off for the session either way.
				}
			}
		}
	}

	/**
	 * The launcher rewrote its handoff ({@code .flint-store.json}, {@link StoreHandoff}): another Store starts over; a new
	 * {@code equipRevision} asks for your own cosmetics again now, past any cache. What you wear is the Store's answer.
	 */
	private static StoreCapes<Cape> handoff(Minecraft mc, StoreCapes<Cape> service, @Nullable UUID self) {
		StoreHandoff h = handoff;
		boolean changed = handoffPolled || h != null && h.poll();
		handoffPolled = false;
		if (h == null || !changed) {
			return service;
		}
		long revision = h.equipRevision();
		boolean equipped = revision != equipRevision;
		equipRevision = revision;
		if (equipped) {
			// An open Cosmetics window reads its list again.
			CapeChoices.launcherChanged();
		}
		StoreEndpoint endpoint = h.endpoint();
		if (!endpoint.equals(service.client().endpoint())) {
			service.clear();
			capes = null;
			return service(mc);
		}
		if (equipped && self != null) {
			service.refresh(self);
		}
		// An equip in the launcher on its way: on you at once (and released when the launcher clears it).
		com.flintclient.client.control.rshift.LauncherWearing.handoff(service, h.wearing(), self);
		return service;
	}

	/** Looks at the launcher's handoff (one stat): whether it changed since {@link #handoff} last read it. */
	private static boolean handoffChanged() {
		StoreHandoff h = handoff;
		if (h != null && h.poll()) {
			handoffPolled = true;
		}
		return handoffPolled;
	}

	/** One line for QA tours: what the Store capes know and show. */
	public static String describe() {
		StoreCapes<Cape> service = capes;
		return failed ? "Store capes: off after a failure" : service == null ? "Store capes: not started" : service.describe();
	}

	/**
	 * The cape texture {@code player} equipped in the Flint Store, or null (none, not loaded, or Store capes off). On the game's
	 * thread (the cape layer about to bind it), an animated cape is first brought to the wall clock's frame.
	 */
	public static @Nullable Identifier cape(ClientPlayerEntity player) {
		StoreCapes<Cape> service = capes;
		if (service == null || failed) {
			return null;
		}
		UUID id = player.getUuid();
		if (id == null) {
			return null;
		}
		try {
			if (Minecraft.getInstance().isOnSameThread()) {
				service.animate(id, System.currentTimeMillis());
			}
			Cape cape = service.texture(id);
			return cape == null ? null : cape.id();
		} catch (RuntimeException | LinkageError e) {
			failed = true;
			Flint.LOG.warn("Flint: Store capes failed; they're off for this session", e);
			try {
				service.clear();
			} catch (RuntimeException | LinkageError ignored) {
				// Off for the session either way.
			}
			return null;
		}
	}
}
