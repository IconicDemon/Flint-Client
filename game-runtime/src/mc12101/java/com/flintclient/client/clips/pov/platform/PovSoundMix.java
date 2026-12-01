package com.flintclient.client.clips.pov.platform;

import com.flintclient.client.FlintClient;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.flintclient.client.clips.pov.PovTimeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import org.lwjgl.stb.STBVorbis;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/**
 * POV export's sound: the clip's recorded sounds ({@link PovSound}) mixed offline into the 48 kHz stereo PCM the clip engine
 * muxes with the video ({@code FrameSink.Spec.audioPcm}), written before the export starts (the engine reads it alongside the
 * frames). Each sound is placed against the watched player's eyes at its moment (the POV timeline), as Minecraft hears it: its
 * pack's file (decoded with the game's own Vorbis decoder), its volume and pitch, linear fall-off over 16 blocks per unit of
 * volume, and an equal-power pan from the side it is on. Game thread.
 */
final class PovSoundMix {
	static final int RATE = 48_000;
	private final int fps;
	private final int frames;
	private final long clipStartEpochMs;
	private final PovTimeline timeline;
	private final PovTimeline.Actor ears;
	private final PovTimeline.Pose pose = new PovTimeline.Pose();
	private final Map<ResourceLocation, short[][]> decoded = new HashMap<>();
	private final Map<ResourceLocation, Integer> rates = new HashMap<>();

	PovSoundMix(int fps, int frames, long clipStartEpochMs, PovTimeline timeline, PovTimeline.Actor ears) {
		this.fps = fps;
		this.frames = frames;
		this.clipStartEpochMs = clipStartEpochMs;
		this.timeline = timeline;
		this.ears = ears;
	}

	/** Mixes the sounds of the exported span into {@code out} (raw s16le stereo, 48 kHz); returns how many were mixed. */
	int write(List<PovSound.Heard> sounds, Path out) throws IOException {
		int samples = (int) Math.ceil(frames / (double) fps * RATE);
		float[] left = new float[samples];
		float[] right = new float[samples];
		Minecraft mc = Minecraft.getInstance();
		SoundManager manager = mc.getSoundManager();
		RandomSource random = RandomSource.create(42);
		int mixed = 0;
		for (PovSound.Heard h : sounds) {
			double t = (timeline.playMsAt(h.at()) + timeline.startEpochMs - clipStartEpochMs) / 1000.0; // by tick, as the motion
			if (t < 0 || t >= frames / (double) fps) {
				continue;
			}
			ResourceLocation id = ResourceLocation.tryParse(h.id());
			WeighedSoundEvents event = id == null ? null : manager.getSoundEvent(id);
			if (event == null) {
				continue;
			}
			Sound sound = event.getSound(random);
			if (sound == null || sound == SoundManager.EMPTY_SOUND || sound == SoundManager.INTENTIONALLY_EMPTY_SOUND) {
				continue;
			}
			short[][] pcm = decode(sound.getPath());
			if (pcm == null) {
				continue;
			}
			int rate = rates.get(sound.getPath());
			float volume = Math.min(1.0F, h.volume() * sound.getVolume().sample(random));
			float pitch = Math.max(0.5F, Math.min(2.0F, h.pitch() * sound.getPitch().sample(random)));
			// Where it is against the camera at its moment.
			timeline.sample(ears, timeline.playMsAt(h.at()), pose);
			float gainL;
			float gainR;
			if (h.relative() || h.attenuation() == 0) {
				gainL = gainR = volume * 0.7071F;
			} else {
				double dx = h.x() - pose.x;
				double dy = h.y() - (pose.y + pose.eye);
				double dz = h.z() - pose.z;
				double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
				double reach = Math.max(1.0F, h.volume()) * 16.0;
				double fall = Math.max(0, 1 - dist / reach);
				double yaw = Math.toRadians(pose.headYaw);
				// Facing (-sin, cos); the right hand side (-cos, -sin).
				double side = dist < 1e-3 ? 0 : (dx * -Math.cos(yaw) + dz * -Math.sin(yaw)) / Math.max(1e-3, Math.sqrt(dx * dx + dz * dz));
				double angle = (side + 1) * Math.PI / 4;
				gainL = (float) (volume * fall * Math.cos(angle));
				gainR = (float) (volume * fall * Math.sin(angle));
			}
			if (gainL <= 0.0005F && gainR <= 0.0005F) {
				continue;
			}
			// Resampled to 48 kHz at its pitch (linear), mono for a placed sound.
			double step = rate * pitch / (double) RATE;
			int at = (int) (t * RATE);
			short[] a = pcm[0];
			short[] b = pcm.length > 1 ? pcm[1] : pcm[0];
			for (int i = 0; at + i < samples; i++) {
				double src = i * step;
				int k = (int) src;
				if (k + 1 >= a.length) {
					break;
				}
				double frac = src - k;
				float l = (float) (a[k] + (a[k + 1] - a[k]) * frac) / 32768F;
				float r = (float) (b[k] + (b[k + 1] - b[k]) * frac) / 32768F;
				if (!h.relative() && h.attenuation() != 0) {
					float mono = (l + r) * 0.5F;
					l = mono;
					r = mono;
				}
				left[at + i] += l * gainL;
				right[at + i] += r * gainR;
			}
			mixed++;
		}
		// The whole mix under -3 dBFS by a look-ahead limiter first (no harmonics for the AAC encoder to overshoot on).
		com.flintclient.client.clips.pov.PovLimiter.apply(left, right, samples, RATE);
		try (OutputStream o = new BufferedOutputStream(Files.newOutputStream(out), 1 << 16)) {
			byte[] buf = new byte[4096];
			int n = 0;
			for (int i = 0; i < samples; i++) {
				short l = (short) Math.max(-32768, Math.min(32767, Math.round(soft(left[i]) * 32767)));
				short r = (short) Math.max(-32768, Math.min(32767, Math.round(soft(right[i]) * 32767)));
				buf[n++] = (byte) l;
				buf[n++] = (byte) (l >> 8);
				buf[n++] = (byte) r;
				buf[n++] = (byte) (r >> 8);
				if (n == buf.length) {
					o.write(buf, 0, n);
					n = 0;
				}
			}
			o.write(buf, 0, n);
		}
		return mixed;
	}

