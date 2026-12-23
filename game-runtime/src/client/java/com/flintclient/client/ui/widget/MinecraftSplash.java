package com.flintclient.client.ui.widget;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.PixelFace;
import com.flintclient.client.render.TextLine;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.jspecify.annotations.Nullable;

/**
 * Minecraft's yellow splash line beside its logo (owner 12-20, r6: "keep vanilla's splash"), read from the game's own jar
 * ({@code assets/minecraft/texts/splashes.txt}, nothing of it bundled with Flint) and drawn where and as the game draws it:
 * Minecraft's font, yellow with its darker copy one font pixel down and right, tilted 20 degrees up, gently pulsing, sized down for a
 * long line. One line is picked when the title opens, and Minecraft's own title screen shows the same one across the menu switch
 * ({@link #line}, {@link #adopt}). Missing or unreadable: nothing is drawn. Render thread.
 */
public final class MinecraftSplash {
	private static final String PATH = "assets/minecraft/texts/splashes.txt";
	private static final int YELLOW = 0xFFFFFF00;
	private static final int SHADOW = 0xFF3F3F00;
	private static final float TILT = (float) Math.toRadians(-20.0);

	private static @Nullable List<String> lines;
	private static final java.util.Map<Integer, TextLine> TEXT = new java.util.HashMap<>();
	private static @Nullable String picked;

	private MinecraftSplash() {
	}

	/** Picks a new line (the title opened again). */
	public static void pick() {
		List<String> all = read();
		picked = all.isEmpty() ? null : all.get(ThreadLocalRandom.current().nextInt(all.size()));
		TEXT.clear();
	}

	/**
	 * The line Flint's menu shows (picked now if none yet), for Minecraft's own title screen to show the same one when the menu
	 * switch opens it (lead 12-22: one splash across Flint and Vanilla). Null when there is none.
	 */
	public static @Nullable String line() {
		if (picked == null) {
			pick();
		}
		return picked;
	}

	/**
	 * Takes the line Minecraft's own title screen shows (its picks include the dated ones and "... IS YOU"), so the menu switch
	 * to Flint keeps it. Formatting codes are left out (drawn as they are, they would show). Blank or null: nothing changes.
	 */
	public static void adopt(@Nullable String line) {
		String plain = line == null ? "" : line.replaceAll("\u00A7.", "").strip();
		if (!plain.isEmpty() && !plain.equals(picked)) {
			picked = plain;
			TEXT.clear();
		}
	}

	/**
	 * Draws the line beside a logo {@code logoTexels} wide whose top-left is at ({@code logoX}, {@code logoTop}) px,
	 * {@code logoPx} px per logo pixel (fractional for a logo drawn between whole sizes), as the game places it against that logo
	 * ({@link #anchorX}, {@link #anchorY}), tilted up, its letters as large against the logo as the game's; and kept inside a
	 * window {@code windowW} px wide, {@link #EDGE} px in from each side (fit audit 12-22: a long line ran off the right edge on
	 * narrow windows): moved in along the logo first, then made smaller.
	 */
	public static void draw(Canvas c, int logoX, int logoTop, float logoPx, float alpha, int logoTexels, int windowW) {
		if (picked == null) {
			pick();
		}
		String line = picked;
		int texelPx = Math.max(1, Math.round(logoPx));
		if (line == null || logoPx <= 0.0F || alpha <= 0.0F) {
			return;
		}
		TextLine text = TEXT.computeIfAbsent(texelPx, k -> new TextLine(PixelFace.fixed(k), line));
		// The game's pulse and its size for a long line: 1.8 less up to 0.1, times 100 over the line's width plus 32 (font pixels).
		int textW = c.width(text);
		float fontW = textW / (float) texelPx;
		float pulse = 1.8F - Math.abs((float) Math.sin((System.currentTimeMillis() % 1000L) / 1000.0F * (float) (Math.PI * 2)) * 0.1F);
		float size = 100.0F / (fontW + 32.0F) * (logoPx / texelPx);
		// Placed for its largest pulse, so the pulse stays about its middle.
		float[] at = fit(logoX + anchorX(logoTexels) * logoPx, PULSE_MAX * size, textW, texelPx, EDGE, windowW - EDGE, SHIFT * logoPx);
		if (at[1] <= 0.0F) {
			return;
		}
		float k = pulse * size * (at[1] / (PULSE_MAX * size));
		float cx = at[0];
		float cy = logoTop + anchorY(logoTexels) * logoPx;
		c.pushRotate(TILT, cx, cy);
		c.pushZoom(k, cx, cy);
		try {
			int a = Math.round(Math.clamp(alpha, 0.0F, 1.0F) * 255.0F) << 24;
			int x = Math.round(cx - c.width(text) / 2.0F);
			int base = c.baselineFor(text, Math.round(cy - 8.0F * texelPx + 3.5F * texelPx));
			c.text(text, x + texelPx, base + texelPx, (SHADOW & 0xFFFFFF) | a);
			c.text(text, x, base, (YELLOW & 0xFFFFFF) | a);
		} finally {
			c.popOffset();
			c.popOffset();
		}
	}

