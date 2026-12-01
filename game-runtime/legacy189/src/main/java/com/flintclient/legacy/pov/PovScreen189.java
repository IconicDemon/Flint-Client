package com.flintclient.legacy.pov;

import com.flintclient.client.clips.pov.PovTimeline;
import java.util.function.DoubleConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.platform.GlStateManager;
import org.lwjgl.input.Keyboard;

/**
 * The POV view on 1.8.9: the clip's world from the chosen eyes filling the window, a bar on top ("Viewing NAME's POV", Back,
 * the people to switch to) and the clip's controls below (play/pause, a seek bar on clip time, Export). Space plays and pauses,
 * the arrows seek 5 s, Tab switches to the next person, Esc goes back to the clip at the time reached. Render thread.
 */
public final class PovScreen189 extends Screen {
	private static final int BAR = 0xC8101010;
	private static final int ACCENT = 0xFFFF8139;
	private static final int TEXT = 0xFFFFFFFF;
	private static final int DIM = 0xFFB4B4B4;

	private final PovSession189 session;
	private final DoubleConsumer onBack;
	private boolean playing = true;
	private long lastNanos;
	private boolean dragging;
	private PovExport189 export;
	private String notice;
	private long noticeUntil;
	private boolean shown;
	private long opened;

	PovScreen189(PovSession189 session, double startMs, DoubleConsumer onBack) {
		this.session = session;
		this.onBack = onBack;
		session.seek(startMs);
	}

	@Override
	public boolean shouldPauseGame() {
		return false;
	}

	@Override
	public void render(int mouseX, int mouseY, float tickDelta) {
		Minecraft mc = Minecraft.getInstance();
		long now = System.nanoTime();
		if (export != null) {
			export.step();
			if (export.finished()) {
				notice = export.result();
				noticeUntil = System.currentTimeMillis() + 6000;
				export = null;
				mc.getRenderTarget().bindWrite(true);
			}
		}
		if (export == null) {
			if (playing && lastNanos != 0 && !dragging) {
				double next = session.timeMs() + (now - lastNanos) / 1_000_000.0;
				if (next >= session.durationMs()) {
					next = session.durationMs();
					playing = false;
				}
				session.seek(next);
				session.playSounds();
			}
			session.draw(false);
		}
		lastNanos = now;
		// As Minecraft draws its HUD after the world: GUI projection, no fog or lighting, the GUI alpha test.
		mc.gameRenderer.setupGuiState();
		GlStateManager.disableFog();
		GlStateManager.disableLighting();
		GlStateManager.alphaFunc(516, 0.1F);
		GlStateManager.clear(256);
		// Shown once the world's meshes are built (latched; at most 5 s: a mesh still building is a gap, never a wrong block).
		if (!shown && (session.meshesReady() || opened != 0 && now - opened > 5_000_000_000L)) {
			shown = true;
		}
		if (opened == 0) {
			opened = now;
		}
		boolean ready = shown;
		if (export != null) {
			fill(0, 0, width, height, 0xFF0B0B0B);
			drawCenteredString(textRenderer, "Exporting " + session.who().name + "'s POV... " + Math.round(export.progress() * 100) + "%", width / 2, height / 2 - 4, DIM);
		} else if (!ready) {
			fill(0, 0, width, height, 0xFF0B0B0B);
			drawCenteredString(textRenderer, "Building the clip's world...", width / 2, height / 2 - 4, DIM);
		}
		// Top bar: who, and the people to switch to.
		fill(0, 0, width, 22, BAR);
		PovTimeline.Actor who = session.who();
		textRenderer.draw("Viewing " + who.name + "'s POV", 8, 7, TEXT, false);
		if (session.outOfView) {
			drawCenteredString(textRenderer, who.name + " out of view", width / 2, 23 + 24 + 8, DIM); // their pose is held meanwhile
		}
		int x = width - 8;
		x -= textRenderer.getWidth("Back") + 12;
		button(x, 3, "Back", mouseX, mouseY);
		int people = x - 8;
		for (int i = session.timeline.actors.size() - 1; i >= 0; i--) {
			PovTimeline.Actor a = session.timeline.actors.get(i);
			if (!a.player() && !a.living()) {
				continue;
			}
			String label = a.local ? a.name + " (you)" : a.name;
			int w = textRenderer.getWidth(label) + 12;
			if (people - w < 8 + textRenderer.getWidth("Viewing " + who.name + "'s POV") + 12) {
				break;
			}
			people -= w + 4;
			chip(people, 3, label, a == who, mouseX, mouseY);
		}
		// Controls bar: play/pause, the seek bar, the time, Export.
		int y = 23; // under the top bar: the watched player's HUD is at the bottom
		fill(0, y, width, y + 24, BAR);
		button(6, y + 4, playing ? "Pause" : "Play", mouseX, mouseY);
		String exportLabel = export != null ? "Exporting " + Math.round(export.progress() * 100) + "%  (Esc cancels)" : "Export POV";
		int ex = width - textRenderer.getWidth(exportLabel) - 18;
		button(ex, y + 4, exportLabel, mouseX, mouseY);
		String time = clock(session.timeMs()) + " / " + clock(session.durationMs());
		int tx = ex - textRenderer.getWidth(time) - 10;
		textRenderer.draw(time, tx, y + 8, DIM, false);
		int left = 60;
		int right = tx - 10;
		fill(left, y + 10, right, y + 13, 0xFF3A3A3A);
		double f = session.durationMs() <= 0 ? 0 : session.timeMs() / session.durationMs();
		int head = left + (int) Math.round((right - left) * f);
		fill(left, y + 10, head, y + 13, ACCENT);
		fill(head - 2, y + 7, head + 2, y + 16, TEXT);
		if (notice != null && System.currentTimeMillis() < noticeUntil) {
			int w = textRenderer.getWidth(notice) + 16;
			fill(width / 2 - w / 2, 30, width / 2 + w / 2, 46, BAR);
			drawCenteredString(textRenderer, notice, width / 2, 34, TEXT);
		}
		super.render(mouseX, mouseY, tickDelta);
	}

