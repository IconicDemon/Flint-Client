package com.flintclient.client.cosmetics;

import com.flintclient.client.platform.KeyInput;
import com.flintclient.client.platform.Keys;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsKeyCap;
import com.flintclient.client.ui.kit.ds.DsMotion;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsScreen;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import org.jspecify.annotations.Nullable;

/**
 * The emote wheel (hold the wheel key, B by default), 1.0.9's look (direction A, design 19), the same on every line that has
 * emotes: a translucent round plate with your 8 emote slots around it (slot number top-left, the emote's name; an empty slot a
 * quiet "+" and "Empty"), the slot pointed at filled and ringed (no glow), and in the middle disc its name over "Release to
 * play". A hint bar along the bottom says how it works: the wheel key held, point, release to play, 1-8 to pick at once, Esc to
 * cancel; with nothing on the wheel it says where emotes are put on it instead.
 *
 * <p>Point at a slot and let go of the wheel key (or click) to play it; 1 to 8 play that slot at once; Esc, or letting go in
 * the middle, closes it. The game keeps running behind it (a kit screen never pauses), the mouse is freed as for any screen,
 * and it makes no sound (playing an emote isn't an interface cue). Each line's engine screen is a thin host
 * ({@code cosmetics.platform.EmoteWheelScreen}, 1.8.9's {@code EmoteWheelScreen189}) giving the slots, playing one and
 * recognising the wheel key. Platform-free.
 */
public abstract class EmoteWheel extends DsScreen {
	public static final int SLOTS = 8;
	// ---------- design 19 at full size (units: 1 unit = 2 design px at GUI 2) ----------
	private static final float PLATE_R = 157;
	private static final float ORBIT = 116;
	private static final float TILE = 64;
	private static final float DISC_R = 52;
	/** Pointing nearer the middle than this picks nothing (letting go there closes the wheel). */
	private static final float DEAD = 24;
	private static final float HINT_H = 22;
	private static final float HINT_GAP = Ds.S16;

	private final TextLine[] numbers = new TextLine[SLOTS];
	private final TextLine[] names = new TextLine[SLOTS];
	private final TextLine empty = DsType.line(DsType.CAPTION, "Empty");
	private final TextLine centreBig = DsType.line(DsType.HEADLINE, "");
	private final TextLine centreSmall = DsType.line(DsType.TITLE, "");
	private final TextLine centreNote = DsType.line(DsType.BODY, "");
	// The hint bar.
	private final TextLine keyCap = DsType.line(DsType.CAPTION, "B");
	private final TextLine hold = DsType.line(DsType.LABEL, "Hold");
	private final TextLine point = DsType.line(DsType.LABEL, "Point");
	private final TextLine release = DsType.line(DsType.LABEL, "Release to play");
	private final TextLine one = DsType.line(DsType.CAPTION, "1");
	private final TextLine dash = DsType.line(DsType.LABEL, "–");
	private final TextLine eight = DsType.line(DsType.CAPTION, "8");
	private final TextLine quick = DsType.line(DsType.LABEL, "Quick pick");
	private final TextLine esc = DsType.line(DsType.CAPTION, "Esc");
	private final TextLine cancel = DsType.line(DsType.LABEL, "Cancel");
	private final TextLine dot = DsType.line(DsType.LABEL, "·");
	/** Where emotes are put on the wheel, with the key that opens Flint's menu (none while another mod has Right Shift). */
	private final TextLine emptyHint = DsType.line(DsType.LABEL, "Put emotes on your wheel in Cosmetics ("
		+ (MenuHost.openKeyBound() ? MenuHost.openKeyName() : "Flint menu") + ")");
	private final float[] lit = new float[SLOTS];
	private final Plate plate = new Plate();
	private int hovered = -1;
	private int shownCentre = Integer.MIN_VALUE;
	private boolean anyEmote;
	private boolean chosen;
	private boolean seenDown;
	// ---------- layout (units) ----------
	private float cx;
	private float cy;
	private float k = 1;

	protected EmoteWheel() {
		super("Emotes", 320, 260);
		for (int i = 0; i < SLOTS; i++) {
			numbers[i] = DsType.line(DsType.CAPTION, Integer.toString(i + 1));
			names[i] = DsType.line(DsType.LABEL, "");
		}
	}

