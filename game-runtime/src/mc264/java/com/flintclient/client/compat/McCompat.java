package com.flintclient.client.compat;

import com.mojang.blaze3d.Blaze3D;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.AdvancementTree;
import net.minecraft.advancements.AdvancementType;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.friends.FriendsOverlayScreen;
import net.minecraft.client.gui.screens.options.OnlineOptionsScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.model.Model;
import net.minecraft.client.multiplayer.ClientAdvancements;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.TeamColor;
import net.minecraft.server.packs.PackMetadataResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import org.joml.Quaternionfc;
import org.jspecify.annotations.Nullable;
import org.lwjgl.sdl.SDLKeyboard;

/**
 * Minecraft 26.4's answers to what the shared code needs where versions differ: the shared sources call these, and each
 * Minecraft version Flint is built for has its own McCompat (src/mc&lt;version&gt;) with the same methods. Keep them small
 * and alike: one call each where the version's API allows.
 */
public final class McCompat {
	/** The Minecraft line this build is for. */
	public static final String MINECRAFT = "26.4";
	/** Whether a nametag can have a shaped background (rounded corners, a border). */
	public static final boolean SHAPED_NAMETAGS = true;
	/** Whether Minecraft has a friends list. */
	public static final boolean FRIENDS = true;
	/**
	 * Whether the Right Shift menu shows the game and the HUD live around its panel (only the panel frosted, HUD mods drawn with
	 * sample values where they have nothing to show): 26.3 for now; the other lines keep the blurred, dimmed backdrop.
	 */
	public static final boolean MENU_PREVIEW = true;

	/** The effects the HUD preview shows while the player has none (made once; never applied to anyone). */
	private static Object @Nullable [] sampleEffects;

