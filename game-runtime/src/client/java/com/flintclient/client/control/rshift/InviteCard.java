package com.flintclient.client.control.rshift;

import com.flintclient.client.module.social.GroupsLink;
import com.flintclient.client.module.social.GroupsLink.InviteView;
import com.flintclient.client.module.social.GroupsLink.Invited;
import com.flintclient.client.module.social.GroupsLink.Tier;
import com.flintclient.client.module.social.SocialLink;
import com.flintclient.client.module.social.SocialLink.Friends;
import com.flintclient.client.platform.Services;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsAvatar;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsMotion;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Invite rewards on the Social home (1.0.9, groups-gamelink.md section 3): the friends who used the player's code as real skin
 * heads, the code and how many counted, a row of friend slots (one per friend up to the last reward, filled as they count; never
 * a scrubber bar) with each reward under the slot that earns it (the server's amounts, never written here), who still has
 * minutes to play, and Copy link. Asked of the Flint app when the page opens and every 15 seconds after, and at once when its
 * live signal moves, so a friend who counts fills the next slot (it glides);
 * hidden when invites are off ({@code disabled}, or {@code enabled} false) or the app doesn't know them. Flat: no glow, no icon.
 * Read only: claiming and entering someone's code stay in the Flint app.
 */
final class InviteCard extends Node {
	private static final long EVERY_MILLIS = 15_000;
	/** After "off" (or an app without invites) the app is asked again no sooner than this. */
	private static final long OFF_MILLIS = 10 * 60_000;
	/** The heads' size: a control's height, as on the home's note cards. */
	private static final float HEAD = Ds.H_MD;

	/** The top row: the title over the code line (the 12-20 ramp's), never lower than the heads or Copy link. Pure of fonts. */
	private static float top() {
		return Math.max(Ds.H_MD, DsType.lineHeight(DsType.LABEL) + DsType.lineHeight(DsType.BODY));
	}
	/** A friend slot's height, and the gap between slots. */
	private static final float SLOT = 4;
	private static final float GAP = Ds.S4;
	/** Slots when the server gives no tiers (its last reward's count otherwise). */
	private static final int SLOTS = 5;

	private final FriendsPage page;
	private final TextLine title = new TextLine(DsType.LABEL, "Invite friends to Flint");
	private final TextLine meta = new TextLine(DsType.BODY, "");
	/** The code alone, for a card too narrow for the whole meta line (the slots and the line under them still say how many counted). */
	private final TextLine metaShort = new TextLine(DsType.BODY, "");
	private final TextLine status = new TextLine(DsType.BODY, "");
	private final TextLine playing = new TextLine(DsType.BODY, "");
	/** Under the slot that earns each reward: "3 friends" over what it gives ("350 Merits", the server's amount), "Ready" or "Claimed". */
	private List<TextLine> tierCounts = List.of();
	private List<TextLine> tierRewards = List.of();
	private List<Tier> tiers = List.of();
	private int slots = SLOTS;
	private final DsButton copy;
	private final DsMotion.Tween fill = new DsMotion.Tween(0);
	private @Nullable InviteView shown;
	private List<String> faces = List.of();
	private long nextAsk;
	private boolean asking;
	private boolean ready;
	/** The last live invite signal seen ({@link Friends#invitesRev}), and whether it moved while a question was out. */
	private long seenRev = -1;
	private boolean askAgain;

	InviteCard(FriendsPage page) {
		this.page = page;
		copy = add(new DsButton("Copy link", DsButton.Kind.SECONDARY, this::copyLink).size(DsButton.Size.SM));
		setVisible(false);
	}

	/**
	 * Asks the app at once when its live invite signal moves (a friend signed up or counted, a reward came ready), else every 15 s
	 * (a QA tour's sample instead, when one is set).
	 */
	void step() {
		InviteView sample = GroupsLink.qaInvites();
		if (sample != null) {
			if (sample != shown) {
				take(sample);
			}
			return;
		}
		long now = System.currentTimeMillis();
		Friends friends = page.friends();
		long rev = friends == null ? -1 : friends.invitesRev();
		if (rev >= 0 && rev != seenRev) {
			seenRev = rev;
			// The answer's summary moves the meter now; the full answer (people, minutes to go) follows at once.
			GroupsLink.InviteSummary live = friends.invites();
			if (live != null && shown != null) {
				take(GroupsLink.merged(shown, live));
			}
			nextAsk = 0;
			askAgain = asking;
		}
		SocialLink link = page.link();
		String who = page.playing();
		if (asking || now < nextAsk || link == null || who == null || friends == null) {
			return;
		}
		asking = true;
		nextAsk = now + EVERY_MILLIS;
		page.client.run(() -> GroupsLink.invites(link, who), view -> {
			asking = false;
			if (view == null) {
				nextAsk = System.currentTimeMillis() + OFF_MILLIS;
			}
			take(view);
			againIfMoved();
		}, code -> {
			asking = false;
			String c = SocialLink.code(code);
			if ("disabled".equals(c) || c.startsWith("unknown") || c.startsWith("bad") || c.startsWith("unsupported")) {
				// Invites off, or an app that doesn't know them: nothing shows, and nothing is said.
				nextAsk = System.currentTimeMillis() + OFF_MILLIS;
				take(null);
			}
			againIfMoved();
		});
	}

	/** The signal moved while a question was out: its answer may be older than the change, so ask once more now. */
	private void againIfMoved() {
		if (askAgain) {
			askAgain = false;
			nextAsk = 0;
		}
	}

	private void take(@Nullable InviteView view) {
		InviteView next = view != null && view.enabled() ? view : null;
		boolean was = shown != null;
		shown = next;
		if (next == null) {
			if (was || visible()) {
				setVisible(false);
				invalidate();
			}
			return;
		}
		String code = next.code().isEmpty() ? "" : "Your code " + next.code() + " · ";
		meta.set(code + (next.counted() == 1 ? "1 friend counted" : next.counted() + " friends counted")
			+ (next.invitedBy() != null ? " · Invited by " + next.invitedBy() : ""));
		metaShort.set(next.code().isEmpty() ? meta.text() : "Your code " + next.code());
		status.set(GroupsLink.inviteStatus(next));
		ready = next.ready() > 0;
		Invited waiting = null;
		int more = 0;
		for (Invited i : next.invited()) {
			if ("playing".equals(i.state())) {
				if (waiting == null) {
					waiting = i;
				} else {
					more++;
				}
			}
		}
		playing.set(waiting == null ? "" : waiting.name() + ": " + GroupsLink.invitedLine(waiting, next.neededSeconds()) + (more > 0 ? " · " + more
			+ " more playing" : ""));
		List<String> heads = new ArrayList<>();
		for (String state : new String[] {"counted", "playing", "not_counted"}) {
			for (Invited i : next.invited()) {
				if (heads.size() < 3 && state.equals(i.state())) {
					heads.add(i.uuid());
				}
			}
		}
		faces = List.copyOf(heads);
		// One slot per friend up to the last reward (at most 10), each reward named under the slot that earns it.
		List<Tier> shownTiers = new ArrayList<>();
		for (Tier t : next.tiers()) {
			if (t.tier() <= 10) {
				shownTiers.add(t);
			}
		}
		tiers = List.copyOf(shownTiers);
		slots = tiers.isEmpty() ? SLOTS : tiers.get(tiers.size() - 1).tier();
		List<TextLine> counts = new ArrayList<>();
		List<TextLine> rewardLines = new ArrayList<>();
		for (Tier t : tiers) {
			counts.add(new TextLine(DsType.CAPTION, t.tier() == 1 ? "1 friend" : t.tier() + " friends"));
			rewardLines.add(new TextLine(DsType.CAPTION, GroupsLink.tierLine(t)));
		}
		tierCounts = List.copyOf(counts);
		tierRewards = List.copyOf(rewardLines);
		copy.setLabel(next.link().isEmpty() ? "Copy code" : "Copy link");
		copy.setVisible(!next.code().isEmpty() || !next.link().isEmpty());
		if (!was) {
			fill.snap(0);
		}
		fill.to(Math.min(slots, next.counted()), DsMotion.SLOW);
		setVisible(true);
		invalidate();
	}

	private void copyLink() {
		InviteView view = shown;
		if (view == null) {
			return;
		}
		boolean link = !view.link().isEmpty();
		Services.setClipboard(link ? view.link() : view.code());
		page.say(link ? "Invite link copied" : "Invite code copied", false);
	}

	@Override
	public float prefHeight(float width) {
		float h = Ds.S16 + top() + Ds.S16 + SLOT + labelsHeight() + Ds.S8 + DsType.lineHeight(DsType.BODY);
		if (!playing.text().isEmpty()) {
			h += DsType.lineHeight(DsType.BODY);
		}
		return h + Ds.S16;
	}

	/** Under the slots: each reward's count over what it gives (nothing when the server gives no tiers). */
	private float labelsHeight() {
		return tiers.isEmpty() ? 0 : Ds.S4 + DsType.lineHeight(DsType.CAPTION) * 2;
	}

	@Override
	protected void layout() {
		float bw = copy.prefWidth();
		copy.setBounds(x + w - Ds.S16 - bw, y + Ds.S16 + (top() - Ds.H_SM) / 2, bw, Ds.H_SM);
	}

	@Override
	protected void paint(Canvas c) {
		InviteView view = shown;
		if (view == null) {
			return;
		}
		DsPaint.surface(c, x, y, w, h, Ds.rCard(), DsTheme.SURFACE_2, DsTheme.LINE);
		float ix = x + Ds.S16;
		float inner = w - 2 * Ds.S16;
		// The top: who used the code (real heads, overlapping), or the player's own face; the title over the code and count.
		float cy = y + Ds.S16 + top() / 2;
		float hx = ix;
		if (faces.isEmpty()) {
			DsAvatar.paintFace(c, null, true, hx, cy - HEAD / 2, HEAD);
			hx += HEAD;
		} else {
			float step = HEAD * 0.62F;
			for (int i = 0; i < faces.size(); i++) {
				float fx = hx + i * step;
				DsPaint.surface(c, fx - 1, cy - HEAD / 2 - 1, HEAD + 2, HEAD + 2, Ds.rControl() + 1, DsTheme.SURFACE_2, 0);
				DsAvatar.paintFace(c, faces.get(i), false, fx, cy - HEAD / 2, HEAD);
			}
			hx += (faces.size() - 1) * step + HEAD;
		}
		float tx = hx + Ds.S12;
		float right = copy.visible() ? copy.x() - Ds.S12 : x + w - Ds.S16;
		FriendsPage.twoLines(c, title, DsPaint.width(c, meta) <= right - tx ? meta : metaShort, tx, cy, right - tx, DsTheme.TEXT, DsTheme.TEXT_3);
		// The friend slots: one per friend up to the last reward, filled as friends count (the fill glides into the next one).
		float sy0 = y + Ds.S16 + top() + Ds.S16;
		float slotW = (inner - GAP * (slots - 1)) / slots;
		float k = Math.max(0, Math.min(slots, fill.value()));
		for (int i = 0; i < slots; i++) {
			float sx = ix + i * (slotW + GAP);
			DsPaint.surface(c, sx, sy0, slotW, SLOT, Ds.S4 / 2, DsTheme.WELL, 0);
			float part = Math.max(0, Math.min(1, k - i));
			if (part > 0.001F) {
				DsPaint.surface(c, sx, sy0, Math.max(SLOT, slotW * part), SLOT, Ds.S4 / 2, DsTheme.ACCENT, 0);
			}
		}
		// Each reward under the slot that earns it: "3 friends" over "350 Merits", "Ready" or "Claimed". The first starts under its
		// slot (it may run on under the next, a narrow card's one slot being too short for it); the others end at their slot's end.
		float cap = DsType.lineHeight(DsType.CAPTION);
		float ly = sy0 + SLOT + Ds.S4 + cap / 2;
		float lastRight = ix;
		for (int i = 0; i < tiers.size(); i++) {
			Tier tier = tiers.get(i);
			float end = ix + tier.tier() * (slotW + GAP) - GAP;
			boolean reached = view.counted() >= tier.tier();
			boolean claimable = "ready".equals(tier.state());
			int countInk = reached ? DsTheme.TEXT_2 : DsTheme.TEXT_3;
			int rewardInk = claimable ? DsTheme.SUCCESS : "claimed".equals(tier.state()) ? DsTheme.TEXT_3 : DsTheme.TEXT_2;
			TextLine count = tierCounts.get(i);
			TextLine reward = tierRewards.get(i);
			if (i == 0 && tiers.size() > 1) {
				float nextEnd = ix + tiers.get(1).tier() * (slotW + GAP) - GAP;
				float room = Math.max(Ds.S24, Math.min(Math.max(DsPaint.width(c, count), DsPaint.width(c, reward)), (nextEnd - ix) / 2 - Ds.S4));
				DsPaint.text(c, count, ix, ly, room, countInk);
				DsPaint.text(c, reward, ix, ly + cap, room, rewardInk);
				lastRight = ix + room;
			} else {
				float room = Math.max(Ds.S24, end - lastRight - Ds.S8);
				DsPaint.textRight(c, count, end, ly, room, countInk);
				DsPaint.textRight(c, reward, end, ly + cap, room, rewardInk);
				lastRight = end;
			}
		}
		// What's next, and who still plays toward it.
		float sy = sy0 + SLOT + labelsHeight() + Ds.S8 + DsType.lineHeight(DsType.BODY) / 2;
		DsPaint.text(c, status, ix, sy, inner, ready ? DsTheme.ACCENT_TEXT : DsTheme.TEXT_2);
		if (!playing.text().isEmpty()) {
			DsPaint.text(c, playing, ix, sy + DsType.lineHeight(DsType.BODY), inner, DsTheme.TEXT_3);
		}
	}
}
