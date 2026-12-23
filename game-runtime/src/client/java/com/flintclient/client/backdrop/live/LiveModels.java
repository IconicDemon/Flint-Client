package com.flintclient.client.backdrop.live;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minecraft's own block models, read from the game jar like the textures, never shipped by Flint. A block state picks its
 * variant from {@code blockstates/<block>.json} (variants or multipart, with the x/y turn and uvlock). The model and its
 * parents come from {@code models/block/*.json}: textures by variable, elements as boxes with per-face UVs and UV rotation,
 * cull faces, element rotation with rescale, and tint indexes. Everything is baked into flat quads in the block's own space.
 * So the scene's lanterns, campfire, anvil, stairs, slabs, doors and plants are the game's exactly, on every version.
 * Platform-free and pure.
 */
public final class LiveModels {
	/** One baked face in block units (0..1): origin, edges along u and v, normal; its UV mapping in texels; texture, tint, cull. */
	public static final class Quad {
		/** O(0-2), E1(3-5), E2(6-8), N(9-11). */
		public final float[] g = new float[12];
		public float u0;
		public float us;
		public float ut;
		public float v0;
		public float vs;
		public float vt;
		public int tex;
		/** The model's tint index (-1: none; 0 and up: tinted by the block's colour). */
		public int tint = -1;
		/** The face a full neighbour on that side hides it by (-1: never hidden). */
		public int cull = -1;
		/** A flat plane (zero thickness): lit like a plant, from above. */
		public boolean plane;
	}

	private static final String[] DIRS = {"down", "up", "north", "south", "west", "east"};
	private static final float[][] NORMALS = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};

	private final LiveTextures.Source source;
	private final LiveTextures textures;
	private final Map<String, Model> models = new HashMap<>();

	public LiveModels(LiveTextures.Source source, LiveTextures textures) {
		this.source = source;
		this.textures = textures;
	}

	/** Whether the game has this block (its blockstates file). */
	public boolean has(String block) {
		return json("assets/minecraft/blockstates/" + block + ".json") != null;
	}

	/**
	 * The quads of a block state, like {@code lantern[hanging=true]} or {@code oak_stairs[facing=east,half=bottom,shape=straight]}
	 * (a property not named matches any). Empty when the game has no such block.
	 */
	@SuppressWarnings("unchecked")
	public List<Quad> state(String spec) {
		String name = spec;
		Map<String, String> props = new HashMap<>();
		int br = spec.indexOf('[');
		if (br >= 0) {
			name = spec.substring(0, br);
			for (String kv : spec.substring(br + 1, spec.length() - 1).split(",")) {
				int eq = kv.indexOf('=');
				if (eq > 0) {
					props.put(kv.substring(0, eq).trim(), kv.substring(eq + 1).trim());
				}
			}
		}
		List<Quad> out = new ArrayList<>();
		Map<String, Object> states = json("assets/minecraft/blockstates/" + name + ".json");
		if (states == null) {
			return out;
		}
		Object variants = states.get("variants");
		if (variants instanceof Map) {
			for (Map.Entry<String, Object> e : ((Map<String, Object>) variants).entrySet()) {
				if (matches(e.getKey(), props)) {
					apply(e.getValue(), out);
					return out;
				}
			}
			return out;
		}
		Object parts = states.get("multipart");
		if (parts instanceof List) {
			for (Object part : (List<Object>) parts) {
				Map<String, Object> pm = (Map<String, Object>) part;
				Object when = pm.get("when");
				if (when == null || when((Map<String, Object>) when, props)) {
					apply(pm.get("apply"), out);
				}
			}
		}
		return out;
	}

	/** The quads of a model by name ({@code block/campfire}), turned by x and y (multiples of 90), as a variant would. */
	public List<Quad> model(String name, int x, int y, boolean uvlock) {
		List<Quad> out = new ArrayList<>();
		bake(name, x, y, uvlock, out);
		return out;
	}

	private static boolean matches(String key, Map<String, String> props) {
		if (key.isEmpty() || key.equals("normal")) {
			return true;
		}
		for (String kv : key.split(",")) {
			int eq = kv.indexOf('=');
			if (eq <= 0) {
				continue;
			}
			String p = props.get(kv.substring(0, eq));
			if (p != null && !p.equals(kv.substring(eq + 1))) {
				return false;
			}
		}
		return true;
	}

	@SuppressWarnings("unchecked")
	private static boolean when(Map<String, Object> when, Map<String, String> props) {
		Object or = when.get("OR");
		if (or instanceof List) {
			for (Object o : (List<Object>) or) {
				if (when((Map<String, Object>) o, props)) {
					return true;
				}
			}
			return false;
		}
		Object and = when.get("AND");
		if (and instanceof List) {
			for (Object o : (List<Object>) and) {
				if (!when((Map<String, Object>) o, props)) {
					return false;
				}
			}
			return true;
		}
		for (Map.Entry<String, Object> e : when.entrySet()) {
			String p = props.get(e.getKey());
			if (p == null) {
				return false;
			}
			boolean any = false;
			for (String v : String.valueOf(e.getValue()).split("\\|")) {
				if (v.equals(p)) {
					any = true;
					break;
				}
			}
			if (!any) {
				return false;
			}
		}
		return true;
	}

	@SuppressWarnings("unchecked")
	private void apply(Object variant, List<Quad> out) {
		if (variant instanceof List) {
			List<Object> list = (List<Object>) variant;
			if (list.isEmpty()) {
				return;
			}
			// A weighted pick: the first (the scene is still; one look is enough).
			variant = list.get(0);
		}
		if (!(variant instanceof Map)) {
			return;
		}
		Map<String, Object> v = (Map<String, Object>) variant;
		bake(String.valueOf(v.get("model")), (int) num(v.get("x"), 0), (int) num(v.get("y"), 0), Boolean.TRUE.equals(v.get("uvlock")),
			out);
	}

	// ------------------------------------------------------------------------------------------------ models and parents

	private static final class Model {
		final Map<String, String> textures = new HashMap<>();
		List<Object> elements;
	}

	private static String modelPath(String name) {
		String n = name.startsWith("minecraft:") ? name.substring(10) : name;
		if (!n.contains("/")) {
			n = "block/" + n;
		}
		return n;
	}

	@SuppressWarnings("unchecked")
	private Model resolve(String name) {
		String path = modelPath(name);
		if (models.containsKey(path)) {
			return models.get(path);
		}
		models.put(path, null);
		Map<String, Object> json = json("assets/minecraft/models/" + path + ".json");
		if (json == null) {
			return null;
		}
		Model m = new Model();
		Object parent = json.get("parent");
		if (parent != null) {
			Model p = resolve(String.valueOf(parent));
			if (p != null) {
				m.textures.putAll(p.textures);
				m.elements = p.elements;
			}
		}
		Object tex = json.get("textures");
		if (tex instanceof Map) {
			for (Map.Entry<String, Object> e : ((Map<String, Object>) tex).entrySet()) {
				// A texture is a name, or (newer games) an object naming its sprite with how to draw it.
				Object v = e.getValue();
				if (v instanceof Map<?, ?> o && o.get("sprite") != null) {
					v = o.get("sprite");
				}
				m.textures.put(e.getKey(), String.valueOf(v));
			}
		}
		Object el = json.get("elements");
		if (el instanceof List) {
			m.elements = (List<Object>) el;
		}
		models.put(path, m);
		return m;
	}

	private int texture(Model m, String ref) {
		String r = ref;
		for (int k = 0; k < 8 && r != null && r.startsWith("#"); k++) {
			r = m.textures.get(r.substring(1));
		}
		if (r == null || r.startsWith("#")) {
			return -1;
		}
		if (r.startsWith("minecraft:")) {
			r = r.substring(10);
		}
		if (!r.contains("/")) {
			r = "block/" + r;
		}
		return textures.id(r);
	}

	// ------------------------------------------------------------------------------------------------------- the baking

	@SuppressWarnings("unchecked")
	private void bake(String name, int rx, int ry, boolean uvlock, List<Quad> out) {
		Model m = resolve(name);
		if (m == null || m.elements == null) {
			return;
		}
		boolean turned = (rx % 360) != 0 || (ry % 360) != 0;
		for (Object eo : m.elements) {
			if (!(eo instanceof Map)) {
				continue;
			}
			Map<String, Object> el = (Map<String, Object>) eo;
			float[] from = vec(el.get("from"));
			float[] to = vec(el.get("to"));
			if (from == null || to == null) {
				continue;
			}
			// The element's own turn about its origin (22.5 degree steps, or any angle in newer games).
			int axis = -1;
			float angle = 0;
			float[] origin = {8, 8, 8};
			boolean rescale = false;
			Object ro = el.get("rotation");
			if (ro instanceof Map) {
				Map<String, Object> rot = (Map<String, Object>) ro;
				Object ax = rot.get("axis");
				if (ax != null) {
					axis = "x".equals(ax) ? 0 : "y".equals(ax) ? 1 : 2;
					angle = num(rot.get("angle"), 0);
				} else {
					for (int k = 0; k < 3; k++) {
						float a = num(rot.get(k == 0 ? "x" : k == 1 ? "y" : "z"), 0);
						if (a != 0) {
							axis = k;
							angle = a;
						}
					}
				}
				float[] o = vec(rot.get("origin"));
				if (o != null) {
					origin = o;
				}
				rescale = Boolean.TRUE.equals(rot.get("rescale"));
			}
			boolean plane = from[0] == to[0] || from[1] == to[1] || from[2] == to[2];
			Object fo = el.get("faces");
			if (!(fo instanceof Map)) {
				continue;
			}
			for (Map.Entry<String, Object> fe : ((Map<String, Object>) fo).entrySet()) {
				int dir = dirOf(fe.getKey());
				if (dir < 0 || !(fe.getValue() instanceof Map)) {
					continue;
				}
				Map<String, Object> face = (Map<String, Object>) fe.getValue();
				int tex = texture(m, String.valueOf(face.get("texture")));
				if (tex < 0) {
					continue;
				}
				float[] uv = vec(face.get("uv"));
				if (uv == null || uv.length < 4) {
					uv = defaultUv(dir, from, to);
				}
				int uvRot = ((int) num(face.get("rotation"), 0) % 360 + 360) % 360;
				int cull = face.get("cullface") != null ? dirOf(String.valueOf(face.get("cullface"))) : -1;
				float[][] c = corners(dir, from, to);
				float[] n = NORMALS[dir].clone();
				if (axis >= 0 && angle != 0) {
					float s = rescale ? (float) (1 / Math.cos(Math.toRadians(Math.abs(angle)))) : 1;
					for (float[] p : c) {
						turnAbout(p, origin, axis, angle, s);
					}
					turnAbout(n, new float[3], axis, angle, 1);
				}
				if (turned) {
					float[] centre = {8, 8, 8};
					for (float[] p : c) {
						turnAbout(p, centre, 0, -rx, 1);
						turnAbout(p, centre, 1, -ry, 1);
					}
					turnAbout(n, new float[3], 0, -rx, 1);
					turnAbout(n, new float[3], 1, -ry, 1);
					if (cull >= 0) {
						float[] cn = NORMALS[cull].clone();
						turnAbout(cn, new float[3], 0, -rx, 1);
						turnAbout(cn, new float[3], 1, -ry, 1);
						cull = dirOfNormal(cn);
					}
					if (uvlock && axis < 0) {
						// The texture stays put in the world: the default UVs of where the face now lies.
						int nd = dirOfNormal(n);
						float[] lo = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
						float[] hi = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
						for (float[] p : c) {
							for (int k = 0; k < 3; k++) {
								lo[k] = Math.min(lo[k], Math.round(p[k] * 1000) / 1000.0F);
								hi[k] = Math.max(hi[k], Math.round(p[k] * 1000) / 1000.0F);
							}
						}
						// The fourth corner, for the bounds.
						for (int k = 0; k < 3; k++) {
							float p3 = c[1][k] + c[2][k] - c[0][k];
							lo[k] = Math.min(lo[k], p3);
							hi[k] = Math.max(hi[k], p3);
						}
						c = corners(nd, lo, hi);
						uv = defaultUv(nd, lo, hi);
						uvRot = 0;
						n = NORMALS[nd].clone();
					}
				}
				Quad q = new Quad();
				float[] g = q.g;
				for (int k = 0; k < 3; k++) {
					g[k] = c[0][k] / 16;
					g[3 + k] = (c[2][k] - c[0][k]) / 16;
					g[6 + k] = (c[1][k] - c[0][k]) / 16;
					g[9 + k] = n[k];
				}
				// UVs per corner as the game picks them: corner k takes the UV corner (k + rotation/90) mod 4.
				int r = uvRot / 90;
				float ua = uAt(uv, r);
				float va = vAt(uv, r);
				float ub = uAt(uv, (1 + r) % 4);
				float vb = vAt(uv, (1 + r) % 4);
				float ud = uAt(uv, (3 + r) % 4);
				float vd = vAt(uv, (3 + r) % 4);
				float tw = textures.width(tex) / 16.0F;
				float th = textures.height(tex) / 16.0F;
				q.u0 = ua * tw;
				q.us = (ud - ua) * tw;
				q.ut = (ub - ua) * tw;
				q.v0 = va * th;
				q.vs = (vd - va) * th;
				q.vt = (vb - va) * th;
				q.tex = tex;
				q.tint = (int) num(face.get("tintindex"), -1);
				q.cull = cull;
				q.plane = plane;
				out.add(q);
			}
		}
	}

	private static float uAt(float[] uv, int i) {
		return i == 0 || i == 1 ? uv[0] : uv[2];
	}

	private static float vAt(float[] uv, int i) {
		return i == 0 || i == 3 ? uv[1] : uv[3];
	}

	/** A face's corners 0, 1 and 3 (the game's order: 0 top-left as seen from outside, 1 below it, 3 right of it), sixteenths. */
	private static float[][] corners(int dir, float[] a, float[] b) {
		float x0 = a[0];
		float y0 = a[1];
		float z0 = a[2];
		float x1 = b[0];
		float y1 = b[1];
		float z1 = b[2];
		return switch (dir) {
			case LiveScene.DOWN -> new float[][] {{x0, y0, z1}, {x0, y0, z0}, {x1, y0, z1}};
			case LiveScene.UP -> new float[][] {{x0, y1, z0}, {x0, y1, z1}, {x1, y1, z0}};
			case LiveScene.NORTH -> new float[][] {{x1, y1, z0}, {x1, y0, z0}, {x0, y1, z0}};
			case LiveScene.SOUTH -> new float[][] {{x0, y1, z1}, {x0, y0, z1}, {x1, y1, z1}};
			case LiveScene.WEST -> new float[][] {{x0, y1, z0}, {x0, y0, z0}, {x0, y1, z1}};
			default -> new float[][] {{x1, y1, z1}, {x1, y0, z1}, {x1, y1, z0}};
		};
	}

	/** The UVs a face gets when its model names none: from where the element lies. */
	private static float[] defaultUv(int dir, float[] a, float[] b) {
		return switch (dir) {
			case LiveScene.DOWN -> new float[] {a[0], 16 - b[2], b[0], 16 - a[2]};
			case LiveScene.UP -> new float[] {a[0], a[2], b[0], b[2]};
			case LiveScene.NORTH -> new float[] {16 - b[0], 16 - b[1], 16 - a[0], 16 - a[1]};
			case LiveScene.SOUTH -> new float[] {a[0], 16 - b[1], b[0], 16 - a[1]};
			case LiveScene.WEST -> new float[] {a[2], 16 - b[1], b[2], 16 - a[1]};
			default -> new float[] {16 - b[2], 16 - b[1], 16 - a[2], 16 - a[1]};
		};
	}

	/** Turns p about {@code origin} on an axis (0 x, 1 y, 2 z) by degrees (right-handed), then stretches the other two axes. */
	private static void turnAbout(float[] p, float[] origin, int axis, float degrees, float stretch) {
		if (degrees % 360 == 0 && stretch == 1) {
			return;
		}
		double a = Math.toRadians(degrees);
		float cs = (float) Math.cos(a);
		float sn = (float) Math.sin(a);
		// Exact quarter turns (no drift off the grid).
		if (Math.abs(cs) < 1e-6F) {
			cs = 0;
		}
		if (Math.abs(sn) < 1e-6F) {
			sn = 0;
		}
		float x = p[0] - origin[0];
		float y = p[1] - origin[1];
		float z = p[2] - origin[2];
		float nx = x;
		float ny = y;
		float nz = z;
		switch (axis) {
			case 0 -> {
				ny = y * cs - z * sn;
				nz = y * sn + z * cs;
				ny *= stretch;
				nz *= stretch;
			}
			case 1 -> {
				nx = x * cs + z * sn;
				nz = -x * sn + z * cs;
				nx *= stretch;
				nz *= stretch;
			}
			default -> {
				nx = x * cs - y * sn;
				ny = x * sn + y * cs;
				nx *= stretch;
				ny *= stretch;
			}
		}
		p[0] = nx + origin[0];
		p[1] = ny + origin[1];
		p[2] = nz + origin[2];
	}

	private static int dirOf(String s) {
		for (int k = 0; k < 6; k++) {
			if (DIRS[k].equals(s)) {
				return k;
			}
		}
		// Older names.
		return "bottom".equals(s) ? LiveScene.DOWN : "top".equals(s) ? LiveScene.UP : -1;
	}

	private static int dirOfNormal(float[] n) {
		int best = 0;
		float bd = -2;
		for (int k = 0; k < 6; k++) {
			float d = n[0] * NORMALS[k][0] + n[1] * NORMALS[k][1] + n[2] * NORMALS[k][2];
			if (d > bd) {
				bd = d;
				best = k;
			}
		}
		return best;
	}

	private static float num(Object o, float fallback) {
		return o instanceof Number ? ((Number) o).floatValue() : fallback;
	}

	@SuppressWarnings("unchecked")
	private static float[] vec(Object o) {
		if (!(o instanceof List)) {
			return null;
		}
		List<Object> l = (List<Object>) o;
		float[] v = new float[l.size()];
		for (int k = 0; k < v.length; k++) {
			v[k] = num(l.get(k), 0);
		}
		return v;
	}

	// ------------------------------------------------------------------------------------------------------------ JSON

	@SuppressWarnings("unchecked")
	private Map<String, Object> json(String path) {
		try (InputStream in = source.open(path)) {
			if (in == null) {
				return null;
			}
			String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
			Object v = new Json(text).value();
			return v instanceof Map ? (Map<String, Object>) v : null;
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/** A small JSON reader: objects (insertion order kept), arrays, strings, numbers, true/false/null. */
	static final class Json {
		private final String s;
		private int p;

		Json(String s) {
			this.s = s;
		}

		Object value() {
			skip();
			char c = s.charAt(p);
			switch (c) {
				case '{': {
					p++;
					Map<String, Object> m = new LinkedHashMap<>();
					skip();
					if (s.charAt(p) == '}') {
						p++;
						return m;
					}
					while (true) {
						skip();
						String k = string();
						skip();
						expect(':');
						m.put(k, value());
						skip();
						char d = s.charAt(p++);
						if (d == '}') {
							return m;
						}
						if (d != ',') {
							throw new IllegalStateException("json at " + p);
						}
					}
				}
				case '[': {
					p++;
					List<Object> l = new ArrayList<>();
					skip();
					if (s.charAt(p) == ']') {
						p++;
						return l;
					}
					while (true) {
						l.add(value());
						skip();
						char d = s.charAt(p++);
						if (d == ']') {
							return l;
						}
						if (d != ',') {
							throw new IllegalStateException("json at " + p);
						}
					}
				}
				case '"':
					return string();
				case 't':
					p += 4;
					return Boolean.TRUE;
				case 'f':
					p += 5;
					return Boolean.FALSE;
				case 'n':
					p += 4;
					return null;
				default: {
					int start = p;
					while (p < s.length() && "+-0123456789.eE".indexOf(s.charAt(p)) >= 0) {
						p++;
					}
					return Double.parseDouble(s.substring(start, p));
				}
			}
		}

		private String string() {
			expect('"');
			StringBuilder b = new StringBuilder();
			while (true) {
				char c = s.charAt(p++);
				if (c == '"') {
					return b.toString();
				}
				if (c == '\\') {
					char e = s.charAt(p++);
					switch (e) {
						case 'n' -> b.append('\n');
						case 't' -> b.append('\t');
						case 'r' -> b.append('\r');
						case 'b' -> b.append('\b');
						case 'f' -> b.append('\f');
						case 'u' -> {
							b.append((char) Integer.parseInt(s.substring(p, p + 4), 16));
							p += 4;
						}
						default -> b.append(e);
					}
				} else {
					b.append(c);
				}
			}
		}

		private void expect(char c) {
			if (s.charAt(p) != c) {
				throw new IllegalStateException("json: expected " + c + " at " + p);
			}
			p++;
		}

		private void skip() {
			while (p < s.length() && Character.isWhitespace(s.charAt(p))) {
				p++;
			}
		}
	}
}
