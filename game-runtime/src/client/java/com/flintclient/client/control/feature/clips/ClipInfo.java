package com.flintclient.client.control.feature.clips;

import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/**
 * One clip in the library (what the library grid and the player show). Read from the clip's {@code meta.json}; a clip is a
 * folder {@code <gameDir>/flint/clips/<id>/} holding {@code clip.mp4}, {@code meta.json}, {@code thumb.jpg} and, when POV
 * data was recorded, {@code clip.flintpov}. Kept until the player deletes it.
 *
 * @param id              folder name, {@code yyyyMMdd-HHmmss-SSS} (sorts by time)
 * @param title           the player's name for it (empty = none; the UI then shows the date)
 * @param createdEpochMs  wall clock of the clip's last frame (when the key was pressed)
 * @param startEpochMs    wall clock of its first frame
 * @param durationMs      video duration
 * @param sizeBytes       {@code clip.mp4} size
 * @param width           video width
 * @param height          video height
 * @param fps             video frame rate
 * @param hasAudio        whether the clip has a sound track
 * @param minecraftVersion the line it was recorded on (e.g. "26.3", "1.8.9")
 * @param server          server address or "singleplayer" (empty when unknown)
 * @param video           the clip's video file
 * @param thumbnail       its thumbnail (JPEG, 320 px wide), or null while it is being written
 * @param povSidecar      the POV sidecar ({@code clip.flintpov}) or null when none was recorded
 */
public record ClipInfo(String id, String title, long createdEpochMs, long startEpochMs, long durationMs, long sizeBytes, int width, int height,
		int fps, boolean hasAudio, String minecraftVersion, String server, Path video, @Nullable Path thumbnail, @Nullable Path povSidecar) {

	public Path folder() {
		return video.getParent();
	}
}
