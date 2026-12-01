package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.d;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.feature.CapeFrames;
import com.flintclient.client.control.feature.clips.ClipInfo;
import com.flintclient.client.control.feature.clips.ClipPlayer;
import com.flintclient.client.control.recap.PovLink;
import com.flintclient.client.control.recap.Recaps;
import com.flintclient.client.control.rshift.MenuStyle.Label;
import com.flintclient.client.control.rshift.MenuStyle.Type;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.KeyInput;
import com.flintclient.client.platform.Keys;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Icon;
import com.flintclient.client.render.Palette;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

/**
 * Recap's player, the whole screen: the clip in the middle (its thumbnail at once, then the video as soon as the engine has
 * streamed its first frames; nothing here ever waits for it), a bar over the bottom (play/pause, the time, a seek bar to click
 * or drag, the volume) and a bar over the top (back, the clip's name, the POV picker, and Export in the top-right corner).
 * Export writes the clip as recorded to the export folder (a copy, about a second), any number of times, and says where with a
 * button to show it. POV: right-click the video, or the POV picker, lists the players recorded in the clip ("Inspect Steve —
 * POV" opens the POV viewer at this moment; back there comes back here at its time); a clip without POV data says why. Space
 * plays and pauses, the arrows skip five seconds, Escape goes back. Same screen on every Minecraft line.
 */
public final class RecapPlayerScreen extends WindowScreen {
	private final View view;

	public RecapPlayerScreen(@Nullable Object parent, ClipInfo clip) {
		super("Recap player", parent, 4000, 4000);
		this.view = new View(this, clip);
	}

	@Override
	protected Node content() {
		return view;
	}

	@Override
	protected boolean bare() {
		return true;
	}

	@Override
	protected void step() {
		view.step();
	}

	@Override
	protected void hidden() {
		super.hidden();
		view.pause();
	}

	@Override
	protected void closeRequested() {
		view.close();
		super.closeRequested();
	}

	@Override
	protected boolean keyDown(KeyInput event) {
		if (view.menuOpen() && event.isEscape()) {
			view.closeMenu();
			return true;
		}
		if (event.key() == Keys.SPACE) {
			view.toggle();
			return true;
		}
		if (event.isLeft() || event.isRight()) {
			view.skip(event.isRight() ? 5000 : -5000);
			return true;
		}
		return super.keyDown(event);
	}

	/** The POV viewer (another screen) opens over this one; back there returns here at its time. */
	void openPov(String key, String name) {
		double seconds = view.positionMs() / 1000.0;
		view.pause();
		boolean opened = PovLink.onInspect(view.clip, key, seconds, back -> {
			view.seekTo(Math.round(back * 1000));
			hostShow(this);
		});
		if (!opened) {
			view.notice("Couldn't open " + name + "'s POV", null, true);
		}
	}

	// ---------- the view ----------

	private static final class View extends Node {
		private static final float TOP = 76;
		private static final float BOTTOM = 92;
		private static final float SIDE = 32;
		private final RecapPlayerScreen screen;
		final ClipInfo clip;
		private final @Nullable ClipPlayer player;
		private final Label title;
		private final Label sub;
		private final Label clock = new Label(Type.PILL, "");
		private final Label overlay = new Label(Type.SENTENCE, "");
		private final Label noticeLabel = new Label(Type.ROW_NOTE, "");
		private final Parts.Square back;
		private final PageControls.TextButton pov;
		private final PageControls.TextButton export;
		private final PageControls.TextButton reveal;
		private final PlayButton play;
		private final Seek seek;
		private final Volume volume;
		private final ContextMenu menu;
		private volatile @Nullable RecapAudio audio;
		private volatile boolean closed;
		// The video's texture, its size, and the frame it holds.
		private @Nullable Texture frame;
		private int frameW;
		private int frameH;
		private long framePts = Long.MIN_VALUE;
		private final long openedAt = Clock.millis();
		private long frames;
		private long seekLogged = -1;
		private int[] pixels = new int[0];
		private float videoX;
		private float videoY;
		private float videoW;
		private float videoH;
		private boolean ended;
		// Export.
		private @Nullable CompletableFuture<Path> exporting;
		private long exportStart;
		private volatile @Nullable Path exported;
		private volatile @Nullable String exportError;
		private @Nullable Path shownFile;
		private long noticeAt = -1;
		private boolean noticeWarn;
		private int clockSecond = -1;
		private PovLink.@Nullable Players players;