	private void button(int x, int y, String label, int mx, int my) {
		int w = textRenderer.getWidth(label) + 12;
		boolean hover = mx >= x && mx < x + w && my >= y && my < y + 16;
		fill(x, y, x + w, y + 16, hover ? 0xFF3C3C3C : 0xFF242424);
		textRenderer.draw(label, x + 6, y + 4, TEXT, false);
	}

	private void chip(int x, int y, String label, boolean on, int mx, int my) {
		int w = textRenderer.getWidth(label) + 12;
		boolean hover = mx >= x && mx < x + w && my >= y && my < y + 16;
		fill(x, y, x + w, y + 16, on ? ACCENT : hover ? 0xFF3C3C3C : 0xFF242424);
		textRenderer.draw(label, x + 6, y + 4, on ? 0xFF101010 : TEXT, false);
	}

	private static boolean inside(int mx, int my, int x, int y, int w) {
		return mx >= x && mx < x + w && my >= y && my < y + 16;
	}

	private static String clock(double ms) {
		int s = (int) Math.floor(ms / 1000.0);
		return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
	}

	@Override
	protected void mouseClicked(int mx, int my, int button) {
		if (button != 0) {
			return;
		}
		int y = 23; // under the top bar: the watched player's HUD is at the bottom
		// Back
		int bx = width - 8 - textRenderer.getWidth("Back") - 12;
		if (inside(mx, my, bx, 3, textRenderer.getWidth("Back") + 12)) {
			back();
			return;
		}
		if (export != null) {
			return;
		}
		// People
		int people = bx - 8;
		PovTimeline.Actor who = session.who();
		for (int i = session.timeline.actors.size() - 1; i >= 0; i--) {
			PovTimeline.Actor a = session.timeline.actors.get(i);
			if (!a.player() && !a.living()) {
				continue;
			}
			String label = a.local ? a.name + " (you)" : a.name;
			int w = textRenderer.getWidth(label) + 12;
			if (people - w < 8 + textRenderer.getWidth("Viewing " + who.name + "'s POV") + 12) {
				break;
			}
			people -= w + 4;
			if (inside(mx, my, people, 3, w)) {
				session.switchTo(a.key);
				return;
			}
		}
		if (inside(mx, my, 6, y + 4, textRenderer.getWidth(playing ? "Pause" : "Play") + 12)) {
			togglePlay();
			return;
		}
		int ex = width - textRenderer.getWidth("Export POV") - 18;
		if (inside(mx, my, ex, y + 4, textRenderer.getWidth("Export POV") + 12)) {
			startExport();
			return;
		}
		if (my >= y && my < height) {
			dragging = true;
			seekTo(mx);
		}
	}

