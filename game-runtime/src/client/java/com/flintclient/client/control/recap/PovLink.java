package com.flintclient.client.control.recap;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.feature.clips.ClipInfo;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;
import org.jspecify.annotations.Nullable;

/**
 * The player's link to the POV viewer ({@code clips.pov.PovViewer}): who was recorded in a clip, and opening one player's view.
 * Reached by name, so the player works on a build without the viewer (the menu then says POV isn't in this build).
 */
public final class PovLink {
	private static final String VIEWER = "com.flintclient.client.clips.pov.PovViewer";
	private static @Nullable Class<?> viewer;
	private static boolean looked;

	private PovLink() {
	}

	/** A recorded player: its key for the viewer, its name, and whether it is you. */
	public record Who(String key, String name, boolean local) {
	}

	/** The recorded players, or why there are none ({@link #why}). */
	public record Players(List<Who> list, @Nullable String why) {
	}

	private static @Nullable Class<?> viewer() {
		if (!looked) {
			looked = true;
			try {
				viewer = Class.forName(VIEWER);
			} catch (ClassNotFoundException | LinkageError e) {
				viewer = null;
			}
		}
		return viewer;
	}

	/** The players in {@code clip}'s POV data. */
	public static Players players(ClipInfo clip) {
		Path sidecar = clip.povSidecar();
		Class<?> v = viewer();
		if (v == null) {
			return new Players(List.of(), "POV isn't in this build yet");
		}
		if (sidecar == null || !Files.exists(sidecar)) {
			return new Players(List.of(), "This clip has no POV data (saved before POV, or nobody else was near)");
		}
		try {
			// The viewer takes the clip's FOLDER (it reads clip.flintpov and clip.flintworld there), not the sidecar file:
			// passing the file listed nobody in every saved clip ("Nobody else was recorded") and Inspect never opened.
			Method m = v.getMethod("players", Path.class);
			List<?> found = (List<?>) m.invoke(null, folderOf(clip, sidecar));
			List<Who> out = new ArrayList<>();
			for (Object who : found) {
				Class<?> c = who.getClass();
				out.add(new Who(String.valueOf(c.getMethod("key").invoke(who)), String.valueOf(c.getMethod("name").invoke(who)),
					(Boolean) c.getMethod("local").invoke(who)));
			}
			return new Players(out, out.isEmpty() ? "Nobody else was recorded in this clip" : null);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint: couldn't read the clip's POV data", e);
			return new Players(List.of(), "This clip's POV data couldn't be read");
		}
	}

	/** The clip's folder, where both POV sidecars sit. */
	static Path folderOf(ClipInfo clip, Path sidecar) {
		Path parent = sidecar.getParent();
		return parent != null ? parent : clip.folder();
	}

	/**
	 * The hook the player calls on Inspect: opens {@code whoKey}'s view at {@code seconds}; {@code onBack} gets the time to go on
	 * from. False when it couldn't open.
	 */
	public static boolean onInspect(ClipInfo clip, String whoKey, double seconds, DoubleConsumer onBack) {
		Class<?> v = viewer();
		Path sidecar = clip.povSidecar();
		if (v == null || sidecar == null) {
			return false;
		}
		try {
			Object opened = v.getMethod("open", Path.class, String.class, double.class, DoubleConsumer.class).invoke(null, folderOf(clip,
				sidecar), whoKey, seconds, onBack);
			return !(opened instanceof Boolean b) || b;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint: couldn't open the POV view", e);
			return false;
		}
	}

	/** QA: a saved clip folder as the library hands it to the player (video + clip.flintpov). */
	private static ClipInfo qaClip(String folder) {
		Path f = Path.of(folder);
		return new ClipInfo(f.getFileName().toString(), "QA", 0L, 0L, 10_000L, 0L, 1280, 720, 60, false, "", "", f.resolve("clip.mp4"), null,
			f.resolve("clip.flintpov"));
	}

	/** QA: what the player's POV menu lists for a saved clip folder (the same call the menu makes). */
	public static String qaMenu(String folder) {
		Players p = players(qaClip(folder));
		StringBuilder sb = new StringBuilder("POV menu:");
		for (Who w : p.list()) {
			sb.append(" [").append(w.name()).append(w.local() ? " (you)" : "").append(']');
		}
		return sb.append(" why=").append(p.why()).toString();
	}

	/** QA: the menu's Inspect on the recorded player or mob named {@code who}. */
	public static String qaInspect(String folder, String who) {
		ClipInfo clip = qaClip(folder);
		for (Who w : players(clip).list()) {
			if (w.name().equals(who) || w.key().equals(who)) {
				return "inspect " + w.name() + " opened=" + onInspect(clip, w.key(), 3.0, back -> {
				});
			}
		}
		return "inspect: " + who + " not listed";
	}
}
