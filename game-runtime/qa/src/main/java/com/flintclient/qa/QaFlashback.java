package com.flintclient.qa;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Flashback (the replay mod) driven as a player drives it, for the compat tours: record a few seconds, open the replay in its
 * editor, stand the editor camera a few blocks from the recorded player looking at them, and click them in the editor's
 * viewport with a mouse event that comes through the window system ({@link QaOsMouse}), as a real click does. Flashback is
 * read by reflection (this mod doesn't compile against it). Every method is a {@code call} step:
 * {@code call com.flintclient.qa.QaFlashback.record}.
 */
public final class QaFlashback {
	private QaFlashback() {
	}

	private static Class<?> flashback() throws ClassNotFoundException {
		return Class.forName("com.moulberry.flashback.Flashback");
	}

	private static Class<?> ui() throws ClassNotFoundException {
		return Class.forName("com.moulberry.flashback.editor.ui.ReplayUI");
	}

	private static Object uiField(String name) throws ReflectiveOperationException {
		Field f = ui().getDeclaredField(name);
		f.setAccessible(true);
		return f.get(null);
	}

	public static String record() throws ReflectiveOperationException {
		flashback().getMethod("startRecordingReplay").invoke(null);
		return "recording=" + (flashback().getField("RECORDER").get(null) != null);
	}

	/** Finishes the recording straight into the replay folder (Flashback's own Quicksave option, for this run only). */
	public static String finish() throws ReflectiveOperationException {
		Object config = flashback().getMethod("getConfig").invoke(null);
		Object controls = config.getClass().getField("recordingControls").get(config);
		controls.getClass().getField("quicksave").setBoolean(controls, true);
		flashback().getMethod("finishRecordingReplay").invoke(null);
		return "finished";
	}

	/** Opens the newest replay in Flashback's editor (as its Select Replay screen does). */
	public static String openLatest() throws Exception {
		Path dir = (Path) flashback().getMethod("getReplayFolder").invoke(null);
		Path newest;
		try (Stream<Path> files = Files.list(dir)) {
			newest = files.filter(p -> p.toString().endsWith(".zip")).max(Comparator.comparingLong(p -> p.toFile().lastModified())).orElse(null);
		}
		if (newest == null) {
			throw new IllegalStateException("no replay in " + dir);
		}
		// No tip of the day over the viewport (a player closes it; the tour doesn't need it).
		Object config = flashback().getMethod("getConfig").invoke(null);
		Object internal = config.getClass().getField("internal").get(config);
		internal.getClass().getField("showTipOfTheDay").setBoolean(internal, false);
		flashback().getMethod("openReplayWorld", Path.class).invoke(null, newest);
		return newest.getFileName().toString();
	}

	/** The editor's state, for the log. */
	public static String state() throws ReflectiveOperationException {
		Minecraft mc = Minecraft.getInstance();
		return "inReplay=" + flashback().getMethod("isInReplay").invoke(null) + " editor=" + ui().getMethod("isActive").invoke(null)
			+ " frame=" + uiField("frameX") + "," + uiField("frameY") + " " + uiField("frameWidth") + "x" + uiField("frameHeight")
			+ " hovered=" + uiField("isFrameHovered") + " focused=" + uiField("isFrameFocused") + " selected=" + ui().getMethod("getSelectedEntity").invoke(null)
			+ " screen=" + (QaGame.screen(mc) == null ? "none" : QaGame.screen(mc).getClass().getName()) + " camera=" + (mc.getCameraEntity() == null ? "none"
			: mc.getCameraEntity().getClass().getSimpleName()) + " players=" + players(mc);
	}

	private static String players(Minecraft mc) {
		StringBuilder out = new StringBuilder();
		if (mc.level != null) {
			for (Entity e : mc.level.entitiesForRendering()) {
				if (e instanceof AbstractClientPlayer && e != mc.player) {
					out.append(e.getClass().getSimpleName()).append('@').append(String.format(java.util.Locale.ROOT, "%.1f,%.1f,%.1f", e.getX(), e.getY(), e.getZ())).append(' ');
				}
			}
		}
		return out.toString().strip();
	}

	private static Entity target(Minecraft mc) {
		Entity best = null;
		for (Entity e : mc.level.entitiesForRendering()) {
			if (e instanceof AbstractClientPlayer && e != mc.player && (best == null || e.distanceToSqr(mc.player) < best.distanceToSqr(mc.player))) {
				best = e;
			}
		}
		if (best == null) {
			throw new IllegalStateException("no recorded player in the replay");
		}
		return best;
	}

	/** Puts the editor camera {@code distance} blocks south of the recorded player, looking at their middle. */
	public static String aim(int distance) {
		Minecraft mc = Minecraft.getInstance();
		Entity target = target(mc);
		Vec3 middle = target.getBoundingBox().getCenter();
		double x = middle.x;
		double z = middle.z + distance;
		double eye = mc.player.getEyeHeight();
		double y = middle.y - eye;
		mc.player.setPos(x, y, z);
		mc.player.xo = x;
		mc.player.yo = y;
		mc.player.zo = z;
		mc.player.setDeltaMovement(Vec3.ZERO);
		// Facing north (yaw 180), level: the target's middle is straight ahead.
		mc.player.setYRot(180.0F);
		mc.player.setXRot(0.0F);
		mc.player.yRotO = 180.0F;
		mc.player.xRotO = 0.0F;
		return "camera at " + String.format(java.util.Locale.ROOT, "%.1f,%.1f,%.1f", x, y, z) + " looking at " + target.getClass().getSimpleName() + " " + target.getUUID();
	}

	/** Moves the pointer to the middle of the editor's viewport (window pixels), through the window system. */
	public static String pointAtViewport() throws ReflectiveOperationException {
		int x = (int) uiField("frameX") + (int) uiField("frameWidth") / 2;
		int y = (int) uiField("frameY") + (int) uiField("frameHeight") / 2;
		return QaOsMouse.move(x, y);
	}

	/** Fails the step when the editor has no entity selected (Flashback's player popup didn't open). */
	public static String expectSelected() throws ReflectiveOperationException {
		Object selected = ui().getMethod("getSelectedEntity").invoke(null);
		if (selected == null) {
			throw new IllegalStateException("Flashback selected nothing: " + state());
		}
		return "PASS selected " + selected;
	}

	/**
	 * Gives the recorded player a skin from a file, as Flashback's "Upload skin from file" does, and fails the step when the
	 * player is not drawn with it ({@code getSkin}, what the renderer asks).
	 */
	@SuppressWarnings("unchecked")
	public static String skinFromFile(String png) throws ReflectiveOperationException {
		Minecraft mc = Minecraft.getInstance();
		AbstractClientPlayer target = (AbstractClientPlayer) target(mc);
		Object editor = Class.forName("com.moulberry.flashback.state.EditorStateManager").getMethod("getCurrent").invoke(null);
		Object fileSkin = Class.forName("com.moulberry.flashback.FilePlayerSkin").getConstructor(String.class).newInstance(png);
		((Map<UUID, Object>) editor.getClass().getField("skinOverrideFromFile").get(editor)).put(target.getUUID(), fileSkin);
		Object wanted = fileSkin.getClass().getMethod("getSkin").invoke(fileSkin);
		Object drawn = target.getSkin();
		if (drawn != wanted) {
			throw new IllegalStateException("the player is drawn with " + drawn + ", not Flashback's skin " + wanted);
		}
		return "PASS drawn with Flashback's skin " + wanted;
	}
}