		View(RecapPlayerScreen screen, ClipInfo clip) {
			this.screen = screen;
			this.clip = clip;
			this.player = Recaps.open(clip);
			this.title = new Label(Type.NAME, Recaps.title(clip));
			this.sub = new Label(Type.ROW_NOTE, Recaps.date(clip.createdEpochMs()) + " · " + clip.height() + "p " + clip.fps() + " FPS · "
				+ Recaps.size(clip.sizeBytes()));
			back = add(new Parts.Square(Glyph.CHEVRON_LEFT, "Back to your clips", screen::closeWindow));
			pov = add(new PageControls.TextButton("POV", Glyph.USERS, PageControls.Look.PLAIN, () -> openMenu(null)));
			pov.tooltip("Watch the fight from another player's eyes");
			export = add(new PageControls.TextButton("Export", Glyph.DOWNLOAD, PageControls.Look.ACCENT, this::export));
			export.tooltip("Writes this clip to your export folder");
			reveal = add(new PageControls.TextButton("Show in folder", Glyph.FOLDER, PageControls.Look.PLAIN, () -> {
				Path file = shownFile;
				if (file != null) {
					Recaps.reveal(file);
				}
			}));
			reveal.setVisible(false);
			play = add(new PlayButton(this));
			seek = add(new Seek(this));
			volume = add(new Volume());
			menu = add(new ContextMenu(screen));
			if (player != null && clip.hasAudio()) {
				// Opening the sound output can take a few hundred ms on Windows: off the game's thread, so the player opens at once.
				ClipPlayer p = player;
				Recaps.background(() -> {
					RecapAudio sound = RecapAudio.start(p, volume::level);
					audio = sound;
					if (closed && sound != null) {
						sound.stop();
					}
				});
			}
			if (player != null) {
				player.setPlaying(true);
			}
		}

		long positionMs() {
			return player != null ? player.positionMs() : 0;
		}

		long durationMs() {
			return player != null ? Math.max(1, player.durationMs()) : Math.max(1, clip.durationMs());
		}

		boolean playing() {
			return player != null && player.playing();
		}

		void toggle() {
			if (player == null) {
				return;
			}
			if (ended || player.finished() && player.error() == null) {
				ended = false;
				player.seek(0);
				player.setPlaying(true);
				return;
			}
			player.setPlaying(!player.playing());
		}

		void pause() {
			if (player != null) {
				player.setPlaying(false);
			}
		}

		void skip(long ms) {
			seekTo(positionMs() + ms);
		}

		void seekTo(long ms) {
			if (player != null) {
				ended = false;
				player.seek(Math.max(0, Math.min(durationMs(), ms)));
				seekLogged = Math.max(0, Math.min(durationMs(), ms));
				RecapAudio sound = audio;
				if (sound != null) {
					sound.flush();
				}
			}
		}

		void close() {
			closed = true;
			RecapAudio sound = audio;
			if (sound != null) {
				sound.stop();
			}
			if (player != null) {
				try {
					player.close();
				} catch (RuntimeException e) {
					FlintLog.LOGGER.debug("Flint: Recap player close", e);
				}
			}
			Texture t = frame;
			frame = null;
			if (t != null) {
				t.release();
			}
		}

		boolean menuOpen() {
			return menu.visible();
		}

		void closeMenu() {
			menu.setVisible(false);
		}

