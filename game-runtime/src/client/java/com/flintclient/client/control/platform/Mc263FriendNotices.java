package com.flintclient.client.control.platform;

import com.flintclient.client.FlintClient;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.rshift.FlintFriendsScreen;
import com.flintclient.client.module.account.LauncherLink;
import com.flintclient.client.module.social.FriendsClient;
import com.flintclient.client.module.social.SocialNotices;
import net.minecraft.client.Minecraft;

/**
 * Flint Friends' notices in game: a friend's message, a friend request, a request accepted, a friend coming online, each as
 * a Friends card ({@link Mc263NoticeToast#showCard}: no message text, only who and what). While playing, with either of
 * Friends' notification switches on (the Friends window's settings and General › Social: {@link GameOptions#FRIEND_NOTICES},
 * {@link GameOptions#FRIEND_MESSAGE_NOTICES}, off by default), the Flint app is asked every 15 s
 * ({@link FriendsClient}); never without the game link, and never while the Friends window is open (it shows them already).
 * Fault-isolated: a failure turns the notices off for the session, never the game.
 */
public final class Mc263FriendNotices {
	private static final HookGuard GUARD = new HookGuard("Friends notices",
		(path, error) -> FlintClient.LOGGER.warn("Flint: the {} hook failed; it's off for this session", path, error));

	private Mc263FriendNotices() {
	}

	/** Every client tick. */
	public static void tick() {
		// Friends' world invites (their toast, the app's joins): their own fault isolation.
		com.flintclient.client.host.InviteInbox.tick();
		if (!GUARD.on() || LauncherLink.get() == null) {
			return;
		}
		try {
			Minecraft minecraft = Minecraft.getInstance();
			boolean on = SocialNotices.anyOn(ControlState.settings().gameBool(GameOptions.FRIEND_NOTICES),
				ControlState.settings().gameBool(GameOptions.FRIEND_MESSAGE_NOTICES));
			FriendsClient client = FriendsClient.existing();
			if (client == null) {
				if (!on || minecraft.level == null) {
					return;
				}
				client = FriendsClient.get(FlintFriendsScreen::playing);
			}
			if (on && minecraft.level != null) {
				client.want();
			}
			client.tick();
			var notices = client.takeNotices();
			if (!on || minecraft.gui.screen() instanceof FlintFriendsScreen) {
				return;
			}
			for (FriendsClient.Notice notice : notices) {
				post(notice);
			}
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
		}
	}

	/**
	 * The one way a Friends notice reaches the screen on 26.x to 1.19.x: as a card if its switch is on (Message notifications
	 * for a message, Friend request notifications for the rest) and {@link SocialNotices#gate} lets it through. True if shown.
	 */
	public static boolean post(FriendsClient.Notice notice) {
		boolean friends = ControlState.settings().gameBool(GameOptions.FRIEND_NOTICES);
		boolean messages = ControlState.settings().gameBool(GameOptions.FRIEND_MESSAGE_NOTICES);
		if (notice.kind() == FriendsClient.Notice.Kind.ONLINE && !ControlState.settings().gameBool(GameOptions.FRIEND_ONLINE_NOTICES)) {
			// Friend comes online (1.0.9): its own switch, under Friend requests.
			return false;
		}
		if (!SocialNotices.shows(notice, friends, messages)) {
			return false;
		}
		Mc263NoticeToast.showCard(notice);
		return true;
	}
}
