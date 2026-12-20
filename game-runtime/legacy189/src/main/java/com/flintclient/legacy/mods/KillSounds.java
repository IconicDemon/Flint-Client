package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.IdSetting;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.PlayerMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sound.instance.SimpleSoundInstance;
import net.minecraft.client.sound.instance.SoundInstance;
import net.minecraft.resource.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * Kill Sounds on 1.8.9, as on every line: a sound when something you hurt in the last 3 seconds dies (the shared combat
 * tracker decides, fed by {@link Combat}), the player-kill sound for a player, else the melee one. 1.8.9's server never says
 * what dealt a hit, so only your own melee hits count as yours there (as on 1.19.2): the bow, rod and throwable rows stay out
 * of sight on this line. The sounds are the shared profile's (newer Minecraft's ids, the same file on every line): each is
 * played as 1.8.9's sound of the same name ({@link #legacy}), and a 1.8.9 sound picked here that newer Minecraft also has is
 * saved under its newer name ({@link #modern}), so the profile plays the same sound on every line. Only you hear it.
 */
public final class KillSounds extends Module {
	/** Newer Minecraft's sound ids and 1.8.9's names for the same sounds (1.9 renamed every sound). */
	private static final String[][] SAME_SOUNDS = {
		{"entity.experience_orb.pickup", "random.orb"},
		{"entity.player.levelup", "random.levelup"},
		{"entity.arrow.hit_player", "random.successful_hit"},
		{"entity.arrow.hit", "random.bowhit"},
		{"entity.arrow.shoot", "random.bow"},
		{"ui.button.click", "random.click"},
		{"entity.item.pickup", "random.pop"},
		{"entity.item.break", "random.break"},
		{"entity.player.burp", "random.burp"},
		{"block.anvil.land", "random.anvil_land"},
		{"block.anvil.use", "random.anvil_use"},
		{"block.anvil.break", "random.anvil_break"},
		{"block.chest.open", "random.chestopen"},
		{"block.chest.close", "random.chestclosed"},
		{"block.wooden_door.open", "random.door_open"},
		{"block.wooden_door.close", "random.door_close"},
		{"entity.generic.drink", "random.drink"},
		{"entity.generic.eat", "random.eat"},
		{"entity.generic.explode", "random.explode"},
		{"entity.generic.splash", "random.splash"},
		{"block.fire.extinguish", "random.fizz"},
		{"entity.tnt.primed", "random.fuse"},
		{"block.glass.break", "random.glass"},
		{"block.note_block.pling", "note.pling"},
		{"block.note_block.harp", "note.harp"},
		{"block.note_block.bass", "note.bass"},
		{"block.note_block.basedrum", "note.bd"},
		{"block.note_block.snare", "note.snare"},
		{"block.note_block.hat", "note.hat"},
		{"entity.player.hurt", "game.player.hurt"},
		{"entity.player.death", "game.player.die"},
		{"entity.firework_rocket.blast", "fireworks.blast"},
		{"entity.firework_rocket.twinkle", "fireworks.twinkle"},
		{"entity.firework_rocket.launch", "fireworks.launch"},
		{"entity.lightning_bolt.thunder", "ambient.weather.thunder"},
		{"block.portal.trigger", "portal.trigger"},
		{"block.portal.travel", "portal.travel"},
		{"block.lava.pop", "liquid.lavapop"},
		{"block.piston.extend", "tile.piston.out"},
		{"block.piston.contract", "tile.piston.in"},
		{"entity.blaze.hurt", "mob.blaze.hit"},
		{"entity.blaze.death", "mob.blaze.death"},
		{"entity.ghast.scream", "mob.ghast.scream"},
		{"entity.ghast.death", "mob.ghast.death"},
		{"entity.ghast.shoot", "mob.ghast.fireball"},
		{"entity.wither.spawn", "mob.wither.spawn"},
		{"entity.wither.death", "mob.wither.death"},
		{"entity.ender_dragon.growl", "mob.enderdragon.growl"},
		{"entity.enderman.teleport", "mob.endermen.portal"},
		{"entity.villager.yes", "mob.villager.yes"},
		{"entity.villager.no", "mob.villager.no"},
		{"entity.villager.trade", "mob.villager.haggle"},
		{"entity.cat.ambient", "mob.cat.meow"},
		{"entity.wolf.ambient", "mob.wolf.bark"},
		{"entity.chicken.egg", "mob.chicken.plop"},
		{"entity.iron_golem.death", "mob.irongolem.death"},
		{"entity.zombie.break_wooden_door", "mob.zombie.woodbreak"},
		{"entity.elder_guardian.curse", "mob.guardian.curse"}};
	private static final Map<String, String> LEGACY = new HashMap<String, String>();
	private static final Map<String, String> MODERN = new HashMap<String, String>();

	static {
		for (String[] pair : SAME_SOUNDS) {
			LEGACY.put("minecraft:" + pair[0], "minecraft:" + pair[1]);
			MODERN.put("minecraft:" + pair[1], "minecraft:" + pair[0]);
		}
	}

	/** The rows 1.8.9 honours, in the shared module's order. */
	private static final IdSetting[] SOUNDS = {PlayerMods.KillSounds.PLAYER, PlayerMods.KillSounds.MELEE};

	public final Setting.Int playerVolume = integer(PlayerMods.KillSounds.PLAYER_VOLUME);
	public final Setting.Int meleeVolume = integer(PlayerMods.KillSounds.MELEE_VOLUME);
	public final Setting.Bool playersOnly = bool(PlayerMods.KillSounds.PLAYERS_ONLY);

	/** The settings revision the sounds were last put under their newer names for. */
	private int normalized = Integer.MIN_VALUE;

	// For the QA tour: what the last kill asked for, and whether 1.8.9's sound engine was handed it (with the game muted too).
	private static volatile String lastSound = "";
	private static volatile float lastVolume;
	private static volatile int kills;
	private static volatile int heard;
	private static @Nullable Identifier pending;

	public KillSounds() {
		super(PlayerMods.KillSounds.ID, "kill_sounds");
		reads(PlayerMods.KillSounds.PLAYER, PlayerMods.KillSounds.MELEE);
	}

	@Override
	public void tick() {
		ModuleState state = state();
		if (state.revision() == normalized) {
			return;
		}
		for (IdSetting s : SOUNDS) {
			String modern = MODERN.get(state.text(s));
			if (modern != null) {
				state.set(s, modern);
			}
		}
		normalized = state.revision();
	}

	/** A kill of yours ({@code player}: the one you killed was a player); every kill on 1.8.9 is a melee kill. */
	public void kill(boolean player) {
		if (!enabled()) {
			return;
		}
		ModuleState state = state();
		if (playersOnly.on() && !player) {
			return;
		}
		String sound = player ? state.text(PlayerMods.KillSounds.PLAYER) : "";
		int volume = playerVolume.value();
		if (sound.isEmpty()) {
			sound = state.text(PlayerMods.KillSounds.MELEE);
			volume = meleeVolume.value();
		}
		kills++;
		play(sound, volume / 100.0F);
	}

	/** Plays sound {@code id} (newer Minecraft's name or 1.8.9's) to you only; nothing for "" or a sound 1.8.9 doesn't have. */
	static void play(String id, float volume) {
		lastSound = id;
		lastVolume = volume;
		Identifier location = location(id);
		Minecraft mc = Minecraft.getInstance();
		if (location == null || mc.player == null || mc.getSoundManager() == null) {
			return;
		}
		pending = location;
		// Where you stand, at full volume up close: the "player" sounds of 1.8.9 (orb, level up) follow its Players volume.
		mc.getSoundManager().play(new SimpleSoundInstance(location, volume, 1.0F, (float) mc.player.x, (float) mc.player.y, (float) mc.player.z));
	}

	/**
	 * 1.8.9's sound for {@code id}: its own, or the one newer Minecraft's id names; null for none (a sound 1.8.9 doesn't have,
	 * such as block.note_block.chime, plays nothing, as on any line without it).
	 */
	static @Nullable Identifier location(String id) {
		String name = legacyName(id);
		if (name == null) {
			return null;
		}
		Identifier location = new Identifier(name);
		return ((com.flintclient.legacy.mixin.SoundManagerAccessor) Minecraft.getInstance().getSoundManager()).flint$registry().containsKey(location)
			? location : null;
	}

	/** 1.8.9's name for sound {@code id} ({@code minecraft:entity.player.levelup} → {@code minecraft:random.levelup}); null for none. */
	public static @Nullable String legacyName(@Nullable String id) {
		if (id == null || id.isEmpty()) {
			return null;
		}
		String legacy = LEGACY.get(id);
		return legacy != null ? legacy : id;
	}

	/** Newer Minecraft's id for 1.8.9's sound {@code id}, or null when it has no twin. */
	static @Nullable String modern(String id) {
		return MODERN.get(id);
	}

	/** The sound engine was asked to play {@code sound} (SoundEngineMixin, before its volume checks: the game may be muted). */
	public static void heard(SoundInstance sound) {
		Identifier wanted = pending;
		if (wanted != null && wanted.equals(sound.getLocation())) {
			pending = null;
			heard++;
		}
	}

	/** QA: the kills that asked for a sound, the last sound and its volume, and how many reached 1.8.9's sound engine. */
	public static String qaState() {
		return "kills=" + kills + " sound=" + lastSound + " volume=" + lastVolume + " heard=" + heard;
	}

	public static int qaHeard() {
		return heard;
	}

	public static int qaKills() {
		return kills;
	}
}
