package com.flintclient.legacy;

import com.flintclient.client.control.feature.tiers.TierLists;
import com.flintclient.client.control.feature.tiers.TierLists.Ranking;
import com.flintclient.client.control.model.mods.PlayerMods;
import com.flintclient.legacy.mods.KillSounds;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.player.PlayerEntity;

/**
 * Dev-only: the QA tour's hands for 1.8.9's PvP kit (Kill Sounds, Tier Tagger, the server rules), called by name from a tour
 * ({@code call com.flintclient.legacy.PvpQa189.attack}). A method that finds something wrong throws (the step fails). Nothing
 * here runs unless a tour calls it.
 */
public final class PvpQa189 {
	private PvpQa189() {
	}

	/** Attacks the nearest living thing that isn't a player, as a left click on it does (Minecraft's own attack). */
	public static String attack() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.world == null) {
			throw new IllegalStateException("no world");
		}
		LivingEntity target = null;
		double best = 36.0;
		for (Entity e : mc.world.entities) {
			if (e instanceof LivingEntity && !(e instanceof PlayerEntity) && e.isAlive()) {
				double d = mc.player.squaredDistanceTo(e);
				if (d < best) {
					best = d;
					target = (LivingEntity) e;
				}
			}
		}
		if (target == null) {
			throw new IllegalStateException("nothing to attack within 6 blocks");
		}
		mc.player.swingArm();
		mc.interactionManager.attackEntity(mc.player, target);
		return "attacked " + target.getName() + " #" + target.getNetworkId() + " health=" + target.getHealth();
	}

	/** Freelook's key held down (the QA tour can't press a real key) or let go. */
	public static String freelookKey(String down) {
		com.flintclient.legacy.mods.Freelook.qaHeld = Boolean.parseBoolean(down) ? Flint.modules().freelook.key.code() : 0;
		return "freelook key " + down + " (code " + Flint.modules().freelook.key.code() + ")";
	}

	/** Turns the mouse by {@code dx} counts while Freelook is on (the camera only), as 1.8.9's mouse turn does. */
	public static String freelookTurn(String dx) {
		if (!com.flintclient.legacy.mods.Freelook.active()) {
			throw new IllegalStateException("freelook not active: " + com.flintclient.legacy.mods.Freelook.qaState());
		}
		Flint.modules().freelook.turn(Float.parseFloat(dx), 0.0F);
		return com.flintclient.legacy.mods.Freelook.qaState();
	}

	/**
	 * Freelook on: the view in third person, the camera placed with the freelook angles (frames counted), the camera turned at
	 * least {@code minTurn} degrees from where you face, and you still facing {@code yaw}.
	 */
	public static String expectFreelook(String yaw, String minTurn) {
		Minecraft mc = Minecraft.getInstance();
		String state = com.flintclient.legacy.mods.Freelook.qaState() + " view=" + mc.options.perspective + " playerYaw=" + mc.player.yaw;
		if (!com.flintclient.legacy.mods.Freelook.active() || mc.options.perspective != 1 || com.flintclient.legacy.mods.Freelook.qaFrames() < 5
			|| Math.abs(mc.player.yaw - Float.parseFloat(yaw)) > 0.01F
			|| Math.abs(com.flintclient.legacy.mods.Freelook.qaYaw() - mc.player.yaw) < Float.parseFloat(minTurn)) {
			throw new IllegalStateException("freelook not working: " + state);
		}
		return state;
	}

	/** Freelook let go: your own view back ({@code view}), and you still facing {@code yaw}. */
	public static String expectFreelookOff(String view, String yaw) {
		Minecraft mc = Minecraft.getInstance();
		String state = com.flintclient.legacy.mods.Freelook.qaState() + " view=" + mc.options.perspective + " playerYaw=" + mc.player.yaw;
		if (com.flintclient.legacy.mods.Freelook.active() || mc.options.perspective != Integer.parseInt(view)
			|| Math.abs(mc.player.yaw - Float.parseFloat(yaw)) > 0.01F) {
			throw new IllegalStateException("freelook did not let go: " + state);
		}
		return state;
	}

	/** While Freelook is on: nametags face the freelook camera (the render dispatcher's camera yaw is the camera's, not yours). */
	public static String expectFacing() {
		Minecraft mc = Minecraft.getInstance();
		float facing = mc.getEntityRenderDispatcher().cameraYaw;
		String state = com.flintclient.legacy.mods.Freelook.qaState() + " facing=" + facing + " playerYaw=" + mc.player.yaw;
		if (!com.flintclient.legacy.mods.Freelook.active() || Math.abs(facing - com.flintclient.legacy.mods.Freelook.qaYaw()) > 0.01F) {
			throw new IllegalStateException("nametags don't face the freelook camera: " + state);
		}
		return state;
	}

	/** Health Indicators drew a player's hearts (named {@code name}) since the tour last asked. */
	public static String expectHearts(String name) {
		String state = com.flintclient.legacy.mods.HealthIndicators.qaState();
		if (com.flintclient.legacy.mods.HealthIndicators.qaDrawn() < 1 || !name.equals(com.flintclient.legacy.mods.HealthIndicators.qaPlayer())) {
			throw new IllegalStateException("no hearts drawn for " + name + ": " + state);
		}
		return state;
	}

	/** Team Tracker marked teammate {@code name} over its nametag (with its distance, when that is on). */
	public static String expectMarker(String name) {
		String state = com.flintclient.legacy.mods.TeamTracker.qaState();
		if (com.flintclient.legacy.mods.TeamTracker.qaMarkers() < 1 || !name.equals(com.flintclient.legacy.mods.TeamTracker.qaMarked())) {
			throw new IllegalStateException("no team marker for " + name + ": " + state);
		}
		return state;
	}

	/** Team Tracker's compass strip (drawn by the shared HUD) last showed at least {@code count} teammates. */
	public static String expectBearings(int count) {
		String state = com.flintclient.legacy.mods.TeamTracker.qaState();
		if (com.flintclient.legacy.mods.TeamTracker.qaBearings() < count) {
			throw new IllegalStateException("compass shows fewer than " + count + " teammates: " + state);
		}
		return state;
	}

	/** Health Indicators' Toggle heart stacking key held down (the QA tour can't press a real key) or let go. */
	public static String stackingKey(String down) {
		int code = Flint.modules().healthIndicators.stackingKey.code();
		com.flintclient.legacy.mods.HealthIndicators.qaHeld = Boolean.parseBoolean(down) ? code : 0;
		return "stacking key " + down + " (code " + code + ")";
	}

	/** Health Indicators' Heart stacking is {@code on}. */
	public static String expectStacking(String on) {
		boolean now = Flint.modules().healthIndicators.stacking.on();
		if (now != Boolean.parseBoolean(on)) {
			throw new IllegalStateException("heart stacking is " + now + ", expected " + on);
		}
		return "stacking=" + now;
	}

	/** Freelook's camera faces {@code yaw} (within a degree). */
	public static String expectCameraYaw(String yaw) {
		String state = com.flintclient.legacy.mods.Freelook.qaState();
		if (Math.abs(com.flintclient.legacy.mods.Freelook.qaYaw() - Float.parseFloat(yaw)) > 1.0F) {
			throw new IllegalStateException("freelook camera not at " + yaw + ": " + state);
		}
		return state;
	}

	/** How many times Health Indicators drew hearts so far. */
	public static String heartsDrawn() {
		return "drawn=" + com.flintclient.legacy.mods.HealthIndicators.qaDrawn();
	}

	/** Kill Sounds' record so far; fails unless at least {@code kills} kills asked for a sound and as many reached the engine. */
	public static String expectKills(int kills) {
		String state = KillSounds.qaState();
		if (KillSounds.qaKills() < kills || KillSounds.qaHeard() < kills) {
			throw new IllegalStateException("expected " + kills + " kill sounds: " + state);
		}
		return state;
	}

	/** Kill Sounds' {@code setting} (meleeSound...) as saved in the profile; fails unless it is {@code expected}. */
	public static String expectSound(String setting, String expected) {
		String saved = Flint.modules().killSounds.state().text(setting.equals("playerSound") ? PlayerMods.KillSounds.PLAYER : PlayerMods.KillSounds.MELEE);
		if (!saved.equals(expected)) {
			throw new IllegalStateException(setting + " is " + saved + ", not " + expected);
		}
		return setting + "=" + saved;
	}

	/** Gives player {@code uuid} a ranking in {@code mode} on the list in use, as if the list had answered (no network). */
	@SuppressWarnings("unchecked")
	public static String rank(String uuid, String mode, int tier, int pos) throws ReflectiveOperationException {
		Field f = TierLists.class.getDeclaredField("TIERS");
		f.setAccessible(true);
		Map<UUID, Optional<Map<String, Ranking>>> tiers = (Map<UUID, Optional<Map<String, Ranking>>>) f.get(null);
		tiers.put(UUID.fromString(uuid), Optional.of(Collections.singletonMap(mode, new Ranking(tier, pos, null, null, 0L, false))));
		return uuid + " " + mode + " " + TierLists.label(tier, pos, false);
	}

	/** The tier tag before {@code uuid}'s nametag (its markers shown as text); fails when there's none. */
	public static String expectTag(String uuid) {
		String prefix = Flint.modules().tierTagger.prefix(UUID.fromString(uuid), false);
		if (prefix.isEmpty()) {
			throw new IllegalStateException("no tier tag for " + uuid);
		}
		return "tag \"" + prefix.replace('§', '&') + "\" seen \"" + prefix.replaceAll("§.", "") + "\"";
	}

	/** The tier list's gamemodes as it answered (the network lookup, off the game's thread); fails while it hasn't. */
	public static String expectModes() {
		int n = TierLists.modes().size();
		if (n == 0) {
			throw new IllegalStateException(TierLists.list().title() + " hasn't answered with its gamemodes");
		}
		return TierLists.list().title() + " answered with " + n + " gamemodes";
	}

	/** Asks the tier list for its gamemodes (the answer comes later, off the game's thread). */
	public static String askModes() {
		return "asked " + TierLists.list().title() + ": " + TierLists.modes().size() + " gamemodes so far";
	}

	/** Fails unless mod {@code id} is off here by the server's rules (its saved choice on). */
	public static String expectBlocked(String id) {
		String state = ServerRules189.qaState(id);
		com.flintclient.legacy.module.Module m = Flint.modules().byId(id);
		if (m == null || m.enabled() || !m.state().enabled() || com.flintclient.client.control.feature.ServerRules.reason(id) == null) {
			throw new IllegalStateException("not blocked: " + state);
		}
		return state;
	}

	/** Fails unless mod {@code id} runs here. */
	public static String expectAllowed(String id) {
		String state = ServerRules189.qaState(id);
		com.flintclient.legacy.module.Module m = Flint.modules().byId(id);
		if (m == null || !m.enabled()) {
			throw new IllegalStateException("not running: " + state);
		}
		return state;
	}
}
