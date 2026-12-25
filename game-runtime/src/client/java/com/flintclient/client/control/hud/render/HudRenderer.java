package com.flintclient.client.control.hud.render;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.hud.Anchor;
import com.flintclient.client.control.hud.HudPlacement;
import com.flintclient.client.control.hud.ScaleSteps;
import com.flintclient.client.control.hud.VanillaAreas;
import com.flintclient.client.control.model.HudThemeId;
import com.flintclient.client.control.model.Layout;
import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.control.model.ModuleId;
import com.flintclient.client.control.model.ModuleRegistry;
import com.flintclient.client.control.model.ModuleSettings;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.HudMods;
import com.flintclient.client.control.model.mods.PlayerMods;
import com.flintclient.client.control.rshift.HudPageScreen;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.platform.HostScreen;
import com.flintclient.client.platform.HudData;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Palette;
import com.flintclient.client.ui.FlintFrame;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Tokens;
import java.lang.ref.WeakReference;
import org.jspecify.annotations.Nullable;

/**
 * Draws the active layout's HUD modules over the game, and the module previews the Control Center and first-time
 * setup show.
 *
 * <p><b>The HUD.</b> {@link #render} runs every frame the HUD is drawn (just before chat; not with F1 or under
 * the loading screen). It skips itself while the F3 overlay is open (unless "Show the HUD with the debug screen"
 * is on) and while the HUD editor is open (the editor draws the modules itself). The enabled modules are kept in
 * an index array rebuilt only when the layout's revision or the active layout changes; their styles are resolved
 * again then and when the GUI scale changes. Each frame each module reads its data, measures itself, is placed by
 * its {@link HudPlacement} (clamped on screen, plain arithmetic) and drawn in whole pixels, between
 * {@code FlintFrame.begin} and {@code FlintFrame.end} so the HUD and a Flint screen in the same frame share the
 * atlas frame. Nothing of Flint's own is allocated per frame in steady state; Minecraft's own render state
 * objects (one per fill, text run, item and sprite, as for its own HUD) are the only allocations.
 *
 * <p><b>Previews</b> use their own set of module views (their eased states and cached text are per surface)
 * and draw at the canvas's unit scale: live data where there is some, em dashes where there isn't.
 *
 * <p><b>For the Control Center</b>: {@link #summary} gives each module's one-line live summary for the module list
 * (refreshed at most four times a second, a new String only when the text changed), {@link #lastRect} where each
 * module was drawn in the last HUD frame, and {@link #setPreviewLayout} lets first-time setup show a layout on the
 * live HUD before it is saved.
 *
 * <p>If drawing the HUD ever throws, the facade turns the HUD path off for the session; this class notes it
 * too, so {@link #hideVanillaEffects} stops hiding Minecraft's effect icons (else effects would vanish from
 * both HUDs). Render thread only.
 */
public final class HudRenderer {
	private static final int MODULES = ModuleRegistry.size();
	private static final int EFFECTS = ModuleRegistry.indexOf(ModuleId.EFFECTS);
	private static final int PING = ModuleRegistry.indexOf(ModuleId.PING);
	private static final int MINIMAP = ModuleRegistry.indexOf(com.flintclient.client.control.model.mods.MapMods.Minimap.ID);
	private static final int MUSIC = ModuleRegistry.indexOf(com.flintclient.client.control.model.mods.MusicMods.MusicPlayer.ID);
	/** Each HUD or editor pass over the modules, and where Ping was drawn in the latest one (GUI units), for Effects to step under it. */
	private static long pass;
	private static long pingPass = -1;
	private static float pingLeft;
	private static float pingTop;
	private static float pingRight;
	private static float pingBottom;
	/** Between Ping's readout and the effect tiles stepping under it. */
	private static final float UNDER_PING_GAP = 2;
	/** Where the effect tiles were drawn in the latest pass (GUI units), for the minimap to step under them. */
	private static long effectsPass = -1;
	private static float effectsLeft;
	private static float effectsTop;
	private static float effectsRight;
	private static float effectsBottom;
	/** The bottom of Minecraft's own second (harmful) line of effect icons: 1 + 26 + 24 units, and a unit of air. */
	private static final float VANILLA_HARMFUL_BOTTOM = 52;
	private static final @Nullable ModuleView[] HUD_VIEWS = views(HudText.HUD);
	private static final @Nullable ModuleView[] PREVIEW_VIEWS = views(HudText.PREVIEW);
	private static final HudPen HUD_PEN = new HudPen(HudText.HUD);
	private static final HudPen PREVIEW_PEN = new HudPen(HudText.PREVIEW);
	private static final HudStyle[] HUD_STYLES = styles();
	private static final HudStyle PREVIEW_STYLE = new HudStyle();
	/** A view's own spot ({@link ModuleView#ownSpot}), GUI units. */
	private static final float[] SPOT = new float[2];
	/** Registry indices of the enabled modules, in registry order (the order they are drawn in). */
	private static final int[] ENABLED = new int[MODULES];
	/** The enabled modules that draw themselves from a hook of their own (Armor): only the menu's preview places them. */
	private static final int[] ENABLED_OWN = new int[MODULES];
	private static int enabledOwnCount;
	/**
	 * The views the menu's preview draws sample values with ({@link HudPreview}), made the first time one is needed: their own
	 * state, so the HUD's views never switch between live and sample data from frame to frame.
	 */
	private static final @Nullable ModuleView[] SAMPLE_VIEWS = new ModuleView[MODULES];

	private static @Nullable Layout bound;
	private static long boundRevision = -1;
	private static int boundSwitches = -1;
	/** The server rules the enabled list was made under ({@code ServerRules.revision}). */
	private static int boundRules = -1;
	private static int boundScale = -1;
	private static int enabledCount;
	private static boolean effectsHideVanilla;
	/** The HUD editor resolved the styles for the layout it edits: the HUD resolves them again before drawing. */
	private static boolean stylesStale;
	/** Drawing the HUD threw: the facade has turned it off, so Minecraft's effect icons must stay. */
	private static boolean failed;
	/** A module view has read from a world since the last {@link #forgetWorld}. */
	private static boolean holdsWorld;

	/** Summaries refresh at most this often. */
	private static final long SUMMARY_NANOS = 250_000_000L;
	private static final char[] SUMMARY_CHARS = new char[64];
	private static final @Nullable String[] SUMMARIES = new String[MODULES];
	private static final long[] SUMMARY_AT = new long[MODULES];
	private static final boolean[] SUMMARY_MADE = new boolean[MODULES];

	/** Where each module was drawn (GUI units: x, y, w, h) and the HUD frame it was drawn in. */
	private static final float[] RECTS = new float[4 * MODULES];
	private static final long[] RECT_FRAME = new long[MODULES];
	/** HUD frames so far (every {@link #render} call, drawn or skipped), and when the last one was. */
	private static long hudFrame;
	private static long hudFrameAt;
	/** A HUD frame older than this is not "the last frame" any more (the HUD stopped: title screen, F1). */
	private static final long RECT_STALE_NANOS = 500_000_000L;

	/** Shown instead of the active layout while set (first-time setup's live preview). */
	private static @Nullable Layout previewLayout;
	/** Client ticks in a row without a Flint screen open while a preview is set, and when one was last seen. */
	private static int previewTicksAlone;
	private static long previewScreenSeenAt;
	/** Two ticks: "no Flint screen for more than one tick". */
	private static final long PREVIEW_ALONE_NANOS = 100_000_000L;

	/** The world and pause state last seen: joining a world or resuming restarts the 1% low's window. */
	private static @Nullable WeakReference<Object> lastLevel;
	private static boolean wasPausing;

