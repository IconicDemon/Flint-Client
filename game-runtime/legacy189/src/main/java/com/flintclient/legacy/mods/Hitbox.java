package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.PlayerMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.client.render.world.WorldRenderer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.FireworksEntity;
import net.minecraft.entity.FishingBobberEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.mob.GolemEntity;
import net.minecraft.entity.living.mob.ambient.AmbientMobEntity;
import net.minecraft.entity.living.mob.monster.Monster;
import net.minecraft.entity.living.mob.passive.PassiveEntity;
import net.minecraft.entity.living.mob.water.WaterMobEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.entity.projectile.ThrownEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/**
 * Hitbox on 1.8.9: combat-hitbox's look on Minecraft's own F3+B hitboxes (shown while F3+B or the toggle key has them on, for the
 * entities Minecraft outlines): each kind of entity on or off with its colour, the base colour and opacity, the eye line, the look
 * line, target, hurt and in-reach colours (hurt, then target, then in reach, then the kind), two line widths by distance and a
 * distance limit; each kind only when aimed at, dashed lines, filled sides and hiding with F1. It never changes a hitbox or your reach. Also the outline, the look line or arrow, own eye and
 * look line widths, hidden stuck arrows, drawing over the entity, Show hitboxes and the remembered on/off switch.
 */
public final class Hitbox extends Module {
	public final Setting.Color mainColor = color(PlayerMods.Hitbox.MAIN_COLOR);
	public final Setting.Int mainOpacity = integer(PlayerMods.Hitbox.MAIN_OPACITY);
	public final Setting.Bool eye = bool(PlayerMods.Hitbox.EYE_LEVEL);
	public final Setting.Color eyeColor = color(PlayerMods.Hitbox.EYE_COLOR);
	public final Setting.Int eyeOpacity = integer(PlayerMods.Hitbox.EYE_OPACITY);
	public final Setting.Key toggle = key(PlayerMods.Hitbox.TOGGLE_KEY);
	public final Setting.Bool look = bool(PlayerMods.Hitbox.LOOK);
	public final Setting.Color lookColor = color(PlayerMods.Hitbox.LOOK_COLOR);
	public final Setting.Int lookOpacity = integer(PlayerMods.Hitbox.LOOK_OPACITY);
	public final Setting.Bool target = bool(PlayerMods.Hitbox.TARGET);
	public final Setting.Color targetColor = color(PlayerMods.Hitbox.TARGET_COLOR);
	public final Setting.Int targetOpacity = integer(PlayerMods.Hitbox.TARGET_OPACITY);
	public final Setting.Bool damaged = bool(PlayerMods.Hitbox.DAMAGED);
	public final Setting.Color damagedColor = color(PlayerMods.Hitbox.DAMAGED_COLOR);
	public final Setting.Int damagedOpacity = integer(PlayerMods.Hitbox.DAMAGED_OPACITY);
	public final Setting.Bool skipFireworks = bool(PlayerMods.Hitbox.SKIP_FIREWORKS);
	public final Setting.Decimal width = decimal(PlayerMods.Hitbox.WIDTH, 10, "");
	public final Setting.Decimal distance2 = decimal(PlayerMods.Hitbox.DISTANCE_2, 1, " blocks");
	public final Setting.Decimal width2 = decimal(PlayerMods.Hitbox.WIDTH_2, 10, "");
	public final Setting.Bool hittable = bool(PlayerMods.Hitbox.HITTABLE);
	public final Setting.Color hittableColor = color(PlayerMods.Hitbox.HITTABLE_COLOR);
	public final Setting.Bool onlyHittable = bool(PlayerMods.Hitbox.ONLY_HITTABLE);
	public final Setting.Bool limit = bool(PlayerMods.Hitbox.LIMIT);
	public final Setting.Int distance = integer(PlayerMods.Hitbox.DISTANCE);
	public final Setting.Bool hideF1 = bool(PlayerMods.Hitbox.HIDE_F1);
	public final Setting.Bool dashed = bool(PlayerMods.Hitbox.DASHED);
	public final Setting.Decimal dashLength = decimal(PlayerMods.Hitbox.DASH_LENGTH, 100, " blocks");
	public final Setting.Bool fill = bool(PlayerMods.Hitbox.FILL);
	public final Setting.Color fillColor = color(PlayerMods.Hitbox.FILL_COLOR);
	public final Setting.Int fillOpacity = integer(PlayerMods.Hitbox.FILL_OPACITY);
	public final Setting.Bool lookLine = bool(PlayerMods.Hitbox.LOOK_LINE);
	public final Setting.Bool hideArrows = bool(PlayerMods.Hitbox.HIDE_ARROWS);
	public final Setting.Bool outline = bool(PlayerMods.Hitbox.OUTLINE);
	public final Setting.Color outlineColor = color(PlayerMods.Hitbox.OUTLINE_COLOR);
	public final Setting.Int outlineOpacity = integer(PlayerMods.Hitbox.OUTLINE_OPACITY);
	public final Setting.Decimal outlineSize = decimal(PlayerMods.Hitbox.OUTLINE_SIZE, 10, "×");
	public final Setting.Choice show = option(PlayerMods.Hitbox.SHOW);
	public final Setting.Bool drawOver = bool(PlayerMods.Hitbox.DRAW_OVER);
	public final Setting.Bool shown = bool(PlayerMods.Hitbox.SHOWN);
	public final Setting.Bool remember = bool(PlayerMods.Hitbox.REMEMBER);
	public final Setting.Decimal eyeWidth = decimal(PlayerMods.Hitbox.EYE_WIDTH, 10, "");
	public final Setting.Decimal lookWidth = decimal(PlayerMods.Hitbox.LOOK_WIDTH, 10, "");
	/** The world the shown switch was last matched to, and what the switch and the game said then. */
	private Object shownWorld;
	private boolean settingWas;
	private boolean stateWas;
	private final Setting.Bool[] groupOn = new Setting.Bool[PlayerMods.Hitbox.GROUPS.size()];
	private final Setting.Bool[] groupAimed = new Setting.Bool[PlayerMods.Hitbox.GROUPS.size()];
	private final Setting.Color[] groupColor = new Setting.Color[PlayerMods.Hitbox.GROUPS.size()];
	private final Setting.Decimal[] groupWidth = new Setting.Decimal[PlayerMods.Hitbox.GROUPS.size()];
	private boolean toggleWas;
	private static int drawn;

