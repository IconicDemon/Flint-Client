package com.flintclient.client.control.hud.render;

import com.flintclient.client.control.hud.TextOut;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.ExtraHudMods;
import com.flintclient.client.platform.HudData;
import com.flintclient.client.render.Palette;

/**
 * The views of {@link ExtraHudMods}: the counters say only what their text is ({@link TextModuleView} draws them in the shared
 * box look); the shape and the clock face draw themselves with the pen's boxes and rings. Allocation-free once warmed up.
 */
final class ExtraViews {
	private ExtraViews() {
	}

	static final class BatteryView extends TextModuleView {
		private final TextOut o = new TextOut();

		BatteryView(int surface) {
			super(ExtraHudMods.Battery.ID, surface, ExtraHudMods.Battery.STYLE);
		}

		@Override
		long refreshNanos() {
			return 1_000_000_000L;
		}

		@Override
		int compose(ModuleState state, int mode, long nowNanos, char[] out) {
			int percent;
			boolean charging;
			if (mode == SAMPLE) {
				percent = 76;
				charging = false;
			} else {
				percent = BatteryLevel.percent(nowNanos);
				charging = BatteryLevel.charging();
				if (percent < 0) {
					return -1;
				}
			}
			o.start(out);
			if (state.bool(ExtraHudMods.Battery.LABEL)) {
				o.text("Battery ");
			}
			o.integer(percent).ch('%');
			if (charging && state.bool(ExtraHudMods.Battery.CHARGING)) {
				o.text(" charging");
			}
			if (!charging && percent < state.integer(ExtraHudMods.Battery.LOW_AT)) {
				colors[0] = 0xFF000000 | state.rgb(ExtraHudMods.Battery.LOW_COLOR);
			}
			return o.length();
		}

		@Override
		String emptyReason() {
			return "This computer has no battery";
		}
	}

	static final class CustomTextView extends TextModuleView {
		private final TextOut o = new TextOut();

		CustomTextView(int surface) {
			super(ExtraHudMods.CustomText.ID, surface, ExtraHudMods.CustomText.STYLE);
		}

		@Override
		String emptyReason() {
			return "Write your text in its settings";
		}

		@Override
		long refreshNanos() {
			return 250_000_000L;
		}

		@Override
		int compose(ModuleState state, int mode, long nowNanos, char[] out) {
			String text = state.text(ExtraHudMods.CustomText.TEXT);
			// Nothing on the HUD until the player writes their own (fit review 12-22: "Your text here" showed in the game); the
			// HUD editor and the settings preview still show the example.
			if (text.isBlank() || mode == HUD && text.equals(ExtraHudMods.CustomText.TEXT.defaultValue())) {
				return -1;
			}
			o.start(out);
			int lines = 1;
			for (int i = 0; i < text.length() && o.length() < out.length - 1; i++) {
				char c = text.charAt(i);
				if (c == '\\' && i + 1 < text.length() && text.charAt(i + 1) == 'n') {
					i++;
					if (lines < MAX_LINES) {
						o.ch('\n');
						lines++;
					} else {
						o.ch(' ');
					}
				} else {
					o.ch(c);
				}
			}
			return o.length();
		}
	}

	static final class ChunksView extends TextModuleView {
		private final TextOut o = new TextOut();

		ChunksView(int surface) {
			super(ExtraHudMods.ChunkCounter.ID, surface, ExtraHudMods.ChunkCounter.STYLE);
		}

		@Override
		long refreshNanos() {
			return 500_000_000L;
		}

		@Override
		int compose(ModuleState state, int mode, long nowNanos, char[] out) {
			int chunks;
			if (mode == SAMPLE) {
				chunks = 441;
			} else {
				if (!HudData.inWorld()) {
					return -1;
				}
				chunks = HudData.loadedChunks();
			}
			o.start(out);
			if (state.bool(ExtraHudMods.ChunkCounter.LABEL)) {
				o.text("Chunks ");
			}
			return o.integer(chunks).length();
		}
	}

	static final class EntitiesView extends TextModuleView {
		private final TextOut o = new TextOut();

		EntitiesView(int surface) {
			super(ExtraHudMods.EntityCounter.ID, surface, ExtraHudMods.EntityCounter.STYLE);
		}

		@Override
		long refreshNanos() {
			return 250_000_000L;
		}

