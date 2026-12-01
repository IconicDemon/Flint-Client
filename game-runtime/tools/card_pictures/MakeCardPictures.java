import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import javax.imageio.ImageIO;

/**
 * Draws Flint's own Right Shift card pictures (white masks, 256 × 256, art inside the 28..228 box like the pack's other
 * pictures) from vector shapes, so they are crisp and redrawn the same way every time. Some reuse a Font Awesome Free glyph
 * (OFL/CC BY 4.0, already shipped as {@code font/fa-solid-900.ttf}, see META-INF/licenses) as one part of the drawing.
 *
 * <pre>java game-runtime/tools/card_pictures/MakeCardPictures.java FA_TTF OUT_DIR [KEY...]</pre>
 *
 * With no keys it draws every picture it knows. Tool only: nothing here ships in the game.
 */
public final class MakeCardPictures {
	static final int SIZE = 256;
	static final int BOX0 = 28;
	static final int BOX = 200;
	/** The pack's line weight at 256 (8 px at 128). */
	static final float LINE = 16;
	static Font fa;

	public static void main(String[] args) throws Exception {
		fa = Font.createFont(Font.TRUETYPE_FONT, new File(args[0]));
		File out = new File(args[1]);
		out.mkdirs();
		Map<String, Supplier<Area>> all = pictures();
		List<String> keys = args.length > 2 ? List.of(args).subList(2, args.length) : List.copyOf(all.keySet());
		for (String key : keys) {
			Supplier<Area> s = all.get(key);
			if (s == null) {
				throw new IllegalArgumentException("no picture " + key);
			}
			write(fit(s.get()), new File(out, key + ".png"));
			System.out.println("wrote " + key);
		}
	}

	// ---- Pictures (drawn in a 200 × 200 box; fitted into the 28..228 box afterwards, keeping their shape) ----

	static Map<String, Supplier<Area>> pictures() {
		Map<String, Supplier<Area>> m = new LinkedHashMap<>();
		m.put("damage_tint", MakeCardPictures::damageTint);
		m.put("hurt_cam", MakeCardPictures::hurtCam);
		m.put("autoperspective", MakeCardPictures::autoPerspective);
		m.put("clumps", MakeCardPictures::clumps);
		m.put("lightleveloverlay", MakeCardPictures::lightLevel);
		m.put("wavy_capes", MakeCardPictures::wavyCapes);
		m.put("hotbar", MakeCardPictures::hotbar);
		m.put("scoreboard", MakeCardPictures::scoreboard);
		m.put("waypoints", MakeCardPictures::waypoints);
		m.put("tiertagger", MakeCardPictures::tierTagger);
		m.put("minimap", MakeCardPictures::minimap);
		m.put("model_gap_fix", MakeCardPictures::modelGapFix);
		m.put("particle_changer", MakeCardPictures::particleChanger);
		m.put("snaplook", MakeCardPictures::snaplook);
		m.put("menu_blur", MakeCardPictures::menuBlur);
		m.put("kill_sounds", MakeCardPictures::killSounds);
		m.put("customchat", MakeCardPictures::customChat);
		m.put("glint", MakeCardPictures::glint);
		m.put("hitbox", MakeCardPictures::hitbox);
		m.put("toastcontrol", MakeCardPictures::toastControl);
		m.put("tooltips", MakeCardPictures::tooltips);
		m.put("sound_physics", MakeCardPictures::soundPhysics);
		m.put("ambient_sounds", MakeCardPictures::ambientSounds);
		m.put("mousestrokes", MakeCardPictures::mousestrokes);
		m.put("serveraddress", MakeCardPictures::serverAddress);
		return m;
	}

	/** Low-health tint: a screen whose corners are flooded, a heart in the middle. */
	static Area damageTint() {
		Area a = ring(rr(0, 18, 200, 164, 26), LINE);
		float in = LINE / 2;
		float leg = 58;
		for (int i = 0; i < 4; i++) {
			float x = i % 2 == 0 ? in : 200 - in;
			float y = i < 2 ? 18 + in : 182 - in;
			float dx = i % 2 == 0 ? leg : -leg;
			float dy = i < 2 ? leg : -leg;
			Path2D p = new Path2D.Float();
			p.moveTo(x, y);
			p.lineTo(x + dx, y);
			p.quadTo(x + dx * 0.32F, y + dy * 0.32F, x, y + dy);
			p.closePath();
			a.add(new Area(p));
		}
		a.add(glyph(0xf004, 100, 100, 66));
		return a;
	}

