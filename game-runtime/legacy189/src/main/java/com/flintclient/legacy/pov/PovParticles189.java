package com.flintclient.legacy.pov;

import com.flintclient.client.clips.pov.PovWorld;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.state.BlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleManager;
import net.minecraft.util.math.BlockPos;

/**
 * POV particles on 1.8.9, as the newer lines' {@code PovParticles}: every particle the game spawns while you play (crits,
 * magic crits, potions, explosions, splashes, the server's particle packets, emitters) and every block-break effect is kept in
 * a short ring; a save copies the clip's span into the POV world (the same event kinds as the newer lines); the viewer spawns
 * them again as the clip plays (and in an export), seen from the watched player's eyes. While the viewer is open the live
 * game's own particles are kept out. Render thread.
 */
public final class PovParticles189 {
	static final int EVENT_PARTICLE = 11;
	static final int EVENT_DESTROY = 12;
	private static final int RING_MAX = 30_000;
	private static final long RING_MILLIS = 150_000;
	private static final ArrayDeque<Seen> RING = new ArrayDeque<>();
	private static boolean replaying;
	private static List<Seen> loaded = new ArrayList<>();
	private static int cursor;
	private static long lastAt = Long.MIN_VALUE;
	private static long tickAt = Long.MIN_VALUE;
	static int spawned;

	private PovParticles189() {
	}

	/** A particle (type id, motion, parameters) or a block-break effect (type -1: position and block state id). */
	private static final class Seen {
		final long at;
		final int type;
		final double x;
		final double y;
		final double z;
		final double dx;
		final double dy;
		final double dz;
		final int[] params;

		Seen(long at, int type, double x, double y, double z, double dx, double dy, double dz, int[] params) {
			this.at = at;
			this.type = type;
			this.x = x;
			this.y = y;
			this.z = z;
			this.dx = dx;
			this.dy = dy;
			this.dz = dz;
			this.params = params;
		}
	}

	// ---- recording ----

	/** Each particle the game makes ({@code mixin/pov/PovParticle189Mixin}): false when it must be kept out (viewer open). */
	public static boolean particle(int type, double x, double y, double z, double dx, double dy, double dz, int[] params) {
		if (replaying) {
			return true;
		}
		if (PovSession189.current() != null) {
			return false;
		}
		if (Minecraft.getInstance().world != null) {
			keep(new Seen(System.currentTimeMillis(), type, x, y, z, dx, dy, dz, params == null ? new int[0] : params.clone()));
		}
		return true;
	}

	/** Each block-break effect: false when it must be kept out (viewer open). */
	public static boolean destroy(BlockPos pos, BlockState state) {
		if (replaying) {
			return true;
		}
		if (PovSession189.current() != null) {
			return false;
		}
		if (Minecraft.getInstance().world != null && state != null) {
			keep(new Seen(System.currentTimeMillis(), -1, pos.getX(), pos.getY(), pos.getZ(), 0, 0, 0,
				new int[] {Block.STATE_REGISTRY.getId(state)}));
		}
		return true;
	}

	private static void keep(Seen s) {
		synchronized (RING) {
			RING.addLast(s);
			while (RING.size() > RING_MAX || !RING.isEmpty() && s.at - RING.peekFirst().at > RING_MILLIS) {
				RING.removeFirst();
			}
		}
	}

	/** A save: the particles in [{@code from}, {@code to}] (epoch ms) as POV world events. */
	static int capture(long from, long to, List<PovWorld.Event> out) {
		List<Seen> span = new ArrayList<>();
		synchronized (RING) {
			for (Seen s : RING) {
				if (s.at >= from && s.at <= to) {
					span.add(s);
				}
			}
		}
		for (Seen s : span) {
			try {
				ByteArrayOutputStream bytes = new ByteArrayOutputStream(48);
				DataOutputStream o = new DataOutputStream(bytes);
				if (s.type < 0) {
					o.writeLong(new BlockPos((int) s.x, (int) s.y, (int) s.z).toLong());
					o.writeInt(s.params[0]);
					out.add(new PovWorld.Event(s.at, EVENT_DESTROY, bytes.toByteArray()));
				} else {
					o.writeInt(s.type);
					o.writeDouble(s.x);
					o.writeDouble(s.y);
					o.writeDouble(s.z);
					o.writeFloat((float) s.dx);
					o.writeFloat((float) s.dy);
					o.writeFloat((float) s.dz);
					o.writeByte(s.params.length);
					for (int p : s.params) {
						o.writeInt(p);
					}
					out.add(new PovWorld.Event(s.at, EVENT_PARTICLE, bytes.toByteArray()));
				}
			} catch (IOException e) {
				// Can't happen in memory.
			}
		}
		return span.size();
	}

