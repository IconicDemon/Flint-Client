package com.flintclient.client.control.rshift;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.BoolSetting;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.module.social.MenuLink;
import com.flintclient.client.module.social.SocialLink;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsCard;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsListRow;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsSegmented;
import com.flintclient.client.ui.kit.ds.DsSheet;
import com.flintclient.client.ui.kit.ds.DsStatus;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsToggle;
import com.flintclient.client.ui.kit.ds.DsType;
import org.jspecify.annotations.Nullable;

/**
 * The one Friends settings sheet (1.0.9, direction A picture 35; the Flint app shows the same rows in the same order and words):
 * Privacy (friend requests, last seen, gifts: the Friends service's own, so both places read and write the same values; last
 * seen and gifts only once the service has them), Notifications (friends coming online, messages, friend requests: this game's
 * notifications), Sounds (the quiet sound with a friend notification) and Linked accounts (Discord, from the Flint Store; Link starts linking
 * in the Flint app and opens Discord's page here). Switches and segments are silent.
 */
final class FriendsSettings extends DsSheet {
	private final FriendsPage page;
	private final FriendsPage.Stack column;
	private @Nullable DsToggle allow;
	private @Nullable DsSegmented lastSeen;
	private @Nullable DsSegmented gifts;
	private String shape = "";
	private @Nullable DsListRow onlineRow;
	private @Nullable String onlineWhy = "?";

	FriendsSettings(FriendsPage page) {
		this(page, new FriendsPage.Stack(Ds.S16));
	}

	private FriendsSettings(FriendsPage page, FriendsPage.Stack column) {
		super("Friends settings", column);
		this.page = page;
		this.column = column;
		// The old 280 grown with the 12-20 ramp (× 1.32): a row's words keep their room beside the Everyone / Friends / Nobody
		// segments (a control takes up to half the row). The sheet clamps to the window, and its column scrolls.
		width(370);
		// Under the Friends screen's top bar: the sheet never cuts through its tabs (the scrim still dims the bar).
		top(com.flintclient.client.ui.kit.ds.DsTopBar.HEIGHT);
		follow();
	}

	/** Each tick while open: rows come and go with what the services have; the controls follow values changed elsewhere. */
	void follow() {
		MenuLink.Community c = page.community();
		String now = (page.lastSeenValue() != null) + "|" + (page.giftsValue() != null) + "|"
			+ (c == null ? "-" : c.linked() + "," + c.member() + "," + c.pending() + "," + c.canLink() + "," + (c.discord() == null ? "" : c.discord().shownName()))
			+ "|" + page.linking();
		if (!now.equals(shape)) {
			shape = now;
			build(c);
		}
		// Friends come online goes with Friend requests (the same rule as General › Notifications).
		String why = GameOptions.inactiveReason(GameOptions.FRIEND_ONLINE_NOTICES, FriendsSettings::on);
		if (onlineRow != null && !java.util.Objects.equals(why, onlineWhy)) {
			onlineWhy = why;
			onlineRow.unavailable(why);
		}
		if (allow != null && allow.on() != page.allowing()) {
			allow.setOn(page.allowing());
		}
		String seen = page.lastSeenValue();
		if (lastSeen != null && seen != null && lastSeen.selected() != SocialLink.LAST_SEEN.indexOf(seen)) {
			lastSeen.setSelected(SocialLink.LAST_SEEN.indexOf(seen));
		}
		String gift = page.giftsValue();
		if (gifts != null && gift != null && gifts.selected() != SocialLink.GIFTS.indexOf(gift)) {
			gifts.setSelected(SocialLink.GIFTS.indexOf(gift));
		}
	}