		@Override
		int compose(ModuleState state, int mode, long nowNanos, char[] out) {
			int entities;
			if (mode == SAMPLE) {
				entities = 57;
			} else {
				entities = HudData.entityCount();
				if (entities < 0) {
					return -1;
				}
			}
			o.start(out);
			if (state.bool(ExtraHudMods.EntityCounter.LABEL)) {
				o.text("Entities ");
			}
			return o.integer(entities).length();
		}
	}

	static final class WeatherView extends TextModuleView {
		private static final int RAIN = 0xFF6FA8FF;
		private static final int THUNDER = 0xFFB98CFF;
		private final TextOut o = new TextOut();

		WeatherView(int surface) {
			super(ExtraHudMods.Weather.ID, surface, ExtraHudMods.Weather.STYLE);
		}

		@Override
		long refreshNanos() {
			return 500_000_000L;
		}

		@Override
		int compose(ModuleState state, int mode, long nowNanos, char[] out) {
			int weather = mode == SAMPLE ? HudData.RAIN : HudData.weather();
			if (weather < 0) {
				return -1;
			}
			o.start(out);
			if (state.bool(ExtraHudMods.Weather.LABEL)) {
				o.text("Weather ");
			}
			o.text(weather == HudData.THUNDER ? "Thunder" : weather == HudData.RAIN ? "Rain" : "Clear");
			if (state.bool(ExtraHudMods.Weather.COLORS) && weather != HudData.CLEAR) {
				colors[0] = weather == HudData.THUNDER ? THUNDER : RAIN;
			}
			return o.length();
		}
	}

	static final class AboveView extends TextModuleView {
		private final TextOut o = new TextOut();

		AboveView(int surface) {
			super(ExtraHudMods.BlockAbove.ID, surface, ExtraHudMods.BlockAbove.STYLE);
		}

		@Override
		long refreshNanos() {
			return 100_000_000L;
		}

		@Override
		int compose(ModuleState state, int mode, long nowNanos, char[] out) {
			int range = state.integer(ExtraHudMods.BlockAbove.RANGE);
			int free;
			if (mode == SAMPLE) {
				free = 3;
			} else {
				if (!HudData.inWorld()) {
					return -1;
				}
				free = HudData.blocksAbove(range);
			}
			if (free < 0 && state.bool(ExtraHudMods.BlockAbove.HIDE_CLEAR) && mode == HUD) {
				return -1;
			}
			o.start(out);
			if (free < 0) {
				// Nothing within range: said in words (fit review 12-22: "Above —" meant nothing).
				o.text(state.bool(ExtraHudMods.BlockAbove.LABEL) ? "Nothing above" : "—");
			} else {
				if (state.bool(ExtraHudMods.BlockAbove.LABEL)) {
					o.text("Above ");
				}
				o.integer(free);
				if (free <= state.integer(ExtraHudMods.BlockAbove.WARN_AT)) {
					colors[0] = 0xFF000000 | state.rgb(ExtraHudMods.BlockAbove.WARN_COLOR);
				}
			}
			return o.length();
		}
	}

	/** The ender chest's 27 slots as last seen, a 9 by 3 grid like Inventory's HUD. */
	static final class EnderView extends ModuleView {
		private static final int COLUMNS = 9;
		private static final int ROWS = 3;
		private final Object[] stacks = new Object[COLUMNS * ROWS];
		private boolean shown;
		private boolean background;
		private int cell;

		EnderView(int surface) {
			super(ExtraHudMods.EnderChest.ID, surface);
		}

		@Override
		void update(ModuleState state, int mode, long nowNanos) {
			background = state.bool(ExtraHudMods.EnderChest.BACKGROUND);
			if (mode == SAMPLE || mode == PLACEHOLDER) {
				java.util.Arrays.fill(stacks, com.flintclient.client.platform.ItemPainter.none());
				stacks[0] = com.flintclient.client.platform.ItemPainter.sample("diamond", 12);
				stacks[4] = com.flintclient.client.platform.ItemPainter.sample("ender_pearl", 16);
				stacks[13] = com.flintclient.client.platform.ItemPainter.sample("golden_apple", 5);
				shown = true;
				return;
			}
			if (!HudData.enderChest(stacks)) {
				shown = false;
				return;
			}
			boolean any = false;
			for (Object stack : stacks) {
				any |= !com.flintclient.client.platform.ItemPainter.empty(stack);
			}
			shown = any || state.bool(ExtraHudMods.EnderChest.SHOW_EMPTY);
		}

