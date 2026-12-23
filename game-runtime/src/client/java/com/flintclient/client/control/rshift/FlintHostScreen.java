package com.flintclient.client.control.rshift;

import com.flintclient.client.FlintLog;
import com.flintclient.client.host.HostSession;
import com.flintclient.client.module.social.FriendsClient;
import com.flintclient.client.module.social.SocialLink;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.Services;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.FontFace;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Column;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ScrollView;
import com.flintclient.client.ui.kit.Wrap;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsAvatar;
import com.flintclient.client.ui.kit.ds.DsBadge;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsInk;
import com.flintclient.client.ui.kit.ds.DsLabel;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsScreen;
import com.flintclient.client.ui.kit.ds.DsScroll;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsToggle;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Host with friends, from the pause screen: one click opens the player's own world to friends over the internet
 * ({@link HostSession}), in the 1.0.9 kit (direction A). One card over the game, its parts following the session:
 *
 * <ul>
 * <li><b>Before</b> (not hosting): how friends join, then what to know as one quiet paragraph (any client, a Microsoft account,
 * open only while you play), Friends only as the one row with a switch, Start hosting.</li>
 * <li><b>Starting</b>: the session's own status line while the address is worked out; Stop.</li>
 * <li><b>Hosting</b>: the address the session gives, big, with Copy; whether the internet can reach it (the session's own
 * check and its own problem text); who has joined, each with Remove; Friends only; "Invite Flint friends" (one friend at a
 * time, or all online friends at once); Stop hosting. An e4mc address credits e4mc (MIT).</li>
 * <li><b>LAN only</b>: hosting on the home network only (the session's LAN route: no internet way in on this version, or
 * none from the router), the LAN address and the session's own reason.</li>
 * <li><b>Ended</b>: the session's own reason (an error look when hosting didn't start, or stopped without Stop), Try again.</li>
 * </ul>
 *
 * Nothing here is made up: every address, status and problem line is the session's. The body scrolls inside the card, so the
 * card always fits the window (1280x720 at GUI scale 2 included) and no sentence is cut short. Same card on every line.
 */
public final class FlintHostScreen extends DsScreen {
	/**
	 * The card's width: 960 px at 1080p (the settings column, {@link Ds#CONTENT_W}): the 720 px card's measure grown with the
	 * 12-20 type ramp, so its lines wrap about as before. Narrower windows narrow it (the body wraps and scrolls).
	 */
	private static final float CARD_W = Ds.CONTENT_W;
	private static final float PAD = Ds.S32;
	/** The space around text inside the inner cards (the facts, the address well): A's 10 and 6 units, grown with the type ramp. */
	private static final float INSET_X = Ds.S24;
	private static final float INSET_Y = Ds.S16;
	/** A player or friend row: the name over one line of status, as tall as the two lines (the button and face fit inside). */
	private static float personRowH() {
		return DsType.lineHeight(DsType.LABEL) + DsType.lineHeight(DsType.BODY);
	}

	private final @Nullable Object parent;
	private final HostSession session = HostSession.get();
	private @Nullable Panel panel;
	/** Whether the open sound has played (shown() again on a resize plays nothing), and whether the close one has. */
	private boolean opened;
	private boolean closeSounded;
	/** The phase the outcome sound last answered (null before the first frame), and whether Stop was the last press. */
	private HostSession.@Nullable Phase heard;
	private boolean stopAsked;
	/** Whether hosting was asked for (or seen starting) while this card was open: an end without Stop is then an error. */
	private boolean attempted;
	private boolean sawLive;
	/** When Copy was last pressed ({@link Clock#millis}); -1 before the first press. */
	private long copiedAt = -1;
	private @Nullable FriendsClient friends;
	private final Set<String> invited = new HashSet<>();

	public FlintHostScreen(@Nullable Object parent) {
		super("Host with friends", 240, 160);
		this.parent = parent;
		try {
			friends = FriendsClient.get(FlintFriendsScreen::playing);
		} catch (RuntimeException | LinkageError e) {
			friends = null;
		}
	}

	/** A dialog of its own: Flint's toasts wait until it closes (audit C42). */
	@Override
	public boolean holdsToasts() {
		return true;
	}

	@Override
	protected void build(Node root) {
		panel = root.add(new Panel());
	}

	@Override
	protected void layoutContent(float width, float height) {
		if (panel != null) {
			panel.setBounds(0, 0, width, height);
		}
	}

	@Override
	protected boolean pausesGame() {
		return true;
	}

	@Override
	protected void initialFocus(boolean keyboard) {
	}

	@Override
	protected void shown() {
		super.shown();
		if (!opened) {
			opened = true;
			com.flintclient.client.control.sound.MenuSounds.play(com.flintclient.client.control.sound.MenuSounds.openCue(MenuParent.menu(parent)));
		}
	}

	@Override
	protected void update() {
		FriendsClient client = friends;
		if (client != null) {
			try {
				client.watch(null);
				client.tick();
			} catch (RuntimeException | LinkageError e) {
				friends = null;
			}
		}
		if (panel != null) {
			panel.refresh();
		}
	}

	@Override
	protected void closeRequested() {
		if (!closeSounded) {
			closeSounded = true;
			com.flintclient.client.control.sound.MenuSounds.play(com.flintclient.client.control.sound.MenuSounds.closeCue(MenuParent.menu(parent)));
		}
		super.closeRequested();
	}