		/** The POV menu, at the pointer ({@code at}: x, y) or under the POV button. */
		private void openMenu(float @Nullable [] at) {
			PovLink.Players p = players;
			if (p == null) {
				p = PovLink.players(clip);
				players = p;
			}
			List<ContextMenu.Item> items = new ArrayList<>();
			items.add(new ContextMenu.Item("Your view", "Playing now", null, null));
			for (PovLink.Who who : p.list()) {
				if (who.local()) {
					continue;
				}
				items.add(new ContextMenu.Item("Inspect " + who.name() + " — POV", null, who.key(), who.name()));
			}
			if (items.size() == 1) {
				items.add(new ContextMenu.Item("Inspect — POV", p.why() != null ? p.why() : "Nobody else was recorded", null, null));
			}
			float mx = at != null ? at[0] : pov.x() + pov.width() - d(320);
			float my = at != null ? at[1] : pov.y() + pov.height() + d(8);
			menu.open(items, mx, my, x, y, w, h);
		}

		void notice(String text, @Nullable Path file, boolean warn) {
			noticeLabel.set(text);
			noticeAt = Clock.millis();
			noticeWarn = warn;
			shownFile = file;
			reveal.setVisible(file != null);
			invalidate();
		}

		private void export() {
			if (exporting != null) {
				return;
			}
			exported = null;
			exportError = null;
			exportStart = Clock.millis();
			export.setText("Exporting…");
			CompletableFuture<Path> job = Recaps.export(clip);
			exporting = job;
			job.whenComplete((file, error) -> {
				if (error != null) {
					Throwable cause = error.getCause() != null ? error.getCause() : error;
					exportError = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
				} else {
					exported = file;
				}
			});
		}

		void step() {
			CompletableFuture<Path> job = exporting;
			if (job != null && job.isDone()) {
				exporting = null;
				export.setText("Export");
				Path file = exported;
				String error = exportError;
				if (file != null) {
					Path folder = file.getParent();
					notice("Exported to " + (folder != null ? folder : file), file, false);
				} else {
					notice("Export failed: " + (error != null ? error : "unknown error"), null, true);
				}
			}
			if (player != null && player.finished() && player.error() == null && !ended) {
				ended = true;
			}
		}

		// ---------- layout and drawing ----------

		@Override
		protected void layout() {
			float side = d(SIDE);
			float bh = d(48);
			back.setBounds(x + side, y + (d(TOP) - bh) / 2, bh, bh);
			float ew = export.prefWidth();
			export.setBounds(x + w - side - ew, y + (d(TOP) - bh) / 2, ew, bh);
			float pw = pov.prefWidth();
			pov.setBounds(export.x() - d(12) - pw, export.y(), pw, bh);
			// The video: the clip's shape, as large as fits between the bars.
			float aw = w - 2 * side;
			float ah = h - d(TOP) - d(BOTTOM);
			float aspect = clip.width() > 0 && clip.height() > 0 ? clip.width() / (float) clip.height() : 16 / 9F;
			videoW = Math.min(aw, ah * aspect);
			videoH = videoW / aspect;
			videoX = x + (w - videoW) / 2;
			videoY = y + d(TOP) + (ah - videoH) / 2;
			float by = y + h - d(BOTTOM) + (d(BOTTOM) - bh) / 2;
			play.setBounds(x + side, by, bh, bh);
			float vw = d(150);
			volume.setBounds(x + w - side - vw, by, vw, bh);
			float timeW = d(150);
			float sx = play.x() + bh + d(20) + timeW;
			seek.setBounds(sx, by, volume.x() - d(24) - sx, bh);
			float rw = reveal.prefWidth();
			reveal.setBounds(x + w / 2 + d(8), videoY + videoH - d(24) - d(44), rw, d(44));
		}