	@Override
	protected void mouseDragged(int mx, int my, int button, long duration) {
		if (dragging) {
			seekTo(mx);
		}
	}

	@Override
	protected void mouseReleased(int mx, int my, int button) {
		dragging = false;
	}

	private void seekTo(int mx) {
		int y = 23; // under the top bar: the watched player's HUD is at the bottom
		String time = clock(session.timeMs()) + " / " + clock(session.durationMs());
		int ex = width - textRenderer.getWidth("Export POV") - 18;
		int right = ex - textRenderer.getWidth(time) - 20;
		int left = 60;
		double f = Math.max(0, Math.min(1, (mx - left) / (double) Math.max(1, right - left)));
		session.seek(f * session.durationMs());
	}

	private void togglePlay() {
		if (!playing && session.timeMs() >= session.durationMs()) {
			session.seek(0);
		}
		playing = !playing;
	}

	@Override
	protected void keyPressed(char chr, int key) {
		if (key == Keyboard.KEY_ESCAPE) {
			if (export != null) {
				export.cancel();
				export = null;
				notice = "Export cancelled";
				noticeUntil = System.currentTimeMillis() + 4000;
				return;
			}
			back();
		} else if (export != null) {
			return;
		} else if (key == Keyboard.KEY_SPACE) {
			togglePlay();
		} else if (key == Keyboard.KEY_LEFT) {
			session.seek(session.timeMs() - 5000);
		} else if (key == Keyboard.KEY_RIGHT) {
			session.seek(session.timeMs() + 5000);
		} else if (key == Keyboard.KEY_TAB) {
			nextPerson();
		}
	}

	private void nextPerson() {
		java.util.List<PovTimeline.Actor> list = new java.util.ArrayList<>();
		for (PovTimeline.Actor a : session.timeline.actors) {
			if (a.player() || a.living()) {
				list.add(a);
			}
		}
		int i = list.indexOf(session.who());
		session.switchTo(list.get((i + 1) % list.size()).key);
	}

	/** QA and the clip player: starts an export of this POV (into the clip engine's export folder). */
	void startExport() {
		if (export != null) {
			return;
		}
		playing = false;
		try {
			export = PovExport189.start(session);
		} catch (RuntimeException e) {
			notice = e.getMessage();
			noticeUntil = System.currentTimeMillis() + 6000;
		}
	}

	boolean exporting() {
		return export != null;
	}

	String lastNotice() {
		return notice;
	}

	void setPlaying(boolean on) {
		playing = on;
	}

	private void back() {
		double at = session.timeMs() / 1000.0;
		session.close();
		Minecraft.getInstance().openScreen(null);
		if (onBack != null) {
			onBack.accept(at);
		}
	}

	@Override
	public void removed() {
		if (export != null) {
			export.cancel();
			export = null;
		}
		session.close();
	}
}
