package com.flintclient.client.control.rshift;

import com.flintclient.client.control.rshift.chat.AttachmentNode;
import com.flintclient.client.control.rshift.chat.EmojiPickerNode;
import com.flintclient.client.control.rshift.chat.ScreenshotPickerNode;
import com.flintclient.client.control.rshift.chat.UploadNode;
import com.flintclient.client.module.social.GroupsLink;
import com.flintclient.client.module.social.GroupsLink.Group;
import com.flintclient.client.module.social.GroupsLink.GroupChat;
import com.flintclient.client.module.social.GroupsLink.Groups;
import com.flintclient.client.module.social.GroupsLink.Member;
import com.flintclient.client.module.social.GroupsLink.Message;
import com.flintclient.client.module.social.PrivateText;
import com.flintclient.client.module.social.SocialLink;
import com.flintclient.client.module.social.SocialLink.Friends;
import com.flintclient.client.module.social.chat.ChatFiles;
import com.flintclient.client.module.social.chat.FilePicker;
import com.flintclient.client.platform.HudData;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.EmojiInline;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.Wrap;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsAvatar;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsDialog;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsPopover;
import com.flintclient.client.ui.kit.ds.DsScroll;
import com.flintclient.client.ui.kit.ds.DsTextField;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.jspecify.annotations.Nullable;

/**
 * A group chat (1.0.9 groups, groups-gamelink.md), the friend chat's look ({@link FriendsChat}) for many people: the members'
 * heads stacked (the group's picture), its name and members at the top, and Members (who is in it, their roles); the messages by
 * day, each sender's name over the first bubble of their run and their face beside its last, yours on the right; system lines
 * (joined, left, renamed…) in the contract's words, centred and quiet; "Sending…", "Not sent · Retry", then "Sent" or who has
 * seen your last message; emoji, pictures and files up to 5 MB (the chat engine's own nodes), private messages hidden until
 * clicked. A message goes out with an id of its own, the same on every retry. The group is marked read while its newest message
 * shows. In game a group is read and written in only: making one, adding people, renaming and leaving stay in the Flint app.
 */
final class GroupChatView extends Node {
	private static final float PAD = Ds.S16;
	private static final float FACE = 14;
	private static final float CLUSTER = 24;
	/** A bubble's padding around its text: the friend chat's, grown with the 12-20 type ramp. */
	private static final float BUBBLE_PAD_X = Ds.S16;
	private static final float BUBBLE_PAD_Y = Ds.S12;

	/** The header: the name over the members line, as tall as the friend chat's. Methods, so the class loads without fonts. */
	private static float head() {
		return DsType.lineHeight(DsType.TITLE) + DsType.lineHeight(DsType.BODY) + Ds.S20;
	}

	/** The strip above the composer (the friend chat's typing strip): the two chats line up. */
	private static float strip() {
		return DsType.lineHeight(DsType.CAPTION) + Ds.S8;
	}

	/** The line under a message or file (its time, Sent or Seen by): one caption line and its padding. */
	private static float underH() {
		return DsType.lineHeight(DsType.CAPTION) + Ds.S4;
	}

	/** The widest a card can be in a row {@code width} wide: the room beside the face, the left and right insets kept. */
	private static float room(float width) {
		return Math.max(0, width - 3 * Ds.S8 - FACE);
	}

	/** A message on its way (or one that didn't go). */
	private static final class Pending {
		final String clientId = UUID.randomUUID().toString();
		final String group;
		final String body;
		final boolean sensitive;
		final long at = System.currentTimeMillis();
		boolean failed;

		Pending(String group, String body, boolean sensitive) {
			this.group = group;
			this.body = body;
			this.sensitive = sensitive;
		}
	}

	private final FriendsPage page;
	private final TextLine name = new TextLine(DsType.TITLE, "");
	private final TextLine line = new TextLine(DsType.BODY, "");
	private final DsIconButton back;
	private final DsButton members;
	/** Where the Members list opens from: its right edge on the button's, so it ends with the card (an unpainted spot). */
	private final Node membersEnd;
	/** The Members list's width. */
	private static final float MEMBERS_W = 190;
	private @Nullable DsPopover membersMenu;
	private final FriendsPage.Stack column = new FriendsPage.Stack(Ds.S4 / 2);
	private final DsScroll view;
	private final DsTextField field;
	private final DsIconButton send;
	private final DsIconButton attach;
	private final DsIconButton emoji;
	private @Nullable DsPopover attachMenu;
	private @Nullable DsPopover emojiMenu;
	/** A file the system dialog chose (its own thread), sent from the render thread. */
	private final ConcurrentLinkedQueue<Path> chosen = new ConcurrentLinkedQueue<>();
	private final Map<String, UploadNode> uploadRows = new HashMap<>();

