package com.flintclient.client.clips.pov.platform;

import com.flintclient.client.FlintClient;
import com.flintclient.client.clips.pov.PovWorld;
import io.netty.buffer.Unpooled;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * POV particles, as Flashback records them: every particle the game spawns while you play (the server's particle packets, a
 * hit's crits and magic crits, sweeps, damage, totems, eating, potions, explosions, splashes, and every particle the client
 * makes itself) is kept in a short ring with its place and motion, and every block-break effect with its block; a save copies
 * the clip's span into the POV world ({@link #EVENT_PARTICLE}, {@link #EVENT_DESTROY}); the viewer spawns them again in the
 * clip's world as the clip time passes them, so they are seen from the watched player's eyes (and in an export). While the
 * viewer is open the live world's own particles are kept out ({@code PovSoundLevelMixin}). Render thread.
 */
public final class PovParticles {
	static final int EVENT_PARTICLE = 11;
	static final int EVENT_DESTROY = 12;
	private static final int RING_MAX = 30_000;
	private static final long RING_MILLIS = 150_000;
	private static final ArrayDeque<Seen> RING = new ArrayDeque<>();
	private static boolean replaying;
	private static List<Shown> loaded = List.of();
	private static int cursor;
	private static long lastAt = Long.MIN_VALUE;
	private static long tickAt = Long.MIN_VALUE;
	private static boolean ticking;
	static int spawned;

	private PovParticles() {
	}

	/** One particle (options set) or block-break effect (options null) as it was spawned. */
	private record Seen(long at, ParticleOptions options, double x, double y, double z, double dx, double dy, double dz, long pos, int state) {
	}

	/** One recorded particle or break effect, ready to spawn again. */
	private record Shown(long at, ParticleOptions options, double x, double y, double z, double dx, double dy, double dz, long pos, int state) {
	}

	// ---- recording ----

	/** Each particle the game creates ({@code mixin/pov/PovParticleMixin}). */
	public static void particle(ParticleOptions options, double x, double y, double z, double dx, double dy, double dz) {
		if (replaying || options == null || Mc263PovViewer.active() || Minecraft.getInstance().level == null) {
			return;
		}
		keep(new Seen(System.currentTimeMillis(), options, x, y, z, dx, dy, dz, 0, 0));
	}

	/** Each block-break effect ({@code mixin/pov/PovParticleMixin}). */
	public static void destroy(BlockPos pos, BlockState state) {
		if (replaying || Mc263PovViewer.active() || Minecraft.getInstance().level == null) {
			return;
		}
		keep(new Seen(System.currentTimeMillis(), null, 0, 0, 0, 0, 0, 0, pos.asLong(), Block.getId(state)));
	}

	private static void keep(Seen s) {
		synchronized (RING) {
			RING.addLast(s);
			while (RING.size() > RING_MAX || !RING.isEmpty() && s.at - RING.peekFirst().at > RING_MILLIS) {
				RING.removeFirst();
			}
		}
	}

	static void clear() {
		synchronized (RING) {
			RING.clear();
		}
	}

	/** A save: the particles in [{@code start}, {@code end}] (epoch ms) as POV world events. */
	static int capture(long start, long end, List<PovWorld.Event> out, RegistryAccess registries) {
		List<Seen> span = new ArrayList<>();
		synchronized (RING) {
			for (Seen s : RING) {
				if (s.at >= start && s.at <= end) {
					span.add(s);
				}
			}
		}
		int n = 0;
		for (Seen s : span) {
			RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
			try {
				if (s.options == null) {
					buf.writeLong(s.pos);
					buf.writeVarInt(s.state);
					out.add(new PovWorld.Event(s.at, EVENT_DESTROY, bytes(buf)));
				} else {
					ParticleTypes.STREAM_CODEC.encode(buf, s.options);
					buf.writeDouble(s.x);
					buf.writeDouble(s.y);
					buf.writeDouble(s.z);
					buf.writeFloat((float) s.dx);
					buf.writeFloat((float) s.dy);
					buf.writeFloat((float) s.dz);
					out.add(new PovWorld.Event(s.at, EVENT_PARTICLE, bytes(buf)));
				}
				n++;
			} catch (RuntimeException e) {
				// A particle type this world can't encode is left out.
			} finally {
				buf.release();
			}
		}
		return n;
	}

