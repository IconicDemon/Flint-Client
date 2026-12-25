package com.flintclient.client.control.rshift;

import com.flintclient.client.module.social.FriendsClient;
import com.flintclient.client.platform.Faces;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.ui.FlintScreens;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsScreen;
import com.flintclient.client.ui.kit.ds.DsSound;
import com.flintclient.client.ui.kit.ds.DsTopBar;
import java.util.function.BiConsumer;
import org.jspecify.annotations.Nullable;

/**
 * Flint Friends in the game (1.0.9, direction A pictures 30-35): under the kit's one top bar ({@link DsTopBar}, Social
 * selected), the Friends page ({@link FriendsPage}): the list on the left and the Social home, the requests or a conversation
 * beside it, for the account the game plays as. Opened from Flint's main menu, the pause screen and Right Shift; everything
 * it shows and does goes through the Flint app that started the game ({@link FriendsClient}). Same page on every Minecraft
 * line. Esc closes the top popover, sheet or dialog first, then the page, back to where it was opened from. The kit draws the
 * open and close motion.
 */
public final class FlintFriendsScreen extends DsScreen implements FriendsPage.Host {
	/** The top bar's tabs, the same as every full-screen Flint activity's (direction A). */
	public static final String[] TABS = {"Home", "Mods", "HUD Editor", "Settings", "Cosmetics", "Store", "Social"};
	public static final DsIcon[] TAB_ICONS = {DsIcon.HOME, DsIcon.LAYOUT_GRID, DsIcon.ARROWS_MOVE, DsIcon.SETTINGS, DsIcon.SHIRT,
		DsIcon.BUILDING_STORE, DsIcon.USERS};
	public static final int SOCIAL = 6;
	/**
	 * Where another tab goes (tab index, this screen's parent): set by the Right Shift menu's shell when it has one; until then
	 * Home, Mods and Settings open the Flint menu, HUD Editor its HUD page, Cosmetics and Store theirs.
	 */
	public static volatile @Nullable BiConsumer<Integer, @Nullable Object> navigator;

	private final @Nullable Object parent;
	private final FriendsPage page;
	private @Nullable DsTopBar bar;
	private boolean opened;
	private boolean closeSounded;

	private FlintFriendsScreen(@Nullable Object parent) {
		super("Friends", 300, 170);
		this.parent = parent;
		this.page = new FriendsPage(FriendsClient.get(FlintFriendsScreen::playing), this,
			MenuHost.minecraftFriends() ? () -> MenuHost.openMinecraftFriends(this) : null);
	}

	/** The Friends page over {@code parent} (an engine screen, or null for the game). */
	public static FlintFriendsScreen friends(@Nullable Object parent) {
		return new FlintFriendsScreen(parent);
	}

	/** The Friends page on its Requests, over {@code parent} (null: the game): a friend request's toast answered with the menu key. */
	public static FlintFriendsScreen requests(@Nullable Object parent) {
		FlintFriendsScreen screen = new FlintFriendsScreen(parent);
		screen.page.openRequests();
		return screen;
	}

	/** The account the game plays as. */
	public static @Nullable String playing() {
		try {
			return Faces.ownId();
		} catch (RuntimeException | LinkageError e) {
			return null;
		}
	}

	@Override
	protected void build(Node root) {
		root.add(page);
		bar = root.add(new DsTopBar(TABS, TAB_ICONS, SOCIAL, this::tab).onClose(this::closeRequested));
		// The Social tab keeps its badge's slot from the start, so the tab row never moves when the count comes (audit C2).
		bar.tabs().badge(SOCIAL, 0);
	}

	/** Another tab: the page changes (the page cue), and this screen hands over without its own close cue. */
	private void tab(int index) {
		if (index == SOCIAL) {
			return;
		}
		DsSound.page();
		// The tab's screen takes over as a tab switch (no fade of the backdrop or bar; its content slides in from that side).
		handoff(Integer.compare(index, SOCIAL));
		closeSounded = true;
		BiConsumer<Integer, @Nullable Object> to = navigator;
		try {
			if (to != null) {
				to.accept(index, parent);
				return;
			}
			// The Right Shift menu the player picked (RightShiftMenu): the Flint menu's tab, or the 1.0.8 HUD page and window.
			switch (index) {
				// Today's HUD editor in both looks (the Old menu's HUDS button opens it too).
				case 2 -> MenuHost.show(new HudPageScreen(parent));
				case 4 -> FlintScreens.openCosmetics(parent);
				case 5 -> FlintScreens.openStore(parent);
				default -> {
					if (index == 0 && parent instanceof ClassicHudScreen) {
						// Home in the Old menu: the 1.0.8 HUD page this was opened from.
						MenuHost.show(parent);
						return;
					}
					if (index == 1) {
						ModMenuScreen.showMods();
					} else if (index == 3) {
						FlintMenu.nextSettings(null);
					}
					MenuHost.show(RightShiftMenu.window(parent));
				}
			}
		} catch (RuntimeException | LinkageError e) {
			com.flintclient.client.FlintLog.LOGGER.warn("Flint: couldn't open the {} tab", TABS[index], e);
		}
	}

	@Override
	protected void layoutContent(float width, float height) {
		if (bar != null) {
			bar.setBounds(0, 0, width, DsTopBar.HEIGHT);
		}
		float m = width < 760 ? Ds.S24 : Ds.PAGE_MARGIN;
		float top = DsTopBar.HEIGHT + m;
		page.setBounds(m, top, Math.max(0, width - 2 * m), Math.max(0, height - top - m));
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
		page.step();
		if (bar != null) {
			// The Social tab's count: what the Friends button counts (requests waiting, unread messages, an unmuted group's too),
			// as a number in the accent chip; nothing when there are none (no "live" dot: audit C1).
			com.flintclient.client.module.social.SocialLink.Friends f = page.friends();
			int news = f == null ? 0 : Math.max(0, f.badge());
			if (news != shownNews) {
				shownNews = news;
				bar.tabs().badge(SOCIAL, news);
			}
		}
	}

	private int shownNews;

	@Override
	protected void initialFocus(boolean keyboard) {
	}

	@Override
	protected void closeRequested() {
		if (!closeSounded) {
			closeSounded = true;
			com.flintclient.client.control.sound.MenuSounds.play(com.flintclient.client.control.sound.MenuSounds.closeCue(MenuParent.menu(parent)));
		}
		super.closeRequested();
	}

	/** After the fade: back to the screen it was opened from. */
	@Override
	protected void finishClose() {
		if (hostIsShown()) {
			hostShow(parent);
		}
	}

	@Override
	public DsScreen screen() {
		return this;
	}

	/** Opens {@code url} in the browser (Minecraft asks first, as everywhere). */
	@Override
	public void openLink(String url) {
		try {
			MenuHost.openLink(this, url);
		} catch (RuntimeException | LinkageError e) {
			com.flintclient.client.FlintLog.LOGGER.warn("Flint: couldn't open {}", url, e);
		}
	}

	/** Joins {@code address} from an invite card (Minecraft's own connection screen; back here if it fails). */
	@Override
	public void join(String world, String address) {
		try {
			MenuHost.joinServer(this, world, address);
		} catch (RuntimeException | LinkageError e) {
			com.flintclient.client.FlintLog.LOGGER.warn("Flint: couldn't join {}", address, e);
		}
	}
}