	private HudRenderer() {
	}

	/** One view per HUD module; null for modules that aren't on the HUD (Zoom, Fog...). */
	private static @Nullable ModuleView[] views(int surface) {
		@Nullable ModuleView[] views = new ModuleView[MODULES];
		for (int i = 0; i < MODULES; i++) {
			ModuleDescriptor descriptor = ModuleRegistry.all().get(i);
			String id = descriptor.id();
			if (descriptor.hud()) {
				views[i] = view(id, surface);
			}
		}
		return views;
	}

	/** The view that draws HUD module {@code id} on {@code surface}. */
	private static ModuleView view(String id, int surface) {
		return switch (id) {
			case ModuleId.FPS -> new FpsView(surface);
			case ModuleId.PING -> new PingView(surface);
			case ModuleId.CPS -> new CpsView(surface);
			case ModuleId.KEYSTROKES -> new KeystrokesView(surface);
			case ModuleId.COORDINATES -> new CoordinatesView(surface);
			case ModuleId.DIRECTION -> new DirectionView(surface);
			case ModuleId.EFFECTS -> new EffectsView(surface);
			case ModuleId.ARMOR -> new ArmorView(surface);
			case HudMods.MemoryUsage.ID -> new InfoViews.MemoryView(surface);
			case HudMods.Playtime.ID -> new OriginalViews.PlaytimeView(surface);
			case HudMods.DayCounter.ID -> new OriginalViews.DayView(surface);
			case HudMods.ViewAngles.ID -> new InfoViews.AnglesView(surface);
			case HudMods.HeightLimit.ID -> new InfoViews.HeightView(surface);
			case HudMods.Saturation.ID -> new InfoViews.SaturationView(surface);
			case HudMods.PotionCounter.ID -> new OriginalViews.PotionView(surface);
			case HudMods.ReachDisplay.ID -> new OriginalViews.ReachView(surface);
			case HudMods.ComboCounter.ID -> new InfoViews.ComboView(surface);
			case HudMods.HorseStats.ID -> new InfoViews.HorseView(surface);
			case HudMods.Clock.ID -> new InfoViews.ClockView(surface);
			case HudMods.Tps.ID -> new InfoViews.TpsView(surface);
			case HudMods.ServerAddress.ID -> new InfoViews.ServerAddressView(surface);
			case HudMods.Stopwatch.ID -> new InfoViews.StopwatchView(surface);
			case HudMods.Cooldowns.ID -> new ItemViews.CooldownView(surface);
			case HudMods.ItemCounter.ID -> new ItemViews.CounterView(surface);
			case PlayerMods.ToggleSprint.ID -> new InfoViews.SprintView(surface);
			case com.flintclient.client.control.model.mods.VisualMods.Momentum.ID -> new InfoViews.MomentumView(surface);
			case com.flintclient.client.control.model.mods.UtilityMods.Inventory.ID -> new InventoryView(surface);
			case com.flintclient.client.control.model.mods.MoreHudMods.BlockIndicator.ID -> new MoreViews.BlockView(surface);
			case com.flintclient.client.control.model.mods.MoreHudMods.DamageIndicator.ID -> new MoreViews.TargetView(surface);
			case com.flintclient.client.control.model.mods.MoreHudMods.PlayerModel.ID -> new MoreViews.PlayerView(surface);
			case com.flintclient.client.control.model.mods.MoreHudMods.PackDisplay.ID -> new OriginalViews.PackView(surface);
			case com.flintclient.client.control.model.mods.MoreHudMods.Mousestrokes.ID -> new MoreViews.MouseView(surface);
			case com.flintclient.client.control.model.mods.MoreHudMods.JumpReset.ID -> new MoreViews.JumpView(surface);
			case com.flintclient.client.control.model.mods.MoreHudMods.ItemInfo.ID -> new MoreViews.HeldView(surface);
			case com.flintclient.client.control.model.mods.LookMods.TeamTracker.ID -> new MoreViews.CompassView(surface);
			case com.flintclient.client.control.model.mods.MapMods.Minimap.ID -> new MinimapView(surface);
			case com.flintclient.client.control.model.mods.UtilityMods.Scoreboard.ID -> new MoreViews.VanillaSpotView(
				com.flintclient.client.control.model.mods.UtilityMods.Scoreboard.ID, surface, true);
			case com.flintclient.client.control.model.mods.UtilityMods.BossBar.ID -> new MoreViews.VanillaSpotView(
				com.flintclient.client.control.model.mods.UtilityMods.BossBar.ID, surface, false);
			case com.flintclient.client.control.model.mods.MusicMods.MusicPlayer.ID -> new MusicPlayerView(surface);
			case com.flintclient.client.control.model.mods.ExtraHudMods.Battery.ID -> new ExtraViews.BatteryView(surface);
			case com.flintclient.client.control.model.mods.ExtraHudMods.CustomText.ID -> new ExtraViews.CustomTextView(surface);
			case com.flintclient.client.control.model.mods.ExtraHudMods.ChunkCounter.ID -> new ExtraViews.ChunksView(surface);
			case com.flintclient.client.control.model.mods.ExtraHudMods.EntityCounter.ID -> new ExtraViews.EntitiesView(surface);
			case com.flintclient.client.control.model.mods.ExtraHudMods.Weather.ID -> new ExtraViews.WeatherView(surface);
			case com.flintclient.client.control.model.mods.ExtraHudMods.BlockAbove.ID -> new ExtraViews.AboveView(surface);
			case com.flintclient.client.control.model.mods.ExtraHudMods.Shape.ID -> new ExtraViews.ShapeView(surface);
			case com.flintclient.client.control.model.mods.ExtraHudMods.AnalogClock.ID -> new ExtraViews.AnalogClockView(surface);
			case com.flintclient.client.control.model.mods.ExtraHudMods.EnderChest.ID -> new ExtraViews.EnderView(surface);
			case com.flintclient.client.control.model.mods.ExtraHudMods.PlayerHead.ID -> new ExtraViews.HeadView(surface);
			case com.flintclient.client.control.model.mods.ExtraHudMods.Lyrics.ID -> new ExtraViews.LyricsView(surface);
			case com.flintclient.client.control.model.mods.TrainingMods.FightReview.ID -> new TrainingViews.ReviewView(surface);
			case com.flintclient.client.control.model.mods.TrainingMods.LagSource.ID -> new TrainingViews.LagView(surface);
			default -> throw new IllegalStateException("No renderer for HUD module " + id);
		};
	}

	private static HudStyle[] styles() {
		HudStyle[] styles = new HudStyle[MODULES];
		for (int i = 0; i < MODULES; i++) {
			styles[i] = new HudStyle();
		}
		return styles;
	}

	// ---------- the HUD ----------

	/** Every frame the HUD is drawn (not with F1 or under the loading screen); allocates nothing of Flint's own. */
	public static void render(Frame frame) {
		try {
			draw(frame);
		} catch (RuntimeException | LinkageError e) {
			// The facade logs it and turns the HUD off; from now on Minecraft's effect icons are left alone.
			failed = true;
			throw e;
		}
		// A friend's world invite, over the HUD (its own fault isolation; nothing when there is none).
		com.flintclient.client.host.InviteCard.render(frame);
		// With the HUD drawn: one small step of readying Flint's in-world screens out of sight (nothing when done).
		com.flintclient.client.control.rshift.MenuRehearsal.frame(frame);
	}