	/** After the fade: back to the screen it was opened from (the pause screen), as before. */
	@Override
	protected void finishClose() {
		if (hostIsShown()) {
			hostShow(parent);
		}
	}

	// ---------- the session's state, as the card shows it ----------

	/** The phase for this world: a session that ended in another world reads as not hosting. */
	private HostSession.Phase phase() {
		HostSession.Phase p = session.phase();
		return p != HostSession.Phase.IDLE && !session.forThisWorld() ? HostSession.Phase.IDLE : p;
	}

	private boolean lanOnly() {
		return session.route() == HostSession.Route.LAN;
	}

	/** An address e4mc gave (its relay's domain): the card credits e4mc. Read from the real address, never assumed. */
	static boolean e4mc(@Nullable String address) {
		if (address == null) {
			return false;
		}
		String host = address.toLowerCase(Locale.ROOT);
		int colon = host.lastIndexOf(':');
		if (colon > 0 && host.indexOf(':') == colon) {
			host = host.substring(0, colon);
		}
		return host.endsWith(".e4mc.link");
	}

	private void start() {
		stopAsked = false;
		attempted = true;
		sawLive = false;
		try {
			session.start();
			if (session.phase() == HostSession.Phase.OPENING) {
				applyFriendsOnly(session.friendsOnly());
			} else if (session.phase() == HostSession.Phase.ENDED) {
				// It couldn't start (not the player's own world, the port, sign-in): the reason shows; the error sound says so.
				com.flintclient.client.control.sound.MenuSounds.outcome(false);
			}
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint host: couldn't start hosting", e);
		}
	}

	private void stop() {
		stopAsked = true;
		try {
			session.stop();
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint host: couldn't stop hosting", e);
		}
	}

	private void copy() {
		if (setupShown()) {
			session.setup();
			return;
		}
		String address = session.address();
		if (address != null) {
			Services.setClipboard(address);
			copiedAt = Clock.millis();
		}
	}

	/** Online Flint friends, or empty without Friends. */
	private List<SocialLink.Friend> flintFriends() {
		FriendsClient client = friends;
		SocialLink.Friends known = client == null ? null : client.friends();
		if (known == null || known.friends() == null) {
			return List.of();
		}
		List<SocialLink.Friend> online = new ArrayList<>();
		for (SocialLink.Friend f : known.friends()) {
			if (!"offline".equals(f.status())) {
				online.add(f);
			}
		}
		return online;
	}

	private Set<String> friendIds() {
		FriendsClient client = friends;
		SocialLink.Friends known = client == null ? null : client.friends();
		Set<String> ids = new HashSet<>();
		if (known != null && known.friends() != null) {
			for (SocialLink.Friend f : known.friends()) {
				ids.add(f.uuid().replace("-", "").toLowerCase(Locale.ROOT));
			}
		}
		return ids;
	}

	private boolean friendsKnown() {
		FriendsClient client = friends;
		return client != null && client.friends() != null && client.friends().friends() != null;
	}

	private void applyFriendsOnly(boolean on) {
		session.friendsOnly(on && friendsKnown(), friendIds());
	}

	/** An invite card (with Join) in the friend's Flint chat and game, through the launcher (hostInvite, invite-message.md). */
	private void invite(SocialLink.Friend friend) {
		String key = friend.uuid();
		if (session.address() == null || invited.contains(key)) {
			return;
		}
		invited.add(key);
		session.invite(List.of(key), false, com.flintclient.client.platform.WorldHost.worldName(), ok -> {
			if (!ok) {
				invited.remove(key);
			}
		});
	}

	/** Whether the one-time e4mc setup is offered (hosting on the home network, and e4mc can be added for friends anywhere). */
	private boolean setupShown() {
		return phase() == HostSession.Phase.LIVE && session.route() == HostSession.Route.LAN && session.setupOffer() != null;
	}

	private void setup() {
		if (setupShown()) {
			session.setup();
		}
	}

	/** The setup's restart, once, on the render thread (Restart now brings the player back to this world). */
	private void restartIfReady() {
		if ("restart".equals(session.setupState())) {
			session.setupRestarting(null);
			com.flintclient.client.module.social.InstantSwap.restart(session::setupRestarting);
		}
	}

	/** Invites every online Flint friend not invited yet. */
	private void inviteAll() {
		for (SocialLink.Friend f : flintFriends()) {
			if (!invited.contains(f.uuid())) {
				invite(f);
			}
		}
	}

	/** Whether Copy reads "Copied" now: for two seconds after a press (never before the first). */
	static boolean justCopied(long copiedAt, long now) {
		return copiedAt >= 0 && now - copiedAt < 2000;
	}

	private static String ago(long since) {
		long minutes = Math.max(0, (System.currentTimeMillis() - since) / 60000);
		return minutes < 1 ? "just now" : minutes == 1 ? "1 min" : minutes < 60 ? minutes + " min" : minutes / 60 + " hr " + minutes % 60 + " min";
	}

	/** Shows a block when any of its parts shows (an empty block takes no gap in the body). */
	private static void block(Column column) {
		boolean any = false;
		for (int i = 0; i < column.childCount(); i++) {
			any |= column.child(i).visible();
		}
		column.setVisible(any);
	}

	// ---------- the card's parts ----------

