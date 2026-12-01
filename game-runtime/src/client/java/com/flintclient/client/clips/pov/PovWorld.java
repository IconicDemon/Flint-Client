package com.flintclient.client.clips.pov;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * A clip's world (the {@code .flintworld} sidecar): the chunks around the fight as they were when the clip was saved (each
 * one the Minecraft line's own encoded chunk-with-light data, opaque here), and every block change in them since the clip
 * started. Rolling the changes back gives the world at the clip's first moment exactly; replaying them forward follows it.
 *
 * <p>Exactness rules (the viewer never draws surroundings it can't vouch for):
 * <ul>
 * <li>a chunk that (re)loaded after the clip started is left out: its earlier state is unknown;</li>
 * <li>if the change log overflowed past the clip's start, the whole world is marked inexact ({@link #exact} false);</li>
 * <li>the block-state ids are the game version's, so the file is read only by the same {@link #gameVersion}.</li>
 * </ul>
 * Platform-free.
 */
public final class PovWorld {
	static final int MAGIC = 0x464C5057; // "FLPW"
	static final int VERSION = 1;

	public static long chunkKey(int x, int z) {
		return ((long) x << 32) | (z & 0xFFFFFFFFL);
	}

	public static int chunkX(long key) {
		return (int) (key >> 32);
	}

	public static int chunkZ(long key) {
		return (int) key;
	}

	/** One saved chunk: its encoded data and when it was copied (wall clock). */
	public static final class Chunk {
		public final int x;
		public final int z;
		public final long capturedEpochMs;
		public final byte[] data;

		public Chunk(int x, int z, long capturedEpochMs, byte[] data) {
			this.x = x;
			this.z = z;
			this.capturedEpochMs = capturedEpochMs;
			this.data = data;
		}
	}

	/** A block change: where (the line's packed position and its chunk), the state ids before and after, and when. */
	public static final class Change {
		public final long pos;
		public final long chunk;
		public final int before;
		public final int after;
		public final long epochMs;

		public Change(long pos, long chunk, int before, int after, long epochMs) {
			this.pos = pos;
			this.chunk = chunk;
			this.before = before;
			this.after = after;
			this.epochMs = epochMs;
		}
	}

	public final String gameVersion;
	public final String dimension;
	public final long clipStartEpochMs;
	public final long clipEndEpochMs;
	/** Day time (ticks) at the clip's start and end, and the rain level, for the sky. */
	public final long dayTimeStart;
	public final long dayTimeEnd;
	public final float rain;
	public final float thunder;
	public final boolean exact;
	public final List<Chunk> chunks = new ArrayList<>();
	/** Changes inside the saved chunks from the clip's start until each chunk was copied, oldest first. */
	public final List<Change> changes = new ArrayList<>();
	/** World-wide updates the line records as they come (time of day, weather), oldest first. */
	public final List<Event> events = new ArrayList<>();

	/** A recorded world-wide update: the line's own kind and encoding, and when it came. */
	public static final class Event {
		public final long epochMs;
		public final int kind;
		public final byte[] data;

		public Event(long epochMs, int kind, byte[] data) {
			this.epochMs = epochMs;
			this.kind = kind;
			this.data = data;
		}
	}

	public PovWorld(String gameVersion, String dimension, long clipStartEpochMs, long clipEndEpochMs, long dayTimeStart, long dayTimeEnd,
		float rain, float thunder, boolean exact) {
		this.gameVersion = gameVersion;
		this.dimension = dimension;
		this.clipStartEpochMs = clipStartEpochMs;
		this.clipEndEpochMs = clipEndEpochMs;
		this.dayTimeStart = dayTimeStart;
		this.dayTimeEnd = dayTimeEnd;
		this.rain = rain;
		this.thunder = thunder;
		this.exact = exact;
	}

	/**
	 * What to set in the loaded chunks to get the world at the clip's start: every change after the start (and up to the
	 * chunk's copy) undone, newest first. Pairs of (pos, state id), in the order to apply them.
	 */
	public List<long[]> rollback() {
		Map<Long, Long> captured = new HashMap<>();
		for (Chunk c : chunks) {
			captured.put(chunkKey(c.x, c.z), c.capturedEpochMs);
		}
		List<long[]> out = new ArrayList<>();
		for (int i = changes.size() - 1; i >= 0; i--) {
			Change c = changes.get(i);
			Long at = captured.get(c.chunk);
			if (at != null && c.epochMs > clipStartEpochMs && c.epochMs <= at) {
				out.add(new long[] {c.pos, c.before});
			}
		}
		return out;
	}

	/** The changes during the clip, oldest first, in the saved chunks: the viewer replays them (and undoes them on a seek back). */
	public List<Change> during() {
		Map<Long, Long> captured = new HashMap<>();
		for (Chunk c : chunks) {
			captured.put(chunkKey(c.x, c.z), c.capturedEpochMs);
		}
		List<Change> out = new ArrayList<>();
		for (Change c : changes) {
			Long at = captured.get(c.chunk);
			if (at != null && c.epochMs > clipStartEpochMs && c.epochMs <= clipEndEpochMs && c.epochMs <= at) {
				out.add(c);
			}
		}
		return out;
	}

	// ---- file ----

	public void write(Path file) throws IOException {
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		try (OutputStream raw = Files.newOutputStream(tmp)) {
			write(raw);
		}
		Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
	}

	public void write(OutputStream raw) throws IOException {
		Deflater deflater = new Deflater(4);
		try {
			DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new DeflaterOutputStream(raw, deflater, 1 << 16), 1 << 16));
			out.writeInt(MAGIC);
			out.writeByte(VERSION);
			out.writeUTF(gameVersion);
			out.writeUTF(dimension);
			out.writeLong(clipStartEpochMs);
			out.writeLong(clipEndEpochMs);
			out.writeLong(dayTimeStart);
			out.writeLong(dayTimeEnd);
			out.writeFloat(rain);
			out.writeFloat(thunder);
			out.writeBoolean(exact);
			out.writeInt(chunks.size());
			for (Chunk c : chunks) {
				out.writeInt(c.x);
				out.writeInt(c.z);
				out.writeLong(c.capturedEpochMs);
				out.writeInt(c.data.length);
				out.write(c.data);
			}
			out.writeInt(changes.size());
			for (Change c : changes) {
				out.writeLong(c.pos);
				out.writeLong(c.chunk);
				out.writeInt(c.before);
				out.writeInt(c.after);
				out.writeLong(c.epochMs);
			}
			out.writeInt(events.size());
			for (Event e : events) {
				out.writeLong(e.epochMs);
				out.writeInt(e.kind);
				out.writeInt(e.data.length);
				out.write(e.data);
			}
			out.close();
		} finally {
			deflater.end();
		}
	}

	public static PovWorld read(Path file) throws IOException {
		try (InputStream raw = Files.newInputStream(file)) {
			return read(raw);
		}
	}

	public static PovWorld read(InputStream raw) throws IOException {
		InflaterInputStream inflater = new InflaterInputStream(raw, new java.util.zip.Inflater(), 1 << 16);
		try {
			DataInputStream in = new DataInputStream(new BufferedInputStream(inflater, 1 << 16));
			if (in.readInt() != MAGIC) {
				throw new IOException("not a Flint POV world");
			}
			int version = in.readUnsignedByte();
			if (version != VERSION) {
				throw new IOException("POV world version " + version + " (this Flint reads " + VERSION + ")");
			}
			PovWorld w = new PovWorld(in.readUTF(), in.readUTF(), in.readLong(), in.readLong(), in.readLong(), in.readLong(), in.readFloat(),
				in.readFloat(), in.readBoolean());
			int n = in.readInt();
			if (n < 0 || n > 4096) {
				throw new IOException("bad chunk count " + n);
			}
			for (int i = 0; i < n; i++) {
				int x = in.readInt();
				int z = in.readInt();
				long at = in.readLong();
				int len = in.readInt();
				if (len < 0 || len > (8 << 20)) {
					throw new IOException("bad chunk size " + len);
				}
				byte[] data = new byte[len];
				in.readFully(data);
				w.chunks.add(new Chunk(x, z, at, data));
			}
			int m = in.readInt();
			if (m < 0 || m > (1 << 22)) {
				throw new IOException("bad change count " + m);
			}
			for (int i = 0; i < m; i++) {
				w.changes.add(new Change(in.readLong(), in.readLong(), in.readInt(), in.readInt(), in.readLong()));
			}
			int ev = in.readInt();
			if (ev < 0 || ev > (1 << 20)) {
				throw new IOException("bad event count " + ev);
			}
			for (int i = 0; i < ev; i++) {
				long at = in.readLong();
				int kind = in.readInt();
				int len = in.readInt();
				if (len < 0 || len > (1 << 20)) {
					throw new IOException("bad event size " + len);
				}
				byte[] data = new byte[len];
				in.readFully(data);
				w.events.add(new Event(at, kind, data));
			}
			return w;
		} finally {
			inflater.close();
		}
	}
}