		@Override
		protected void paint(Canvas c) {
			// The screen goes dark behind the clip, as a video player does.
			c.fill(c.px(x), c.px(y), c.px(x + w), c.px(y + h), 0xF2050506);
			float cy = y + d(TOP) / 2;
			float tx = back.x() + back.width() + d(18);
			float room = pov.x() - d(24) - tx;
			MenuStyle.fitted(c, title, tx, cy - d(10), MenuStyle.TEXT, room);
			MenuStyle.fitted(c, sub, tx, cy + d(14), MenuStyle.NEUTRAL, room);
			paintVideo(c);
			// Play/pause and the time.
			int second = (int) (positionMs() / 1000);
			if (second != clockSecond) {
				clockSecond = second;
				clock.set(Recaps.time(positionMs()) + " / " + Recaps.time(durationMs()));
			}
			MenuStyle.text(c, clock, play.x() + play.width() + d(20), play.y() + play.height() / 2, MenuStyle.TEXT);
			paintNotice(c);
		}

		private void paintVideo(Canvas c) {
			int x0 = c.px(videoX);
			int y0 = c.px(videoY);
			int vw = c.px(videoX + videoW) - x0;
			int vh = c.px(videoY + videoH) - y0;
			int rad = c.px(MenuStyle.radius());
			c.fill(x0, y0, x0 + vw, y0 + vh, 0xFF000000);
			boolean drawn = upload() && frame != null;
			if (drawn) {
				c.texture(frame, x0, y0, vw, vh, frameW, frameH, 0xFFFFFFFF);
			} else {
				// Until the first frame is in (or without a player): the thumbnail, so the clip shows at once.
				RecapThumbs.Thumb thumb = RecapThumbs.of(clip);
				if (thumb != null) {
					c.texture(thumb.texture(), x0, y0, vw, vh, thumb.width(), thumb.height(), 0xFFFFFFFF);
				}
			}
			String message = null;
			if (player == null) {
				String why = Recaps.engine() == null ? "Playing clips needs Recap's recorder, which isn't on this version yet"
					: "This clip can't be played";
				message = why + ". Export still works.";
			} else if (player.error() != null) {
				message = "This clip can't be played: " + player.error();
			} else if (!drawn) {
				message = "";
			}
			if (message != null) {
				c.fill(x0, y0, x0 + vw, y0 + vh, 0x66000000);
				float mx = videoX + videoW / 2;
				float my = videoY + videoH / 2;
				if (message.isEmpty()) {
					// Loading: a small turning arc.
					float t = (Clock.millis() % 900) / 900F * 360F;
					MenuStyle.icon(c, Icon.RECAP, mx, my, d(40), Palette.withAlpha(0xFFFFFFFF, 0.5F + 0.3F * (float) Math.sin(Math.toRadians(t))));
				} else {
					overlay.set(message);
					MenuStyle.icon(c, Icon.RECAP, mx, my - d(32), d(40), Palette.withAlpha(0xFFFFFFFF, 0.6F));
					MenuStyle.centered(c, overlay, mx, my + d(16), 0xFFFFFFFF, videoW - d(48));
				}
			} else if (ended || player != null && !player.playing()) {
				float disc = d(72);
				MenuStyle.box(c, videoX + videoW / 2 - disc / 2, videoY + videoH / 2 - disc / 2, disc, disc, disc / 2, 0x99000000);
				Glyph.PLAY.draw(c, videoX + videoW / 2 + d(3), videoY + videoH / 2, d(26), 0xFFFFFFFF);
			}
			c.roundCorners(x0, y0, vw, vh, rad, 0xF2050506);
		}