	/** An icon beside text that wraps (never cut short): facts, status and problem lines. Empty text hides it. */
	private static final class IconLine extends Node {
		private final FontFace face;
		private final Wrap wrap;
		private DsIcon icon;
		private DsInk ink;
		private DsInk iconInk;

		IconLine(FontFace face, DsIcon icon, DsInk ink) {
			this.face = face;
			this.wrap = new Wrap(face, "");
			this.icon = icon;
			this.ink = ink;
			this.iconInk = ink;
			setVisible(false);
		}

		IconLine set(DsIcon icon, String text, DsInk ink, DsInk iconInk) {
			this.icon = icon;
			this.ink = ink;
			this.iconInk = iconInk;
			if (!text.equals(wrap.text())) {
				wrap.set(text);
				invalidate();
			}
			setVisible(!text.isEmpty());
			return this;
		}

		IconLine set(DsIcon icon, String text, DsInk ink) {
			return set(icon, text, ink, ink);
		}

		/** Only a warning or error leads with its sign (it says something the words alone don't); every other line is text only. */
		private boolean signed() {
			return icon == DsIcon.ALERT_TRIANGLE || icon == DsIcon.ALERT_CIRCLE;
		}

		private float textX() {
			return signed() ? Ds.ICON_SM + Ds.S12 : 0;
		}

		@Override
		public float prefHeight(float width) {
			return wrap.text().isEmpty() ? 0 : Math.max(DsType.lineHeight(face), wrap.height(measure(), Math.max(1, width - textX())));
		}

		@Override
		protected void paint(Canvas c) {
			float pitch = wrap.lineHeight();
			if (signed()) {
				DsIcons.drawCentered(c, icon, x + Ds.ICON_SM / 2, y + pitch / 2, Ds.ICON_SM, iconInk.argb());
			}
			wrap.paint(c, x + textX(), y, Math.max(1, w - textX()), ink.argb());
		}
	}

	/** A small heading over a section ("Address", "Players · 2"), with an optional control at its right. */
	private static final class Caption extends Node {
		private final TextLine text = DsType.line(DsType.CAPTION, "");
		private @Nullable Node action;

		Caption(String value) {
			text.set(value);
		}

		Caption action(Node node) {
			action = add(node);
			return this;
		}

		void set(String value) {
			text.set(value);
		}

		@Override
		public float prefHeight(float width) {
			return action != null && action.visible() ? Math.max(Ds.H_SM, DsType.lineHeight(DsType.CAPTION)) : DsType.lineHeight(DsType.CAPTION);
		}

		@Override
		protected void layout() {
			if (action != null) {
				float aw = action.prefWidth();
				float ah = action.prefHeight(aw);
				action.setBounds(x + w - aw, y + (h - ah) / 2, aw, ah);
			}
		}

		@Override
		protected void paint(Canvas c) {
			float room = action != null && action.visible() ? action.x() - x - Ds.S12 : w;
			DsPaint.text(c, text, x, y + h / 2, room, DsTheme.TEXT_3);
		}
	}

	/** The address, big, in a recessed well with Copy at its right end. */
	private final class AddressWell extends Node {
		private final TextLine text = DsType.line(DsType.TITLE, "");
		private final DsButton copyButton;
		private boolean copiedShown;

		AddressWell() {
			copyButton = add(new DsButton("Copy", DsButton.Kind.SECONDARY, FlintHostScreen.this::copy).size(DsButton.Size.SM));
			copyButton.name("Copy the address");
		}

		void set(String address, boolean copied) {
			if (!address.equals(text.text())) {
				text.set(address);
			}
			if (copied != copiedShown) {
				copiedShown = copied;
				copyButton.setLabel(copied ? "Copied" : "Copy");
			}
		}

		@Override
		public float prefHeight(float width) {
			// Copy with A's inset above and below it (6 units around a 16 unit button, grown with the ramp), and never shorter
			// than the address's own line with the same inset.
			return Math.max(Ds.H_SM, DsType.lineHeight(DsType.TITLE)) + 2 * INSET_Y;
		}

		@Override
		protected void layout() {
			// At least A's 36 units grown with the type ramp, so Copy -> Copied doesn't jump.
			float bw = Math.max(copyButton.prefWidth(), Ds.S64 + Ds.S32);
			copyButton.setBounds(x + w - INSET_Y - bw, y + (h - Ds.H_SM) / 2, bw, Ds.H_SM);
		}

		@Override
		protected void paint(Canvas c) {
			DsPaint.surface(c, x, y, w, h, Ds.rCard(), DsTheme.WELL, DsTheme.LINE);
			float left = x + INSET_X;
			DsPaint.text(c, text, left, y + h / 2, copyButton.x() - left - Ds.S12, DsTheme.TEXT);
		}
	}

	/** What to know before hosting, as one quiet paragraph (information, not settings: no rows, no borders). */
	private static final String ABOUT = "Any Minecraft client works, no mods needed. Players need a Microsoft account. "
		+ "Your world stays open only while you play: it closes when you stop, leave this world or quit.";

	/** Friends only, the one setting here: its row with the switch, in a card. */
	private final class Facts extends Node {
		private final TextLine friendsLabel = DsType.line(DsType.LABEL, "Friends only");
		private final Wrap friendsNote = new Wrap(DsType.BODY, "");
		private final DsToggle toggle;

		Facts() {
			toggle = add(new DsToggle(session.friendsOnly(), FlintHostScreen.this::applyFriendsOnly));
			toggle.name("Friends only");
		}

