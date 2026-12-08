package com.flintclient.client.control.platform;

import com.flintclient.client.season.music.WinterMusic;
import com.flintclient.client.season.music.WinterMusicPlayer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

/**
 * Winter Music in Minecraft's sound manager (26.x, 1.21.x, 1.19.x): each track a streamed sound event
 * ({@code flintclient:winter_music.1} to {@code .5}, "stream" in sounds.json, so the engine reads the OGG as it plays and
 * never holds it whole) in the Music category, so Minecraft's Master and Music sliders apply on top of Flint's volume. The
 * volume is the instance's own, which the engine reads each tick. Game thread; in a world, once faded out, one test a tick.
 */
public final class Mc263WinterMusic implements WinterMusicPlayer.Out {
	private static final Mc263WinterMusic OUT = new Mc263WinterMusic();

	private final Voice[] voices = new Voice[2];

	private Mc263WinterMusic() {
	}

	/** From each client tick (the title screen's too). */
	public static void tick() {
		Minecraft mc = Minecraft.getInstance();
		// A world, or one being made or loaded (the integrated server is up: Minecraft stops every sound as it loads), or the
		// sound engine not up yet (it starts after the first resource load, and restarts with a reload): no music.
		boolean inWorld = mc.level != null || mc.hasSingleplayerServer() || !engineUp(mc);
		float vanilla = inWorld ? 0 : mc.options.getSoundSourceVolume(SoundSource.MASTER) * mc.options.getSoundSourceVolume(SoundSource.MUSIC);
		WinterMusic.tick(OUT, inWorld, vanilla);
	}

	private static boolean engineUp(Minecraft mc) {
		return ((com.flintclient.client.mixin.feature.WinterSoundEngineAccessor) ((com.flintclient.client.mixin.feature.SoundManagerAccessor) mc
			.getSoundManager()).flint$soundEngine()).flint$loaded();
	}

	private static SoundManager manager() {
		return Minecraft.getInstance().getSoundManager();
	}

	@Override
	public boolean start(int slot, int track, float volume) {
		Voice voice = new Voice(SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("flintclient", "winter_music." + track)), volume);
		voices[slot] = voice;
		manager().play(voice);
		return true;
	}

	@Override
	public void volume(int slot, float volume) {
		Voice voice = voices[slot];
		if (voice != null) {
			voice.level(volume);
		}
	}

	@Override
	public boolean playing(int slot) {
		Voice voice = voices[slot];
		return voice != null && manager().isActive(voice);
	}

	@Override
	public void stop(int slot) {
		Voice voice = voices[slot];
		voices[slot] = null;
		if (voice != null) {
			voice.finish();
			manager().stop(voice);
		}
	}

	@Override
	public void stopVanilla() {
		Minecraft.getInstance().getMusicManager().stopPlaying();
	}

	/** One track, streamed, everywhere at once (no position), its volume set each tick. */
	private static final class Voice extends AbstractTickableSoundInstance {
		Voice(SoundEvent event, float volume) {
			super(event, SoundSource.MUSIC, RandomSource.create());
			this.looping = false;
			this.delay = 0;
			this.volume = volume;
			this.attenuation = SoundInstance.Attenuation.NONE;
			this.relative = true;
		}

		void level(float value) {
			volume = value;
		}

		void finish() {
			stop();
		}

		@Override
		public void tick() {
		}

		@Override
		public boolean canStartSilent() {
			// It starts at 0 and fades in: the engine would otherwise skip a sound that starts silent.
			return true;
		}
	}
}