	/** Kept this far inside the window's sides, px. */
	static final int EDGE = 16;
	/** Moved in along the logo at most this many logo pixels before it is made smaller. */
	static final float SHIFT = 48.0F;
	/** The game's pulse at its largest. */
	static final float PULSE_MAX = 1.8F;

	/**
	 * Where the game centres its splash against its logo, in logo pixels from the logo's left: 251 for the 256-wide logo of 1.20
	 * and later (its centre plus 123), 227 for the older 274-wide picture (1.8.9 to 1.19.2: its centre plus 90). Pure.
	 */
	static float anchorX(int logoTexels) {
		return logoTexels > LOGO_NEW ? 227.0F : 251.0F;
	}

	/** And in logo pixels below the logo's top: 39 (69 against a logo at 30), 40 for the older picture (70). Pure. */
	static float anchorY(int logoTexels) {
		return logoTexels > LOGO_NEW ? 40.0F : 39.0F;
	}

	private static final int LOGO_NEW = 256;

	/**
	 * How far the tilted line reaches right of its centre at zoom {@code k}: {@code textW} px wide and {@code t} px a font pixel
	 * (its shadow one font pixel right and down), turned 20 degrees, its corners either way up. Pure.
	 */
	static float reachRight(float k, float textW, float t) {
		return k * (COS * (textW / 2.0F + t) + SIN * 9.0F * t);
	}

	/** And left of it. Pure. */
	static float reachLeft(float k, float textW, float t) {
		return k * (COS * textW / 2.0F + SIN * 9.0F * t);
	}

	private static final float COS = (float) Math.cos(TILT);
	private static final float SIN = Math.abs((float) Math.sin(TILT));

	/**
	 * The line's centre and zoom kept between {@code minX} and {@code maxX} (px): {centre x, zoom}. Moved left along the logo by
	 * up to {@code maxShift} px first, then the zoom made smaller until it fits (0: no room at all). Unchanged where it fits. Pure.
	 */
	static float[] fit(float cx, float k, float textW, float t, float minX, float maxX, float maxShift) {
		float over = cx + reachRight(k, textW, t) - maxX;
		if (over > 0.0F) {
			cx -= Math.min(over, maxShift);
		}
		float right = reachRight(1.0F, textW, t);
		float left = reachLeft(1.0F, textW, t);
		float most = Math.min((maxX - cx) / right, (cx - minX) / left);
		return new float[] {cx, Math.max(0.0F, Math.min(k, most))};
	}

	private static List<String> read() {
		List<String> got = lines;
		if (got != null) {
			return got;
		}
		got = new ArrayList<>();
		try {
			ClassLoader loader = MinecraftSplash.class.getClassLoader();
			try (InputStream in = loader == null ? null : loader.getResourceAsStream(PATH)) {
				if (in != null) {
					BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
					for (String s; (s = reader.readLine()) != null; ) {
						String t = s.strip();
						// Lines with formatting codes are left out (drawn as they are, they would show the codes).
						if (!t.isEmpty() && t.indexOf('\u00A7') < 0) {
							got.add(t);
						}
					}
				}
			}
		} catch (Exception | LinkageError e) {
			got = new ArrayList<>();
		}
		lines = got;
		return got;
	}
}