		@Override
		void measure(HudPen p, ModuleState state) {
			cell = Math.max(10, p.s.px(18));
			int pad = background ? p.s.px(3) : 0;
			width = shown ? cell * COLUMNS + 2 * pad : 0;
			height = shown ? cell * ROWS + 2 * pad : 0;
		}

		@Override
		void draw(HudPen p, ModuleState state, int x, int y) {
			if (!shown) {
				return;
			}
			int pad = background ? p.s.px(3) : 0;
			if (background) {
				p.fill(x, y, x + width, y + height, 0x70000000);
			}
			int item = Math.max(8, p.s.px(16));
			int inset = (cell - item) / 2;
			for (int i = 0; i < stacks.length; i++) {
				int cx = x + pad + (i % COLUMNS) * cell;
				int cy = y + pad + (i / COLUMNS) * cell;
				if (background) {
					p.fill(cx + 1, cy + 1, cx + cell - 1, cy + cell - 1, 0x30FFFFFF);
				}
				Object stack = stacks[i];
				if (!com.flintclient.client.platform.ItemPainter.empty(stack)) {
					p.item(stack, cx + inset, cy + inset, item, null);
				}
			}
		}

		@Override
		void forget() {
			java.util.Arrays.fill(stacks, null);
		}

		@Override
		String emptyReason() {
			return "Open your ender chest once on this server";
		}
	}

	/** Your skin's face, and your name beside it when chosen. */
	static final class HeadView extends ModuleView {
		private final HudText name = new HudText("");
		private String shownName = "";
		private int face;
		private int nameW;

		HeadView(int surface) {
			super(ExtraHudMods.PlayerHead.ID, surface);
		}

		@Override
		void update(ModuleState state, int mode, long nowNanos) {
			if (state.bool(ExtraHudMods.PlayerHead.NAME)) {
				String own = com.flintclient.client.platform.Faces.ownName();
				if (own == null) {
					own = "";
				}
				if (!own.equals(shownName)) {
					shownName = own;
					name.set(own);
				}
			}
		}

		@Override
		void measure(HudPen p, ModuleState state) {
			face = Math.max(8, p.s.px(state.integer(ExtraHudMods.PlayerHead.SIZE)));
			nameW = state.bool(ExtraHudMods.PlayerHead.NAME) && !shownName.isEmpty() ? p.width(name, HudFaces.VALUE) : 0;
			width = face + (nameW > 0 ? p.s.space + nameW : 0);
			height = Math.max(face, nameW > 0 ? p.s.lineH : 0);
		}

		@Override
		void draw(HudPen p, ModuleState state, int x, int y) {
			com.flintclient.client.platform.Faces.own(p.frame(), x, y + (height - face) / 2, face);
			if (nameW > 0) {
				int baseline = p.baseline(y + (height - p.s.lineH) / 2);
				p.text(name, HudFaces.VALUE, x + face + p.s.space, baseline, 0xFF000000 | state.rgb(ExtraHudMods.PlayerHead.NAME_COLOR));
			}
		}

		@Override
		boolean ownLook() {
			return true;
		}

		@Override
		boolean panelled() {
			return false;
		}
	}

	/** The line being sung now (and the next one, dimmed), for the song Music Player shows. */
	static final class LyricsView extends TextModuleView {
		private static final int MUSIC = com.flintclient.client.control.feature.Mods.index(
			com.flintclient.client.control.model.mods.MusicMods.MusicPlayer.ID);
		private final TextOut o = new TextOut();

		LyricsView(int surface) {
			super(ExtraHudMods.Lyrics.ID, surface, ExtraHudMods.Lyrics.STYLE);
		}

		@Override
		long refreshNanos() {
			return 200_000_000L;
		}

