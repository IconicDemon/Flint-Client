package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.platform.Faces;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Node;
import org.jspecify.annotations.Nullable;

/**
 * A player's face from their skin (with the hat layer), drawn at a whole multiple of 8 pixels so every skin pixel is a crisp
 * square, on a rounded well; an optional status dot (online, in game, away) at the bottom right. The player's own face with
 * {@link #own()}.
 */
public class DsAvatar extends Node {
	public enum Status {
		NONE,
		ONLINE,
		IN_GAME,
		AWAY,
		OFFLINE
	}

	private @Nullable String uuid;
	private boolean own;
	private Status status = Status.NONE;

	public DsAvatar(@Nullable String uuid, float size) {
		this.uuid = uuid;
		this.w = size;
		this.h = size;
	}

	/** Shows the player's own face. */
	public DsAvatar own() {
		this.own = true;
		return this;
	}

	public DsAvatar status(Status status) {
		this.status = status;
		return this;
	}

	public void setUuid(@Nullable String uuid) {
		this.uuid = uuid;
		this.own = false;
	}

	@Override
	public float prefWidth() {
		return w;
	}

	@Override
	public float prefHeight(float width) {
		return h;
	}

	/** Paints a face {@code size} units square at ({@code x}, {@code y}) (rows and cards that draw their own). */
	public static void paintFace(Canvas c, @Nullable String uuid, boolean own, float x, float y, float size) {
		int box = c.px(x + size) - c.px(x);
		int face = Math.max(8, box / 8 * 8);
		int fx = c.px(x) + (box - face) / 2;
		int fy = c.px(y) + (box - face) / 2;
		c.roundRect(c.px(x), c.px(y), box, box, Math.max(1, box / 6), DsTheme.WELL);
		// The skin goes straight to the frame, past the canvas: it takes the canvas's opacity and a scroll view's edge fade here
		// (as one, at its middle), so a face fades with its row instead of sitting solid up to the clip.
		int tint = faceTint(c.opacity() * c.fadeAlpha(fy + face / 2.0F));
		if (tint == 0) {
			return;
		}
		if (own) {
			Faces.own(c.frame(), fx, fy, face, tint);
		} else if (uuid != null && !uuid.isEmpty()) {
			Faces.of(c.frame(), uuid, fx, fy, face, tint);
		} else {
			DsIcons.drawPx(c, DsIcon.USER, fx + face / 4, fy + face / 4, face / 2, DsTheme.TEXT_3);
		}
	}

	/** The white tint a face is drawn with at alpha {@code a}: -1 (untinted) at full, 0 (not drawn) below 0.02. Pure. */
	public static int faceTint(float a) {
		if (a >= 0.999F) {
			return -1;
		}
		if (a < 0.02F) {
			return 0;
		}
		return Math.round(a * 255.0F) << 24 | 0xFFFFFF;
	}

	@Override
	protected void paint(Canvas c) {
		paintFace(c, uuid, own, x, y, w);
		if (status != Status.NONE) {
			int dot = switch (status) {
				case ONLINE, IN_GAME -> DsTheme.STATUS_ONLINE;
				case AWAY -> DsTheme.STATUS_AWAY;
				default -> DsTheme.over(DsTheme.SURFACE_1, DsTheme.TEXT_4);
			};
			float d = Math.max(Ds.S8, w * 0.28F);
			float dx = x + w - d + 1;
			float dy = y + h - d + 1;
			DsPaint.surface(c, dx - 1, dy - 1, d + 2, d + 2, Ds.PILL, DsTheme.SURFACE_1, 0);
			DsPaint.surface(c, dx, dy, d, d, Ds.PILL, dot, 0);
		}
	}
}
