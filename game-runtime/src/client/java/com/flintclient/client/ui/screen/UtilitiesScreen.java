package com.flintclient.client.ui.screen;

import com.flintclient.client.ui.widget.MenuButton;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.gui.screens.CreditsAndAttributionScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.AccessibilityOptionsScreen;
import net.minecraft.client.gui.screens.options.LanguageSelectScreen;
import net.minecraft.network.chat.Component;

/** Quick access to useful game utilities. Every entry opens a real Minecraft screen or folder. */
public final class UtilitiesScreen extends FlintPageScreen {
	private static final int ROW_W = 200;
	private static final int ROW_H = 20;
	private static final int GAP = 4;
	/** Between groups: room for the group's caption above its first row. */
	private static final int GROUP_GAP = 24;
	private static final int CAPTION_UP = 8;

	/** The groups' captions and where they sit (menu units), laid out with the rows. */
	private final java.util.List<com.flintclient.client.render.TextLine> captions = new java.util.ArrayList<>();
	private final java.util.List<int[]> captionAt = new java.util.ArrayList<>();

	public UtilitiesScreen(Screen parent) {
		super(parent, Component.translatable("flintclient.menu.utilities"));
	}

	@Override
	protected void initPage(int contentTop) {
		Path game = minecraft.gameDirectory.toPath();
		// Grouped (1.0.9): Minecraft's own Language and Accessibility screens, the main menu's sizes, the folders, and the credits
		// (Minecraft's own Credits and Attribution, then Flint's credits and licences). No Library row (owner round 6).
		Group[] groups = {
			new Group("flintclient.utilities.group.game", new Row[] {
				new Row("flintclient.utilities.language", com.flintclient.client.ui.kit.ds.DsIcon.LANGUAGE,
					() -> minecraft.gui.setScreen(new LanguageSelectScreen(this, minecraft.options, minecraft.getLanguageManager()))),
				new Row("flintclient.utilities.accessibility", com.flintclient.client.ui.kit.ds.DsIcon.ACCESSIBLE, () -> minecraft.gui.setScreen(new AccessibilityOptionsScreen(this, minecraft.options))),
			}),
			new Group("flintclient.utilities.group.menu", new Row[] {
				// Daily rewards (owner 12-21: the daily Merit claim stays on the main menu; only the winter entries went): the
				// rewards window; "Ready" here and the dot on the title's Utilities while today's reward waits.
				new Row(Component.translatable("flintclient.utilities.dailyRewards"), com.flintclient.client.ui.kit.ds.DsIcon.GIFT,
					() -> com.flintclient.client.platform.MenuHost.show(new com.flintclient.client.control.rshift.DailyRewardsScreen(this)), () -> false,
					() -> dailyReady() ? Component.translatable("flintclient.utilities.ready").getString() : "").pixel("nav_gift"),
				// The main menu's part sizes, shown live on the menu this page was opened from.
				new Row("flintclient.utilities.menuSizes", com.flintclient.client.ui.kit.ds.DsIcon.ARROWS_MAXIMIZE,
					() -> minecraft.gui.setScreen(new MenuSizesScreen(this, parent instanceof FlintTitleScreen || parent instanceof FlintTitleScreenOld ? (com.flintclient.client.compat.TitleScreenBase) parent : null))),
			}),
			new Group("flintclient.utilities.group.folders", new Row[] {
				new Row("flintclient.utilities.gameFolder", com.flintclient.client.ui.kit.ds.DsIcon.FOLDER, () -> open(game)),
				new Row("flintclient.utilities.modsFolder", com.flintclient.client.ui.kit.ds.DsIcon.FOLDER, () -> open(game.resolve("mods"))),
				new Row("flintclient.utilities.packsFolder", com.flintclient.client.ui.kit.ds.DsIcon.FOLDER, () -> open(minecraft.getResourcePackDirectory())),
			}),
			new Group("flintclient.utilities.group.about", new Row[] {
				// What's new (1.0.9: no card on the title screen): a dot here and on Utilities until this version's is opened.
				whatsNew(),
				new Row("flintclient.utilities.credits", com.flintclient.client.ui.kit.ds.DsIcon.USERS,
					() -> minecraft.gui.setScreen(new CreditsAndAttributionScreen(this))).pixel("nav_friends"),
				new Row("flintclient.utilities.flintCredits", com.flintclient.client.ui.kit.ds.DsIcon.FLINT,
					() -> minecraft.gui.setScreen(new FlintCreditsScreen(this))),
			}),
		};
		for (int g = 0; g < groups.length; g++) {
			// A row that isn't there (no notes for this version) is left out.
			groups[g] = new Group(groups[g].key, java.util.Arrays.stream(groups[g].rows).filter(java.util.Objects::nonNull).toArray(Row[]::new));
		}
		int rows = 0;
		for (Group group : groups) {
			rows += group.rows.length;
		}
		int total = rows * ROW_H + (rows - groups.length) * GAP + groups.length * GROUP_GAP;
		int y = Math.max(contentTop, (height - total) / 2);
		int x = (width - ROW_W) / 2;
		captions.clear();
		captionAt.clear();
		MenuButton first = null;
		for (Group group : groups) {
			y += GROUP_GAP;
			captions.add(com.flintclient.client.ui.kit.ds.DsType.line(com.flintclient.client.ui.kit.ds.DsType.CAPTION,
				Component.translatable(group.key).getString()));
			captionAt.add(new int[] {x, y - CAPTION_UP});
			for (int i = 0; i < group.rows.length; i++) {
				Row row = group.rows[i];
				MenuButton button = addRenderableWidget(new MenuButton(row.label, row.icon, MenuButton.Style.NEUTRAL, row.action));
				button.dot(row.dot);
				if (row.pixel != null) {
					button.pixelIcon(row.pixel);
				}
				button.status(row.status);
				actions.put(row.label.getString(), row.action);
				button.setRectangle(ROW_W, ROW_H, x, y);
				y += ROW_H + (i < group.rows.length - 1 ? GAP : 0);
				if (first == null) {
					first = button;
				}
			}
		}
		setInitialFocus(first);
	}

