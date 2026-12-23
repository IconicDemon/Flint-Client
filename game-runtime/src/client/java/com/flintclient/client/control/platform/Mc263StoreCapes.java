package com.flintclient.client.control.platform;

import com.flintclient.client.FlintClient;
import com.flintclient.client.control.ControlState;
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
import com.flintclient.client.platform.Texture;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;
import org.jspecify.annotations.Nullable;

/**
 * Minecraft's side of {@link StoreCapes}: once a second, the players who may be drawn (you, then the players in the world by
 * distance) and the "Flint Store capes" option; every tick, the textures that finished loading are uploaded; and the cape in
 * a player's skin ({@code mixin/feature/PlayerInfoMixin}, so the cape layer, the elytra and Wavy Capes all draw it). Animated
 * capes are advanced once a frame ({@link #frame}, from the frame-time hook {@code mixin/DebugScreenOverlayMixin}: after the
 * frame was presented, where no render pass is open), writing a frame only when the wall clock moved to another, and only
 * for capes drawn in the last second (a player counts as drawn while their skin is asked for). One 64×32-per-unit texture per
 * animation (the poster's own when the frames are its size), so the cape layer, the elytra and Wavy Capes (UVs normalized to
 * 64×32) draw it unchanged.
 *
 * <p>Precedence: a cape the player equipped in the Flint Store takes the place of their Minecraft cape (equipping is their own
 * choice, made in the launcher; unequipping brings Minecraft's back at the next refresh). Nothing else changes: the wearer's
 * own "Cape" skin-customization switch still hides every cape, Nick Hider's hidden skins stay default (no Store cape either),
 * an elytra texture of Minecraft's stays, and with the option off only Minecraft's capes are drawn. A player Flint doesn't
 * know as wearing one keeps exactly the skin Minecraft gave.
 *
 * <p>Cape mods (the Capes mod's OptiFine, MinecraftCapes and other capes, among others): Flint decides after them
 * ({@code PlayerInfoMixin} wraps the whole skin lookup). A Store cape's wearer gets the Store cape, with Minecraft's elytra
 * texture rather than a cape mod's, so that mod's cape shows nowhere on them; anyone else keeps the skin as the mods made it, and
 * the mod's cape is back the moment the Store cape is taken off. One cape at a time.
 *
 * <p>Elytras: with "Cape design on elytra" on, a Store cape's wearer has wings made of that cape, static or animated
 * ({@link Mc263CapeElytra}, which finds the cape by the skin: {@link #storeCape}). Otherwise elytras follow Minecraft's rule (an
 * elytra texture of the skin's, else the cape while it is shown, else the elytra's own): a Store cape with elytra art is on
 * Minecraft's wings as a Minecraft cape is; one without would make them an empty texture, so they get what Minecraft would
 * have given them instead: the wearer's Minecraft cape, or the elytra's own texture ({@link #wingsCape}, from
 * {@code mixin/feature/WingsLayerMixin}).
 *
 * <p>The Store is the launcher's ({@link StoreHandoff}: {@code .flint-store.json} in the game directory, looked at
 * with one {@code stat} four times a second and read only when it changed); when its {@code equipRevision} changes (the player
 * equipped or removed something in the launcher), your own cosmetics are asked for again at once, past any cache, and an open
 * Cosmetics window reads its list again ({@link CapeChoices}). A cape picked in that window is on you at once
 * ({@link StoreCapes}). Fault-isolated: a failure turns Store capes off for the session, never the game.
 */
public final class Mc263StoreCapes {
	private static final HookGuard GUARD = new HookGuard("Flint Store capes",
		(path, error) -> FlintClient.LOGGER.warn("Flint: the {} hook failed; it's off for this session", path, error));
	/** Players are gathered every this many ticks; textures are uploaded every tick (at most {@link #UPLOADS} a tick). */
	private static final int EVERY = 20;
	/**
	 * The launcher's handoff is looked at every this many ticks (one {@code stat}); when it changed, players are gathered and
	 * asked about at once instead of at the next second, and every tick while that lookup for you waits or is out.
	 */
	private static final int HANDOFF_EVERY = 1;
	private static final int UPLOADS = 2;
	private static final int MAX_PLAYERS = 200;
	private static final List<UUID> WANTED = new ArrayList<>();
	private static final List<AbstractClientPlayer> NEAR = new ArrayList<>();
	/** A player's UUID in the world to the account their cosmetics are looked up as (offline-mode servers only). */
	private static final Map<UUID, UUID> ALIASES = new HashMap<>();
	private static final Map<UUID, Skinned> SKINS = new HashMap<>();
	/** {@link #SKINS} by the skin they hand out (the very object a render state carries): the elytra finds its cape here. */
	private static final Map<PlayerSkin, Skinned> BY_SKIN = new IdentityHashMap<>();
	private static @Nullable StoreCapes<Texture> capes;
	private static int ticks;
	private static @Nullable StoreHandoff handoff;
	private static long equipRevision;
	/** {@link #handoffChanged} found the file changed: {@link #handoff} reads what it says. */
	private static boolean handoffPolled;