		@Override
		int compose(ModuleState state, int mode, long nowNanos, char[] out) {
			boolean next = state.bool(ExtraHudMods.Lyrics.NEXT);
			o.start(out);
			if (mode == SAMPLE) {
				o.text("♪ Here comes the sun");
				if (next) {
					o.ch('\n').text("And I say it's all right");
					colors[1] = 0xFF000000 | state.rgb(ExtraHudMods.Lyrics.NEXT_COLOR);
				}
				return o.length();
			}
			com.flintclient.client.control.feature.NowPlaying np = com.flintclient.client.control.feature.NowPlaying.get();
			np.update(nowNanos, com.flintclient.client.control.feature.Mods.state(MUSIC)
				.bool(com.flintclient.client.control.model.mods.MusicMods.MusicPlayer.MUSIC_ONLY));
			if (np.status() != com.flintclient.client.control.feature.NowPlaying.Status.TRACK) {
				return -1;
			}
			java.util.List<com.flintclient.client.control.feature.Lyrics.Line> lines = com.flintclient.client.control.feature.Lyrics.lines(np.title(),
				np.artist(), np.album(), np.durationMs());
			if (lines.isEmpty()) {
				return -1;
			}
			int at = com.flintclient.client.control.feature.Lyrics.at(lines, np.positionMs(nowNanos));
			String now = at < 0 ? "" : lines.get(at).text();
			o.text(now.isEmpty() ? "♪" : now);
			if (next && at + 1 < lines.size()) {
				o.ch('\n').text(lines.get(at + 1).text().isEmpty() ? "♪" : lines.get(at + 1).text());
				colors[1] = 0xFF000000 | state.rgb(ExtraHudMods.Lyrics.NEXT_COLOR);
			}
			return o.length();
		}

		@Override
		String emptyReason() {
			return "Plays a song's lyrics while Music Player shows one";
		}
	}

	/** A rectangle or circle of the chosen size and colours (no shared panel: it is the panel). */
	static final class ShapeView extends ModuleView {
		ShapeView(int surface) {
			super(ExtraHudMods.Shape.ID, surface);
		}

		@Override
		void update(ModuleState state, int mode, long nowNanos) {
		}

		@Override
		void measure(HudPen p, ModuleState state) {
			boolean circle = state.option(ExtraHudMods.Shape.KIND) == 1;
			width = Math.max(1, p.s.px(state.integer(ExtraHudMods.Shape.WIDTH)));
			height = circle ? width : Math.max(1, p.s.px(state.integer(ExtraHudMods.Shape.HEIGHT)));
		}

		@Override
		void draw(HudPen p, ModuleState state, int x, int y) {
			boolean circle = state.option(ExtraHudMods.Shape.KIND) == 1;
			int radius = circle ? width / 2 : Math.min(Math.min(width, height) / 2, p.s.px(state.integer(ExtraHudMods.Shape.RADIUS)));
			int fill = Palette.withAlpha(0xFF000000 | state.rgb(ExtraHudMods.Shape.COLOR), state.integer(ExtraHudMods.Shape.OPACITY) / 100.0F);
			if ((fill >>> 24) != 0) {
				p.box(x, y, width, height, radius, fill);
			}
			if (state.bool(ExtraHudMods.Shape.BORDER)) {
				int px = Math.max(1, p.s.px(state.integer(ExtraHudMods.Shape.BORDER_WIDTH)));
				p.ring(x, y, width, height, radius, Math.min(px, Math.max(1, Math.min(width, height) / 2)),
					0xFF000000 | state.rgb(ExtraHudMods.Shape.BORDER_COLOR));
			}
		}

		@Override
		boolean panelled() {
			return false;
		}

		@Override
		boolean ownLook() {
			return true;
		}

		@Override
		int summary(ModuleState state, char[] out, long nowNanos) {
			String text = state.option(ExtraHudMods.Shape.KIND) == 1 ? "Circle" : "Rectangle";
			text.getChars(0, text.length(), out, 0);
			return text.length();
		}
	}

	/** A clock face: hour marks, hour and minute hands and a second hand, of your computer's clock or the world's. */
	static final class AnalogClockView extends ModuleView {
		private static final long MINUTE_MILLIS = 60_000L;
		private java.util.TimeZone zone = java.util.TimeZone.getDefault();
		private long zoneAt;
		/** The time shown, in seconds into a 12-hour turn (fractions for smooth hands); negative: nothing to show. */
		private double seconds = -1;

		AnalogClockView(int surface) {
			super(ExtraHudMods.AnalogClock.ID, surface);
		}

