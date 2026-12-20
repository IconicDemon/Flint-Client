package com.flintclient.client.cosmetics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.store.StoreCosmeticsClient;
import com.flintclient.client.control.store.StoreEndpoint;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntBinaryOperator;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * Every limit the website's upload accepts (FlintQA release-105 authoring guide and the cosmetics contract), fed at its edges
 * through the game's real loading path: the Store's {@code asset.model} read as {@link ModelItem}, the files fetched and checked
 * against their SHA-256 and size, the geometry parsed and baked, the texture decoded and fitted to its UV grid, the faces
 * trimmed and sorted, the texture "uploaded" ({@link ModelCosmetics#upload}), then posed through every clip and drawn into a
 * thumbnail. Each item must end up drawable, with finite bone matrices and visible pixels: a file the Store accepts must never
 * fail in the game.
 */
class UploadLimitsTest {
	private static final StoreEndpoint STORE = java.util.Objects.requireNonNull(StoreEndpoint.parse("http://127.0.0.1:8787", "test"));

	// ---------- the harness: the real ModelCosmetics, its files from memory ----------

	/** Files by address, as a CDN would serve them. */
	private final Map<String, byte[]> files = new HashMap<>();
	private final List<String> uploads = new ArrayList<>();
	private final ModelCosmetics<String> cosmetics = new ModelCosmetics<>(
		new StoreCosmeticsClient(STORE, (uri, accept, max, fresh) -> CompletableFuture.failedFuture(new IOException("offline"))), null,
		new ModelCosmetics.Textures<>() {
			@Override
			public String upload(String name, int width, int height, int[] argb) {
				assertEquals(width * height, argb.length, "texture size");
				uploads.add(name + " " + width + "x" + height);
				return name;
			}

			@Override
			public void release(String texture) {
			}
		}, Runnable::run);
	private int serial;

	UploadLimitsTest() {
		cosmetics.useFetcher((file, maxBytes) -> {
			byte[] b = files.get(file.url().toString());
			if (b == null || b.length > maxBytes) {
				throw new IOException("not served: " + file.url());
			}
			return b;
		});
	}

	/** A file descriptor as the Store writes it ({@code path, sha256, bytes, url}), served by the harness. */
	private String serve(String name, byte[] bytes) {
		String url = "http://127.0.0.1:8787/m/" + (++serial) + "-" + name;
		files.put(url, bytes);
		return "{\"path\": \"m/" + name + "\", \"sha256\": \"" + ModelCosmetics.sha256(bytes) + "\", \"bytes\": " + bytes.length
			+ ", \"url\": \"" + url + "\"}";
	}

	/** Loads {@code model} (the Store's {@code asset.model}) of {@code kind} the way the game does; fails with the game's reason. */
	private ModelCosmetics.Loaded<String> load(CosmeticKind kind, String model) {
		ModelItem item = ModelItem.model("11111111-2222-4333-8444-" + String.format(Locale.ROOT, "%012d", ++serial), kind,
			JsonParser.parseString(model).getAsJsonObject(), STORE);
		assertNotNull(item, "the Store's asset.model is read: " + model.substring(0, Math.min(200, model.length())));
		ModelCosmetics.Loaded<String> l = cosmetics.request(item);
		cosmetics.upload(8);
		assertEquals(ModelCosmetics.UPLOADED, l.state(), kind.id + " loads and is drawable; the game said: " + l.reason());
		return l;
	}

	private String model(String geometry, byte[] texture, String extra) {
		return "{\"geometry\": " + (geometry == null ? "null" : serve("g.geo.json", geometry.getBytes(StandardCharsets.UTF_8)))
			+ ", \"texture\": " + serve("t.png", texture) + ", \"animation\": null, \"thumbnail\": " + serve("th.png", png(512, 512, (x, y) -> 0xFF202020))
			+ (extra.isEmpty() ? "" : ", " + extra) + "}";
	}

	private String modelWithAnimation(String geometry, byte[] texture, String animation, String extra) {
		return "{\"geometry\": " + serve("g.geo.json", geometry.getBytes(StandardCharsets.UTF_8)) + ", \"texture\": " + serve("t.png", texture)
			+ ", \"animation\": " + serve("a.json", animation.getBytes(StandardCharsets.UTF_8)) + ", \"thumbnail\": "
			+ serve("th.png", png(512, 512, (x, y) -> 0xFF202020)) + (extra.isEmpty() ? "" : ", " + extra) + "}";
	}

	/** Poses {@code l} through every clip for its whole length and draws it: finite matrices, something on screen. */
	private static void posesAndDraws(ModelCosmetics.Loaded<String> l, byte[] texture, int frames) throws Exception {
		CosmeticModel m = l.model;
		assertNotNull(m);
		ModelPose pose = ModelPose.worn(m, l.animation, l.item.kind());
		for (int state = ModelPose.IDLE; state <= ModelPose.SWIM; state++) {
			for (double t = 0; t <= 61; t += 0.37) {
				pose.pose(state, t, t);
				for (float f : pose.bone) {
					assertTrue(Float.isFinite(f), "a finite pose at " + t + " s in clip state " + state);
				}
			}
		}
		com.flintclient.client.control.feature.CapePng.Image image = com.flintclient.client.control.feature.CapePng.decode(texture, 4096, 4096);
		int[] thumb = ModelThumbnails.render(m, new ModelPose(m, l.animation), image.argb(), image.width(), image.height(), frames, 64);
		int seen = 0;
		for (int p : thumb) {
			seen += p >>> 24 != 0 ? 1 : 0;
		}
		assertTrue(seen > 0, "the model draws something");
	}

	// ---------- files ----------

	static byte[] png(int w, int h, IntBinaryOperator argb) {
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				img.setRGB(x, y, argb.applyAsInt(x, y));
			}
		}
		try {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			ImageIO.write(img, "png", out);
			return out.toByteArray();
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	/** An opaque, many-coloured texture (HD art: more than 256 colours). */
	static int smooth(int x, int y) {
		return 0xFF000000 | (x * 7 & 0xFF) << 16 | (y * 5 & 0xFF) << 8 | (x + y) * 3 & 0xFF;
	}

	/** Pixel art: an opaque checker of two colours. */
	static int pixel(int x, int y) {
		return (x + y & 1) == 0 ? 0xFF3366CC : 0xFFDDAA22;
	}

	static String geometry(int tw, int th, String bones) {
		return "{\"format_version\": \"1.12.0\", \"minecraft:geometry\": [{\"description\": {\"identifier\": \"geometry.limits\","
			+ " \"texture_width\": " + tw + ", \"texture_height\": " + th + "}, \"bones\": [" + bones + "]}]}";
	}

	static String cube(String origin, String size, String uv) {
		return "{\"origin\": [" + origin + "], \"size\": [" + size + "], \"uv\": " + uv + "}";
	}

	// ---------- geometry and texture limits ----------

	@Test
	void theSmallestItemLoads() throws Exception {
		byte[] tex = png(1, 1, (x, y) -> 0xFFFF0000);
		String geo = geometry(1, 1, "{\"name\": \"anchor_head\", \"pivot\": [0, 24, 0], \"cubes\": [" + cube("0, 32, 0", "1, 1, 1", "[0, 0]") + "]}");
		posesAndDraws(load(CosmeticKind.HEADWEAR, model(geo, tex, "\"attach\": {\"anchor\": \"anchor_head\", \"side\": null}")), tex, 1);
	}

	@Test
	void theMostCubesAndBonesLoad() throws Exception {
		// 256 bones (one anchor root, the rest a chain under it, the longest the Store allows) and 160 cubes, a 1024 px UV grid.
		StringBuilder bones = new StringBuilder("{\"name\": \"anchor_body\", \"pivot\": [0, 24, 0]}");
		for (int i = 1; i < 256; i++) {
			bones.append(", {\"name\": \"b").append(i).append("\", \"parent\": \"").append(i == 1 ? "anchor_body" : "b" + (i - 1))
				.append("\", \"pivot\": [0, 24, 2], \"rotation\": [1.5, -2, 0.75]");
			if (i <= 160) {
				bones.append(", \"cubes\": [").append(cube((i % 8 - 4) + ", " + (12 + i % 12) + ", 2", "1, 1, 1", "[" + (i * 4 % 1000) + ", " + (i * 2 % 1000) + "]"))
					.append("]");
			}
			bones.append('}');
		}
		byte[] tex = png(1024, 1024, (x, y) -> pixel(x / 4, y / 4));
		posesAndDraws(load(CosmeticKind.WINGS, model(geometry(1024, 1024, bones.toString()), tex, "\"hides_cape\": true")), tex, 1);
	}

	@Test
	void hdTexturesAtEveryScaleLoad() throws Exception {
		String bones = "{\"name\": \"anchor_body\", \"pivot\": [0, 24, 0], \"cubes\": [" + cube("-4, 12, 2", "8, 12, 1", "[0, 0]") + "]}";
		for (int s = 1; s <= 8; s++) {
			byte[] tex = png(128 * s, 64 * s, UploadLimitsTest::smooth);
			posesAndDraws(load(CosmeticKind.AURA, model(geometry(128, 64, bones), tex, "")), tex, 1);
		}
	}

	@Test
	void oddGridsAndTwelveFramesLoad() throws Exception {
		// A grid that isn't a power of two, at 3x, and the most frames (12, each its own duration from 50 ms to 10 s), 1024 px tall.
		String bones = "{\"name\": \"anchor_head\", \"pivot\": [0, 24, 0], \"cubes\": [" + cube("-4, 32, -4", "8, 2, 8", "[0, 0]") + "]}";
		byte[] three = png(48 * 3, 20 * 3, UploadLimitsTest::pixel);
		posesAndDraws(load(CosmeticKind.HEADWEAR, model(geometry(48, 20, bones), three, "")), three, 1);
		byte[] twelve = png(80, 960, (x, y) -> pixel(x, y / 80));
		posesAndDraws(load(CosmeticKind.HEADWEAR, model(geometry(16, 16, bones), twelve,
			"\"texture_frames\": 12, \"frame_ms\": [50, 60, 70, 80, 100, 250, 500, 1000, 2500, 5000, 7500, 10000]")), twelve, 12);
		byte[] four = png(256, 1024, (x, y) -> pixel(x / 4, y / 4));
		ModelCosmetics.Loaded<String> l = load(CosmeticKind.HEADWEAR, model(geometry(64, 64, bones), four, "\"texture_frames\": 4, \"frame_ms\": 75"));
		assertEquals(4, l.item.frames());
		assertEquals(300, l.item.cycleMs());
	}

	@Test
	void oddButValidCubesLoad() throws Exception {
		// Per-face UV with a mirrored (negative) uv_size, a rotated face, faces left out; a rotated cube without a pivot; a thin
		// plate; the largest inflate; a cube dragged inside out (negative size); a bone with a 64-character name of every allowed
		// character; both arms (gloves).
		String name = "anchor_right_arm";
		String faces = "{\"north\": {\"uv\": [8, 8], \"uv_size\": [-4, 4]}, \"south\": {\"uv\": [0, 0], \"uv_size\": [4, 4], \"uv_rotation\": 90},"
			+ " \"up\": {\"uv\": [4, 4], \"uv_size\": [4, -4]}}";
		String longName = "Ab0_.-".repeat(10) + "Zz9_";
		assertEquals(64, longName.length());
		String bones = "{\"name\": \"" + name + "\", \"pivot\": [-5, 22, 0], \"cubes\": ["
			+ cube("-8, 12, -2", "4, 3, 4", faces) + ", "
			+ "{\"origin\": [-8, 15, -2], \"size\": [4, 2, 4], \"rotation\": [0, 45, 0], \"uv\": [0, 16]}, "
			+ cube("-9, 12, 0", "0, 4, 3", "[16, 0]") + ", "
			+ "{\"origin\": [-8, 10, -2], \"size\": [4, 1, 4], \"inflate\": 64, \"uv\": [0, 24]}, "
			+ cube("-4, 15, 2", "-4, -3, -4", "[24, 24]") + "]}, "
			+ "{\"name\": \"anchor_left_arm\", \"pivot\": [5, 22, 0], \"mirror\": true, \"cubes\": [" + cube("4, 12, -2", "4, 3, 4", "[0, 0]") + "]}, "
			+ "{\"name\": \"" + longName + "\", \"parent\": \"anchor_left_arm\", \"pivot\": [6, 13, 0], \"rotation\": [0, 0, -30], \"cubes\": ["
			+ cube("5, 12, -2", "2, 2, 2", "[32, 0]") + "]}";
		byte[] tex = png(64, 64, UploadLimitsTest::pixel);
		posesAndDraws(load(CosmeticKind.GLOVES, model(geometry(64, 64, bones), tex, "\"attach\": {\"anchor\": \"anchor_right_arm\", \"side\": null}")), tex,
			1);
	}

	@Test
	void aRotatedCubeWithoutAPivotTurnsAboutItsCentre() throws Exception {
		// Bedrock: "if pivot isn't given, the cube rotates around its own centre". A 2x2x2 cube at the body's centre turned 45
		// degrees about y must stay centred where it was (its corners' mean unchanged), as with the pivot written out.
		String with = geometry(16, 16, "{\"name\": \"anchor_body\", \"pivot\": [0, 24, 0], \"cubes\": [{\"origin\": [3, 17, 3], \"size\": [2, 2, 2],"
			+ " \"pivot\": [4, 18, 4], \"rotation\": [0, 45, 0], \"uv\": [0, 0]}]}");
		String without = geometry(16, 16, "{\"name\": \"anchor_body\", \"pivot\": [0, 24, 0], \"cubes\": [{\"origin\": [3, 17, 3], \"size\": [2, 2, 2],"
			+ " \"rotation\": [0, 45, 0], \"uv\": [0, 0]}]}");
		CosmeticModel a = CosmeticModel.bake(CosmeticGeometry.parse(with.getBytes(StandardCharsets.UTF_8)), CosmeticModel.BODY, false);
		CosmeticModel b = CosmeticModel.bake(CosmeticGeometry.parse(without.getBytes(StandardCharsets.UTF_8)), CosmeticModel.BODY, false);
		assertEquals(a.quadCount, b.quadCount);
		for (int i = 0; i < a.quads.length; i++) {
			assertEquals(a.quads[i], b.quads[i], 1e-4F, "the same cube as with its centre written as the pivot (float " + i + ")");
		}
	}

	@Test
	void seeThroughAndHiddenFacesLoad() throws Exception {
		// Semi-transparent pixels over 1% (blended), a fully transparent face (dropped), alpha just under and over the cut-out.
		String bones = "{\"name\": \"anchor_body\", \"pivot\": [0, 24, 0], \"cubes\": [" + cube("-6, 10, -6", "12, 16, 12", "[0, 0]") + ", "
			+ cube("-1, 30, -1", "2, 2, 2", "[0, 48]") + "]}";
		byte[] tex = png(64, 64, (x, y) -> y >= 48 ? 0 : x < 20 ? 0x80FF88CC : x < 40 ? 0x19FFFFFF : 0x1AFFFFFF);
		ModelCosmetics.Loaded<String> l = load(CosmeticKind.AURA, model(geometry(64, 64, bones), tex, ""));
		assertTrue(l.translucent, "drawn blended");
		posesAndDraws(l, tex, 1);
		// A pet with every face see-through except one: it still sits on its shoulder.
		String pet = "{\"name\": \"anchor_body\", \"pivot\": [0, 24, 0], \"cubes\": [" + cube("-2, 24, -2", "4, 6, 4", "[0, 0]") + "]}";
		byte[] petTex = png(32, 32, (x, y) -> y < 4 ? 0xFF55AA55 : 0x00000000);
		posesAndDraws(load(CosmeticKind.PET, model(geometry(32, 32, pet), petTex, "\"attach\": {\"anchor\": \"anchor_body\", \"side\": \"left\"}")), petTex,
			1);
	}

	@Test
	void textureOnlyShieldsLoadAtEveryScaleAndFrameCount() throws Exception {
		for (int s : new int[] {1, 2, 4, 8}) {
			byte[] tex = png(64 * s, 64 * s, UploadLimitsTest::pixel);
			assertTrue(load(CosmeticKind.SHIELD, model(null, tex, "")).drawable());
		}
		byte[] frames = png(64 * 2, 64 * 2 * 4, UploadLimitsTest::pixel);
		assertTrue(load(CosmeticKind.SHIELD, model(null, frames, "\"texture_frames\": 4, \"frame_ms\": [100, 200, 300, 400]")).drawable());
	}

	// ---------- animations ----------

	/** A channel of {@code n} keyframes over {@code seconds}, each lerp mode in turn, some with pre/post. */
	static String keyframes(int n, double seconds) {
		StringBuilder k = new StringBuilder("{");
		String[] modes = {"linear", "catmullrom", "step"};
		for (int i = 0; i < n; i++) {
			double t = seconds * i / (n - 1);
			if (i > 0) {
				k.append(", ");
			}
			k.append('"').append(String.format(Locale.ROOT, "%.6f", t)).append("\": ");
			if (i % 5 == 0) {
				k.append("{\"pre\": [").append(i % 30).append(", 0, 0], \"post\": [").append(-(i % 30)).append(", 0, 0], \"lerp_mode\": \"")
					.append(modes[i % 3]).append("\"}");
			} else {
				k.append('[').append(i % 45).append(", ").append(-(i % 20)).append(", 0]");
			}
		}
		return k.append('}').toString();
	}

	/** The longest Molang the Store allows: 128 characters, nested 32 deep. */
	static String deepMolang() {
		String inner = "q.anim_time";
		String s = inner;
		for (int i = 0; i < 32; i++) {
			s = "(" + s + ")";
		}
		String e = "math.sin(" + s + "*90)*2";
		while (e.length() < 128) {
			e = e + "+0";
		}
		return e.substring(0, 128).endsWith("+") ? e.substring(0, 127) + "1" : e.substring(0, 128);
	}

	@Test
	void molangAtTheLimitsCompiles() {
		String deep = deepMolang();
		assertTrue(deep.length() <= 128, deep.length() + " characters");
		assertNotNull(Molang.compile(deep), "32 nested brackets in 128 characters: " + deep);
		// Unary minus at every level of the nesting (the website counts brackets only).
		String neg = "q.life_time";
		for (int i = 0; i < 32; i++) {
			neg = "-(" + neg + ")";
		}
		assertTrue(neg.length() <= 128, neg.length() + " characters");
		assertNotNull(Molang.compile(neg), "32 nested brackets each with a minus: " + neg);
		String fns = "math.clamp(math.lerp(math.abs(math.cos(q.anim_time*45)),math.sin(q.life_time*30),0.5),-1,1)*math.pi";
		assertNotNull(Molang.compile(fns), fns);
	}

	@Test
	void everyClipAtItsLimitsPlays() throws Exception {
		// Four clips (a dotted id, as Blockbench names them), each its own loop mode, 60 s long, 512 keyframes in a channel,
		// Molang at its limits, keyframe times with six decimals, and a keyframe exactly at the end.
		String bones = "{\"name\": \"anchor_body\", \"pivot\": [0, 24, 0]}, {\"name\": \"Wing_L\", \"parent\": \"anchor_body\", \"pivot\": [2, 22, 2],"
			+ " \"cubes\": [" + cube("2, 14, 2", "10, 10, 0", "[0, 0]") + "]}, {\"name\": \"wing_r\", \"parent\": \"anchor_body\", \"pivot\": [-2, 22, 2],"
			+ " \"cubes\": [" + cube("-12, 14, 2", "10, 10, 0", "[0, 0]") + "]}";
		String molang = deepMolang().replace("\"", "\\\"");
		String anim = "{\"format_version\": \"1.8.0\", \"animations\": {"
			+ "\"animation.flint.dragon.wings.idle\": {\"loop\": true, \"animation_length\": 60, \"bones\": {\"Wing_L\": {\"rotation\": "
			+ keyframes(512, 60) + ", \"position\": [0, \"" + molang + "\", 0], \"scale\": 1.25}}},"
			+ "\"animation.flint.dragon.wings.walk\": {\"loop\": \"hold_on_last_frame\", \"animation_length\": 0.05, \"bones\": {\"wing_r\": {\"rotation\": [0, 10, 0]}}},"
			+ "\"animation.flint.dragon.wings.fly\": {\"loop\": false, \"animation_length\": 2.5, \"bones\": {\"wing_r\": {\"rotation\": "
			+ "{\"0.0\": [0, 0, 0], \"2.5\": {\"post\": [0, 0, 80], \"lerp_mode\": \"catmullrom\"}}, \"scale\": [1, 0.5, 1]}}},"
			+ "\"animation.flint.dragon.wings.swim\": {\"loop\": true, \"animation_length\": 4, \"bones\": {\"Wing_L\": {\"position\": "
			+ "{\"0\": [0, 0, 0], \"2\": [0, 3, 0], \"4\": [0, 0, 0]}}}}}}";
		byte[] tex = png(32, 32, UploadLimitsTest::pixel);
		ModelCosmetics.Loaded<String> l = load(CosmeticKind.WINGS, modelWithAnimation(geometry(32, 32, bones), tex, anim, ""));
		CosmeticAnimation a = l.animation;
		assertNotNull(a);
		for (String clip : CosmeticAnimation.WORN_CLIPS) {
			assertNotNull(a.clip(clip), "clip " + clip + " is found under its dotted id");
		}
		assertEquals(60, a.clip("idle").length(), 1e-9);
		ModelPose pose = ModelPose.worn(l.model, a, CosmeticKind.WINGS);
		pose.pose(ModelPose.IDLE, 1, 1);
		assertEquals(0, pose.playing(), "the idle clip plays");
		posesAndDraws(l, tex, 1);
	}

	@Test
	void emotesAtTheirLimitsPlay() throws Exception {
		StringBuilder bones = new StringBuilder();
		for (String b : new String[] {"head", "body", "right_arm", "left_arm", "right_leg", "left_leg"}) {
			if (bones.length() > 0) {
				bones.append(", ");
			}
			bones.append('"').append(b).append("\": {\"rotation\": ").append(keyframes(200, 10)).append(", \"position\": {\"0.0\": [0, 0, 0], \"10.0\": [0, 2, 1]}}");
		}
		for (String loop : new String[] {"true", "false"}) {
			String anim = "{\"format_version\": \"1.8.0\", \"animations\": {\"animation.dance.dance\": {\"loop\": " + loop
				+ ", \"animation_length\": 10, \"bones\": {" + bones + "}}}}";
			String model = "{\"geometry\": null, \"texture\": null, \"animation\": " + serve("e.json", anim.getBytes(StandardCharsets.UTF_8))
				+ ", \"thumbnail\": " + serve("th.png", png(512, 512, (x, y) -> 0xFF101010)) + "}";
			ModelCosmetics.Loaded<String> l = load(CosmeticKind.EMOTE, model);
			CosmeticAnimation.Clip clip = l.animation.clips().values().iterator().next();
			assertTrue(EmotePose.playable(clip), "the emote plays");
			EmotePose pose = new EmotePose();
			float[] parts = new float[6 * 6];
			for (double t = 0; t <= 10; t += 0.1) {
				pose.sample(clip, t, t);
				pose.apply(parts, EmotePose.weight(clip, t));
				for (float f : parts) {
					assertTrue(Float.isFinite(f), "a finite emote pose at " + t + " s");
				}
			}
			for (int p = 0; p < 6; p++) {
				assertTrue(pose.moves(p), "part " + p + " moves");
			}
		}
	}

	@Test
	void everyKindsTemplateFromTheGuideLoads() throws Exception {
		// The guide's own templates (§8): gloves geometry, the aura idle clip.
		String gloves = "{\"format_version\":\"1.12.0\",\"minecraft:geometry\":[{\"description\":{\"identifier\":\"geometry.example_gloves\",\"texture_width\":32,\"texture_height\":16},"
			+ "\"bones\":[{\"name\":\"anchor_right_arm\",\"pivot\":[-5,22,0],\"cubes\":[{\"origin\":[-8,12,-2],\"size\":[4,3,4],\"uv\":[0,0],\"inflate\":0.3}]},"
			+ "{\"name\":\"anchor_left_arm\",\"pivot\":[5,22,0],\"cubes\":[{\"origin\":[4,12,-2],\"size\":[4,3,4],\"uv\":[0,0],\"inflate\":0.3,\"mirror\":true}]}]}]}";
		byte[] glovesTex = png(32, 16, UploadLimitsTest::pixel);
		posesAndDraws(load(CosmeticKind.GLOVES, model(gloves, glovesTex, "\"attach\": {\"anchor\": \"anchor_right_arm\", \"side\": null}")), glovesTex, 1);
		String halo = geometry(32, 32, "{\"name\": \"anchor_body\", \"pivot\": [0, 24, 0]}, {\"name\": \"ring\", \"parent\": \"anchor_body\", \"pivot\": [0, 34, 0],"
			+ " \"cubes\": [" + cube("-5, 34, -5", "10, 1, 10", "[0, 0]") + "]}");
		String anim = "{\"format_version\":\"1.8.0\",\"animations\":{\"animation.halo.idle\":{\"loop\":true,\"animation_length\":4,"
			+ "\"bones\":{\"ring\":{\"rotation\":{\"0.0\":[0,0,0],\"4.0\":[0,360,0]},\"position\":[0,\"math.sin(q.anim_time*90)*2\",0]}}}}}";
		byte[] haloTex = png(32, 32, UploadLimitsTest::pixel);
		ModelCosmetics.Loaded<String> l = load(CosmeticKind.AURA, modelWithAnimation(halo, haloTex, anim, ""));
		ModelPose pose = ModelPose.worn(l.model, l.animation, CosmeticKind.AURA);
		pose.pose(ModelPose.IDLE, 1, 1);
		assertTrue(pose.animated(), "the halo spins");
		posesAndDraws(l, haloTex, 1);
	}

	@Test
	void theStoresJsonShapesAreRead() {
		// What the Store writes and the client reads: texture_frames and frame_ms null, frame_ms one number or one per frame.
		JsonObject m = JsonParser.parseString("{\"texture_frames\": null, \"frame_ms\": null}").getAsJsonObject();
		assertEquals(1, ModelItem.frameMs(m.get("frame_ms"), 1).length);
		assertEquals(10_000, ModelItem.frameMs(JsonParser.parseString("10000"), 2)[0]);
		assertEquals(12, ModelItem.frameMs(JsonParser.parseString("[50,50,50,50,50,50,50,50,50,50,50,10000]"), 12).length);
	}
}
