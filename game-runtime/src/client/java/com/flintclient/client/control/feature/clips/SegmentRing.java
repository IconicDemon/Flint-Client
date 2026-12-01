package com.flintclient.client.control.feature.clips;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The replay buffer's index: the encoded segments (one keyframe each, about a second long) on disk, in video time. The
 * encoder appends them as it finishes them (read from its segment list); {@link #prune} drops what is older than the longest
 * clip can need, and {@link #pick} chooses the segments a save of {@code [from, to]} joins. Pure bookkeeping, no I/O; thread-safe.
 */
public final class SegmentRing {

	/** One finished segment: its file name and video time range in seconds. */
	public record Segment(String file, double start, double end) {
		public double length() {
			return end - start;
		}
	}

	private final List<Segment> segments = new ArrayList<>();
	/** Segments a save is joining, by file, with how many saves use each: never pruned until every one is done. */
	private final Map<String, Integer> pins = new HashMap<>();

	/**
	 * Reads the encoder's segment list (ffmpeg's {@code -segment_list_type csv}: {@code file,start,end} per line) and adds
	 * segments not seen yet. Returns how many were added.
	 */
	public synchronized int addFromCsv(String csv) {
		int added = 0;
		double last = segments.isEmpty() ? -1 : segments.get(segments.size() - 1).end;
		for (String line : csv.split("\r?\n")) {
			String[] p = line.split(",");
			if (p.length < 3) {
				continue;
			}
			try {
				Segment s = new Segment(p[0].trim(), Double.parseDouble(p[1].trim()), Double.parseDouble(p[2].trim()));
				if (s.end > last + 1e-6 && s.end > s.start) {
					segments.add(s);
					last = s.end;
					added++;
				}
			} catch (NumberFormatException ignored) {
				// a half-written line: read again next time
			}
		}
		return added;
	}

	public synchronized void add(Segment s) {
		if (segments.isEmpty() || s.end > segments.get(segments.size() - 1).end) {
			segments.add(s);
		}
	}

	/** End of the newest finished segment (video seconds), 0 when none. */
	public synchronized double end() {
		return segments.isEmpty() ? 0 : segments.get(segments.size() - 1).end;
	}

	/** Seconds held (newest end minus oldest start). */
	public synchronized double held() {
		return segments.isEmpty() ? 0 : segments.get(segments.size() - 1).end - segments.get(0).start;
	}

	public synchronized int size() {
		return segments.size();
	}

	/**
	 * Removes and returns the segments that end before {@code end() - keepSeconds} (the caller deletes their files), stopping at
	 * the first one a save has pinned (it and everything after it stay until the saves using them are done).
	 */
	public synchronized List<Segment> prune(double keepSeconds) {
		List<Segment> old = new ArrayList<>();
		double cut = end() - keepSeconds;
		while (!segments.isEmpty() && segments.get(0).end < cut && !pins.containsKey(segments.get(0).file)) {
			old.add(segments.remove(0));
		}
		return old;
	}

	/**
	 * The segments a clip of {@code [from, to]} (video seconds) needs: every segment overlapping it, in order. The clip starts at
	 * the first one's keyframe, so it can be up to one segment longer than asked, never shorter (while the buffer holds it).
	 */
	public synchronized List<Segment> pick(double from, double to) {
		List<Segment> out = new ArrayList<>();
		for (Segment s : segments) {
			if (s.end > from + 0.02 && s.start < to - 0.02) {
				out.add(s);
			}
		}
		return out;
	}

	/**
	 * {@link #pick}, and pins what it picked: a save holds its segments until {@link #unpin}, so neither pruning nor a second save
	 * can take them away mid-join. Saves can overlap; each pin is counted.
	 */
	public synchronized List<Segment> pickAndPin(double from, double to) {
		List<Segment> out = pick(from, to);
		for (Segment s : out) {
			pins.merge(s.file, 1, Integer::sum);
		}
		return out;
	}

	/** A save is done with {@code picked} (from {@link #pickAndPin}). */
	public synchronized void unpin(List<Segment> picked) {
		for (Segment s : picked) {
			pins.computeIfPresent(s.file, (k, n) -> n > 1 ? n - 1 : null);
		}
	}

	/** Whether any save still holds segments. */
	public synchronized boolean pinned() {
		return !pins.isEmpty();
	}

	/** A concat-demuxer list for the picked segments, absolute paths, quoted for ffmpeg. */
	public static String concatList(List<Segment> picked, java.nio.file.Path dir) {
		StringBuilder sb = new StringBuilder("ffconcat version 1.0\n");
		for (Segment s : picked) {
			String path = dir.resolve(s.file).toAbsolutePath().toString().replace('\\', '/').replace("'", "'\\''");
			sb.append("file '").append(path).append("'\n");
			sb.append(String.format(Locale.ROOT, "duration %.6f%n", s.length()));
		}
		return sb.toString();
	}
}