		/** Takes the player's newest frame into the texture when it changed; whether there is a frame to draw. */
		private boolean upload() {
			ClipPlayer p = player;
			if (p == null) {
				return false;
			}
			ClipPlayer.VideoFrame f;
			try {
				f = p.frameAt();
			} catch (RuntimeException e) {
				return frame != null;
			}
			if (f == null) {
				return frame != null && framePts != Long.MIN_VALUE;
			}
			if (f.ptsMs() == framePts && frame != null) {
				return true;
			}
			int fw = f.width();
			int fh = f.height();
			int n = fw * fh;
			if (pixels.length != n) {
				pixels = new int[n];
			}
			IntBuffer ints = f.rgba().duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
			ints.get(pixels, 0, Math.min(n, ints.remaining()));
			if (Texture.WRITE_LAYOUT != CapeFrames.Layout.RGBA_BYTES) {
				// RGBA bytes read little-endian are 0xAABBGGRR; this line wants its own layout.
				for (int i = 0; i < n; i++) {
					int v = pixels[i];
					pixels[i] = Texture.WRITE_LAYOUT.from(v & 0xFF00FF00 | (v & 0xFF) << 16 | v >>> 16 & 0xFF);
				}
			}
			if (frame == null || fw != frameW || fh != frameH) {
				if (frame != null) {
					frame.release();
				}
				frame = Texture.upload("recap/video", fw, fh, new int[n], true);
				frameW = fw;
				frameH = fh;
			}
			frame.writeTopLeft(pixels, fw, fh);
			framePts = f.ptsMs();
			if (frames++ == 0) {
				FlintLog.LOGGER.info("Recap player: first frame {}x{} at {} ms, {} ms after opening", fw, fh, f.ptsMs(), Clock.millis() - openedAt);
			} else if (frames % 600 == 0) {
				FlintLog.LOGGER.info("Recap player: {} frames shown, at {} ms", frames, f.ptsMs());
			}
			if (seekLogged >= 0) {
				FlintLog.LOGGER.info("Recap player: seek to {} ms shows the frame at {} ms", seekLogged, f.ptsMs());
				seekLogged = -1;
			}
			return true;
		}

		private void paintNotice(Canvas c) {
			boolean busy = exporting != null;
			if (busy) {
				// Exporting: an indeterminate bar under the top bar (a copy takes about a second).
				float bw = d(260);
				float bx = x + w - d(SIDE) - bw;
				float by = y + d(TOP) - d(6);
				MenuStyle.box(c, bx, by, bw, d(3), d(1.5F), Palette.withAlpha(MenuStyle.TEXT, 0.12F));
				float t = ((Clock.millis() - exportStart) % 1100) / 1100F;
				float seg = bw * 0.35F;
				float sx = bx + (bw + seg) * t - seg;
				float l = Math.max(bx, sx);
				float r = Math.min(bx + bw, sx + seg);
				if (r > l) {
					MenuStyle.box(c, l, by, r - l, d(3), d(1.5F), MenuStyle.ACCENT);
				}
			}
			if (noticeAt < 0) {
				return;
			}
			long age = Clock.millis() - noticeAt;
			long life = shownFile != null ? 9000 : 5000;
			if (age > life) {
				noticeAt = -1;
				reveal.setVisible(false);
				return;
			}
			float k = Math.min(1, Math.min(age / 160F, (life - age) / 300F));
			float tw = noticeLabel.width(c);
			float pad = d(18);
			float rw = reveal.visible() ? reveal.width() + d(12) : 0;
			float bw = Math.min(videoW - d(32), tw + 2 * pad + d(22) + rw);
			float bh = d(56);
			float bx = videoX + (videoW - bw) / 2;
			float by = videoY + videoH - d(24) - bh;
			MenuStyle.box(c, bx, by, bw, bh, MenuStyle.radius(), Palette.withAlpha(0xF0101012, k));
			MenuStyle.ring(c, bx, by, bw, bh, MenuStyle.radius(), Math.max(1, c.px(d(1))),
				Palette.withAlpha(noticeWarn ? MenuStyle.RED : MenuStyle.ACCENT, 0.55F * k));
			(noticeWarn ? Glyph.INFO : Glyph.CHECK).draw(c, bx + pad + d(8), by + bh / 2, d(16), Palette.withAlpha(noticeWarn ? MenuStyle.RED
				: MenuStyle.ACCENT, k));
			MenuStyle.fitted(c, noticeLabel, bx + pad + d(26), by + bh / 2, Palette.withAlpha(MenuStyle.TEXT, k), bw - 2 * pad - d(26) - rw);
			if (reveal.visible()) {
				reveal.setBounds(bx + bw - pad / 2 - reveal.prefWidth(), by + (bh - d(40)) / 2, reveal.prefWidth(), d(40));
			}
		}