	private @Nullable String group;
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
	/** What the rows are made from, as numbers ({@link #syncMessages}), reused every tick. */
	private final long[] inputKey = new long[14];
	private long lastTheirs;
	private boolean toBottom = true;
	private float keepFromBottom = -1;
	private boolean firstScroll = true;
	private List<String> heads = List.of();
	private @Nullable Group headsFor;

	GroupChatView(FriendsPage page) {
		this.page = page;
		back = add(new DsIconButton(DsIcon.ARROW_LEFT, "Back to Social", page::home).size(DsButton.Size.SM));
		members = add(new DsButton("Members", DsButton.Kind.GHOST, this::openMembers).size(DsButton.Size.SM));
		members.tooltip("Who is in this group");
		members.name("Members");
		membersEnd = add(new Node());
		view = add(new DsScroll(column));
		field = add(new DsTextField("Message the group", SocialLink.MAX_BODY));
		field.name("Message the group");
		field.onSubmit(text -> submit());
		send = add(new DsIconButton(DsIcon.SEND, "Send (Enter)", this::submit).kind(DsButton.Kind.PRIMARY));
		attach = add(new DsIconButton(DsIcon.PAPERCLIP, "Send a screenshot or a file (up to 5 MB)", this::openAttach).kind(DsButton.Kind.GHOST));
		emoji = add(new DsIconButton(DsIcon.MOOD_SMILE, "Emoji", this::openEmoji).kind(DsButton.Kind.GHOST));
	}

	/** Shows group {@code id}'s chat (null: none). */
	void show(@Nullable String id) {
		if (Objects.equals(id, group)) {
			return;
		}
		group = id;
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
		headsFor = null;
		field.setText("");
		column.clearChildren();
		closeMenus();
		invalidate();
	}

	private @Nullable Group current() {
		Friends f = page.friends();
		Groups groups = f == null ? null : f.groups();
		return groups == null || group == null ? null : groups.group(group);
	}

	private @Nullable GroupChat chat() {
		Friends f = page.friends();
		Groups groups = f == null ? null : f.groups();
		return groups == null || groups.chat() == null || !groups.chat().group().equals(group) ? null : groups.chat();
	}

	// ---------- each tick ----------

	/** The latest page once (when Flint has none for this group yet), uploads' progress, and the group marked read. */
	void step() {
		for (Path file; (file = chosen.poll()) != null;) {
			sendFile(file);
		}
		// Uploads' progress, only while one shows (the list is made afresh when asked: not every tick for nothing).
		if (group != null && !uploadRows.isEmpty()) {
			for (SocialLink.Upload u : ChatFiles.get().uploads(group)) {
				UploadNode row = uploadRows.get(u.clientId());
				if (row != null && row.upload() != u) {
					row.set(u);
				}
			}
		}
		Group g = current();
		if (g != null) {
			syncMessages(g);
		}
		SocialLink link = page.link();
		String who = page.client.playing();
		if (g == null || link == null || who == null) {
			return;
		}
		GroupChat chat = chat();
		if (chat != null && !chat.loaded() && !askedLatest) {
			askedLatest = true;
			String id = g.id();
			page.client.run(() -> GroupsLink.history(link, who, id, 0), got -> {
				if (id.equals(group)) {
					for (Message m : got.messages()) {
						older.put(m.id(), m);
					}
					complete = got.complete();
				}
			}, code -> askedLatest = false);
		}
		// Read up to the newest message that isn't the player's, once it shows (the list at its foot) and the game window is focused
		// (the contract's groupRead). A read that fails is asked again a few seconds later.
		long theirs = lastTheirs;
		boolean atNewest = view.model().maxOffset() - view.model().target() < 30;
		long now = System.currentTimeMillis();
		if (g.unread() > 0 && theirs > readUpTo && atNewest && now >= readAgainAt && HudData.windowActive()) {
			long before = readUpTo;
			readUpTo = theirs;
			String id = g.id();
			page.client.run(() -> {
				GroupsLink.read(link, who, id, theirs);
				return true;
			}, done -> {
			}, code -> {
				if (id.equals(group) && readUpTo == theirs) {
					readUpTo = before;
					readAgainAt = System.currentTimeMillis() + FriendsChat.READ_RETRY_MILLIS;
				}
			});
		}
	}