	@Override
	protected void paintPage(com.flintclient.client.render.Canvas c) {
		for (int i = 0; i < captions.size(); i++) {
			int[] at = captionAt.get(i);
			com.flintclient.client.ui.kit.ds.DsPaint.text(c, captions.get(i), at[0] + 2, at[1], ROW_W, com.flintclient.client.ui.kit.ds.DsTheme.TEXT_3);
		}
	}

	/** Whether today's daily reward waits to be claimed (the title's Utilities dot and this page's "Ready"). */
	public static boolean dailyReady() {
		try {
			return com.flintclient.client.control.feature.DailyRewards.get().claimable(System.currentTimeMillis());
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}

	/** Each row's action by its words, for {@link #qaPress}. */
	private final java.util.Map<String, Runnable> actions = new java.util.HashMap<>();

	/**
	 * QA only (a tour's {@code call com.flintclient.client.ui.screen.UtilitiesScreen.qaPress Daily_rewards}; {@code _} for a
	 * space): runs the shown Utilities page's row with those words, as a click on it would (for a line whose harness can't point
	 * at a Flint row).
	 */
	public static String qaPress(String words) {
		String wanted = words.replace('_', ' ');
		if (!(net.minecraft.client.Minecraft.getInstance().gui.screen() instanceof UtilitiesScreen page)) {
			return "no Utilities page shown";
		}
		Runnable action = page.actions.get(wanted);
		if (action == null) {
			return "no row " + wanted;
		}
		action.run();
		return "pressed " + wanted;
	}

	/**
	 * QA only: opens Utilities over the shown title screen, as its top-right button does (for a line whose harness can't point
	 * at it).
	 */
	public static String qaOpen() {
		net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
		if (!(mc.gui.screen() instanceof FlintTitleScreen title)) {
			return "no Flint title shown";
		}
		mc.gui.setScreen(new UtilitiesScreen(title));
		return "utilities open";
	}

	private static void open(Path folder) {
		try {
			Files.createDirectories(folder);
		} catch (Exception ignored) {
			// Opening still works if it already exists; if not, the system reports it.
		}
		com.flintclient.client.compat.McCompat.openPath(folder);
	}

	/** What's new in this version, or null without notes: opening it takes the dots away. */
	private @org.jspecify.annotations.Nullable Row whatsNew() {
		com.flintclient.client.module.news.WhatsNew.Note note = com.flintclient.client.module.news.WhatsNew.current();
		if (note == null) {
			return null;
		}
		return new Row(Component.translatable("flintclient.utilities.whatsNew", note.version()), com.flintclient.client.ui.kit.ds.DsIcon.BOOKS, () -> {
			com.flintclient.client.module.news.WhatsNewSeen.markSeen();
			minecraft.gui.setScreen(new WhatsNewScreen(this, note));
		}, com.flintclient.client.module.news.WhatsNewSeen::unseen).pixel("nav_library");
	}

	/**
	 * A row: its line icon, or Flint's pixel icon ({@code pixel}, textures/gui/navicons) where the set has one (the line icon
	 * then only stands in if the picture can't be read). The set has no folder, language, accessibility or sizes picture yet.
	 */
	private record Row(Component label, com.flintclient.client.ui.kit.ds.DsIcon icon, Runnable action, java.util.function.BooleanSupplier dot,
		java.util.function.Supplier<String> status, @org.jspecify.annotations.Nullable String pixel) {
		Row(Component label, com.flintclient.client.ui.kit.ds.DsIcon icon, Runnable action, java.util.function.BooleanSupplier dot,
			java.util.function.Supplier<String> status) {
			this(label, icon, action, dot, status, null);
		}

		Row(Component label, com.flintclient.client.ui.kit.ds.DsIcon icon, Runnable action, java.util.function.BooleanSupplier dot) {
			this(label, icon, action, dot, () -> "");
		}

		Row pixel(String name) {
			return new Row(label, icon, action, dot, status, name);
		}

		Row(String key, com.flintclient.client.ui.kit.ds.DsIcon icon, Runnable action) {
			this(Component.translatable(key), icon, action, () -> false);
		}
	}

	private record Group(String key, Row[] rows) {
	}
}
