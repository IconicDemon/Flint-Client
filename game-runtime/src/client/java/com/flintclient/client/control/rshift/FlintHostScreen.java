package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.d;
import static com.flintclient.client.control.rshift.MenuStyle.r;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.rshift.MenuStyle.Label;
import com.flintclient.client.control.rshift.MenuStyle.Type;
import com.flintclient.client.host.HostSession;
import com.flintclient.client.module.social.FriendsClient;
import com.flintclient.client.module.social.SocialLink;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.Faces;
import com.flintclient.client.platform.Services;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.FontFace;
import com.flintclient.client.render.Palette;
import com.flintclient.client.render.PixelFace;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.Motion;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Wrap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Host with friends, from the pause screen: one click opens the player's own world to friends over the internet
 * ({@link HostSession}), with the address to copy (friends paste it into Multiplayer, from any client), who has joined (and a way
 * to send someone away), Friends only, an invite to a Flint friend, and Stop. It says plainly that the world is online only while
 * the host plays. A small window over the game, in the pause screen's look; same window on every Minecraft line.
 */
public final class FlintHostScreen extends KitScreen {
	private static final long CLOSE_TIMEOUT_MILLIS = 400;
	private static final int ROWS = 3;
	private static final int INVITES = 3;

	private final @Nullable Object parent;
	private final MenuMotion motion = new MenuMotion();
	private final HostSession session = HostSession.get();
	private @Nullable Panel panel;
	private boolean closing;
	private boolean framed;
	private long closingSince;
	/** When Copy was last pressed ({@link Clock#millis}); -1 before the first press. */
	private long copiedAt = -1;
	/** The window's interface scale (window pixels per layout unit), as {@link #computeUiScale} chose it. */
	private int uiScale = 1;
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
	protected int computeUiScale(int windowW, int windowH) {
		uiScale = MenuStyle.apply(windowW, windowH);
		return uiScale;
	}

	@Override
	protected int minecraftFontScale() {
		return MenuStyle.pixelScale();
	}

	@Override
	protected TooltipLook tooltipLook() {
		return MenuStyle.tooltipLook();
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
		motion.open();
	}

	@Override
	protected void update() {
		if (closing && Clock.millis() - closingSince > CLOSE_TIMEOUT_MILLIS) {
			finish();
		}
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
		if (!closing) {
			closing = true;
			closingSince = Clock.millis();
			motion.close();
		}
	}

	@Override
	protected void onEscape() {
		closeRequested();
	}

	@Override
	protected boolean acceptsInput() {
		return motion.opening();
	}

	private void finish() {
		closing = false;
		if (hostIsShown()) {
			hostShow(parent);
		}
	}

	@Override
	protected void paintBackdrop(Canvas c) {
		boolean first = !framed;
		framed = true;
		MenuStyle.applyTheme(ControlState.settings().menuTheme());
		if (motion.advance(first ? 0 : Motion.frameSeconds())) {
			finish();
		}
		float shown = motion.shown();
		setOpacity(shown);
		setContentShift(motion.offset(r(12), r(6)));
		setContentZoom(motion.zoom(0.97F, 0.985F));
		if (!hostInWorld()) {
			hostPaintMenuBackdrop(c);
			c.frame().nextLayer();
		}
		float before = c.opacity();
		c.setOpacity(before * shown * 0.7F);
		c.fill(0, 0, c.px(hostGuiWidth()), c.px(hostGuiHeight()), MenuStyle.scrim(hostInWorld()));
		c.setOpacity(before);
	}

	// ---------- the session's state, as the window shows it ----------

	/** The phase for this world: a session that ended in another world reads as not hosting. */
	private HostSession.Phase phase() {
		HostSession.Phase p = session.phase();
		return p != HostSession.Phase.IDLE && !session.forThisWorld() ? HostSession.Phase.IDLE : p;
	}

	private void start() {
		try {
			session.start();
			if (session.phase() == HostSession.Phase.OPENING) {
				applyFriendsOnly(session.friendsOnly());
			}
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint host: couldn't start hosting", e);
		}
	}