	// ---------- what each line's host gives ----------

	/** The emote in {@code slot} (0..7) as the wheel names it, or null for an empty slot. */
	protected abstract @Nullable String slotName(int slot);

	/** Plays the emote in {@code slot} (the wheel has closed). */
	protected abstract void playSlot(int slot);

	/** Whether {@code key} is the wheel key, whose release plays the slot pointed at. */
	protected abstract boolean isWheelKey(KeyInput key);

	/** The wheel key's name for its key cap ("B"). */
	protected String wheelKeyName() {
		return "B";
	}

	/**
	 * Whether the wheel key is held now, for an engine whose screens hear no key releases: 1 held, 0 let go, -1 unknown (the
	 * release arrives through {@link #isWheelKey}). Asked every tick.
	 */
	protected int wheelKeyHeld() {
		return -1;
	}

	/** A slot shown as pointed at whatever the pointer does (QA captures), or -1. */
	protected int heldHover() {
		return -1;
	}

	// ---------- the screen ----------

	@Override
	protected void build(Node root) {
		boolean any = false;
		for (int i = 0; i < SLOTS; i++) {
			String name = slotName(i);
			names[i].set(name == null ? "" : name);
			any |= name != null;
		}
		anyEmote = any;
		String key = wheelKeyName();
		keyCap.set(key.isEmpty() ? "B" : key);
		root.add(plate);
	}

	@Override
	protected void layoutContent(float width, float height) {
		plate.setBounds(0, 0, width, height);
		cx = width / 2;
		cy = height / 2;
		// The plate stays centred on the screen (where the pointer starts) and shrinks to leave the hint bar its room.
		float room = height / 2 - (HINT_H + 2 * HINT_GAP);
		k = Math.max(0.55F, Math.min(1, Math.min(room / PLATE_R, (width / 2 - Ds.S16) / PLATE_R)));
	}

	/** Opened with the keyboard (the wheel key), nothing is focused. */
	@Override
	protected void initialFocus(boolean keyboard) {
	}

	@Override
	protected void update() {
		int held = wheelKeyHeld();
		if (held == 1) {
			seenDown = true;
		} else if (held == 0 && seenDown) {
			// Only a key seen held (opened by a real press): a wheel opened another way stays until a click or Esc.
			choose(hovered);
		}
	}

	@Override
	protected boolean keyUp(KeyInput key) {
		if (isWheelKey(key)) {
			choose(hovered);
			return true;
		}
		return super.keyUp(key);
	}

	@Override
	protected boolean keyDown(KeyInput key) {
		int digit = Keys.digit(key.key());
		if (digit >= 1 && digit <= SLOTS) {
			if (slotName(digit - 1) != null) {
				choose(digit - 1);
			}
			return true;
		}
		return super.keyDown(key);
	}

	/** Closes the wheel at once (no fade: the emote starts as the key is let go) and plays {@code slot}'s emote, if any. */
	private void choose(int slot) {
		if (chosen) {
			return;
		}
		chosen = true;
		boolean play = slot >= 0 && slot < SLOTS && slotName(slot) != null;
		finishClose();
		if (play) {
			playSlot(slot);
		}
	}

	/** In a world: a light scrim over the game (no blur: the game stays readable behind the wheel). */
	@Override
	protected void paintBackdrop(Canvas c) {
		if (!hostInWorld()) {
			super.paintBackdrop(c);
			return;
		}
		float previous = c.opacity();
		c.setOpacity(previous * opacity());
		c.fill(0, 0, c.px(hostGuiWidth()) + c.scale(), c.px(hostGuiHeight()) + c.scale(), DsTheme.alpha(DsTheme.DIM, 0.55F));
		c.setOpacity(previous);
	}

	/** The slot at ({@code x}, {@code y}) units: by its angle from the middle, slot 0 at the top going clockwise; -1 near the middle. */
	static int slotAt(float x, float y, float cx, float cy, float dead) {
		float dx = x - cx;
		float dy = y - cy;
		if (dx * dx + dy * dy < dead * dead) {
			return -1;
		}
		double angle = Math.atan2(dx, -dy);
		int s = (int) Math.floor((angle + Math.PI / SLOTS) / (2 * Math.PI / SLOTS));
		return Math.floorMod(s, SLOTS);
	}

