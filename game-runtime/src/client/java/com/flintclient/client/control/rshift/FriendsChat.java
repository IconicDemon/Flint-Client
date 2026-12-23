package com.flintclient.client.control.rshift;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.module.social.PrivateText;
import com.flintclient.client.module.social.SocialLink;
import com.flintclient.client.module.social.SocialLink.Chat;
import com.flintclient.client.module.social.SocialLink.Friend;
import com.flintclient.client.module.social.SocialLink.Friends;
import com.flintclient.client.module.social.SocialLink.Message;
import com.flintclient.client.platform.HudData;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.platform.Services;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.FontFace;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.ScrollView;
import com.flintclient.client.ui.kit.Wrap;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsAvatar;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsDialog;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsMotion;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsPopover;
import com.flintclient.client.ui.kit.ds.DsScroll;
import com.flintclient.client.ui.kit.ds.DsTextField;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import com.flintclient.client.control.rshift.chat.AttachmentNode;
import com.flintclient.client.control.rshift.chat.EmojiPickerNode;
import com.flintclient.client.control.rshift.chat.ScreenshotPickerNode;
import com.flintclient.client.control.rshift.chat.UploadNode;
import com.flintclient.client.module.social.chat.ChatFiles;
import com.flintclient.client.module.social.chat.FilePicker;
import com.flintclient.client.render.EmojiInline;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The conversation with one friend (1.0.9, direction A picture 31): their face, name and presence with Send a gift, Pin and
 * Remove at the top; the messages grouped by day, theirs on the left with their face, yours on the right, the time under each
 * group (any other message's time in a tooltip on hover); "Sending…", "Not sent" with Retry, and "Sent" or "Seen" under your
 * last message (Seen only because Friends stores read marks); links in the accent colour, opened through Minecraft's link
 * confirmation; world invites as cards with Join and Copy address; and the line to write in. A message goes out with an id of its
 * own, the same on every retry, so a retry after a lost answer is never stored twice. Before anything that looks private goes
 * out ({@link PrivateText}) the chat asks first; a received one that looks private shows hidden until Show. Their messages are
 * marked read while the chat is open. Bubbles, header actions and the send button share one right edge, and the scroll bar's
 * strip is always kept, so nothing moves when the chat grows long enough to scroll. Built from the 1.0.9 kit only.
 */
final class FriendsChat extends Node {
	private static final float PAD = Ds.S16;
	/** How long after a failed read (offline, rate limited) the chat asks again. */
	static final long READ_RETRY_MILLIS = 5000;
	/** A message bubble's padding: 32 px either side, 24 px over and under its text (the 12-20 ramp's 10-unit lines). */
	private static final float BUBBLE_PAD_X = Ds.S16;
	private static final float BUBBLE_PAD_Y = Ds.S12;
	/** The invite card's padding. */
	private static final float INVITE_PAD = Ds.S16;

	/** The header: the name (title) over the presence line, 10 units of air over and under (64 px before the 12-20 ramp). */
	private static float head() {
		return DsType.lineHeight(DsType.TITLE) + DsType.lineHeight(DsType.BODY) + Ds.S20;
	}

	/** The typing line's strip above the composer: a caption line and 4 units of air. */
	private static float typing() {
		return DsType.lineHeight(DsType.CAPTION) + Ds.S8;
	}

	/** The time under a group's last bubble: a caption line and 2 units of air. */
	private static float underH() {
		return DsType.lineHeight(DsType.CAPTION) + Ds.S4;
	}

	/** The widest a bubble or card may be in a row {@code width} wide: the row less its face and the gaps around it. */
	private static float room(float width) {
		return Math.max(0, width - 3 * Ds.S8 - FACE);
	}
	/** The gap between the header's line and the first message (8 px). */
	private static final float INSET = Ds.S8;
	/**
	 * The fade at the list's edges while there is more to scroll (8 px): no taller than the clear space under a group's time, so
	 * the chat's end view (see Settle) fades nothing but empty space.
	 */
	private static final float FADE = Ds.S8;
	/** The most space left after the last message so the chat's end view starts on a message boundary (48 px). */
	private static final float SETTLE_MAX = Ds.S48;
	/**
	 * A link in a message: anything with http(s)://, or a host name on a common top-level domain with an optional path
	 * ("modrinth.com/mod/sodium"); never the domain of an email address.
	 */
	private static final Pattern LINK = Pattern.compile("(?i)(?<![@\\w.\\-/])(?:https?://[^\\s]+|(?:www\\.)?[a-z0-9-]+(?:\\.[a-z0-9-]+)*"
		+ "\\.(?:com|net|org|io|gg|me|dev|co|uk|de|us|app|xyz|club|link|tv|info|eu|ca|au|fr|nl|pl|se|be|ch|es|it)(?::[0-9]{1,5})?(?:/[^\\s]*)?)"
		+ "(?![\\w@])");
	static final long TYPING_MILLIS = 5000;
	/** Messages close together from one person form a group; the time shows once, under the last of them. */
	private static final long GROUP_MILLIS = 5 * 60_000;
	private static final float FACE = 16; // 32 px: the 28 px face grown with the 12-20 ramp, a multiple of 8 px
	/** The space between two rows of the chat. */
	private static final float COLUMN_GAP = Ds.S4 / 2;

	/** A message on its way (or one that didn't go). */
	private static final class Pending {
		final String clientId = UUID.randomUUID().toString();
		final String to;
		final String body;
		final boolean sensitive;
		final long at = System.currentTimeMillis();
		boolean failed;

		Pending(String to, String body, boolean sensitive) {
			this.to = to;
			this.body = body;
			this.sensitive = sensitive;
		}
	}

	private final FriendsPage page;
	private final TextLine name = new TextLine(DsType.TITLE, "");
	private final TextLine line = new TextLine(DsType.BODY, "");
	private final TextLine typingLabel = new TextLine(DsType.CAPTION, "");
	private final DsIconButton back;
	private final DsButton gift;
	private final DsButton pin;
	private final DsIconButton more;
	private @Nullable DsPopover moreMenu;
	private final FriendsPage.Stack column = new FriendsPage.Stack(COLUMN_GAP);
	private final DsScroll view;
	private final DsTextField field;
	private final DsIconButton send;
	/** The composer's paperclip (only when Flint and the server take files) and emoji button (chat engine: fp-109-chat-game). */
	private final DsIconButton attach;
	private final DsIconButton emoji;
	private @Nullable DsPopover attachMenu;
	private @Nullable DsPopover emojiMenu;
	/** A file the system dialog chose (its own thread), sent from the render thread. */
	private final java.util.concurrent.ConcurrentLinkedQueue<Path> chosen = new java.util.concurrent.ConcurrentLinkedQueue<>();
	/** The upload rows shown, by client id (their progress follows without making the rows again). */
	private final Map<String, UploadNode> uploadRows = new HashMap<>();

	private @Nullable String friend;
	private @Nullable Boolean pendingPin;
	// ---------- the conversation as shown ----------
	private final TreeMap<Long, Message> older = new TreeMap<>();
	private final TreeMap<Long, Message> confirmed = new TreeMap<>();
	private final List<Pending> pending = new ArrayList<>();
	private final Set<String> revealed = new HashSet<>();
	private boolean complete;
	private boolean loadingOlder;
	private boolean askedLatest;
	private long readUpTo;
	/** After a read that failed: when to ask again. */
	private long readAgainAt;
	private String shownKey = "";
	private final ChatInputs inputs = new ChatInputs();
	private long lastTheirs;
	private boolean toBottom = true;
	private float keepFromBottom = -1;
	private boolean firstScroll = true;
	private long typingSeenAt = Long.MIN_VALUE / 2;
	private @Nullable Friends typingFrom;
	private final DsMotion.Tween typingShown = new DsMotion.Tween(0);
	private boolean typingTarget;

	FriendsChat(FriendsPage page) {
		this.page = page;
		back = add(new DsIconButton(DsIcon.ARROW_LEFT, "Back to Social", page::home).size(DsButton.Size.SM));
		gift = add(new DsButton("Gift", DsButton.Kind.GHOST, this::sendGift).size(DsButton.Size.SM));
		gift.tooltip("Send a gift: opens the Flint Store");
		pin = add(new DsButton("Pin", DsButton.Kind.GHOST, this::togglePin).size(DsButton.Size.SM));
		more = add(new DsIconButton(DsIcon.DOTS, "More", this::openMore).size(DsButton.Size.SM));
		view = add(new DsScroll(new Gutter(column)));
		view.fadeEdges(FADE);
		field = add(new DsTextField("Message", SocialLink.MAX_BODY));
		field.name("Message");
		field.onSubmit(text -> submit());
		send = add(new DsIconButton(DsIcon.SEND, "Send (Enter)", this::submit).kind(DsButton.Kind.PRIMARY));
		attach = add(new DsIconButton(DsIcon.PAPERCLIP, "Send a screenshot or a file (up to 5 MB)", this::openAttach).kind(DsButton.Kind.GHOST));
		emoji = add(new DsIconButton(DsIcon.MOOD_SMILE, "Emoji", this::openEmoji).kind(DsButton.Kind.GHOST));
	}

	/** Shows {@code uuid}'s chat (null: none). */
	void show(@Nullable String uuid) {
		if (java.util.Objects.equals(uuid, friend)) {
			return;
		}
		friend = uuid;
		pendingPin = null;
		older.clear();
		confirmed.clear();
		revealed.clear();
		complete = false;
		loadingOlder = false;
		askedLatest = false;
		readUpTo = 0;
		readAgainAt = 0;
		shownKey = "";
		inputs.reset();
		lastTheirs = 0;
		toBottom = true;
		firstScroll = true;
		field.setText("");
		column.clearChildren();
		typingFrom = null;
		typingSeenAt = Long.MIN_VALUE / 2;
		typingShown.snap(0);
		typingTarget = false;
		invalidate();
	}

	private @Nullable Friend current() {
		Friends f = page.friends();
		return f == null || friend == null ? null : f.friend(friend);
	}

	private @Nullable Chat chat() {
		Friends f = page.friends();
		return f == null || f.chat() == null || !f.chat().with().equals(friend) ? null : f.chat();
	}

	private boolean pinned() {
		Friend f = current();
		return pendingPin != null ? pendingPin : f != null && f.pinned();
	}

	// ---------- each tick ----------

	/** The latest page once (when Flint has none for this chat yet), and their messages marked read. */
	void step() {
		ChatFiles.get().noteFriends(page.friends());
		for (Path file; (file = chosen.poll()) != null;) {
			sendFile(file);
		}
		for (SocialLink.Upload u : friend == null ? List.<SocialLink.Upload>of() : ChatFiles.get().uploads(friend)) {
			UploadNode row = uploadRows.get(u.clientId());
			if (row != null && row.upload() != u) {
				row.set(u);
			}
		}
		Friend f = current();
		if (f != null) {
			syncMessages(f);
		}
		SocialLink link = page.link();
		String who = page.client.playing();
		if (f == null || link == null || who == null) {
			return;
		}
		Chat chat = chat();
		if (chat != null && !chat.loaded() && !askedLatest) {
			askedLatest = true;
			String with = f.uuid();
			page.client.run(() -> link.history(who, with, 0), got -> {
				if (with.equals(friend)) {
					for (Message m : got.messages()) {
						older.put(m.id(), m);
					}
					complete = got.complete();
				}
			}, code -> askedLatest = false);
		}
		// Read once the game window is focused (the contract's read); a read that fails is asked again a few seconds later.
		long theirs = lastTheirs;
		long now = System.currentTimeMillis();
		if (f.unread() > 0 && theirs > readUpTo && now >= readAgainAt && HudData.windowActive()) {
			long before = readUpTo;
			readUpTo = theirs;
			String with = f.uuid();
			page.client.run(() -> {
				link.read(who, with, theirs);
				return true;
			}, done -> {
			}, code -> {
				if (with.equals(friend) && readUpTo == theirs) {
					readUpTo = before;
					readAgainAt = System.currentTimeMillis() + READ_RETRY_MILLIS;
				}
			});
		}
	}

	/** Every message known for this chat, by id: older pages, Flint's latest, and sends Flint confirmed. */
	private List<Message> merged() {
		TreeMap<Long, Message> all = new TreeMap<>(older);
		Chat chat = chat();
		if (chat != null) {
			for (Message m : chat.messages()) {
				all.put(m.id(), m);
			}
		}
		for (Message m : confirmed.values()) {
			all.putIfAbsent(m.id(), m);
		}
		return new ArrayList<>(all.values());
	}

	// ---------- actions ----------

	private void submit() {
		String body = field.text().trim();
		Friend f = current();
		if (body.isEmpty() || f == null) {
			return;
		}
		if (body.length() > SocialLink.MAX_BODY) {
			page.say(SocialParts.errorText("too_long"), true);
			return;
		}
		if (PrivateText.looksPrivate(body)) {
			// Asked first, as the app does (picture 79): sent anyway, it reaches them hidden until they choose Show.
			String to = f.uuid();
			page.dsScreen().openDialog(new DsDialog("This looks private",
				"It looks like a password, an email or a card number. Send it anyway? " + f.name() + " sees it hidden until they choose Show.")
				.secondary("Don't send", null)
				.danger("Send anyway", () -> go(to, body, true)));
			return;
		}
		go(f.uuid(), body, false);
	}

	private void go(String to, String body, boolean sensitive) {
		field.setText("");
		Pending message = new Pending(to, body, sensitive);
		pending.add(message);
		toBottom = true;
		deliver(message);
	}

	private void deliver(Pending message) {
		SocialLink link = page.link();
		String who = page.client.playing();
		if (link == null || who == null) {
			message.failed = true;
			return;
		}
		message.failed = false;
		page.client.run(() -> link.send(who, message.to, message.body, message.sensitive, message.clientId), sent -> {
			pending.remove(message);
			if (message.to.equals(friend)) {
				confirmed.put(sent.id(), sent);
			}
		}, code -> {
			message.failed = true;
			page.say(SocialParts.errorText(code), true);
		});
	}

	private void loadOlder() {
		SocialLink link = page.link();
		String who = page.client.playing();
		List<Message> all = merged();
		if (link == null || who == null || all.isEmpty() || loadingOlder || friend == null) {
			return;
		}
		loadingOlder = true;
		String with = friend;
		long before = all.get(0).id();
		page.client.run(() -> link.history(who, with, before), got -> {
			loadingOlder = false;
			if (with.equals(friend)) {
				for (Message m : got.messages()) {
					older.put(m.id(), m);
				}
				complete = got.complete() || got.messages().isEmpty();
				keepFromBottom = view.model().maxOffset() - view.model().offset();
			}
		}, code -> {
			loadingOlder = false;
			page.say(SocialParts.errorText(code), true);
		});
	}

	private void togglePin() {
		Friend f = current();
		SocialLink link = page.link();
		String who = page.client.playing();
		if (f == null || link == null || who == null) {
			return;
		}
		boolean next = !pinned();
		pendingPin = next;
		page.client.run(() -> {
			link.pin(who, f.uuid(), next);
			return next;
		}, done -> pendingPin = null, code -> {
			pendingPin = null;
			page.say(SocialParts.errorText(code), true);
		});
	}

	/** The paperclip: recent screenshots, and "Choose a file…" where the game has the system dialog (not 1.8.9). */
	private void openAttach() {
		if (current() == null) {
			return;
		}
		FriendsPage.Stack menu = new FriendsPage.Stack(Ds.S4);
		menu.add(new ScreenshotPickerNode(path -> {
			closeMenus();
			sendFile(path);
		}));
		if (FilePicker.available()) {
			menu.add(new DsButton("Choose a file…", DsButton.Kind.GHOST, () -> {
				closeMenus();
				FilePicker.choose(null, chosen::add);
			}).size(DsButton.Size.SM).stretch(true));
		}
		attachMenu = page.dsScreen().popover(attach, menu, ScreenshotPickerNode.WIDTH);
	}

	/** The emoji picker: a pick goes into the line being written. */
	private void openEmoji() {
		emojiMenu = page.dsScreen().popover(emoji, new EmojiPickerNode(e -> {
			// At the caret (over a selection), as typing would: the field keeps its place while the picker is open.
			if (field.text().length() + e.length() <= SocialLink.MAX_BODY || field.state().hasSelection()) {
				field.state().insert(e);
			}
		}), EmojiPickerNode.WIDTH);
	}

	private void closeMenus() {
		for (DsPopover menu : new DsPopover[] {attachMenu, emojiMenu}) {
			if (menu != null) {
				menu.close();
			}
		}
		attachMenu = null;
		emojiMenu = null;
	}

	/**
	 * Sends {@code file} with the line written as its caption; the contract's words when it can't go (5 MB, blocked type…). A
	 * caption that looks private asks first, as a typed message does, and goes hidden until the friend chooses Show.
	 */
	private void sendFile(Path file) {
		Friend f = current();
		if (f == null) {
			return;
		}
		String caption = field.text().trim();
		if (!caption.isEmpty() && PrivateText.looksPrivate(caption)) {
			page.dsScreen().openDialog(new DsDialog("This looks private",
				"The words with your file look like a password, an email or a card number. Send them anyway? " + f.name()
					+ " sees them hidden until they choose Show.")
				.secondary("Don't send", null)
				.danger("Send anyway", () -> sendFile(file, caption, true)));
			return;
		}
		sendFile(file, caption, false);
	}

	private void sendFile(Path file, String caption, boolean sensitive) {
		Friend f = current();
		String who = page.client.playing();
		if (f == null || who == null) {
			return;
		}
		String id = ChatFiles.get().send(who, f.uuid(), file, caption, sensitive);
		if (id == null) {
			page.say(ChatFiles.errorText(ChatFiles.get().lastError()), true);
			return;
		}
		field.setText("");
		toBottom = true;
		shownKey = "";
		inputs.reset();
	}

	/** "…": Remove friend (asks first). */
	private void openMore() {
		Friend f = current();
		if (f == null) {
			return;
		}
		moreMenu = page.dsScreen().popover(more, new MenuItem("Remove friend", () -> {
			DsPopover menu = moreMenu;
			moreMenu = null;
			if (menu != null) {
				menu.close();
			}
			askRemove();
		}), 140);
	}

	private void askRemove() {
		Friend f = current();
		if (f == null) {
			return;
		}
		page.dsScreen().openDialog(new DsDialog("Remove " + f.name() + "?",
			"You'll stop seeing each other online, and your chat goes away. You can add each other again later.")
			.secondary("Keep", null)
			.danger("Remove friend", this::removeFriend));
	}

	private void removeFriend() {
		Friend f = current();
		SocialLink link = page.link();
		String who = page.client.playing();
		if (f == null || link == null || who == null) {
			return;
		}
		page.client.run(() -> {
			link.remove(who, f.uuid());
			return true;
		}, done -> {
			page.say(f.name() + " was removed from your friends", false);
			page.closed(f.uuid());
		}, code -> page.say(SocialParts.errorText(code), true));
	}

	private void sendGift() {
		Friend f = current();
		if (f != null) {
			page.sendGift(f);
		}
	}

	// ---------- the messages ----------

	/** Makes the message rows again when what they show changed. */
	private void syncMessages(Friend f) {
		Chat chat = chat();
		int sending = 0;
		int failed = 0;
		long sends = 0;
		for (Pending p : pending) {
			if (p.to.equals(f.uuid())) {
				sending++;
				failed += p.failed ? 1 : 0;
				sends = sends * 31 + System.identityHashCode(p);
			}
		}
		if (!inputs.changed(chat, older.size(), older.isEmpty() ? 0 : older.firstKey(), confirmed.size(), confirmed.isEmpty() ? 0 : confirmed.lastKey(),
				sending, failed, sends, revealed.size(), revealed.hashCode(), complete ? 1 : 0, loadingOlder ? 1 : 0, f.name().hashCode(),
				System.currentTimeMillis() / 60_000)) {
			return;
		}
		List<Message> all = merged();
		long theirs = 0;
		for (Message m : all) {
			if (m.from().equals(f.uuid())) {
				theirs = Math.max(theirs, m.id());
			}
		}
		lastTheirs = theirs;
		boolean more = !complete && (chat == null || chat.more() || !older.isEmpty() || all.size() >= 30);
		StringBuilder key = new StringBuilder().append(more).append(loadingOlder).append(complete).append(LocalDate.now())
			.append(System.currentTimeMillis() / 60_000);
		for (Message m : all) {
			key.append(m.id()).append(m.read() ? 'r' : '-').append(m.sensitive() && revealed.contains("m" + m.id()) ? 'v' : '-');
		}
		for (Pending p : pending) {
			if (p.to.equals(f.uuid())) {
				key.append(p.clientId, 0, 8).append(p.failed).append(p.sensitive && revealed.contains(p.clientId));
			}
		}
		List<SocialLink.Upload> uploads = ChatFiles.get().uploads(f.uuid());
		for (SocialLink.Upload u : uploads) {
			key.append(u.clientId(), 0, Math.min(8, u.clientId().length())).append(u.state()).append(u.messageId());
		}
		String now = key.toString();
		if (now.equals(shownKey)) {
			return;
		}
		boolean stick = toBottom || view.model().maxOffset() - view.model().target() < 30;
		shownKey = now;
		column.clearChildren();
		if (more) {
			column.add(new OlderRow());
		} else if (chat != null && chat.loaded() || complete) {
			column.add(new Caption("This is the start of your chat with " + f.name()));
		}
		String me = page.client.playing();
		// Invites a later "closed" from the same sender ended (by invite id).
		Map<String, Long> closedAt = new HashMap<>();
		for (Message m : all) {
			ChatInvite invite = ChatInvite.parse(m.body());
			if (invite != null && invite.closing()) {
				closedAt.merge(m.from() + "/" + invite.id(), m.id(), Long::max);
			}
		}
		long clock = System.currentTimeMillis();
		long lastMine = 0;
		for (Message m : all) {
			if (m.from().equals(me)) {
				lastMine = m.id();
			}
		}
		LocalDate shownDay = null;
		// A group's messages before its last: their times show in the group's own time slot, under its last, while pointed at.
		List<Bubble> grouped = new ArrayList<>();
		for (int i = 0; i < all.size(); i++) {
			Message m = all.get(i);
			ChatInvite invite = ChatInvite.parse(m.body());
			if (invite != null && invite.closing()) {
				continue;
			}
			LocalDate day = m.at() > 0 ? Instant.ofEpochMilli(m.at()).atZone(ZoneId.systemDefault()).toLocalDate() : null;
			if (day != null && !day.equals(shownDay)) {
				column.add(new DayRow(dayWord(day)));
				shownDay = day;
			}
			Message next = i + 1 < all.size() ? all.get(i + 1) : null;
			boolean mine = m.from().equals(me);
			boolean last = next == null || !next.from().equals(m.from()) || next.at() - m.at() > GROUP_MILLIS || dayOf(next) != null
				&& !dayOf(next).equals(day);
			String under = null;
			if (last) {
				under = time(m.at());
				if (mine && m.id() == lastMine && pendingFor(f.uuid()) == 0) {
					under = under + (m.read() ? " · Seen" : " · Sent");
				}
			}
			if (invite != null) {
				Long closed = closedAt.get(m.from() + "/" + invite.id());
				boolean open = invite.openAt(clock) && (closed == null || closed < m.id());
				column.add(new InviteRow(invite, mine, open, f, under));
				grouped.clear();
			} else if (m.attachment() != null) {
				String who = me == null ? "" : me;
				column.add(new FileRow(new AttachmentNode(who, m.attachment()), mine, mine ? null : f.uuid(), m.body().isEmpty() ? under : null,
					m.body().isEmpty() && last));
				if (!m.body().isEmpty()) {
					group(grouped, column.add(new Bubble(mine, mine ? null : f.uuid(), m.body(), m.sensitive(), "m" + m.id(), under, time(m.at()), null,
						last)));
				} else if (last) {
					grouped.clear();
				}
			} else {
				group(grouped, column.add(new Bubble(mine, mine ? null : f.uuid(), m.body(), m.sensitive(), "m" + m.id(), under, time(m.at()), null,
					last)));
			}
		}
		uploadRows.clear();
		for (SocialLink.Upload u : uploads) {
			if (!"done".equals(u.state())) {
				UploadNode row = new UploadNode(me == null ? "" : me, u);
				uploadRows.put(u.clientId(), row);
				column.add(new FileRow(row, true, null, null, false));
			}
		}
		for (Pending p : pending) {
			if (p.to.equals(f.uuid())) {
				column.add(new Bubble(true, null, p.body, p.sensitive, p.clientId, p.failed ? "Not sent" : "Sending…", time(p.at), p, true));
			}
		}
		if (all.isEmpty() && pendingFor(f.uuid()) == 0) {
			column.add(new Caption((chat != null && chat.loaded()) || complete ? "Say hi, or send them a gift." : "Loading the chat…"));
		}
		column.add(new Settle());
		toBottom = stick && keepFromBottom < 0;
		view.invalidate();
	}

	private int pendingFor(String uuid) {
		int n = 0;
		for (Pending p : pending) {
			n += p.to.equals(uuid) ? 1 : 0;
		}
		return n;
	}

	private static @Nullable LocalDate dayOf(Message m) {
		return m.at() > 0 ? Instant.ofEpochMilli(m.at()).atZone(ZoneId.systemDefault()).toLocalDate() : null;
	}

	/** "Today", "Yesterday", "Monday 14 December" (this year), "14 December 2025". */
	static String dayWord(LocalDate day) {
		LocalDate today = LocalDate.now();
		if (day.equals(today)) {
			return "Today";
		}
		if (day.equals(today.minusDays(1))) {
			return "Yesterday";
		}
		String pattern = day.getYear() == today.getYear() ? "EEEE d MMMM" : "d MMMM yyyy";
		return day.format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH));
	}

	/** The time of day in the player's clock style (12-hour unless they chose 24-hour). */
	static String time(long at) {
		if (at <= 0) {
			return "";
		}
		boolean h24 = false;
		try {
			h24 = ControlState.settings().gameBool(GameOptions.CLOCK_24H);
		} catch (RuntimeException | LinkageError ignored) {
			// Settings not loaded: 12-hour.
		}
		ZonedDateTime when = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault());
		return when.format(DateTimeFormatter.ofPattern(h24 ? "HH:mm" : "h:mm a", Locale.ENGLISH));
	}

	/** Whether a friend last seen typing at {@code seenAt} still shows as typing at {@code now} (ms). Pure. */
	static boolean typingOn(long seenAt, long now) {
		return now - seenAt < TYPING_MILLIS;
	}

	// ---------- layout ----------

	@Override
	protected void layout() {
		float head = head();
		float headCy = y + head / 2;
		float right = x + w - PAD;
		float bh = Ds.H_SM;
		back.setBounds(x + PAD - Ds.S4, headCy - bh / 2, back.prefWidth(), bh);
		float rw = more.prefWidth();
		// The ghost "…" sits out by its inner space, so its glyph (not its hover fill) ends where the bubbles and the send button do.
		more.setBounds(right + (rw - Ds.ICON_16) / 2 - rw, headCy - bh / 2, rw, bh);
		float pw = pin.prefWidth();
		pin.setBounds(more.x() - Ds.S4 - pw, headCy - bh / 2, pw, bh);
		float gw = gift.prefWidth();
		gift.setBounds(pin.x() - Ds.S4 - gw, headCy - bh / 2, gw, bh);
		float ch = Ds.H_LG;
		float composerY = y + h - PAD - ch;
		float sw = ch;
		send.setBounds(right - sw, composerY, sw, ch);
		emoji.setBounds(send.x() - Ds.S4 - sw, composerY, sw, ch);
		boolean clip = attach.visible();
		attach.setBounds(x + PAD, composerY, sw, ch);
		float fx = clip ? attach.x() + sw + Ds.S4 : x + PAD;
		field.setBounds(fx, composerY, Math.max(0, emoji.x() - Ds.S4 - fx), ch);
		float listY = y + head + 1 + INSET;
		float listBottom = composerY - typing();
		// The rows are laid out ScrollView.GUTTER narrower than the view, always (Gutter), and end PAD in from the card's edge: a
		// bubble on your side ends where the header's … and the send button do, scrolling or not; the bar sits in the padding.
		// On the left a face sits Ds.S8 into the rows, so the rows start that much before PAD.
		view.setBounds(x + PAD - Ds.S8, listY, w - 2 * PAD + Ds.S8 + ScrollView.GUTTER, Math.max(0, listBottom - listY));
	}

	// ---------- drawing ----------

	@Override
	protected void paint(Canvas c) {
		DsPaint.elevation(c, x, y, w, h, Ds.rCard(), 1);
		DsPaint.surface(c, x, y, w, h, Ds.rCard(), DsTheme.SURFACE_1, DsTheme.LINE);
		Friend f = current();
		boolean open = f != null;
		back.setVisible(open);
		gift.setVisible(open);
		pin.setVisible(open);
		more.setVisible(open);
		view.setVisible(open);
		field.setVisible(open);
		send.setVisible(open);
		emoji.setVisible(open);
		String who = page.client.playing();
		boolean clip = open && who != null && ChatFiles.get().canAttach(who);
		if (clip != attach.visible()) {
			attach.setVisible(clip);
			invalidate();
		}
		if (f == null) {
			return;
		}
		String pinWord = pinned() ? "Unpin" : "Pin";
		if (!pinWord.equals(pin.label())) {
			pin.setLabel(pinWord);
			pin.tooltip(pinned() ? "Take " + f.name() + " out of Pinned" : "Keep " + f.name() + " at the top of your list");
			invalidate();
		}
		if (keepFromBottom >= 0) {
			view.model().scrollTo(Math.max(0, view.model().maxOffset() - keepFromBottom), true);
			keepFromBottom = -1;
		} else if (toBottom && view.model().target() < view.model().maxOffset()) {
			view.model().scrollTo(view.model().maxOffset(), firstScroll);
			firstScroll = false;
		}
		if (view.model().maxOffset() - view.model().target() > 30) {
			toBottom = false;
		}
		float head = head();
		float headCy = y + head / 2;
		float faceSize = 24; // 48 px beside the name and presence lines (12-20 ramp)
		float fx = back.x() + back.width() + Ds.S8;
		FriendsPage.face(c, f.uuid(), false, fx, headCy - faceSize / 2, faceSize, f.online() ? f.status() : "offline", DsTheme.SURFACE_1);
		if (!f.name().equals(name.text())) {
			name.set(f.name());
		}
		String presence = FriendsPage.presence(f, System.currentTimeMillis());
		if (!presence.equals(line.text())) {
			line.set(presence);
		}
		float tx = fx + faceSize + Ds.S12;
		FriendsPage.twoLines(c, name, line, tx, headCy, gift.x() - Ds.S12 - tx, DsTheme.TEXT, DsTheme.TEXT_3);
		DsPaint.divider(c, x, y + head, w, DsTheme.LINE);
		paintTyping(c, f);
	}

	/** "Name is typing…" in the strip above the composer while the friend types (faded in and out). */
	private void paintTyping(Canvas c, Friend f) {
		Friends now = page.friends();
		long clock = System.currentTimeMillis();
		if (now != null && now != typingFrom) {
			typingFrom = now;
			typingSeenAt = now.typing().contains(f.uuid()) ? clock : Long.MIN_VALUE / 2;
		}
		boolean on = typingOn(typingSeenAt, clock);
		if (on != typingTarget) {
			typingTarget = on;
			typingShown.to(on ? 1 : 0, on ? DsMotion.FAST : DsMotion.EXIT);
		}
		float k = typingShown.value();
		if (k <= 0.01F) {
			return;
		}
		String text = f.name() + " is typing…";
		if (!text.equals(typingLabel.text())) {
			typingLabel.set(text);
		}
		float ty = field.y() - typing() / 2;
		DsPaint.text(c, typingLabel, x + PAD + Ds.S4, ty, w - 2 * PAD, DsTheme.alpha(DsTheme.TEXT_3, k));
	}

	// ---------- rows ----------

	/** A quiet line in the chat (its beginning, a hint). */
	private static final class Caption extends Node {
		private final Wrap text;

		Caption(String text) {
			this.text = new Wrap(DsType.BODY, text);
		}

		@Override
		public float prefHeight(float width) {
			return text.height(measure(), width - Ds.S48) + 2 * Ds.S16;
		}

		@Override
		protected void paint(Canvas c) {
			List<TextLine> lines = text.lines(c, Math.max(1, c.px(w - Ds.S48)));
			float pitch = text.lineHeight();
			for (int i = 0; i < lines.size(); i++) {
				DsPaint.textCentered(c, lines.get(i), x + w / 2, y + Ds.S16 + pitch * i + pitch / 2, w - Ds.S48, DsTheme.TEXT_3);
			}
		}
	}

	/** "Today" between hairlines: where a new day starts. */
	private static final class DayRow extends Node {
		private final TextLine label;

		DayRow(String text) {
			label = new TextLine(DsType.CAPTION, text);
		}

		@Override
		public float prefHeight(float width) {
			// One caption line and A's space around it (32 px over an 18 px line before the 12-20 ramp).
			return DsType.lineHeight(DsType.CAPTION) + Ds.S20;
		}

		@Override
		protected void paint(Canvas c) {
			float cy = y + h / 2;
			float lw = DsPaint.width(c, label);
			float gap = Ds.S12;
			float side = Math.max(0, (w - lw) / 2 - gap - Ds.S16);
			DsPaint.divider(c, x + Ds.S16, cy, side, DsTheme.LINE);
			DsPaint.divider(c, x + w - Ds.S16 - side, cy, side, DsTheme.LINE);
			DsPaint.textCentered(c, label, x + w / 2, cy, w, DsTheme.TEXT_3);
		}
	}

	/** Load older messages (a page at a time). */
	private final class OlderRow extends Node {
		private final DsButton button;

		OlderRow() {
			button = add(new DsButton(loadingOlder ? "Loading…" : "Load older messages", DsButton.Kind.GHOST, FriendsChat.this::loadOlder)
				.size(DsButton.Size.SM).loading(loadingOlder));
		}

		@Override
		public float prefHeight(float width) {
			return Ds.H_SM + Ds.S16;
		}

		@Override
		protected void layout() {
			float bw = button.prefWidth();
			button.setBounds(x + (w - bw) / 2, y + Ds.S8, bw, Ds.H_SM);
		}
	}

	/**
	 * Files {@code b} in its group: a message before the group's last waits in {@code grouped}; the last one takes them, and
	 * shows the time of whichever is pointed at in its own time slot (the same place as every time: audit C20), so no tooltip
	 * ever covers the next message.
	 */
	private static void group(List<Bubble> grouped, Bubble b) {
		if (!b.endsClear()) {
			grouped.add(b);
			return;
		}
		for (Bubble earlier : grouped) {
			earlier.tooltip(null);
			b.slotFor.add(earlier);
		}
		grouped.clear();
	}

	/**
	 * One message: theirs on the left (their face beside the last of a group), yours on the right; the time under the last of a
	 * group, any other's in a tooltip over it. Links show in the accent colour (underlined under the pointer) and open through
	 * Minecraft's link confirmation. A received message that looks private shows hidden until Show; one of yours that didn't go
	 * reads "Not sent" with Retry under it.
	 */
	private final class Bubble extends Pressable implements Tail {
		private final boolean mine;
		private final @Nullable String face;
		private final boolean sensitive;
		private final String key;
		private final Wrap text;
		/** The body with colour emoji (Noto atlas), when it has any: drawn by the chat engine's EmojiInline. */
		private final EmojiInline.@Nullable Block inline;
		private final TextLine probe = new TextLine(DsType.BODY, "Ag");
		private final Wrap hidden = new Wrap(DsType.BODY, "Message hidden: may contain personal info");
		private final TextLine show = new TextLine(DsType.LABEL, "Show");
		private final @Nullable TextLine under;
		/** This message's own time, shown in its group's slot while it is pointed at. */
		private final TextLine ownTime;
		/** The group's earlier messages whose time this one's slot shows when they are pointed at ({@link #group}). */
		final List<Bubble> slotFor = new ArrayList<>();
		private final @Nullable Pending pendingMessage;
		private final @Nullable RetryLink retry;
		private final boolean lastOfGroup;
		/** Whether the body has a link (then a press on one opens it). */
		private final boolean linked;
		/** Each wrapped line cut at its links, by the line's text ({@link #NO_LINKS}: none). */
		private final Map<String, LinkLine> linkLines = new HashMap<>();
		/** The links drawn last frame: x, y, w, h (units) each, and their addresses. */
		private float[] linkRects = new float[8];
		private String[] linkUrls = new String[2];
		private int linkCount;
		private @Nullable String pressedLink;
		private float bubbleW;
		private float bubbleH;

		Bubble(boolean mine, @Nullable String face, String body, boolean sensitive, String key, @Nullable String under, String hoverTime,
			@Nullable Pending pendingMessage, boolean lastOfGroup) {
			super(null);
			this.mine = mine;
			this.face = face;
			this.sensitive = sensitive;
			this.key = key;
			this.text = new Wrap(DsType.BODY, body);
			this.inline = EmojiInline.hasEmoji(DsType.BODY, body) ? new EmojiInline.Block(DsType.BODY, body) : null;
			this.under = under == null || under.isEmpty() ? null : new TextLine(DsType.CAPTION, under);
			this.ownTime = new TextLine(DsType.CAPTION, hoverTime);
			this.pendingMessage = pendingMessage;
			this.lastOfGroup = lastOfGroup;
			this.linked = inline == null && LINK.matcher(body).find();
			this.retry = pendingMessage != null && pendingMessage.failed ? add(new RetryLink(this::retry)) : null;
			setAction(this::clicked);
			name(veiled() ? "Message hidden: may contain personal info. Show" : body);
			if (this.under == null && !hoverTime.isEmpty()) {
				// The same time as under a group's last message, over this one while the pointer is on it.
				tooltip(hoverTime);
			}
		}

		/** Hidden now: a received message that looked private, not shown yet (yours were sent knowingly: they show). */
		private boolean veiled() {
			return sensitive && !mine && !revealed.contains(key);
		}

		/** A received private one toggles hidden and shown; one that didn't go tries again. */
		private boolean actionable() {
			return sensitive && !mine || pendingMessage != null && pendingMessage.failed;
		}

		private void retry() {
			if (pendingMessage != null && pendingMessage.failed) {
				deliver(pendingMessage);
				shownKey = "";
			}
		}

		private void clicked() {
			String url = pressedLink;
			pressedLink = null;
			if (url != null) {
				page.openLink(url);
			} else if (pendingMessage != null && pendingMessage.failed) {
				retry();
			} else if (sensitive && !mine) {
				if (!revealed.remove(key)) {
					revealed.add(key);
				}
				shownKey = "";
			} else if (linkCount > 0) {
				// Enter on a message with a link: its first link.
				page.openLink(linkUrls[0]);
			}
		}

		@Override
		public boolean interactive() {
			return true;
		}

		@Override
		public boolean focusable() {
			return sensitive && !mine || linked;
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			String link = linkAt(mx, my);
			if (link == null && !actionable() || !super.mouseDown(mx, my, button)) {
				// A plain message (or another button): nothing to press, no click sound, no capture.
				pressedLink = null;
				return false;
			}
			pressedLink = link;
			return true;
		}

		@Override
		public boolean endsClear() {
			return under != null;
		}

		private @Nullable String linkAt(float mx, float my) {
			for (int i = 0; i < linkCount; i++) {
				float lx = linkRects[i * 4];
				float ly = linkRects[i * 4 + 1];
				if (mx >= lx && my >= ly && mx < lx + linkRects[i * 4 + 2] && my < ly + linkRects[i * 4 + 3]) {
					return linkUrls[i];
				}
			}
			return null;
		}

		private void addLink(float lx, float ly, float lw, float lh, String url) {
			if (linkCount * 4 + 4 > linkRects.length) {
				linkRects = java.util.Arrays.copyOf(linkRects, linkRects.length * 2);
				linkUrls = java.util.Arrays.copyOf(linkUrls, linkUrls.length * 2);
			}
			linkRects[linkCount * 4] = lx;
			linkRects[linkCount * 4 + 1] = ly;
			linkRects[linkCount * 4 + 2] = lw;
			linkRects[linkCount * 4 + 3] = lh;
			linkUrls[linkCount] = url;
			linkCount++;
		}

		private float maxText(float width) {
			float bubble = Math.min(Math.min(340, room(width)), (width - FACE - Ds.S8) * 0.7F);
			return Math.max(80, bubble - 2 * BUBBLE_PAD_X);
		}

		private float textHeight(Canvas m, float max) {
			if (veiled()) {
				return hidden.height(m, max) + DsType.lineHeight(DsType.LABEL);
			}
			if (inline != null) {
				return inline.lines(m, Math.max(1, m.px(max))).size() * text.lineHeight();
			}
			return text.height(m, max);
		}

		@Override
		public float prefHeight(float width) {
			return textHeight(measure(), maxText(width)) + 2 * BUBBLE_PAD_Y + (under != null ? underH() : 0) + (lastOfGroup ? Ds.S4 : 0);
		}

		private float bubbleX() {
			return mine ? x + w - bubbleW : x + Ds.S8 + FACE + Ds.S8;
		}

		@Override
		protected void layout() {
			Canvas m = measure();
			float max = maxText(w);
			float textW = 0;
			int maxPx = Math.max(1, m.px(max));
			if (veiled()) {
				for (TextLine l : hidden.lines(m, maxPx)) {
					textW = Math.max(textW, DsPaint.width(m, l));
				}
				textW = Math.max(textW, DsPaint.width(m, show));
			} else if (inline != null) {
				textW = inline.width(m, maxPx) / m.unitScale();
			} else {
				for (TextLine l : text.lines(m, maxPx)) {
					textW = Math.max(textW, DsPaint.width(m, l));
				}
			}
			bubbleW = Math.min(max, textW) + 2 * BUBBLE_PAD_X;
			bubbleH = textHeight(m, max) + 2 * BUBBLE_PAD_Y;
			if (retry != null) {
				// Its word ends where the other times do; the 28 px hit area is centred on the time slot (a little into the bubble,
				// which retries too, and the row's own space below).
				float rw = retry.prefWidth();
				retry.setBounds(x + w - Ds.S4 + RetryLink.SIDE - rw, y + bubbleH + underH() / 2 - RetryLink.HIT / 2, rw, RetryLink.HIT);
			}
		}

		@Override
		protected void tooltipAnchor(float[] out) {
			out[0] = bubbleX();
			out[1] = y;
			out[2] = bubbleW;
			out[3] = bubbleH;
		}

		@Override
		protected void paint(Canvas c) {
			float max = maxText(w);
			float bx = bubbleX();
			float rad = Math.min(Ds.S16, bubbleH / 2);
			boolean failed = pendingMessage != null && pendingMessage.failed;
			boolean sending = pendingMessage != null && !failed;
			boolean veiled = veiled();
			int fill = mine ? DsTheme.ACCENT_SOFT : DsTheme.SURFACE_2;
			if (failed) {
				fill = DsTheme.DANGER_SOFT;
			}
			if (actionable()) {
				fill = DsTheme.mix(fill, DsTheme.HOVER | 0xFF000000, hover * 0.25F);
			}
			// A received private message shown on request keeps a danger edge; yours (sent knowingly) look like any other.
			int border = failed ? DsTheme.alpha(DsTheme.DANGER, 0.5F) : sensitive && !mine && !veiled ? DsTheme.alpha(DsTheme.DANGER, 0.45F) : 0;
			DsPaint.surface(c, bx, y, bubbleW, bubbleH, rad, fill, border);
			linkCount = 0;
			if (veiled) {
				hidden.paint(c, bx + BUBBLE_PAD_X, y + BUBBLE_PAD_Y, max, DsTheme.TEXT_2);
				float sy = y + BUBBLE_PAD_Y + hidden.height(c, max) + DsType.lineHeight(DsType.LABEL) / 2;
				DsPaint.text(c, show, bx + BUBBLE_PAD_X, sy, 0, DsTheme.ACCENT_TEXT);
				if (hover > 0.5F) {
					underline(c, show, bx + BUBBLE_PAD_X, sy, DsTheme.ACCENT_TEXT);
				}
			} else if (inline != null) {
				float pitch = text.lineHeight();
				int maxPx = Math.max(1, c.px(max));
				inline.draw(c, c.px(bx + BUBBLE_PAD_X), c.baselineFor(probe, c.px(y + BUBBLE_PAD_Y + pitch / 2)), c.px(pitch),
					sending ? DsTheme.TEXT_2 : DsTheme.TEXT, maxPx, 0);
			} else {
				paintText(c, bx + BUBBLE_PAD_X, y + BUBBLE_PAD_Y, max, sending ? DsTheme.TEXT_2 : DsTheme.TEXT);
			}
			if (!mine && face != null && lastOfGroup) {
				DsAvatar.paintFace(c, face, false, x + Ds.S8, y + bubbleH - FACE, FACE);
			}
			if (under != null) {
				float uy = y + bubbleH + underH() / 2;
				int ink = failed ? DsTheme.DANGER : DsTheme.TEXT_3;
				TextLine slot = under;
				for (Bubble earlier : slotFor) {
					if (earlier.hover > 0.5F && !earlier.ownTime.text().isEmpty()) {
						// An earlier message of this group is pointed at: its time, in the group's slot.
						slot = earlier.ownTime;
						ink = DsTheme.TEXT_2;
					}
				}
				if (retry != null) {
					DsPaint.textRight(c, slot, retry.x(), uy, w / 2, ink);
				} else if (mine) {
					DsPaint.textRight(c, slot, x + w - Ds.S4, uy, w / 2, ink);
				} else {
					DsPaint.text(c, slot, bx + Ds.S4, uy, w / 2, ink);
				}
			}
			DsPaint.focusRing(c, bx, y, bubbleW, bubbleH, rad, focus);
		}

		/** The body as {@link Wrap#paint} draws it, with each link in the accent colour (underlined under the pointer). */
		private void paintText(Canvas c, float x0, float y0, float max, int ink) {
			List<TextLine> shown = text.lines(c, Math.max(1, c.px(max)));
			float pitch = text.lineHeight();
			KitScreen s = linked && hovered() ? screen() : null;
			float mx = s != null ? s.mouseX() : Float.NaN;
			float my = s != null ? s.mouseY() : Float.NaN;
			for (int i = 0; i < shown.size(); i++) {
				TextLine line = shown.get(i);
				int base = c.baselineFor(line, c.px(y0 + pitch * i + pitch / 2));
				int px = c.px(x0);
				LinkLine cut = linked ? linkLines.computeIfAbsent(line.text(), t -> linkLine(text.face(), t)) : NO_LINKS;
				if (cut == NO_LINKS) {
					c.text(line, px, base, ink);
					continue;
				}
				TextLine[] pieces = cut.pieces();
				for (int k = 0; k < pieces.length; k++) {
					int pw = c.width(pieces[k]);
					if ((k & 1) == 1) {
						float lx = px / c.unitScale();
						float lw = pw / c.unitScale();
						float ly = y0 + pitch * i;
						addLink(lx, ly, lw, pitch, cut.urls()[k / 2]);
						c.text(pieces[k], px, base, DsTheme.ACCENT_TEXT);
						if (mx >= lx && mx < lx + lw && my >= ly && my < ly + pitch) {
							c.fill(px, base + 1, px + pw, base + 1 + DsPaint.hairline(c), DsTheme.ACCENT_TEXT);
						}
					} else if (pw > 0) {
						c.text(pieces[k], px, base, ink);
					}
					px += pw;
				}
			}
		}
	}

	/** One wrapped line cut at its links: plain and link pieces in turn (even: plain, maybe empty; odd: a link), and the links' addresses. */
	private record LinkLine(TextLine[] pieces, String[] urls) {
	}

	private static final LinkLine NO_LINKS = new LinkLine(new TextLine[0], new String[0]);

	/** {@code line} cut at its links ({@link #NO_LINKS}: none). A link's trailing full stop, comma or bracket isn't part of it. */
	private static LinkLine linkLine(FontFace face, String line) {
		List<String> parts = new ArrayList<>();
		List<String> urls = new ArrayList<>();
		cutLinks(line, parts, urls);
		if (urls.isEmpty()) {
			return NO_LINKS;
		}
		TextLine[] pieces = new TextLine[parts.size()];
		for (int i = 0; i < pieces.length; i++) {
			pieces[i] = new TextLine(face, parts.get(i));
		}
		return new LinkLine(pieces, urls.toArray(new String[0]));
	}

	/**
	 * Cuts {@code text} into plain and link parts in turn (even: plain, maybe empty; odd: a link) and each link's address (https://
	 * added when it has no scheme). Pure.
	 */
	static void cutLinks(String text, List<String> parts, List<String> urls) {
		Matcher m = LINK.matcher(text);
		int at = 0;
		while (m.find()) {
			int start = m.start();
			int end = m.end();
			while (end > start && ".,!?;:)]}'\"".indexOf(text.charAt(end - 1)) >= 0) {
				end--;
			}
			if (end <= start || start < at) {
				continue;
			}
			String link = text.substring(start, end);
			parts.add(text.substring(at, start));
			parts.add(link);
			urls.add(link.regionMatches(true, 0, "http://", 0, 7) || link.regionMatches(true, 0, "https://", 0, 8) ? link : "https://" + link);
			at = end;
		}
		if (!urls.isEmpty()) {
			parts.add(text.substring(at));
		}
	}

	/** A 1 px line under {@code line} drawn at ({@code x}, centre {@code cy}): a text button or link under the pointer. */
	private static void underline(Canvas c, TextLine line, float x, float cy, int argb) {
		int base = c.baselineFor(line, c.px(cy));
		int x0 = c.px(x);
		c.fill(x0, base + 1, x0 + c.width(line), base + 1 + DsPaint.hairline(c), argb);
	}

	/** "Retry" under a message that didn't go: accent words, underlined under the pointer, the time slot's height to press. */
	private static final class RetryLink extends Pressable {
		/** The space either side of the word that still presses it. */
		static final float SIDE = Ds.S8;
		/** The height that presses it (28 px). */
		static final float HIT = 14;
		private final TextLine label = new TextLine(DsType.LABEL, "Retry");

		RetryLink(Runnable action) {
			super(action);
			name("Retry sending");
		}

		@Override
		public float prefWidth() {
			return DsPaint.width(measure(), label) + 2 * SIDE;
		}

		@Override
		protected void paint(Canvas c) {
			float cy = y + h / 2;
			float tx = x + SIDE;
			DsPaint.text(c, label, tx, cy, 0, DsTheme.ACCENT_TEXT);
			if (hover > 0.5F) {
				underline(c, label, tx, cy, DsTheme.ACCENT_TEXT);
			}
			DsPaint.focusRing(c, x, y, w, h, Ds.rControl(), focus);
		}
	}

	/** A row whose bottom is clear space (the time slot under a group, a day line): the chat's end view may start just below it. */
	private interface Tail {
		boolean endsClear();
	}

	/**
	 * The column with the scroll bar's strip always kept at its right: laid out {@link ScrollView#GUTTER} narrower than the view
	 * whether or not the chat scrolls, so bubbles and times never move when the bar comes or goes.
	 */
	private final class Gutter extends Node {
		private final Node inner;

		Gutter(Node inner) {
			this.inner = add(inner);
		}

		private float innerW(float width) {
			// view is null only while the chat itself is being built (DsScroll's constructor).
			return view == null ? width : Math.max(0, Math.min(width, view.width() - ScrollView.GUTTER));
		}

		@Override
		public float prefHeight(float width) {
			return inner.prefHeight(innerW(width));
		}

		@Override
		protected void layout() {
			float iw = innerW(w);
			inner.setBounds(x, y, iw, inner.prefHeight(iw));
		}
	}

	/**
	 * The space after the last row that lets the chat, scrolled to its end, start on a message boundary: the view's top fade then
	 * falls on the clear space under a group, never across a bubble. At most {@link #SETTLE_MAX}; none when the chat fits.
	 */
	private final class Settle extends Node {
		@Override
		public float prefHeight(float width) {
			int n = column.childCount();
			float[] tops = new float[n];
			int count = 0;
			float at = 0;
			boolean clear = false;
			for (int i = 0; i < n; i++) {
				Node child = column.child(i);
				if (child == this) {
					break;
				}
				if (!child.visible()) {
					continue;
				}
				if (clear) {
					tops[count++] = at;
				}
				at += child.prefHeight(width) + COLUMN_GAP;
				clear = !(child instanceof Tail) || ((Tail) child).endsClear();
			}
			// Scrolled to the end, the view's top is at (at + this) - view height; put it FADE above a row that follows clear space.
			float end = at - view.height();
			if (end <= 0) {
				return 0;
			}
			for (int i = 0; i < count; i++) {
				float extra = tops[i] - FADE - end;
				if (extra >= 0) {
					return extra <= SETTLE_MAX ? extra : 0;
				}
			}
			return 0;
		}
	}

	/** A picture, file card or upload in the chat, on the sender's side (their face beside theirs), with its time under it. */
	private static final class FileRow extends Node implements Tail {
		private final Node card;
		private final boolean mine;
		private final @Nullable String face;
		private final @Nullable TextLine under;
		private final boolean showFace;

		FileRow(Node card, boolean mine, @Nullable String face, @Nullable String under, boolean showFace) {
			this.card = add(card);
			this.mine = mine;
			this.face = face;
			this.under = under == null || under.isEmpty() ? null : new TextLine(DsType.CAPTION, under);
			this.showFace = showFace;
		}

		@Override
		public boolean endsClear() {
			return under != null;
		}

		private float cardW(float width) {
			return Math.min(Math.min(card.prefWidth(), room(width)), Math.max(160, (width - FACE - Ds.S8) * 0.7F));
		}

		@Override
		public float prefHeight(float width) {
			return card.prefHeight(cardW(width)) + (under != null ? underH() : 0) + Ds.S4;
		}

		@Override
		protected void layout() {
			float cw = cardW(w);
			float ch = card.prefHeight(cw);
			card.setBounds(mine ? x + w - cw : x + Ds.S8 + FACE + Ds.S8, y, cw, ch);
		}

		@Override
		protected void paint(Canvas c) {
			if (face != null && showFace) {
				DsAvatar.paintFace(c, face, false, x + Ds.S8, card.y() + card.height() - FACE, FACE);
			}
			if (under != null) {
				float uy = card.y() + card.height() + underH() / 2;
				if (mine) {
					DsPaint.textRight(c, under, x + w - Ds.S4, uy, w / 2, DsTheme.TEXT_3);
				} else {
					DsPaint.text(c, under, card.x() + Ds.S4, uy, w / 2, DsTheme.TEXT_3);
				}
			}
		}
	}

	/** One row in the "…" menu (the kit's popover look: its label; a danger action in the danger ink, text only). */
	private static final class MenuItem extends Pressable {
		private final TextLine label;

		MenuItem(String text, Runnable action) {
			super(action);
			this.label = new TextLine(DsType.LABEL, text);
			name(text);
		}

		@Override
		public float prefHeight(float width) {
			return Ds.H_MD + Ds.S8;
		}

		@Override
		protected void paint(Canvas c) {
			float ix = x + Ds.S4;
			float iw = w - Ds.S8;
			float iy = y + Ds.S4;
			float ih = h - Ds.S8;
			DsPaint.surface(c, ix, iy, iw, ih, Ds.rControl(), DsTheme.alpha(DsTheme.HOVER, hover), 0);
			float cy = y + h / 2;
			DsPaint.text(c, label, ix + Ds.S8, cy, iw - Ds.S16, DsTheme.DANGER);
			DsPaint.focusRing(c, ix, iy, iw, ih, Ds.rControl(), focus);
		}
	}

	/**
	 * A world invite (invite-message.md section 4, direction A picture 31): the world's name over "Friends only · closes in 2 hr 39
	 * min" (worked out from the invite's expiry, again every minute), then Join (this game, same version; Minecraft's own connect
	 * screen) or "Needs <mc>", and Copy address (the address itself is never shown); "This world is closed" once it expired or the
	 * host closed it; the player's own as "You invited <friend> to <world>", without the buttons. The time under it is the chat's
	 * own (with Sent or Seen on your last message).
	 */
	private final class InviteRow extends Node implements Tail {
		private final ChatInvite invite;
		private final boolean mine;
		private final boolean open;
		private final TextLine title;
		private final TextLine meta = new TextLine(DsType.CAPTION, "");
		private final @Nullable TextLine under;
		private final @Nullable DsButton join;
		private final @Nullable DsButton copy;
		private final @Nullable String face;
		private long shownMinute = Long.MIN_VALUE;

		InviteRow(ChatInvite invite, boolean mine, boolean open, Friend friend, @Nullable String under) {
			this.invite = invite;
			this.mine = mine;
			this.open = open;
			this.face = mine ? null : friend.uuid();
			title = new TextLine(DsType.LABEL, mine ? "You invited " + friend.name() + " to " + invite.world() : invite.world());
			refreshMeta(System.currentTimeMillis());
			this.under = under == null || under.isEmpty() ? null : new TextLine(DsType.CAPTION, under);
			if (open && !mine) {
				boolean sameVersion = invite.mc().equals(MenuHost.minecraftVersion());
				DsButton b = new DsButton(sameVersion ? "Join" : "Needs " + invite.mc(), DsButton.Kind.PRIMARY,
					() -> page.join(invite.world(), invite.address())).size(DsButton.Size.SM);
				b.name("Join " + invite.world());
				if (!sameVersion) {
					b.setDisabled("This world runs on Minecraft " + invite.mc() + ". Start Minecraft " + invite.mc() + " from Flint to join.");
				}
				join = add(b);
				DsButton c = new DsButton("Copy address", DsButton.Kind.SECONDARY, () -> {
					Services.setClipboard(invite.address());
					page.say("Address copied", false);
				}).size(DsButton.Size.SM);
				c.name("Copy the address of " + invite.world());
				copy = add(c);
			} else {
				join = null;
				copy = null;
			}
		}

		/** "Friends only · closes in 2 hr 39 min", "Closes in 12 min", or "This world is closed", for {@code now}. */
		private void refreshMeta(long now) {
			long minute = now / 60_000L;
			if (minute == shownMinute) {
				return;
			}
			shownMinute = minute;
			String left = ChatInvite.remaining(invite.expires(), now);
			meta.set(!open ? "This world is closed" : invite.friendsOnly() ? "Friends only · closes in " + left : "Closes in " + left);
		}

		@Override
		public boolean endsClear() {
			return under != null;
		}

		private float cardW(float width) {
			return Math.min(room(width), Math.max(224, Math.min(330, (width - FACE - Ds.S8) * 0.7F)));
		}

		private float headH() {
			return Math.max(Ds.H_MD, DsType.lineHeight(DsType.LABEL) + DsType.lineHeight(DsType.CAPTION));
		}

		private float cardH() {
			float hgt = INVITE_PAD + headH();
			if (join != null) {
				hgt += Ds.S8 + Ds.H_SM;
			}
			return hgt + INVITE_PAD;
		}

		@Override
		public float prefHeight(float width) {
			return cardH() + (under != null ? underH() : 0) + Ds.S4;
		}

		private float cardX() {
			return mine ? x + w - cardW(w) : x + Ds.S8 + FACE + Ds.S8;
		}

		@Override
		protected void layout() {
			if (join != null && copy != null) {
				float cx = cardX();
				float inner = cardW(w) - 2 * INVITE_PAD;
				float by = y + INVITE_PAD + headH() + Ds.S8;
				// Copy address keeps its whole label; Join (the primary) takes the rest.
				float cw = Math.min(copy.prefWidth(), inner * 0.55F);
				copy.setBounds(cx + INVITE_PAD + inner - cw, by, cw, Ds.H_SM);
				join.setBounds(cx + INVITE_PAD, by, Math.max(0, inner - cw - Ds.S8), Ds.H_SM);
			}
		}

		@Override
		protected void paint(Canvas c) {
			refreshMeta(System.currentTimeMillis());
			float cw = cardW(w);
			float cx = cardX();
			float ch = cardH();
			DsPaint.surface(c, cx, y, cw, ch, Ds.rCard(), mine ? DsTheme.ACCENT_SOFT : DsTheme.SURFACE_2, DsTheme.LINE);
			float ix = cx + INVITE_PAD;
			float hc = y + INVITE_PAD + headH() / 2;
			// Text only (owner rule: no decorative icon or tinted tile); a closed invite's title is muted.
			FriendsPage.twoLines(c, title, meta, ix, hc, cw - 2 * INVITE_PAD, open ? DsTheme.TEXT : DsTheme.TEXT_2, DsTheme.TEXT_2);
			if (face != null && under != null) {
				DsAvatar.paintFace(c, face, false, x + Ds.S8, y + ch - FACE, FACE);
			}
			if (under != null) {
				float uy = y + ch + underH() / 2;
				if (mine) {
					DsPaint.textRight(c, under, x + w - Ds.S4, uy, w / 2, DsTheme.TEXT_3);
				} else {
					DsPaint.text(c, under, cx + Ds.S4, uy, w / 2, DsTheme.TEXT_3);
				}
			}
		}
	}
}