	private void stop() {
		try {
			session.stop();
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint host: couldn't stop hosting", e);
		}
	}

	private void copy() {
		String address = session.address();
		if (address != null) {
			Services.setClipboard(address);
			copiedAt = Clock.millis();
		}
	}

	/** Online Flint friends (and the rest after them), or empty without Friends. */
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

	private void invite(SocialLink.Friend friend) {
		FriendsClient client = friends;
		SocialLink link = SocialLink.get();
		String address = session.address();
		String who = client == null ? null : client.playing();
		if (client == null || link == null || who == null || address == null) {
			return;
		}
		String body = "I'm hosting my Minecraft world. Join from Multiplayer > Direct Connection: " + address
			+ " (it's online while I'm playing)";
		String id = UUID.randomUUID().toString();
		String key = friend.uuid();
		invited.add(key);
		client.run(() -> link.send(who, friend.uuid(), body, false, id), sent -> FlintLog.LOGGER.info("Flint host: invite sent to a friend"),
			code -> {
				invited.remove(key);
				FlintLog.LOGGER.info("Flint host: invite not sent ({})", code);
			});
	}

	/** Whether Copy reads "Copied" now: for two seconds after a press (never before the first). */
	static boolean justCopied(long copiedAt, long now) {
		return copiedAt >= 0 && now - copiedAt < 2000;
	}

	private static String ago(long since) {
		long minutes = Math.max(0, (System.currentTimeMillis() - since) / 60000);
		return minutes < 1 ? "just now" : minutes == 1 ? "1 min" : minutes < 60 ? minutes + " min" : minutes / 60 + " h " + minutes % 60 + " min";
	}

	// ---------- the window ----------

	/**
	 * One line's pitch in layout units for {@code face}: about 1.45 × its em. Minecraft's font is drawn at a whole pixel scale
	 * whatever the layout's ({@link #uiScale} pixels per unit), so its em in units comes from the scale it is drawn at; Flint's
	 * typeface is sized in units already.
	 */
	private float pitchOf(FontFace face) {
		int s = Math.max(1, uiScale);
		float em = face.minecraft() ? PixelFace.fixed(1).size() * face.drawScale(s) / s : face.size();
		return em * 1.45F;
	}

	/** {@link #pitchOf} for type {@code t}. */
	private float pitch(Type t) {
		return pitchOf(t.face());
	}

	/**
	 * Text that wraps to the window's width instead of being cut short (three lines at most are laid out); a new line count lays
	 * the window out again. Its lines are drawn at {@link #pitchOf}'s pitch.
	 */
	private final class Para {
		private final Type type;
		private final Runnable relayout;
		private @Nullable Wrap wrap;
		private String text = "";
		/** Lines as laid out. */
		private int lines = 1;

		Para(Type type, Runnable relayout) {
			this.type = type;
			this.relayout = relayout;
		}

		void set(String value) {
			if (!value.equals(text)) {
				text = value;
				if (wrap != null) {
					wrap.set(value);
				}
			}
		}

		boolean empty() {
			return text.isEmpty();
		}

		private Wrap wrap() {
			FontFace face = type.face();
			Wrap w = wrap;
			if (w == null || w.face() != face) {
				w = new Wrap(face, text);
				wrap = w;
			}
			return w;
		}

		float pitch() {
			return pitchOf(wrap().face());
		}

		/** The height it takes as laid out: none when empty. */
		float height() {
			return text.isEmpty() ? 0 : lines * pitch();
		}

		/** Draws it from {@code y} (its top) wrapped to {@code width}; a new line count asks for a new layout. */
		void paint(Canvas c, float x, float y, float width, int argb) {
			if (text.isEmpty()) {
				return;
			}
			List<TextLine> shown = wrap().lines(c, Math.max(1, Math.round(width * c.scale())));
			int n = Math.max(1, Math.min(3, shown.size()));
			if (n != lines) {
				lines = n;
				relayout.run();
			}
			float step = pitch();
			for (int i = 0; i < shown.size(); i++) {
				TextLine line = shown.get(i);
				c.text(line, c.px(x), c.baselineFor(line, c.px(y + step * i + step / 2)), argb);
			}
		}
	}