	private static void draw(Frame frame) {
		long now = System.nanoTime();
		hudFrame++;
		hudFrameAt = now;
		// Home's Performance graph: every frame in a world counts (a reading each 250 ms).
		FpsHistory.hudFrame(now);
		// The Flint app's font (and theme) reach the HUD at once, not only when a Flint screen next opens: a few comparisons a
		// frame, the app asked every two seconds off the render thread.
		com.flintclient.client.control.ThemeSync.tick();
		FpsMeter.maintain(now);
		observeSession(now);
		guardPreview(now);
		// Fight Review's and Lag Source's engines (nothing when both are off).
		TrainingViews.frame(now);
		pass++;
		// The HUD editor draws the mods itself; the Right Shift menu covers the HUD (Home's Your HUD card shows it in miniature),
		// so its mods never show through beside the menu's own words (Glass off leaves the world under the page clear).
		if (com.flintclient.client.control.rshift.RightShiftMenu.isHudPage(HostScreen.current()) || HostScreen.current() instanceof com.flintclient.client.control.rshift.FlintMenu) {
			return;
		}
		// Minecraft's pause menu with Flint's parts: the mods step aside, so no blurred ghost box sits round the switch.
		if (com.flintclient.client.platform.PauseHost.hidesHud()) {
			return;
		}
		if (HudData.debugOverlayOpen() && !ControlState.settings().showHudWithDebugScreen()) {
			return;
		}
		Layout layout = shownLayout();
		int guiScale = Frame.windowGuiScale();
		bind(layout);
		if (boundScale != guiScale || stylesStale) {
			boundScale = guiScale;
			resolveStyles(layout, guiScale);
		}
		// Subtitles' Nearby Sound Activity: drawn over the modules, in the same pass (nothing to do while its list is empty).
		boolean sounds = SoundActivityView.wanted();
		// The Right Shift menu's live preview: a mod with nothing to show is drawn with sample values (HudPreview).
		boolean preview = HudPreview.active();
		if (enabledCount == 0 && !sounds && !(preview && enabledOwnCount > 0)) {
			return;
		}
		holdsWorld = true;
		FlintFrame.begin(frame.target());
		Canvas c = Canvas.begin(frame);
		try {
			float screenW = frame.guiWidth();
			float screenH = frame.guiHeight();
			// First every module's place (measured, at its spot), then the mods at their default spots stacked so none meets
			// another (HudStack), then each drawn.
			STACK.clear();
			for (int k = 0; k < enabledCount; k++) {
				int i = ENABLED[k];
				PLACED[i] = false;
				ModuleState state = layout.modules().get(i);
				ModuleView view = HUD_VIEWS[i];
				// One module that throws is switched off for the session (Faults; the HUD drops it at the next bind), and the
				// others still draw this frame. The one try per module costs nothing until something throws.
				try {
					if (i == com.flintclient.client.control.feature.Faults.qaFailModule) {
						throw com.flintclient.client.control.feature.Faults.qaFailure(state.id());
					}
					view.update(state, ModuleView.HUD, now);
					PLACED[i] = placeView(c, HUD_PEN.on(c, HUD_STYLES[i]), view, state, screenW, screenH, i, STACK);
					FAILED[i] = false;
				} catch (RuntimeException e) {
					FAILED[i] = true;
					com.flintclient.client.control.feature.Faults.moduleFailed(i, "drawing on the HUD", e);
				}
			}
			solveStack(screenW, screenH, c.guiScaleExact());
			for (int k = 0; k < enabledCount; k++) {
				int i = ENABLED[k];
				if (FAILED[i]) {
					continue;
				}
				ModuleState state = layout.modules().get(i);
				try {
					// Each module in its own GUI stratum: Minecraft then checks a new piece for overlaps only against that
					// module's pieces, not every piece of the HUD so far (with many modules on, that check cost a quarter of
					// the frame). Modules don't overlap one another's drawing order in a way this changes.
					frame.nextLayer();
					// Under the Old Right Shift window's panel a mod is left out: nothing shows through its glass (beside it, the live
					// preview still shows). A sample goes by where it was drawn last.
					if (PLACED[i]) {
						if (!com.flintclient.client.control.rshift.RightShiftMenu.underOldPanel(PLACE[4 * i], PLACE[4 * i + 1], PLACE[4 * i + 2],
							PLACE[4 * i + 3], c.guiScaleExact())) {
							paintPlaced(c, HUD_PEN.on(c, HUD_STYLES[i]), HUD_VIEWS[i], state, null, i, true, true);
						}
					} else if (preview && !(RECT_FRAME[i] != 0 && com.flintclient.client.control.rshift.RightShiftMenu.underOldPanel(RECTS[4 * i],
						RECTS[4 * i + 1], RECTS[4 * i + 2], RECTS[4 * i + 3], c.guiScaleExact()))) {
						drawSampleOnHud(c, state, i, screenW, screenH, guiScale, now);
					}
				} catch (RuntimeException e) {
					com.flintclient.client.control.feature.Faults.moduleFailed(i, "drawing on the HUD", e);
				}
			}
			if (preview) {
				// Armor draws itself from the hotbar's hook (with sample pieces while the menu is open); here it is only placed, so
				// the menu can outline it.
				for (int k = 0; k < enabledOwnCount; k++) {
					int i = ENABLED_OWN[k];
					ModuleState state = layout.modules().get(i);
					try {
						HUD_VIEWS[i].update(state, ModuleView.HUD, now);
						drawPlaced(c, HUD_PEN.on(c, HUD_STYLES[i]), HUD_VIEWS[i], state, screenW, screenH, guiScale, null, i, true);
					} catch (RuntimeException e) {
						com.flintclient.client.control.feature.Faults.moduleFailed(i, "drawing on the HUD", e);
					}
				}
			}
			if (sounds) {
				frame.nextLayer();
				SoundActivityView.draw(c, screenW, screenH, guiScale, now);
			}
		} finally {
			c.end();
			FlintFrame.end();
		}
	}

	/**
	 * The menu's preview of a module that has nothing to show: its sample values ({@link ModuleView#SAMPLE}) in its own style,
	 * where it sits, a touch faded so it reads as an example. Its rectangle is recorded as the HUD's, for the menu's outline.
	 */
	private static void drawSampleOnHud(Canvas c, ModuleState state, int i, float screenW, float screenH, int guiScale, long now) {
		ModuleView sample = SAMPLE_VIEWS[i];
		if (sample == null) {
			sample = view(state.id(), HudText.HUD);
			SAMPLE_VIEWS[i] = sample;
		}
		sample.update(state, ModuleView.SAMPLE, now);
		float before = c.opacity();
		c.setOpacity(before * HudPreview.SAMPLE_OPACITY);
		try {
			drawPlaced(c, HUD_PEN.on(c, HUD_STYLES[i]), sample, state, screenW, screenH, guiScale, null, i, true, false);
		} finally {
			c.setOpacity(before);
		}
	}

	/**
	 * Whether Minecraft's own effect icons are left out: the Effects module is on with "Hide Minecraft's effect
	 * icons", and Flint's HUD is showing (with the F3 overlay hiding Flint's HUD, Minecraft's icons stay).
	 */
	public static boolean hideVanillaEffects() {
		if (failed) {
			return false;
		}
		bind(shownLayout());
		if (!effectsHideVanilla) {
			return false;
		}
		return !HudData.debugOverlayOpen() || ControlState.settings().showHudWithDebugScreen();
	}