		@Override
		void update(ModuleState state, int mode, long nowNanos) {
			if (mode == SAMPLE || mode == PLACEHOLDER) {
				seconds = (10 * 3600 + 9 * 60 + 36) % 43200;
				return;
			}
			if (state.bool(ExtraHudMods.AnalogClock.WORLD_TIME)) {
				long ticks = HudData.dayTicks();
				if (ticks < 0) {
					seconds = mode == HUD ? -1 : 0;
					return;
				}
				// Tick 0 is 6:00; a day is 24000 ticks.
				double hours = ((ticks % 24000L) / 1000.0 + 6) % 24;
				seconds = hours * 3600 % 43200;
				return;
			}
			long millis = System.currentTimeMillis();
			if (millis - zoneAt > MINUTE_MILLIS) {
				zoneAt = millis;
				zone = java.util.TimeZone.getDefault();
			}
			long local = millis + zone.getOffset(millis);
			seconds = Math.floorMod(local, 43_200_000L) / 1000.0;
		}

		@Override
		void measure(HudPen p, ModuleState state) {
			int size = seconds < 0 ? 0 : Math.max(8, p.s.px(state.integer(ExtraHudMods.AnalogClock.SIZE)));
			width = size;
			height = size;
		}

		@Override
		void draw(HudPen p, ModuleState state, int x, int y) {
			if (width <= 0) {
				return;
			}
			int size = width;
			int face = Palette.withAlpha(0xFF000000 | state.rgb(ExtraHudMods.AnalogClock.FACE),
				state.integer(ExtraHudMods.AnalogClock.FACE_OPACITY) / 100.0F);
			if ((face >>> 24) != 0) {
				p.box(x, y, size, size, size / 2, face);
			}
			int thin = Math.max(1, Math.round(size / 40.0F));
			if (state.bool(ExtraHudMods.AnalogClock.BORDER)) {
				p.ring(x, y, size, size, size / 2, thin, 0xFF000000 | state.rgb(ExtraHudMods.AnalogClock.BORDER_COLOR));
			}
			float cx = x + size / 2.0F;
			float cy = y + size / 2.0F;
			float r = size / 2.0F;
			int hands = 0xFF000000 | state.rgb(ExtraHudMods.AnalogClock.HANDS);
			if (state.bool(ExtraHudMods.AnalogClock.MARKS)) {
				for (int h = 0; h < 12; h++) {
					int mark = h % 3 == 0 ? thin * 2 : thin;
					double a = h * Math.PI / 6;
					int mx = Math.round(cx + (float) Math.sin(a) * r * 0.8F - mark / 2.0F);
					int my = Math.round(cy - (float) Math.cos(a) * r * 0.8F - mark / 2.0F);
					p.fill(mx, my, mx + mark, my + mark, hands);
				}
			}
			double s = seconds;
			hand(p, cx, cy, s / 43200.0, r * 0.5F, thin * 2, hands);
			hand(p, cx, cy, (s % 3600) / 3600.0, r * 0.72F, Math.max(1, thin * 3 / 2), hands);
			if (state.bool(ExtraHudMods.AnalogClock.SECONDS) && !state.bool(ExtraHudMods.AnalogClock.WORLD_TIME)) {
				hand(p, cx, cy, Math.floor(s % 60) / 60.0, r * 0.82F, thin, 0xFF000000 | state.rgb(ExtraHudMods.AnalogClock.SECOND_COLOR));
			}
			int dot = thin * 2;
			p.box(Math.round(cx - dot / 2.0F), Math.round(cy - dot / 2.0F), dot, dot, dot / 2, hands);
		}

		/** A hand {@code turn} of the way round (0 at twelve), drawn as square steps from the centre. */
		private static void hand(HudPen p, float cx, float cy, double turn, float length, int thickness, int argb) {
			double a = turn * 2 * Math.PI;
			float dx = (float) Math.sin(a);
			float dy = (float) -Math.cos(a);
			float step = Math.max(0.5F, thickness / 2.0F);
			for (float d = 0; d <= length; d += step) {
				int px = Math.round(cx + dx * d - thickness / 2.0F);
				int py = Math.round(cy + dy * d - thickness / 2.0F);
				p.fill(px, py, px + thickness, py + thickness, argb);
			}
		}

		@Override
		boolean panelled() {
			return false;
		}

		@Override
		boolean ownLook() {
			return true;
		}

		@Override
		String emptyReason() {
			return "Shows the world's time in a world";
		}
	}
}
