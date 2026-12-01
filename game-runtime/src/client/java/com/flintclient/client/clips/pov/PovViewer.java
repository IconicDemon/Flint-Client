package com.flintclient.client.clips.pov;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;

/**
 * Where the clip player reaches POV (platform-free; every line compiles it). A Minecraft line that can re-render a clip
 * installs its viewer ({@link #install}); elsewhere {@link #available()} is false and the player hides "Inspect - POV".
 *
 * <p>A clip folder holds {@value #TIMELINE} (who was there, tick by tick) and {@value #WORLD} (the chunks around the fight
 * and their block changes), written by the line's recorder through the clip engine's sidecar hook when the clip is saved.
 */
public final class PovViewer {
	public static final String TIMELINE = "clip.flintpov";
	/** A POV is on screen (set by the line's viewer every frame): Flint's live HUD widgets stay out of it. */
	public static volatile boolean viewing;
	public static final String WORLD = "clip.flintworld";

	/** Someone whose POV can be watched: the timeline's key, their name, whether it is you, and whether it is a player. */
	public record Who(String key, String name, boolean local, boolean player) {
	}

	/** The line's viewer. */
	public interface Impl {
		/**
		 * Opens the POV screen at a clip time (seconds). {@code onBack} gets the clip time when the viewer closes, so the clip
		 * player resumes there. Returns false (with the reason logged and shown) when the clip can't be re-rendered.
		 */
		boolean open(Path clipFolder, String whoKey, double clipSeconds, DoubleConsumer onBack);
	}

	private static volatile Impl impl;

	private PovViewer() {
	}

	public static void install(Impl viewer) {
		impl = viewer;
	}

	/** Whether this Minecraft line can re-render POVs at all. */
	public static boolean available() {
		return impl != null;
	}

	/** Whether a saved clip carries what POV needs (both sidecars). */
	public static boolean has(Path clipFolder) {
		return Files.isRegularFile(clipFolder.resolve(TIMELINE)) && Files.isRegularFile(clipFolder.resolve(WORLD));
	}

	/** Who can be inspected in a clip: you first, then the others by name. Empty when the clip has no timeline. */
	public static List<Who> players(Path clipFolder) {
		List<Who> out = new ArrayList<>();
		Path file = clipFolder.resolve(TIMELINE);
		if (!Files.isRegularFile(file)) {
			return out;
		}
		try {
			for (PovTimeline.Actor a : PovTimeline.read(file).actors) {
				if (a.type.equals("minecraft:player") || a.local || a.living()) {
					out.add(new Who(a.key, displayName(a.name), a.local, a.player()));
				}
			}
		} catch (IOException e) {
			// An unreadable timeline: no POV for this clip.
		}
		return out;
	}

	/** A recorded name without the skin data a line may carry after a NUL. */
	public static String displayName(String recorded) {
		int nul = recorded.indexOf(0);
		return nul < 0 ? recorded : recorded.substring(0, nul);
	}

	public static boolean open(Path clipFolder, String whoKey, double clipSeconds, DoubleConsumer onBack) {
		Impl viewer = impl;
		return viewer != null && has(clipFolder) && viewer.open(clipFolder, whoKey, clipSeconds, onBack);
	}
}
