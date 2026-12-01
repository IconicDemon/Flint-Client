package com.flintclient.client.clips.pov.platform;

import com.flintclient.client.FlintClient;
import com.flintclient.client.clips.pov.PovWorld;
import com.flintclient.client.mixin.pov.PovSoundInstanceAccessor;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

/**
 * POV game sound, after Flashback (which records what the client heard and replays it in the world): every one-shot sound the
 * game plays while you play (the server's sounds for everyone near you and the client's own: footsteps, hits, eating, blocks)
 * is kept in a short ring with where it played; a save copies the clip's span into the POV world as {@link #EVENT_SOUND}
 * events; the viewer plays them again at their places as the clip time passes them, so they are heard from the watched
 * player's eyes (Minecraft's listener follows the camera). While the viewer is open nothing from the live world is heard or
 * seen: its sounds, sound and particle packets and particles are dropped ({@link #liveMuted}), and live sounds come back when
 * it closes. Music and the menus' own clicks are not recorded.
 */
public final class PovSound {
	static final int EVENT_SOUND = 2;
	/** At most this many sounds are kept (a busy fight plays a few hundred a minute). */
	private static final int RING_MAX = 6000;
	private static final long RING_MILLIS = 150_000;
	private static final ArrayDeque<Heard> RING = new ArrayDeque<>();
	/** A sound being played by the viewer (the live-world gate lets only these through). */
	private static boolean replaying;
	private static List<Heard> loaded = List.of();
	private static int cursor;
	private static long lastAt = Long.MIN_VALUE;
	/** Sounds the viewer played this session, and live sounds and particles it kept out (QA). */
	static int played;
	static int blocked;

	private PovSound() {
	}

	/** One sound as heard: what, from which source, where, how loud and high, and how it fades with distance. */
	record Heard(long at, String id, String source, double x, double y, double z, float volume, float pitch, boolean relative,
		int attenuation) {
	}

	// ---------------------------------------------------------------- recording

	/** Each sound the game starts ({@code mixin/pov/PovSoundMixin}): kept while playing, never while the viewer is open. */
	public static void heard(SoundInstance sound) {
		if (Mc263PovViewer.active() || !(sound instanceof AbstractSoundInstance a) || sound instanceof TickableSoundInstance
			|| sound.isLooping()) {
			return;
		}
		SoundSource source = sound.getSource();
		if (source == SoundSource.MUSIC || source == SoundSource.MASTER && sound.isRelative()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || mc.player == null) {
			return;
		}
		PovSoundInstanceAccessor f = (PovSoundInstanceAccessor) a;
		long now = System.currentTimeMillis();
		synchronized (RING) {
			RING.addLast(new Heard(now, sound.getLocation().toString(), source.getName(), sound.getX(), sound.getY(), sound.getZ(),
				f.flint$volume(), f.flint$pitch(), sound.isRelative(), sound.getAttenuation() == SoundInstance.Attenuation.NONE ? 0 : 1));
			while (RING.size() > RING_MAX || !RING.isEmpty() && now - RING.peekFirst().at > RING_MILLIS) {
				RING.removeFirst();
			}
		}
	}

	/** The world changed: what was heard there is gone. */
	static void clear() {
		synchronized (RING) {
			RING.clear();
		}
	}

	/** A save: the sounds heard in [{@code start}, {@code end}] (epoch ms) as POV world events, oldest first. */
	static int capture(long start, long end, List<PovWorld.Event> out) {
		List<Heard> span = new ArrayList<>();
		synchronized (RING) {
			for (Heard h : RING) {
				if (h.at >= start && h.at <= end) {
					span.add(h);
				}
			}
		}
		for (Heard h : span) {
			out.add(new PovWorld.Event(h.at, EVENT_SOUND, encode(h)));
		}
		return span.size();
	}

