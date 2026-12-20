package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.LookMods;
import com.flintclient.legacy.module.HudBackend;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.scoreboard.team.AbstractTeam;
import net.minecraft.scoreboard.team.Team;
import net.minecraft.text.Formatting;

/**
 * Team Tracker on 1.8.9, as on every line: teammates are the players on your scoreboard team. Each teammate whose nametag
 * Minecraft shows gets a marker in the team's colour over it (through walls, as the nametag), with how far away it is; the
 * compass strip on the HUD (the shared one) shows which way they are, nearest first.
 */
public final class TeamTracker extends HudBackend {
	/** The 16 chat colours' RGB, by {@link Formatting#getId()}. */
	private static final int[] RGB = {0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA, 0x555555, 0x5555FF,
		0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF};
	private static final double NAMETAG_RANGE = 64;
	// For the QA tour: the last teammate marked, its distance text, and how many markers were drawn.
	private static volatile String lastMarked = "";
	private static volatile String lastDistance = "";
	private static volatile int markers;
	private static volatile int lastBearings;

	public TeamTracker() {
		super(LookMods.TeamTracker.ID, "teamtracker");
		reads(LookMods.TeamTracker.MARKERS, LookMods.TeamTracker.MARKER_SIZE, LookMods.TeamTracker.DISTANCE_TEXT, LookMods.TeamTracker.COMPASS,
			LookMods.TeamTracker.OVERRIDE, LookMods.TeamTracker.COLOR, LookMods.TeamTracker.LIMIT, LookMods.TeamTracker.DISTANCE);
	}

	/** Whether {@code entity} is a teammate Minecraft shows a nametag for (on your team, alive, seen, not sneaking, within 64 blocks). */
	private static boolean marked(Entity entity, PlayerEntity player, AbstractTeam team) {
		return entity != player && entity instanceof PlayerEntity && ((PlayerEntity) entity).getScoreboardTeam() == team && entity.isAlive()
			&& !entity.isInvisibleTo(player) && !entity.isSneaking() && entity.squaredDistanceTo(player) <= NAMETAG_RANGE * NAMETAG_RANGE;
	}

	private int color(ModuleState s, AbstractTeam team) {
		if (s.bool(LookMods.TeamTracker.OVERRIDE)) {
			return s.rgb(LookMods.TeamTracker.COLOR) & 0xFFFFFF;
		}
		if (team instanceof Team) {
			Formatting f = ((Team) team).getColor();
			if (f != null && f.isColor() && f.getId() >= 0 && f.getId() < 16) {
				return RGB[f.getId()];
			}
		}
		return 0xFFFFFF;
	}

	private double limit(ModuleState s) {
		return s.bool(LookMods.TeamTracker.LIMIT) ? s.integer(LookMods.TeamTracker.DISTANCE) : Double.MAX_VALUE;
	}

	/**
	 * In a nametag's space, after its name (and hearts) are drawn: a teammate's marker, its top at {@code topY}, and its
	 * distance over it. Drawn without the depth test, so walls don't hide it (as the nametag's see-through pass).
	 */
	public void drawMarker(Entity entity, int topY) {
		Minecraft mc = Minecraft.getInstance();
		if (!enabled() || mc.player == null) {
			return;
		}
		AbstractTeam team = mc.player.getScoreboardTeam();
		ModuleState s = state();
		if (team == null || !s.bool(LookMods.TeamTracker.MARKERS) || !marked(entity, mc.player, team)) {
			return;
		}
		double distance = Math.sqrt(entity.squaredDistanceTo(mc.player));
		if (distance > limit(s)) {
			return;
		}
		float size = s.integer(LookMods.TeamTracker.MARKER_SIZE) / 7.0F;
		TextRenderer font = mc.textRenderer;
		GlStateManager.disableDepthTest();
		GlStateManager.pushMatrix();
		GlStateManager.translatef(0.0F, topY - 1.0F, 0.0F);
		float big = 2.0F * size;
		GlStateManager.scalef(big, big, 1.0F);
		String marker = "\u25BC";
		font.draw(marker, -font.getWidth(marker) / 2, -8, 0xFF000000 | color(s, team));
		GlStateManager.popMatrix();
		String text = "";
		if (s.bool(LookMods.TeamTracker.DISTANCE_TEXT)) {
			text = Math.round(distance) + "m";
			GlStateManager.pushMatrix();
			GlStateManager.translatef(0.0F, topY - 1.0F - 9.0F * big, 0.0F);
			float small = size;
			GlStateManager.scalef(small, small, 1.0F);
			font.draw(text, -font.getWidth(text) / 2, -9, 0xFFFFFFFF);
			GlStateManager.popMatrix();
		}
		GlStateManager.enableDepthTest();
		GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
		lastMarked = entity.getName();
		lastDistance = text;
		markers++;
	}

	/** For the shared compass: each teammate's bearing from where you look (-180 to 180, right positive) and colour, nearest first. */
	public int bearings(float[] bearings, int[] colors) {
		Minecraft mc = Minecraft.getInstance();
		if (!enabled() || mc.player == null || mc.world == null) {
			return 0;
		}
		AbstractTeam team = mc.player.getScoreboardTeam();
		ModuleState s = state();
		if (team == null || !s.bool(LookMods.TeamTracker.COMPASS)) {
			return 0;
		}
		double limit = limit(s);
		java.util.List<Entity> near = new java.util.ArrayList<Entity>();
		for (Object o : mc.world.entities) {
			Entity e = (Entity) o;
			if (marked(e, mc.player, team) && Math.sqrt(e.squaredDistanceTo(mc.player)) <= limit) {
				near.add(e);
			}
		}
		final PlayerEntity me = mc.player;
		java.util.Collections.sort(near, new java.util.Comparator<Entity>() {
			@Override
			public int compare(Entity a, Entity b) {
				return Double.compare(a.squaredDistanceTo(me), b.squaredDistanceTo(me));
			}
		});
		int n = 0;
		int rgb = 0xFF000000 | color(s, team);
		for (Entity e : near) {
			if (n == bearings.length) {
				break;
			}
			double dx = e.x - me.x;
			double dz = e.z - me.z;
			// Minecraft's yaw: 0 faces +Z, 90 faces -X.
			float toward = (float) Math.toDegrees(Math.atan2(-dx, dz));
			float b = (toward - me.yaw) % 360.0F;
			if (b >= 180.0F) {
				b -= 360.0F;
			}
			if (b < -180.0F) {
				b += 360.0F;
			}
			bearings[n] = b;
			colors[n] = rgb;
			n++;
		}
		lastBearings = n;
		return n;
	}

	/** QA: the last teammate marked, its distance text, markers drawn, and the compass's last count. */
	public static String qaState() {
		return "marked=" + lastMarked + " distance=" + lastDistance + " markers=" + markers + " bearings=" + lastBearings;
	}

	public static String qaMarked() {
		return lastMarked;
	}

	public static int qaMarkers() {
		return markers;
	}

	public static int qaBearings() {
		return lastBearings;
	}
}