	private void build(MenuLink.@Nullable Community c) {
		column.clearChildren();
		onlineWhy = "?";
		// Privacy
		DsCard privacy = new DsCard().padding(0);
		allow = new DsToggle(page.allowing(), page::setAllowRequests);
		allow.name("Allow friend requests");
		privacy.add(new DsListRow("Allow friend requests", "Anyone on Flint can ask to be your friend").control(allow));
		String seen = page.lastSeenValue();
		lastSeen = null;
		if (seen != null) {
			lastSeen = new DsSegmented(new String[] {"Friends", "Nobody"}, Math.max(0, SocialLink.LAST_SEEN.indexOf(seen)),
				i -> page.setLastSeen(SocialLink.LAST_SEEN.get(i)));
			lastSeen.name("Last seen");
			privacy.add(new DsListRow("Last seen", "Who sees when you were last on").control(lastSeen));
		}
		String gift = page.giftsValue();
		gifts = null;
		if (gift != null) {
			gifts = new DsSegmented(new String[] {"Everyone", "Friends", "Nobody"}, Math.max(0, SocialLink.GIFTS.indexOf(gift)),
				i -> page.setGifts(SocialLink.GIFTS.get(i)));
			gifts.name("Gifts");
			privacy.add(new DsListRow("Gifts", "Who can send you gifts").control(gifts));
		}
		lastRow(privacy);
		column.add(new Group("Privacy", ACCOUNT, privacy));
		// Notifications
		DsCard notices = new DsCard().padding(0);
		DsListRow online = notices.add(switchRow("Friends come online", "Show a notification when a friend comes online", GameOptions.FRIEND_ONLINE_NOTICES));
		onlineRow = online;
		notices.add(switchRow("Messages", "Show a notification for new messages", GameOptions.FRIEND_MESSAGE_NOTICES));
		notices.add(switchRow("Friend requests", "Show a notification for new and accepted requests", GameOptions.FRIEND_NOTICES));
		lastRow(notices);
		column.add(new Group("Notifications", LOCAL, notices));
		// Sounds
		DsCard sounds = new DsCard().padding(0);
		sounds.add(switchRow("Sounds for friends", "Play a quiet sound with friend notifications", GameOptions.FRIEND_SOUNDS));
		lastRow(sounds);
		column.add(new Group("Sounds", LOCAL, sounds));
		// Linked accounts: only when the Flint Store has Discord linking for this account (an older app or Store: no section).
		if (c != null) {
			DsCard linked = new DsCard().padding(0);
			MenuLink.Discord d = c.discord();
			String note = c.linked() && d != null
				? "Linked as " + d.shownName() + (c.member() ? " · in Flint's Discord server" : c.pending() ? " · finishing joining Flint's server" : " · not in Flint's server yet")
				: page.linking() ? "Waiting for Discord… finish in your browser" : "Link it to unlock the rewards for members of Flint's server";
			Node control;
			if (c.linked()) {
				control = new DsStatus("Linked", DsStatus.Tone.ON);
			} else {
				DsButton link = new DsButton("Link", DsButton.Kind.SECONDARY, page::linkDiscord).size(DsButton.Size.SM)
					.loading(page.linking());
				link.name("Link Discord");
				control = link;
			}
			linked.add(new DsListRow("Discord", note).icon(DsIcon.BRAND_DISCORD).control(control));
			lastRow(linked);
			column.add(new Group("Linked accounts", null, linked));
		}
		column.invalidate();
		invalidate();
	}

	/** A card's last row draws no divider (the card's own edge closes it). */
	private static void lastRow(DsCard card) {
		for (int i = card.childCount() - 1; i >= 0; i--) {
			if (card.child(i) instanceof DsListRow row) {
				row.divider(false);
				return;
			}
		}
	}

	private static DsListRow switchRow(String title, String note, BoolSetting option) {
		DsToggle toggle = new DsToggle(on(option), value -> {
			ControlState.settings().setGame(option, value);
			ControlState.saveAll();
		});
		toggle.name(title);
		return new DsListRow(title, note).control(toggle);
	}

	private static boolean on(BoolSetting option) {
		try {
			return ControlState.settings().gameBool(option);
		} catch (RuntimeException | LinkageError e) {
			return option.defaultValue();
		}
	}

	/** Where a group's settings live, the same words as the app's sheet (so a player knows what follows them to another PC). */
	private static final String ACCOUNT = "Saved to your Flint account";
	private static final String LOCAL = "On this computer";

	/** A small icon and title over one card of rows (picture 35's groups), with where they are saved on the right. */
	private static final class Group extends Node {
		private final TextLine title;
		private final @Nullable TextLine scope;
		private final DsCard card;

		Group(String title, @Nullable String scope, DsCard card) {
			this.title = new TextLine(DsType.LABEL, title);
			this.scope = scope == null ? null : new TextLine(DsType.CAPTION, scope);
			this.card = add(card);
		}

		private float head() {
			return DsType.lineHeight(DsType.LABEL) + Ds.S12;
		}

		@Override
		public float prefHeight(float width) {
			return head() + card.prefHeight(width);
		}

		@Override
		protected void layout() {
			card.setBounds(x, y + head(), w, card.prefHeight(w));
		}

		@Override
		protected void paint(Canvas c) {
			float cy = y + DsType.lineHeight(DsType.LABEL) / 2;
			// The group's name alone, text only (owner rule: no decorative icons on section heads).
			float titleX = x;
			float titleW = DsPaint.width(c, title);
			DsPaint.text(c, title, titleX, cy, w, DsTheme.TEXT);
			if (scope != null) {
				float room = x + w - (titleX + titleW + Ds.S12);
				if (room > Ds.S24) DsPaint.textRight(c, scope, x + w, cy, room, DsTheme.TEXT_3);
			}
		}
	}
}