		void refresh(boolean known) {
			toggle.setOn(session.friendsOnly());
			String note = known ? "Only your Flint friends can join. Anyone else is sent away." : "Sign in to Flint Friends in the Flint app to use this.";
			if (!note.equals(friendsNote.text())) {
				friendsNote.set(note);
				invalidate();
			}
			if (known) {
				toggle.setEnabled(true);
			} else {
				toggle.setDisabled("Sign in to Flint Friends in the Flint app to use this.");
			}
		}

		private float textW(float width) {
			return Math.max(1, width - 2 * INSET_X - DsToggle.TRACK_W - Ds.S16);
		}

		private float friendsH(float width) {
			return DsType.lineHeight(DsType.LABEL) + friendsNote.height(measure(), textW(width));
		}

		@Override
		public float prefHeight(float width) {
			return friendsH(width) + 2 * INSET_Y;
		}

		@Override
		protected void layout() {
			float fh = friendsH(w) + 2 * INSET_Y;
			toggle.setBounds(x + w - INSET_X - DsToggle.TRACK_W, y + (fh - DsToggle.TRACK_H) / 2, DsToggle.TRACK_W, DsToggle.TRACK_H);
		}

		@Override
		protected void paint(Canvas c) {
			DsPaint.surface(c, x, y, w, h, Ds.rCard(), DsTheme.SURFACE_2, DsTheme.LINE);
			float top = y + INSET_Y;
			float lh = DsType.lineHeight(DsType.LABEL);
			DsPaint.text(c, friendsLabel, x + INSET_X, top + lh / 2, textW(w), toggle.enabled() ? DsTheme.TEXT : DsTheme.TEXT_3);
			friendsNote.paint(c, x + INSET_X, top + lh, textW(w), DsTheme.TEXT_3);
		}
	}

	/** One player in the world: face, name, when they joined, and Remove (sends them away). */
	private final class GuestRow extends Node {
		private final String id;
		private final TextLine name = DsType.line(DsType.LABEL, "");
		private final TextLine when = DsType.line(DsType.BODY, "");
		private final DsButton remove;

		GuestRow(HostSession.Guest guest) {
			this.id = guest.id();
			name.set(guest.name());
			String target = guest.id();
			remove = add(new DsButton("Remove", DsButton.Kind.GHOST, () -> session.kick(target)).size(DsButton.Size.SM));
			remove.name("Remove " + guest.name() + " from this world");
		}

		void refresh(HostSession.Guest guest) {
			String ago = ago(guest.joinedAt());
			String text = "Joined " + ago + (ago.equals("just now") ? "" : " ago");
			if (!text.equals(when.text())) {
				when.set(text);
			}
		}

		@Override
		public float prefHeight(float width) {
			return personRowH();
		}

		@Override
		protected void layout() {
			float bw = remove.prefWidth();
			remove.setBounds(x + w - bw, y + (h - Ds.H_SM) / 2, bw, Ds.H_SM);
		}

		@Override
		protected void paint(Canvas c) {
			float face = Ds.S32;
			DsAvatar.paintFace(c, id, false, x, y + (h - face) / 2, face);
			float tx = x + face + Ds.S12;
			float room = remove.x() - tx - Ds.S12;
			float lh = DsType.lineHeight(DsType.LABEL);
			float bh = DsType.lineHeight(DsType.BODY);
			float top = y + (h - lh - bh) / 2;
			DsPaint.text(c, name, tx, top + lh / 2, room, DsTheme.TEXT);
			DsPaint.text(c, when, tx, top + lh + bh / 2, room, DsTheme.TEXT_3);
		}
	}

	/** One online Flint friend to invite: face, name, status, and Invite (Invited once sent). */
	private final class InviteRow extends Node {
		private final SocialLink.Friend friend;
		private final TextLine name = DsType.line(DsType.LABEL, "");
		private final TextLine line = DsType.line(DsType.BODY, "");
		private final DsButton invite;
		private boolean sentShown;

		InviteRow(SocialLink.Friend friend) {
			this.friend = friend;
			name.set(friend.name());
			line.set(friend.inGame() ? "In game" : "busy".equals(friend.status()) ? "Busy" : "away".equals(friend.status()) ? "Away" : "Online");
			invite = add(new DsButton("Invite", DsButton.Kind.SECONDARY, () -> invite(friend)).size(DsButton.Size.SM));
			invite.name("Invite " + friend.name());
		}

		void refresh() {
			boolean sent = invited.contains(friend.uuid());
			if (sent != sentShown) {
				sentShown = sent;
				invite.setLabel(sent ? "Invited" : "Invite");
			}
			if (sent) {
				invite.setDisabled("Invite sent to " + friend.name());
			} else {
				invite.setEnabled(true);
			}
		}

		@Override
		public float prefHeight(float width) {
			return personRowH();
		}

		@Override
		protected void layout() {
			// At least A's 44 units grown with the type ramp, so Invite -> Invited doesn't jump.
			float bw = Math.max(invite.prefWidth(), Ds.S64 + Ds.S48);
			invite.setBounds(x + w - bw, y + (h - Ds.H_SM) / 2, bw, Ds.H_SM);
		}