	/** Hitboxes drawn since the last call (for the dev tour). */
	public static int drawnAndReset() {
		int n = drawn;
		drawn = 0;
		return n;
	}

	/** For the dev tour: Minecraft's hitboxes on or off, as F3+B (or the toggle key) switches them. */
	public static boolean qaShow(boolean on) {
		Minecraft.getInstance().getEntityRenderDispatcher().setRenderHitboxes(on);
		return on;
	}

	public Hitbox() {
		super(PlayerMods.Hitbox.ID, "hitbox");
		for (int i = 0; i < groupOn.length; i++) {
			groupOn[i] = bool(PlayerMods.Hitbox.GROUPS.get(i).enabled());
			groupColor[i] = color(PlayerMods.Hitbox.GROUPS.get(i).color());
			groupAimed[i] = bool(PlayerMods.Hitbox.GROUPS.get(i).onlyTargeted());
			groupWidth[i] = decimal(PlayerMods.Hitbox.GROUPS.get(i).width(), 10, "");
		}
	}

	@Override
	public void tick() {
		Minecraft mc = Minecraft.getInstance();
		int code = toggle.code();
		boolean down = mc.screen == null && code != 0 && (code > 0 ? Keyboard.isKeyDown(code) : Mouse.isButtonDown(code + 100));
		if (down && !toggleWas) {
			mc.getEntityRenderDispatcher().setRenderHitboxes(!mc.getEntityRenderDispatcher().shouldRenderHitboxes());
		}
		toggleWas = down;
		syncShown(mc);
	}