	/**
	 * From the client tick (once that hook calls it): stops frame-time recording once no FPS module has been
	 * drawn for a while, even when no HUD frame runs (the world was left, the HUD hidden), and once there is no
	 * world, drops whatever the module views read from the last one. Allocation-free.
	 */
	public static void tick() {
		long now = System.nanoTime();
		FpsMeter.maintain(now);
		observeSession(now);
		if (previewLayout != null) {
			if (HostScreen.current() instanceof KitScreen) {
				previewTicksAlone = 0;
				previewScreenSeenAt = now;
			} else if (++previewTicksAlone > 1) {
				// No Flint screen for more than a tick: whoever set the preview didn't clear it.
				previewLayout = null;
			}
		}
		if (holdsWorld && HudData.player() == null) {
			forgetWorld();
		}
	}

	/** The layout the HUD shows: setup's preview while one is set, else the active layout. */
	private static Layout shownLayout() {
		Layout preview = previewLayout;
		return preview != null ? preview : ControlState.layout();
	}

	/** Per HUD frame: a preview outlives no Flint screen for more than two ticks' time, even without the tick hook. */
	private static void guardPreview(long now) {
		if (previewLayout == null) {
			return;
		}
		if (HostScreen.current() instanceof KitScreen) {
			previewScreenSeenAt = now;
		} else if (now - previewScreenSeenAt > PREVIEW_ALONE_NANOS) {
			previewLayout = null;
		}
	}

	/**
	 * Joining a world and resuming from a pause restart the 1% low's window (frames from the loading screen or the
	 * pause menu aren't gameplay). Field reads; allocates only when the world changes.
	 */
	private static void observeSession(long now) {
		Object level = HudData.level();
		Object last = lastLevel == null ? null : lastLevel.get();
		if (level != last) {
			lastLevel = level == null ? null : new WeakReference<>(level);
			if (level != null) {
				FpsMeter.restartWindow(now);
			}
		}
		boolean pausing = level != null && HudData.pausing();
		if (wasPausing && !pausing) {
			FpsMeter.restartWindow(now);
		}
		wasPausing = pausing;
	}

	/** Every module view drops what it read from the world (the views are static and outlive it). */
	private static void forgetWorld() {
		holdsWorld = false;
		// The sounds heard in that world (their places mean nothing in the next).
		com.flintclient.client.control.feature.SoundActivity.get().clear();
		for (int i = 0; i < MODULES; i++) {
			if (HUD_VIEWS[i] != null) {
				HUD_VIEWS[i].forget();
				PREVIEW_VIEWS[i].forget();
			}
			if (SAMPLE_VIEWS[i] != null) {
				SAMPLE_VIEWS[i].forget();
			}
		}
	}

	/**
	 * Why "Show label" does nothing for {@code moduleId} in {@code theme} (it has no label there), or null when
	 * the setting applies. Settings panels disable the switch with this reason instead of offering a control
	 * that changes nothing. Allocation-free.
	 */
	public static @Nullable String noLabelReason(String moduleId, HudThemeId theme) {
		int index = ModuleRegistry.indexOf(moduleId);
		return index < 0 || PREVIEW_VIEWS[index] == null ? null : PREVIEW_VIEWS[index].noLabelReason(theme);
	}

	/** Why the padding setting does nothing for {@code moduleId} (it has no panel around it), or null. */
	public static @Nullable String noPaddingReason(String moduleId) {
		int index = ModuleRegistry.indexOf(moduleId);
		return index < 0 || PREVIEW_VIEWS[index] == null ? null : PREVIEW_VIEWS[index].noPaddingReason();
	}

	/** Why the accent colour does nothing for {@code moduleId} (it has no labels or highlights), or null. Allocation-free. */
	public static @Nullable String noAccentReason(String moduleId) {
		int index = ModuleRegistry.indexOf(moduleId);
		return index < 0 || PREVIEW_VIEWS[index] == null ? null : PREVIEW_VIEWS[index].noAccentReason();
	}

	/** Re-reads the enabled modules and the effects flag when the layout or its revision changed. Allocation-free. */
	private static void bind(Layout layout) {
		long revision = layout.revision();
		int switches = ControlState.layouts().switchCount();
		int rules = com.flintclient.client.control.feature.ServerRules.revision();
		if (layout == bound && revision == boundRevision && switches == boundSwitches && rules == boundRules) {
			return;
		}
		bound = layout;
		boundRevision = revision;
		boundSwitches = switches;
		boundRules = rules;
		enabledCount = 0;
		enabledOwnCount = 0;
		for (int i = 0; i < MODULES; i++) {
			// A module this line doesn't run (a profile from another line on 1.8.9) stays off the HUD, and so does one this
			// server's rules keep off (the Minimap on Hypixel).
			// A module that draws itself from its own hook (Armor) is the editor's only.
			if (HUD_VIEWS[i] != null && !HUD_VIEWS[i].editorOnly() && layout.modules().get(i).enabled() && layout.modules().get(i).descriptor().status().usable()
				&& !com.flintclient.client.control.feature.ServerRules.blocked(i) && !com.flintclient.client.control.feature.StreamerMode.hidesModule(i)
				&& com.flintclient.client.control.rshift.Catalog.runs(layout.modules().get(i).descriptor())) {
				ENABLED[enabledCount++] = i;
			} else if (HUD_VIEWS[i] != null && HUD_VIEWS[i].editorOnly() && layout.modules().get(i).enabled()
				&& layout.modules().get(i).descriptor().status().usable() && !com.flintclient.client.control.feature.ServerRules.blocked(i)
				&& com.flintclient.client.control.rshift.Catalog.runs(layout.modules().get(i).descriptor())) {
				ENABLED_OWN[enabledOwnCount++] = i;
			}
		}
		ModuleState effects = layout.modules().get(EFFECTS);
		// The tiles take the place of Minecraft's icons (never both); the List hides them only with its setting.
		effectsHideVanilla = effects.enabled() && (effects.option(ModuleSettings.Effects.VIEW) == ModuleSettings.Effects.TILES
			|| effects.bool(ModuleSettings.Effects.HIDE_VANILLA_EFFECTS));
		if (boundScale > 0) {
			resolveStyles(layout, boundScale);
		}
	}

	private static void resolveStyles(Layout layout, int guiScale) {
		stylesStale = false;
		for (int i = 0; i < MODULES; i++) {
			ModuleState state = layout.modules().get(i);
			HUD_STYLES[i].resolve(layout.appearance(), state.appearance(), null, state.placement().scale(), guiScale);
		}
	}

	/**
	 * Measures {@code view} (already updated), places it by its placement on a {@code screenW × screenH} GUI-unit
	 * screen, clamped on screen, and draws it with its panel. Returns false when it has nothing to show. When
	 * {@code scene} is given, records the rectangle (GUI units) for module {@code index}. One module on its own: mods at their
	 * default spots are stacked only by the HUD's and the editor's two-step pass ({@link #placeView}, {@link HudStack},
	 * {@link #paintPlaced}).
	 */
	private static boolean drawPlaced(Canvas c, HudPen pen, ModuleView view, ModuleState state, float screenW, float screenH, int guiScale,
		@Nullable HudScene scene, int index, boolean hud) {
		return drawPlaced(c, pen, view, state, screenW, screenH, guiScale, scene, index, hud, hud);
	}

	/** As above; {@code fade}: the view's own fading applies ({@link ModuleView#opacity}: the HUD's live views). */
	private static boolean drawPlaced(Canvas c, HudPen pen, ModuleView view, ModuleState state, float screenW, float screenH, int guiScale,
		@Nullable HudScene scene, int index, boolean hud, boolean fade) {
		if (!placeView(c, pen, view, state, screenW, screenH, index, null)) {
			return false;
		}
		paintPlaced(c, pen, view, state, scene, index, hud, fade);
		return true;
	}

