package com.flintclient.legacy;

import com.flintclient.legacy.mods.ArmorStatus;
import com.flintclient.legacy.mods.AutoText;
import com.flintclient.legacy.mods.Backups;
import com.flintclient.legacy.mods.BetterSounds;
import com.flintclient.legacy.mods.MenuBlur;
import com.flintclient.legacy.mods.CullLogs;
import com.flintclient.legacy.mods.DeathInfo;
import com.flintclient.legacy.mods.Discord;
import com.flintclient.legacy.mods.DropPrevention;
import com.flintclient.legacy.mods.ItemDespawn;
import com.flintclient.legacy.mods.Reconnect;
import com.flintclient.legacy.mods.ScrollableTooltips;
import com.flintclient.legacy.mods.ExtraHud;
import com.flintclient.legacy.mods.PlayerModel;
import com.flintclient.legacy.mods.PackDisplay;
import com.flintclient.legacy.mods.ItemInfo;
import com.flintclient.legacy.mods.DamageIndicator;
import com.flintclient.legacy.mods.JumpReset;
import com.flintclient.legacy.mods.BlockIndicator;
import com.flintclient.legacy.mods.HorseStats;
import com.flintclient.legacy.mods.PotionCounter;
import com.flintclient.legacy.mods.Playtime;
import com.flintclient.legacy.mods.Tps;
import com.flintclient.legacy.mods.Stopwatch;
import com.flintclient.legacy.mods.Momentum;
import com.flintclient.legacy.mods.Mousestrokes;
import com.flintclient.legacy.mods.ServerAddress;
import com.flintclient.legacy.mods.HeightLimit;
import com.flintclient.legacy.mods.MemoryUsage;
import com.flintclient.legacy.mods.ViewAngles;
import com.flintclient.legacy.mods.BlockOverlay;
import com.flintclient.legacy.mods.Brightness;
import com.flintclient.legacy.mods.Clock;
import com.flintclient.legacy.mods.Combo;
import com.flintclient.legacy.mods.Coordinates;
import com.flintclient.legacy.mods.Cps;
import com.flintclient.legacy.mods.Crosshair;
import com.flintclient.legacy.mods.DayCounter;
import com.flintclient.legacy.mods.Direction;
import com.flintclient.legacy.mods.Fps;
import com.flintclient.legacy.mods.GuiScale;
import com.flintclient.legacy.mods.HitColor;
import com.flintclient.legacy.mods.ItemCounter;
import com.flintclient.legacy.mods.ItemCustomizer;
import com.flintclient.legacy.mods.Keystrokes;
import com.flintclient.legacy.mods.MotionBlur;
import com.flintclient.legacy.mods.MusicPlayer;
import com.flintclient.legacy.mods.Nametags;
import com.flintclient.legacy.mods.Ping;
import com.flintclient.legacy.mods.PotionEffects;
import com.flintclient.legacy.mods.Reach;
import com.flintclient.legacy.mods.FightHighlights;
import com.flintclient.legacy.mods.FightProgress;
import com.flintclient.legacy.mods.Recap;
import com.flintclient.legacy.mods.Saturation;
import com.flintclient.legacy.mods.Scoreboard;
import com.flintclient.legacy.mods.StreamerMode;
import com.flintclient.legacy.mods.Subtitles;
import com.flintclient.legacy.mods.TntTimer;
import com.flintclient.legacy.mods.ToggleSprint;
import com.flintclient.legacy.mods.UhcOverlay;
import com.flintclient.legacy.mods.VisualPolish;
import com.flintclient.legacy.mods.Waypoints;
import com.flintclient.legacy.mods.FovChanger;
import com.flintclient.legacy.mods.Overlay;
import com.flintclient.legacy.mods.WeatherChanger;
import com.flintclient.legacy.mods.DamageTint;
import com.flintclient.legacy.mods.FogCustomizer;
import com.flintclient.legacy.mods.Camera;
import com.flintclient.legacy.mods.ParticleChanger;
import com.flintclient.legacy.mods.Snaplook;
import com.flintclient.legacy.mods.AutoPerspective;
import com.flintclient.legacy.mods.AutohideHud;
import com.flintclient.legacy.mods.ChunkBorders;
import com.flintclient.legacy.mods.Hitbox;
import com.flintclient.legacy.mods.Titles;
import com.flintclient.legacy.mods.BossBar;
import com.flintclient.legacy.mods.Items2d;
import com.flintclient.legacy.mods.Zoom;
import com.flintclient.legacy.mods.Skins3d;
import com.flintclient.legacy.mods.WavyCapes;
import com.flintclient.legacy.mods.Glint;
import com.flintclient.legacy.mods.Chat;
import com.flintclient.legacy.mods.Tablist;
import com.flintclient.legacy.mods.ColorSaturation;
import com.flintclient.legacy.mods.TimeChanger;
import com.flintclient.legacy.mods.Hypixel;
import com.flintclient.legacy.module.Module;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Every Flint mod on 1.8.9, in the menu's order (by name). */
public final class Modules {
	public final ArmorStatus armorStatus = new ArmorStatus();
	public final BlockOverlay blockOverlay = new BlockOverlay();
	public final Brightness brightness = new Brightness();
	public final Clock clock = new Clock();
	public final Combo combo = new Combo();
	public final Coordinates coordinates = new Coordinates();
	public final Cps cps = new Cps();
	public final Crosshair crosshair = new Crosshair();
	public final DayCounter dayCounter = new DayCounter();
	public final Direction direction = new Direction();
	public final Fps fps = new Fps();
	public final GuiScale guiScale = new GuiScale();
	public final HitColor hitColor = new HitColor();
	public final ItemCounter itemCounter = new ItemCounter();
	public final ItemCustomizer itemCustomizer = new ItemCustomizer();
	public final Keystrokes keystrokes = new Keystrokes();
	public final MotionBlur motionBlur = new MotionBlur();
	public final MusicPlayer musicPlayer = new MusicPlayer();
	public final Nametags nametags = new Nametags();
	public final Ping ping = new Ping();
	public final PotionEffects potionEffects = new PotionEffects();
	public final Reach reach = new Reach();
	/** Recap (null in a release built without it, {@link com.flintclient.client.FlintFeatures#RECAP}: no card, no key). */
	public final @org.jspecify.annotations.Nullable Recap recap = com.flintclient.client.FlintFeatures.RECAP ? new Recap() : null;
	public final Saturation saturation = new Saturation();
	public final Scoreboard scoreboard = new Scoreboard();
	public final StreamerMode streamerMode = new StreamerMode();
	public final Subtitles subtitles = new Subtitles();
	public final TntTimer tntTimer = new TntTimer();
	public final ToggleSprint toggleSprint = new ToggleSprint();
	public final UhcOverlay uhcOverlay = new UhcOverlay();
	public final Waypoints waypoints = new Waypoints();
	public final VisualPolish visualPolish = new VisualPolish();
	public final FovChanger fovChanger = new FovChanger();
	public final Overlay overlay = new Overlay();
	public final WeatherChanger weatherChanger = new WeatherChanger();
	public final DamageTint damageTint = new DamageTint();
	public final FogCustomizer fogCustomizer = new FogCustomizer();
	public final Camera camera = new Camera();
	public final ParticleChanger particleChanger = new ParticleChanger();
	public final Snaplook snaplook = new Snaplook();
	public final AutoPerspective autoPerspective = new AutoPerspective();
	public final AutohideHud autohideHud = new AutohideHud();
	public final ChunkBorders chunkBorders = new ChunkBorders();
	public final Hitbox hitbox = new Hitbox();
	public final Titles titles = new Titles();
	public final BossBar bossBar = new BossBar();
	public final Items2d items2d = new Items2d();
	public final Zoom zoom = new Zoom();
	public final Skins3d skins3d = new Skins3d();
	public final WavyCapes wavyCapes = new WavyCapes();
	public final Glint glint = new Glint();
	public final Chat chat = new Chat();
	public final Tablist tablist = new Tablist();
	public final ColorSaturation colorSaturation = new ColorSaturation();
	public final TimeChanger timeChanger = new TimeChanger();
	public final Hypixel hypixel = new Hypixel();
	/** Kill Sounds and Tier Tagger, as on every line (1.0.8). */
	public final com.flintclient.legacy.mods.KillSounds killSounds = new com.flintclient.legacy.mods.KillSounds();
	public final com.flintclient.legacy.mods.TierTagger tierTagger = new com.flintclient.legacy.mods.TierTagger();
	/** Freelook and Health Indicators, as on every line (1.0.8). */
	public final com.flintclient.legacy.mods.Freelook freelook = new com.flintclient.legacy.mods.Freelook();
	public final com.flintclient.legacy.mods.HealthIndicators healthIndicators = new com.flintclient.legacy.mods.HealthIndicators();
	/** Team Tracker, as on every line (1.0.8). */
	public final com.flintclient.legacy.mods.TeamTracker teamTracker = new com.flintclient.legacy.mods.TeamTracker();
	/** Hurt Cam, as on every line (1.0.8). */
	public final com.flintclient.legacy.mods.HurtCam hurtCam = new com.flintclient.legacy.mods.HurtCam();
	/** Hit Indicator, as on every line (1.0.8). */
	public final com.flintclient.legacy.mods.HitIndicator hitIndicator = new com.flintclient.legacy.mods.HitIndicator();
	/** Armor Bar, as on every line (1.0.8). */
	public final com.flintclient.legacy.mods.ArmorBar armorBar = new com.flintclient.legacy.mods.ArmorBar();
	public final AutoText autoText = new AutoText();
	public final Backups backups = new Backups();
	public final CullLogs cullLogs = new CullLogs();
	public final DeathInfo deathInfo = new DeathInfo();
	public final ItemDespawn itemDespawn = new ItemDespawn();
	public final Reconnect reconnect = new Reconnect();
	public final BetterSounds betterSounds = new BetterSounds();
	public final MenuBlur menuBlur = new MenuBlur();
	public final DropPrevention dropPrevention = new DropPrevention();
	public final Discord discord = new Discord();
	public final ScrollableTooltips scrollableTooltips = new ScrollableTooltips();
	public final ViewAngles viewAngles = new ViewAngles();
	public final MemoryUsage memoryUsage = new MemoryUsage();
	public final HeightLimit heightLimit = new HeightLimit();
	public final ServerAddress serverAddress = new ServerAddress();
	public final Mousestrokes mousestrokes = new Mousestrokes();
	public final Momentum momentum = new Momentum();
	public final Stopwatch stopwatch = new Stopwatch();
	public final Tps tps = new Tps();
	public final Playtime playtime = new Playtime();
	public final PotionCounter potionCounter = new PotionCounter();
	public final HorseStats horseStats = new HorseStats();
	public final BlockIndicator blockIndicator = new BlockIndicator();
	public final JumpReset jumpReset = new JumpReset();
	public final DamageIndicator damageIndicator = new DamageIndicator();
	public final ItemInfo itemInfo = new ItemInfo();
	public final PackDisplay packDisplay = new PackDisplay();
	public final PlayerModel playerModel = new PlayerModel();
	/** The small HUD modules of 1.0.5, drawn by the shared HUD. */
	public final ExtraHud battery = new ExtraHud("battery", "battery");
	public final ExtraHud customText = new ExtraHud("custom_text", "custom_text");
	public final ExtraHud chunkCounter = new ExtraHud("chunk_counter", "chunk_counter");
	public final ExtraHud entityCounter = new ExtraHud("entity_counter", "entity_counter");
	public final ExtraHud weatherDisplay = new ExtraHud("weather_display", "weather_display");
	public final ExtraHud blockAbove = new ExtraHud("block_above", "block_above");
	public final ExtraHud hudShape = new ExtraHud("hud_shape", "hud_shape");
	public final ExtraHud analogClock = new ExtraHud("analog_clock", "analog_clock");
	public final ExtraHud enderChest = new ExtraHud("ender_chest", "ender_chest");
	public final ExtraHud playerHead = new ExtraHud("player_head", "player_head");
	public final ExtraHud lyrics = new ExtraHud("lyrics", "lyrics");
	/** Flint 1.0.8's Fight Review and Lag Source, drawn by the shared HUD from the shared engines (fed by Combat and the packet hook). */
	/** Null in a release built without the fight tools ({@link com.flintclient.client.FlintFeatures#FIGHT_TOOLS}: no card, no page). */
	public final @org.jspecify.annotations.Nullable ExtraHud fightReview =
		com.flintclient.client.FlintFeatures.FIGHT_TOOLS ? new ExtraHud("fight_review", "fight_review") : null;
	public final ExtraHud lagSource = new ExtraHud("lag_source", "lag_source");
	/** Flint 1.0.8's Fight Progress: the shared fight log's fights kept by the shared history, shown on its settings page (null as above). */
	public final @org.jspecify.annotations.Nullable FightProgress fightProgress =
		com.flintclient.client.FlintFeatures.FIGHT_TOOLS ? new FightProgress() : null;
	public final @org.jspecify.annotations.Nullable FightHighlights fightHighlights =
		com.flintclient.client.FlintFeatures.RECAP ? new FightHighlights() : null;
	public final com.flintclient.legacy.mods.InventoryHud inventoryHud = new com.flintclient.legacy.mods.InventoryHud();
	/** Winter Music (the winter event's title music, WinterMusic189). */
	public final com.flintclient.legacy.mods.WinterMusicMod winterMusic = new com.flintclient.legacy.mods.WinterMusicMod();
	/** Flint's own settings (not a mod: no card). */
	public final General general = new General();