	private static byte[] bytes(RegistryFriendlyByteBuf buf) {
		byte[] b = new byte[buf.readableBytes()];
		buf.getBytes(buf.readerIndex(), b);
		return b;
	}

	// ---- playback ----

	/** The viewer opened a clip: its particles, decoded with the clip world's registries. */
	static void load(PovWorld world, RegistryAccess registries) {
		List<Shown> shown = new ArrayList<>();
		int bad = 0;
		for (PovWorld.Event e : world.events) {
			if (e.kind != EVENT_PARTICLE && e.kind != EVENT_DESTROY) {
				continue;
			}
			RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(e.data), registries);
			try {
				if (e.kind == EVENT_DESTROY) {
					shown.add(new Shown(e.epochMs, null, 0, 0, 0, 0, 0, 0, buf.readLong(), buf.readVarInt()));
				} else {
					ParticleOptions options = ParticleTypes.STREAM_CODEC.decode(buf);
					shown.add(new Shown(e.epochMs, options, buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readFloat(),
						buf.readFloat(), 0, 0));
				}
			} catch (RuntimeException ex) {
				bad++;
			}
		}
		if (bad > 0) {
			FlintClient.LOGGER.debug("Flint: {} POV particles couldn't be read", bad);
		}
		loaded = shown;
		cursor = 0;
		lastAt = Long.MIN_VALUE;
		spawned = 0;
	}

	/**
	 * At clip time {@code at} (wall ms on the clip's tick timeline): the particles since the last call are spawned in the clip's
	 * world; a seek (backwards or more than 1.5 s ahead) only moves the cursor. Also during an export (its frames step the time).
	 */
	static void play(long at, ClientLevel level) {
		List<Shown> list = loaded;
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
		Minecraft mc = Minecraft.getInstance();
		// The clip's particles age one game tick per 50 ms of clip time (PovParticleMixin keeps the real-time tick out while
		// the viewer is open): an export, whose frames step the clip faster or slower than the wall clock, shows each sweep
		// and crit as long as it lasted on the player's screen; a paused clip holds them.
		ticking = true;
		try {
			for (int n = 0; at - tickAt >= 50 && n < 40; n++) {
				tickAt += 50;
				mc.particleEngine.tick();
			}
			if (at - tickAt >= 50) {
				tickAt = at;
			}
		} catch (RuntimeException e) {
			tickAt = at;
		} finally {
			ticking = false;
		}
		replaying = true;
		try {
			while (cursor < list.size() && list.get(cursor).at <= at) {
				Shown s = list.get(cursor++);
				try {
					if (s.options == null) {
						if (level != null) {
							level.addDestroyBlockEffect(BlockPos.of(s.pos), Block.stateById(s.state));
						}
					} else {
						mc.particleEngine.createParticle(s.options, s.x, s.y, s.z, s.dx, s.dy, s.dz);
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
		loaded = List.of();
		cursor = 0;
		lastAt = Long.MIN_VALUE;
		tickAt = Long.MIN_VALUE;
		// 1.21.1: cleared with the level swap back (clearParticles is private here).
	}

	/** Whether the particle engine's own (real-time) tick is kept out now: the viewer ages the clip's particles by clip time. */
	public static boolean holdsRealTimeTick() {
		return !ticking && Mc263PovViewer.active();
	}

	/** Whether a particle being made now is one of the clip's (the live gate lets these through). */
	public static boolean replaying() {
		return replaying;
	}

	public static String qaState() {
		int size;
		synchronized (RING) {
			size = RING.size();
		}
		return "ring=" + size + " loaded=" + loaded.size() + " spawned=" + spawned + " cursor=" + cursor;
	}
}
