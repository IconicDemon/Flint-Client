package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.Features;
import com.flintclient.client.control.model.mods.PlayerMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.resource.Identifier;

/**
 * Hit Indicator on 1.8.9, as on every line: a crescent around the crosshair pointing where your hurt came from, and a marker on
 * the crosshair when your hit lands (in the kill colour when it killed), with the same pictures, sizes, times and colours. 1.8.9's
 * server never sends a hurt's direction, so it is taken from the nearest living thing within 8 blocks as you're hurt (none: a
 * fall or a burn, no crescent). Hits and kills are the shared combat tracker's, fed by {@link Combat}.
 */
public final class HitIndicator extends Module {
	private static final Identifier CRESCENT = new Identifier("flintclient", "textures/gui/hit_indicator.png");
	private static final int CRESCENT_W = 205;
	private static final int CRESCENT_H = 59;
	private static final Identifier MARKER = new Identifier("flintclient", "textures/gui/hit_marker.png");
	public final Setting.Bool indicator = bool(PlayerMods.HitColor.HIT_INDICATOR);
	public final Setting.Color indicatorColor = color(PlayerMods.HitColor.HIT_COLOR);
	public final Setting.Int indicatorTime = integer(PlayerMods.HitColor.HIT_DURATION);
	public final Setting.Int indicatorSize = integer(PlayerMods.HitColor.HIT_SIZE);
	public final Setting.Bool marker = bool(PlayerMods.HitColor.MARKER);
	public final Setting.Int markerTime = integer(PlayerMods.HitColor.MARKER_DURATION);
	public final Setting.Int markerSize = integer(PlayerMods.HitColor.MARKER_SIZE);
	public final Setting.Color markerColor = color(PlayerMods.HitColor.MARKER_COLOR);
	public final Setting.Color killColor = color(PlayerMods.HitColor.KILL_COLOR);
	private boolean wasHurt;
	private long hurtAt = Long.MIN_VALUE;
	private float hurtYaw = Float.NaN;
	/** For the dev tour: crescents and markers drawn (frames), and kill-coloured markers among them. */
	private static int qaCrescents;
	private static int qaMarkers;
	private static int qaKillMarkers;

	public HitIndicator() {
		super(PlayerMods.HitColor.ID, "hitindicator");
	}

	@Override
	public void tick() {
		Minecraft mc = Minecraft.getInstance();
		LocalClientPlayerEntity player = mc.player;
		if (player == null || mc.world == null) {
			wasHurt = false;
			return;
		}
		boolean hurt = player.damagedTimer > 0;
		if (hurt && !wasHurt) {
			hurtAt = Features.nowMs();
			hurtYaw = direction(mc, player);
		}
		wasHurt = hurt;
	}

	/** Where the nearest living thing within 8 blocks is, as newer Minecraft's hurt direction (degrees from your facing), or NaN. */
	private static float direction(Minecraft mc, LocalClientPlayerEntity player) {
		Entity nearest = null;
		double best = 64.0;
		for (Entity e : mc.world.entities) {
			if (e != player && e instanceof LivingEntity && e.isAlive()) {
				double d = player.squaredDistanceTo(e);
				if (d < best) {
					best = d;
					nearest = e;
				}
			}
		}
		if (nearest == null) {
			return Float.NaN;
		}
		return (float) (Math.toDegrees(Math.atan2(nearest.z - player.z, nearest.x - player.x)) - player.yaw);
	}