	/** Representative effects for the Effects preview into {@code out} (fixed times, never ticking); returns how many. */
	public static int sampleEffects(Object[] out) {
		Object[] samples = sampleEffects;
		if (samples == null) {
			samples = new Object[] {new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SPEED, 95 * 20, 1),
				new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.STRENGTH, 48 * 20, 0),
				new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE, 170 * 20, 0),
				new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.WEAKNESS, 26 * 20, 0)};
			sampleEffects = samples;
		}
		int n = Math.min(out.length, samples.length);
		System.arraycopy(samples, 0, out, 0, n);
		return n;
	}
	/** The keyboard key type (26.3 keys keyboard keys by SDL scancode). */
	public static final InputConstants.Type KEYBOARD = InputConstants.Type.KEYBOARD;
	/** The GPU pipeline type's internal name, for mixin descriptors (annotation values may use this constant). */
	public static final String RENDER_PIPELINE = "com/mojang/renderpearl/api/pipeline/RenderPipeline";
	/** The HUD's class: its internal name (for descriptors) and its name (for a mixin's targets). */
	public static final String HUD = "net/minecraft/client/gui/Hud";
	public static final String HUD_CLASS = "net.minecraft.client.gui.Hud";
	/** The class whose setScreen every screen passes through. */
	public static final String SCREENS_CLASS = "net.minecraft.client.gui.Gui";
	/** The class and method that extract the world for a frame. */
	public static final String LEVEL_EXTRACTOR_CLASS = "net.minecraft.client.renderer.extract.LevelExtractor";
	public static final String EXTRACT_LEVEL = "extract";
	/** LevelRenderer's method that draws the world and fetches the entity outline effect. */
	public static final String LEVEL_RENDER = "render";
	/** The pause menu's Disconnect button action. */
	public static final String PAUSE_DISCONNECT = "lambda$createPauseMenu$9";
	/** The call whose answer decides whether the player list shows heads. */
	public static final String TAB_HEADS = "Lnet/minecraft/client/multiplayer/ClientPacketListener;onlineMode()Z";
	/** LivingEntity's swing-duration method, for Animations' mixin. */
	public static final String SWING_DURATION = "getModifiedSwingDuration";
	/** Glint's tooltips: the call an item tooltip is set up with (26.3 adds a flag), the screens' tooltip method and the background's. */
	public static final String TOOLTIP_CALL = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;setTooltipForNextFrame(Lnet/minecraft/client/gui/Font;Ljava/util/List;Ljava/util/Optional;IILnet/minecraft/resources/Identifier;Z)V";
	public static final String CONTAINER_TOOLTIP = "extractTooltip";
	public static final String TOOLTIP_BACKGROUND = "extractTooltipBackground";
	/** Whether this Minecraft builds generated item models with gaps (1.21.10; 1.21.11 rebuilt them): Model Gap Fix's work. */
	public static final boolean ITEM_MODEL_GAPS = false;
	/** Whether this Minecraft has an offhand (1.9 and later), and the items Armor's slots look for that 1.8.9 lacks: shields, tridents, maces. */
	public static final boolean OFFHAND = true;
	/** Whether Flint's even frame pacing (FramePacer) replaces this Minecraft's frame cap wait (1.21.11 and older wait on whole milliseconds). */
	public static final boolean FRAME_PACER = false;
	/** Whether Armor's empty slots can show the outline of what goes there (Minecraft's container/slot sprites, 1.21.2 and later). */
	public static final boolean SLOT_OUTLINES = true;
	/** Chat Heads: ChatListener's delayed show of a disguised chat message, glyph text's sprite draw, a head's log text, the suggestions' draw. */
	public static final String DISGUISED_SHOW = "lambda$handleDisguisedChatMessage$0";
	public static final String TEXT_SPRITE = "Lnet/minecraft/client/gui/font/PlainTextRenderable;renderSprite(Lorg/joml/Matrix4fc;Lcom/mojang/blaze3d/vertex/VertexConsumer;IFFFI)V";
	public static final String SPRITE_FALLBACK = "defaultFallback";
	public static final String SUGGESTIONS_DRAW = "extractRenderState";

	/** Whether ChatListener.handleSystemMessage's flag means the server sent it (26.x) rather than an action-bar message (1.21.x). */
	public static boolean systemFromServer(boolean flag) {
		return flag;
	}
	/** Zoom's relative view bobbing: where the camera reads the walking bob (26.x: the camera's render state). */
	public static final String ZOOM_BOB_CLASS = "net.minecraft.client.Camera";
	public static final String ZOOM_BOB_METHOD = "extractRenderState";
	/** Hurt Cam: the call that makes each of bobHurt's turns (26.3 turns the pose stack itself), and its angle argument. */
	public static final String HURT_TURN = "Lcom/mojang/blaze3d/vertex/PoseStack;rotateDegrees(Lcom/mojang/math/Axis;F)V";
	public static final int HURT_TURN_ANGLE = 1;
	/** WeatherEffectRenderer's method that lays out the rain and snow columns, for Weather Changer's mixin. */
	public static final String WEATHER_INSTANCES = "prepareInstances";
	/** F3's post-effect line (its id spelled out on a newer Minecraft without the constant, so the rest of this class still loads). */
	public static final Identifier DEBUG_POST_EFFECTS = debugPostEffects();
	private static @Nullable ByteBuffer keyboardState;

	private McCompat() {
	}

	private static Identifier debugPostEffects() {
		try {
			return DebugScreenEntries.POST_EFFECTS.identifier();
		} catch (LinkageError e) {
			return Identifier.withDefaultNamespace("post_effects");
		}
	}

	/** Minecraft's HUD. */
	public static Hud hud() {
		return Minecraft.getInstance().gui.hud;
	}

	public static Camera mainCamera() {
		return Minecraft.getInstance().gameRenderer.mainCamera();
	}

	/** The camera as this frame's level rendering sees it: projection, view rotation and position. */
	public static CameraRenderState cameraState() {
		return Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
	}

	public static RenderTarget mainRenderTarget() {
		return Minecraft.getInstance().gameRenderer.mainRenderTarget();
	}

	/** A team's colour as RGB, or {@code fallback} when it has none. */
	public static int teamRgb(PlayerTeam team, int fallback) {
		return team.getColor().map(TeamColor::rgb).orElse(fallback);
	}

	/** The sidebar slot a team's colour shows, or null when the team has no colour. */
	public static @Nullable DisplaySlot teamSidebar(PlayerTeam team) {
		return team.getColor().map(TeamColor::displaySlot).orElse(null);
	}

	public static Identifier mobEffectSprite(Holder<MobEffect> effect) {
		return Hud.getMobEffectSprite(effect);
	}

	public static EntityType<?> playerType() {
		return EntityTypes.PLAYER;
	}

	public static EntityType<?> zombieType() {
		return EntityTypes.ZOMBIE;
	}

	/** A nametag-style text at {@code at} ({@code distanceSq} is for versions that order tags by it). */
	public static void submitNameTag(SubmitNodeCollector collector, PoseStack pose, Vec3 at, int y, net.minecraft.network.chat.Component text,
		boolean seeThrough, int light, double distanceSq, CameraRenderState camera) {
		collector.submitNameTag(pose, at, y, text, seeThrough, light, camera);
	}

	/** Uploads rows [top, bottom) of {@code pixels} to {@code texture}: whole rows sit together in memory, so it's one write. */
	public static void writeRows(GpuTexture texture, NativeImage pixels, int top, int bottom) {
		int rowBytes = pixels.getWidth() * pixels.format().components();
		ByteBuffer rows = pixels.getPixelBytes().slice(top * rowBytes, (bottom - top) * rowBytes);
		RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, rows, 0, 0, 0, top, pixels.getWidth(), bottom - top);
	}

	/**
	 * A texture of {@code levels} mip levels ({@code width × height} at the top), sampled as the block atlas is (nearest, with
	 * mipmaps: sharp up close, no sparkle far away), for {@code platform/Texture.uploadMipmapped}; null where this line can't.
	 * 26.4 has no AbstractTexture: a cape texture is the texture manager's own kind of handle, {@code TextureResources} (texture,
	 * view and sampler), registered with {@link #registerTexture}.
	 */
	public static net.minecraft.client.renderer.texture.TextureResources mipTexture(String label, int width, int height, int levels) {
		return mipTexture(label, width, height, levels, false);
	}

	/**
	 * {@link #mipTexture(String, int, int, int)} sampled smoothly up close when {@code smooth} (HD art, {@code CapeSampling}: linear
	 * magnification), else as crisp squares (pixel art: nearest). Far away both are trilinear with anisotropic filtering.
	 */
	public static net.minecraft.client.renderer.texture.TextureResources mipTexture(String label, int width, int height, int levels, boolean smooth) {
		var device = RenderSystem.getDevice();
		GpuTexture texture = device.createTexture(label, GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
			com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM, width, height, 1, levels);
		return new net.minecraft.client.renderer.texture.TextureResources(texture, device.createTextureView(texture), capeSampler(smooth));
	}

	/**
	 * Registers {@code texture} (a {@link #mipTexture} or any handle Flint made) under {@code id} with Minecraft's texture manager,
	 * replacing what was there: 26.4's manager takes a provider per id, and an external one hands out Flint's own handle.
	 */
	public static void registerTexture(Identifier id, net.minecraft.client.renderer.texture.TextureHandle texture) {
		Minecraft.getInstance().getTextureManager().registerProvider(id, new net.minecraft.client.renderer.texture.ExternalTextureProvider(texture,
			(at, dir) -> {
			}));
	}

	/** Writes all of {@code image} to ({@code x}, {@code y}) of mip level {@code level} of {@code texture}: one write. */
	private static void writeWhole(GpuTexture texture, NativeImage image, int level, int x, int y) {
		RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, image.getPixelBytes(), level, 0, x, y, image.getWidth(),
			image.getHeight());
	}

	/** Writes {@code image} into mip level {@code level} of a {@link #mipTexture} at ({@code x}, {@code y}). Render thread. */
	public static void writeMip(net.minecraft.client.renderer.texture.TextureResources texture, NativeImage image, int level, int x, int y) {
		writeWhole(texture.texture(), image, level, x, y);
	}

	/**
	 * Whether {@link #copyMip} copies into {@code into} (a cape texture, {@link #mipTexture}): only on the OpenGL backend with
	 * glCopyImageSubData (OpenGL 4.3 or ARB_copy_image). Another backend (Vulkan) or GPU: false, and frames are written as before;
	 * no GL call is made off OpenGL (the texture's type is checked first).
	 */
	public static boolean canCopyMips(net.minecraft.client.renderer.texture.TextureResources into) {
		return com.flintclient.client.control.fx.GlHandles.isGlTexture(into.texture()) && org.lwjgl.opengl.GL.getCapabilities().glCopyImageSubData != 0L;
	}

	/**
	 * Copies {@code width × height} at the top left of {@code level} from one cape texture ({@link #mipTexture}) to the same place in
	 * another, on the GPU (an animated cape's frame: nothing uploaded from the render thread). Between frames.
	 */
	public static void copyMip(net.minecraft.client.renderer.texture.TextureResources from, net.minecraft.client.renderer.texture.TextureResources into,
		int level, int width, int height) {
		if (com.flintclient.client.control.fx.GlHandles.isGlTexture(from.texture()) && com.flintclient.client.control.fx.GlHandles.isGlTexture(into.texture())
			&& org.lwjgl.opengl.GL.getCapabilities().glCopyImageSubData != 0L) {
			// OpenGL: one GPU-side copy (the device's own copy goes through a framebuffer and cost ~1 ms of the render thread each).
			org.lwjgl.opengl.GL43C.glCopyImageSubData(com.flintclient.client.control.fx.GlHandles.textureId(from.texture()), org.lwjgl.opengl.GL11C.GL_TEXTURE_2D,
				level, 0, 0, 0, com.flintclient.client.control.fx.GlHandles.textureId(into.texture()), org.lwjgl.opengl.GL11C.GL_TEXTURE_2D, level, 0, 0, 0,
				width, height, 1);
			return;
		}
		RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(from.texture(), into.texture(), level, 0, 0, 0, 0, width, height);
	}

	/** The most anisotropic samples a cape texture takes (the GPU's own limit, if lower). */
	private static final int CAPE_ANISOTROPY = 8;
	private static com.mojang.renderpearl.api.textures.@Nullable GpuSampler capeSampler;
	private static com.mojang.renderpearl.api.textures.@Nullable GpuSampler capeSmoothSampler;

	/**
	 * HD art's own sampler (made here, never Minecraft's shared ones): its level of detail biased {@value #CAPE_LOD_BIAS}, so a
	 * painted cape seen from a few blocks keeps its fine lines (the box-filtered smaller levels alone softened them), the
	 * anisotropic filtering and blended levels keeping it from shimmering. OpenGL only; another backend keeps the sampler as made.
	 */
	private static void sharpen(com.mojang.renderpearl.api.textures.GpuSampler sampler) {
		int id = com.flintclient.client.control.fx.GlHandles.samplerId(sampler);
		if (id != 0) {
			org.lwjgl.opengl.GL33C.glSamplerParameterf(id, 0x8501, CAPE_LOD_BIAS);
		}
	}

	/** HD art's level-of-detail bias (OpenGL's GL_TEXTURE_LOD_BIAS): half a level sharper. */
	static final float CAPE_LOD_BIAS = -0.5F;

	/**
	 * How a cape's mipmapped texture is sampled ({@code smooth}: HD art, linear up close and {@link #sharpen}ed): nearest up close (every texel of an HD cape a crisp square), and further away
	 * trilinear with anisotropic filtering. A cape is mostly seen at a slant (from behind and to the side, flapping), where a
	 * plain mip level is picked for the steepest direction and the whole cape went soft; anisotropic filtering keeps it sharp
	 * along the slant, and blending the levels keeps it from sparkling. One sampler for every cape, made once; a GPU without
	 * anisotropic filtering gets the block atlas's sampler, as before.
	 */
	private static com.mojang.renderpearl.api.textures.GpuSampler capeSampler(boolean smooth) {
		var made = smooth ? capeSmoothSampler : capeSampler;
		FilterMode mag = smooth ? FilterMode.LINEAR : FilterMode.NEAREST;
		if (made == null) {
			try {
				var device = RenderSystem.getDevice();
				int anisotropy = Math.min(CAPE_ANISOTROPY, device.getDeviceInfo().limits().maxAnisotropy());
				if (anisotropy > 1) {
					// HD art: half a level sharper, made so on Vulkan (its samplers take a bias only when made, SamplerBias); OpenGL
					// sets it after (sharpen).
					final int aniso = anisotropy;
					made = com.flintclient.client.control.fx.SamplerBias.with(smooth && !com.flintclient.client.control.feature.StoreCapes.QA_108 ? CAPE_LOD_BIAS : 0F,
						() -> device.createSampler(com.mojang.renderpearl.api.textures.AddressMode.CLAMP_TO_EDGE, com.mojang.renderpearl.api.textures.AddressMode.CLAMP_TO_EDGE,
						FilterMode.LINEAR, mag, aniso, java.util.OptionalDouble.empty()));
					if (smooth) {
						sharpen(made);
					}
				} else {
					made = RenderSystem.getSamplerCache().getClampToEdge(mag, true);
				}
			} catch (RuntimeException | LinkageError e) {
				made = RenderSystem.getSamplerCache().getClampToEdge(mag, true);
			}
			if (smooth) {
				capeSmoothSampler = made;
			} else {
				capeSampler = made;
			}
		}
		return made;
	}

	/**
	 * Uploads all of {@code image} to ({@code x}, {@code y}) of {@code texture}: one write of that rectangle only (an animated
	 * cape's frame). Between frames, never inside a render pass.
	 */
	public static void writeImage(net.minecraft.client.renderer.texture.TextureResources texture, NativeImage image, int x, int y) {
		writeWhole(texture.texture(), image, 0, x, y);
	}

	/** Opens Minecraft's friends list over {@code parent} (after its online-options check). */
	public static void openFriends(Minecraft minecraft, Screen parent) {
		OnlineOptionsScreen.confirmFriendsListEnabled(minecraft, () -> minecraft.gui.setScreen(new FriendsOverlayScreen(minecraft, parent)), parent);
	}

	/** How many friend requests are waiting (0 while the friends list is off). */
	public static int friendRequests(Minecraft minecraft) {
		var social = minecraft.getPlayerSocialManager();
		return social.isFriendListEnabled() ? social.getIncomingRequests().size() : 0;
	}

	/**
	 * Whether the keyboard key with this code is held, as {@code InputConstants.isKeyDown} answers. That method asks SDL
	 * for its key state array on every call, and LWJGL wraps the answer in new buffer objects each time; SDL's array is a
	 * fixed internal one that lives as long as the program, so this asks once and keeps the view, and per-frame reads
	 * allocate nothing.
	 */
	public static boolean keyDown(int scancode) {
		ByteBuffer state = keyboardState;
		if (state == null) {
			state = SDLKeyboard.SDL_GetKeyboardState();
			if (state == null) {
				return false;
			}
			keyboardState = state;
		}
		return scancode >= 0 && scancode < state.capacity() && state.get(scancode) != 0;
	}

	/** The character a key types as a shortcut (layout-aware): 'Z' for Ctrl+Z. */
	public static int shortcutKey(KeyEvent event) {
		return event.shortcutKey();
	}

	/** Opens a file or folder the way the system does (its file browser, its image viewer). */
	public static void openPath(Path path) {
		Blaze3D.openPath(path);
	}

	/** Opens a web address in the system's browser, from the game (which is in front, so the browser comes forward). */
	public static void openUri(String uri) {
		Blaze3D.openUri(java.net.URI.create(uri));
	}

	/** Minecraft's Options screen, returning to {@code parent}. */
	public static Screen optionsScreen(Screen parent, Options options) {
		return new OptionsScreen(parent, options);
	}

	/** A linear, clamp-to-edge sampler, for a texture's {@code sampler} field (its type is the version's own). */
	@SuppressWarnings("unchecked")
	public static <T> T linearClampSampler() {
		return (T) RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
	}

	/** A linear, repeating sampler, for a texture's {@code sampler} field. */
	@SuppressWarnings("unchecked")
	public static <T> T linearRepeatSampler() {
		return (T) RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR);
	}

	public static void rotate(PoseStack pose, Axis axis, float radians) {
		pose.rotate(axis, radians);
	}

	public static void rotateDegrees(PoseStack pose, Axis axis, float degrees) {
		pose.rotateDegrees(axis, degrees);
	}

	public static void rotate(PoseStack pose, Quaternionfc rotation) {
		pose.rotate(rotation);
	}

	/** A bundle's items, as copies. */
	public static Stream<ItemStack> bundleItems(BundleContents bundle) {
		return bundle.itemCopies();
	}

	/** A container's slots, as copies (empty slots included). */
	public static Stream<ItemStack> containerItems(ItemContainerContents contents) {
		return contents.itemCopies();
	}

	/** A pack's pack.png, read, or null when it has none. */
	public static @Nullable NativeImage packIcon(Pack pack) throws Exception {
		try (PackMetadataResources resources = pack.openMetadata()) {
			IoSupplier<InputStream> png = resources.getRootResource("pack.png");
			if (png == null) {
				return null;
			}
			try (InputStream in = png.get()) {
				return NativeImage.read(in);
			}
		}
	}

	public static AdvancementTree advancementTree(ClientAdvancements advancements) {
		return advancements.tree();
	}

	public static Map<AdvancementHolder, AdvancementProgress> advancementProgress(ClientAdvancements advancements) {
		return advancements.progress();
	}

	public static net.minecraft.network.chat.Component title(DisplayInfo display) {
		return display.title();
	}

	public static net.minecraft.network.chat.Component description(DisplayInfo display) {
		return display.description();
	}

	public static ItemStackTemplate icon(DisplayInfo display) {
		return display.icon();
	}

	public static boolean hidden(DisplayInfo display) {
		return display.hidden();
	}

	public static AdvancementType type(DisplayInfo display) {
		return display.type();
	}

	/**
	 * The maps: the texture a block shows from above (its model's top face, else any face, else its particle texture), as the
	 * sprite's name; {@code tinted[0]} says whether that face takes a tint (grass, leaves, water). Null when it has none.
	 */
	public static @Nullable Identifier mapSprite(net.minecraft.world.level.block.state.BlockState state, boolean[] tinted) {
		var model = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(state);
		java.util.List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> parts = new java.util.ArrayList<>();
		model.collectParts(net.minecraft.util.RandomSource.create(42L), parts);
		net.minecraft.client.resources.model.geometry.BakedQuad any = null;
		for (var part : parts) {
			for (var quad : part.getQuads(net.minecraft.core.Direction.UP)) {
				tinted[0] = quad.materialInfo().isTinted();
				return quad.materialInfo().sprite().contents().name();
			}
			for (var quad : part.getQuads(null)) {
				if (quad.direction() == net.minecraft.core.Direction.UP) {
					tinted[0] = quad.materialInfo().isTinted();
					return quad.materialInfo().sprite().contents().name();
				}
				if (any == null) {
					any = quad;
				}
			}
		}
		if (any != null) {
			tinted[0] = any.materialInfo().isTinted();
			return any.materialInfo().sprite().contents().name();
		}
		tinted[0] = false;
		var particle = model.particleMaterial();
		return particle == null ? null : particle.sprite().contents().name();
	}

	/** The maps: the tint Minecraft gives a block where it stands (grass, foliage and water by biome), or -1 for none. */
	public static int mapTint(net.minecraft.world.level.block.state.BlockState state, net.minecraft.client.multiplayer.ClientLevel level,
		net.minecraft.core.BlockPos pos) {
		var source = Minecraft.getInstance().getBlockColors().getTintSource(state, 0);
		return source == null ? -1 : source.colorInWorld(state, level, pos);
	}

	/** A model drawn again in one tint (no outline). */
	public static <S> void submitTinted(SubmitNodeCollector collector, Model<? super S> model, S state, PoseStack pose, RenderType type, int light,
		int overlay, int tint) {
		collector.submitModel(model, state, pose, type, light, overlay, tint, null, 0);
	}

	/**
	 * The cape-derived elytra (control/platform/Mc263CapeElytra): the elytra model with the cape texture in Minecraft's own
	 * elytra pass (armorCutoutNoCull: cut out, both sides), then the glint pass when the elytra is enchanted (trimmedArmorGlint), as the elytra layer orders its own.
	 */
	public static <S> void submitCapeWings(SubmitNodeCollector collector, Model<? super S> model, S state, PoseStack pose, Identifier texture,
		int light, int outline, boolean foil) {
		collector.order(0).submitModel(model, state, pose, net.minecraft.client.renderer.rendertype.RenderTypes.armorCutoutNoCull(texture), light,
			net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, -1, null, outline);
		if (foil) {
			collector.order(1).submitModel(model, state, pose, net.minecraft.client.renderer.rendertype.RenderTypes.trimmedArmorGlint(), light,
				net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, -1, null, 0);
		}
	}

	// ---------- Custom F3 (BetterF3): what its lines read that each version keeps elsewhere ----------

	/** "C: rendered/total (s) D: view distance, …", as the debug screen's chunk line gives it (null without a world). */
	public static @Nullable String f3SectionStats() {
		// 26.4's debug screen takes facts by name; spelled out again the way 26.3's line read (what Custom F3 parses).
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null) {
			return null;
		}
		java.util.Map<String, String> facts = new java.util.HashMap<>();
		try {
			mc.levelExtractor.sectionStatistics((name, fill) -> {
				net.minecraft.client.gui.components.debug.DebugFact fact = new net.minecraft.client.gui.components.debug.DebugFact();
				fill.accept(fact);
				facts.put(name, fact.result().getString());
			});
		} catch (RuntimeException e) {
			return null;
		}
		long[] sections = numbers(facts.get("Chunk Sections"), 2);
		long[] distance = numbers(facts.get("View Distance"), 1);
		return String.format(java.util.Locale.ROOT, "C: %d/%d %sD: %d, pC: %s, aB: %s", sections[0], sections[1], mc.smartCull ? "(s) " : "", distance[0],
			facts.getOrDefault("Queued", "0"), facts.getOrDefault("Avail Buffers", "0"));
	}

	/** The first {@code count} whole numbers in {@code text} (0 for each missing). */
	private static long[] numbers(@Nullable String text, int count) {
		long[] out = new long[count];
		if (text == null) {
			return out;
		}
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+").matcher(text);
		for (int i = 0; i < count && m.find(); i++) {
			try {
				out[i] = Long.parseLong(m.group());
			} catch (NumberFormatException e) {
				out[i] = 0;
			}
		}
		return out;
	}

	/** "E: rendered/total, SD: …", as the debug screen's entity line gives it (null without a world). */
	public static @Nullable String f3EntityStats() {
		Minecraft mc = Minecraft.getInstance();
		var level = mc.level;
		if (level == null) {
			return null;
		}
		return "E: " + mc.levelExtractor.getRenderedEntityCount() + "/" + level.getEntityCount() + ", SD: " + level.getServerSimulationDistance();
	}

	/** Chunk sections waiting to be compiled, waiting to go to the GPU, and free buffers; null without a world. */
	public static int @Nullable [] f3SectionQueues() {
		net.minecraft.client.renderer.chunk.SectionRenderDispatcher dispatcher = Minecraft.getInstance().levelRenderer.sectionRenderDispatcher();
		if (dispatcher == null) {
			return null;
		}
		return new int[] {dispatcher.getCompileQueueSize(), dispatcher.getCompileQueueSize(), dispatcher.getFreeBufferCount()};
	}

	/** The sound engine's "Sounds: playing/max + playing/max" line. */
	public static String f3SoundStats() {
		// 26.4 fills a debug fact; its numbers spelled out as 26.3's line read (what Custom F3 parses).
		net.minecraft.client.gui.components.debug.DebugFact fact = new net.minecraft.client.gui.components.debug.DebugFact();
		Minecraft.getInstance().getSoundManager().fillChannelDebug(fact);
		long[] n = numbers(fact.result().getString(), 4);
		return "Sounds: " + n[0] + "/" + n[1] + " + " + n[2] + "/" + n[3];
	}

	/** The post effects (shaders) applied now, comma separated, or "". */
	public static String f3PostEffects() {
		java.util.List<Identifier> effects = Minecraft.getInstance().gameRenderer.getAppliedPostEffects();
		return effects.stream().map(Identifier::toString).collect(java.util.stream.Collectors.joining(", "));
	}

	/** The graphics preset, named as BetterF3 names it ("FANCY", "CUSTOM"). */
	public static String f3Graphics() {
		return org.apache.commons.lang3.StringUtils.capitalize(Minecraft.getInstance().options.graphicsPreset().get().toString());
	}

	/** Minecraft's graphics option (the preset: Fast, Fancy, Fabulous, Custom), for the menu's Graphics tab. */
	public static net.minecraft.client.OptionInstance<?> graphicsOption() {
		return Minecraft.getInstance().options.graphicsPreset();
	}

	/** The texture filtering options as one number (a change needs a texture reload, as mipmaps do). */
	public static int textureFiltering() {
		net.minecraft.client.Options options = Minecraft.getInstance().options;
		return options.maxAnisotropyBit().get() * 31 + options.textureFiltering().get().ordinal();
	}

	/** The overworld clock: day ticks and days played come from it. */
	public static long f3Clock(net.minecraft.world.level.Level level) {
		return level.getOverworldClockTime();
	}

	/** How bright the moon is over {@code pos} (local difficulty grows with it). */
	public static float f3MoonBrightness(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos) {
		net.minecraft.world.level.MoonPhase phase = level.environmentAttributes().getValue(net.minecraft.world.attribute.EnvironmentAttributes.MOON_PHASE, pos);
		return net.minecraft.world.level.dimension.DimensionType.MOON_BRIGHTNESS_PER_PHASE[phase.index()];
	}

	/** The graphics card: name, vendor, graphics API and driver. */
	public static String[] f3Gpu() {
		com.mojang.renderpearl.api.device.DeviceInfo info = RenderSystem.getDevice().getDeviceInfo();
		return new String[] {info.name(), info.vendorName(), info.backendName(), info.driverInfo()};
	}

	public static String f3Cpu() {
		return net.minecraft.client.gui.components.debug.DebugEntrySystemSpecs.getCpuInfo();
	}

	/** The width the debug screen lays its columns out in (its own GUI scale may be smaller than the game's). */
	public static int f3Width(net.minecraft.client.gui.GuiGraphicsExtractor graphics) {
		Minecraft minecraft = Minecraft.getInstance();
		com.mojang.blaze3d.platform.Window window = minecraft.getWindow();
		int standard = window.getGuiScale();
		int scale = minecraft.options.debugGuiScale().get();
		if (scale == -1) {
			scale = standard;
		} else if (scale == 0) {
			scale = window.calculateScale(0, minecraft.isEnforceUnicode()) / 2;
		} else {
			scale = window.calculateScale(scale, minecraft.isEnforceUnicode());
		}
		return scale < standard && scale > 0 ? window.getWidth() / scale : graphics.guiWidth();
	}

	// ---------- Saturation, No Chat Reports ----------

	/** Natural health regeneration in a world you host (its game rule). */
	public static boolean naturalRegeneration(net.minecraft.server.level.ServerLevel level) {
		return level.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.NATURAL_HEALTH_REGENERATION);
	}

	/** Whether the server you're on runs in online mode (its login packet says). */
	public static boolean onlineMode(net.minecraft.client.multiplayer.ClientPacketListener listener) {
		return listener.onlineMode();
	}

	/** A chat packet's signature when it has none (an empty Optional here). */
	public static @Nullable Object noSignature() {
		return java.util.Optional.empty();
	}

	/** A player chat packet's unsigned (server-decorated) content, or null. */
	public static net.minecraft.network.chat.@Nullable Component unsignedContent(net.minecraft.network.protocol.game.ClientboundPlayerChatPacket packet) {
		return packet.unsignedContent().orElse(null);
	}

	/** authlib's user API service, whose telemetry sessions No Chat Reports switches off. */
	public static final String USER_API_SERVICE_CLASS = "com.mojang.authlib.services.MinecraftServicesUserApiService";

	// ---------- Animations (Not Enough Animations) ----------

	/** Whether {@code entity} is swinging an arm. */
	public static boolean swinging(net.minecraft.world.entity.LivingEntity entity) {
		return entity.isSwinging();
	}

	/** The hand {@code entity} swings (the main hand when it isn't swinging). */
	public static net.minecraft.world.InteractionHand swingHand(net.minecraft.world.entity.LivingEntity entity) {
		net.minecraft.world.entity.LivingEntity.SwingDescription swing = entity.getCurrentSwing();
		return swing == null ? net.minecraft.world.InteractionHand.MAIN_HAND : swing.hand();
	}

	/** How far through its attack swing a player's render state is (0 to 1). */
	public static float attackTime(net.minecraft.client.renderer.entity.state.AvatarRenderState state) {
		return state.swingAnimation;
	}

	/** Whether an item is used as a spear (it then takes the spear pose). */
	public static boolean spearUse(net.minecraft.world.item.ItemUseAnimation use) {
		return use == net.minecraft.world.item.ItemUseAnimation.SPEAR;
	}

	/** The spear pose for a spear in use, else null. */
	public static net.minecraft.client.model.HumanoidModel.@Nullable ArmPose spearPose(net.minecraft.world.item.ItemUseAnimation use) {
		return use == net.minecraft.world.item.ItemUseAnimation.SPEAR ? net.minecraft.client.model.HumanoidModel.ArmPose.SPEAR : null;
	}

	/** Whether an arm pose is the spear's. */
	public static boolean spearArmPose(net.minecraft.client.model.HumanoidModel.ArmPose pose) {
		return pose == net.minecraft.client.model.HumanoidModel.ArmPose.SPEAR;
	}

	/** Submits a block's model at the pose (a held lantern). */
	public static void submitBlock(PoseStack pose, SubmitNodeCollector collector, net.minecraft.world.level.block.state.BlockState state, int light) {
		Minecraft minecraft = Minecraft.getInstance();
		if (blockModels == null || blockModelsFor != minecraft.getModelManager()) {
			blockModelsFor = minecraft.getModelManager();
			blockModels = new net.minecraft.client.renderer.block.BlockModelResolver(blockModelsFor);
		}
		net.minecraft.client.renderer.block.BlockModelRenderState render = new net.minecraft.client.renderer.block.BlockModelRenderState();
		blockModels.update(render, state, net.minecraft.client.renderer.block.model.BlockDisplayContext.create());
		render.submit(pose, collector, light, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, 0);
	}

	private static net.minecraft.client.renderer.block.@Nullable BlockModelResolver blockModels;
	private static net.minecraft.client.resources.model.@Nullable ModelManager blockModelsFor;

	// ---------- switching accounts (module.account.SessionSwitch) ----------

	/** Minecraft's signed-in user for a session from Flint. */
	public static net.minecraft.client.User newUser(String name, java.util.UUID id, String token, java.util.Optional<String> xuid,
		java.util.Optional<String> clientId) {
		return new net.minecraft.client.User(name, id, token, xuid, clientId);
	}

	/** Minecraft's services, as it finds them at start-up (online, or offline for an account without a sign-in). */
	private static com.mojang.authlib.services.MinecraftServicesDiscoveryService discovery(Minecraft minecraft, boolean offline) {
		return com.mojang.authlib.services.MinecraftServicesDiscoveryService.create(minecraft.getProxy(), !offline,
			net.minecraft.SharedConstants.getCurrentVersion().id());
	}

	/** The user API service for a token, as Minecraft makes it at start-up. */
	public static com.mojang.authlib.minecraft.UserApiService userApiService(Minecraft minecraft, String token) throws Exception {
		return discovery(minecraft, false).createUserApiService(token);
	}

	/** The account's profile (name, skin), fetched as Minecraft does at start-up; null when the services don't know it. */
	public static com.mojang.authlib.@Nullable GameProfile fetchProfile(Minecraft minecraft, java.util.UUID id) {
		var result = minecraft.services().sessionService().fetchProfile(id, true);
		return result == null ? null : result.profile();
	}

	/** Minecraft's profile lookup for the signed-in user, as it starts it at start-up. */
	public static java.util.concurrent.CompletableFuture<?> profileFuture(Minecraft minecraft, java.util.UUID id, boolean offline) {
		return offline ? java.util.concurrent.CompletableFuture.completedFuture(null)
			: java.util.concurrent.CompletableFuture.supplyAsync(() -> minecraft.services().sessionService().fetchProfile(id, true),
				net.minecraft.util.Util.nonCriticalIoPool());
	}

	/**
	 * The friends list and social manager for the new user: the old account goes offline for its friends and its friend list
	 * updates stop; the new ones start as Minecraft starts them.
	 */
	public static void replaceSocial(Minecraft minecraft, com.mojang.authlib.minecraft.UserApiService api, String token, boolean offline) {
		var accessor = (com.flintclient.client.mixin.bridge.MinecraftFriendsAccessor) minecraft;
		try {
			minecraft.getPlayerSocialManager().getPresenceHandler().sendOfflinePresence();
		} catch (RuntimeException ignored) {
			// The old account's presence just times out on Mojang's side.
		}
		accessor.flint$friendListUpdates().close();
		var friends = discovery(minecraft, offline).createFriendsService(token);
		var updates = new net.minecraft.client.gui.screens.social.RemoteFriendListUpdateHandler(friends, minecraft);
		accessor.flint$setFriendListUpdates(updates);
		var social = new net.minecraft.client.gui.screens.social.PlayerSocialManager(minecraft, api, friends, updates);
		((com.flintclient.client.mixin.MinecraftSessionAccessor) minecraft).flint$setPlayerSocialManager(social);
		if (social.isFriendListEnabled()) {
			updates.start();
		}
	}

	/** A Realms client for the signed-in user (Minecraft keeps one per run; the old user's is dropped first). */
	public static com.mojang.realmsclient.client.RealmsClient realmsClient(Minecraft minecraft) {
		com.flintclient.client.module.account.SessionSwitch.forgetRealmsClient();
		return com.mojang.realmsclient.client.RealmsClient.getOrCreate(minecraft);
	}

	// ---------- Flint's main menu: other mods' title-screen buttons, the Discord card's player ----------

	/** Lays {@code screen} out at {@code width} × {@code height} GUI units without showing it (its init, and other mods' hooks on it). */
	public static void initScreen(Screen screen, int width, int height) {
		screen.init(width, height);
	}


	/** Runs {@code draw} with {@code graphics} handing out ({@code mouseX}, {@code mouseY}) as the pointer (26.4 widgets read it there). */
	private static void withMouse(Object graphics, int mouseX, int mouseY, Runnable draw) {
		com.flintclient.client.mixin.feature.GuiMouseAccessor mouse = (com.flintclient.client.mixin.feature.GuiMouseAccessor) graphics;
		int x = mouse.flint$mouseX();
		int y = mouse.flint$mouseY();
		mouse.flint$setMouseX(mouseX);
		mouse.flint$setMouseY(mouseY);
		try {
			draw.run();
		} finally {
			mouse.flint$setMouseX(x);
			mouse.flint$setMouseY(y);
		}
	}
	/**
	 * Another mod's widget drawn by itself (its own look, hover and tooltip) with its top left at ({@code x}, {@code y}) and
	 * {@code scale} times its size, in the screen's GUI units; {@code mouseX}/{@code mouseY} are already in the widget's own units.
	 */
	public static void drawWidgetAt(Object widget, Object graphics, float x, float y, float scale, int mouseX, int mouseY, float partialTick) {
		net.minecraft.client.gui.components.AbstractWidget w = (net.minecraft.client.gui.components.AbstractWidget) widget;
		int[] box = widgetBox(widget);
		var pose = ((net.minecraft.client.gui.GuiGraphicsExtractor) graphics).pose();
		// Its tooltip by the real pointer, not where it sat on the hidden menu (GuestTooltip).
		float dx = x + (mouseX - box[0]) * scale - mouseX;
		float dy = y + (mouseY - box[1]) * scale - mouseY;
		com.flintclient.client.platform.GuestTooltip.around(graphics, dx, dy, () -> {
			pose.pushMatrix();
			pose.translate(x, y);
			pose.scale(scale, scale);
			pose.translate(-box[0], -box[1]);
			try {
				withMouse(graphics, mouseX, mouseY, () -> w.extractRenderState((net.minecraft.client.gui.GuiGraphicsExtractor) graphics));
			} finally {
				pose.popMatrix();
			}
		}, (mx, my, tooltip) -> {
			pose.pushMatrix();
			pose.translate(mx, my);
			try {
				tooltip.run();
			} finally {
				pose.popMatrix();
			}
		});
	}

	/** Another mod's screen layer (Replay Mod's recording controls) drawn by itself, moved by ({@code dx}, {@code dy}) GUI units; mouse in its own units. */
	public static void drawScreenAt(Object screen, Object graphics, float dx, float dy, float scale, int mouseX, int mouseY, float partialTick) {
		net.minecraft.client.gui.screens.Screen s = (net.minecraft.client.gui.screens.Screen) screen;
		net.minecraft.client.gui.GuiGraphicsExtractor g = (net.minecraft.client.gui.GuiGraphicsExtractor) graphics;
		var pose = g.pose();
		pose.pushMatrix();
		pose.translate(dx, dy);
		pose.scale(scale, scale);
		try {
			withMouse(g, mouseX, mouseY, () -> s.extractRenderState(g));
		} finally {
			pose.popMatrix();
		}
	}

	/** A click at ({@code x}, {@code y}) in that layer's own units; true when it took it. */
	public static boolean clickScreen(Object screen, double x, double y, int button) {
		net.minecraft.client.gui.screens.Screen s = (net.minecraft.client.gui.screens.Screen) screen;
		net.minecraft.client.input.MouseButtonEvent event = new net.minecraft.client.input.MouseButtonEvent(x, y,
			new net.minecraft.client.input.MouseButtonInfo(button, 0));
		boolean clicked = s.mouseClicked(event, false);
		s.mouseReleased(event);
		return clicked;
	}

	/** {@link #drawScreenAt} at the screen's own scale (no mod layer is hosted at another GUI scale on this line). */
	public static void drawScreenScaled(Object screen, Object graphics, double guiScale, int mouseX, int mouseY, float partialTick) {
		drawScreenAt(screen, graphics, 0, 0, 1.0F, mouseX, mouseY, partialTick);
	}

	public static boolean clickScreenScaled(Object screen, double x, double y, int button, double guiScale) {
		return clickScreen(screen, x, y, button);
	}

	/** A widget's x, y, width and height in GUI units. */
	public static int[] widgetBox(Object widget) {
		net.minecraft.client.gui.components.AbstractWidget w = (net.minecraft.client.gui.components.AbstractWidget) widget;
		return new int[] {w.getX(), w.getY(), w.getWidth(), w.getHeight()};
	}

	/** Moves a widget to ({@code x}, {@code y}) in GUI units, its size kept. */
	public static void moveWidget(Object widget, int x, int y) {
		net.minecraft.client.gui.components.AbstractWidget w = (net.minecraft.client.gui.components.AbstractWidget) widget;
		w.setPosition(x, y);
	}

	/** A left click in the middle of {@code widget} (another mod's title-screen button, pressed from Flint's menu); true when it took it. */
	public static boolean clickWidget(net.minecraft.client.gui.components.AbstractWidget widget) {
		double x = widget.getX() + widget.getWidth() / 2.0;
		double y = widget.getY() + widget.getHeight() / 2.0;
		net.minecraft.client.input.MouseButtonEvent event = new net.minecraft.client.input.MouseButtonEvent(x, y,
			new net.minecraft.client.input.MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0));
		boolean clicked = widget.mouseClicked(event, false);
		widget.mouseReleased(event);
		return clicked;
	}

	/**
	 * Draws the player the game plays as (their own skin) wearing {@code cape} as a whole 3D player in the pixel box ({@code x},
	 * {@code y}, {@code w}, {@code h}) of {@code frame}'s canvas, turned {@code yaw} degrees from facing the viewer, its cape leaning
	 * {@code capeLean} degrees: Minecraft's own player renderer (as the inventory's player), from a render state alone. False where
	 * the box is too small to draw in.
	 */
	public static boolean previewPlayer(com.flintclient.client.platform.Frame frame, com.flintclient.client.platform.Texture cape, int x, int y,
		int w, int h, float yaw, float capeLean) {
		int gui = com.flintclient.client.platform.Frame.windowGuiScale();
		// Where the box really is on the screen, in GUI units: Minecraft draws the player apart from the pose (picture in
		// picture), and a menu part drawn at another size (Menu sizes), moved or zoomed draws under a moved pose.
		int[] box = frame.screenBox(x, y, w, h);
		int x0 = box[0];
		int y0 = box[1];
		int x1 = box[2];
		int y1 = box[3];
		if (x1 - x0 < 4 || y1 - y0 < 8) {
			return false;
		}
		net.minecraft.world.entity.player.PlayerSkin own = com.flintclient.client.module.account.AccountSkin.current();
		net.minecraft.world.entity.player.PlayerSkin skin = new net.minecraft.world.entity.player.PlayerSkin(own.body(),
			new net.minecraft.core.ClientAsset.ResourceTexture(cape.id(), cape.id()), own.elytra(), own.model(), own.secure());
		net.minecraft.client.renderer.entity.state.AvatarRenderState state = new net.minecraft.client.renderer.entity.state.AvatarRenderState();
		state.skin = skin;
		state.entityType = playerType();
		state.boundingBoxWidth = 0.6F;
		state.boundingBoxHeight = 1.8F;
		state.bodyRot = 180.0F + yaw;
		state.yRot = 0.0F;
		state.xRot = 0.0F;
		state.lightCoords = 15728880;
		state.capeLean = capeLean;
		state.showCape = true;
		org.joml.Quaternionf tilt = new org.joml.Quaternionf().rotateX((float) Math.toRadians(-6.0));
		org.joml.Quaternionf rotation = new org.joml.Quaternionf().rotateZ((float) Math.PI).mul(tilt);
		// GUI units (the picture itself is placed by the box above, not by the pose).
		frame.pushPlace(0, 0, gui);
		try {
			net.minecraft.client.gui.GuiGraphicsExtractor graphics = frame.graphics();
			graphics.entity(state, (y1 - y0) / 2.1F, new org.joml.Vector3f(0.0F, 0.95F, 0.0F), rotation, tilt, x0, y0, x1, y1);
		} finally {
			frame.pop();
		}
		return true;
	}
	/**
	 * The wardrobe's player ({@code control/rshift/WardrobeScreen}): as {@link #previewPlayer}, wearing {@code skin} (a skin to
	 * try on, {@code slim} its arm model; null: the account's own) and {@code cape} (null: none), turned {@code yaw} degrees.
	 */
	public static boolean previewAvatar(com.flintclient.client.platform.Frame frame, com.flintclient.client.platform.@Nullable Texture skin,
		boolean slim, com.flintclient.client.platform.@Nullable Texture cape, int x, int y, int w, int h, float yaw, float capeLean) {
		int gui = com.flintclient.client.platform.Frame.windowGuiScale();
		// Where the box really is on the screen, in GUI units: Minecraft draws the player apart from the pose (picture in
		// picture), and a menu part drawn at another size (Menu sizes), moved or zoomed draws under a moved pose.
		int[] box = frame.screenBox(x, y, w, h);
		int x0 = box[0];
		int y0 = box[1];
		int x1 = box[2];
		int y1 = box[3];
		if (x1 - x0 < 4 || y1 - y0 < 8) {
			return false;
		}
		net.minecraft.client.renderer.entity.state.AvatarRenderState state = previewState(skin, slim, cape, yaw, capeLean);
		frame.pushPlace(0, 0, gui);
		try {
			net.minecraft.client.gui.GuiGraphicsExtractor graphics = frame.graphics();
			graphics.entity(state, (y1 - y0) / 2.1F, PREVIEW_OFFSET, PREVIEW_ROTATION, PREVIEW_TILT, x0, y0, x1, y1);
		} finally {
			frame.pop();
		}
		return true;
	}

	// The wardrobe's player, kept from frame to frame (made again only when its skin, arms or cape change): drawing it every frame
	// allocates nothing. The turn and the cape's lean are set each frame.
	private static net.minecraft.client.renderer.entity.state.@org.jspecify.annotations.Nullable AvatarRenderState previewState;
	private static net.minecraft.world.entity.player.@org.jspecify.annotations.Nullable PlayerSkin previewOwn;
	private static com.flintclient.client.platform.@org.jspecify.annotations.Nullable Texture previewSkin;
	private static com.flintclient.client.platform.@org.jspecify.annotations.Nullable Texture previewCape;
	private static boolean previewSlimArms;
	private static final org.joml.Quaternionf PREVIEW_TILT = new org.joml.Quaternionf().rotateX((float) Math.toRadians(-6.0));
	private static final org.joml.Quaternionf PREVIEW_ROTATION = new org.joml.Quaternionf().rotateZ((float) Math.PI).mul(PREVIEW_TILT);
	private static final org.joml.Vector3f PREVIEW_OFFSET = new org.joml.Vector3f(0.0F, 0.95F, 0.0F);

	private static net.minecraft.client.renderer.entity.state.AvatarRenderState previewState(com.flintclient.client.platform.@org.jspecify.annotations.Nullable Texture skin,
		boolean slim, com.flintclient.client.platform.@org.jspecify.annotations.Nullable Texture cape, float yaw, float capeLean) {
		net.minecraft.world.entity.player.PlayerSkin own = com.flintclient.client.module.account.AccountSkin.current();
		net.minecraft.client.renderer.entity.state.AvatarRenderState state = previewState;
		if (state == null || own != previewOwn || skin != previewSkin || cape != previewCape || skin != null && slim != previewSlimArms) {
			net.minecraft.core.ClientAsset.Texture body = skin == null ? own.body() : new net.minecraft.core.ClientAsset.ResourceTexture(skin.id(), skin.id());
			net.minecraft.world.entity.player.PlayerModelType model = skin == null ? own.model()
				: slim ? net.minecraft.world.entity.player.PlayerModelType.SLIM : net.minecraft.world.entity.player.PlayerModelType.WIDE;
			net.minecraft.core.ClientAsset.Texture capeAsset = cape == null ? null : new net.minecraft.core.ClientAsset.ResourceTexture(cape.id(), cape.id());
			state = new net.minecraft.client.renderer.entity.state.AvatarRenderState();
			state.skin = new net.minecraft.world.entity.player.PlayerSkin(body, capeAsset, own.elytra(), model, own.secure());
			state.entityType = playerType();
			state.boundingBoxWidth = 0.6F;
			state.boundingBoxHeight = 1.8F;
			state.yRot = 0.0F;
			state.xRot = 0.0F;
			state.lightCoords = 15728880;
			state.showCape = cape != null;
			previewState = state;
			previewOwn = own;
			previewSkin = skin;
			previewCape = cape;
			previewSlimArms = slim;
		}
		state.bodyRot = 180.0F + yaw;
		state.capeLean = capeLean;
		return state;
	}

	/**
	 * The wardrobe's Apply: {@code skin} (a 64 × 64 texture) on the player's own model at once, first and third person, until
	 * the next join looks it up anew ({@link OwnSkin}). True when it is on.
	 */
	public static boolean wearOwnSkin(com.flintclient.client.platform.Texture skin, boolean slim) {
		java.util.UUID me = Minecraft.getInstance().getUser().getProfileId();
		if (me == null) {
			return false;
		}
		OwnSkin.wear(skin.id(), slim, me);
		return true;
	}

	/**
	 * Draws {@code n} textured columns of {@code texture} in one go when this line draws each blit on its own (one draw call
	 * each); false when it batches blits itself (they are then drawn one by one, as before). See {@code Frame.blitColumns}.
	 */
	public static boolean blitColumns(Object graphics, com.flintclient.client.platform.Texture texture, float[] cols, int n, int y, int h, int texW,
		int texH, int argb) {
		return false;
	}

	/** Fills {@code n} rectangles in one go when this line draws each fill on its own; false when it batches fills itself. */
	public static boolean fillRects(Object graphics, int[] r, int n) {
		return false;
	}
}
