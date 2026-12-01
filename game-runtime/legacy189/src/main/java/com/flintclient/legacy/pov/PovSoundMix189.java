package com.flintclient.legacy.pov;

import com.flintclient.client.clips.pov.PovTimeline;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.sound.sampled.AudioFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sound.Sound;
import net.minecraft.client.sound.SoundPool;
import net.minecraft.resource.Identifier;
import paulscode.sound.SoundBuffer;
import paulscode.sound.codecs.CodecJOrbis;

/**
 * POV export's sound on 1.8.9, as the newer lines' {@code PovSoundMix}: the clip's recorded sounds ({@link PovSound189}) mixed
 * into the 48 kHz stereo PCM the clip engine muxes with the video, placed against the watched player's eyes at each sound's
 * moment (the POV timeline): the packs' Vorbis file decoded with the JOrbis codec Minecraft 1.8.9 plays its sounds with, the
 * volume and pitch, linear fall-off over 16 blocks per unit of volume and an equal-power pan. Render thread, before the export.
 */
final class PovSoundMix189 {
	static final int RATE = 48_000;
	private final int fps;
	private final int frames;
	private final long clipStartEpochMs;
	private final PovTimeline timeline;
	private final PovTimeline.Actor ears;
	private final PovTimeline.Pose pose = new PovTimeline.Pose();
	private final Map<Identifier, short[][]> decoded = new HashMap<>();
	private final Map<Identifier, Integer> rates = new HashMap<>();

	PovSoundMix189(int fps, int frames, long clipStartEpochMs, PovTimeline timeline, PovTimeline.Actor ears) {
		this.fps = fps;
		this.frames = frames;
		this.clipStartEpochMs = clipStartEpochMs;
		this.timeline = timeline;
		this.ears = ears;
	}

	/** The open clip's sounds as the watched player heard them, into a PCM file beside {@code video}; null when there are none. */
	static Path forExport(PovSession189 session, Path video, int fps, int frames) {
		List<PovSound189.Heard> sounds = PovSound189.loaded();
		if (sounds.isEmpty() || session.who() == null) {
			return null;
		}
		Path out = video.resolveSibling(video.getFileName() + ".pcm");
		try {
			long t0 = System.nanoTime();
			int n = new PovSoundMix189(fps, frames, session.saved.clipStartEpochMs, session.timeline, session.who()).write(sounds, out);
			org.apache.logging.log4j.LogManager.getLogger("Flint").info("Flint: POV export sound: " + n + " of " + sounds.size()
				+ " sounds mixed in " + (System.nanoTime() - t0) / 1_000_000 + " ms");
			out.toFile().deleteOnExit();
			return out;
		} catch (IOException | RuntimeException e) {
			org.apache.logging.log4j.LogManager.getLogger("Flint").warn("Flint: POV export sound couldn't be mixed; the video will be silent", e);
			return null;
		}
	}

	int write(List<PovSound189.Heard> sounds, Path out) throws IOException {
		int samples = (int) Math.ceil(frames / (double) fps * RATE);
		float[] left = new float[samples];
		float[] right = new float[samples];
		int mixed = 0;
		for (PovSound189.Heard h : sounds) {
			double t = (timeline.playMsAt(h.at) + timeline.startEpochMs - clipStartEpochMs) / 1000.0; // by tick, as the motion
			if (t < 0 || t >= frames / (double) fps) {
				continue;
			}
			SoundPool pool = Minecraft.getInstance().getSoundManager().get(new Identifier(h.id));
			Sound sound = pool == null ? null : pool.get();
			if (sound == null) {
				continue;
			}
			Identifier path = sound.getLocation();
			short[][] pcm = decode(path);
			if (pcm == null) {
				continue;
			}
			int rate = rates.get(path);
			float volume = (float) Math.min(1.0, h.volume * sound.getVolume());
			float pitch = (float) Math.max(0.5, Math.min(2.0, h.pitch * sound.getPitch()));
			float gainL;
			float gainR;
			if (h.relative) {
				gainL = volume * 0.7071F;
				gainR = gainL;
			} else {
				timeline.sample(ears, timeline.playMsAt(h.at), pose);
				double dx = h.x - pose.x;
				double dy = h.y - (pose.y + pose.eye);
				double dz = h.z - pose.z;
				double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
				double fall = Math.max(0, 1 - dist / (Math.max(1.0F, h.volume) * 16.0));
				double yaw = Math.toRadians(pose.headYaw);
				double flat = Math.sqrt(dx * dx + dz * dz);
				double side = flat < 1e-3 ? 0 : (dx * -Math.cos(yaw) + dz * -Math.sin(yaw)) / flat;
				double angle = (side + 1) * Math.PI / 4;
				gainL = (float) (volume * fall * Math.cos(angle));
				gainR = (float) (volume * fall * Math.sin(angle));
			}
			if (gainL <= 0.0005F && gainR <= 0.0005F) {
				continue;
			}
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
				if (!h.relative) {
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

	/** {@code path}'s Vorbis file through 1.8.9's own JOrbis codec, one array per channel; null if it can't be read. */
	private short[][] decode(Identifier path) {
		if (decoded.containsKey(path)) {
			return decoded.get(path);
		}
		short[][] out = null;
		CodecJOrbis codec = new CodecJOrbis();
		try {
			// The codec reads a URL; this one opens the packs' resource, as Minecraft's own sound engine does.
			URL url = new URL(null, "flintpov:" + path, new URLStreamHandler() {
				@Override
				protected URLConnection openConnection(URL u) {
					return new URLConnection(u) {
						@Override
						public void connect() {
						}

						@Override
						public InputStream getInputStream() throws IOException {
							return Minecraft.getInstance().getResourceManager().getResource(path).asStream();
						}
					};
				}
			});
			if (codec.initialize(url)) {
				SoundBuffer buffer = codec.readAll();
				if (buffer != null && buffer.audioData != null) {
					AudioFormat format = buffer.audioFormat;
					int ch = Math.max(1, format.getChannels());
					boolean big = format.isBigEndian();
					byte[] d = buffer.audioData;
					int n = d.length / (2 * ch);
					out = new short[Math.min(2, ch)][n];
					for (int i = 0; i < n; i++) {
						for (int c = 0; c < out.length; c++) {
							int o = (i * ch + c) * 2;
							out[c][i] = big ? (short) (d[o] << 8 | d[o + 1] & 0xFF) : (short) (d[o + 1] << 8 | d[o] & 0xFF);
						}
					}
					rates.put(path, (int) format.getSampleRate());
				}
			}
		} catch (IOException | RuntimeException e) {
			// A sound that can't be read is left out.
		} finally {
			codec.cleanup();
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