		// ---------- the pointer on the video ----------

		@Override
		public boolean interactive() {
			return true;
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			if (menu.visible()) {
				menu.setVisible(false);
				return true;
			}
			boolean onVideo = mx >= videoX && mx < videoX + videoW && my >= videoY && my < videoY + videoH;
			if (!onVideo) {
				return false;
			}
			if (button == Kit.RIGHT_BUTTON) {
				openMenu(new float[] {mx, my});
				return true;
			}
			if (button == Kit.LEFT_BUTTON) {
				toggle();
				return true;
			}
			return false;
		}
	}

	// ---------- the seek bar ----------

	/** The seek bar: the part played in the accent, a knob that grows under the pointer, click or drag to move (scrubbing). */
	private static final class Seek extends Pressable {
		private final View view;
		private final Label tip = new Label(Type.BADGE, "");
		private boolean dragging;
		private boolean wasPlaying;
		private float dragAt = -1;

		Seek(View view) {
			super(null);
			this.view = view;
			name("Seek");
		}

		private float fraction(float mx) {
			return Math.max(0, Math.min(1, (mx - x - d(8)) / Math.max(1, w - d(16))));
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			if (button != Kit.LEFT_BUTTON) {
				return false;
			}
			dragging = true;
			wasPlaying = view.playing();
			view.pause();
			dragAt = fraction(mx);
			view.seekTo(Math.round(dragAt * view.durationMs()));
			return true;
		}

		@Override
		public void mouseDrag(float mx, float my) {
			if (dragging) {
				dragAt = fraction(mx);
				view.seekTo(Math.round(dragAt * view.durationMs()));
			}
		}

		@Override
		public void mouseUp(float mx, float my, int button) {
			if (dragging) {
				dragging = false;
				dragAt = -1;
				if (wasPlaying && view.player != null) {
					view.player.setPlaying(true);
				}
			}
		}

		@Override
		public boolean keyDown(KeyInput event) {
			if (event.isLeft() || event.isRight()) {
				view.skip(event.isRight() ? 5000 : -5000);
				return true;
			}
			return false;
		}

		@Override
		protected void paint(Canvas c) {
			float played = dragAt >= 0 ? dragAt : view.positionMs() / (float) view.durationMs();
			float tx = x + d(8);
			float tw = w - d(16);
			float cy = y + h / 2;
			float th = d(4) + d(2) * hover;
			MenuStyle.box(c, tx, cy - th / 2, tw, th, th / 2, Palette.withAlpha(MenuStyle.TEXT, 0.16F));
			MenuStyle.box(c, tx, cy - th / 2, Math.max(th, tw * played), th, th / 2, MenuStyle.ACCENT);
			float knob = d(10) + d(6) * Math.max(hover, dragging ? 1 : 0);
			MenuStyle.box(c, tx + tw * played - knob / 2, cy - knob / 2, knob, knob, knob / 2, 0xFFFFFFFF);
			if (dragging || hover > 0.5F) {
				// The time under the knob while scrubbing.
				tip.set(Recaps.time(Math.round(played * view.durationMs())));
				float bw = tip.width(c) + d(14);
				float bx = Math.max(x, Math.min(x + w - bw, tx + tw * played - bw / 2));
				MenuStyle.box(c, bx, y - d(18), bw, d(22), d(6), 0xE6000000);
				MenuStyle.centered(c, tip, bx + bw / 2, y - d(7), 0xFFFFFFFF, bw);
			}
			MenuStyle.focusRing(c, x, y, w, h, MenuStyle.radius(), focus);
		}
	}

