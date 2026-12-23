package com.flintclient.qa;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 1.19.x: follows each GL texture name {@code TextureManager.release} deletes while the texture keeps it (1.19.x's release
 * deletes the name and leaves the texture registered, holding it), with no GL debug output needed: when the driver hands that
 * name to a new texture ("recycled"), when the released texture is closed later and so deletes the name again ("stale close":
 * the new texture's name is gone while it is in use), and every bind of a name deleted so ("bind of a deleted name"). Logs the
 * first few of each with a stack, and the counts ("QA tex-hazard counts ...", every 20 s while they change). On with
 * {@code -Dflintqa.texHazard=true}. Dev only (the QA mod is never shipped). Render thread.
 */
public final class QaTexHazard {
	private static final Logger LOG = LoggerFactory.getLogger("FlintQA");
	public static final boolean ON = Boolean.getBoolean("flintqa.texHazard");
	private static final int STACKS = 6;
	/** Released textures still holding a name, and the id they were released under. */
	private static final Map<Object, String> RELEASED = new WeakHashMap<>();
	/** Names deleted by a release and not made again since: name -> the id it was released under. */
	private static final Map<Integer, String> DEAD = new HashMap<>();
	/** Deleted-by-release names the driver gave to a new texture: name -> where (stack top). */
	private static final Map<Integer, String> RECYCLED = new HashMap<>();
	/** Names of live textures a stale close deleted: name -> what happened. */
	private static final Map<Integer, String> VICTIMS = new HashMap<>();
	/** The texture the last release was for, until the next name is made or frame ends: its own close then is no hazard. */
	private static Object pending;
	private static int releases;
	/** Pixels the released textures still kept in memory (a DynamicTexture keeps its image until closed). */
	private static long keptBytes;
	private static int recycled;
	private static int staleCloses;
	private static int victims;
	private static int deadBinds;
	private static int victimBinds;
	private static long reportedAt;
	private static String reported = "";

	private QaTexHazard() {
	}

	/** {@code TextureManager.release(id)}, before it runs: {@code texture} holds {@code name} (not -1). */
	public static void released(Object texture, String id, int name) {
		releases++;
		pending = texture;
		if (texture instanceof net.minecraft.client.renderer.texture.DynamicTexture d && d.getPixels() != null) {
			keptBytes += 4L * d.getPixels().getWidth() * d.getPixels().getHeight();
		}
		RELEASED.put(texture, id);
		DEAD.put(name, id);
		RECYCLED.remove(name);
		VICTIMS.remove(name);
	}

	/** {@code TextureUtil.generateTextureId} returned {@code name}. */
	public static void generated(int name) {
		pending = null;
		String id = DEAD.remove(name);
		VICTIMS.remove(name);
		if (id != null) {
			recycled++;
			String where = top(new Throwable().getStackTrace(), 10);
			RECYCLED.put(name, "released with " + id + ", now made at " + where);
			if (recycled <= STACKS) {
				LOG.info("QA tex-hazard recycled #" + recycled + ": GL name " + name + " (deleted by the release of " + id
					+ ", still held there) given to a new texture" + stack(new Throwable().getStackTrace()));
			}
		}
	}

	/** {@code AbstractTexture.releaseId()}, before it runs, on {@code texture} holding {@code name}. */
	public static void releasing(Object texture, int name) {
		String id = RELEASED.remove(texture);
		if (id == null || name == -1) {
			return;
		}
		if (texture instanceof net.minecraft.client.renderer.texture.DynamicTexture d && d.getPixels() != null) {
			keptBytes -= 4L * d.getPixels().getWidth() * d.getPixels().getHeight();
		}
		if (texture == pending) {
			// Closed by the release itself (as 1.21 releases, or a caller closing right after): the name goes once, no name made between.
			pending = null;
			DEAD.remove(name);
			return;
		}
		staleCloses++;
		String now = RECYCLED.remove(name);
		if (now != null) {
			victims++;
			VICTIMS.put(name, now);
		}
		if (staleCloses <= STACKS) {
			LOG.info("QA tex-hazard stale close #" + staleCloses + ": " + id + " (released earlier) deletes GL name " + name
				+ " again: " + (now != null ? "it belonged to a live texture (" + now + ")" : "not reused since") + stack(new Throwable().getStackTrace()));
		}
	}

	/** {@code GlStateManager._bindTexture(name)}. */
	public static void bound(int name) {
		if (name <= 0) {
			return;
		}
		String victim = VICTIMS.get(name);
		if (victim != null) {
			if (victimBinds++ < STACKS) {
				LOG.info("QA tex-hazard bind of a live texture's deleted name " + name + " (" + victim + ")" + stack(new Throwable().getStackTrace()));
			}
			return;
		}
		String id = DEAD.get(name);
		if (id != null && deadBinds++ < STACKS) {
			LOG.info("QA tex-hazard bind of the released " + id + "'s deleted name " + name + stack(new Throwable().getStackTrace()));
		}
	}

	/** From each frame: the counts, when they changed (at most every 20 s). */
	public static void frame() {
		if (!ON) {
			return;
		}
		pending = null;
		long now = System.nanoTime();
		if (now - reportedAt < 20_000_000_000L) {
			return;
		}
		String counts = "releases=" + releases + " recycled=" + recycled + " staleCloses=" + staleCloses + " victims=" + victims
			+ " deadBinds=" + deadBinds + " victimBinds=" + victimBinds + " heldDeadNames=" + DEAD.size() + " keptMB="
			+ String.format(java.util.Locale.ROOT, "%.1f", keptBytes / 1048576.0);
		if (!counts.equals(reported) || reportedAt == 0) {
			LOG.info("QA tex-hazard counts " + counts);
			reported = counts;
		}
		reportedAt = now;
	}

	private static String top(StackTraceElement[] st, int n) {
		StringBuilder b = new StringBuilder();
		int shown = 0;
		for (StackTraceElement e : st) {
			String c = e.getClassName();
			if (c.startsWith("com.flintclient.qa.") || c.startsWith("com.mojang.blaze3d.platform.TextureUtil")) {
				continue;
			}
			if (shown++ >= n) {
				break;
			}
			b.append(shown > 1 ? " < " : "").append(c.substring(c.lastIndexOf('.') + 1)).append('.').append(e.getMethodName()).append(':')
				.append(e.getLineNumber());
		}
		return b.toString();
	}

	private static String stack(StackTraceElement[] st) {
		StringBuilder b = new StringBuilder();
		int shown = 0;
		for (StackTraceElement e : st) {
			if (e.getClassName().startsWith("com.flintclient.qa.")) {
				continue;
			}
			if (shown++ >= 30) {
				break;
			}
			b.append("\n\tat ").append(e);
		}
		return b.toString();
	}
}