	private Mc263StoreCapes() {
	}

	/** Looks at the launcher's handoff (one {@code stat}): whether it changed since {@link #handoff} last read it. */
	private static boolean handoffChanged() {
		StoreHandoff h = handoff;
		if (h != null && h.poll()) {
			handoffPolled = true;
		}
		return handoffPolled;
	}

	/**
	 * A player's skin with a Store cape, kept until any of them changes (so drawing allocates nothing): {@code given}, the skin as
	 * Minecraft and the cape mods made it; {@code vanilla}, Minecraft's own (before any cape mod); {@code wings}: the cape has
	 * elytra art ({@link StoreCapes#wings}).
	 */
	private record Skinned(PlayerSkin given, PlayerSkin vanilla, Texture texture, PlayerSkin skin, boolean wings) {
	}

	/** The engine's textures for {@link StoreCapes}: Flint's own, registered with Minecraft's texture manager. */
	private static final StoreCapes.Textures<Texture> TEXTURES = new StoreCapes.Textures<>() {
		@Override
		public Texture upload(String name, int width, int height, int[] argb) {
			// With mipmaps: an HD cape stays sharp up close and doesn't sparkle far away.
			return Texture.uploadMipmapped(name, width, height, argb);
		}

		@Override
		public Texture upload(String name, int width, int height, int[] argb, boolean smooth) {
			// HD art magnified smoothly, pixel art as crisp squares (StoreCapes decided which from its pixels); mipmaps either way.
			return Texture.uploadMipmapped(name, width, height, argb, smooth);
		}

		@Override
		public int @org.jspecify.annotations.Nullable [] prepareStill(int[] argb, int width, int height) {
			// On the loader thread: the poster's layout change and mipmap levels (a 1024 x 512 poster: 0.5 M pixels converted and
			// halved), so a player coming into view costs the render thread a copy and an upload.
			return Texture.prepareMipmapped(argb, width, height);
		}

		@Override
		public Texture uploadPrepared(String name, int width, int height, int[] prepared, boolean smooth) {
			return Texture.uploadMipmappedPrepared(name, width, height, prepared, smooth);
		}

		@Override
		public int[] prepare(int[] frame, int width, int height) {
			// The mipmap levels made once on the loader thread: a frame change (an opponent's animated cape in a fight, ~9 a
			// second) no longer halves ~128k pixels on the render thread (measured: 1.2-2.7 ms each, up to 90 ms).
			return Texture.withMips(frame, width, height);
		}

		@Override
		public void write(Texture texture, int[] pixels, int width, int height) {
			texture.writeTopLeft(pixels, width, height);
		}

		@Override
		public @Nullable Texture uploadFrame(String name, int[] pixels, int width, int height, Texture into) {
			// Once per frame, at its first showing: every frame change after that is a copy on the GPU, nothing uploaded.
			return Texture.uploadFrame(name, width, height, pixels, into);
		}

		@Override
		public void show(Texture frame, Texture into, int width, int height) {
			frame.copyInto(into, width, height);
		}

		@Override
		public void release(Texture texture) {
			texture.release();
		}

		@Override
		public CapeFrames.Layout frameLayout() {
			return CapeFrames.Layout.RGBA_BYTES;
		}

		@Override
		public Texture uploadPreview(String name, int width, int height) {
			// The Cosmetics window's preview player only: no mipmaps, linear, clamped (its frames are made at the size it shows).
			return Texture.upload(name, width, height, new int[width * height], true);
		}

		@Override
		public void writePreview(Texture texture, int[] pixels, int width, int height) {
			texture.writeTopLeft(pixels, width, height);
		}
	};

	/** The capes service, or null while its first set-up still runs on its worker ({@link StoreStart}). */
	private static @Nullable StoreCapes<Texture> service() {
		StoreCapes<Texture> service = capes;
		if (service == null) {
			StoreHandoff h = handoff;
			Path cache = Minecraft.getInstance().gameDirectory.toPath().resolve("flint").resolve("cache").resolve("cosmetics");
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
			FlintClient.LOGGER.info("Flint Store capes: using {}", endpoint);
			capes = service;
			StoreCapes.share(service);
		}
		return service;
	}