	/** The volume: a speaker (click mutes) and a short bar (click or drag). */
	private static final class Volume extends Pressable {
		private float level = 1;
		private float before = 1;
		private boolean dragging;

		Volume() {
			super(null);
			name("Volume");
		}

		float level() {
			return level;
		}

		private void setFrom(float mx) {
			float bx = x + d(40);
			level = Math.max(0, Math.min(1, (mx - bx) / Math.max(1, x + w - d(6) - bx)));
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			if (button != Kit.LEFT_BUTTON) {
				return false;
			}
			if (mx < x + d(36)) {
				if (level > 0) {
					before = level;
					level = 0;
				} else {
					level = before > 0 ? before : 1;
				}
				return true;
			}
			dragging = true;
			setFrom(mx);
			return true;
		}

		@Override
		public void mouseDrag(float mx, float my) {
			if (dragging) {
				setFrom(mx);
			}
		}

		@Override
		public void mouseUp(float mx, float my, int button) {
			dragging = false;
		}

		@Override
		public boolean keyDown(KeyInput event) {
			if (event.isLeft() || event.isRight()) {
				level = Math.max(0, Math.min(1, level + (event.isRight() ? 0.1F : -0.1F)));
				return true;
			}
			return false;
		}

		@Override
		public String narration() {
			return "Volume " + Math.round(level * 100) + "%";
		}

		@Override
		protected void paint(Canvas c) {
			float cy = y + h / 2;
			// A speaker: its body, and one or two waves by the level (a slash when muted).
			int ink = Palette.lerp(MenuStyle.NEUTRAL, MenuStyle.TEXT, Math.max(hover, 0.4F));
			float sx = x + d(6);
			MenuStyle.box(c, sx, cy - d(4), d(6), d(8), d(1), ink);
			MenuStyle.box(c, sx + d(5), cy - d(8), d(6), d(16), d(2), ink);
			if (level <= 0) {
				MenuStyle.box(c, sx + d(15), cy - d(1), d(10), d(2.5F), d(1), MenuStyle.RED);
			} else {
				MenuStyle.box(c, sx + d(15), cy - d(4), d(2.5F), d(8), d(1), ink);
				if (level > 0.5F) {
					MenuStyle.box(c, sx + d(20), cy - d(7), d(2.5F), d(14), d(1), ink);
				}
			}
			float bx = x + d(40);
			float bw = x + w - d(6) - bx;
			float th = d(4);
			MenuStyle.box(c, bx, cy - th / 2, bw, th, th / 2, Palette.withAlpha(MenuStyle.TEXT, 0.16F));
			MenuStyle.box(c, bx, cy - th / 2, Math.max(th, bw * level), th, th / 2, MenuStyle.TEXT);
			float knob = d(10) + d(4) * hover;
			MenuStyle.box(c, bx + bw * level - knob / 2, cy - knob / 2, knob, knob, knob / 2, 0xFFFFFFFF);
			MenuStyle.focusRing(c, x, y, w, h, MenuStyle.radius(), focus);
		}
	}

	// ---------- the POV menu ----------

	/** A small menu at the pointer: the clip's players ("Inspect Steve — POV"), or a line saying why there are none. */
	private static final class ContextMenu extends Node {
		record Item(String text, @Nullable String note, @Nullable String key, @Nullable String name) {
		}

		private final RecapPlayerScreen screen;
		private final List<Row> rows = new ArrayList<>();

		ContextMenu(RecapPlayerScreen screen) {
			this.screen = screen;
			setVisible(false);
		}

		void open(List<Item> items, float mx, float my, float px, float py, float pw, float ph) {
			clearChildren();
			rows.clear();
			for (Item item : items) {
				rows.add(add(new Row(this, item)));
			}
			float mw = d(340);
			float rowH = d(52);
			float mh = rows.size() * rowH + d(12);
			float left = Math.max(px + d(8), Math.min(px + pw - mw - d(8), mx));
			float top = Math.max(py + d(8), Math.min(py + ph - mh - d(8), my));
			setBounds(left, top, mw, mh);
			setVisible(true);
		}