		@Override
		protected void paint(Canvas c) {
			float face = Ds.S32;
			DsAvatar.paintFace(c, friend.uuid(), false, x, y + (h - face) / 2, face);
			float tx = x + face + Ds.S12;
			float room = invite.x() - tx - Ds.S12;
			float lh = DsType.lineHeight(DsType.LABEL);
			float bh = DsType.lineHeight(DsType.BODY);
			float top = y + (h - lh - bh) / 2;
			DsPaint.text(c, name, tx, top + lh / 2, room, DsTheme.TEXT);
			DsPaint.text(c, line, tx, top + lh + bh / 2, room, DsTheme.TEXT_3);
		}
	}

	/**
	 * The card: a header (the world-share mark, the title over the session's status line, a Live, Starting or LAN only badge,
	 * Close), the body for the phase (scrolling inside the card when the window is short), and the footer's two buttons (one
	 * primary per view: Start hosting, Stop hosting or Try again).
	 */
	private final class Panel extends Node {
		private final TextLine title = DsType.line(DsType.TITLE, "Host with friends");
		private final TextLine subtitle = DsType.line(DsType.BODY, "");
		private final DsBadge badge;
		private final DsIconButton close;
		private final Column body = new Column(Ds.S24);
		private final DsScroll scroll;
		// What happens now: the lead, the state line (status, or the reason hosting ended), one more detail.
		private final Column head = new Column(Ds.S8);
		private final DsLabel lead = new DsLabel(DsType.LABEL, "", DsInk.TEXT);
		private final IconLine state = new IconLine(DsType.BODY, DsIcon.HOURGLASS, DsInk.TEXT_2);
		private final IconLine detail = new IconLine(DsType.BODY, DsIcon.INFO_CIRCLE, DsInk.TEXT_3);
		/** Before hosting: what to know, one quiet paragraph under the lead. */
		private final IconLine about = new IconLine(DsType.BODY, DsIcon.INFO_CIRCLE, DsInk.TEXT_2);
		// The address and what to know about it.
		private final Column addressBlock = new Column(Ds.S8);
		private final Caption addressCaption = new Caption("Address");
		private final AddressWell well;
		private final IconLine reachLine = new IconLine(DsType.BODY, DsIcon.INFO_CIRCLE, DsInk.TEXT_3);
		private final IconLine howLine = new IconLine(DsType.BODY, DsIcon.SERVER, DsInk.TEXT_2);
		private final IconLine extraLine = new IconLine(DsType.BODY, DsIcon.INFO_CIRCLE, DsInk.TEXT_3);
		private final IconLine clockLine = new IconLine(DsType.BODY, DsIcon.CLOCK, DsInk.TEXT_3);
		// Who has joined.
		private final Column playersBlock = new Column(Ds.S8);
		private final Caption playersCaption = new Caption("Players");
		private final Column players = new Column(Ds.S8);
		private final DsLabel nobody = new DsLabel(DsType.BODY, "No one has joined yet.", DsInk.TEXT_3);
		private final Facts facts;
		// Invites.
		private final Column inviteBlock = new Column(Ds.S8);
		private final Caption inviteCaption = new Caption("Invite Flint friends");
		private final DsButton inviteAll;
		private final Column invites = new Column(Ds.S8);
		private final DsLabel inviteNote = new DsLabel(DsType.BODY, "", DsInk.TEXT_3);
		private final DsLabel credit = new DsLabel(DsType.CAPTION, "Address by e4mc (MIT licence)", DsInk.TEXT_3);
		private final DsButton setupButton = new DsButton("Host for friends anywhere", DsButton.Kind.SECONDARY, FlintHostScreen.this::setup)
			.size(DsButton.Size.SM);
		private final DsButton secondary;
		private final DsButton primary;
		// What the rows were last made for (made again only when who is listed changes).
		private String guestKey = "";
		private String inviteKey = "";
		// Where the card sits, as laid out.
		private float cx;
		private float cy;
		private float cw;
		private float ch;
		/** The header: the title over the status line, exactly (the face mark is as tall; Close and the badge centre in it). */
		private final float headH = Math.max(Ds.S48, DsType.lineHeight(DsType.TITLE) + DsType.lineHeight(DsType.BODY));

		Panel() {
			badge = add(new DsBadge("Live", DsBadge.Kind.SUCCESS));
			close = add(new DsIconButton(DsIcon.X, "Close", FlintHostScreen.this::closeRequested));
			well = new AddressWell();
			facts = new Facts();
			inviteAll = new DsButton("Invite all", DsButton.Kind.GHOST, FlintHostScreen.this::inviteAll).size(DsButton.Size.SM);
			inviteAll.name("Invite all online Flint friends");
			inviteCaption.action(inviteAll);
			lead.wrap(true);
			nobody.wrap(true);
			inviteNote.wrap(true);
			credit.wrap(true);
			head.add(lead);
			head.add(state);
			head.add(detail);
			head.add(about);
			addressBlock.add(addressCaption);
			addressBlock.add(well);
			addressBlock.add(reachLine);
			addressBlock.add(howLine);
			addressBlock.add(extraLine);
			addressBlock.add(setupButton);
			addressBlock.add(clockLine);
			playersBlock.add(playersCaption);
			playersBlock.add(players);
			playersBlock.add(nobody);
			inviteBlock.add(inviteCaption);
			inviteBlock.add(invites);
			inviteBlock.add(inviteNote);
			body.add(head);
			body.add(addressBlock);
			body.add(playersBlock);
			body.add(facts);
			body.add(inviteBlock);
			body.add(credit);
			scroll = add(new DsScroll(body));
			secondary = add(new DsButton("Cancel", DsButton.Kind.GHOST, FlintHostScreen.this::closeRequested));
			primary = add(new DsButton("Start hosting", DsButton.Kind.PRIMARY, this::primary));
			// Named as they read, so screen readers and the QA tours find them (the main button's name follows its words).
			secondary.name("Cancel");
			primary.name("Start hosting");
		}