	/** Hurt camera shake: a tilted camera between shake marks. */
	static Area hurtCam() {
		Area a = glyph(0xf030, 100, 100, 138);
		a.transform(AffineTransform.getRotateInstance(Math.toRadians(-11), 100, 100));
		for (int side = -1; side <= 1; side += 2) {
			a.add(line(100 + side * 86, 72, 100 + side * 86, 128, 13));
			a.add(line(100 + side * 104, 84, 100 + side * 104, 116, 13));
		}
		return a;
	}

	/** First person to third: an eye, an arrow, a player seen from behind. */
	static Area autoPerspective() {
		Area a = glyph(0xf06e, 38, 100, 76);
		a.add(line(84, 100, 120, 100, 12));
		a.add(poly(116, 84, 134, 100, 116, 116));
		a.add(player(168, 100, 112));
		return a;
	}

	/** XP orbs merging: three small orbs move into a big one. */
	static Area clumps() {
		Area a = orb(138, 100, 60);
		a.add(disc(28, 38, 22));
		a.add(disc(20, 100, 22));
		a.add(disc(28, 162, 22));
		a.add(line(56, 50, 70, 58, 11));
		a.add(line(52, 100, 66, 100, 11));
		a.add(line(56, 150, 70, 142, 11));
		return a;
	}

	/** Light levels: four ground tiles, two marked with a light level in pixel digits. */
	static Area lightLevel() {
		Area a = new Area();
		float t = 92;
		for (int i = 0; i < 4; i++) {
			float x = (i % 2) * 108;
			float y = (i / 2) * 108;
			Area tile = new Area(rr(x, y, t, t, 14));
			if (i == 0) {
				tile.subtract(digit(0, x + t / 2, y + t / 2, 13));
			} else if (i == 3) {
				tile.subtract(digit(7, x + t / 2, y + t / 2, 13));
			} else {
				tile = ring(rr(x, y, t, t, 14), 12);
			}
			a.add(tile);
		}
		return a;
	}

	/** A player's back with a cape rippling below the shoulders. */
	static Area wavyCapes() {
		Area a = new Area(rr(72, 0, 56, 52, 10));
		a.add(new Area(rr(34, 56, 132, 16, 8)));
		Path2D cape = new Path2D.Float();
		cape.moveTo(42, 64);
		cape.lineTo(158, 64);
		cape.quadTo(166, 130, 176, 186);
		cape.quadTo(158, 200, 141, 186);
		cape.quadTo(124, 172, 107, 186);
		cape.quadTo(90, 200, 73, 186);
		cape.quadTo(56, 172, 39, 186);
		cape.quadTo(30, 194, 24, 186);
		cape.quadTo(34, 130, 42, 64);
		cape.closePath();
		Area c = new Area(cape);
		Path2D fold = new Path2D.Float();
		fold.moveTo(84, 82);
		fold.quadTo(78, 130, 92, 168);
		Path2D fold2 = new Path2D.Float();
		fold2.moveTo(118, 82);
		fold2.quadTo(126, 126, 114, 164);
		c.subtract(stroke(fold, 9));
		c.subtract(stroke(fold2, 9));
		a.add(c);
		return a;
	}

	/** Hearts above a hotbar, one slot selected. */
	static Area hotbar() {
		Area a = new Area();
		float slot = 24;
		for (int i = 0; i < 9; i++) {
			float x = i * slot;
			if (i == 3) {
				a.add(new Area(rr(x - 3, 58, slot + 6, slot + 6, 5)));
			} else {
				a.add(ring(rr(x + 1, 61, slot - 2, slot - 2, 4), 5));
			}
		}
		for (int i = 0; i < 5; i++) {
			a.add(glyph(0xf004, 20 + i * 44, 18, 34));
		}
		return a;
	}

	/** The sidebar: a title, then lines with their scores on the right. */
	static Area scoreboard() {
		Area a = new Area(rr(24, 0, 152, 200, 16));
		a.subtract(new Area(new Rectangle2D.Float(40, 40, 120, 9)));
		a.subtract(new Area(rr(64, 15, 72, 14, 7)));
		for (int i = 0; i < 4; i++) {
			float y = 66 + i * 32;
			a.subtract(new Area(rr(42, y, 66 - i * 8, 14, 7)));
			a.subtract(new Area(rr(132, y, 24, 14, 7)));
		}
		return a;
	}