	/**
	 * The window: what hosting is and Start, or the address, the players, Friends only, invites and Stop. Its parts are laid out
	 * one under the other from the text's own line pitch (Minecraft's font stays at whole pixel scales, so on a small window it
	 * is larger than the design's spacing): sentences wrap instead of being cut, and a window too small for everything first
	 * tightens the gaps, then shows fewer player rows (the rest as "and N more"), drops the invites, the optional line and
	 * Friends only's note (kept as the switch's tooltip).
	 */
	private final class Panel extends Node {
		private static final float W = 720;
		private static final float PAD = 28;
		/** The tightest the gaps go (a share of the design's) before parts are dropped. */
		private static final float TIGHTEST = 0.4F;
		private final Label title = new Label(Type.PAGE_TITLE, "Host with friends");
		private final Label subtitle = new Label(Type.ROW_NOTE, "");
		private final Para lead = new Para(Type.SENTENCE, this::invalidate);
		/** Idle: three notes. Opening and ended: one. Live: the state of the address, how friends use it, and an optional line. */
		private final Para[] notes = {new Para(Type.ROW_NOTE, this::invalidate), new Para(Type.ROW_NOTE, this::invalidate),
			new Para(Type.ROW_NOTE, this::invalidate)};
		private final Label clock = new Label(Type.ROW_NOTE, "");
		private final Label addressCaption = new Label(Type.CAPTION, "ADDRESS");
		private final Label addressText = new Label(Type.NAME, "");
		private final Label playersCaption = new Label(Type.CAPTION, "PLAYERS");
		private final Label empty = new Label(Type.ROW_NOTE, "No one has joined yet.");
		private final Label more = new Label(Type.ROW_NOTE, "");
		private final Label friendsLabel = new Label(Type.ROW_LABEL, "Friends only");
		private final Label friendsNote = new Label(Type.ROW_NOTE, "");
		private final Label inviteCaption = new Label(Type.CAPTION, "INVITE A FLINT FRIEND");
		private final Label[] guestNames = new Label[ROWS];
		private final Label[] guestTimes = new Label[ROWS];
		private final PageControls.TextButton[] remove = new PageControls.TextButton[ROWS];
		private final PageControls.TextButton[] invites = new PageControls.TextButton[INVITES];
		private final String[] guestIds = new String[ROWS];
		private final SocialLink.Friend[] inviteFriends = new SocialLink.Friend[INVITES];
		private final PageControls.TextButton primary;
		private final PageControls.TextButton secondary;
		private final PageControls.TextButton copy;
		private final PageControls.Switch friendsSwitch;
		private @Nullable String switchTip;
		private float px;
		private float py;
		private float pw;
		private float ph;
		private HostSession.@Nullable Phase laidOut;
		private int laidGuests = -1;
		private int laidTotal = -1;
		private int laidInvites = -1;
		// Where the parts sit, as laid out (layout units).
		private float headCy;
		private float titleCy;
		private float subCy;
		private float leadY;
		private final float[] noteY = new float[3];
		private float captionCy;
		private float boxY;
		private float boxH;
		private float clockCy;
		private float playersCy;
		private float rowsTop;
		private float rowH;
		private float moreCy;
		private float friendsCy;
		private float inviteCy;
		private float inviteTop;
		private float buttonsY;
		/** What fits: player rows shown, the invites, the optional live line, Friends only's note. */
		private int fitRows = 1;
		private boolean fitInvites;
		private boolean fitOptional = true;
		private boolean fitFriendsNote = true;