	/** Each module's place this pass ({@link #placeView}): left, top, width and height in GUI units; its box in pixels; its own spot. */
	private static final float[] PLACE = new float[4 * MODULES];
	/** Whether the module threw while being placed this pass (it is not drawn). */
	private static final boolean[] FAILED = new boolean[MODULES];
	private static final int[] PLACE_PX = new int[2 * MODULES];
	private static final boolean[] PLACE_OWN = new boolean[MODULES];
	/** Whether the module has a place this pass (something to show, nothing thrown). */
	private static final boolean[] PLACED = new boolean[MODULES];
	/** The mods at their default spots this pass, stacked so none meets another ({@link HudStack}). */
	private static final HudStack STACK = new HudStack(MODULES);

	/**
	 * Measures {@code view} (already updated) and places it by its placement on a {@code screenW × screenH} GUI-unit screen,
	 * clamped on screen ({@link #PLACE}); false when it has nothing to show. At its default spot it is added to {@code stack}
	 * (when given), which may move it before it is painted ({@link #solveStack}). Allocation-free.
	 */
	private static boolean placeView(Canvas c, HudPen pen, ModuleView view, ModuleState state, float screenW, float screenH, int index,
		@Nullable HudStack stack) {
		view.measure(pen, state);
		if (view.width <= 0 || view.height <= 0) {
			return false;
		}
		HudStyle s = pen.s;
		int padX = view.panelled() ? s.padX : 0;
		int padY = view.panelled() ? s.padY : 0;
		int w = view.width + 2 * padX;
		int h = view.height + 2 * padY;
		// Pixels per GUI unit exactly: at a half-step GUI scale (2.5) the whole-number guiScale (3, which sizes the style) would
		// place every module 1.2x too far from the corner, right- and bottom-anchored ones off screen.
		float unit = c.guiScaleExact();
		float drawnW = w / unit;
		float drawnH = h / unit;
		HudPlacement placement = state.placement();
		float left = placement.clampedLeft(screenW, drawnW);
		float top = placement.clampedTop(screenH, drawnH);
		if (index == PING) {
			pingPass = pass;
			pingLeft = left;
			pingTop = top;
			pingRight = left + drawnW;
			pingBottom = top + drawnH;
		} else if (index == EFFECTS) {
			top = effectsTop(c, state, left, top, drawnW, drawnH, screenH);
			effectsPass = pass;
			effectsLeft = left;
			effectsTop = top;
			effectsRight = left + drawnW;
			effectsBottom = top + drawnH;
		} else if (index == MINIMAP) {
			top = minimapTop(state, left, top, drawnW, drawnH, screenH);
		}
		// A module its own settings place (Armor against the hotbar) is where they put it.
		boolean own = view.ownSpot(SPOT);
		if (own) {
			left = SPOT[0];
			top = SPOT[1];
		}
		PLACE[4 * index] = left;
		PLACE[4 * index + 1] = top;
		PLACE[4 * index + 2] = drawnW;
		PLACE[4 * index + 3] = drawnH;
		PLACE_PX[2 * index] = w;
		PLACE_PX[2 * index + 1] = h;
		PLACE_OWN[index] = own;
		HudPlacement spot = state.descriptor().defaultPlacement();
		if (stack != null && !own && placement.equals(spot)) {
			Anchor anchor = spot.anchor();
			stack.add(index, left, top, drawnW, drawnH, view.outsetPx(pen, state) / unit, side(anchor.fx()), side(anchor.fy()), spot.x(), spot.y());
		}
		return true;
	}

	/** {@link HudStack}'s side for an anchor's fraction across or down (0, 0.5, 1). */
	private static int side(float f) {
		return f < 0.25F ? HudStack.START : f > 0.75F ? HudStack.END : HudStack.MIDDLE;
	}

	/**
	 * Stacks the mods placed at their default spots this pass ({@link HudStack}): one edge per side 4 units in (Minecraft's own
	 * HUD margin), 4 pixels between their real bounds at every GUI scale, the same order at every size.
	 */
	private static void solveStack(float screenW, float screenH, float unit) {
		if (STACK.count() == 0) {
			return;
		}
		STACK.solve(screenW, screenH, 4.0F / unit, 4.0F);
		for (int k = 0; k < STACK.count(); k++) {
			int i = STACK.module(k);
			PLACE[4 * i] = STACK.left(k);
			PLACE[4 * i + 1] = STACK.top(k);
		}
	}

	/** Draws {@code view} where {@link #placeView} (and the stack) put it, with its panel; records its rectangle. */
	private static void paintPlaced(Canvas c, HudPen pen, ModuleView view, ModuleState state, @Nullable HudScene scene, int index,
		boolean hud, boolean fade) {
		HudStyle s = pen.s;
		int padX = view.panelled() ? s.padX : 0;
		int padY = view.panelled() ? s.padY : 0;
		int w = PLACE_PX[2 * index];
		int h = PLACE_PX[2 * index + 1];
		float unit = c.guiScaleExact();
		float drawnW = PLACE[4 * index + 2];
		float drawnH = PLACE[4 * index + 3];
		int x = Math.round(PLACE[4 * index] * unit);
		int y = Math.round(PLACE[4 * index + 1] * unit);
		if (scene != null) {
			scene.set(index, HudScene.SHOWN, x / unit, y / unit, drawnW, drawnH, null, PLACE_OWN[index]);
		}
		if (hud) {
			RECTS[4 * index] = x / unit;
			RECTS[4 * index + 1] = y / unit;
			RECTS[4 * index + 2] = drawnW;
			RECTS[4 * index + 3] = drawnH;
			RECT_FRAME[index] = hudFrame;
		}
		float opacity = fade ? view.opacity() : 1;
		float before = c.opacity();
		if (opacity < 1) {
			c.setOpacity(before * opacity);
		}
		try {
			if (view.panelled()) {
				pen.panel(x, y, w, h);
			}
			view.draw(pen, state, x + padX, y + padY);
		} finally {
			c.setOpacity(before);
		}
	}

	/**
	 * Where Effects goes down to at its default spot, Minecraft's top-right corner, which Ping's default spot shares: below Ping's
	 * readout when Ping was drawn there in this pass, and below Armor's strip when Armor pushes the effect icons (as it pushes
	 * Minecraft's). Moved anywhere else, Effects stays exactly where it was put.
	 */
	private static float effectsTop(Canvas c, ModuleState state, float left, float top, float drawnW, float drawnH, float screenH) {
		if (!state.placement().equals(state.descriptor().defaultPlacement())) {
			return top;
		}
		float at = top + HudData.armorEffectsPush(c.frame());
		if (pingPass == pass && left < pingRight && left + drawnW > pingLeft && at < pingBottom && at + drawnH > pingTop) {
			at = pingBottom + UNDER_PING_GAP;
		}
		return Math.min(at, Math.max(0, screenH - drawnH));
	}

	/**
	 * Where the minimap goes down to at its default spot, under the effects in the same top-right corner: below the effect
	 * tiles (and their times) when they were drawn there in this pass, and below Minecraft's own harmful line when its icons
	 * show. Moved anywhere else, the minimap stays exactly where it was put.
	 */
	private static float minimapTop(ModuleState state, float left, float top, float drawnW, float drawnH, float screenH) {
		if (!state.placement().equals(state.descriptor().defaultPlacement())) {
			return top;
		}
		float at = top;
		if (effectsPass == pass && left < effectsRight && left + drawnW > effectsLeft && at < effectsBottom && at + drawnH > effectsTop) {
			at = effectsBottom + UNDER_PING_GAP;
		}
		if (!effectsHideVanilla && vanillaHarmfulShown()) {
			at = Math.max(at, VANILLA_HARMFUL_BOTTOM);
		}
		return Math.min(at, Math.max(0, screenH - drawnH));
	}

