package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.ChatCalculator;
import com.flintclient.client.control.feature.ChatStack;
import com.flintclient.client.control.model.RgbSetting;
import com.flintclient.client.control.model.mods.UtilityMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ChatMessage;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.Window;
import net.minecraft.text.Formatting;
import net.minecraft.text.LiteralText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.text.TranslatableText;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/**
 * Custom Chat on 1.8.9, as on the other lines: each message on its way into the chat window gets its timestamp, its repeat count
 * (the earlier copy is taken out, "(2)", "(3)"...), its mention colour and "Name: message" without the angle brackets; chat keeps the
 * scrollback chosen (and, asked to, its history across worlds until you quit); the window takes the chosen background colour, can
 * be moved, hidden with a key, and new messages slide up and fade in. Right click (or Ctrl + right click) copies a message; a line
 * typed as {@code =2+2*3} is worked out on your screen and never sent.
 *
 * <p>Decorating and wrapping happen once per message: each wrapped line's drawing (the timestamp in its own colour, the rest in
 * the mention colour) is worked out when the line is made and only looked up per frame. Nothing is allocated per frame.
 */
public final class Chat extends Module {
	public final Setting.Bool noBrackets = bool(UtilityMods.Chat.NO_BRACKETS);
	public final Setting.Key toggleChat = key(UtilityMods.Chat.TOGGLE_KEY);
	public final Setting.Color background = color(UtilityMods.Chat.BACKGROUND);
	public final Setting.Bool smooth = bool(UtilityMods.Chat.SMOOTH);
	public final Setting.Int smoothTime = integer(UtilityMods.Chat.SMOOTH_TIME);
	public final Setting.Bool calc = bool(UtilityMods.Chat.CALC);
	public final Setting.Int calcPlaces = integer(UtilityMods.Chat.CALC_PLACES);
	public final Setting.Choice calcInput = option(UtilityMods.Chat.CALC_INPUT);
	public final Setting.Choice calcOutput = option(UtilityMods.Chat.CALC_OUTPUT);
	public final Setting.Choice calcError = option(UtilityMods.Chat.CALC_ERROR);
	public final Setting.Bool timestamps = bool(UtilityMods.Chat.TIMESTAMPS);
	public final Setting.Choice timeFormat = option(UtilityMods.Chat.TIME_FORMAT);
	public final Setting.Choice timeBrackets = option(UtilityMods.Chat.TIME_BRACKETS);
	public final Setting.Color timeColor = color(UtilityMods.Chat.TIME_COLOR);
	public final Setting.Bool sessionMarkers = bool(UtilityMods.Chat.SESSION_MARKERS);
	public final Setting.Bool stack = bool(UtilityMods.Chat.STACK);
	public final Setting.Bool consecutive = bool(UtilityMods.Chat.CONSECUTIVE);
	public final Setting.Choice history = option(UtilityMods.Chat.HISTORY);
	public final Setting.Bool keep = bool(UtilityMods.Chat.KEEP);
	public final Setting.Choice copy = option(UtilityMods.Chat.COPY);
	public final Setting.Bool mentions = bool(UtilityMods.Chat.MENTIONS);
	public final Setting.Color mentionColor = color(UtilityMods.Chat.MENTION_COLOR);
	public final Setting.Int moveX = integer(UtilityMods.Chat.MOVE_X);
	public final Setting.Int moveY = integer(UtilityMods.Chat.MOVE_Y);
	public final Setting.Bool drafts = bool(UtilityMods.Chat.DRAFTS);
	/** Keep unsent text: what you typed and didn't send, for the next time chat opens (shared with the other lines). */
	private final com.flintclient.client.control.feature.ChatDrafts draft = new com.flintclient.client.control.feature.ChatDrafts();
	private boolean escapeWas;