	static byte[] encode(Heard h) {
		try {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream(64);
			DataOutputStream out = new DataOutputStream(bytes);
			out.writeUTF(h.id);
			out.writeUTF(h.source);
			out.writeDouble(h.x);
			out.writeDouble(h.y);
			out.writeDouble(h.z);
			out.writeFloat(h.volume);
			out.writeFloat(h.pitch);
			out.writeBoolean(h.relative);
			out.writeByte(h.attenuation);
			return bytes.toByteArray();
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	static Heard decode(long at, byte[] data) throws IOException {
		DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
		return new Heard(at, in.readUTF(), in.readUTF(), in.readDouble(), in.readDouble(), in.readDouble(), in.readFloat(), in.readFloat(),
			in.readBoolean(), in.readByte());
	}

	// ---------------------------------------------------------------- playback

	/** The viewer opened a clip: its sounds, and the live world's sounds stopped (they stay out until it closes). */
	static void load(PovWorld world) {
		List<Heard> sounds = new ArrayList<>();
		for (PovWorld.Event e : world.events) {
			if (e.kind == EVENT_SOUND) {
				try {
					sounds.add(decode(e.epochMs, e.data));
				} catch (IOException ex) {
					FlintClient.LOGGER.debug("Flint: a POV sound couldn't be read", ex);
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

	/** The recorded sounds of a clip, for an export's mix. */
	static List<Heard> loaded() {
		return loaded;
	}

	/**
	 * Each frame at clip time {@code at} (epoch ms): while playing, the sounds since the last frame play at their places; a
	 * seek, a pause or the clip's start just moves the cursor (no burst of sounds).
	 */
	static void play(long at, boolean playing) {
		List<Heard> sounds = loaded;
		boolean jump = lastAt == Long.MIN_VALUE || at < lastAt || at - lastAt > 1500;
		if (jump || !playing) {
			if (jump) {
				int i = 0;
				while (i < sounds.size() && sounds.get(i).at <= at) {
					i++;
				}
				cursor = i;
			} else {
				while (cursor < sounds.size() && sounds.get(cursor).at <= at) {
					cursor++;
				}
			}
			lastAt = at;
			return;
		}
		while (cursor < sounds.size() && sounds.get(cursor).at <= at) {
			start(sounds.get(cursor++));
		}
		lastAt = at;
	}

	private static void start(Heard h) {
		ResourceLocation id = ResourceLocation.tryParse(h.id);
		if (id == null) {
			return;
		}
		SoundSource source = SoundSource.MASTER;
		for (SoundSource s : SoundSource.values()) {
			if (s.getName().equals(h.source)) {
				source = s;
			}
		}
		SimpleSoundInstance sound = new SimpleSoundInstance(id, source, h.volume, h.pitch, RandomSource.create(), false, 0,
			h.attenuation == 0 ? SoundInstance.Attenuation.NONE : SoundInstance.Attenuation.LINEAR, h.x, h.y, h.z, h.relative);
		replaying = true;
		try {
			Minecraft.getInstance().getSoundManager().play(sound);
			played++;
		} catch (RuntimeException e) {
			FlintClient.LOGGER.debug("Flint: a POV sound couldn't play", e);
		} finally {
			replaying = false;
		}
	}

	/** The viewer closed: its sounds stop; the live world is heard again from here on. */
	static void close() {
		loaded = List.of();
		cursor = 0;
		lastAt = Long.MIN_VALUE;
		Minecraft.getInstance().getSoundManager().stop();
	}

	// ---------------------------------------------------------------- the live world kept out

	/**
	 * Whether {@code sound} may start now: always, unless the viewer is open and it is a sound in the world that isn't one of the
	 * clip's (the interface's own clicks, which play at the listener, still do).
	 */
	public static boolean allowSound(SoundInstance sound) {
		if (replaying || !Mc263PovViewer.active() || sound.isRelative() && sound.getAttenuation() == SoundInstance.Attenuation.NONE) {
			return true;
		}
		blocked++;
		return false;
	}

	/** Whether {@code level}'s sounds and particles are kept out: the viewer is open and it isn't the clip's level. */
	public static boolean liveMuted(ClientLevel level) {
		Mc263PovViewer.Session s = Mc263PovViewer.session();
		if (s == null || s.level == null || level == s.level) {
			return false;
		}
		blocked++;
		return true;
	}

	/** Whether {@code listener}'s sound, particle and world-effect packets are dropped: the viewer is open and it's the live one. */
	public static boolean livePackets(ClientPacketListener listener) {
		Mc263PovViewer.Session s = Mc263PovViewer.session();
		if (s == null || listener == s.listener) {
			return false;
		}
		blocked++;
		return true;
	}

	// ---------------------------------------------------------------- export

	/** Sounds in the last export's mix (QA). */
	static int exported;

	/**
	 * An export starts: the clip's sounds as {@code watching} heard them, mixed into a PCM file beside the video (the engine
	 * muxes it in as it encodes, then the file is left for the export to delete); null when there is no sound to add.
	 */
	static java.nio.file.Path exportBegin(java.nio.file.Path video, int fps, int frames, long clipStartEpochMs,
		com.flintclient.client.clips.pov.PovTimeline timeline, String watching) {
		com.flintclient.client.clips.pov.PovTimeline.Actor ears = timeline == null ? null : timeline.actor(watching);
		if (ears == null) {
			return null;
		}
		java.nio.file.Path out = video.resolveSibling(video.getFileName() + ".pcm");
		try {
			long t0 = System.nanoTime();
			exported = new PovSoundMix(fps, frames, clipStartEpochMs, timeline, ears).write(loaded, out);
			FlintClient.LOGGER.info("Flint: POV export sound: {} of {} sounds mixed in {} ms", exported, loaded.size(),
				(System.nanoTime() - t0) / 1_000_000);
			out.toFile().deleteOnExit();
			return out;
		} catch (java.io.IOException | RuntimeException e) {
			FlintClient.LOGGER.warn("Flint: POV export sound couldn't be mixed; the video will be silent", e);
			return null;
		}
	}

	/** QA: what the viewer's sound did this session. */
	public static String qaState() {
		int size;
		synchronized (RING) {
			size = RING.size();
		}
		return "ring=" + size + " loaded=" + loaded.size() + " played=" + played + " blocked=" + blocked + " cursor=" + cursor + " exported=" + exported;
	}
}