	/** {@code path}'s Vorbis file (sounds/....ogg in the packs), as one array per channel; null if it can't be read. */
	private short[][] decode(ResourceLocation path) {
		if (decoded.containsKey(path)) {
			return decoded.get(path);
		}
		short[][] out = null;
		try (InputStream in = Minecraft.getInstance().getResourceManager().open(path)) {
			byte[] bytes = in.readAllBytes();
			ByteBuffer data = MemoryUtil.memAlloc(bytes.length);
			try (MemoryStack stack = MemoryStack.stackPush()) {
				data.put(bytes).flip();
				// The pull decoder into our own buffer: nothing the library allocated is freed by us (its one-call decode hands
				// back memory whose allocator differs between LWJGL versions; freeing it the wrong way crashed the game).
				IntBuffer error = stack.mallocInt(1);
				long vorbis = STBVorbis.stb_vorbis_open_memory(data, error, null);
				if (vorbis != 0) {
					try {
						org.lwjgl.stb.STBVorbisInfo info = org.lwjgl.stb.STBVorbisInfo.malloc(stack);
						STBVorbis.stb_vorbis_get_info(vorbis, info);
						int ch = Math.max(1, info.channels());
						int total = Math.max(0, STBVorbis.stb_vorbis_stream_length_in_samples(vorbis));
						ShortBuffer pcm = MemoryUtil.memAllocShort(Math.max(1, total * ch));
						try {
							int n = STBVorbis.stb_vorbis_get_samples_short_interleaved(vorbis, ch, pcm);
							out = new short[Math.min(2, ch)][Math.max(0, n)];
							for (int i = 0; i < n; i++) {
								out[0][i] = pcm.get(i * ch);
								if (out.length > 1) {
									out[1][i] = pcm.get(i * ch + 1);
								}
							}
							rates.put(path, info.sample_rate());
						} finally {
							MemoryUtil.memFree(pcm);
						}
					} finally {
						STBVorbis.stb_vorbis_close(vorbis);
					}
				}
			} finally {
				MemoryUtil.memFree(data);
			}
		} catch (IOException | RuntimeException e) {
			FlintClient.LOGGER.debug("Flint: POV export couldn't read the sound {}", path, e);
		}
		decoded.put(path, out);
		return out;
	}

	/** Below this the mix passes untouched (-3 dBFS). */
	static final float KNEE = 0.708F;
	/** The ceiling the mix never reaches (-2 dBFS: under -1 dB after the AAC encoder's own overshoot, measured at +0.7 dB). */
	static final float CEILING = 0.794F;

	/**
	 * The summed mix's headroom: a static soft clip, linear up to {@link #KNEE}, then a tanh curve that approaches {@link #CEILING}
	 * and never passes it. Per sample, with no gain riding over time, so a loud hit is rounded off without any pumping.
	 */
	static float soft(float x) {
		float a = Math.abs(x);
		if (a <= KNEE) {
			return x;
		}
		float room = CEILING - KNEE;
		float y = KNEE + room * (float) Math.tanh((a - KNEE) / room);
		return x < 0 ? -y : y;
	}
}