	/** Every message known for this group, by id: older pages, Flint's latest, and sends Flint confirmed. */
	private List<Message> merged() {
		TreeMap<Long, Message> all = new TreeMap<>(older);
		GroupChat chat = chat();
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
		Group g = current();
		if (body.isEmpty() || g == null) {
			return;
		}
		if (body.length() > SocialLink.MAX_BODY) {
			page.say(GroupsLink.errorText("too_long"), true);
			return;
		}
		String to = g.id();
		if (PrivateText.looksPrivate(body)) {
			// Asked first, as in a friend's chat: sent anyway, it shows hidden until clicked.
			page.dsScreen().openDialog(new DsDialog("This looks private",
				"It looks like a password, an email or a card number, and everyone in " + g.name() + " would see it. Send it anyway? It shows hidden until clicked.")
				.secondary("Don't send", null)
				.danger("Send anyway", () -> go(to, body, true)));
			return;
		}
		go(to, body, false);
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
		page.client.run(() -> GroupsLink.send(link, who, message.group, message.body, message.sensitive, message.clientId), sent -> {
			pending.remove(message);
			if (message.group.equals(group)) {
				confirmed.put(sent.id(), sent);
			}
		}, code -> {
			message.failed = true;
			page.say(GroupsLink.errorText(code), true);
		});
	}