	/** A waypoint: a map pin over its beacon beam. */
	static Area waypoints() {
		Area a = glyph(0xf3c5, 100, 54, 108);
		Path2D beam = new Path2D.Float();
		beam.moveTo(90, 118);
		beam.lineTo(110, 118);
		beam.lineTo(118, 178);
		beam.lineTo(82, 178);
		beam.closePath();
		a.add(new Area(beam));
		a.add(new Area(rr(50, 182, 100, 18, 6)));
		return a;
	}

	/** A player's tag with a tier badge on its end. */
	static Area tierTagger() {
		Area a = ring(rr(0, 54, 200, 92, 30), LINE);
		a.add(new Area(rr(28, 84, 74, 15, 7.5F)));
		a.add(new Area(rr(28, 108, 48, 11, 5.5F)));
		Area badge = new Area(new Ellipse2D.Float(118, 54, 92, 92));
		badge.subtract(star(164, 101, 26, 11));
		a.subtract(new Area(new Ellipse2D.Float(108, 44, 112, 112)));
		a.add(badge);
		return a;
	}

	/** A map: a framed patch of terrain with the player's arrow in the middle. */
	static Area minimap() {
		Area a = ring(rr(0, 0, 200, 200, 30), LINE);
		Path2D top = new Path2D.Float();
		top.moveTo(26, 58);
		top.quadTo(60, 30, 96, 50);
		top.quadTo(132, 70, 174, 40);
		Path2D bottom = new Path2D.Float();
		bottom.moveTo(26, 160);
		bottom.quadTo(66, 138, 104, 160);
		bottom.quadTo(140, 178, 174, 150);
		a.add(stroke(top, 9));
		a.add(stroke(bottom, 9));
		a.add(poly(100, 66, 136, 142, 100, 124, 64, 142));
		return a;
	}

	/** A pixel pickaxe with a check badge: item models with their gaps filled. */
	static Area modelGapFix() {
		Area a = new Area();
		float px = 13;
		int n = 13;
		for (int y = 0; y < n; y++) {
			for (int x = 0; x < n; x++) {
				double d = Math.hypot(x + 0.5 - 1.5, y + 0.5 - (n - 1.5));
				boolean head = d >= 10.2 && d <= 12.6 && x >= 2 && y <= n - 3;
				boolean handle = (x + y == n - 1 || x + y == n) && x >= 1 && x <= 8;
				if (head || handle) {
					a.add(new Area(new Rectangle2D.Float(x * px, y * px, px + 0.5F, px + 0.5F)));
				}
			}
		}
		Area badge = new Area(new Ellipse2D.Float(130, 130, 70, 70));
		a.subtract(new Area(new Ellipse2D.Float(120, 120, 90, 90)));
		Path2D check = new Path2D.Float();
		check.moveTo(147, 166);
		check.lineTo(160, 179);
		check.lineTo(184, 152);
		badge.subtract(stroke(check, 11));
		a.add(badge);
		return a;
	}

	/** Particles: Minecraft-style pixel crosses of a few sizes. */
	static Area particleChanger() {
		Area a = pixelCross(104, 96, 24);
		a.add(pixelCross(34, 40, 15));
		a.add(pixelCross(172, 30, 12));
		a.add(pixelCross(170, 166, 16));
		a.add(pixelCross(38, 166, 11));
		return a;
	}

	/** A key with a camera on its face: switch camera view with a key. */
	static Area snaplook() {
		Area a = new Area(rr(0, 0, 200, 200, 34));
		a.subtract(new Area(rr(20, 16, 160, 146, 22)));
		a.add(glyph(0xf030, 100, 90, 96));
		return a;
	}

	/** A menu panel over a blurred, dotted background. */
	static Area menuBlur() {
		Area panel = new Area(rr(64, 56, 136, 144, 18));
		panel.subtract(new Area(new Rectangle2D.Float(80, 88, 104, 8)));
		Area dots = new Area();
		for (int y = 0; y < 5; y++) {
			for (int x = 0; x < 5; x++) {
				float r = 9.5F - (x + y) * 0.55F;
				dots.add(new Area(new Ellipse2D.Float(14 + x * 34 - r, 14 + y * 34 - r, r * 2, r * 2)));
			}
		}
		dots.subtract(new Area(rr(52, 44, 160, 168, 26)));
		panel.add(dots);
		return panel;
	}