	/** Whether Minecraft draws its second line of effect icons: a harmful effect that shows its icon. */
	private static boolean vanillaHarmfulShown() {
		return HudData.harmfulIconsShown();
	}

	// ---------- the HUD editor ----------

	/**
	 * Draws every enabled module of {@code layout} for the HUD editor, exactly where and as the HUD would (live
	 * data), on a canvas begun in GUI units, and records each module's rectangle in {@code scene}. A module with
	 * nothing to show here is not drawn: it gets its placeholder size (as if it showed dashes) and the reason, for
	 * the editor's outline. Called once per editor frame; allocation-free.
	 */
	public static void drawScene(Canvas c, Layout layout, float screenW, float screenH, HudScene scene) {
		long now = System.nanoTime();
		FpsMeter.maintain(now);
		holdsWorld = true;
		pass++;
		// The HUD isn't drawn while the editor is open; it resolves its styles again before its next frame.
		stylesStale = true;
		int guiScale = c.guiScale();
		// As the HUD: every module's place first, the mods at their default spots stacked (HudStack), then each drawn.
		STACK.clear();
		for (int i = 0; i < MODULES; i++) {
			PLACED[i] = false;
			ModuleState state = layout.modules().get(i);
			if (!state.enabled() || HUD_VIEWS[i] == null || !com.flintclient.client.control.rshift.Catalog.runs(state.descriptor())
				|| com.flintclient.client.control.feature.ServerRules.blocked(i) || com.flintclient.client.control.feature.StreamerMode.hidesModule(i)) {
				scene.off(i);
				continue;
			}
			ModuleView view = HUD_VIEWS[i];
			HudStyle style = HUD_STYLES[i];
			style.resolve(layout.appearance(), state.appearance(), null, state.placement().scale(), guiScale);
			view.update(state, ModuleView.HUD, now);
			PLACED[i] = placeView(c, HUD_PEN.on(c, style), view, state, screenW, screenH, i, STACK);
		}
		solveStack(screenW, screenH, c.guiScaleExact());
		for (int i = 0; i < MODULES; i++) {
			ModuleState state = layout.modules().get(i);
			if (!state.enabled() || HUD_VIEWS[i] == null || !com.flintclient.client.control.rshift.Catalog.runs(state.descriptor())
				|| com.flintclient.client.control.feature.ServerRules.blocked(i) || com.flintclient.client.control.feature.StreamerMode.hidesModule(i)) {
				continue;
			}
			ModuleView view = HUD_VIEWS[i];
			HudStyle style = HUD_STYLES[i];
			HudPen pen = HUD_PEN.on(c, style);
			if (PLACED[i]) {
				// What Minecraft draws itself (the scoreboard) follows the editor's rectangle while it is dragged.
				paintPlaced(c, pen, view, state, scene, i, view.descriptor.drawnByMinecraft(), view.descriptor.drawnByMinecraft());
				continue;
			}
			view.update(state, ModuleView.PLACEHOLDER, now);
			view.measure(pen, state);
			int padX = view.panelled() ? style.padX : 0;
			int padY = view.panelled() ? style.padY : 0;
			float unit = c.guiScaleExact();
			float w = Math.max(view.width + 2 * padX, unit * 24) / unit;
			float h = Math.max(view.height + 2 * padY, unit * 11) / unit;
			float left = Math.round(state.placement().clampedLeft(screenW, w) * unit) / unit;
			float top = Math.round(state.placement().clampedTop(screenH, h) * unit) / unit;
			boolean own = view.ownSpot(SPOT);
			if (own) {
				left = Math.round(SPOT[0] * unit) / unit;
				top = Math.round(SPOT[1] * unit) / unit;
			}
			scene.set(i, HudScene.OUTLINE, left, top, w, h, reason(view), own);
		}
	}

	/** Why a module shows nothing: its availability (needs a world, servers only...) or its own reason. */
	private static String reason(ModuleView view) {
		ModuleDescriptor descriptor = view.descriptor;
		String unavailable = descriptor.availability(HudData.inWorld(), HudData.multiplayer(), HudData.latencyKnown(),
			HudData.networkCoreRunning()).reason();
		return unavailable != null ? unavailable : view.emptyReason();
	}

	// ---------- previews ----------

	// ---------- for the Control Center ----------

	/**
	 * A short live summary of the module for the module list ("144 FPS", "32 ms", "8 · 3 CPS", "WASD · mouse ·
	 * jump", "−4 · 72 · 3", "South", "4 pieces · lowest 87%", "3 effects"), from the active layout's settings, or
	 * null when there is no live data (no world for the world modules; Ping off a server or before the server's
	 * first report; FPS before its first measurement). Refreshed at most four times a second per module; a new
	 * String is made only when the text changed. Callable every frame.
	 */
	public static @Nullable String summary(String moduleId) {
		int index = ModuleRegistry.indexOf(moduleId);
		if (index < 0 || PREVIEW_VIEWS[index] == null) {
			return null;
		}
		long now = System.nanoTime();
		if (SUMMARY_MADE[index] && now - SUMMARY_AT[index] < SUMMARY_NANOS) {
			return SUMMARIES[index];
		}
		SUMMARY_MADE[index] = true;
		SUMMARY_AT[index] = now;
		FpsMeter.maintain(now);
		int length = PREVIEW_VIEWS[index].summary(ControlState.layout().modules().get(index), SUMMARY_CHARS, now);
		String last = SUMMARIES[index];
		if (length < 0) {
			SUMMARIES[index] = null;
		} else if (last == null || !HudFormat.same(last, SUMMARY_CHARS, length)) {
			SUMMARIES[index] = new String(SUMMARY_CHARS, 0, length);
		}
		return SUMMARIES[index];
	}

	/**
	 * The module's rectangle on screen in GUI units ({@code x, y, width, height}) from the last HUD frame, into
	 * {@code out4}; false when it wasn't drawn then (off, nothing to show, the HUD hidden or skipped, or no HUD frame
	 * for half a second). Allocation-free.
	 */
	public static boolean lastRect(String moduleId, float[] out4) {
		int index = ModuleRegistry.indexOf(moduleId);
		// The frame before counts too: Minecraft draws some of its parts (the scoreboard) before this frame drew its modules.
		if (index < 0 || hudFrame == 0 || hudFrame - RECT_FRAME[index] > 1 || System.nanoTime() - hudFrameAt > RECT_STALE_NANOS) {
			return false;
		}
		System.arraycopy(RECTS, 4 * index, out4, 0, 4);
		return true;
	}

	/** {@link #lastRect} by the module's registry index (the menu goes over every module each frame). Allocation-free. */
	public static boolean lastRectAt(int index, float[] out4) {
		if (index < 0 || index >= MODULES || hudFrame == 0 || hudFrame - RECT_FRAME[index] > 1 || System.nanoTime() - hudFrameAt > RECT_STALE_NANOS) {
			return false;
		}
		System.arraycopy(RECTS, 4 * index, out4, 0, 4);
		return true;
	}

	/** How many modules there are to ask {@link #lastRectAt} about. */
	public static int moduleCount() {
		return MODULES;
	}