	/** Sets the middle's words for what is pointed at (only when that changes). */
	private void centreFor(int slot) {
		if (slot == shownCentre) {
			return;
		}
		shownCentre = slot;
		String title;
		String note;
		if (slot >= 0 && slotName(slot) != null) {
			title = names[slot].text();
			note = "Release to play";
		} else if (slot >= 0) {
			title = "Empty slot";
			note = "Nothing to play";
		} else if (anyEmote) {
			title = "Emotes";
			note = "Point at an emote";
		} else {
			title = "No emotes yet";
			note = "Add in Cosmetics";
		}
		centreBig.set(title);
		centreSmall.set(title);
		centreNote.set(note);
	}

	/** The whole wheel: one node over the screen, so a click anywhere picks by angle as letting go of the key does. */
	private final class Plate extends Node {
		@Override
		public boolean interactive() {
			return true;
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			choose(slotAt(mx, my, cx, cy, DEAD * k));
			return false;
		}

		@Override
		protected void paint(Canvas c) {
			int forced = heldHover();
			hovered = forced >= 0 ? forced : slotAt(EmoteWheel.this.mouseX(), EmoteWheel.this.mouseY(), cx, cy, DEAD * k);
			centreFor(hovered);

			float r = PLATE_R * k;
			DsPaint.surface(c, cx - r, cy - r, 2 * r, 2 * r, r, DsTheme.alpha(DsTheme.SURFACE_1, 0.72F), DsTheme.LINE);

			float t = TILE * k;
			float orbit = ORBIT * k;
			float rr = Ds.rCard();
			for (int i = 0; i < SLOTS; i++) {
				boolean filled = !names[i].text().isEmpty();
				lit[i] = DsMotion.hover(lit[i], i == hovered && filled);
				double a = i * 2 * Math.PI / SLOTS;
				float sx = cx + (float) Math.sin(a) * orbit;
				float sy = cy - (float) Math.cos(a) * orbit;
				float x0 = sx - t / 2;
				float y0 = sy - t / 2;
				int base = DsTheme.alpha(DsTheme.SURFACE_2, 0.9F);
				int fill = DsTheme.mix(base, DsTheme.over(DsTheme.SURFACE_2, DsTheme.SELECTED), lit[i]);
				int border = DsTheme.mix(DsTheme.LINE, DsTheme.LINE_FOCUS, lit[i]);
				DsPaint.surface(c, x0, y0, t, t, rr, fill, border);
				DsPaint.text(c, numbers[i], x0 + Ds.S8, y0 + Ds.S8 + 1, 0, DsTheme.TEXT_3);
				if (filled) {
					DsPaint.textCentered(c, names[i], sx, sy + Ds.S4, t - Ds.S8, DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, lit[i]));
				} else {
					DsIcons.drawCentered(c, DsIcon.PLUS, sx, sy - Ds.S4, Ds.ICON_SM, DsTheme.TEXT_4);
					DsPaint.textCentered(c, empty, sx, sy + Ds.S12, t - Ds.S8, DsTheme.TEXT_4);
				}
			}

			// The middle: what is pointed at.
			float d = DISC_R * k;
			DsPaint.surface(c, cx - d, cy - d, 2 * d, 2 * d, d, DsTheme.alpha(DsTheme.SURFACE_2, 0.94F), DsTheme.LINE);
			float roomW = 2 * d - Ds.S16;
			boolean big = !DsPaint.overflows(c, centreBig, roomW);
			TextLine title = big ? centreBig : centreSmall;
			float titleH = DsType.lineHeight(big ? DsType.HEADLINE : DsType.TITLE);
			float noteH = DsType.lineHeight(DsType.BODY);
			float top = cy - (titleH + Ds.S4 + noteH) / 2;
			DsPaint.textCentered(c, title, cx, top + titleH / 2, roomW, DsTheme.TEXT);
			DsPaint.textCentered(c, centreNote, cx, top + titleH + Ds.S4 + noteH / 2, roomW, DsTheme.TEXT_2);

			paintHints(c);
		}

