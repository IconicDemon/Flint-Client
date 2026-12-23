package com.flintclient.legacy.ui;

import com.flintclient.client.platform.HostScreen;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.legacy.Flint;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;

/**
 * What the dev-only QA tour (qa/legacy189) reaches by reflection: the pointer it moves, a named element's bounds on Flint's
 * screens (the shared kit's on the Right Shift menu, the HUD page's own otherwise), and mods and settings it sets directly.
 * Part of the QA mod jar (never shipped in the runtime): the runtime only offers {@link QaCrosshair} for the crosshair checks.
 */
public final class QaHooks {
	private QaHooks() {
	}

	static {
		QaCrosshair.listener = new QaCrosshair.Listener() {
			@Override
			public void beforeDraw(boolean shown) {
				if (crosshairWatch > 0) {
					preDraw();
				}
				if (crosshairProbe > 0) {
					probeCrosshair(shown);
				}
			}

			@Override
			public void afterDraw(boolean end) {
				if (crosshairWatch > 0) {
					watchCrosshair(end);
				}
			}
		};
	}

	/** Attacks the entity under the crosshair, as a left click does (for the Hit Color tour). */
	public static void attack() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null && mc.crosshairTarget != null && mc.crosshairTarget.entity != null) {
			mc.interactionManager.attackEntity(mc.player, mc.crosshairTarget.entity);
			Flint.LOG.info("QA attack " + mc.crosshairTarget.entity);
		} else {
			Flint.LOG.info("QA attack: nothing under the crosshair");
		}
	}

	/** Holds (or with 0 lets go of) LWJGL key {@code code} for Snaplook, which reads the real keyboard (for the tour). */
	public static void snaplookKey(String code) {
		com.flintclient.legacy.mods.Snaplook.qaHeld = Integer.parseInt(code);
	}

	/** Rides the nearest other entity on the client (for the Auto Perspective tour). */
	public static void ride() {
		Minecraft mc = Minecraft.getInstance();
		net.minecraft.entity.Entity best = null;
		for (net.minecraft.entity.Entity e : mc.world.entities) {
			if (e != mc.player && (best == null || e.distanceTo(mc.player) < best.distanceTo(mc.player))) {
				best = e;
			}
		}
		if (best != null) {
			mc.player.startRiding(best);
		}
		Flint.LOG.info("QA ride " + best);
	}

	/** A critical hit emitter on the entity under the crosshair, as a crit makes (for the Particle Changer tour). */
	public static void crit() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.crosshairTarget != null && mc.crosshairTarget.entity != null) {
			mc.particleManager.addEmitter(mc.crosshairTarget.entity, net.minecraft.entity.particle.ParticleType.CRIT);
		}
	}

	/** F3+B hitboxes on or off (for the Hitbox tour). */
	public static void hitboxes(String on) {
		Minecraft.getInstance().getEntityRenderDispatcher().setRenderHitboxes(Boolean.parseBoolean(on));
	}

	/** Gets off (client side). */
	public static void dismount() {
		Minecraft mc = Minecraft.getInstance();
		mc.player.startRiding(null);
	}

	/** The pointer at window pixel ({@code x}, {@code y}), as the tour moves it (the real mouse stays where it is). */
	public static void move(int x, int y) {
		Ui.qaMove(x, y);
		HostScreen.qaPointer(x, y);
	}

	/** The window-pixel bounds {x, y, w, h} of the shown element named {@code name} (equal, else starting with it), or null. */
	public static int[] bounds(String name) {
		Object screen = Minecraft.getInstance().screen;
		if (screen instanceof com.flintclient.client.mc.Screen menu) {
			com.flintclient.client.mc.AbstractWidget w = widget(menu, name);
			if (w == null) {
				return null;
			}
			// Flint's main menu lays out at its own scale (menuPixels); its pages in menu units (MenuScale).
			float px = menu instanceof com.flintclient.client.ui.screen.FlintTitleScreen title ? title.menuPixels()
				: com.flintclient.client.ui.MenuScale.pixels();
			return new int[] {Math.round(w.getX() * px), Math.round(w.getY() * px), Math.round(w.getWidth() * px), Math.round(w.getHeight() * px)};
		}
		if (screen instanceof KitScreen kit) {
			Node node = node(kit, name);
			if (node == null) {
				return null;
			}
			float s = kit.unitScale(); // the real scale (a half step at 1280x720), not the rounded one
			return new int[] {Math.round(node.x() * s), Math.round(node.y() * s), Math.round(node.width() * s), Math.round(node.height() * s)};
		}
		return Ui.bounds(name);
	}

	/** Focuses the element named {@code name} as the keyboard would, which scrolls it into view; false when there is none. */
	public static boolean reveal(String name) {
		Object screen = Minecraft.getInstance().screen;
		if (screen instanceof KitScreen kit) {
			Node node = node(kit, name);
			if (node != null) {
				kit.focusFromKeyboard(node);
				return true;
			}
		}
		return false;
	}

	/** The names of every shown element of a kit screen, for writing tours. */
	/** QA: how many crosshair draws to log the GL state of ({@link #probeCrosshair}). */
	public static volatile int crosshairProbe;

	/** QA: logs the GL state of the next {@code n} crosshair draws. */
	public static String probeCrosshairs(int n) {
		crosshairProbe = n;
		return "probing " + n;
	}

	/** QA: the GL state the crosshair is drawn with (GameGuiMixin, through QaCrosshair), once per call while probing. */
	public static void probeCrosshair(boolean shown) {
		crosshairProbe--;
		java.nio.IntBuffer v = org.lwjgl.BufferUtils.createIntBuffer(16);
		org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_VIEWPORT, v);
		java.nio.ByteBuffer m = org.lwjgl.BufferUtils.createByteBuffer(16);
		org.lwjgl.opengl.GL11.glGetBoolean(org.lwjgl.opengl.GL11.GL_COLOR_WRITEMASK, m);
		Minecraft mc = Minecraft.getInstance();
		org.apache.logging.log4j.LogManager.getLogger("Flint").info(
			"QA crosshair: depthMask={} depthFunc={} shown={} fbo={} read={} viewport={},{},{},{} blend={} src={} dst={} srcA={} dstA={} eq={} depth={} alpha={} cull={} scissor={} stencil={} mask={}{}{}{} tex={} unit={} program={} vao={} mc={}x{} perspective={} colour={} alphaFunc={}/{} depthClear={}",
			org.lwjgl.opengl.GL11.glGetBoolean(org.lwjgl.opengl.GL11.GL_DEPTH_WRITEMASK), org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_DEPTH_FUNC),
			shown, org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING),
			org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER_BINDING), v.get(0), v.get(1), v.get(2), v.get(3),
			org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_BLEND), org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL14.GL_BLEND_SRC_RGB),
			org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL14.GL_BLEND_DST_RGB), org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL14.GL_BLEND_SRC_ALPHA),
			org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL14.GL_BLEND_DST_ALPHA), org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL20.GL_BLEND_EQUATION_RGB),
			org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_DEPTH_TEST), org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_ALPHA_TEST),
			org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_CULL_FACE), org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_SCISSOR_TEST),
			org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_STENCIL_TEST), m.get(0), m.get(1), m.get(2), m.get(3),
			org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D), org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL13.GL_ACTIVE_TEXTURE),
			org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL20.GL_CURRENT_PROGRAM), org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_VERTEX_ARRAY_BINDING),
			mc.width, mc.height, mc.options.perspective, colour(), org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_ALPHA_TEST_FUNC),
			org.lwjgl.opengl.GL11.glGetFloat(org.lwjgl.opengl.GL11.GL_ALPHA_TEST_REF), org.lwjgl.opengl.GL11.glGetFloat(org.lwjgl.opengl.GL11.GL_DEPTH_CLEAR_VALUE));
	}

	public static volatile int crosshairWatch;
	private static int watchFrames;
	private static int watchMissingDrawn;
	private static int watchMissingEnd;
	private static boolean drawnOk;
	private static int lastBegins;
	private static int lastResolved;
	private static String lastSince = "";
	private static String pre = "";

	/** QA: the depth and colour at the screen centre just before the crosshair is drawn. */
	public static void preDraw() {
		pre = "before: " + centre();
	}

	private static String centre() {
		Minecraft mc = Minecraft.getInstance();
		java.nio.FloatBuffer d = org.lwjgl.BufferUtils.createFloatBuffer(16);
		org.lwjgl.opengl.GL11.glReadPixels(mc.width / 2, mc.height / 2, 1, 1, org.lwjgl.opengl.GL11.GL_DEPTH_COMPONENT, org.lwjgl.opengl.GL11.GL_FLOAT, d);
		java.nio.ByteBuffer c = org.lwjgl.BufferUtils.createByteBuffer(16);
		org.lwjgl.opengl.GL11.glReadPixels(mc.width / 2, mc.height / 2, 1, 1, org.lwjgl.opengl.GL11.GL_RGBA, org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE, c);
		java.nio.FloatBuffer pm = org.lwjgl.BufferUtils.createFloatBuffer(16);
		org.lwjgl.opengl.GL11.glGetFloat(org.lwjgl.opengl.GL11.GL_PROJECTION_MATRIX, pm);
		java.nio.FloatBuffer mv = org.lwjgl.BufferUtils.createFloatBuffer(16);
		org.lwjgl.opengl.GL11.glGetFloat(org.lwjgl.opengl.GL11.GL_MODELVIEW_MATRIX, mv);
		java.nio.FloatBuffer tm = org.lwjgl.BufferUtils.createFloatBuffer(16);
		org.lwjgl.opengl.GL11.glGetFloat(org.lwjgl.opengl.GL11.GL_TEXTURE_MATRIX, tm);
		return "depth " + d.get(0) + " rgba " + (c.get(0) & 255) + "," + (c.get(1) & 255) + "," + (c.get(2) & 255) + "," + (c.get(3) & 255) + " proj " + pm.get(0) + "," + pm.get(5) + "," + pm.get(10) + "," + pm.get(12) + "," + pm.get(13) + "," + pm.get(14) + " mv " + mv.get(0) + "," + mv.get(5) + "," + mv.get(10) + "," + mv.get(12) + "," + mv.get(13) + "," + mv.get(14) + " texm " + tm.get(0) + "," + tm.get(5) + "," + tm.get(12) + "," + tm.get(13) + " arraybuf " + org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER_BINDING) + " tex2d " + org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_TEXTURE_2D);
	}

	/** QA: for the next {@code n} frames, reads the crosshair back right after it is drawn and at the end of the HUD; logs misses. */
	public static String watchCrosshairs(int n) {
		watchFrames = 0;
		watchMissingDrawn = 0;
		watchMissingEnd = 0;
		crosshairWatch = n;
		return "watching " + n;
	}

	/** QA: the watch ends after the next frame (its totals logged). */
	public static String watchEnd() {
		crosshairWatch = 1;
		return "ending";
	}

	/** QA: the crosshair's pixels in the bound framebuffer now ({@code end}: the HUD finished), a miss logged with the GL state. */
	public static void watchCrosshair(boolean end) {
		Minecraft mc = Minecraft.getInstance();
		int cx = mc.width / 2 - 12;
		int cy = mc.height / 2 - 12;
		java.nio.ByteBuffer px = org.lwjgl.BufferUtils.createByteBuffer(24 * 24 * 4);
		org.lwjgl.opengl.GL11.glReadPixels(cx, cy, 24, 24, org.lwjgl.opengl.GL11.GL_RGBA, org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE, px);
		int r0 = px.get(0) & 255, g0 = px.get(1) & 255, b0 = px.get(2) & 255;
		int k = 0;
		for (int i = 0; i < 24 * 24; i++) {
			int dr = (px.get(i * 4) & 255) - r0, dg = (px.get(i * 4 + 1) & 255) - g0, db = (px.get(i * 4 + 2) & 255) - b0;
			if (dr * dr + dg * dg + db * db > 3000) {
				k++;
			}
		}
		if (!end) {
			int rs = com.flintclient.legacy.mods.SuperSample189.qaResolved, bs = com.flintclient.legacy.mods.SuperSample189.qaBegins;
			String since = "since last HUD: begins +" + (bs - lastBegins) + ", resolves +" + (rs - lastResolved) + ", centre " + r0 + "," + g0 + "," + b0;
			lastBegins = bs;
			lastResolved = rs;
			if (k > 20 && watchFrames < 400 && watchFrames % 50 == 2) {
				org.apache.logging.log4j.LogManager.getLogger("Flint").info("QA crosshair watch: ok (pixels {}, frame {}, {}, {}, after: {})", k, watchFrames, since, pre, centre());
			}
			lastSince = since;
			drawnOk = k > 20;
			watchFrames++;
			if (!drawnOk) {
				watchMissingDrawn++;
				org.apache.logging.log4j.LogManager.getLogger("Flint").info("QA crosshair watch: MISSING right after the draw (pixels {}, frame {}, {}, {}, after: {}, ss {}), state:", k, watchFrames, lastSince, pre, centre(),
					com.flintclient.legacy.mods.SuperSample189.debug());
				probeCrosshair(true);
				crosshairProbe++;
			}
			return;
		}
		crosshairWatch--;
		if (drawnOk && k <= 20) {
			watchMissingEnd++;
			org.apache.logging.log4j.LogManager.getLogger("Flint").info("QA crosshair watch: drawn, then GONE by the end of the HUD (pixels {}, frame {}, ss {})", k, watchFrames,
				com.flintclient.legacy.mods.SuperSample189.debug());
		}
		if (crosshairWatch == 0) {
			org.apache.logging.log4j.LogManager.getLogger("Flint").info("QA crosshair watch done: frames {}, missing after the draw {}, gone by the end {}", watchFrames,
				watchMissingDrawn, watchMissingEnd);
		}
	}

	private static String colour() {
		java.nio.FloatBuffer c = org.lwjgl.BufferUtils.createFloatBuffer(16);
		org.lwjgl.opengl.GL11.glGetFloat(org.lwjgl.opengl.GL11.GL_CURRENT_COLOR, c);
		return c.get(0) + "," + c.get(1) + "," + c.get(2) + "," + c.get(3);
	}

	/** QA: the hotbar slot held. */
	public static String hotbar(String slot) {
		Minecraft.getInstance().player.inventory.selectedSlot = Integer.parseInt(slot);
		return "slot " + slot;
	}

	/** QA: the use key (right mouse button) held down or let go, as Minecraft reads it each tick. */
	public static String holdUse(String on) {
		boolean down = on.equals("true");
		int code = Minecraft.getInstance().options.useKey.getKeyCode();
		net.minecraft.client.options.KeyBinding.set(code, down);
		if (down) {
			net.minecraft.client.options.KeyBinding.click(code);
		}
		return "use " + down;
	}

	/** QA: one left click (swing, and a hit on what the crosshair is on). */
	public static String swing() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.interactionManager == null) {
			return "no player";
		}
		mc.player.swingArm();
		net.minecraft.world.HitResult hit = mc.crosshairTarget;
		if (hit != null && hit.entity != null) {
			mc.interactionManager.attackEntity(mc.player, hit.entity);
			return "hit";
		}
		return "swing";
	}

	public static String names() {
		Object screen = Minecraft.getInstance().screen;
		if (screen instanceof com.flintclient.client.mc.Screen menu) {
			StringBuilder out = new StringBuilder();
			for (com.flintclient.client.mc.AbstractWidget w : menu.children()) {
				if (w.visible) {
					out.append(" | '").append(w.getMessage().getString()).append('\'');
				}
			}
			return out.toString();
		}
		if (!(screen instanceof KitScreen kit)) {
			return "";
		}
		List<Node> all = new ArrayList<>();
		walk(kit.inputRoot(), all);
		StringBuilder out = new StringBuilder();
		for (Node n : all) {
			out.append(" | '").append(n.accessibleName()).append('\'');
		}
		return out.toString();
	}

	/** A shown widget of Flint's main menu or one of its pages by its name (equal, else starting with it). */
	private static com.flintclient.client.mc.AbstractWidget widget(com.flintclient.client.mc.Screen menu, String name) {
		String wanted = name.toLowerCase(Locale.ROOT);
		for (int pass = 0; pass < 2; pass++) {
			for (com.flintclient.client.mc.AbstractWidget w : menu.children()) {
				String label = w.getMessage().getString().toLowerCase(Locale.ROOT);
				if (w.visible && (pass == 0 ? label.equals(wanted) : label.startsWith(wanted))) {
					return w;
				}
			}
		}
		return null;
	}

	private static Node node(KitScreen kit, String name) {
		String wanted = name.toLowerCase(Locale.ROOT);
		List<Node> all = new ArrayList<>();
		walk(kit.inputRoot(), all);
		for (int pass = 0; pass < 2; pass++) {
			for (Node n : all) {
				String label = n.accessibleName().toLowerCase(Locale.ROOT);
				if (pass == 0 ? label.equals(wanted) : label.startsWith(wanted)) {
					return n;
				}
			}
		}
		return null;
	}

	private static void walk(Node node, List<Node> out) {
		if (!node.visible()) {
			return;
		}
		if (node.hasName()) {
			out.add(node);
		}
		for (int i = 0; i < node.childCount(); i++) {
			walk(node.child(i), out);
		}
	}

	/** The particles alive now, as F3 counts them. */
	public static String particles() {
		return net.minecraft.client.Minecraft.getInstance().particleManager.getDebugInfo();
	}

	/** Minecraft's Resource Packs screen, over the current one. */
	public static void openPacks() {
		net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
		mc.openScreen(new net.minecraft.client.gui.screen.menu.resourcepacks.ResourcePacksScreen(mc.screen));
	}

	/** Joins the server at {@code address} as the main menu's Discover does (MenuHost.joinServer). */
	public static String joinServer(String address) {
		net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
		com.flintclient.client.platform.MenuHost.joinServer(mc.screen, address, address);
		return "joining " + address;
	}

	/** The server the game is on now, as Instant Swap reads it. */
	public static String server() {
		net.minecraft.client.options.ServerListEntry e = net.minecraft.client.Minecraft.getInstance().getCurrentServerEntry();
		return e == null ? "none" : e.ip;
	}

	/** Singleplayer's world list, over the current screen. */
	/** QA: a resource reload as F3+T starts one (cached menu pictures must survive it or be made again). */
	public static void reloadResources() {
		net.minecraft.client.Minecraft.getInstance().reloadResources();
	}

	public static void openWorlds() {
		net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
		mc.openScreen(new net.minecraft.client.gui.screen.menu.world.SelectWorldScreen(mc.screen));
	}

	/** A file put into the game folder as a player would. */
	public static String drop(String from, String to) throws java.io.IOException {
		java.nio.file.Path target = net.minecraft.client.Minecraft.getInstance().gameDir.toPath().resolve(to);
		java.nio.file.Files.createDirectories(target.getParent());
		java.nio.file.Files.copy(java.nio.file.Path.of(from), target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		return target.toString();
	}

	/** What a folder in the game folder holds. */
	public static String files(String folder) throws java.io.IOException {
		java.nio.file.Path dir = net.minecraft.client.Minecraft.getInstance().gameDir.toPath().resolve(folder);
		if (!java.nio.file.Files.isDirectory(dir)) {
			return "(none)";
		}
		try (java.util.stream.Stream<java.nio.file.Path> list = java.nio.file.Files.list(dir)) {
			return list.map(p -> p.getFileName().toString()).sorted().toList().toString();
		}
	}

	public static String enable(String id, String on) {
		Module m = Flint.modules().byId(id);
		if (m == null) {
			return "no mod " + id;
		}
		m.setEnabled(Boolean.parseBoolean(on));
		return m.name + (m.enabled() ? " on" : " off");
	}

	@SuppressWarnings("unchecked")
	public static String set(String id, String setting, String value) {
		Module m = Flint.modules().byId(id);
		if (m == null) {
			return "no mod " + id;
		}
		for (Setting<?> s : m.settings()) {
			if (s.id.equals(setting)) {
				if (s instanceof Setting.Bool) {
					((Setting.Bool) s).set(Boolean.parseBoolean(value));
				} else if (s instanceof Setting.Int || s instanceof Setting.Key) {
					((Setting<Integer>) s).set(Integer.parseInt(value));
				} else if (s instanceof Setting.Color) {
					String hex = value.replace("#", "");
					long v = Long.parseLong(hex, 16);
					((Setting.Color) s).set(hex.length() <= 6 ? (int) v | 0xFF000000 : (int) v);
				} else if (s instanceof Setting.Choice) {
					Setting.Choice c = (Setting.Choice) s;
					int was = c.index();
					int found = -1;
					for (int i = 0; i < c.options.length && found < 0; i++) {
						c.set(i);
						if (c.key().equalsIgnoreCase(value) || c.options[i].equalsIgnoreCase(value)) {
							found = i;
						}
					}
					c.set(found >= 0 ? found : was);
					if (found < 0) {
						return "no option " + value + " in " + setting;
					}
				}
				return m.name + ": " + s.label + " = " + s.get();
			}
		}
		return "no setting " + setting + " in " + id;
	}
}