		@Override
		protected void layout() {
			float rowH = d(52);
			for (int i = 0; i < rows.size(); i++) {
				rows.get(i).setBounds(x + d(6), y + d(6) + i * rowH, w - d(12), rowH);
			}
		}

		@Override
		protected void paint(Canvas c) {
			MenuStyle.box(c, x, y, w, h, MenuStyle.radius(), 0xF5141416);
			MenuStyle.ring(c, x, y, w, h, MenuStyle.radius(), Math.max(1, c.px(d(1))), MenuStyle.CARD_EDGE_HOVER);
		}

		private static final class Row extends Pressable {
			private final ContextMenu menu;
			private final Item item;
			private final Label text;
			private final @Nullable Label note;

			Row(ContextMenu menu, Item item) {
				super(null);
				this.menu = menu;
				this.item = item;
				this.text = new Label(Type.SENTENCE, item.text());
				this.note = item.note() == null ? null : new Label(Type.ROW_NOTE, item.note());
				setAction(() -> {
					menu.setVisible(false);
					if (item.key() != null) {
						menu.screen.openPov(item.key(), item.name() != null ? item.name() : item.key());
					}
				});
				if (item.key() == null && item.note() != null && !item.text().equals("Your view")) {
					setDisabled(item.note());
				}
				name(item.text());
			}

			@Override
			protected void paint(Canvas c) {
				boolean live = item.key() != null;
				if (live) {
					MenuStyle.box(c, x, y, w, h, MenuStyle.radius() * 0.75F, Palette.withAlpha(MenuStyle.ACCENT, 0.16F * hover));
				}
				float ix = x + d(22);
				(live ? Glyph.EYE : item.text().equals("Your view") ? Glyph.CHECK : Glyph.INFO).draw(c, ix, y + h / 2, d(16),
					live ? Palette.lerp(MenuStyle.NEUTRAL, MenuStyle.ACCENT, hover) : MenuStyle.LABEL);
				float tx = x + d(44);
				float room = w - d(54);
				int ink = live ? MenuStyle.TEXT : item.text().equals("Your view") ? MenuStyle.TEXT : MenuStyle.LABEL;
				if (note == null) {
					MenuStyle.fitted(c, text, tx, y + h / 2, ink, room);
				} else {
					MenuStyle.fitted(c, text, tx, y + h / 2 - d(9), ink, room);
					MenuStyle.fitted(c, note, tx, y + h / 2 + d(11), MenuStyle.LABEL, room);
				}
				MenuStyle.focusRing(c, x, y, w, h, MenuStyle.radius() * 0.75F, focus);
			}
		}
	}

	/** Play/pause: Dawn's square button with a play mark, or two bars while playing. */
	private static final class PlayButton extends Pressable {
		private final View view;

		PlayButton(View view) {
			super(view::toggle);
			this.view = view;
			name("Play");
		}

		@Override
		public String narration() {
			return (view.playing() ? "Pause" : "Play") + ", button";
		}

		@Override
		protected void paint(Canvas c) {
			float rad = Math.min(MenuStyle.radius(), h / 2);
			MenuStyle.button(c, x, y, w, h, false, hover, press);
			int ink = Palette.lerp(MenuStyle.NEUTRAL, MenuStyle.TEXT, 0.6F + 0.4F * hover);
			float cx = x + w / 2;
			float cy = y + h / 2;
			if (view.playing()) {
				float bw = d(5);
				float bh = d(18);
				MenuStyle.box(c, cx - bw - d(2.5F), cy - bh / 2, bw, bh, d(1.5F), ink);
				MenuStyle.box(c, cx + d(2.5F), cy - bh / 2, bw, bh, d(1.5F), ink);
			} else {
				Glyph.PLAY.draw(c, cx + d(2), cy, d(18), ink);
			}
			MenuStyle.focusRing(c, x, y, w, h, rad, focus);
		}
	}
}