		Panel() {
			for (int i = 0; i < ROWS; i++) {
				int index = i;
				guestNames[i] = new Label(Type.ROW_LABEL, "");
				guestTimes[i] = new Label(Type.ROW_NOTE, "");
				remove[i] = add(new PageControls.TextButton("Remove", null, PageControls.Look.PLAIN, () -> {
					if (guestIds[index] != null) {
						session.kick(guestIds[index]);
					}
				}));
			}
			for (int i = 0; i < INVITES; i++) {
				int index = i;
				invites[i] = add(new PageControls.TextButton("Invite", Glyph.SHARE, PageControls.Look.PLAIN, () -> {
					if (inviteFriends[index] != null) {
						invite(inviteFriends[index]);
					}
				}));
			}
			copy = add(new PageControls.TextButton("Copy", Glyph.COPY, PageControls.Look.ACCENT, FlintHostScreen.this::copy));
			friendsSwitch = add(new PageControls.Switch(session::friendsOnly, () -> applyFriendsOnly(!session.friendsOnly())));
			friendsSwitch.name("Friends only");
			primary = add(new PageControls.TextButton("Start hosting", Glyph.GLOBE, PageControls.Look.ACCENT, this::primary));
			secondary = add(new PageControls.TextButton("Done", null, PageControls.Look.PLAIN, FlintHostScreen.this::closeRequested));
		}

		private void primary() {
			switch (phase()) {
				case IDLE, ENDED -> start();
				case OPENING, LIVE -> stop();
			}
			com.flintclient.client.ui.kit.Kit.clickSound();
		}

		/** Each frame: the words and which controls show follow the session; laid out again when the shape changes. */
		void refresh() {
			HostSession.Phase p = phase();
			boolean hosting = p == HostSession.Phase.OPENING || p == HostSession.Phase.LIVE;
			List<HostSession.Guest> guests = p == HostSession.Phase.LIVE ? session.guests() : List.of();
			List<SocialLink.Friend> online = p == HostSession.Phase.LIVE && session.route() != HostSession.Route.LAN ? flintFriends() : List.of();
			int shownGuests = Math.min(ROWS, guests.size());
			int shownInvites = Math.min(INVITES, online.size());
			if (p != laidOut || shownGuests != laidGuests || guests.size() != laidTotal || shownInvites != laidInvites) {
				laidOut = p;
				laidGuests = shownGuests;
				laidTotal = guests.size();
				laidInvites = shownInvites;
				invalidate();
			}
			words(primary, hosting ? "Stop hosting" : p == HostSession.Phase.ENDED ? "Host again" : "Start hosting");
			primary.setLook(hosting ? PageControls.Look.DANGER : PageControls.Look.ACCENT);
			words(secondary, p == HostSession.Phase.IDLE ? "Cancel" : "Done");
			copy.setVisible(p == HostSession.Phase.LIVE && session.address() != null);
			words(copy, justCopied(copiedAt, Clock.millis()) ? "Copied" : "Copy");
			boolean canFriends = friendsKnown();
			friendsSwitch.setVisible(p == HostSession.Phase.IDLE || p == HostSession.Phase.LIVE);
			friendsSwitch.setEnabled(canFriends);
			friendsNote.set(canFriends ? "Only your Flint friends can join." : "Sign in to Flint Friends to use this.");
			String tip = canFriends ? "Only your Flint friends can join. Anyone else is sent away."
				: "Sign in to Flint Friends in the Flint app to use this.";
			if (!tip.equals(switchTip)) {
				switchTip = tip;
				friendsSwitch.tooltip(tip);
			}
			for (int i = 0; i < ROWS; i++) {
				boolean show = i < shownGuests;
				remove[i].setVisible(show);
				guestIds[i] = show ? guests.get(i).id() : null;
				if (show) {
					String ago = ago(guests.get(i).joinedAt());
					guestNames[i].set(guests.get(i).name());
					guestTimes[i].set("joined " + ago + (ago.equals("just now") ? "" : " ago"));
				}
			}
			for (int i = 0; i < INVITES; i++) {
				boolean show = i < shownInvites;
				invites[i].setVisible(show);
				inviteFriends[i] = show ? online.get(i) : null;
				if (show) {
					SocialLink.Friend f = online.get(i);
					words(invites[i], invited.contains(f.uuid()) ? "Invited " + f.name() : "Invite " + f.name());
				}
			}
			playersCaption.set(guests.isEmpty() ? "PLAYERS" : "PLAYERS  ·  " + guests.size());
			words(p);
		}

