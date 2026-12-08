package com.flintclient.legacy;

import com.flintclient.client.season.music.WinterMusic;
import com.flintclient.client.season.music.WinterMusicPlayer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sound.SoundCategory;
import net.minecraft.client.sound.instance.AbstractTickableSoundInstance;
import net.minecraft.client.sound.instance.SoundInstance;
import net.minecraft.resource.Identifier;

/**
 * Winter Music on 1.8.9 (the shared {@code season.music.WinterMusic} decides; this plays): two voices, each one track streamed
 * by the sound manager from the jar ({@code flintclient:winter_music.N}, "stream": true in sounds.json, the music category, so
 * Minecraft's Master and Music sliders apply). Each voice is a tickable sound whose volume the sound manager reads again every
 * tick, so a crossfade is the field moving. The vanilla music ticker waits while Flint's music plays
 * ({@code mixin/WinterMusicTicker189Mixin}). Called from {@link Flint#tick}, guarded: a failure turns it off, never the game.
 */
public final class WinterMusic189 implements WinterMusicPlayer.Out {
	private static final org.apache.logging.log4j.Logger LOG = Flint.LOG;
	private static final WinterMusic189 OUT = new WinterMusic189();
	private static boolean failed;

	private final Voice[] voices = new Voice[2];

	private WinterMusic189() {
	}

	/** Every client tick, the title screen included; in a world (once the music has faded out) one test and nothing else. */
	static void tick(Minecraft mc) {
		if (failed) {
			return;
		}
		try {
			// A world, or one being made or loaded (the integrated server is up): no music.
			boolean inWorld = mc.world != null || mc.isIntegratedServerRunning();
			float vanilla = inWorld ? 0 : mc.options.getSoundCategoryVolume(SoundCategory.MASTER) * mc.options.getSoundCategoryVolume(SoundCategory.MUSIC);
			WinterMusic.tick(OUT, inWorld, vanilla);
		} catch (RuntimeException | LinkageError e) {
			failed = true;
			LOG.warn("Flint winter music: stopped after an error; Minecraft's own menu music plays", e);
			try {
				OUT.stop(0);
				OUT.stop(1);
			} catch (RuntimeException | LinkageError ignored) {
				// the sound system is gone too
			}
		}
	}

	/** Whether the vanilla music ticker waits (Flint's winter music plays in its place). */
	public static boolean replacesVanilla() {
		return !failed && WinterMusic.replacesVanilla();
	}

	/**
	 * The track's sound event, streamed, in the Music category. 1.8.9 doesn't read Flint's sounds.json from the mod's jar (its
	 * sound events stay unknown there), so the event is put in the sound manager's registry here, once per resource load.
	 */
	private static void register(Identifier id, int track) {
		net.minecraft.client.sound.system.SoundManager manager = Minecraft.getInstance().getSoundManager();
		if (manager.get(id) != null) {
			return;
		}
		net.minecraft.client.sound.SoundPool pool = new net.minecraft.client.sound.SoundPool(id, 1.0, 1.0, SoundCategory.MUSIC);
		final net.minecraft.client.sound.Sound file = new net.minecraft.client.sound.Sound(
				new Identifier("flintclient", "sounds/winter/winter_" + track + ".ogg"), 1.0, 1.0, true);
		pool.add(new net.minecraft.client.sound.SoundContainer<net.minecraft.client.sound.Sound>() {
			@Override
			public int getWeight() {
				return 1;
			}

			@Override
			public net.minecraft.client.sound.Sound get() {
				return file;
			}
		});
		((com.flintclient.legacy.mixin.SoundManagerAccessor) manager).flint$registry().add(pool);
		LOG.info("Flint winter music: registered {} (streamed, Music category)", id);
	}

	@Override
	public boolean start(int slot, int track, float volume) {
		stop(slot);
		Identifier id = new Identifier("flintclient", "winter_music." + track);
		register(id, track);
		Voice voice = new Voice(id);
		// 1.8.9 skips a sound that starts at volume 0: it starts barely audible and the fade brings it in.
		voice.level = Math.max(volume, 0.0001F);
		voices[slot] = voice;
		Minecraft.getInstance().getSoundManager().play(voice);
		return true;
	}

	@Override
	public void volume(int slot, float volume) {
		Voice voice = voices[slot];
		if (voice != null) {
			voice.level = Math.max(volume, 0.0001F);
		}
	}

	@Override
	public boolean playing(int slot) {
		Voice voice = voices[slot];
		return voice != null && Minecraft.getInstance().getSoundManager().isPlaying(voice);
	}

	@Override
	public void stop(int slot) {
		Voice voice = voices[slot];
		if (voice != null) {
			voices[slot] = null;
			voice.finish();
			Minecraft.getInstance().getSoundManager().stop(voice);
		}
	}

	@Override
	public void stopVanilla() {
		Minecraft.getInstance().getMusicManager().stopPlaying();
	}

	/** One track: no attenuation, not looping, its volume read by the sound manager every tick. */
	private static final class Voice extends AbstractTickableSoundInstance {
		float level;

		Voice(Identifier location) {
			super(location);
			this.attenuation = SoundInstance.Attenuation.NONE;
			this.looping = false;
			this.pitch = 1.0F;
			this.x = 0;
			this.y = 0;
			this.z = 0;
		}

		void finish() {
			done = true;
		}

		@Override
		public float getVolume() {
			return level;
		}

		@Override
		public void tick() {
			// The volume is read through getVolume; nothing else moves.
		}
	}
}