	/** Hide stuck arrows: no arrows drawn stuck in players and mobs while the mod is on and asks. */
	public boolean hidesArrows() {
		return enabled() && hideArrows.on();
	}

	/**
	 * Hitboxes shown: the card's switch follows Minecraft's (F3+B, the toggle key) and switches it; with Remember toggle, a world you
	 * join starts the way you left them (Minecraft itself forgets on a restart).
	 */
	private void syncShown(Minecraft mc) {
		if (!enabled() || mc.world == null) {
			shownWorld = null;
			return;
		}
		boolean now = mc.getEntityRenderDispatcher().shouldRenderHitboxes();
		boolean wanted = shown.on();
		if (mc.world != shownWorld) {
			shownWorld = mc.world;
			if (now != wanted) {
				if (remember.on()) {
					mc.getEntityRenderDispatcher().setRenderHitboxes(wanted);
					now = wanted;
				} else {
					keepShown(now);
				}
			}
		} else if (wanted != settingWas) {
			if (now != wanted) {
				mc.getEntityRenderDispatcher().setRenderHitboxes(wanted);
				now = wanted;
			}
		} else if (now != stateWas) {
			keepShown(now);
		}
		settingWas = shown.on();
		stateWas = now;
	}

	private void keepShown(boolean now) {
		if (state().set(PlayerMods.Hitbox.SHOWN, now)) {
			com.flintclient.legacy.shared.Shared.settings().recordChange(PlayerMods.Hitbox.ID);
			com.flintclient.legacy.shared.Shared.save();
		}
	}

	/** The kind of {@code e}, in the reference order: players, monsters, animals, projectiles, item drops, others. */
	private static int kind(Entity e) {
		if (e instanceof PlayerEntity) {
			return 0;
		}
		if (e instanceof Monster) {
			return 1;
		}
		if (e instanceof PassiveEntity || e instanceof WaterMobEntity || e instanceof AmbientMobEntity || e instanceof GolemEntity) {
			return 2;
		}
		if (e instanceof ArrowEntity || e instanceof ThrownEntity || e instanceof ProjectileEntity || e instanceof FishingBobberEntity
			|| e instanceof FireworksEntity) {
			return 3;
		}
		if (e instanceof ItemEntity) {
			return 4;
		}
		return 5;
	}