	/** A sword with a sound wave: a sound on a kill. */
	static Area killSounds() {
		Area a = sword();
		a.transform(AffineTransform.getScaleInstance(0.8, 0.8));
		a.transform(AffineTransform.getRotateInstance(Math.toRadians(45)));
		a.transform(AffineTransform.getTranslateInstance(72, 116));
		a.add(arcStroke(118, 80, 44, -55, 110, 13));
		a.add(arcStroke(118, 80, 72, -55, 110, 13));
		return a;
	}

	/** Chat with a player head before the first line. */
	static Area customChat() {
		Area a = new Area(rr(0, 14, 200, 136, 30));
		a.add(poly(34, 140, 34, 188, 84, 146));
		a.subtract(new Area(rr(26, 40, 24, 24, 4)));
		a.subtract(new Area(rr(60, 44, 112, 16, 8)));
		a.subtract(new Area(rr(26, 76, 146, 16, 8)));
		a.subtract(new Area(rr(26, 108, 96, 16, 8)));
		return a;
	}

	/** An enchanted book with glint bands across it. */
	static Area glint() {
		Area a = glyph(0xf02d, 100, 100, 178);
		for (int i = 0; i < 2; i++) {
			float o = i * 52;
			a.subtract(line(-10 + o, 120 + o * 0.2F, 120 + o, -10 + o * 0.2F, 12));
		}
		return a;
	}

	/** A player inside a dashed box, with a look line from the head. */
	static Area hitbox() {
		Area a = player(100, 112, 150);
		Area box = new Area();
		float x0 = 36, y0 = 18, x1 = 164, y1 = 200;
		box.add(dashes(x0, y0, x1, y0));
		box.add(dashes(x1, y0, x1, y1));
		box.add(dashes(x1, y1, x0, y1));
		box.add(dashes(x0, y1, x0, y0));
		a.add(box);
		a.add(line(118, 52, 196, 30, 9));
		return a;
	}

	/** A toast sliding in at the top right, with a bell. */
	static Area toastControl() {
		Area a = ring(rr(0, 10, 200, 190, 26), 12);
		Area toast = new Area(rr(66, 34, 116, 56, 14));
		toast.subtract(glyph(0xf0f3, 92, 62, 30));
		toast.subtract(new Area(rr(112, 50, 54, 10, 5)));
		toast.subtract(new Area(rr(112, 66, 36, 9, 4.5F)));
		a.add(toast);
		a.add(line(28, 62, 48, 62, 10));
		a.add(line(36, 78, 50, 78, 10));
		return a;
	}

	/** An item tooltip, its title and lines, with scroll arrows beside it. */
	static Area tooltips() {
		Area a = ring(rr(0, 10, 150, 180, 16), 12);
		a.add(ring(rr(14, 24, 122, 152, 8), 6));
		a.add(new Area(rr(32, 46, 82, 14, 7)));
		a.add(new Area(rr(32, 78, 64, 11, 5.5F)));
		a.add(new Area(rr(32, 102, 74, 11, 5.5F)));
		a.add(new Area(rr(32, 126, 50, 11, 5.5F)));
		a.add(chevron(180, 58, 18, true));
		a.add(chevron(180, 142, 18, false));
		return a;
	}

	/** Sound bouncing off a wall. */
	static Area soundPhysics() {
		Area a = new Area(rr(162, 0, 30, 200, 6));
		a.add(glyph(0xf028, 54, 100, 104));
		Path2D echo = new Path2D.Float();
		echo.moveTo(130, 40);
		echo.quadTo(150, 100, 130, 160);
		a.add(stroke(echo, 12));
		return a;
	}

	/** A tree with the sound of the outdoors around it. */
	static Area ambientSounds() {
		Area a = glyph(0xf1bb, 74, 104, 168);
		a.add(arcStroke(130, 70, 34, -60, 120, 12));
		a.add(arcStroke(130, 70, 60, -60, 120, 12));
		return a;
	}

	/** A mouse leaving a curved trail. */
	static Area mousestrokes() {
		Area a = glyph(0xf8cc, 150, 118, 120);
		Path2D trail = new Path2D.Float();
		trail.moveTo(10, 40);
		trail.quadTo(40, 150, 98, 108);
		Area t = stroke(trail, 12);
		t.subtract(new Area(new Ellipse2D.Float(90, 54, 120, 140)));
		a.add(t);
		return a;
	}

