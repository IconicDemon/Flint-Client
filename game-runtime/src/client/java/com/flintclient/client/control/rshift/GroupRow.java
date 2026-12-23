package com.flintclient.client.control.rshift;

import com.flintclient.client.module.social.GroupsLink;
import com.flintclient.client.module.social.GroupsLink.Group;
import com.flintclient.client.module.social.GroupsLink.Member;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.EmojiInline;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsAvatar;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.List;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * A group chat in the Friends list (1.0.9 groups): up to 3 members' real skin heads stacked (the group's picture, as in the
 * Flint app: heads only), the group's name, its newest message ("Alex: gg", a system line in the contract's words, never
 * a private message's text) and the unread count (a muted group's in a quiet pill). Opens the group's chat. The same height and
 * text column as a friend's row, so the list reads as one.
 */
final class GroupRow extends Pressable {
	/** A friend row's height (the kit's row, 72 px at 1080p) and the cluster's side: the text starts where a friend row's does. */
	private static final float ROW_H = Ds.ROW;
	/** A friend row's face (48 px): the text column starts after it. */
	private static final float FACE = Ds.S48;
	static final float CLUSTER = FACE + 4;
	/** The muted pill's bell (16 px, with the unread pill's 12-20 caption). */
	private static final float ICON = 8;

	private final Group group;
	private final List<String> faces;
	private final TextLine name;
	private final TextLine line;
	private final TextLine count = new TextLine(DsType.CAPTION, "");
	private final java.util.function.Supplier<@Nullable String> selected;

	GroupRow(Group group, @Nullable String playing, java.util.function.Supplier<@Nullable String> selected, Consumer<String> open) {
		super(null);
		this.group = group;
		this.faces = ids(group.faces(playing));
		this.selected = selected;
		this.name = new TextLine(DsType.LABEL, group.name());
		this.line = new TextLine(DsType.BODY, group.last() == null ? members(group) : GroupsLink.preview(group.last(), playing));
		setAction(() -> open.accept(group.id()));
		name("Open group " + group.name() + ", " + line.text() + (group.unread() > 0 ? ", " + group.unread() + " unread" : "") + (group.muted() ? ", muted" : ""));
	}

	static List<String> ids(List<Member> members) {
		return members.stream().map(Member::uuid).toList();
	}

	/** "3 members" (a group with no message yet). */
	static String members(Group group) {
		int n = group.members().size();
		return n == 1 ? "1 member" : n + " members";
	}

	@Override
	public float prefHeight(float width) {
		return ROW_H + Ds.S4;
	}

	@Override
	protected void paint(Canvas c) {
		boolean on = group.id().equals(selected.get());
		float ry = y + Ds.S4 / 2;
		float rh = h - Ds.S4;
		int fill = on ? DsTheme.SELECTED : DsTheme.alpha(DsTheme.HOVER, hover);
		DsPaint.surface(c, x, ry, w, rh, Ds.rControl(), fill, 0);
		float fx = x + Ds.S8 - 2;
		float cy = ry + rh / 2;
		// The ring is the row's own colour (selected or hovered too), so the heads never sit in framed tiles.
		cluster(c, faces, fx, cy - CLUSTER / 2, CLUSTER, DsTheme.over(DsTheme.SURFACE_1, fill));
		float tx = x + Ds.S8 + FACE + Ds.S12;
		float right = x + w - Ds.S8;
		if (group.unread() > 0) {
			right -= pill(c, count, group.unread(), right, cy, group.muted()) + Ds.S8;
		}
		float maxW = right - tx;
		float lt = DsType.lineHeight(name.face());
		float lb = DsType.lineHeight(line.face());
		float y0 = cy - (lt + lb) / 2;
		text(c, name, tx, y0 + lt / 2, maxW, DsTheme.TEXT);
		text(c, line, tx, y0 + lt + lb / 2, maxW, group.unread() > 0 && !group.muted() ? DsTheme.TEXT_2 : DsTheme.TEXT_3);
		DsPaint.focusRing(c, x, ry, w, rh, Ds.rControl(), focus);
	}

	// ---------- shared painters (the row and the chat's header) ----------

	/**
	 * Members' real skin heads stacked in a {@code box}-unit square, each ringed in {@code ring} so they read as separate people:
	 * one head fills it; two sit back-left and front-right; three make a small pyramid (two behind, one in front). None: the
	 * kit's empty face.
	 */
	static void cluster(Canvas c, List<String> faces, float x, float y, float box, int ring) {
		int n = Math.min(3, faces.size());
		if (n <= 1) {
			float s = box - 4;
			DsAvatar.paintFace(c, n == 0 ? null : faces.get(0), false, x + 2, y + 2, s);
			return;
		}
		if (n == 2) {
			float s = box * 0.64F;
			head(c, faces.get(1), x, y, s, ring);
			head(c, faces.get(0), x + box - s, y + box - s, s, ring);
			return;
		}
		float s = box * 0.56F;
		head(c, faces.get(2), x + box - s, y, s, ring);
		head(c, faces.get(1), x, y + (box - s) * 0.3F, s, ring);
		head(c, faces.get(0), x + (box - s) / 2 + 1, y + box - s, s, ring);
	}

	/** One head of a stack: its ring (the surface behind it, so the overlap reads as a gap), then the face. */
	private static void head(Canvas c, String uuid, float x, float y, float s, int ring) {
		DsPaint.surface(c, x - 1, y - 1, s + 2, s + 2, Math.max(2, s / 6) + 1, ring, 0);
		DsAvatar.paintFace(c, uuid, false, x, y, s);
	}

	/** The unread count's pill right-aligned at {@code right}: the accent's, or a quiet one for a muted group; its width. */
	static float pill(Canvas c, TextLine label, int count, float right, float cy, boolean muted) {
		if (!muted) {
			return FriendsPage.unreadPill(c, label, count, right, cy);
		}
		String text = count > 99 ? "99+" : String.valueOf(count);
		if (!text.equals(label.text())) {
			label.set(text);
		}
		// The unread pill's size (FriendsPage.unreadPill), the bell before the count.
		float bh = Ds.S24;
		float bw = Math.max(bh, DsPaint.width(c, label) + Ds.S16) + ICON + Ds.S4;
		DsPaint.surface(c, right - bw, cy - bh / 2, bw, bh, Ds.PILL, DsTheme.SURFACE_3, 0);
		float ix = right - bw + Ds.S8;
		DsIcons.drawCentered(c, DsIcon.BELL_OFF, ix + ICON / 2, cy, ICON, DsTheme.TEXT_3);
		DsPaint.textCentered(c, label, (ix + ICON + right) / 2, cy, 0, DsTheme.TEXT_2);
		return bw;
	}

	/** {@code line} at ({@code x}, centred on {@code cy}), its emoji in colour when it has any (a preview, a name). */
	static void text(Canvas c, TextLine line, float x, float cy, float maxW, int ink) {
		if (!EmojiInline.hasEmoji(line.face(), line.text())) {
			DsPaint.text(c, line, x, cy, maxW, ink);
			return;
		}
		EmojiInline.draw(c, line.face(), line.text(), c.px(x), c.baselineFor(line, c.px(cy)), ink, Math.max(1, c.px(maxW)));
	}
}
