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
import net.minecraft.client.Minecraft;
import net.minecraft.client.sound.instance.SimpleSoundInstance;
import net.minecraft.client.sound.instance.SoundInstance;
import net.minecraft.client.sound.instance.TickableSoundInstance;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.resource.Identifier;
import net.minecraft.world.World;

/**
 * POV game sound on 1.8.9, as on the newer lines' {@code PovSound}: every one-shot sound the game plays while you play is kept in
 * a short ring with where it played; a save copies the clip's span into the POV world as sound events (the same kind and
 * encoding as the newer lines); the viewer plays them at their places as the clip plays, heard from the watched player's eyes
 * (the sound listener follows the watched copy while the viewer is open). While the viewer is open the live world (still
 * ticking) makes no sound and no particles in it; live sounds come back on close.
 */
public final class PovSound189 {
	/** The newer lines' sound event kind ({@code PovSound.EVENT_SOUND}). */
	static final int EVENT_SOUND = 2;
	private static final int RING_MAX = 6000;
	private static final long RING_MILLIS = 150_000;
	private static final ArrayDeque<Heard> RING = new ArrayDeque<>();
	private static boolean replaying;
	private static List<Heard> loaded = new ArrayList<>();
	private static int cursor;
	private static long lastAt = Long.MIN_VALUE;
	static int played;
	static int blocked;

	private PovSound189() {
	}

	static final class Heard {
		final long at;
		final String id;
		final double x;
		final double y;
		final double z;
		final float volume;
		final float pitch;
		final boolean relative;

		Heard(long at, String id, double x, double y, double z, float volume, float pitch, boolean relative) {
			this.at = at;
			this.id = id;
			this.x = x;
			this.y = y;
			this.z = z;
			this.volume = volume;
			this.pitch = pitch;
			this.relative = relative;
		}
	}

	// ---- recording ----

	/** Each sound the game asks to play ({@code mixin/pov/PovSound189Mixin}): kept while playing, never while viewing. */
	public static void heard(SoundInstance sound) {
		if (PovSession189.current() != null || sound == null || sound instanceof TickableSoundInstance || sound.isLooping()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc.world == null || mc.player == null) {
			return;
		}
		boolean relative = sound.getAttenuationType() == SoundInstance.Attenuation.NONE;
		if (relative && sound.getLocation().getPath().startsWith("gui.")) {
			// The menus' own clicks.
			return;
		}
		long now = System.currentTimeMillis();
		synchronized (RING) {
			RING.addLast(new Heard(now, sound.getLocation().toString(), sound.getX(), sound.getY(), sound.getZ(), sound.getVolume(),
				sound.getPitch(), relative));
			while (RING.size() > RING_MAX || !RING.isEmpty() && now - RING.peekFirst().at > RING_MILLIS) {
				RING.removeFirst();
			}
		}
	}

	/** A save: the sounds heard in [{@code from}, {@code to}] (epoch ms) as POV world events, oldest first. */
	static int capture(long from, long to, List<PovWorld.Event> out) {
		List<Heard> span = new ArrayList<>();
		synchronized (RING) {
			for (Heard h : RING) {
				if (h.at >= from && h.at <= to) {
					span.add(h);
				}
			}
		}
		for (Heard h : span) {
			out.add(new PovWorld.Event(h.at, EVENT_SOUND, encode(h)));
		}
		return span.size();
	}

