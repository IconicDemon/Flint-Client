package com.flintclient.client.clips.pov.platform;

import com.flintclient.client.clips.pov.PovTimeline;
import com.flintclient.client.clips.pov.PovViewer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import com.mojang.blaze3d.platform.InputConstants;

/**
 * The POV viewer's controls over the re-rendered world: a top bar ("Viewing NAME's POV", Back) and a bottom bar (play/pause,
 * time, a seek bar, and everyone whose POV can be watched). Space plays/pauses, arrows seek 5 s, Esc goes back.
 * Black/white/orange, Minecraft's font, no world blur behind (the world IS the content).
 */
final class PovScreen extends Screen {
	private static final int BAR = 0xD0101010;
	private static final int LINE = 0x33FFFFFF;
	private static final int TEXT = 0xFFFFFFFF;
	private static final int DIM = 0xFFA8A8A8;
	private static final int ORANGE = 0xFFFF8A1F;
	private final Mc263PovViewer.Session session;
	private boolean dragging;
	private final List<int[]> chips = new ArrayList<>();
	private final List<String> chipKeys = new ArrayList<>();

	PovScreen(Mc263PovViewer.Session session) {
		super(Component.literal("POV"));
		this.session = session;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	/** No menu blur or dimming: the re-rendered world is the picture. */
	@Override
	public void extractBackground(GuiGraphicsExtractor g) {
	}

	private int seekLeft() {
		return 92;
	}

	private int seekRight() {
		return width - 92;
	}

	/** The controls' bar, under the title bar (the bottom of the screen is the watched player's HUD). */
	private static final int BAR_TOP = 23;

	private int seekY() {
		return BAR_TOP + 16;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g) {
		int mouseX = g.mouseX(); // 26.4: the pointer rides on the extractor
		int mouseY = g.mouseY();
		if (Mc263PovViewer.hideControls()) {
			return;
		}
		if (session.error != null || session.timeline == null) {
			g.fill(0, 0, width, height, 0xF0101010);
			String msg = session.error != null ? session.error : "Rebuilding the fight's world...";
			g.centeredText(font, Component.literal(msg), width / 2, height / 2 - 4, session.error != null ? TEXT : DIM);
			if (session.error != null) {
				g.centeredText(font, Component.literal("Press Esc to go back"), width / 2, height / 2 + 12, DIM);
			}
			return;
		}
		double t = session.time();
		double d = Math.max(0.05, session.duration());
		// Top bar.
		g.fill(0, 0, width, 22, 0xFF101010 | (BAR & 0x00FFFFFF)); // opaque: nothing shows through behind "Back"
		g.fill(0, 22, width, 23, LINE);
		boolean backHover = mouseX < 60 && mouseY < 22;
		g.text(font, Component.literal("< Back"), 8, 7, backHover ? ORANGE : TEXT);
		if (session.sink == null) {
			g.centeredText(font, Component.literal("Viewing " + session.watchingName() + "'s POV"), width / 2, 7, TEXT);
		}
		if (session.sink != null) {
			// Exporting: progress and Cancel instead of Export (the frames are copied before these controls are drawn).
			String p = "Exporting " + (int) Math.round(session.exportProgress() * 100) + "%";
			int bx = width - 8 - 140;
			g.fill(bx, 9, bx + 80, 13, 0x55FFFFFF);
			g.fill(bx, 9, bx + (int) Math.round(80 * session.exportProgress()), 13, ORANGE);
			g.text(font, Component.literal(p), bx - 6 - font.width(p), 7, TEXT);
			boolean cancelHover = mouseX > width - 54 && mouseY < 22;
			g.text(font, Component.literal("Cancel"), width - 8 - font.width("Cancel"), 7, cancelHover ? ORANGE : TEXT);
		} else if (Mc263PovViewer.canExport()) {
			boolean exportHover = mouseX > width - 54 && mouseY < 22;
			g.text(font, Component.literal("Export"), width - 8 - font.width("Export"), 7, exportHover ? ORANGE : TEXT);
			if (!session.exportStatus.isEmpty()) {
				g.text(font, Component.literal(session.exportStatus), width - 16 - font.width("Export") - font.width(session.exportStatus), 7, DIM);
			}
		} else {
			g.text(font, Component.literal("Re-rendered from match data"), width - 8 - font.width("Re-rendered from match data"), 7, DIM);
		}
		// Bottom bar.
		int top = BAR_TOP;
		g.fill(0, top, width, top + 46, BAR);
		g.fill(0, top, width, top + 1, LINE);
		String play = session.playing ? "Pause" : "Play";
		g.text(font, Component.literal(play), 10, seekY() - 4, mouseX < 60 && mouseY > top && mouseY < top + 46 ? ORANGE : TEXT);
		g.text(font, Component.literal(clock(t)), 52, seekY() - 4, TEXT);
		int l = seekLeft();
		int r = seekRight();
		int y = seekY();
		g.fill(l, y - 1, r, y + 2, 0x55FFFFFF);
		int at = l + (int) Math.round((r - l) * Math.min(1, t / d));
		g.fill(l, y - 1, at, y + 2, ORANGE);
		g.fill(at - 2, y - 4, at + 2, y + 5, TEXT);
		g.text(font, Component.literal(clock(d)), r + 8, y - 4, DIM);
		if (session.noWorld) {
			String hint = "World here wasn't recorded";
			g.fill(width / 2 - font.width(hint) / 2 - 8, height / 2 - 10, width / 2 + font.width(hint) / 2 + 8, height / 2 + 10, BAR);
			g.text(font, Component.literal(hint), width / 2 - font.width(hint) / 2, height / 2 - 4, TEXT);
		}
		if (session.outOfView && session.timeline != null) {
			PovTimeline.Actor watched = session.timeline.actor(session.watching);
			if (watched != null) {
				String hint = PovViewer.displayName(watched.name) + " out of view";
				g.text(font, Component.literal(hint), width / 2 - font.width(hint) / 2, BAR_TOP + 54, DIM);
			}
		}
		// Whose POV: one chip each.
		chips.clear();
		chipKeys.clear();
		int x = 10;
		int cy = BAR_TOP + 30;
		for (PovTimeline.Actor a : session.timeline.actors) {
			if (!a.local && !a.living()) {
				continue;
			}
			String name = PovViewer.displayName(a.name) + (a.local ? " (you)" : "");
			int w = font.width(name) + 12;
			boolean on = a.key.equals(session.watching);
			boolean hover = mouseX >= x && mouseX < x + w && mouseY >= cy - 2 && mouseY < cy + 11;
			g.fill(x, cy - 2, x + w, cy + 11, on ? 0xFFFF8A1F : hover ? 0x40FFFFFF : 0x22FFFFFF);
			g.text(font, Component.literal(name), x + 6, cy, TEXT);
			chips.add(new int[] {x, cy - 2, x + w, cy + 11});
			chipKeys.add(a.key);
			x += w + 6;
			if (x > width - 80) {
				break;
			}
		}
	}

	private static String clock(double seconds) {
		int s = (int) Math.floor(seconds);
		return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mx = event.x();
		double my = event.y();
		if (session.timeline == null) {
			return true;
		}
		if (mx < 60 && my < 22) {
			Mc263PovViewer.close();
			return true;
		}
		if (mx > width - 54 && my < 22) {
			if (session.sink != null) {
				session.cancelExport();
			} else if (Mc263PovViewer.canExport()) {
				startExport();
			}
			return true;
		}
		if (session.sink != null) {
			return true; // the clock belongs to the export until it ends
		}
		if (mx < 46 && my > BAR_TOP && my < BAR_TOP + 26) {
			session.setPlaying(!session.playing);
			return true;
		}
		for (int i = 0; i < chips.size(); i++) {
			int[] c = chips.get(i);
			if (mx >= c[0] && mx < c[2] && my >= c[1] && my < c[3]) {
				session.watch(chipKeys.get(i));
				return true;
			}
		}
		if (Math.abs(my - seekY()) <= 6 && mx >= seekLeft() - 4 && mx <= seekRight() + 4) {
			dragging = true;
			seekTo(mx);
			return true;
		}
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (dragging) {
			seekTo(event.x());
		}
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		dragging = false;
		return true;
	}

	/** Exports this POV at the window's size (even, at most 1920 wide) and 60 fps into Recap's export folder. */
	private void startExport() {
		var service = com.flintclient.client.control.feature.clips.Clips.service();
		if (service == null) {
			return;
		}
		// The Recap card's Resolution (720p, 1080p, 1440p, 2160p; Native = the window), width from the window's aspect, even.
		int ww = Math.max(2, minecraft.getWindow().getWidth());
		int wh = Math.max(2, minecraft.getWindow().getHeight());
		com.flintclient.client.control.feature.clips.ClipSettings.Resolution res = service.settings().resolution();
		int h = (res == null || res.height <= 0 ? wh : res.height) & ~1;
		int w = (int) Math.round(h * (double) ww / wh) & ~1;
		String name = session.watchingName().replaceAll("[^A-Za-z0-9_-]", "_");
		java.nio.file.Path out = service.exportDir().resolve(session.folder.getFileName() + "-pov-" + name + "-"
			+ java.time.LocalTime.now().withNano(0).toString().replace(':', '-') + ".mp4");
		session.startExport(out, w, h, 60);
	}

	private void seekTo(double mx) {
		double f = (mx - seekLeft()) / Math.max(1.0, seekRight() - seekLeft());
		session.seek(Math.max(0, Math.min(1, f)) * session.duration());
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int key = event.key();
		if (key == InputConstants.KEY_ESCAPE) {
			Mc263PovViewer.close();
			return true;
		}
		if (session.timeline == null) {
			return true;
		}
		if (session.sink != null) {
			return true;
		}
		if (key == InputConstants.KEY_SPACE) {
			session.setPlaying(!session.playing);
		} else if (key == InputConstants.KEY_LEFT) {
			session.seek(session.time() - 5);
		} else if (key == InputConstants.KEY_RIGHT) {
			session.seek(session.time() + 5);
		}
		return true;
	}

	@Override
	public boolean shouldCloseOnEsc() {
		return false;
	}

	@Override
	public void onClose() {
		Mc263PovViewer.close();
	}
}