	/** A server with its address bar. */
	static Area serverAddress() {
		Area a = new Area();
		for (int i = 0; i < 2; i++) {
			float y = 20 + i * 62;
			Area unit = new Area(rr(10, y, 180, 50, 12));
			unit.subtract(new Area(new Ellipse2D.Float(150, y + 18, 15, 15)));
			unit.subtract(new Area(rr(30, y + 19, 70, 12, 6)));
			a.add(unit);
		}
		Area bar = ring(rr(0, 150, 200, 46, 23), 11);
		bar.add(new Area(rr(22, 167, 18, 12, 4)));
		bar.add(new Area(rr(48, 167, 18, 12, 4)));
		bar.add(new Area(rr(74, 167, 18, 12, 4)));
		bar.add(new Area(rr(100, 167, 40, 12, 4)));
		a.add(bar);
		return a;
	}

	// ---- Shapes ----

	static RoundRectangle2D rr(float x, float y, float w, float h, float r) {
		return new RoundRectangle2D.Float(x, y, w, h, r * 2, r * 2);
	}

	/** The outline of {@code s} drawn {@code w} wide, inside its edge. */
	static Area ring(RoundRectangle2D s, float w) {
		Area a = new Area(s);
		RoundRectangle2D in = new RoundRectangle2D.Double(s.getX() + w, s.getY() + w, s.getWidth() - 2 * w, s.getHeight() - 2 * w,
			Math.max(0, s.getArcWidth() - 2 * w), Math.max(0, s.getArcHeight() - 2 * w));
		a.subtract(new Area(in));
		return a;
	}

	static Area stroke(Shape s, float w) {
		return new Area(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(s));
	}

	static Area line(float x0, float y0, float x1, float y1, float w) {
		return stroke(new Line2D.Float(x0, y0, x1, y1), w);
	}

	static Area arcStroke(float cx, float cy, float r, float start, float extent, float w) {
		return stroke(new Arc2D.Float(cx - r, cy - r, r * 2, r * 2, start, extent, Arc2D.OPEN), w);
	}

	static Area poly(float... xy) {
		Path2D p = new Path2D.Float();
		p.moveTo(xy[0], xy[1]);
		for (int i = 2; i < xy.length; i += 2) {
			p.lineTo(xy[i], xy[i + 1]);
		}
		p.closePath();
		return new Area(p);
	}

	/** An orb: a disc with a ring cut into it. */
	static Area disc(float cx, float cy, float r) {
		return new Area(new Ellipse2D.Float(cx - r, cy - r, r * 2, r * 2));
	}

	static Area orb(float cx, float cy, float r) {
		Area a = new Area(new Ellipse2D.Float(cx - r, cy - r, r * 2, r * 2));
		float ri = r * 0.5F;
		float w = Math.max(5, r * 0.16F);
		a.subtract(arcStroke(cx, cy, ri, 100, 120, w));
		return a;
	}

	/** A blocky player seen from behind: head, body, arms and legs. */
	static Area player(float cx, float cy, float h) {
		float u = h / 32;
		float top = cy - h / 2;
		Area a = new Area(rr(cx - 4 * u, top, 8 * u, 8 * u, u));
		a.add(new Area(rr(cx - 4 * u, top + 9 * u, 8 * u, 11 * u, u * 0.6F)));
		a.add(new Area(rr(cx - 8.5F * u, top + 9 * u, 3.6F * u, 11 * u, u * 0.6F)));
		a.add(new Area(rr(cx + 4.9F * u, top + 9 * u, 3.6F * u, 11 * u, u * 0.6F)));
		a.add(new Area(rr(cx - 4 * u, top + 21 * u, 3.6F * u, 11 * u, u * 0.6F)));
		a.add(new Area(rr(cx + 0.4F * u, top + 21 * u, 3.6F * u, 11 * u, u * 0.6F)));
		return a;
	}

	/** A pixel cross (a Minecraft crit particle's shape), {@code s} per pixel, 3 pixels across. */
	static Area pixelCross(float cx, float cy, float s) {
		Area a = new Area(new Rectangle2D.Float(cx - s / 2, cy - s * 1.5F, s, s * 3));
		a.add(new Area(new Rectangle2D.Float(cx - s * 1.5F, cy - s / 2, s * 3, s)));
		return a;
	}