	// ---- playback ----

	/** The viewer opened a clip: its particles (1.8.9's own encoding; a newer line's clip has none it can read). */
	static void load(PovWorld world) {
		List<Seen> list = new ArrayList<>();
		if (world != null) {
			for (PovWorld.Event e : world.events) {
				if (e.kind != EVENT_PARTICLE && e.kind != EVENT_DESTROY) {
					continue;
				}
				try {
					DataInputStream in = new DataInputStream(new ByteArrayInputStream(e.data));
					if (e.kind == EVENT_DESTROY) {
						BlockPos pos = BlockPos.fromLong(in.readLong());
						list.add(new Seen(e.epochMs, -1, pos.getX(), pos.getY(), pos.getZ(), 0, 0, 0, new int[] {in.readInt()}));
					} else {
						int type = in.readInt();
						double x = in.readDouble();
						double y = in.readDouble();
						double z = in.readDouble();
						double dx = in.readFloat();
						double dy = in.readFloat();
						double dz = in.readFloat();
						int n = in.readByte();
						int[] params = new int[Math.max(0, n)];
						for (int i = 0; i < params.length; i++) {
							params[i] = in.readInt();
						}
						list.add(new Seen(e.epochMs, type, x, y, z, dx, dy, dz, params));
					}
				} catch (IOException | RuntimeException ex) {
					// One that can't be read is skipped.
				}
			}
		}
		loaded = list;
		cursor = 0;
		lastAt = Long.MIN_VALUE;
		spawned = 0;
	}

	/**
	 * At clip time {@code at} (wall ms on the clip's tick timeline): the particles since the last call, spawned in the clip's
	 * own particle manager ({@code into}, the one the POV draws), which ages one game tick per 50 ms of clip time (so a paused
	 * clip holds them and an export ages them frame by frame); a jump only moves on.
	 */
	static void play(long at, ParticleManager into) {
		List<Seen> list = loaded;
		if (lastAt == Long.MIN_VALUE || at < lastAt || at - lastAt > 1500) {
			int i = 0;
			while (i < list.size() && list.get(i).at <= at) {
				i++;
			}
			cursor = i;
			lastAt = at;
			tickAt = at;
			return;
		}
		if (into == null) {
			lastAt = at;
			return;
		}
		while (at - tickAt >= 50) {
			tickAt += 50;
			try {
				into.tick();
			} catch (RuntimeException e) {
				// A particle that can't age here: the rest wait for the next tick.
				break;
			}
		}
		replaying = true;
		try {
			while (cursor < list.size() && list.get(cursor).at <= at) {
				Seen s = list.get(cursor++);
				try {
					if (s.type < 0) {
						BlockState state = Block.STATE_REGISTRY.get(s.params[0]);
						if (state != null) {
							into.addBlockMiningParticles(new BlockPos((int) s.x, (int) s.y, (int) s.z), state);
						}
					} else {
						into.addParticle(s.type, s.x, s.y, s.z, s.dx, s.dy, s.dz, s.params);
					}
					spawned++;
				} catch (RuntimeException e) {
					// One that can't be shown here is skipped.
				}
			}
		} finally {
			replaying = false;
		}
		lastAt = at;
	}

	static void close() {
		loaded = new ArrayList<>();
		cursor = 0;
		lastAt = Long.MIN_VALUE;
		tickAt = Long.MIN_VALUE;
	}

	public static String qaState() {
		int size;
		synchronized (RING) {
			size = RING.size();
		}
		return "ring=" + size + " loaded=" + loaded.size() + " spawned=" + spawned + " cursor=" + cursor;
	}
}