	/** In the HUD, over the crosshair. */
	public void draw(int width, int height) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) {
			return;
		}
		long now = Features.nowMs();
		boolean crescent = indicator.on() && !Float.isNaN(hurtYaw) && age(now, hurtAt) <= indicatorTime.value() * 50L;
		long markerAt = Features.COMBAT.hitMarkerAt();
		long markerFor = markerTime.value() * 50L;
		boolean mark = marker.on() && age(now, markerAt) <= markerFor;
		if (!crescent && !mark) {
			return;
		}
		GlStateManager.enableBlend();
		GlStateManager.disableAlphaTest();
		GlStateManager.blendFuncSeparate(770, 771, 1, 0);
		GlStateManager.enableTexture();
		if (crescent) {
			long duration = indicatorTime.value() * 50L;
			float fade = 1 - (now - hurtAt) / (float) duration;
			float size = indicatorSize.value() / 100.0F;
			// A quarter of the picture at 100%, shrinking with its age (never below a fifth), as on every line.
			float k = 0.25F * size * Math.max(fade, 0.2F);
			GlStateManager.pushMatrix();
			GlStateManager.translatef(width / 2.0F, height / 2.0F, 0);
			// The hurt direction is 90 degrees off "straight ahead" (as Minecraft's hurt tilt reads it).
			GlStateManager.rotatef(hurtYaw - 90, 0, 0, 1);
			GlStateManager.translatef(0, -15 * size, 0);
			GlStateManager.scalef(k, k, 1);
			quad(mc, CRESCENT, -CRESCENT_W / 2.0F, -CRESCENT_H / 2.0F, CRESCENT_W, CRESCENT_H, indicatorColor.rgb(), 0.5F * fade);
			GlStateManager.popMatrix();
			qaCrescents++;
		}
		if (mark) {
			boolean kill = age(now, Features.COMBAT.killAt()) <= markerFor;
			float fade = 1 - (now - markerAt) / (float) markerFor;
			float size = markerSize.value() / 100.0F;
			GlStateManager.pushMatrix();
			GlStateManager.translatef(width / 2, height / 2, 0);
			GlStateManager.scalef(size, size, 1);
			quad(mc, MARKER, -8, -8, 16, 16, kill ? killColor.rgb() : markerColor.rgb(), fade);
			GlStateManager.popMatrix();
			qaMarkers++;
			if (kill) {
				qaKillMarkers++;
			}
		}
		GlStateManager.color4f(1, 1, 1, 1);
		GlStateManager.enableAlphaTest();
	}

	private static void quad(Minecraft mc, Identifier texture, float x, float y, float w, float h, int rgb, float alpha) {
		mc.getTextureManager().bind(texture);
		GlStateManager.color4f(((rgb >> 16) & 255) / 255F, ((rgb >> 8) & 255) / 255F, (rgb & 255) / 255F, Math.max(0, Math.min(1, alpha)));
		Tesselator tesselator = Tesselator.getInstance();
		BufferBuilder buffer = tesselator.getBuffer();
		buffer.begin(7, DefaultVertexFormat.POSITION_TEX);
		buffer.vertex(x, y + h, 0).texture(0.0, 1.0).nextVertex();
		buffer.vertex(x + w, y + h, 0).texture(1.0, 1.0).nextVertex();
		buffer.vertex(x + w, y, 0).texture(1.0, 0.0).nextVertex();
		buffer.vertex(x, y, 0).texture(0.0, 0.0).nextVertex();
		tesselator.end();
	}

	/** How long ago {@code at} was; "never" is forever ago. */
	private static long age(long now, long at) {
		return at == Long.MIN_VALUE || at > now ? Long.MAX_VALUE : now - at;
	}

	/** For the dev tour. */
	public static String qaState() {
		return "crescents=" + qaCrescents + " markers=" + qaMarkers + " killMarkers=" + qaKillMarkers;
	}

	public static int qaCrescents() {
		return qaCrescents;
	}

	public static int qaMarkers() {
		return qaMarkers;
	}

	public static int qaKillMarkers() {
		return qaKillMarkers;
	}

	/** Dev tour: fails unless at least this many crescent, marker and kill-marker frames were drawn. */
	public static String qaExpect(int crescents, int markers, int killMarkers) {
		if (qaCrescents < crescents || qaMarkers < markers || qaKillMarkers < killMarkers) {
			throw new IllegalStateException("expected crescents>=" + crescents + " markers>=" + markers + " killMarkers>=" + killMarkers + ": "
				+ qaState());
		}
		return qaState();
	}

	/** Dev tour: the hurt direction last taken (degrees from your facing; NaN: none). */
	public static String qaDirection() {
		return "hurtYaw=" + com.flintclient.legacy.Flint.modules().hitIndicator.hurtYaw;
	}
}