		/** New words for a button only when they change (a change lays the window out again). */
		private static void words(PageControls.TextButton button, String text) {
			if (!text.equals(button.accessibleName())) {
				button.setText(text);
			}
		}

		/** The sentences for phase {@code p} (each set once a frame: an unchanged one keeps its wrapped lines). */
		private void words(HostSession.Phase p) {
			String head = "";
			String[] n = {"", "", ""};
			String time = "";
			switch (p) {
				case IDLE -> {
					subtitle.set("Play this world together over the internet");
					head = "Friends join from Multiplayer with an address.";
					n[0] = "Any Minecraft client works, no mods needed. Only real Microsoft accounts can join.";
					n[1] = "Online only while you play: it closes when you stop, leave this world or quit.";
					n[2] = "Flint asks your router to open a port for it, and closes it again after.";
				}
				case OPENING -> {
					subtitle.set(session.status());
					head = "Opening your world to the internet…";
					n[0] = "This takes a few seconds.";
				}
				case LIVE -> {
					subtitle.set(session.status());
					addressText.set(session.address() == null ? "" : session.address());
					String problem = session.problem();
					HostSession.Reach reach = session.reach();
					String method = session.method();
					String how = method == null || method.equals("IPv6") ? "" : "Opened on your router by " + method + ". ";
					if (problem != null) {
						n[0] = problem;
					} else if (reach == HostSession.Reach.OPEN && session.reachFromInternet()) {
						n[0] = "Checked from the internet: friends can join.";
					} else if (reach == HostSession.Reach.CHECKING) {
						n[0] = how + "Checking it from the internet…";
					} else if (session.checkUnavailable() && reach != HostSession.Reach.OPEN) {
						// Flint's check service didn't answer (not deployed, offline, blocked): hosting goes on, and it says so plainly.
						n[0] = how + "Flint couldn't check it from the internet.";
					} else {
						n[0] = how.trim();
					}
					n[1] = session.route() == HostSession.Route.LAN ? "They find it in Multiplayer's LAN list, or paste it in Direct Connection."
						: "Friends paste it in Multiplayer > Direct Connection.";
					if (session.alternate() != null) {
						n[2] = "Also works over IPv6: " + session.alternate();
					} else if (session.voice()) {
						n[2] = "Simple Voice Chat's port is open too.";
					} else if (session.route() != HostSession.Route.LAN) {
						n[2] = "On your own Wi-Fi, friends find it in Multiplayer's LAN list.";
					}
					time = "Online only while you play · hosting for " + ago(session.startedAt());
				}
				case ENDED -> {
					subtitle.set("Not hosting");
					String why = session.ended();
					head = why == null ? "Hosting ended." : why;
					String how = session.method();
					n[0] = how != null && !how.equals("IPv6") ? "The port Flint opened on your router (" + how + ") is closed again." : "Nothing is left open.";
				}
			}
			lead.set(head);
			for (int i = 0; i < notes.length; i++) {
				notes[i].set(n[i]);
			}
			clock.set(time);
		}