	// The newer lines' encoding: id, source, x, y, z, volume, pitch, relative, attenuation.
	private static byte[] encode(Heard h) {
		try {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream(64);
			DataOutputStream out = new DataOutputStream(bytes);
			out.writeUTF(h.id);
			out.writeUTF("master");
			out.writeDouble(h.x);
			out.writeDouble(h.y);
			out.writeDouble(h.z);
			out.writeFloat(h.volume);
			out.writeFloat(h.pitch);
			out.writeBoolean(h.relative);
			out.writeByte(h.relative ? 0 : 1);
			return bytes.toByteArray();
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private static Heard decode(long at, byte[] data) throws IOException {
		DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
		String id = in.readUTF();
		in.readUTF();
		double x = in.readDouble();
		double y = in.readDouble();
		double z = in.readDouble();
		float volume = in.readFloat();
		float pitch = in.readFloat();
		boolean relative = in.readBoolean();
		int attenuation = in.readByte();
		return new Heard(at, id, x, y, z, volume, pitch, relative || attenuation == 0);
	}

	// ---- playback ----

	/** The viewer opened a clip: its sounds; the live world's sounds stop (and stay out until it closes). */
	static void load(PovWorld world) {
		List<Heard> sounds = new ArrayList<>();
		if (world != null) {
			for (PovWorld.Event e : world.events) {
				if (e.kind == EVENT_SOUND) {
					try {
						sounds.add(decode(e.epochMs, e.data));
					} catch (IOException ex) {
						// A sound that can't be read is skipped.
					}
				}
			}
		}
		loaded = sounds;
		cursor = 0;
		lastAt = Long.MIN_VALUE;
		played = 0;
		blocked = 0;
		Minecraft.getInstance().getSoundManager().stop();
	}

	/**
	 * While the clip plays, at clip time {@code at} (epoch ms): the sounds since the last call play at their places; a seek
	 * (backwards, or more than 1.5 s ahead) only moves the cursor.
	 */
	static void play(long at) {
		List<Heard> sounds = loaded;
		if (lastAt == Long.MIN_VALUE || at < lastAt || at - lastAt > 1500) {
			int i = 0;
			while (i < sounds.size() && sounds.get(i).at <= at) {
				i++;
			}
			cursor = i;
			lastAt = at;
			return;
		}
		while (cursor < sounds.size() && sounds.get(cursor).at <= at) {
			start(sounds.get(cursor++));
		}
		lastAt = at;
	}

	private static void start(Heard h) {
		Identifier id = new Identifier(h.id);
		Minecraft mc = Minecraft.getInstance();
		SoundInstance sound = h.relative ? SimpleSoundInstance.of(id, h.pitch) : new SimpleSoundInstance(id, h.volume, h.pitch, (float) h.x,
			(float) h.y, (float) h.z);
		replaying = true;
		try {
			mc.getSoundManager().play(sound);
			played++;
		} catch (RuntimeException e) {
			// A sound the packs don't have is skipped.
		} finally {
			replaying = false;
		}
	}

	/** The viewer closed: its sounds stop; the live world is heard again from here on. */
	static void close() {
		loaded = new ArrayList<>();
		cursor = 0;
		lastAt = Long.MIN_VALUE;
		Minecraft.getInstance().getSoundManager().stop();
	}

	/** The open clip's sounds (an export mixes them). */
	static List<Heard> loaded() {
		return loaded;
	}

	// ---- the live world kept out ----

	/** Whether a sound may start: always, unless the viewer is open and it isn't one of the clip's (menu clicks still play). */
	public static boolean allowSound(SoundInstance sound) {
		if (replaying || PovSession189.current() == null
			|| sound != null && sound.getAttenuationType() == SoundInstance.Attenuation.NONE && sound.getLocation().getPath().startsWith("gui.")) {
			return true;
		}
		blocked++;
		return false;
	}

	/** Whether {@code world}'s particles and world effects are kept out: the viewer is open and it is the live world. */
	public static boolean liveMuted(World world) {
		if (PovSession189.current() == null || world != Minecraft.getInstance().world) {
			return false;
		}
		blocked++;
		return true;
	}

	/** Who the sound listener follows: the watched player's copy while the viewer is open (if it is a player), else {@code player}. */
	public static PlayerEntity listener(PlayerEntity player) {
		PovSession189 s = PovSession189.current();
		Entity watched = s == null ? null : s.watchedCopy();
		return watched instanceof PlayerEntity ? (PlayerEntity) watched : player;
	}

	public static String qaState() {
		int size;
		synchronized (RING) {
			size = RING.size();
		}
		return "ring=" + size + " loaded=" + loaded.size() + " played=" + played + " blocked=" + blocked + " cursor=" + cursor;
	}
}
