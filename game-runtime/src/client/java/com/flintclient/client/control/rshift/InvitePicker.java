package com.flintclient.client.control.rshift;

import com.flintclient.client.host.HostSession;
import com.flintclient.client.module.social.FriendsClient;
import com.flintclient.client.module.social.SocialLink;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.platform.PauseHost;
import com.flintclient.client.platform.WorldHost;
import com.flintclient.client.ui.kit.Column;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsAvatar;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsEmptyState;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsListRow;
import com.flintclient.client.ui.kit.ds.DsScreen;
import com.flintclient.client.ui.kit.ds.DsSheet;
import com.flintclient.client.ui.kit.ds.DsSkeleton;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * "Invite friends" (the pause strip's item): a kit sheet from the right over the dimmed game, with the Flint friends online
 * now, each with their real skin face, what they're doing and an Invite button, and "Invite all online friends" over them.
 * An invite is a card with Join in the friend's Flint chat and game (the launcher's {@code hostInvite}, through
 * {@link HostSession#invite}). Without a world open to friends it says what to do first (Host with friends, or why internet
 * hosting isn't here). Closing the sheet goes back to where it was opened from. Open it with {@link #open}. Platform-free.
 */
public final class InvitePicker extends DsScreen {
	/**
	 * The sheet's width, in units (640 design px): A's 480 px grown with the 12-20 type ramp, so a row's name, status and
	 * Invite fit as before and an empty state's title keeps to one line (narrow windows narrow it: the sheet's own clamp).
	 */
	static final float WIDTH = 320;
	/** How often what the sheet shows is checked again (friends coming online, hosting starting). */
	static final long REFRESH_MILLIS = 500;

	/** What the sheet shows. */
	enum View {
		/** Not hosting, in a world of the player's own: Host with friends first. */
		HOST_FIRST,
		/** On a server: invites are for a world of the player's own. */
		NOT_OWN_WORLD,
		/** Hosting on the home network only: invites need internet hosting. */
		LAN_ONLY,
		/** Hosting, but Friends isn't reachable (no launcher link, signed out). */
		NO_FRIENDS_LINK,
		/** Friends is still loading. */
		LOADING,
		/** Nobody online. */
		NOBODY,
		/** The list. */
		LIST
	}

	private final @Nullable Object parent;
	private @Nullable FriendsClient friends;
	private final Column body = new Column(Ds.S8);
	private final DsSheet sheet = new DsSheet("Invite friends", body).width(WIDTH);
	/** The rows by friend (kept while the list stays, so a sending button keeps its state). */
	private final Map<String, DsButton> buttons = new HashMap<>();
	/** Invites on their way, by friend key. */
	private final java.util.Set<String> sending = java.util.concurrent.ConcurrentHashMap.newKeySet();
	/** Invites that didn't go, by friend key (Retry). */
	private final java.util.Set<String> failedKeys = java.util.concurrent.ConcurrentHashMap.newKeySet();
	private @Nullable DsButton all;
	private String shownKey = "";
	private long checkedAt;
	private boolean opened;

	private InvitePicker(@Nullable Object parent) {
		super("Invite friends", 320, 200);
		this.parent = parent;
		try {
			friends = FriendsClient.get(FlintFriendsScreen::playing);
		} catch (RuntimeException | LinkageError e) {
			friends = null;
		}
		sheet.onClose(this::closeRequested);
	}

	/** Opens the picker over {@code parent} (the pause menu, or null for the game); closing goes back to it. */
	public static void open(@Nullable Object parent) {
		MenuHost.show(new InvitePicker(parent));
	}

	@Override
	protected void build(Node root) {
	}

	@Override
	protected void layoutContent(float width, float height) {
	}

	@Override
	protected void shown() {
		super.shown();
		if (!opened) {
			opened = true;
			refresh(true);
			openSheet(sheet);
		}
	}

	@Override
	protected void finishClose() {
		hostShow(parent);
	}

	@Override
	protected void update() {
		super.update();
		FriendsClient client = friends;
		if (client != null) {
			try {
				client.watch(null);
				client.tick();
			} catch (RuntimeException | LinkageError e) {
				friends = null;
			}
		}
		long now = Clock.millis();
		if (now - checkedAt >= REFRESH_MILLIS) {
			checkedAt = now;
			refresh(false);
		}
	}

	private static String key(String uuid) {
		return uuid.replace("-", "").toLowerCase(java.util.Locale.ROOT);
	}

	/** The friends online now, or null while Friends is loading (empty without it). */
	private @Nullable List<SocialLink.Friend> online() {
		FriendsClient client = friends;
		if (client == null) {
			return List.of();
		}
		SocialLink.Friends known = client.friends();
		if (known == null || known.friends() == null) {
			return null;
		}
		List<SocialLink.Friend> out = new ArrayList<>();
		for (SocialLink.Friend f : known.friends()) {
			if (f.online()) {
				out.add(f);
			}
		}
		return out;
	}

	/** Which view applies now. */
	static View view(HostSession.Phase phase, HostSession.Route route, boolean onServer, boolean friendsLink, @Nullable List<?> online) {
		if (phase != HostSession.Phase.LIVE && phase != HostSession.Phase.OPENING) {
			return onServer ? View.NOT_OWN_WORLD : View.HOST_FIRST;
		}
		if (phase == HostSession.Phase.LIVE && route != HostSession.Route.E4MC) {
			return View.LAN_ONLY;
		}
		if (!friendsLink) {
			return View.NO_FRIENDS_LINK;
		}
		if (online == null || phase == HostSession.Phase.OPENING) {
			return View.LOADING;
		}
		return online.isEmpty() ? View.NOBODY : View.LIST;
	}

	/** Rebuilds the sheet's content when what it shows changed (not every frame). */
	private void refresh(boolean force) {
		HostSession session = HostSession.get();
		List<SocialLink.Friend> online = online();
		boolean link = friends != null && com.flintclient.client.module.account.LauncherLink.get() != null;
		View view = view(session.phase(), session.route(), !session.active() && PauseHost.onServer(), link, online);
		StringBuilder k = new StringBuilder(view.name());
		if (view == View.LIST && online != null) {
			for (SocialLink.Friend f : online) {
				k.append('|').append(f.uuid()).append(f.inGame() ? 'g' : 'o');
			}
		}
		String key = k.toString();
		if (!force && key.equals(shownKey)) {
			updateButtons(session, online);
			return;
		}
		shownKey = key;
		body.clearChildren();
		buttons.clear();
		all = null;
		switch (view) {
			case HOST_FIRST -> body.add(new DsEmptyState(DsIcon.WORLD_SHARE, "Host your world first",
				"Open this world to friends, then invite them here.").action("Host with friends", this::openHost));
			case NOT_OWN_WORLD -> body.add(new DsEmptyState(DsIcon.WORLD_SHARE, "Invites are for your own world",
				"Open a singleplayer world, host it for friends, then invite them."));
			case LAN_ONLY -> {
				String why = session.problem();
				body.add(new DsEmptyState(DsIcon.WORLD_SHARE, "Invites need internet hosting",
					why == null || why.isEmpty() ? "Friends on other networks can't reach this world yet." : why)
					.action("Host with friends", this::openHost));
			}
			case NO_FRIENDS_LINK -> body.add(new DsEmptyState(DsIcon.USERS, "Friends isn't here",
				"Start Minecraft from the Flint app, signed in, to invite friends."));
			case LOADING -> {
				for (int i = 0; i < 3; i++) {
					body.add(new DsSkeleton(WIDTH - 2 * Ds.S24, Ds.ROW_DESC - Ds.S8));
				}
			}
			case NOBODY -> body.add(new DsEmptyState(DsIcon.USERS, "No friends online",
				"Friends who are online in Flint show here. Your invite also waits in Friends chat for 6 hours."));
			case LIST -> {
				DsButton everyone = new DsButton("Invite all online friends", DsButton.Kind.PRIMARY, this::inviteAll)
					.icon(DsIcon.SEND).stretch(true);
				all = body.add(everyone);
				if (online != null) {
					for (SocialLink.Friend f : online) {
						DsButton invite = new DsButton("Invite", DsButton.Kind.SECONDARY, () -> inviteOne(f)).size(DsButton.Size.SM);
						buttons.put(key(f.uuid()), invite);
						DsAvatar face = new DsAvatar(f.uuid(), Ds.ICON_32)
							.status("away".equals(f.status()) ? DsAvatar.Status.AWAY : f.inGame() ? DsAvatar.Status.IN_GAME : DsAvatar.Status.ONLINE);
						body.add(new DsListRow(f.name(), f.inGame() ? "In game" : "away".equals(f.status()) ? "Away" : "Online")
							.leading(face).control(invite));
					}
				}
			}
		}
		updateButtons(session, online);
		body.invalidate();
	}

	/** Each Invite button's words for where its invite is: Invite, Sending…, Invited, Retry. */
	private void updateButtons(HostSession session, @Nullable List<SocialLink.Friend> online) {
		if (online == null) {
			return;
		}
		int left = 0;
		for (SocialLink.Friend f : online) {
			DsButton b = buttons.get(key(f.uuid()));
			if (b == null) {
				continue;
			}
			String k = key(f.uuid());
			if (sending.contains(k)) {
				b.loading(true);
				b.setLabel("Sending");
				left++;
			} else if (session.invited(f.uuid())) {
				b.loading(false);
				b.icon(DsIcon.CHECK);
				b.setLabel("Invited");
				b.setDisabled(f.name() + " has your invite in Friends chat.");
			} else {
				b.loading(false);
				b.setLabel(failedKeys.contains(k) ? "Retry" : "Invite");
				left++;
			}
		}
		DsButton everyone = all;
		if (everyone != null && left == 0) {
			everyone.setDisabled("Every friend online has your invite.");
		}
	}

	private void openHost() {
		MenuHost.show(new FlintHostScreen(parent));
	}

	private void inviteOne(SocialLink.Friend friend) {
		send(List.of(friend));
	}

	private void inviteAll() {
		List<SocialLink.Friend> online = online();
		if (online == null) {
			return;
		}
		HostSession session = HostSession.get();
		List<SocialLink.Friend> left = new ArrayList<>();
		for (SocialLink.Friend f : online) {
			if (!session.invited(f.uuid()) && !sending.contains(key(f.uuid()))) {
				left.add(f);
			}
		}
		send(left);
	}

	private void send(List<SocialLink.Friend> to) {
		if (to.isEmpty()) {
			return;
		}
		List<String> ids = new ArrayList<>();
		for (SocialLink.Friend f : to) {
			String k = key(f.uuid());
			if (sending.add(k)) {
				failedKeys.remove(k);
				ids.add(f.uuid());
			}
		}
		if (ids.isEmpty()) {
			return;
		}
		HostSession.get().invite(ids, false, WorldHost.worldName(), ok -> {
			for (String id : ids) {
				String k = key(id);
				sending.remove(k);
				if (!HostSession.get().invited(id)) {
					failedKeys.add(k);
				}
			}
		});
		checkedAt = 0;
	}
}