		/**
		 * Places the parts of phase {@code p} one under the other from {@code top}, the gaps {@code g} times the design's, with
		 * {@code rows} player rows, the invites if {@code withInvites}, and the optional parts down to {@code level} (0 all; 1
		 * without live's optional line; 2 also without Friends only's note). Returns the window's height.
		 */
		private float place(HostSession.Phase p, float top, float g, int rows, boolean withInvites, int level) {
			float note = pitch(Type.ROW_NOTE);
			float cap = pitch(Type.CAPTION);
			float label = pitch(Type.ROW_LABEL);
			float y = top + d(PAD);
			// The header: the disc, and the title over one line of state.
			float disc = d(44);
			float tp = pitch(Type.PAGE_TITLE);
			float sep = Math.max(d(24), (tp + note) / 2);
			float headH = Math.max(disc, sep + (tp + note) * 0.4F);
			headCy = y + headH / 2;
			titleCy = headCy - sep / 2;
			subCy = headCy + sep / 2;
			y += headH + d(22) * g;
			fitOptional = level < 1;
			fitFriendsNote = level < 2;
			switch (p) {
				case IDLE -> {
					leadY = y;
					y += lead.height() + d(10) * g;
					for (int i = 0; i < notes.length; i++) {
						noteY[i] = y;
						y += notes[i].height() + d(6) * g;
					}
					y += d(12) * g;
					y = friendsAt(y, label, note);
				}
				case OPENING, ENDED -> {
					leadY = y;
					y += lead.height() + d(6) * g;
					noteY[0] = y;
					y += notes[0].height() + d(10) * g;
				}
				case LIVE -> {
					captionCy = y + cap / 2;
					y += cap + d(6) * g;
					boxY = y;
					boxH = Math.max(d(52), pitch(Type.NAME) + d(14));
					y += boxH + d(12) * g;
					noteY[0] = y;
					y += notes[0].height();
					noteY[1] = y;
					y += notes[1].height();
					noteY[2] = y;
					if (fitOptional) {
						y += notes[2].height();
					}
					clockCy = y + d(4) * g + note / 2;
					y += d(4) * g + note + d(18) * g;
					playersCy = y + cap / 2;
					y += cap + d(6) * g;
					rowH = Math.max(d(44), label + note + d(4));
					rowsTop = y;
					y += Math.max(1, rows) * rowH;
					moreCy = y + note / 2;
					if (laidTotal > Math.max(1, rows)) {
						y += note;
					}
					y += d(12) * g;
					y = friendsAt(y, label, note);
					if (withInvites) {
						y += d(16) * g;
						inviteCy = y + cap / 2;
						y += cap + d(8) * g;
						inviteTop = y;
						y += d(40);
					}
				}
			}
			y += d(20) * g;
			buttonsY = y;
			y += r(PageControls.TextButton.H) + d(PAD);
			return y - top;
		}

		/** Friends only's row from {@code y}: its name over its note (or the name alone), the switch at the right. */
		private float friendsAt(float y, float label, float note) {
			float h = Math.max(r(PageControls.Switch.H), fitFriendsNote ? label + note : label);
			friendsCy = y + h / 2;
			return y + h;
		}

		@Override
		protected void layout() {
			HostSession.Phase p = laidOut == null ? phase() : laidOut;
			float room = MenuStyle.textRoom();
			pw = Math.min(w - d(24), d(W) * Math.min(room, 1.5F));
			float avail = h - d(24);
			int rows = Math.max(0, laidGuests);
			boolean withInvites = laidInvites > 0;
			int level = 0;
			float g = room;
			float need = place(p, 0, g, rows, withInvites, level);
			// Too tall for the window: tighter gaps, then fewer player rows, no invites, no optional line, no Friends only note.
			while (need > avail) {
				float base = place(p, 0, 0, rows, withInvites, level);
				float per = place(p, 0, 1, rows, withInvites, level) - base;
				float fit = per <= 0 ? 0 : (avail - base) / per;
				if (fit >= TIGHTEST) {
					g = Math.min(room, fit);
					need = place(p, 0, g, rows, withInvites, level);
					break;
				}
				if (rows > 1) {
					rows--;
				} else if (withInvites) {
					withInvites = false;
				} else if (level < 2) {
					level++;
				} else {
					g = TIGHTEST;
					need = place(p, 0, g, rows, withInvites, level);
					break;
				}
			}
			fitRows = Math.max(1, rows);
			fitInvites = withInvites;
			ph = Math.min(avail, need);
			px = x + (w - pw) / 2;
			py = y + (h - ph) / 2;
			place(p, py, g, rows, withInvites, level);
			float left = px + d(PAD);
			float inner = pw - 2 * d(PAD);
			float bh = r(PageControls.TextButton.H);
			float primaryW = Math.max(primary.prefWidth(), d(170));
			float secondaryW = Math.max(secondary.prefWidth(), d(120));
			primary.setBounds(px + pw - d(PAD) - primaryW, buttonsY, primaryW, bh);
			secondary.setBounds(primary.x() - d(12) - secondaryW, buttonsY, secondaryW, bh);
			float sw = r(PageControls.Switch.W);
			float sh = r(PageControls.Switch.H);
			if (p == HostSession.Phase.IDLE || p == HostSession.Phase.LIVE) {
				friendsSwitch.setBounds(left + inner - sw, friendsCy - sh / 2, sw, sh);
			} else {
				friendsSwitch.setBounds(0, 0, 0, 0);
			}
			boolean live = p == HostSession.Phase.LIVE;
			float cw = Math.max(copy.prefWidth(), d(110));
			float ch = Math.min(boxH - d(12), d(40));
			copy.setBounds(live ? left + inner - cw - d(6) : 0, live ? boxY + (boxH - ch) / 2 : 0, live ? cw : 0, live ? ch : 0);
			for (int i = 0; i < ROWS; i++) {
				if (live && i < fitRows && i < laidGuests) {
					float rw = Math.max(remove[i].prefWidth(), d(96));
					float rh = Math.min(rowH - d(8), d(36));
					remove[i].setBounds(left + inner - rw, rowsTop + i * rowH + (rowH - rh) / 2, rw, rh);
				} else {
					remove[i].setBounds(0, 0, 0, 0);
				}
			}
			float at = left;
			for (int i = 0; i < INVITES; i++) {
				if (live && fitInvites && i < laidInvites) {
					float iw = Math.min(Math.max(invites[i].prefWidth(), d(120)), (inner - d(20)) / INVITES);
					invites[i].setBounds(at, inviteTop, iw, d(40));
					at += iw + d(10);
				} else {
					invites[i].setBounds(0, 0, 0, 0);
				}
			}
		}