		private void primary() {
			switch (phase()) {
				case IDLE, ENDED -> start();
				case OPENING, LIVE -> stop();
			}
		}

		/** The main button's words and kind (text only: owner rule, no decorative icons). */
		private void primaryLook(String label, DsButton.Kind kind) {
			primary.setLabel(label);
			primary.name(label);
			primary.setKind(kind);
		}

		/** Each tick: the words and which parts show follow the session; rows are made again only when who is listed changes. */
		void refresh() {
			HostSession.Phase p = phase();
			if (heard != null && p != heard) {
				// The world went live: confirm. Opening ended without Stop: it failed, the error sound.
				if (p == HostSession.Phase.LIVE && heard == HostSession.Phase.OPENING) {
					com.flintclient.client.control.sound.MenuSounds.outcome(true);
				} else if (p == HostSession.Phase.ENDED && heard == HostSession.Phase.OPENING && !stopAsked) {
					com.flintclient.client.control.sound.MenuSounds.outcome(false);
				}
			}
			heard = p;
			if (p == HostSession.Phase.OPENING) {
				attempted = true;
			} else if (p == HostSession.Phase.LIVE) {
				sawLive = true;
			}
			boolean live = p == HostSession.Phase.LIVE;
			boolean lan = live && lanOnly();
			boolean known = friendsKnown();
			String address = live ? session.address() : null;
			boolean error = p == HostSession.Phase.ENDED && attempted && !stopAsked;

			// Header.
			String sub = switch (p) {
				case IDLE -> "Play this world together";
				case ENDED -> "Not hosting";
				default -> session.status();
			};
			if (!sub.equals(subtitle.text())) {
				subtitle.set(sub);
			}
			badge.setVisible(p == HostSession.Phase.OPENING || live);
			if (p == HostSession.Phase.OPENING) {
				badge.setText("Starting");
				badge.setKind(DsBadge.Kind.NEUTRAL);
			} else if (lan) {
				badge.setText("LAN only");
				badge.setKind(DsBadge.Kind.NEUTRAL);
			} else {
				badge.setText("Live");
				badge.setKind(DsBadge.Kind.SUCCESS);
			}

			// What happens now.
			switch (p) {
				case IDLE -> {
					// Only promise friends anywhere where the setup can happen (HostSession.askSetup's conditions): not on 1.8.9,
					// and only with the Flint app behind this game.
					boolean anywhere = !com.flintclient.client.platform.MenuHost.minecraftVersion().startsWith("1.8")
						&& com.flintclient.client.module.account.LauncherLink.get() != null;
					lead.setText(com.flintclient.client.host.E4mc.available() ? "Friends anywhere join with an address, or from your invite."
						: anywhere ? "Friends on your network can join. Once you start, friends anywhere can join as well."
						: "Friends on your home network can join.");
					state.set(DsIcon.HOURGLASS, "", DsInk.TEXT_2);
					detail.set(DsIcon.INFO_CIRCLE, "", DsInk.TEXT_3);
				}
				case OPENING -> {
					lead.setText("");
					state.set(DsIcon.HOURGLASS, session.status(), DsInk.TEXT, DsInk.TEXT_3);
					detail.set(DsIcon.INFO_CIRCLE, com.flintclient.client.host.E4mc.available() ? "Getting your address from e4mc… This takes a few seconds."
						: "This takes a few seconds.", DsInk.TEXT_3);
				}
				case LIVE -> {
					// The header's line under the title already says who can join (and the LAN only badge): no second line saying it.
					lead.setText("");
					state.set(DsIcon.HOURGLASS, "", DsInk.TEXT_2);
					detail.set(DsIcon.INFO_CIRCLE, "", DsInk.TEXT_3);
				}
				case ENDED -> {
					String why = session.ended();
					lead.setText(error ? (sawLive ? "Hosting stopped" : "Couldn't start hosting") : "Hosting ended");
					state.set(error ? DsIcon.ALERT_TRIANGLE : DsIcon.CIRCLE_CHECK, why != null ? why : error ? "" : "Nothing is shared any more.",
						DsInk.TEXT_2, error ? DsInk.WARNING : DsInk.TEXT_3);
					String how = session.method();
					detail.set(DsIcon.INFO_CIRCLE, how != null && !how.equals("IPv6") ? "The port Flint opened on your router (" + how + ") is closed again." : "",
						DsInk.TEXT_3);
				}
			}
			about.set(DsIcon.INFO_CIRCLE, p == HostSession.Phase.IDLE ? ABOUT : "", DsInk.TEXT_2);
			lead.setVisible(!lead.text().isEmpty());
			block(head);

			// The address.
			boolean hasAddress = address != null;
			addressCaption.setVisible(hasAddress);
			addressCaption.set(lan ? "Address on your network" : "Address");
			well.setVisible(hasAddress);
			if (hasAddress) {
				well.set(address, justCopied(copiedAt, Clock.millis()));
			}
			if (live) {
				liveNotes(lan);
			} else {
				reachLine.set(DsIcon.INFO_CIRCLE, "", DsInk.TEXT_3);
				howLine.set(DsIcon.SERVER, "", DsInk.TEXT_2);
				extraLine.set(DsIcon.INFO_CIRCLE, "", DsInk.TEXT_3);
				clockLine.set(DsIcon.CLOCK, "", DsInk.TEXT_3);
			}
			block(addressBlock);

			// Who has joined.
			List<HostSession.Guest> guests = live ? session.guests() : List.of();
			playersCaption.setVisible(live);
			playersCaption.set(guests.isEmpty() ? "Players" : "Players · " + guests.size());
			nobody.setVisible(live && guests.isEmpty());
			players.setVisible(live && !guests.isEmpty());
			syncGuests(guests);
			block(playersBlock);

			// Friends only (before hosting and while hosting).
			facts.setVisible(p == HostSession.Phase.IDLE || live);
			facts.refresh(known);

			// Invites: over the internet only (a home network address is no use to a friend elsewhere).
			restartIfReady();
			boolean inviting = live && session.route() == HostSession.Route.E4MC && hasAddress;
			setupButton.setVisible(setupShown());
			if (setupShown()) {
				String st = session.setupState();
				setupButton.setLabel("installing".equals(st) ? "Adding e4mc…" : "restart".equals(st) || "restarting".equals(st) ? "Restarting…"
					: "".equals(session.setupOffer()) ? "Restart for internet hosting" : "Host for friends anywhere");
			}
			List<SocialLink.Friend> online = inviting && known ? flintFriends() : List.of();
			inviteCaption.setVisible(inviting);
			invites.setVisible(inviting && !online.isEmpty());
			syncInvites(online);
			boolean anyLeft = false;
			for (SocialLink.Friend f : online) {
				anyLeft |= !invited.contains(f.uuid());
			}
			inviteAll.setVisible(online.size() > 1);
			if (anyLeft) {
				inviteAll.setEnabled(true);
			} else {
				inviteAll.setDisabled("Everyone online is invited");
			}
			String note = !inviting ? "" : !known ? "Sign in to Flint Friends in the Flint app to invite your Flint friends."
				: online.isEmpty() ? "None of your Flint friends are online right now. Friends can also paste the address themselves." : "";
			inviteNote.setText(note);
			inviteNote.setVisible(!note.isEmpty());
			block(inviteBlock);
			credit.setVisible(live && !lan && e4mc(address));
			if (!HostSession.credit().equals(credit.text())) {
				credit.setText(HostSession.credit());
			}

			// Footer: one primary action.
			if (p == HostSession.Phase.OPENING || live) {
				primaryLook("Stop hosting", DsButton.Kind.DANGER);
				secondary.setLabel("Done");
			} else if (p == HostSession.Phase.ENDED) {
				primaryLook(error ? "Try again" : "Host again", DsButton.Kind.PRIMARY);
				secondary.setLabel("Close");
			} else {
				primaryLook("Start hosting", DsButton.Kind.PRIMARY);
				secondary.setLabel("Cancel");
			}
		}