	/** Every client tick. */
	public static void tick() {
		if (!GUARD.on()) {
			return;
		}
		try {
			StoreCapes<Texture> service = service();
			if (service == null) {
				return;
			}
			service.upload(UPLOADS);
			++ticks;
			boolean soon = service.refreshing() || ticks % HANDOFF_EVERY == 0 && handoffChanged();
			if (ticks % EVERY != 0 && !soon) {
				return;
			}
			Minecraft mc = Minecraft.getInstance();
			User user = mc.getUser();
			UUID account = user == null ? null : user.getProfileId();
			UUID self = account;
			WANTED.clear();
			ALIASES.clear();
			LocalPlayer player = mc.player;
			ClientLevel level = mc.level;
			long now = System.nanoTime();
			// An offline-mode server gives every player a name-based UUID: yours is looked up as your account, another
			// player's as the account of their name once Flint proves that account is playing (OfflineIdentities).
			OfflineIdentities ids = OfflineIdentities.get();
			ids.begin(now, account, player == null ? null : player.getUUID(), player == null ? null : player.getScoreboardName());
			if (player != null) {
				self = player.getUUID();
				UUID as = ids.account(self, player.getScoreboardName(), now);
				if (as != null) {
					ALIASES.put(self, as);
					self = as;
				}
			}
			if (self != null) {
				// Yours first, even before a world (the title screen fetches it ahead).
				WANTED.add(self);
			}
			// "Other players' cosmetics" off: you alone, and nobody else is looked up.
			boolean others = ControlState.settings().gameBool(GameOptions.OTHERS_COSMETICS);
			if (player != null && level != null && others) {
				NEAR.clear();
				for (AbstractClientPlayer other : level.players()) {
					if (other != player) {
						NEAR.add(other);
					}
				}
				NEAR.sort(Comparator.comparingDouble(other -> other.distanceToSqr(player)));
				for (int i = 0; i < NEAR.size() && WANTED.size() < MAX_PLAYERS; i++) {
					AbstractClientPlayer other = NEAR.get(i);
					UUID id = other.getUUID();
					UUID as = ids.account(id, other.getScoreboardName(), now);
					if (as != null) {
						ALIASES.put(id, as);
						id = as;
					}
					WANTED.add(id);
				}
				NEAR.clear();
			}
			ids.tick(now);
			service = handoff(service, self);
			service.alias(ALIASES);
			service.update(now, ControlState.settings().gameBool(GameOptions.STORE_CAPES), others, WANTED, self);
			// A player who left (or took the cape off) goes from both maps: BY_SKIN would otherwise keep every skin ever seen.
			SKINS.entrySet().removeIf(e -> {
				if (capes != null && capes.wears(e.getKey())) {
					return false;
				}
				BY_SKIN.remove(e.getValue().skin());
				return true;
			});
		} catch (RuntimeException | LinkageError e) {
			failed(e);
		}
	}

	/** Store capes are off for the session: every texture goes, and skins are Minecraft's again. */
	private static void failed(Throwable e) {
		GUARD.fail(e);
		SKINS.clear();
		BY_SKIN.clear();
		StoreCapes<Texture> service = capes;
		if (service != null) {
			try {
				service.clear();
			} catch (RuntimeException | LinkageError ignored) {
				// Off for the session either way.
			}
		}
	}

	/**
	 * Every rendered frame, after it was presented (render thread, no render pass open): brings the animated capes drawn in the
	 * last second to the wall clock's frame. A clock read when nothing plays.
	 */
	public static void frame() {
		StoreCapes<Texture> service = capes;
		if (service == null || !GUARD.on()) {
			return;
		}
		try {
			service.animate(System.currentTimeMillis());
		} catch (RuntimeException | LinkageError e) {
			failed(e);
		}
	}