		@Override
		protected void paint(Canvas c) {
			HostSession.Phase p = laidOut == null ? phase() : laidOut;
			MenuStyle.block(c, px, py, pw, ph, MenuStyle.radius(), 0, 0);
			float left = px + d(PAD);
			float inner = pw - 2 * d(PAD);
			// The header: a disc with the globe (green while friends can join), the title and one line of state.
			float disc = d(44);
			boolean open = p == HostSession.Phase.LIVE && session.route() != HostSession.Route.LAN;
			int tone = open ? MenuStyle.SUCCESS_TEXT : MenuStyle.ACCENT;
			MenuStyle.box(c, left, headCy - disc / 2, disc, disc, disc / 2, Palette.withAlpha(tone, 0.16F));
			Glyph.GLOBE.draw(c, left + disc / 2, headCy, d(20), tone);
			float tx = left + disc + d(16);
			MenuStyle.fitted(c, title, tx, titleCy, MenuStyle.WORDMARK, px + pw - d(PAD) - tx);
			MenuStyle.fitted(c, subtitle, tx, subCy, open ? MenuStyle.SUCCESS_TEXT : MenuStyle.NEUTRAL, px + pw - d(PAD) - tx);
			switch (p) {
				case IDLE -> {
					lead.paint(c, left, leadY, inner, MenuStyle.TEXT);
					for (int i = 0; i < notes.length; i++) {
						notes[i].paint(c, left, noteY[i], inner, i == 1 ? MenuStyle.ROW_TEXT : MenuStyle.NEUTRAL);
					}
					friendsRow(c, left, inner);
				}
				case OPENING, ENDED -> {
					Glyph glyph = p == HostSession.Phase.OPENING ? Glyph.HOURGLASS : Glyph.CHECK;
					glyph.draw(c, left + d(9), leadY + lead.pitch() / 2, d(16), MenuStyle.NEUTRAL);
					lead.paint(c, left + d(28), leadY, inner - d(28), MenuStyle.TEXT);
					notes[0].paint(c, left + d(28), noteY[0], inner - d(28), MenuStyle.NEUTRAL);
				}
				case LIVE -> live(c, left, inner);
			}
		}