	/**
	 * While set, the HUD draws {@code layout} instead of the active layout (first-time setup's live preview); null
	 * clears it. The caller clears it when its screen closes; it is also cleared once no Flint screen has been open
	 * for more than a tick. Allocation-free.
	 */
	public static void setPreviewLayout(@Nullable Layout layout) {
		previewLayout = layout;
		previewTicksAlone = 0;
		previewScreenSeenAt = System.nanoTime();
	}

	// ---------- the HUD under chat's pointer ----------

	/**
	 * Chat is open with the pointer at ({@code x}, {@code y}) GUI units: called each frame chat draws, so HUD buttons under it
	 * light up (Music Player's). Allocation-free; never throws.
	 */
	public static void chatPointer(double x, double y) {
		com.flintclient.client.host.InviteCard.pointer(x, y);
		MusicPlayerView.pointer(x, y, System.nanoTime());
	}

	/**
	 * A mouse button went down at ({@code x}, {@code y}) GUI units in chat: true when it pressed one of the HUD's own buttons
	 * (Music Player's previous, play/pause and next, or its bar), so chat doesn't take it too. Only the left button, only on a
	 * card drawn in the last frames; never throws (a failure leaves the click to chat).
	 */
	public static boolean chatClick(double x, double y, int button) {
		// A world invite's Join or Dismiss first (its own fault isolation).
		if (button == com.flintclient.client.platform.Keys.MOUSE_LEFT && com.flintclient.client.host.InviteCard.click(x, y)) {
			return true;
		}
		if (failed || button != com.flintclient.client.platform.Keys.MOUSE_LEFT || MUSIC < 0
			|| !(HUD_VIEWS[MUSIC] instanceof MusicPlayerView music)) {
			return false;
		}
		try {
			return music.click(x, y, System.nanoTime());
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}

	/** Whether {@code moduleId} is drawn on the HUD (has a view here). */
	public static boolean drawn(String moduleId) {
		int index = ModuleRegistry.indexOf(moduleId);
		return index >= 0 && HUD_VIEWS[index] != null;
	}

	/** Whether {@code moduleId} sets its whole look itself (FPS), so the HUD editor's style rows don't apply to it. */
	public static boolean ownLook(String moduleId) {
		int index = ModuleRegistry.indexOf(moduleId);
		return index >= 0 && HUD_VIEWS[index] != null && HUD_VIEWS[index].ownLook();
	}

	/**
	 * A module's settings preview: draws it with {@code layout}'s settings and fixed sample numbers ({@link ModuleView#SAMPLE})
	 * centred in the pixel box, at {@code unitPx} pixels per GUI unit (the GUI scale: the size it has in the game) and its
	 * own size step, so it looks exactly as on the HUD. When that doesn't fit inside the box less a margin, the unit is
	 * lowered until it does. Returns the unit used (0 when nothing was drawn). Allocation-free.
	 */
	public static int drawSample(Canvas canvas, Layout layout, String moduleId, int xPx, int yPx, int wPx, int hPx, int unitPx) {
		int index = ModuleRegistry.indexOf(moduleId);
		if (index < 0 || wPx <= 0 || hPx <= 0 || PREVIEW_VIEWS[index] == null) {
			return 0;
		}
		long now = System.nanoTime();
		ModuleState state = layout.modules().get(index);
		ModuleView view = PREVIEW_VIEWS[index];
		view.update(state, ModuleView.SAMPLE, now);
		HudPen pen = PREVIEW_PEN.on(canvas, PREVIEW_STYLE);
		float step = state.placement().scale();
		int unit = Math.max(1, unitPx);
		int w = 0;
		int h = 0;
		for (; unit >= 1; unit--) {
			PREVIEW_STYLE.resolve(layout.appearance(), state.appearance(), null, step, unit);
			view.measure(pen, state);
			w = view.width + (view.panelled() ? 2 * PREVIEW_STYLE.padX : 0);
			h = view.height + (view.panelled() ? 2 * PREVIEW_STYLE.padY : 0);
			int margin = 6 * unit;
			if (unit == 1 || w <= wPx - 2 * margin && h <= hPx - 2 * margin) {
				break;
			}
		}
		if (w <= 0 || h <= 0) {
			return 0;
		}
		int x = xPx + (wPx - w) / 2;
		int y = yPx + (hPx - h) / 2;
		boolean clip = w > wPx || h > hPx;
		if (clip) {
			canvas.pushClip(xPx, yPx, xPx + wPx, yPx + hPx);
		}
		try {
			if (view.panelled()) {
				pen.panel(x, y, w, h);
				view.draw(pen, state, x + PREVIEW_STYLE.padX, y + PREVIEW_STYLE.padY);
			} else {
				view.draw(pen, state, x, y);
			}
		} finally {
			if (clip) {
				canvas.popClip();
			}
		}
		return Math.max(1, unit);
	}

	/**
	 * Draws one module with {@code layout}'s settings, centred and fitted inside the pixel box on a canvas that
	 * is already begun (any unit scale). Live data in a world; dashes where there is none (never made-up
	 * numbers). {@code theme} overrides the module's style when not null (setup previews). The module is drawn at
	 * its own size step, or the largest smaller step that fits; if even the smallest doesn't, it is clipped to
	 * the box.
	 */
	public static void drawPreview(Canvas canvas, Layout layout, String moduleId, int xPx, int yPx, int wPx, int hPx,
		@Nullable HudThemeId theme) {
		int index = ModuleRegistry.indexOf(moduleId);
		if (index < 0 || wPx <= 0 || hPx <= 0 || PREVIEW_VIEWS[index] == null) {
			return;
		}
		long now = System.nanoTime();
		FpsMeter.maintain(now);
		holdsWorld = true;
		ModuleState state = layout.modules().get(index);
		ModuleView view = PREVIEW_VIEWS[index];
		view.update(state, ModuleView.PREVIEW, now);
		int unitPx = Math.max(1, canvas.scale());
		int margin = 4 * unitPx;
		HudPen pen = PREVIEW_PEN.on(canvas, PREVIEW_STYLE);
		int w = 0;
		int h = 0;
		for (int step = ScaleSteps.index(state.placement().scale()); step >= 0; step--) {
			PREVIEW_STYLE.resolve(layout.appearance(), state.appearance(), theme, ScaleSteps.step(step), unitPx);
			view.measure(pen, state);
			w = view.width + (view.panelled() ? 2 * PREVIEW_STYLE.padX : 0);
			h = view.height + (view.panelled() ? 2 * PREVIEW_STYLE.padY : 0);
			if (w <= wPx - 2 * margin && h <= hPx - 2 * margin) {
				break;
			}
		}
		if (w <= 0 || h <= 0) {
			return;
		}
		int x = xPx + (wPx - w) / 2;
		int y = yPx + (hPx - h) / 2;
		boolean clip = w > wPx || h > hPx;
		if (clip) {
			canvas.pushClip(xPx, yPx, xPx + wPx, yPx + hPx);
		}
		try {
			if (view.panelled()) {
				pen.panel(x, y, w, h);
				view.draw(pen, state, x + PREVIEW_STYLE.padX, y + PREVIEW_STYLE.padY);
			} else {
				view.draw(pen, state, x, y);
			}
		} finally {
			if (clip) {
				canvas.popClip();
			}
		}
	}

	/**
	 * Draws a miniature 16:9 screen showing every enabled module of {@code layout} where it sits (setup
	 * previews), on a canvas already begun. The screen is as tall in GUI units as the player's own window, so
	 * modules keep their real size and anchors relative to it, and the hotbar is sketched for orientation.
	 *
	 * <p>At that scale a module's text would be two to five pixels tall, too small to read or to rasterise
	 * crisply, so modules are drawn as their real shapes instead: panels in their style and opacity, items and
	 * icons as squares, and each piece of text as a rounded bar exactly as wide as the text would be. Positions,
	 * sizes, padding and styles are the real ones; only the glyphs are abstracted.
	 */
	public static void drawLayoutPreview(Canvas canvas, Layout layout, int xPx, int yPx, int wPx, int hPx, @Nullable HudThemeId theme) {
		if (wPx <= 2 || hPx <= 2) {
			return;
		}
		long now = System.nanoTime();
		FpsMeter.maintain(now);
		holdsWorld = true;
		int fw = wPx;
		int fh = Math.round(fw * 9 / 16.0F);
		if (fh > hPx) {
			fh = hPx;
			fw = Math.round(fh * 16 / 9.0F);
		}
		int fx = xPx + (wPx - fw) / 2;
		int fy = yPx + (hPx - fh) / 2;
		int unitPx = Math.max(1, canvas.scale());
		int line = Kit.hairline(canvas);
		canvas.panelCorners(fx, fy, fw, fh, 3 * unitPx, line, Tokens.outline(), Tokens.WELL);

		int screenH = Math.max(1, HudData.guiHeight());
		float screenW = screenH * 16 / 9.0F;
		float k = fh / (float) screenH;
		// The hotbar, for orientation.
		float hotbarLeft = (float) Math.floor(screenW / 2) - VanillaAreas.HOTBAR_WIDTH / 2.0F;
		int hx = fx + Math.round(hotbarLeft * k);
		int hy = fy + Math.round((screenH - VanillaAreas.HOTBAR_HEIGHT) * k);
		canvas.fill(hx, hy, hx + Math.max(1, Math.round(VanillaAreas.HOTBAR_WIDTH * k)), fy + fh - Math.max(1, line), 0x14FFFFFF);

		canvas.pushClip(fx, fy, fx + fw, fy + fh);
		try {
			for (int i = 0; i < MODULES; i++) {
				ModuleState state = layout.modules().get(i);
				if (state.enabled() && PREVIEW_VIEWS[i] != null) {
					miniature(canvas, layout, state, i, theme, unitPx, now, fx, fy, screenW, screenH, k);
				}
			}
		} finally {
			canvas.popClip();
		}
	}

	private static void miniature(Canvas canvas, Layout layout, ModuleState state, int index, @Nullable HudThemeId theme, int unitPx,
		long now, int fx, int fy, float screenW, float screenH, float k) {
		ModuleView view = PREVIEW_VIEWS[index];
		view.update(state, ModuleView.PREVIEW, now);
		HudPen pen = PREVIEW_PEN.on(canvas, PREVIEW_STYLE);
		PREVIEW_STYLE.resolve(layout.appearance(), state.appearance(), theme, state.placement().scale(), unitPx);
		view.measure(pen, state);
		if (view.width <= 0 || view.height <= 0) {
			return;
		}
		int padX = view.panelled() ? PREVIEW_STYLE.padX : 0;
		int padY = view.panelled() ? PREVIEW_STYLE.padY : 0;
		int w = view.width + 2 * padX;
		int h = view.height + 2 * padY;
		// Measured in canvas pixels at unitPx per GUI unit: back to GUI units, placed, then scaled down.
		float drawnW = (float) w / unitPx;
		float drawnH = (float) h / unitPx;
		float left = state.placement().clampedLeft(screenW, drawnW);
		float top = state.placement().clampedTop(screenH, drawnH);
		float ox = fx + left * k;
		float oy = fy + top * k;
		float scale = k / unitPx;
		pen.startRecording();
		try {
			if (view.panelled()) {
				pen.panel(0, 0, w, h);
			}
			view.draw(pen, state, padX, padY);
		} finally {
			pen.stopRecording();
		}
		for (int r = 0; r < pen.recordCount(); r++) {
			sketch(canvas, pen, r, ox, oy, scale);
		}
	}

	/**
	 * Where module {@code index} of the active layout sits, at its real saved place and size (its sample content, as the setup
	 * previews measure it, on {@code canvas} without drawing), on a screen {@code screenW} x {@code screenH} GUI units: x, y, width, height into {@code out4}. False
	 * when it is off or has no view. For Home's HUD miniature; render thread, no allocation.
	 */
	public static boolean placedRect(Canvas canvas, int index, float screenW, float screenH, float[] out4) {
		if (index < 0 || index >= MODULES || PREVIEW_VIEWS[index] == null) {
			return false;
		}
		Layout layout = ControlState.layout();
		ModuleState state = layout.modules().get(index);
		if (!state.enabled()) {
			return false;
		}
		ModuleView view = PREVIEW_VIEWS[index];
		view.update(state, ModuleView.PREVIEW, System.nanoTime());
		int unitPx = Math.max(1, canvas.scale());
		HudPen pen = PREVIEW_PEN.on(canvas, PREVIEW_STYLE);
		PREVIEW_STYLE.resolve(layout.appearance(), state.appearance(), null, state.placement().scale(), unitPx);
		view.measure(pen, state);
		if (view.width <= 0 || view.height <= 0) {
			return false;
		}
		int padX = view.panelled() ? PREVIEW_STYLE.padX : 0;
		int padY = view.panelled() ? PREVIEW_STYLE.padY : 0;
		float w = (float) (view.width + 2 * padX) / unitPx;
		float h = (float) (view.height + 2 * padY) / unitPx;
		out4[0] = state.placement().clampedLeft(screenW, w);
		out4[1] = state.placement().clampedTop(screenH, h);
		out4[2] = w;
		out4[3] = h;
		return true;
	}

	/** Redraws one recorded shape scaled down: text as a bar of its width, the rest as its plain shape. */
	private static void sketch(Canvas canvas, HudPen pen, int r, float ox, float oy, float scale) {
		int x0 = Math.round(ox + pen.record(r, 0) * scale);
		int y0 = Math.round(oy + pen.record(r, 1) * scale);
		int x1 = Math.max(x0 + 1, Math.round(ox + (pen.record(r, 0) + pen.record(r, 2)) * scale));
		int y1 = Math.max(y0 + 1, Math.round(oy + (pen.record(r, 1) + pen.record(r, 3)) * scale));
		int color = pen.record(r, 5);
		int radius = Math.round(pen.record(r, 6) * scale);
		switch (pen.record(r, 4)) {
			case HudPen.TEXT -> {
				int h = y1 - y0;
				canvas.roundRectCorners(x0, y0, x1 - x0, h, h / 2, Palette.withAlpha(color, (color >>> 24) / 255.0F * 0.8F));
			}
			case HudPen.PANEL -> canvas.roundRectCorners(x0, y0, x1 - x0, y1 - y0, radius, color);
			case HudPen.RING -> {
				canvas.fill(x0, y0, x1, y0 + 1, color);
				canvas.fill(x0, y1 - 1, x1, y1, color);
				canvas.fill(x0, y0 + 1, x0 + 1, y1 - 1, color);
				canvas.fill(x1 - 1, y0 + 1, x1, y1 - 1, color);
			}
			case HudPen.ITEM -> canvas.roundRectCorners(x0, y0, x1 - x0, y1 - y0, Math.min(2, (x1 - x0) / 4), 0x998E8A83);
			case HudPen.SPRITE, HudPen.ICON -> canvas.roundRectCorners(x0, y0, x1 - x0, y1 - y0, Math.min(2, (x1 - x0) / 4),
				Palette.withAlpha(color, (color >>> 24) / 255.0F * 0.6F));
			default -> canvas.fill(x0, y0, x1, y1, color);
		}
	}
}
