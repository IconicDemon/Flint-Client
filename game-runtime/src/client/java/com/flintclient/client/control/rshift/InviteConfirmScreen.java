package com.flintclient.client.control.rshift;

import com.flintclient.client.host.HostSession;
import com.flintclient.client.host.InviteInbox;
import com.flintclient.client.platform.PauseHost;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.DsDialog;
import com.flintclient.client.ui.kit.ds.DsScreen;

/**
 * The question before a friend's world takes the player out of the one they are in (a Join from an invite, in the app or on
 * the toast): a kit dialog over the dimmed game. Join leaves the world as Save and Quit (or Disconnect) does, then connects;
 * Stay here (or Esc) goes back to the game and nothing changes. Hosting, it says the world closes for everyone in it. The
 * logic is {@link InviteInbox}'s; this is only its face, so a new design drops in here. Platform-free.
 */
public final class InviteConfirmScreen extends DsScreen {
	private final InviteInbox.Join join;
	private boolean asked;

	public InviteConfirmScreen(InviteInbox.Join join) {
		super("Join a friend's world", 320, 180);
		this.join = join;
	}

	/** QA only (a QA run's tour): the question as a join from {@code name} would ask it. */
	public static String qaShow(String name, String world, String mc) {
		if (!HostSession.qaRun()) {
			return "not a QA run";
		}
		com.flintclient.client.platform.MenuHost.show(new InviteConfirmScreen(new InviteInbox.Join("qa.invalid", world, mc, name)));
		return "shown";
	}

	/** The dialog's title: "Join Alex's world?". */
	static String title(InviteInbox.Join join) {
		return join.fromName().isEmpty() ? "Join your friend's world?" : "Join " + join.fromName() + "'s world?";
	}

	/** The dialog's words: the world, then what leaving means here. */
	static String body(InviteInbox.Join join, boolean hosting, boolean onServer) {
		String world = (join.world().isEmpty() ? "Their world" : join.world()) + " · Minecraft " + join.mc() + ". ";
		if (hosting) {
			return world + "You're hosting this world: joining closes it for everyone in it. It's saved first.";
		}
		return world + (onServer ? "You'll leave this server first." : "You'll leave this world first. It's saved, as with Save and Quit.");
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
		if (asked) {
			return;
		}
		asked = true;
		boolean hosting = HostSession.get().active();
		boolean server = !hosting && PauseHost.onServer();
		openDialog(new DsDialog(title(join), body(join, hosting, server))
			.secondary("Stay here", this::closeRequested)
			.primary("Join", () -> {
				if (!InviteInbox.leaveAndJoin(join)) {
					closeRequested();
				}
			}));
	}
}