		private void live(Canvas c, float left, float inner) {
			MenuStyle.text(c, addressCaption, left, captionCy, MenuStyle.NEUTRAL);
			// The address in a field-like box, Copy at its right end.
			MenuStyle.box(c, left, boxY, inner, boxH, MenuStyle.radius(), MenuStyle.FIELD);
			MenuStyle.ring(c, left, boxY, inner, boxH, MenuStyle.radius(), Math.max(1, c.px(d(1))), MenuStyle.FIELD_EDGE);
			float copyLeft = copy.visible() ? copy.x() : left + inner;
			MenuStyle.fitted(c, addressText, left + d(18), boxY + boxH / 2, MenuStyle.TEXT, copyLeft - left - d(30));
			boolean trouble = session.problem() != null;
			boolean checked = !trouble && session.reach() == HostSession.Reach.OPEN && session.reachFromInternet();
			notes[0].paint(c, left, noteY[0], inner, trouble ? MenuStyle.WARN : checked ? MenuStyle.SUCCESS_TEXT : MenuStyle.NEUTRAL);
			notes[1].paint(c, left, noteY[1], inner, MenuStyle.ROW_TEXT);
			if (fitOptional) {
				notes[2].paint(c, left, noteY[2], inner, MenuStyle.NEUTRAL);
			}
			Glyph.CLOCK.draw(c, left + d(7), clockCy, d(13), MenuStyle.NEUTRAL);
			MenuStyle.fitted(c, clock, left + d(22), clockCy, MenuStyle.NEUTRAL, inner - d(22));
			// Who has joined.
			MenuStyle.text(c, playersCaption, left, playersCy, MenuStyle.NEUTRAL);
			int shown = Math.min(fitRows, Math.max(0, laidGuests));
			if (shown == 0) {
				MenuStyle.fitted(c, empty, left, rowsTop + rowH / 2, MenuStyle.NEUTRAL, inner);
			}
			float label = pitch(Type.ROW_LABEL);
			float note = pitch(Type.ROW_NOTE);
			for (int i = 0; i < shown; i++) {
				float cy = rowsTop + i * rowH + rowH / 2;
				// The player's face about as tall as the two lines beside it, in whole 8-pixel steps (crisp).
				int face = Math.max(8, Math.round(c.px(Math.max(d(26), (label + note) * 0.75F)) / 8.0F) * 8);
				if (guestIds[i] != null) {
					Faces.of(c.frame(), guestIds[i], c.px(left), c.px(cy) - face / 2, face);
				}
				float nx = left + face / (float) c.scale() + d(12);
				float pair = cy - (label + note) / 2;
				MenuStyle.fitted(c, guestNames[i], nx, pair + label / 2, MenuStyle.TEXT, remove[i].x() - nx - d(12));
				MenuStyle.fitted(c, guestTimes[i], nx, pair + label + note / 2, MenuStyle.NEUTRAL, remove[i].x() - nx - d(12));
			}
			int hidden = laidTotal - shown;
			if (hidden > 0 && shown > 0) {
				more.set("and " + hidden + " more");
				MenuStyle.fitted(c, more, left, moreCy, MenuStyle.NEUTRAL, inner);
			}
			friendsRow(c, left, inner);
			if (fitInvites && laidInvites > 0) {
				MenuStyle.text(c, inviteCaption, left, inviteCy, MenuStyle.NEUTRAL);
			}
		}

		private void friendsRow(Canvas c, float left, float inner) {
			float room = inner - r(PageControls.Switch.W) - d(16);
			int tone = friendsSwitch.enabled() ? MenuStyle.TEXT : MenuStyle.NEUTRAL;
			if (!fitFriendsNote) {
				MenuStyle.fitted(c, friendsLabel, left, friendsCy, tone, room);
				return;
			}
			float label = pitch(Type.ROW_LABEL);
			float note = pitch(Type.ROW_NOTE);
			float pair = friendsCy - (label + note) / 2;
			MenuStyle.fitted(c, friendsLabel, left, pair + label / 2, tone, room);
			MenuStyle.fitted(c, friendsNote, left, pair + label + note / 2, MenuStyle.NEUTRAL, room);
		}
	}

	/** For other code that wants to know whether a screen object is this window. */
	public static boolean is(@Nullable Object screen) {
		return screen instanceof FlintHostScreen;
	}
}