	/** A digit drawn as 3 × 5 pixels of {@code s}, centred on (cx, cy). */
	static Area digit(int d, float cx, float cy, float s) {
		String[] glyphs = {"111101101101111", "010110010010111", "111001111100111", "111001111001111", "101101111001001",
			"111100111001111", "111100111101111", "111001010010010", "111101111101111", "111101111001111"};
		String g = glyphs[d];
		Area a = new Area();
		for (int i = 0; i < 15; i++) {
			if (g.charAt(i) == '1') {
				a.add(new Area(new Rectangle2D.Float(cx - 1.5F * s + (i % 3) * s, cy - 2.5F * s + (i / 3) * s, s + 0.3F, s + 0.3F)));
			}
		}
		return a;
	}

	static Area star(float cx, float cy, float r, float ri) {
		Path2D p = new Path2D.Float();
		for (int i = 0; i < 10; i++) {
			double a = Math.toRadians(-90 + i * 36);
			float rr = i % 2 == 0 ? r : ri;
			float x = cx + rr * (float) Math.cos(a);
			float y = cy + rr * (float) Math.sin(a);
			if (i == 0) {
				p.moveTo(x, y);
			} else {
				p.lineTo(x, y);
			}
		}
		p.closePath();
		return new Area(p);
	}

	static Area chevron(float cx, float cy, float s, boolean up) {
		float d = up ? -1 : 1;
		Path2D p = new Path2D.Float();
		p.moveTo(cx - s, cy - d * s / 2);
		p.lineTo(cx, cy + d * s / 2);
		p.lineTo(cx + s, cy - d * s / 2);
		return stroke(p, 11);
	}

	static Area dashes(float x0, float y0, float x1, float y1) {
		Area a = new Area();
		float len = (float) Math.hypot(x1 - x0, y1 - y0);
		int n = Math.max(2, Math.round(len / 34));
		for (int i = 0; i < n; i++) {
			float t0 = (i + 0.18F) / n;
			float t1 = (i + 0.82F) / n;
			a.add(line(x0 + (x1 - x0) * t0, y0 + (y1 - y0) * t0, x0 + (x1 - x0) * t1, y0 + (y1 - y0) * t1, 9));
		}
		return a;
	}

	/** An upright sword, centred on the origin, about 200 tall. */
	static Area sword() {
		Area a = poly(-13, -60, 0, -100, 13, -60, 13, 40, -13, 40);
		a.add(new Area(rr(-44, 40, 88, 18, 7)));
		a.add(new Area(rr(-9, 58, 18, 32, 4)));
		a.add(new Area(new Ellipse2D.Float(-14, 88, 28, 28)));
		return a;
	}

	/** A Font Awesome Free glyph, scaled so its larger side is {@code size}, centred on (cx, cy). */
	static Area glyph(int codepoint, float cx, float cy, float size) {
		if (!fa.canDisplay(codepoint)) {
			throw new IllegalArgumentException("no glyph " + Integer.toHexString(codepoint));
		}
		Font f = fa.deriveFont(100f);
		FontRenderContext frc = new FontRenderContext(null, true, true);
		Shape s = f.createGlyphVector(frc, new String(Character.toChars(codepoint))).getOutline();
		Rectangle2D b = s.getBounds2D();
		double k = size / Math.max(b.getWidth(), b.getHeight());
		AffineTransform t = new AffineTransform();
		t.translate(cx, cy);
		t.scale(k, k);
		t.translate(-b.getCenterX(), -b.getCenterY());
		return new Area(t.createTransformedShape(s));
	}

	// ---- Output ----

	/** Scales and centres the art into the 28..228 box, keeping its shape. */
	static Area fit(Area a) {
		Rectangle2D b = a.getBounds2D();
		double k = BOX / Math.max(b.getWidth(), b.getHeight());
		AffineTransform t = new AffineTransform();
		t.translate(SIZE / 2.0, SIZE / 2.0);
		t.scale(k, k);
		t.translate(-b.getCenterX(), -b.getCenterY());
		a.transform(t);
		return a;
	}

	static void write(Area a, File file) throws Exception {
		BufferedImage img = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		g.setColor(Color.WHITE);
		g.fill(a);
		g.dispose();
		ImageIO.write(img, "png", file);
	}
}