		/** The hint bar: measured, then drawn, centred along the bottom (no allocation). */
		private void paintHints(Canvas c) {
			float total = hints(c, 0, 0, false);
			float barW = total + 2 * Ds.S16;
			float barY = h - HINT_GAP - HINT_H;
			float bx = cx - barW / 2;
			DsPaint.surface(c, bx, barY, barW, HINT_H, Ds.rCard(), DsTheme.alpha(DsTheme.SURFACE_1, 0.9F), DsTheme.LINE);
			hints(c, bx + Ds.S16, barY + HINT_H / 2, true);
		}

		/** Lays the hints out from {@code x} on {@code midY}, drawing them when {@code draw}; returns their width. */
		private float hints(Canvas c, float x, float midY, boolean draw) {
			float at = x;
			if (!anyEmote) {
				at = word(c, emptyHint, at, midY, draw, DsTheme.TEXT_2);
				at = separator(c, at, midY, draw);
				at = cap(c, esc, at, midY, draw);
				at = word(c, cancel, at + Ds.S8, midY, draw, DsTheme.TEXT);
				return at - x;
			}
			at = cap(c, keyCap, at, midY, draw);
			at = word(c, hold, at + Ds.S8, midY, draw, DsTheme.TEXT);
			at = separator(c, at, midY, draw);
			if (draw) {
				DsIcons.drawCentered(c, DsIcon.MOUSE, at + Ds.ICON_SM / 2, midY, Ds.ICON_SM, DsTheme.TEXT_2);
			}
			at = word(c, point, at + Ds.ICON_SM + Ds.S8, midY, draw, DsTheme.TEXT);
			at = separator(c, at, midY, draw);
			at = word(c, release, at, midY, draw, DsTheme.TEXT);
			at = separator(c, at, midY, draw);
			at = cap(c, one, at, midY, draw);
			at = word(c, dash, at + Ds.S4, midY, draw, DsTheme.TEXT_3);
			at = cap(c, eight, at + Ds.S4, midY, draw);
			at = word(c, quick, at + Ds.S8, midY, draw, DsTheme.TEXT);
			at = separator(c, at, midY, draw);
			at = cap(c, esc, at, midY, draw);
			at = word(c, cancel, at + Ds.S8, midY, draw, DsTheme.TEXT);
			return at - x;
		}

		private float word(Canvas c, TextLine line, float x, float midY, boolean draw, int ink) {
			if (draw) {
				DsPaint.text(c, line, x, midY, 0, ink);
			}
			return x + DsPaint.width(c, line);
		}

		private float separator(Canvas c, float x, float midY, boolean draw) {
			return word(c, dot, x + Ds.S8, midY, draw, DsTheme.TEXT_4) + Ds.S8;
		}

		private float cap(Canvas c, TextLine line, float x, float midY, boolean draw) {
			float w = Math.max(DsKeyCap.HEIGHT, DsPaint.width(c, line) + Ds.S8);
			if (draw) {
				DsKeyCap.paintCap(c, line, x, midY - DsKeyCap.HEIGHT / 2, w, DsTheme.TEXT_2);
			}
			return x + w;
		}
	}

	// ---------- QA ----------

	/**
	 * QA tours: opens a wheel with made-up slots, playing nothing: {@code names} comma-separated ("-" for an empty slot,
	 * "empty" for none), {@code hover} the slot shown as pointed at (-1: the pointer's).
	 */
	public static String qaOpen(String names, int hover) {
		String[] slots = new String[SLOTS];
		if (!"empty".equals(names)) {
			String[] parts = names.split(",");
			for (int i = 0; i < SLOTS && i < parts.length; i++) {
				String n = parts[i].strip();
				slots[i] = n.isEmpty() || n.equals("-") ? null : n;
			}
		}
		MenuHost.show(new Demo(slots, hover));
		return "emote wheel open (demo)";
	}

	/** {@link #qaOpen}'s wheel. */
	private static final class Demo extends EmoteWheel {
		private final @Nullable String[] slots;
		private final int hover;

		Demo(@Nullable String[] slots, int hover) {
			this.slots = slots;
			this.hover = hover;
		}

		@Override
		protected @Nullable String slotName(int slot) {
			return slots[slot];
		}

		@Override
		protected void playSlot(int slot) {
			com.flintclient.client.FlintLog.LOGGER.info("Flint QA: emote wheel demo picked slot {}", slot + 1);
		}

		@Override
		protected boolean isWheelKey(KeyInput key) {
			return false;
		}

		@Override
		protected int heldHover() {
			return hover;
		}
	}
}