	/**
	 * The launcher rewrote its handoff: a different Store starts over; a new {@code equipRevision} (compared for inequality: it goes
	 * back to 0 when the launcher restarts) asks for your own cosmetics again now instead of at the next refresh. The file only
	 * says when to ask: what you wear is the Store's answer.
	 */
	private static StoreCapes<Texture> handoff(StoreCapes<Texture> service, @Nullable UUID self) {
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
			// An open Cosmetics window reads its list again (a change made in the launcher, or on the website through it).
			CapeChoices.launcherChanged();
		}
		StoreEndpoint endpoint = h.endpoint();
		if (!endpoint.equals(service.client().endpoint())) {
			service.clear();
			SKINS.clear();
			BY_SKIN.clear();
			capes = null;
			return service();
		}
		if (equipped && self != null) {
			service.refresh(self);
		}
		// An equip in the launcher on its way: on you at once (and released when the launcher clears it).
		com.flintclient.client.control.rshift.LauncherWearing.handoff(service, h.wearing(), self);
		return service;
	}

	/**
	 * Whether {@code id} is you, playing in first person with no screen open: your cape can't be on screen then, though your
	 * skin is still asked for every frame (your hand), so your animated cape isn't advanced (measured on a simulated 2-core PC:
	 * an HD frame change cost the render thread ~2 ms, ~9 times a second, for a cape nobody sees). F5, the inventory's doll or
	 * any other screen counts as drawn, as does an ask off the render thread; the frame catches up the moment it is drawn.
	 */
	private static boolean hiddenSelf(UUID id) {
		Minecraft mc = Minecraft.getInstance();
		if (!mc.isSameThread() || mc.gui.screen() != null || mc.player == null || !id.equals(mc.player.getUUID())) {
			return false;
		}
		return mc.options.getCameraType().isFirstPerson();
	}

	/**
	 * {@code info}'s skin with the cape they equipped in the Flint Store, if they wear one; otherwise {@code skin} as it is.
	 * {@code skin}: as Minecraft and every cape mod made it; {@code vanilla}: Minecraft's own, before the cape mods (the same skin
	 * when there are none). A Store cape takes the place of any of their capes, and the wings keep Minecraft's elytra texture.
	 */
	public static PlayerSkin skin(PlayerInfo info, PlayerSkin skin, PlayerSkin vanilla) {
		StoreCapes<Texture> service = capes;
		if (service == null || !GUARD.on()) {
			return skin;
		}
		try {
			UUID id = info.getProfile().id();
			Texture texture = id == null ? null : service.texture(id, !hiddenSelf(id));
			if (texture == null) {
				return skin;
			}
			if (!Minecraft.getInstance().isSameThread()) {
				return withCape(skin, texture.id(), vanilla);
			}
			Skinned s = SKINS.get(id);
			if (s == null || !sameBody(s.given(), skin) || !same(s.vanilla(), vanilla) || s.texture() != texture) {
				if (s != null) {
					BY_SKIN.remove(s.skin());
				}
				s = new Skinned(skin, vanilla, texture, withCape(skin, texture.id(), vanilla), service.wings(id));
				SKINS.put(id, s);
				BY_SKIN.put(s.skin(), s);
			}
			return s.skin();
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
			return skin;
		}
	}

	/**
	 * The cape an elytra takes its texture from when {@code skin} has no elytra texture of its own (Minecraft's
	 * {@code WingsLayer}, which then draws {@code cape} while the wearer shows their cape): {@code cape} itself, unless it is a Store
	 * cape without elytra art, whose wings would be empty. Then the cape Minecraft gave the wearer (their Minecraft cape, or none:
	 * the elytra's own texture), exactly as without Flint. Render thread.
	 */
	public static ClientAsset.@Nullable Texture wingsCape(PlayerSkin skin, ClientAsset.@Nullable Texture cape) {
		if (cape == null || capes == null || !GUARD.on()) {
			return cape;
		}
		try {
			Skinned s = BY_SKIN.get(skin);
			if (s != null) {
				return s.wings() ? cape : s.vanilla().cape();
			}
			return cape;
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
			return cape;
		}
	}

	/**
	 * The Store cape texture {@code skin} carries (a skin {@link #skin} gave a Store cape: loaded and verified), for the
	 * cape-derived elytra ({@link Mc263CapeElytra}); null for any other skin, or while Store capes are off. Render thread.
	 */
	public static @Nullable Identifier storeCape(PlayerSkin skin) {
		if (capes == null || !GUARD.on()) {
			return null;
		}
		try {
			Skinned s = BY_SKIN.get(skin);
			return s == null ? null : s.texture().id();
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
			return null;
		}
	}

	/** Whether two skins are the same (a cape mod makes a new, equal one on every call). */
	private static boolean same(PlayerSkin a, PlayerSkin b) {
		return a == b || a.equals(b);
	}

	/**
	 * Whether two skins have the same body (texture, model and secure flag), whatever their capes: the Store cape replaces those,
	 * and a cape mod's animated cape is another texture every frame of its own.
	 */
	private static boolean sameBody(PlayerSkin a, PlayerSkin b) {
		return a == b || a.body().equals(b.body()) && a.model() == b.model() && a.secure() == b.secure();
	}

	/**
	 * {@code skin} with {@code cape} as its cape and {@code vanilla}'s elytra texture (Minecraft's, not a cape mod's); body, model
	 * and the secure flag as they were.
	 */
	private static PlayerSkin withCape(PlayerSkin skin, Identifier cape, PlayerSkin vanilla) {
		return new PlayerSkin(skin.body(), new ClientAsset.ResourceTexture(cape, cape), vanilla.elytra(), skin.model(), skin.secure());
	}

	/** One line for the dev tour: what the Store capes know and show. */
	public static String describe() {
		StoreCapes<Texture> service = capes;
		return (service == null ? "Store capes: not started" : service.describe()) + "; " + OfflineIdentities.get().describe()
			+ "; aliases " + ALIASES;
	}
}