	private void loadOlder() {
		SocialLink link = page.link();
		String who = page.client.playing();
		List<Message> all = merged();
		if (link == null || who == null || all.isEmpty() || loadingOlder || group == null) {
			return;
		}
		loadingOlder = true;
		String id = group;
		long before = all.get(0).id();
		page.client.run(() -> GroupsLink.history(link, who, id, before), got -> {
			loadingOlder = false;
			if (id.equals(group)) {
				for (Message m : got.messages()) {
					older.put(m.id(), m);
				}
				complete = got.complete() || got.messages().isEmpty();
				keepFromBottom = view.model().maxOffset() - view.model().offset();
			}
		}, code -> {
			loadingOlder = false;
			page.say(GroupsLink.errorText(code), true);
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
			String next = field.text() + e;
			if (next.length() <= SocialLink.MAX_BODY) {
				field.setText(next);
			}
		}), 300);
	}

	/** Members: who is in the group (owner first, then admins), and where it is managed. View only. */
	private void openMembers() {
		Group g = current();
		if (g == null) {
			return;
		}
		FriendsPage.Stack list = new FriendsPage.Stack(0);
		String me = page.client.playing();
		for (String role : GroupsLink.ROLES) {
			for (Member m : g.members()) {
				if (role.equals(m.role())) {
					list.add(new MemberRow(m, m.uuid().equals(me)));
				}
			}
		}
		list.add(new FriendsPage.NoteRow("Add people, rename the group or leave it in the Flint app."));
		membersMenu = page.dsScreen().popover(membersEnd, list, MEMBERS_W);
	}

	private void closeMenus() {
		for (DsPopover menu : new DsPopover[] {attachMenu, emojiMenu, membersMenu}) {
			if (menu != null) {
				menu.close();
			}
		}
		attachMenu = null;
		emojiMenu = null;
		membersMenu = null;
	}

	/** Sends {@code file} with the line written as its caption; the contract's words when it can't go (5 MB, blocked type…). */
	private void sendFile(Path file) {
		Group g = current();
		String who = page.client.playing();
		if (g == null || who == null) {
			return;
		}
		String id = ChatFiles.get().sendGroup(who, g.id(), file, field.text().trim());
		if (id == null) {
			page.say(ChatFiles.errorText(ChatFiles.get().lastError()), true);
			return;
		}
		field.setText("");
		toBottom = true;
		shownKey = "";
		inputs.reset();
	}

	// ---------- the messages ----------

	/** Makes the message rows again when what they show changed. */
	private void syncMessages(Group g) {
		GroupChat chat = chat();
		int sending = 0;
		int failed = 0;
		long sends = 0;
		for (Pending p : pending) {
			if (p.group.equals(g.id())) {
				sending++;
				failed += p.failed ? 1 : 0;
				sends = sends * 31 + System.identityHashCode(p);
			}
		}
		long reads = 0;
		for (Member m : g.members()) {
			reads = reads * 31 + m.readUpTo() + m.uuid().hashCode();
		}
		// Filled in place each tick (no array per tick); ChatInputs keeps a copy only when it changed.
		long[] k = inputKey;
		k[0] = older.size();
		k[1] = older.isEmpty() ? 0 : older.firstKey();
		k[2] = confirmed.size();
		k[3] = confirmed.isEmpty() ? 0 : confirmed.lastKey();
		k[4] = sending;
		k[5] = failed;
		k[6] = sends;
		k[7] = revealed.size();
		k[8] = revealed.hashCode();
		k[9] = complete ? 1 : 0;
		k[10] = loadingOlder ? 1 : 0;
		k[11] = g.name().hashCode();
		k[12] = reads;
		k[13] = System.currentTimeMillis() / 60_000;
		if (!inputs.changed(chat, k)) {
			return;
		}
		List<Message> all = merged();
		String me = page.client.playing();
		// A send Flint already shows (its clientId came back in the chat) is no longer pending.
		Set<String> landed = new HashSet<>();
		for (Message m : all) {
			if (m.clientId() != null) {
				landed.add(m.clientId());
			}
		}
		pending.removeIf(p -> landed.contains(p.clientId));
		long theirs = 0;
		long lastMine = 0;
		for (Message m : all) {
			if (me != null && me.equals(m.from())) {
				lastMine = m.id();
			} else {
				theirs = Math.max(theirs, m.id());
			}
		}
		lastTheirs = theirs;
		boolean more = !complete && (chat == null || chat.more() || !older.isEmpty() || all.size() >= 30);
		StringBuilder key = new StringBuilder().append(more).append(loadingOlder).append(complete).append(LocalDate.now())
			.append(System.currentTimeMillis() / 60_000).append(reads).append(g.name());
		for (Message m : all) {
			key.append(m.id()).append(m.sensitive() && revealed.contains("m" + m.id()) ? 'v' : '-');
		}
		for (Pending p : pending) {
			if (p.group.equals(g.id())) {
				key.append(p.clientId, 0, 8).append(p.failed).append(p.sensitive && revealed.contains(p.clientId));
			}
		}
		List<SocialLink.Upload> uploads = ChatFiles.get().uploads(g.id());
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
			column.add(new Caption("This is the start of " + g.name() + ". Add people or rename it in the Flint app."));
		}
		boolean waiting = pendingFor(g.id()) > 0;
		LocalDate shownDay = null;
		for (int i = 0; i < all.size(); i++) {
			Message m = all.get(i);
			LocalDate day = dayOf(m);
			if (day != null && !day.equals(shownDay)) {
				column.add(new DayRow(FriendsChat.dayWord(day)));
				shownDay = day;
			}
			if (m.system() != null) {
				column.add(new SystemRow(GroupsLink.systemLine(m.system(), me)));
				continue;
			}
			Message prev = i > 0 ? all.get(i - 1) : null;
			Message next = i + 1 < all.size() ? all.get(i + 1) : null;
			boolean first = !sameRun(prev, m);
			boolean last = !sameRun(m, next);
			boolean mine = me != null && me.equals(m.from());
			if (first && !mine) {
				column.add(new NameRow(m.fromName().isEmpty() ? "Someone" : m.fromName()));
			}
			String under = null;
			if (last) {
				under = FriendsChat.time(m.at());
				if (mine && m.id() == lastMine && !waiting) {
					under = under + " · " + GroupsLink.seenBy(g, m.id(), me);
				}
			}
			String face = mine ? null : m.from();
			if (m.attachment() != null) {
				column.add(new FileRow(new AttachmentNode(me == null ? "" : me, m.attachment()), mine, face, m.body().isEmpty() ? under : null,
					m.body().isEmpty() && last));
				if (!m.body().isEmpty()) {
					column.add(new Bubble(mine, face, m.body(), m.sensitive(), "m" + m.id(), under, FriendsChat.time(m.at()), null, last));
				}
			} else {
				column.add(new Bubble(mine, face, m.body(), m.sensitive(), "m" + m.id(), under, FriendsChat.time(m.at()), null, last));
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
			if (p.group.equals(g.id())) {
				column.add(new Bubble(true, null, p.body, p.sensitive, p.clientId, p.failed ? "Not sent · Click to retry" : "Sending…",
					FriendsChat.time(p.at), p, true));
			}
		}
		if (all.isEmpty() && !waiting) {
			column.add(new Caption((chat != null && chat.loaded()) || complete ? "Say hi to the group." : "Loading the chat…"));
		}
		toBottom = stick && keepFromBottom < 0;
		view.invalidate();
	}

	/** Whether {@code b} continues {@code a}'s run: the same sender within 5 minutes on the same day (a system line breaks it). */
	static boolean sameRun(@Nullable Message a, @Nullable Message b) {
		if (a == null || b == null || a.system() != null || b.system() != null || !Objects.equals(a.from(), b.from())) {
			return false;
		}
		return Math.abs(b.at() - a.at()) <= GroupsLink.RUN_MILLIS && Objects.equals(dayOf(a), dayOf(b));
	}

	private int pendingFor(String id) {
		int n = 0;
		for (Pending p : pending) {
			n += p.group.equals(id) ? 1 : 0;
		}
		return n;
	}

	private static @Nullable LocalDate dayOf(Message m) {
		return m.at() > 0 ? Instant.ofEpochMilli(m.at()).atZone(ZoneId.systemDefault()).toLocalDate() : null;
	}

	// ---------- layout ----------

	@Override
	protected void layout() {
		float head = head();
		float headCy = y + head / 2;
		float right = x + w - PAD;
		float bh = Ds.H_SM;
		back.setBounds(x + PAD - Ds.S4, headCy - bh / 2, back.prefWidth(), bh);
		float mw = members.prefWidth();
		members.setBounds(right - mw, headCy - bh / 2, mw, bh);
		float listW = MEMBERS_W + 2 * Ds.S4;
		membersEnd.setBounds(right - listW, headCy - bh / 2, listW, bh);
		float ch = Ds.H_LG;
		float composerY = y + h - PAD - ch;
		float sw = ch;
		send.setBounds(right - sw, composerY, sw, ch);
		emoji.setBounds(send.x() - Ds.S4 - sw, composerY, sw, ch);
		boolean clip = attach.visible();
		attach.setBounds(x + PAD, composerY, sw, ch);
		float fx = clip ? attach.x() + sw + Ds.S4 : x + PAD;
		field.setBounds(fx, composerY, Math.max(0, emoji.x() - Ds.S4 - fx), ch);
		float listY = y + head + 1;
		float listBottom = composerY - strip();
		view.setBounds(x + Ds.S8, listY, w - Ds.S16, Math.max(0, listBottom - listY));
	}

	// ---------- drawing ----------

	@Override
	protected void paint(Canvas c) {
		DsPaint.elevation(c, x, y, w, h, Ds.rCard(), 1);
		DsPaint.surface(c, x, y, w, h, Ds.rCard(), DsTheme.SURFACE_1, DsTheme.LINE);
		Group g = current();
		boolean open = g != null;
		back.setVisible(open);
		members.setVisible(open);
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
		if (g == null) {
			return;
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
		if (g != headsFor) {
			// A new answer (each is a new record): the heads and the header's words are worked out again, never per frame.
			headsFor = g;
			heads = GroupRow.ids(g.faces(who));
			if (!g.name().equals(name.text())) {
				name.set(g.name());
			}
			String about = GroupRow.members(g) + (g.muted() ? " · Muted" : "") + " · " + names(g, who);
			if (!about.equals(line.text())) {
				line.set(about);
			}
		}
		float head = head();
		float headCy = y + head / 2;
		float fx = back.x() + back.width() + Ds.S8;
		GroupRow.cluster(c, heads, fx, headCy - CLUSTER / 2, CLUSTER, DsTheme.SURFACE_1);
		float tx = fx + CLUSTER + Ds.S12;
		float maxW = members.x() - Ds.S12 - tx;
		float lt = DsType.lineHeight(name.face());
		float lb = DsType.lineHeight(line.face());
		float y0 = headCy - (lt + lb) / 2;
		GroupRow.text(c, name, tx, y0 + lt / 2, maxW, DsTheme.TEXT);
		DsPaint.text(c, line, tx, y0 + lt + lb / 2, maxW, DsTheme.TEXT_3);
		DsPaint.divider(c, x, y + head, w, DsTheme.LINE);
	}

	/** A line's strength in the list's edge fade under which a caption is left out: the outer quarter of the band (eased). */
	static final float LEGIBLE_FADE = 0.16F;

	/**
	 * False for a caption line whose middle is in the outer quarter of the list's edge fade: drawn there it shows as a few faint,
	 * half-clipped glyphs under the header ("8:31 AM" cut in two), so it is left out until it scrolls in.
	 */
	static boolean legible(Canvas c, float cy) {
		return c.fadeAlpha(c.px(cy)) >= LEGIBLE_FADE;
	}

	/** The members' names for the header ("Alex, Kai, You"): the player last, as "You". */
	private static String names(Group g, @Nullable String me) {
		StringBuilder out = new StringBuilder();
		boolean mine = false;
		for (Member m : g.members()) {
			if (m.uuid().equals(me)) {
				mine = true;
				continue;
			}
			if (out.length() > 0) {
				out.append(", ");
			}
			out.append(m.name());
		}
		if (mine) {
			out.append(out.length() > 0 ? ", You" : "You");
		}
		return out.toString();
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

	/** A system line ("Steve added Kai"): centred, small and quiet text, no bubble, so it never reads as someone's message. */
	private static final class SystemRow extends Node {
		private final TextLine label;

		SystemRow(String text) {
			label = new TextLine(DsType.CAPTION, text);
			name(text);
		}

		@Override
		public float prefHeight(float width) {
			return DsType.lineHeight(DsType.CAPTION) + Ds.S12;
		}

		@Override
		protected void paint(Canvas c) {
			if (legible(c, y + h / 2)) {
				DsPaint.textCentered(c, label, x + w / 2, y + h / 2, w - Ds.S32, DsTheme.TEXT_3);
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
			if (legible(c, cy)) {
				DsPaint.textCentered(c, label, x + w / 2, cy, w, DsTheme.TEXT_3);
			}
		}
	}

	/** A sender's name over the first bubble of their run (lined up with the bubble's text). */
	private static final class NameRow extends Node {
		private final TextLine label;

		NameRow(String text) {
			label = new TextLine(DsType.CAPTION, text);
		}

		@Override
		public float prefHeight(float width) {
			return DsType.lineHeight(DsType.CAPTION) + Ds.S8;
		}

		@Override
		protected void paint(Canvas c) {
			float tx = x + Ds.S8 + FACE + Ds.S8 + Ds.S8;
			float cy = y + h - Ds.S4 - DsType.lineHeight(DsType.CAPTION) / 2;
			if (legible(c, cy)) {
				GroupRow.text(c, label, tx, cy, w / 2, DsTheme.TEXT_3);
			}
		}
	}

	/** Load older messages (a page at a time). */
	private final class OlderRow extends Node {
		private final DsButton button;

		OlderRow() {
			button = add(new DsButton(loadingOlder ? "Loading…" : "Load older messages", DsButton.Kind.GHOST, GroupChatView.this::loadOlder)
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

	/** A member in the Members list: face, name ("(you)" marked), and their role in quiet text on the right (Owner, Admin). */
	private static final class MemberRow extends Node {
		private final Member member;
		private final TextLine name;
		private final TextLine role;

		MemberRow(Member member, boolean you) {
			this.member = member;
			this.name = new TextLine(DsType.LABEL, member.name() + (you ? " (you)" : ""));
			this.role = new TextLine(DsType.CAPTION, switch (member.role()) {
				case "owner" -> "Owner";
				case "admin" -> "Admin";
				default -> "";
			});
			name(this.name.text() + (role.text().isEmpty() ? "" : ", " + role.text()));
		}

		@Override
		public float prefHeight(float width) {
			return Math.max(Ds.H_MD, DsType.lineHeight(DsType.LABEL)) + Ds.S8;
		}

		@Override
		protected void paint(Canvas c) {
			float cy = y + h / 2;
			float size = 14;
			DsAvatar.paintFace(c, member.uuid(), false, x + Ds.S8, cy - size / 2, size);
			float tx = x + Ds.S8 + size + Ds.S8;
			float rw = 0;
			if (!role.text().isEmpty()) {
				rw = DsPaint.width(c, role) + Ds.S8;
				DsPaint.textRight(c, role, x + w - Ds.S8, cy, rw, DsTheme.TEXT_3);
			}
			DsPaint.text(c, name, tx, cy, x + w - Ds.S16 - rw - tx, DsTheme.TEXT);
		}
	}

	/**
	 * One message: theirs on the left (the sender's face beside the last of a run), yours on the right; the time under the last of
	 * a run and beside any message on hover. A private one shows hidden until clicked; one that didn't go retries on a click. The
	 * friend chat's bubble, drawn the same way.
	 */
	private final class Bubble extends Pressable {
		private final boolean mine;
		private final @Nullable String face;
		private final boolean sensitive;
		private final String key;
		private final Wrap text;
		/** The body with colour emoji (Noto atlas), when it has any: drawn by the chat engine's EmojiInline. */
		private final EmojiInline.@Nullable Block inline;
		private final TextLine probe = new TextLine(DsType.BODY, "Ag");
		private final Wrap hidden = new Wrap(DsType.BODY, "Hidden: it looked private · Click to show");
		private final @Nullable TextLine under;
		private final TextLine hoverTime;
		private final @Nullable Pending pendingMessage;
		private final boolean lastOfRun;
		private float bubbleW;
		private float bubbleH;

		Bubble(boolean mine, @Nullable String face, String body, boolean sensitive, String key, @Nullable String under, String hoverTime,
			@Nullable Pending pendingMessage, boolean lastOfRun) {
			super(null);
			this.mine = mine;
			this.face = face;
			this.sensitive = sensitive;
			this.key = key;
			this.text = new Wrap(DsType.BODY, body);
			this.inline = EmojiInline.hasEmoji(DsType.BODY, body) ? new EmojiInline.Block(DsType.BODY, body) : null;
			this.under = under == null || under.isEmpty() ? null : new TextLine(DsType.CAPTION, under);
			this.hoverTime = new TextLine(DsType.CAPTION, hoverTime);
			this.pendingMessage = pendingMessage;
			this.lastOfRun = lastOfRun;
			setAction(this::clicked);
			name(sensitive && !revealed.contains(key) ? "Hidden private message" : body);
			if (pendingMessage != null && pendingMessage.failed) {
				tooltip("Not sent. Click to try again");
			}
		}

		private void clicked() {
			if (pendingMessage != null && pendingMessage.failed) {
				deliver(pendingMessage);
				shownKey = "";
				inputs.reset();
			} else if (sensitive) {
				if (!revealed.remove(key)) {
					revealed.add(key);
				}
				shownKey = "";
			}
		}

		@Override
		public boolean interactive() {
			return true;
		}

		@Override
		public boolean focusable() {
			return sensitive || pendingMessage != null && pendingMessage.failed;
		}

		private Wrap shown() {
			return sensitive && !revealed.contains(key) ? hidden : text;
		}

		private float maxText(float width) {
			float bubble = Math.min(Math.min(340, room(width)), (width - FACE - Ds.S8) * 0.7F);
			return Math.max(80, bubble - 2 * BUBBLE_PAD_X);
		}

		private float textHeight(Canvas m, float max) {
			Wrap body = shown();
			if (inline != null && body == text) {
				return inline.lines(m, Math.max(1, m.px(max))).size() * text.lineHeight();
			}
			return body.height(m, max);
		}

		@Override
		public float prefHeight(float width) {
			return textHeight(measure(), maxText(width)) + 2 * BUBBLE_PAD_Y + (under != null ? underH() : 0) + (lastOfRun ? Ds.S4 : 0);
		}

		@Override
		protected void layout() {
			Canvas m = measure();
			Wrap body = shown();
			float max = maxText(w);
			float textW = 0;
			int maxPx = Math.max(1, m.px(max));
			if (inline != null && body == text) {
				textW = inline.width(m, maxPx) / m.unitScale();
			} else {
				for (TextLine l : body.lines(m, maxPx)) {
					textW = Math.max(textW, DsPaint.width(m, l));
				}
			}
			bubbleW = Math.min(max, textW) + 2 * BUBBLE_PAD_X;
			bubbleH = textHeight(m, max) + 2 * BUBBLE_PAD_Y;
		}

		@Override
		protected void paint(Canvas c) {
			Wrap body = shown();
			float max = maxText(w);
			float bx = mine ? x + w - Ds.S8 - bubbleW : x + Ds.S8 + FACE + Ds.S8;
			float rad = Math.min(Ds.S16, bubbleH / 2);
			boolean failed = pendingMessage != null && pendingMessage.failed;
			boolean sending = pendingMessage != null && !failed;
			int fill = mine ? DsTheme.ACCENT_SOFT : DsTheme.SURFACE_2;
			if (failed) {
				fill = DsTheme.DANGER_SOFT;
			}
			if (focusable()) {
				fill = DsTheme.mix(fill, DsTheme.HOVER | 0xFF000000, hover * 0.25F);
			}
			int border = failed ? DsTheme.alpha(DsTheme.DANGER, 0.5F) : sensitive && body == text ? DsTheme.alpha(DsTheme.DANGER, 0.45F) : 0;
			DsPaint.surface(c, bx, y, bubbleW, bubbleH, rad, fill, border);
			boolean veiled = body == hidden;
			int bodyInk = veiled ? DsTheme.TEXT_3 : sending ? DsTheme.TEXT_2 : DsTheme.TEXT;
			if (inline != null && !veiled) {
				float pitch = text.lineHeight();
				int maxPx = Math.max(1, c.px(max));
				inline.draw(c, c.px(bx + BUBBLE_PAD_X), c.baselineFor(probe, c.px(y + BUBBLE_PAD_Y + pitch / 2)), c.px(pitch), bodyInk, maxPx, 0);
			} else {
				body.paint(c, bx + BUBBLE_PAD_X, y + BUBBLE_PAD_Y, max, bodyInk);
			}
			if (!mine && face != null && lastOfRun) {
				DsAvatar.paintFace(c, face, false, x + Ds.S8, y + bubbleH - FACE, FACE);
			}
			if (under != null) {
				float uy = y + bubbleH + underH() / 2;
				int ink = failed ? DsTheme.DANGER : DsTheme.TEXT_3;
				if (legible(c, uy) && mine) {
					DsPaint.textRight(c, under, x + w - Ds.S8 - Ds.S4, uy, w * 0.6F, ink);
				} else if (legible(c, uy)) {
					DsPaint.text(c, under, bx + Ds.S4, uy, w / 2, ink);
				}
			} else if (hover > 0.01F && !hoverTime.text().isEmpty()) {
				int ink = DsTheme.alpha(DsTheme.TEXT_3, Math.min(1, hover));
				float cy = y + bubbleH / 2;
				if (mine) {
					DsPaint.textRight(c, hoverTime, bx - Ds.S8, cy, 60, ink);
				} else {
					DsPaint.text(c, hoverTime, bx + bubbleW + Ds.S8, cy, 60, ink);
				}
			}
			DsPaint.focusRing(c, bx, y, bubbleW, bubbleH, rad, focus);
		}
	}

	/** A picture, file card or upload in the chat, on the sender's side (their face beside theirs), with its time under it. */
	private static final class FileRow extends Node {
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
			card.setBounds(mine ? x + w - Ds.S8 - cw : x + Ds.S8 + FACE + Ds.S8, y, cw, ch);
		}

		@Override
		protected void paint(Canvas c) {
			if (face != null && showFace) {
				DsAvatar.paintFace(c, face, false, x + Ds.S8, card.y() + card.height() - FACE, FACE);
			}
			if (under != null) {
				float uy = card.y() + card.height() + underH() / 2;
				if (legible(c, uy) && mine) {
					DsPaint.textRight(c, under, x + w - Ds.S8 - Ds.S4, uy, w * 0.6F, DsTheme.TEXT_3);
				} else if (legible(c, uy)) {
					DsPaint.text(c, under, card.x() + Ds.S4, uy, w / 2, DsTheme.TEXT_3);
				}
			}
		}
	}
}