	private final List<Module> all;
	private final Module[] array;

	Modules() {
		List<Module> list = new ArrayList<Module>();
		Collections.addAll(list, armorStatus, blockOverlay, brightness, clock, combo, coordinates, cps, crosshair, dayCounter, direction, fps, guiScale,
			hitColor, itemCounter, itemCustomizer, keystrokes, motionBlur, musicPlayer, nametags, ping, potionEffects, reach, saturation, scoreboard, streamerMode,
			subtitles, tntTimer, toggleSprint, uhcOverlay, visualPolish, waypoints, zoom,
			autoText, backups, cullLogs, deathInfo, itemDespawn, reconnect, betterSounds, menuBlur, dropPrevention, discord, scrollableTooltips,
			viewAngles, memoryUsage, heightLimit, serverAddress, mousestrokes, momentum, stopwatch, tps, playtime, potionCounter, horseStats, blockIndicator, jumpReset, damageIndicator, itemInfo, packDisplay, playerModel,
			fovChanger, overlay, weatherChanger, damageTint, fogCustomizer, camera, particleChanger, snaplook, autoPerspective, autohideHud, chunkBorders, hitbox, titles, bossBar, items2d, skins3d, wavyCapes, glint, chat, tablist,
			colorSaturation, timeChanger, hypixel, battery, customText, chunkCounter, entityCounter, weatherDisplay, blockAbove, hudShape, analogClock, enderChest, playerHead, inventoryHud, lyrics, winterMusic,
			lagSource, killSounds, tierTagger, freelook, healthIndicators, teamTracker, hurtCam, hitIndicator, armorBar);
		if (fightReview != null) {
			list.add(fightReview);
		}
		if (fightProgress != null) {
			list.add(fightProgress);
		}
		if (recap != null) {
			list.add(recap);
		}
		if (fightHighlights != null) {
			list.add(fightHighlights);
		}
		Collections.sort(list, new Comparator<Module>() {
			@Override
			public int compare(Module a, Module b) {
				return a.name.compareToIgnoreCase(b.name);
			}
		});
		all = Collections.unmodifiableList(list);
		array = list.toArray(new Module[0]);
	}

	public List<Module> all() {
		return all;
	}

	/** The same, as an array (no iterator per frame). */
	public Module[] array() {
		return array;
	}


	/** The mod backing shared module {@code id} (an older 1.8.9 id is taken too, for scripts and old favourites). */
	public Module byId(String id) {
		String shared = com.flintclient.legacy.shared.Migration189.SHARED_IDS.getOrDefault(id, id);
		for (Module m : array) {
			if (m.id.equals(shared)) {
				return m;
			}
		}
		return null;
	}
}