	private static final DateTimeFormatter H24 = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
	private static final DateTimeFormatter H12 = DateTimeFormatter.ofPattern("h:mm a", Locale.ROOT);
	private static final DateTimeFormatter SECONDS = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);
	/** One chat line's height before the chat scale (1.8.9 has no line spacing option). */
	private static final int LINE = 9;

	/** What Flint added to a message: its timestamp (null: none), whether it mentions you, and its text as sent. */
	private static final class Meta {
		final String stamp;
		final boolean mention;
		final String plain;

		Meta(String stamp, boolean mention, String plain) {
			this.stamp = stamp;
			this.mention = mention;
			this.plain = plain;
		}
	}

	/** How one wrapped line is drawn: its message, and (worked out once) its timestamp and the rest of its text. */
	private static final class Line {
		final Text parent;
		final Meta meta;
		/** The timestamp drawn in its own colour (only on a message's first line), or null. */
		String stamp;
		int stampWidth;
		/** The text after it (the whole line without a timestamp), its colour codes taken out for a mention. */
		String rest;

		Line(Text parent, Meta meta) {
			this.parent = parent;
			this.meta = meta;
		}
	}

	/** The chat window's line under a point (its mixin). */
	public interface Lines {
		ChatMessage flint$lineAt(int mouseX, int mouseY);
	}

	private final ChatStack stacks = new ChatStack();
	private final Map<Text, Meta> metas = new IdentityHashMap<Text, Meta>();
	private final Map<ChatMessage, Line> lines = new IdentityHashMap<ChatMessage, Line>();
	/** The message being added (its decoration, and the stacking key), until Minecraft has wrapped it. */
	private Meta pending;
	private String pendingPlain;
	private boolean hidden;
	private boolean toggleWas;
	// Sliding in.
	private long slideStart;
	private float slideFrom;
	private Text sliding;
	/** The line being drawn (from the render loop), and its fade. */
	private Line drawing;
	private float drawingFade = 1;
	private boolean clipped;
	/** The GUI scale, read once a tick (1.8.9 works it out by making a Window). */
	private int guiScale = 2;

	public Chat() {
		super(UtilityMods.Chat.ID, "customchat");
		// Chat Shortcuts: read straight from the shared state (the shared menu edits it).
		reads(UtilityMods.Chat.SHORTCUTS);
	}

	@Override
	protected void onDisable() {
		stacks.clear();
		sliding = null;
		hidden = false;
	}

	@Override
	public void tick() {
		Minecraft mc = Minecraft.getInstance();
		guiScale = new Window(mc).getScale();
		// Keep unsent text: a second Escape just after the one that closed chat throws the kept text away.
		// (A new press only: the one that closed chat is still held as chat closes. The pause menu may already be open by now.)
		boolean escape = Keyboard.isKeyDown(Keyboard.KEY_ESCAPE);
		if (escape && !escapeWas && !(mc.screen instanceof net.minecraft.client.gui.screen.game.ChatScreen) && enabled() && drafts.on()) {
			draft.secondEscape(System.currentTimeMillis());
		}
		escapeWas = escape;
		int code = toggleChat.code();
		boolean held = code != 0 && mc.screen == null && (code > 0 ? Keyboard.isKeyDown(code) : Mouse.isButtonDown(code + 100));
		if (held && !toggleWas) {
			hidden = !hidden;
		}
		toggleWas = held;
		if (code == 0) {
			hidden = false;
		}
	}

	// ---------- a message comes in ----------

	/** A message on its way into the chat window: what to show instead (often itself). {@code shown}: the chat's messages. */
	public Text incoming(Text message, List<ChatMessage> shown, List<ChatMessage> trimmed) {
		pending = null;
		pendingPlain = null;
		if (!enabled() || message == null) {
			return message;
		}
		Text body = noBrackets.on() ? withoutBrackets(message) : message;
		String plain = body.getString();
		int count = 1;
		boolean stacking = stack.on() && !plain.trim().isEmpty();
		if (stacking) {
			Object previous = stacks.accept(plain, consecutive.on());
			count = stacks.count();
			if (previous != null) {
				remove((Text) previous, shown, trimmed);
			}
		}
		if (count > 1) {
			body = body.copy();
			LiteralText repeat = new LiteralText(" (" + count + ")");
			repeat.setStyle(new Style().setColor(Formatting.GRAY));
			body.append(repeat);
		}
		boolean mention = mentions.on() && mentionsMe(plain, playerName());
		String stamp = null;
		if (timestamps.on()) {
			stamp = stamp(timeFormat.index(), timeBrackets.index(), LocalTime.now()) + " ";
			// Grey as a text style too, so a stamped message still reads right with the mod switched off later.
			LiteralText time = new LiteralText(stamp);
			time.setStyle(new Style().setColor(Formatting.GRAY));
			LiteralText line = new LiteralText("");
			line.append(time);
			line.append(body);
			body = line;
		}
		pending = new Meta(stamp, mention, plain);
		pendingPlain = stacking ? plain : null;
		return body;
	}

	/** Joined a world or a server (the login packet, game thread): Session markers puts a line in chat with the time. */
	public void sessionStarted() {
		if (!enabled() || !sessionMarkers.on()) {
			return;
		}
		String time = stamp(timeFormat.index(), com.flintclient.client.control.feature.ChatStamps.NONE, LocalTime.now());
		Minecraft.getInstance().gui.getChat().addMessage(new LiteralText("§7" +com.flintclient.client.control.feature.ChatStamps.sessionLine(time)));
	}

	/** "[14:05]", "[2:05 PM]" or "[14:05:09]" (Timestamp format's three choices). */
	public static String stamp(int format, LocalTime time) {
		return stamp(format, com.flintclient.client.control.feature.ChatStamps.SQUARE, time);
	}

	/** The stamp in Timestamp brackets' choice: "[14:05]", "(14:05)" or a bare "14:05". */
	public static String stamp(int format, int brackets, LocalTime time) {
		DateTimeFormatter f = format == 1 ? H12 : format == 2 ? SECONDS : H24;
		return com.flintclient.client.control.feature.ChatStamps.wrap(time.format(f), brackets);
	}

	/** Takes the earlier copy of a repeated message out of the chat, with its wrapped lines. */
	private void remove(Text previous, List<ChatMessage> shown, List<ChatMessage> trimmed) {
		for (int i = 0; i < shown.size(); i++) {
			if (shown.get(i).getText() == previous) {
				shown.remove(i);
				break;
			}
		}
		for (int i = trimmed.size() - 1; i >= 0; i--) {
			Line line = lines.get(trimmed.get(i));
			if (line != null && line.parent == previous) {
				lines.remove(trimmed.remove(i));
			}
		}
		metas.remove(previous);
		if (sliding == previous) {
			sliding = null;
		}
	}

	/**
	 * Minecraft has wrapped {@code text} into new lines at the front of {@code trimmed} ({@code refresh}: re-wrapping a kept
	 * message, not a new one). Each new line's drawing is worked out now; a new message starts sliding in.
	 */
	public void wrapped(Text text, boolean refresh, List<ChatMessage> trimmed, List<ChatMessage> shown, int scroll) {
		Meta meta;
		if (!refresh) {
			meta = pending;
			pending = null;
			if (meta != null) {
				metas.put(text, meta);
				if (pendingPlain != null) {
					stacks.shown(pendingPlain, text);
				}
			}
		} else {
			meta = metas.get(text);
		}
		int count = 0;
		while (count < trimmed.size() && !lines.containsKey(trimmed.get(count))) {
			count++;
		}
		Meta use = meta != null ? meta : new Meta(null, false, text.getString());
		for (int i = 0; i < count; i++) {
			ChatMessage m = trimmed.get(i);
			Line line = new Line(text, use);
			// The message's first line is the one added first: the deepest of the new ones.
			String formatted = m.getText().getFormattedString();
			int at = i == count - 1 && use.stamp != null ? stampAt(formatted, use.stamp) : -1;
			if (at >= 0) {
				line.stamp = use.stamp;
				line.stampWidth = Minecraft.getInstance().textRenderer.getWidth(use.stamp);
				// Colour codes before it (Minecraft's wrapping adds some) stay with the rest.
				formatted = formatted.substring(0, at) + formatted.substring(at + use.stamp.length());
			}
			line.rest = use.mention ? Formatting.strip(formatted) : formatted;
			lines.put(m, line);
		}
		if (lines.size() > 2 * trimmed.size() + 200) {
			lines.keySet().retainAll(java.util.Collections.newSetFromMap(identity(trimmed)));
		}
		if (metas.size() > 2 * shown.size() + 200) {
			Map<Text, Boolean> keepTexts = new IdentityHashMap<Text, Boolean>();
			for (ChatMessage m : shown) {
				keepTexts.put(m.getText(), Boolean.TRUE);
			}
			metas.keySet().retainAll(keepTexts.keySet());
		}
		if (!refresh && count > 0 && enabled() && smooth.on() && scroll == 0 && !com.flintclient.client.ui.kit.Kit.reduced()) {
			float line = LINE * Minecraft.getInstance().options.chatScale;
			slideFrom = Math.min(slide() + count * line, 10 * line);
			slideStart = System.nanoTime();
			sliding = text;
		}
	}

	/** Where {@code stamp} starts in a wrapped line's formatted text: after any colour codes only; -1 when it doesn't. */
	static int stampAt(String formatted, String stamp) {
		int i = 0;
		while (i + 1 < formatted.length() && formatted.charAt(i) == '\u00a7') {
			i += 2;
		}
		return formatted.startsWith(stamp, i) ? i : -1;
	}

	private static Map<ChatMessage, Boolean> identity(List<ChatMessage> list) {
		Map<ChatMessage, Boolean> out = new IdentityHashMap<ChatMessage, Boolean>();
		for (ChatMessage m : list) {
			out.put(m, Boolean.TRUE);
		}
		return out;
	}

	/** A standard player chat line ("<Name> message", 1.8.9's chat.type.text) as "Name: message"; anything else as it is. */
	static Text withoutBrackets(Text line) {
		if (line instanceof TranslatableText) {
			TranslatableText t = (TranslatableText) line;
			Object[] args = t.getArgs();
			if ("chat.type.text".equals(t.getKey()) && args.length == 2) {
				LiteralText out = new LiteralText("");
				out.setStyle(line.getStyle().deepCopy());
				out.append(args[0] instanceof Text ? (Text) args[0] : new LiteralText(String.valueOf(args[0])));
				out.append(": ");
				out.append(args[1] instanceof Text ? (Text) args[1] : new LiteralText(String.valueOf(args[1])));
				for (Text sibling : line.getSiblings()) {
					out.append(sibling);
				}
				return out;
			}
		}
		return line;
	}

	private static String playerName() {
		Minecraft mc = Minecraft.getInstance();
		return mc.player != null ? mc.player.getName() : mc.getSession().getUsername();
	}

	/** Whether {@code text} contains {@code name} as a whole word (any case). */
	public static boolean mentionsMe(String text, String name) {
		if (name == null || name.isEmpty()) {
			return false;
		}
		String lower = text.toLowerCase(Locale.ROOT);
		String me = name.toLowerCase(Locale.ROOT);
		int at = lower.indexOf(me);
		while (at >= 0) {
			boolean startOk = at == 0 || !Character.isLetterOrDigit(lower.charAt(at - 1)) && lower.charAt(at - 1) != '_';
			int end = at + me.length();
			boolean endOk = end >= lower.length() || !Character.isLetterOrDigit(lower.charAt(end)) && lower.charAt(end) != '_';
			if (startOk && endOk) {
				return true;
			}
			at = lower.indexOf(me, at + 1);
		}
		return false;
	}

	// ---------- what chat keeps ----------

	/** How many messages (and lines) chat keeps: vanilla's 100, or the scrollback chosen. */
	public int historyLimit(int vanilla) {
		return enabled() ? limit(history.index(), vanilla) : vanilla;
	}

	/** Scrollback's choice {@code index} (100, 500, 1000, 5000) as a count. */
	public static int limit(int index, int vanilla) {
		switch (index) {
			case 1:
				return 500;
			case 2:
				return 1000;
			case 3:
				return 5000;
			default:
				return vanilla;
		}
	}

	/** Whether going back to the title screen keeps the chat. */
	public boolean keepHistory() {
		return enabled() && keep.on();
	}

	// ---------- drawing ----------

	/** Whether the chat on the HUD is hidden by the Toggle chat key (the open chat always shows). */
	public boolean hideOnHud(boolean focused) {
		return enabled() && hidden && !focused;
	}

	/** Before the chat's lines are drawn (after Minecraft moved to the chat's corner): moved, slid, and clipped while sliding. */
	public void beginDraw() {
		drawing = null;
		if (!enabled()) {
			return;
		}
		float slide = slide();
		int x = moveX.value();
		int y = moveY.value();
		if (x != 0 || slide != 0 || y != 0) {
			net.minecraft.client.render.platform.GlStateManager.translatef(x, slide - y, 0);
		}
		if (slide > 0) {
			// New lines come up from under the chat's bottom edge, not over the hotbar.
			Minecraft mc = Minecraft.getInstance();
			GL11.glEnable(GL11.GL_SCISSOR_TEST);
			// In window pixels at the scale the GUI is laid out at (a half step's own, not the whole one), into the sharp GUI's
			// target when it is bound.
			double scale = com.flintclient.legacy.GuiScale189.fractional();
			int bottom = scale > 0 ? com.flintclient.legacy.GuiScale189.pixels(28 + y, scale) : (28 + y) * guiScale;
			com.flintclient.legacy.mods.SharpGui189.scissor(0, bottom, mc.width, mc.height);
			clipped = true;
		}
	}

	/** After them. */
	public void endDraw() {
		drawing = null;
		if (clipped) {
			GL11.glDisable(GL11.GL_SCISSOR_TEST);
			com.flintclient.legacy.mods.SharpGui189.scissorOff();
			clipped = false;
		}
	}

	/** The line about to be drawn. */
	public void line(ChatMessage message) {
		if (!enabled()) {
			drawing = null;
			return;
		}
		drawing = lines.get(message);
		drawingFade = drawing != null && sliding != null && drawing.parent == sliding ? easeOut(progress()) : 1;
	}

	/** A line's background colour: the chosen colour at Minecraft's opacity (none when Transparent), faded as it slides in. */
	public int background(int vanilla) {
		if (!enabled()) {
			return vanilla;
		}
		int rgb = state().rgb(UtilityMods.Chat.BACKGROUND);
		if (RgbSetting.isClear(rgb)) {
			return 0;
		}
		int alpha = Math.round((vanilla >>> 24) * drawingFade);
		return alpha << 24 | rgb & 0xFFFFFF;
	}

	/** Draws the current line's text: its timestamp in its colour, the rest in the mention colour, both faded as it slides in. */
	public int draw(TextRenderer font, String text, float x, float y, int color) {
		Line line = drawing;
		if (line == null) {
			return font.drawWithShadow(text, x, y, color);
		}
		int alpha = Math.round((color >>> 24) * drawingFade);
		if (alpha < 4) {
			// The font draws alpha 0 as opaque: an all but invisible line isn't drawn.
			return 0;
		}
		boolean colors = Minecraft.getInstance().options.chatColors;
		if (line.stamp != null) {
			font.drawWithShadow(line.stamp, x, y, alpha << 24 | timeColor.rgb());
			x += line.stampWidth;
		}
		if (line.meta.mention) {
			return font.drawWithShadow(line.rest, x, y, alpha << 24 | mentionColor.rgb());
		}
		if (line.stamp == null && !colors) {
			return font.drawWithShadow(text, x, y, alpha << 24 | color & 0xFFFFFF);
		}
		return font.drawWithShadow(colors ? line.rest : Formatting.strip(line.rest), x, y, alpha << 24 | color & 0xFFFFFF);
	}

	private float progress() {
		if (sliding == null) {
			return 1;
		}
		float t = (System.nanoTime() - slideStart) / 1e6F / Math.max(1, smoothTime.value());
		if (t >= 1) {
			sliding = null;
			return 1;
		}
		return Math.max(0, t);
	}

	/** How far below its place the chat is drawn now, GUI pixels (0 once settled). */
	float slide() {
		float p = progress();
		return p >= 1 ? 0 : slideFrom * (1 - easeOut(p));
	}

	static float easeOut(float t) {
		float r = 1 - t;
		return 1 - r * r * r;
	}

	// ---------- the open chat ----------

	/** Where chat's mouse position (GUI pixels from its corner) lands, with the chat moved. */
	public int mouseX(int x) {
		return enabled() ? x - moveX.value() : x;
	}

	public int mouseY(int y) {
		return enabled() ? y - moveY.value() : y;
	}

	/**
	 * A click in the open chat: Copy on click (right click, or with Ctrl) copies the message under the pointer, as it was sent.
	 * True when it was used. {@code lineAt}: the chat's line under the pointer, or null.
	 */
	public boolean click(int button, boolean control, ChatMessage lineAt) {
		int mode = copy.index();
		if (!enabled() || mode == 0 || button != 1 || mode == 1 && !control || lineAt == null) {
			return false;
		}
		Line line = lines.get(lineAt);
		String text = line != null ? line.meta.plain : Formatting.strip(lineAt.getText().getFormattedString());
		net.minecraft.client.gui.screen.Screen.setClipboard(text);
		Minecraft.getInstance().gui.setOverlayMessage("Message copied", false);
		return true;
	}

	/** Chat opened with {@code initial} in its box: the kept text to put there instead, or null to leave it. */
	public String chatOpened(String initial) {
		if (!enabled() || !drafts.on()) {
			draft.clear();
			return null;
		}
		return draft.restore(initial == null ? "" : initial);
	}

	/** Chat closed with {@code text} in its box: kept for next time (unless it was just sent). */
	public void chatClosed(String text) {
		if (enabled() && drafts.on() && text != null) {
			draft.closed(text, System.currentTimeMillis());
		}
	}

	/** Escape pressed in chat (it closes chat). */
	public void chatEscape() {
		draft.escape(System.currentTimeMillis());
	}

	/** A line sent from chat: not kept. */
	public void chatSent(String line) {
		draft.sent(line == null ? "" : line);
	}

	/** Chat Shortcuts: the line as it is sent, its shortcuts grown into their text (as typed when none apply or the mod is off). */
	public String shortcuts(String line) {
		if (line == null || !enabled()) {
			return line;
		}
		return com.flintclient.client.control.feature.ChatShortcuts.expand(line, state().text(UtilityMods.Chat.SHORTCUTS));
	}

	/** A line sent from chat: a sum is worked out and shown in your chat instead of being sent. True when it was. */
	public boolean submit(String line, boolean toHistory) {
		String text = line.trim();
		if (!enabled() || !calc.on() || !ChatCalculator.isSum(text)) {
			return false;
		}
		Minecraft mc = Minecraft.getInstance();
		ChatCalculator.Position at = mc.player == null ? ChatCalculator.Position.ORIGIN
			: new ChatCalculator.Position(mc.player.x, mc.player.y, mc.player.z);
		List<ChatCalculator.Result> results = ChatCalculator.solve(text, at);
		if (ChatCalculator.chatAfterAll(text, results)) {
			return false;
		}
		net.minecraft.client.gui.chat.ChatGui chat = mc.gui.getChat();
		if (toHistory) {
			chat.addRecentMessage(text);
		}
		int places = calcPlaces.value();
		for (ChatCalculator.Result result : results) {
			LiteralText shown = styled(result.sum(), calcInput.index());
			if (result.error() == null) {
				shown.append(styled(" = " + ChatCalculator.format(result.value(), places), calcOutput.index()));
			} else {
				shown.append(styled("  " + result.error(), calcError.index()));
			}
			chat.addMessage(shown);
		}
		return true;
	}

	private static LiteralText styled(String text, int color) {
		LiteralText out = new LiteralText(text);
		Formatting[] all = Formatting.values();
		out.setStyle(new Style().setColor(color >= 0 && color < 16 ? all[color] : Formatting.WHITE));
		return out;
	}

	/** For the menu's FPS checks and the QA tour: how many wrapped lines Flint knows. */
	public int knownLines() {
		return lines.size();
	}
}
