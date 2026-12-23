package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.platform.Clock;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.Node;
import java.util.ArrayList;
import org.jspecify.annotations.Nullable;

/**
 * The toast host of a screen (added last, so it draws over the page): toasts at the bottom centre, 56 px tall, an icon, one line
 * and at most one ghost action (Undo, Retry, View). A toast rises 4 units and fades in over {@link DsMotion#SLOW}, stays
 * {@link #DEFAULT_MILLIS} (paused while hovered), then fades out over {@link DsMotion#EXIT}. Silent unless given a cue
 * ({@link Toast#cue}). At most three show; older ones leave first.
 */
public class DsToasts extends Node {
	public static final long DEFAULT_MILLIS = 4000;
	private static final int MAX = 3;
	private final ArrayList<Toast> toasts = new ArrayList<>();

	public enum Kind {
		INFO,
		SUCCESS,
		WARNING,
		ERROR
	}

	/** Shows a toast; returns it for its options. */
	public Toast show(DsIcon icon, String text) {
		Toast toast = new Toast(icon, text);
		toasts.add(toast);
		add(toast);
		while (toasts.size() > MAX) {
			Toast old = toasts.remove(0);
			remove(old);
		}
		invalidate();
		return toast;
	}

	public int count() {
		return toasts.size();
	}

	@Override
	protected void layout() {
		float bottom = y + h - Ds.S24;
		for (int i = toasts.size() - 1; i >= 0; i--) {
			Toast t = toasts.get(i);
			float tw = Math.min(t.prefWidth(), w - 2 * Ds.S24);
			float th = Toast.HEIGHT;
			t.setBounds(x + (w - tw) / 2, bottom - th, tw, th);
			bottom -= th + Ds.S8;
		}
	}

	@Override
	protected void paintChildren(Canvas c) {
		boolean removed = false;
		for (int i = toasts.size() - 1; i >= 0; i--) {
			if (toasts.get(i).gone()) {
				remove(toasts.remove(i));
				removed = true;
			}
		}
		if (removed) {
			invalidate();
		}
		super.paintChildren(c);
	}

	/** One toast. */
	/** A toast leaves with a 140 ms ease-in fade (direction A). */
	private static final int TOAST_EXIT = DsMotion.LEAVE;

	public final class Toast extends Node {
		static final float HEIGHT = 36;
		private final DsIcon icon;
		private final TextLine text;
		private Kind kind = Kind.INFO;
		private @Nullable DsButton action;
		private long millis = DEFAULT_MILLIS;
		private final long shownAt = Clock.millis();
		private long pausedFor;
		private long hoverSince = -1;
		private final DsMotion.Tween appear = new DsMotion.Tween(0);
		private boolean leaving;
		private float opacityBefore = 1;

		Toast(DsIcon icon, String text) {
			this.icon = icon;
			this.text = new TextLine(DsType.LABEL, text);
			appear.to(1, DsMotion.SLOW);
		}

		public Toast kind(Kind kind) {
			this.kind = kind;
			return this;
		}

		/** One ghost action at the right; it closes the toast. */
		public Toast action(String label, Runnable run) {
			if (action != null) {
				remove(action);
			}
			action = add(new DsButton(label, DsButton.Kind.GHOST, () -> {
				run.run();
				dismiss();
			}).size(DsButton.Size.SM));
			invalidate();
			return this;
		}

		public Toast millis(long value) {
			this.millis = Math.max(1000, value);
			return this;
		}

		/** Plays {@code cue} as it shows (only where the sound map has one: confirm, error, notify). */
		public Toast cue(DsSound.@Nullable Cue cue) {
			DsSound.play(cue);
			return this;
		}

		public void dismiss() {
			if (!leaving) {
				leaving = true;
				appear.exitCurve().to(0, TOAST_EXIT);
			}
		}

		boolean gone() {
			if (!leaving) {
				long now = Clock.millis();
				if (hovered() || isInside()) {
					if (hoverSince < 0) {
						hoverSince = now;
					}
				} else if (hoverSince >= 0) {
					pausedFor += now - hoverSince;
					hoverSince = -1;
				}
				if (hoverSince < 0 && now - shownAt - pausedFor > millis) {
					dismiss();
				}
			}
			return leaving && appear.done();
		}

		private boolean isInside() {
			return screen() != null && containsPoint(screen().mouseX(), screen().mouseY());
		}

		@Override
		public boolean interactive() {
			return true;
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			return button == Kit.LEFT_BUTTON;
		}

		@Override
		public float prefWidth() {
			Canvas c = measure();
			float aw = action != null ? action.prefWidth() + Ds.S8 : 0;
			return (float) Math.ceil(Ds.S16 + Ds.ICON_20 + Ds.S12 + c.width(text) / c.unitScale() + Ds.S16 + aw);
		}

		@Override
		protected void layout() {
			if (action != null) {
				float aw = action.prefWidth();
				action.setBounds(x + w - Ds.S8 - aw, y + (h - Ds.H_SM) / 2, aw, Ds.H_SM);
			}
		}

		@Override
		public String narration() {
			return text.text();
		}

		@Override
		protected void paint(Canvas c) {
			float t = appear.value();
			opacityBefore = c.opacity();
			c.setOpacity(opacityBefore * t);
			c.pushOffset(0, c.px(DsMotion.rise(t)));
			float r = Ds.rCard();
			DsPaint.elevation(c, x, y, w, h, r, 2);
			DsPaint.surface(c, x, y, w, h, r, DsTheme.solid(DsTheme.SURFACE_3), DsTheme.LINE_STRONG);
			int tint = switch (kind) {
				case SUCCESS -> DsTheme.SUCCESS;
				case WARNING -> DsTheme.WARNING;
				case ERROR -> DsTheme.DANGER;
				default -> DsTheme.TEXT_2;
			};
			DsIcons.drawCentered(c, icon, x + Ds.S16 + Ds.ICON_20 / 2, y + h / 2, Ds.ICON_20, tint);
			float left = x + Ds.S16 + Ds.ICON_20 + Ds.S12;
			float right = action != null ? action.x() - Ds.S8 : x + w - Ds.S16;
			DsPaint.text(c, text, left, y + h / 2, right - left, DsTheme.TEXT);
		}

		@Override
		protected void paintOver(Canvas c) {
			c.popOffset();
			c.setOpacity(opacityBefore);
		}
	}
}