		/** Hosting's lines: whether the internet can reach it (the session's check, or its own problem), how friends use it, more. */
		private void liveNotes(boolean lan) {
			String problem = session.problem();
			HostSession.Reach reach = session.reach();
			String method = session.method();
			String how = method == null || method.equals("IPv6") ? "" : "Opened on your router by " + method + ". ";
			String setupWords = session.setupState();
			String offer = session.setupOffer();
			if (lan && offer != null) {
				String line = "installing".equals(setupWords) ? "Adding " + (offer.isEmpty() ? "e4mc" : offer) + "…"
					: "restart".equals(setupWords) || "restarting".equals(setupWords) ? "Restarting Minecraft with e4mc, back in this world…"
					: !setupWords.isEmpty() ? setupWords
					: offer.isEmpty() ? "e4mc is in this profile: restart Minecraft to host for friends anywhere."
					: "For friends anywhere, Flint adds " + offer + " (one time) and restarts Minecraft back here.";
				reachLine.set(DsIcon.WORLD, line, DsInk.TEXT_2);
			} else if (session.route() == HostSession.Route.E4MC && problem == null) {
				reachLine.set(DsIcon.SHIELD_CHECK, "Through e4mc's relay: your home address stays private.", DsInk.TEXT_2);
			} else if (problem != null) {
				reachLine.set(DsIcon.ALERT_TRIANGLE, problem, DsInk.TEXT_2, DsInk.WARNING);
			} else if (reach == HostSession.Reach.OPEN && session.reachFromInternet()) {
				reachLine.set(DsIcon.CIRCLE_CHECK, "Checked from the internet: friends can join.", DsInk.SUCCESS);
			} else if (reach == HostSession.Reach.CHECKING) {
				reachLine.set(DsIcon.HOURGLASS, how + "Checking it from the internet…", DsInk.TEXT_3);
			} else if (session.checkUnavailable() && reach != HostSession.Reach.OPEN) {
				// Flint's check service didn't answer (not deployed, offline, blocked): hosting goes on, and it says so plainly.
				reachLine.set(DsIcon.INFO_CIRCLE, how + "Flint couldn't check it from the internet.", DsInk.TEXT_3);
			} else {
				reachLine.set(DsIcon.INFO_CIRCLE, how.trim(), DsInk.TEXT_3);
			}
			howLine.set(DsIcon.SERVER, lan ? "They find it in Multiplayer's LAN list, or paste it in Direct Connection."
				: session.route() == HostSession.Route.E4MC ? "Friends paste it in Multiplayer > Direct Connection, or press Join on your invite."
				: "Friends paste it in Multiplayer > Direct Connection.", DsInk.TEXT_2, DsInk.TEXT_3);
			String extra = "";
			if (session.route() == HostSession.Route.E4MC) {
				extra = session.localAddress() == null ? "" : "On your own Wi-Fi: " + session.localAddress();
			} else if (session.alternate() != null) {
				extra = "Also works over IPv6: " + session.alternate();
			} else if (session.voice()) {
				extra = "Simple Voice Chat's port is open too.";
			} else if (!lan && !e4mc(session.address())) {
				extra = "On your own Wi-Fi, friends find it in Multiplayer's LAN list.";
			}
			extraLine.set(DsIcon.INFO_CIRCLE, extra, DsInk.TEXT_3);
			clockLine.set(DsIcon.CLOCK, "Online only while you play · hosting for " + ago(session.startedAt()), DsInk.TEXT_3);
		}