	/** Draws {@code e}'s hitbox at render position ({@code x}, {@code y}, {@code z}) in Minecraft's place. */
	public void draw(Entity e, double x, double y, double z, float tickDelta) {
		Minecraft mc = Minecraft.getInstance();
		int kind = kind(e);
		if (!groupOn[kind].on() || skipFireworks.on() && e instanceof FireworksEntity || mc.player == null || hideF1.on() && mc.options.hideGui) {
			return;
		}
		boolean aimed = mc.crosshairTarget != null && mc.crosshairTarget.entity == e;
		if (groupAimed[kind].on() && !aimed) {
			return;
		}
		if (show.index() == 2 || show.index() == 1 && !aimed) {
			return;
		}
		double away = e.distanceTo(mc.player);
		if (limit.on() && away > distance.value()) {
			return;
		}
		boolean inReach = away <= mc.interactionManager.getReach() + e.width / 2;
		if (onlyHittable.on() && !inReach) {
			return;
		}
		int rgb;
		int opacity;
		if (damaged.on() && e instanceof LivingEntity && ((LivingEntity) e).damagedTimer > 0) {
			rgb = damagedColor.rgb();
			opacity = damagedOpacity.value();
		} else if (target.on() && aimed) {
			rgb = targetColor.rgb();
			opacity = targetOpacity.value();
		} else if (hittable.on() && inReach) {
			rgb = hittableColor.rgb();
			opacity = mainOpacity.value();
		} else {
			int own = groupColor[kind].rgb();
			rgb = own == 0xFFFFFF ? mainColor.rgb() : own;
			opacity = mainOpacity.value();
		}
		float lineWidth = groupWidth[kind].decimal() > 0 ? groupWidth[kind].decimal() : away > distance2.decimal() ? width2.decimal() : width.decimal();
		drawn++;
		GlStateManager.depthMask(false);
		GlStateManager.disableTexture();
		GlStateManager.disableLighting();
		GlStateManager.disableCull();
		GlStateManager.enableBlend();
		GlStateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
		GlStateManager.pushMatrix();
		try {
			if (lineWidth > 0) {
				Box shape = e.getShape();
				Box box = new Box(shape.minX - e.x + x, shape.minY - e.y + y, shape.minZ - e.z + z, shape.maxX - e.x + x, shape.maxY - e.y + y,
					shape.maxZ - e.z + z);
				if (drawOver.on()) {
					// Draw over entity: everything scaled toward the eye (the view entity's eye height above the origin here), so it lies
					// in front of the model and still covers the same spot on screen; the lines keep their pixel width.
					Entity view = mc.getCamera();
					float eyeY = view == null ? 0 : view.getEyeHeight();
					double cx = (box.minX + box.maxX) / 2;
					double cy = (box.minY + box.maxY) / 2 - eyeY;
					double cz = (box.minZ + box.maxZ) / 2;
					double d = Math.sqrt(cx * cx + cy * cy + cz * cz);
					double sx = box.maxX - box.minX;
					double sy = box.maxY - box.minY;
					double sz = box.maxZ - box.minZ;
					double size = Math.sqrt(sx * sx + sy * sy + sz * sz);
					if (d > 1e-3) {
						float k = (float) Math.max(0.05, (d - size) / d);
						GlStateManager.translatef(0, eyeY, 0);
						GlStateManager.scalef(k, k, k);
						GlStateManager.translatef(0, -eyeY, 0);
					}
				}
				if (fill.on() && fillOpacity.value() > 0) {
					filled(box, fillColor.rgb(), alpha(fillOpacity.value()));
				}
				if (dashed.on()) {
					// Dashes in screen pixels: about the dash length at a few blocks away.
					GL11.glEnable(GL11.GL_LINE_STIPPLE);
					GL11.glLineStipple(Math.max(1, Math.round(dashLength.decimal() * 40)), (short) 0x00FF);
				}
				if (outline.on()) {
					int c = outlineColor.rgb();
					GL11.glLineWidth(lineWidth * outlineSize.decimal());
					WorldRenderer.renderOutlineShape(box, (c >> 16) & 255, (c >> 8) & 255, c & 255, alpha(outlineOpacity.value()));
				}
				GL11.glLineWidth(lineWidth);
				WorldRenderer.renderOutlineShape(box, (rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, alpha(opacity));
				GL11.glDisable(GL11.GL_LINE_STIPPLE);
				float half = e.width / 2.0F;
				if (eye.on() && e instanceof LivingEntity) {
					double ey = y + e.getEyeHeight();
					int c = eyeColor.rgb();
					GL11.glLineWidth(eyeWidth.decimal() > 0 ? eyeWidth.decimal() : lineWidth);
					WorldRenderer.renderOutlineShape(new Box(x - half, ey - 0.01, z - half, x + half, ey + 0.01, z + half), (c >> 16) & 255,
						(c >> 8) & 255, c & 255, alpha(eyeOpacity.value()));
				}
				if (look.on() && e instanceof LivingEntity) {
					Vec3d dir = e.getRotationVector(tickDelta);
					int c = lookColor.rgb();
					int a = alpha(lookOpacity.value());
					GL11.glLineWidth(lookWidth.decimal() > 0 ? lookWidth.decimal() : lineWidth);
					Tesselator tesselator = Tesselator.getInstance();
					BufferBuilder buffer = tesselator.getBuffer();
					buffer.begin(GL11.GL_LINES, DefaultVertexFormat.POSITION_COLOR);
					double ey = y + e.getEyeHeight();
					double ex = x + dir.x * 2;
					double eyy = ey + dir.y * 2;
					double ez = z + dir.z * 2;
					line(buffer, x, ey, z, ex, eyy, ez, c, a);
					if (!lookLine.on()) {
						// Minecraft's arrow: four short head lines back from the tip, a tenth of the line long.
						double[] side = perpendicular(dir.x, dir.y, dir.z);
						double ux = dir.y * side[2] - dir.z * side[1];
						double uy = dir.z * side[0] - dir.x * side[2];
						double uz = dir.x * side[1] - dir.y * side[0];
						double l = 0.2;
						double bx = ex - dir.x * l;
						double by = eyy - dir.y * l;
						double bz = ez - dir.z * l;
						line(buffer, ex, eyy, ez, bx + side[0] * l, by + side[1] * l, bz + side[2] * l, c, a);
						line(buffer, ex, eyy, ez, bx - side[0] * l, by - side[1] * l, bz - side[2] * l, c, a);
						line(buffer, ex, eyy, ez, bx + ux * l, by + uy * l, bz + uz * l, c, a);
						line(buffer, ex, eyy, ez, bx - ux * l, by - uy * l, bz - uz * l, c, a);
					}
					tesselator.end();
				}
			}
		} finally {
			GlStateManager.popMatrix();
			GL11.glLineWidth(1);
			GlStateManager.disableBlend();
			GlStateManager.enableTexture();
			GlStateManager.enableLighting();
			GlStateManager.enableCull();
			GlStateManager.depthMask(true);
		}
	}

	private static void line(BufferBuilder buffer, double ax, double ay, double az, double bx, double by, double bz, int c, int a) {
		buffer.vertex(ax, ay, az).color((c >> 16) & 255, (c >> 8) & 255, c & 255, a).nextVertex();
		buffer.vertex(bx, by, bz).color((c >> 16) & 255, (c >> 8) & 255, c & 255, a).nextVertex();
	}

	/** A unit vector at right angles to ({@code x}, {@code y}, {@code z}). */
	private static double[] perpendicular(double x, double y, double z) {
		double px = Math.abs(y) < 0.9 ? -z : 0;
		double py = Math.abs(y) < 0.9 ? 0 : z;
		double pz = Math.abs(y) < 0.9 ? x : -y;
		double n = Math.sqrt(px * px + py * py + pz * pz);
		return n < 1e-9 ? new double[] {1, 0, 0} : new double[] {px / n, py / n, pz / n};
	}

	/** The box's six sides in {@code rgb} at {@code alpha}, seen from inside or out. */
	private static void filled(Box b, int rgb, int alpha) {
		int r = (rgb >> 16) & 255;
		int g = (rgb >> 8) & 255;
		int bl = rgb & 255;
		Tesselator tesselator = Tesselator.getInstance();
		BufferBuilder buffer = tesselator.getBuffer();
		buffer.begin(GL11.GL_QUADS, DefaultVertexFormat.POSITION_COLOR);
		double x0 = b.minX;
		double y0 = b.minY;
		double z0 = b.minZ;
		double x1 = b.maxX;
		double y1 = b.maxY;
		double z1 = b.maxZ;
		quad(buffer, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, r, g, bl, alpha);
		quad(buffer, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, r, g, bl, alpha);
		quad(buffer, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, r, g, bl, alpha);
		quad(buffer, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, r, g, bl, alpha);
		quad(buffer, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, r, g, bl, alpha);
		quad(buffer, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, r, g, bl, alpha);
		tesselator.end();
	}

	private static void quad(BufferBuilder buffer, double ax, double ay, double az, double bx, double by, double bz, double cx, double cy, double cz,
		double dx, double dy, double dz, int r, int g, int b, int a) {
		buffer.vertex(ax, ay, az).color(r, g, b, a).nextVertex();
		buffer.vertex(bx, by, bz).color(r, g, b, a).nextVertex();
		buffer.vertex(cx, cy, cz).color(r, g, b, a).nextVertex();
		buffer.vertex(dx, dy, dz).color(r, g, b, a).nextVertex();
	}

	private static int alpha(int percent) {
		return Math.round(percent * 2.55F);
	}
}