		private void syncGuests(List<HostSession.Guest> guests) {
			StringBuilder key = new StringBuilder();
			for (HostSession.Guest g : guests) {
				key.append(g.id()).append(';');
			}
			String now = key.toString();
			if (!now.equals(guestKey)) {
				guestKey = now;
				players.clearChildren();
				for (HostSession.Guest g : guests) {
					players.add(new GuestRow(g));
				}
				invalidate();
			}
			for (int i = 0; i < players.childCount() && i < guests.size(); i++) {
				((GuestRow) players.child(i)).refresh(guests.get(i));
			}
		}

		private void syncInvites(List<SocialLink.Friend> online) {
			StringBuilder key = new StringBuilder();
			for (SocialLink.Friend f : online) {
				key.append(f.uuid()).append(f.name()).append(f.status()).append(f.inGame()).append(';');
			}
			String now = key.toString();
			if (!now.equals(inviteKey)) {
				inviteKey = now;
				invites.clearChildren();
				for (SocialLink.Friend f : online) {
					invites.add(new InviteRow(f));
				}
				invalidate();
			}
			for (int i = 0; i < invites.childCount(); i++) {
				((InviteRow) invites.child(i)).refresh();
			}
		}

		@Override
		protected void layout() {
			float margin = Ds.S24;
			cw = Math.min(CARD_W, w - 2 * margin);
			float inner = cw - 2 * PAD;
			float footH = Ds.H_MD;
			float bodyWant = body.prefHeight(inner);
			float chrome = PAD + headH + Ds.S24 + Ds.S24 + footH + PAD;
			float bodyH = Math.max(Ds.S48, Math.min(bodyWant, h - 2 * margin - chrome));
			ch = chrome + bodyH;
			cx = x + (w - cw) / 2;
			cy = y + Math.max(margin, (h - ch) / 2);
			float left = cx + PAD;
			float closeS = Ds.H_MD; // the same close button as a sheet's
			close.setBounds(cx + cw - PAD - closeS + Ds.S8, cy + PAD + (headH - closeS) / 2, closeS, closeS);
			float bw = badge.prefWidth();
			badge.setBounds(close.x() - Ds.S12 - bw, cy + PAD + (headH - DsBadge.HEIGHT) / 2, bw, DsBadge.HEIGHT);
			// The view is the body's column plus the scroll gutter, which sits in the card's right padding (PAD is wider than
			// GUTTER): the body lines up with the header and footer whether or not it scrolls.
			scroll.setBounds(left, cy + PAD + headH + Ds.S24, inner + Math.min(ScrollView.GUTTER, PAD), bodyH);
			float fy = cy + ch - PAD - footH;
			float pw = Math.max(primary.prefWidth(), Ds.S64 + Ds.S48);
			primary.setBounds(cx + cw - PAD - pw, fy, pw, footH);
			float sw = Math.max(secondary.prefWidth(), Ds.S64);
			secondary.setBounds(primary.x() - Ds.S12 - sw, fy, sw, footH);
		}

		@Override
		protected void paint(Canvas c) {
			DsPaint.elevation(c, cx, cy, cw, ch, Ds.rPanel(), 3);
			DsPaint.surface(c, cx, cy, cw, ch, Ds.rPanel(), DsTheme.SURFACE_1, DsTheme.LINE);
			float left = cx + PAD;
			float top = cy + PAD;
			// Words only: no picture (the player's own face isn't the world; Live or LAN only says who can join, in the badge).
			float tx = left;
			float room = (badge.visible() ? badge.x() : close.x()) - Ds.S12 - tx;
			float th = DsType.lineHeight(DsType.TITLE);
			float sh = DsType.lineHeight(DsType.BODY);
			float ty = top + (headH - th - sh) / 2;
			DsPaint.text(c, title, tx, ty + th / 2, room, DsTheme.TEXT);
			DsPaint.text(c, subtitle, tx, ty + th + sh / 2, room, DsTheme.TEXT_3);
			DsPaint.divider(c, cx, top + headH + Ds.S12, cw, DsTheme.LINE);
		}
	}

	/** For other code that wants to know whether a screen object is this window. */
	public static boolean is(@Nullable Object screen) {
		return screen instanceof FlintHostScreen;
	}
}
