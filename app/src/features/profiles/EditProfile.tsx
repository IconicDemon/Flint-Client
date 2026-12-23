import { useEffect, useMemo, useRef, useState } from "react";
import { api, errorText, type LoaderVersions, type Profile } from "../../lib/api";
import { TILE_NAMES, tileColor } from "../../lib/color";
import { GLYPH_GROUPS } from "../../lib/glyphs";
import { flintInGame, profileWantsFlint } from "../../lib/flintInGame";
import { useT, type MessageKey } from "../../lib/i18n";
import { useSettings } from "../../lib/settings";
import { useStoreSelect } from "../../lib/store";
import { versionMeta } from "../../lib/versions";
import { Badge, Button, Segmented, Spinner, TextField } from "../../ui/controls";
import { Icon } from "../../ui/Icon";
import { Modal, Tooltip, useToast } from "../../ui/overlays";
import { ColorGraph, rememberColor } from "./ColorGraph";
import { GlyphTile, ItemTile, loadIconCatalog, ProfileIcon, useIconCatalog } from "./ProfileIcon";

type Mode = "icons" | "minecraft" | "picture" | "version";

/** The drawn icons' groups (lib/glyphs.ts), by their English name. */
const GLYPH_GROUP_NAME: Record<string, MessageKey> = {
  Power: "workspace.edit.group.power",
  Battle: "workspace.edit.group.battle",
  Nature: "workspace.edit.group.nature",
  Creatures: "workspace.edit.group.creatures",
  Fun: "workspace.edit.group.fun",
};

/** The curated tiles, as small swatches above the colour graph (a click picks one by name). */
function TilePresets({ value, onChange }: { value: string; onChange: (name: string) => void }) {
  const t = useT();
  return (
    <div className="ep-presets" role="radiogroup" aria-label={t("workspace.edit.presets")}>
      {TILE_NAMES.map((n) => (
        <button key={n} type="button" role="radio" aria-checked={n === value} aria-label={n} title={n.replace(/^w/, (c) => c.toUpperCase())} className={`ep-preset ${n === value ? "is-on" : ""}`} onClick={() => onChange(n)}>
          <span className={`picon picon-tile tile-${n}`} />
        </button>
      ))}
    </div>
  );
}

/** What a drawn icon is called: `ice-cream` is "Ice cream". */
function glyphName(id: string): string {
  return id.replace(/-/g, " ").replace(/^w/, (c) => c.toUpperCase());
}

/** The item groups the backend offers (profileicon.rs ICON_GROUPS), by their English name; any other name shows as it comes. */
const GROUP_NAME: Partial<Record<string, MessageKey>> = {
  Treasure: "workspace.edit.group.treasure",
  Combat: "workspace.edit.group.combat",
  Tools: "workspace.edit.group.tools",
  Magic: "workspace.edit.group.magic",
  Food: "workspace.edit.group.food",
  Blocks: "workspace.edit.group.blocks",
};

/** What each offered texture is called (the tooltip and the screen reader's name). */
function itemName(path: string): string {
  const base = path
    .slice(path.indexOf("/") + 1)
    .replace(/_(side|front|standby|00)$/, "");
  return base
    .replace(/_/g, " ")
    .replace(/^\w/, (c) => c.toUpperCase())
    .replace("Tnt", "TNT");
}

/**
 * Edit a profile: its name and its icon. The icon is a Minecraft item on a coloured tile (the items' pictures come from the
 * player's own installed Minecraft), the player's own picture, or the version's picture as before.
 */
export function EditProfile({ profile, onClose }: { profile: Profile | null; onClose: () => void }) {
  const store = useStoreSelect((s) => ({
    reloadProfiles: s.reloadProfiles,
    profiles: s.profiles,
  }));
  const t = useT();
  const toast = useToast();
  const found = useIconCatalog();
  // The profile as it is now (a picture chosen in this dialog applies at once and is read back from the store).
  const live = profile ? (store.profiles.find((p) => p.id === profile.id) ?? profile) : null;
  const [name, setName] = useState("");
  const [mode, setMode] = useState<Mode>("version");
  const [item, setItem] = useState("item/flint_and_steel");
  const [glyph, setGlyph] = useState("flame");
  const [color, setColor] = useState("ember");
  const [busy, setBusy] = useState(false);
  const [choosing, setChoosing] = useState(false);
  const [query, setQuery] = useState("");
  const list = useRef<HTMLDivElement>(null);
  // Fabric profiles: the loader versions this one may use (loader.rs), and the one picked here (applied on Save).
  const [loaders, setLoaders] = useState<LoaderVersions | null>(null);
  const [loaderError, setLoaderError] = useState<string | null>(null);
  const [loader, setLoader] = useState<string | null>(null);
  // "Flint in game" for this profile (runtime.rs profile_wants), applied on Save like the rest.
  const [flint, setFlint] = useState(true);
  const fabricId = profile?.loader === "fabric" ? profile.id : null;
  useEffect(() => {
    setLoaders(null);
    setLoaderError(null);
    setLoader(null);
    if (!fabricId) return;
    let alive = true;
    api
      .loaderVersions(fabricId)
      .then((v) => {
        if (!alive) return;
        setLoaders(v);
        setLoader(v.current);
      })
      .catch((e) => alive && setLoaderError(errorText(e)));
    return () => {
      alive = false;
    };
  }, [fabricId]);

  useEffect(() => {
    if (!profile) return;
    setName(profile.name);
    setFlint(profileWantsFlint(profile));
    const icon = profile.icon;
    if (icon?.kind === "item") {
      setMode("minecraft");
      setItem(icon.name);
      setColor(icon.color);
    } else if (icon?.kind === "glyph") {
      setMode("icons");
      setGlyph(icon.name);
      setColor(icon.color);
    } else {
      setMode(icon?.kind === "image" ? "picture" : "version");
    }
    setQuery("");
    // A version installed since the picker last looked brings its pictures.
    void loadIconCatalog().catch(() => {});
  }, [profile]);

  // The profile's own item in view when the items show (it may be far down the list).
  const showing = !!profile && (mode === "icons" || (mode === "minecraft" && !!found));
  useEffect(() => {
    if (showing) list.current?.querySelector(".ep-cell.is-on")?.scrollIntoView({ block: "center" });
    // Only when the list appears, not as the player picks.
  }, [showing]);

  // The groups as the search leaves them (by name, as the tooltips say).
  const groups = useMemo(() => {
    const q = query.trim().toLowerCase();
    return (found?.groups ?? [])
      .map((g) => ({ ...g, icons: q ? g.icons.filter((n) => itemName(n).toLowerCase().includes(q)) : g.icons }))
      .filter((g) => g.icons.length > 0);
  }, [found, query]);

  const glyphGroups = useMemo(() => {
    const q = query.trim().toLowerCase();
    return GLYPH_GROUPS.map((g) => ({ ...g, icons: q ? g.icons.filter((n) => glyphName(n).toLowerCase().includes(q)) : g.icons })).filter((g) => g.icons.length > 0);
  }, [query]);

  if (!live)
    return (
      <Modal open={false} onClose={onClose} title={t("workspace.edit.title")}>
        {null}
      </Modal>
    );

  const textures = found?.textures ?? {};
  const hasPictures = Object.keys(textures).length > 0;
  const groupLabel = (name: string) => {
    const label = GROUP_NAME[name];
    return label ? t(label) : name;
  };

  const choosePicture = async () => {
    setChoosing(true);
    try {
      const updated = await api.chooseProfileIconPicture(live.id);
      if (updated) await store.reloadProfiles();
    } catch (e) {
      toast({
        tone: "danger",
        title: t("workspace.edit.pictureFailed"),
        body: errorText(e),
      });
    } finally {
      setChoosing(false);
    }
  };

  const save = async () => {
    if (!name.trim()) return;
    setBusy(true);
    try {
      if (name.trim() !== live.name) await api.renameProfile(live.id, name.trim());
      if (mode === "icons") {
        const icon = live.icon;
        if (icon?.kind !== "glyph" || icon.name !== glyph || icon.color !== color) await api.setProfileIcon(live.id, { kind: "glyph", name: glyph, color });
        if (color.startsWith("#")) rememberColor(color);
      } else if (mode === "minecraft" && hasPictures) {
        const icon = live.icon;
        if (icon?.kind !== "item" || icon.name !== item || icon.color !== color)
          await api.setProfileIcon(live.id, {
            kind: "item",
            name: item,
            color,
          });
        if (color.startsWith("#")) rememberColor(color);
      } else if (mode === "version" && live.icon) {
        await api.setProfileIcon(live.id, null);
      }
      if (live.loader === "fabric" && flint !== profileWantsFlint(live)) {
        const switched = await api.setProfileFlintInGame(live.id, flint);
        // The game is running or starting: its mods folder is brought in line at the next Play.
        if (switched.nextLaunch) toast({ tone: "neutral", title: t("workspace.edit.flintNextLaunch") });
      }
      if (loader && loaders && loader !== loaders.current) {
        const switched = await api.setLoader(live.id, loader);
        if (switched.nextLaunch) toast({ tone: "neutral", title: t("workspace.edit.loaderNextLaunch", { version: switched.version }) });
      }
      await store.reloadProfiles();
      onClose();
    } catch (e) {
      toast({
        tone: "danger",
        title: t("workspace.edit.saveFailed"),
        body: errorText(e),
      });
      // Earlier steps (a rename that moved the folder) may have been saved before this one failed.
      void store.reloadProfiles().catch(() => {});
    } finally {
      setBusy(false);
    }
  };

  // What the profile will look like once saved.
  const preview =
    mode === "icons" ? (
      <GlyphTile name={glyph} color={color} size={76} />
    ) : mode === "minecraft" && hasPictures ? (
      <ItemTile name={item} color={color} size={76} texture={textures[item]} />
    ) : mode === "picture" && live.icon?.kind === "image" ? (
      <ProfileIcon profile={live} size={76} />
    ) : (
      <ProfileIcon profile={{ ...live, icon: null }} size={76} />
    );

  return (
    <Modal
      open={!!profile}
      onClose={onClose}
      title={t("workspace.edit.title")}
      width={720}
      footer={
        <>
          <Button variant="ghost" onClick={onClose}>
            {t("common.cancel")}
          </Button>
          <Button variant="primary" onClick={() => void save()} disabled={!name.trim() || busy}>
            {busy ? t("workspace.edit.saving") : t("common.save")}
          </Button>
        </>
      }
    >
      <div className="edit-profile">
        <div className="ep-head">
          <span className="ep-preview" key={`${mode}|${mode === "icons" ? glyph : item}|${color}|${live.icon?.kind === "image" ? live.icon.file : ""}`}>
            {preview}
          </span>
          <TextField
            label={t("workspace.edit.name")}
            value={name}
            maxLength={40}
            data-autofocus
            onChange={(e) => setName(e.target.value)}
            onKeyDown={(e) => e.key === "Enter" && void save()}
          />
        </div>

        {/* Right under the name, so it is found without scrolling past the icon picker (1366x768, 854x480). */}
        {live.loader === "fabric" && <FlintInGamePicker on={flint} onChange={setFlint} />}

        <section className="ep-section" aria-label={t("workspace.edit.icon")}>
          <div className="ep-section-head">
            <strong>{t("workspace.edit.icon")}</strong>
            <Segmented<Mode>
              label={t("workspace.edit.icon")}
              value={mode}
              onChange={setMode}
              options={[
                { value: "icons", label: t("workspace.edit.mode.icons") },
                { value: "minecraft", label: t("workspace.edit.mode.minecraft") },
                { value: "picture", label: t("workspace.edit.mode.picture") },
                { value: "version", label: t("workspace.edit.mode.version") },
              ]}
            />
          </div>

          {mode === "icons" && (
            <div className="ep-pane ep-minecraft">
              <div className="ep-tile-color">
                <span className="ep-label">{t("workspace.edit.tileColor")}</span>
                <TilePresets value={color} onChange={setColor} />
                <ColorGraph value={tileColor(color)} onChange={setColor} />
              </div>
              <div className="ep-items">
                <label className="ep-search">
                  <Icon name="search" size={14} />
                  <input value={query} placeholder={t("workspace.edit.searchIcons")} aria-label={t("workspace.edit.searchIcons")} spellCheck={false} onChange={(e) => setQuery(e.target.value)} />
                </label>
                <div ref={list} className="ep-groups" role="radiogroup" aria-label={t("workspace.edit.iconPicker")}>
                  {glyphGroups.map((g) => (
                    <div key={g.name} className="ep-group">
                      <span className="ep-label">{t(GLYPH_GROUP_NAME[g.name] ?? "workspace.edit.icon")}</span>
                      <div className="ep-grid">
                        {g.icons.map((n, i) => (
                          <Tooltip key={n} label={glyphName(n)}>
                            <button
                              type="button"
                              role="radio"
                              aria-checked={n === glyph}
                              aria-label={glyphName(n)}
                              className={`ep-cell ${n === glyph ? "is-on" : ""}`}
                              style={{ "--i": Math.min(i, 16) } as React.CSSProperties}
                              onClick={() => setGlyph(n)}
                            >
                              <GlyphTile name={n} color={color} size={42} />
                            </button>
                          </Tooltip>
                        ))}
                      </div>
                    </div>
                  ))}
                  {glyphGroups.length === 0 && <p className="ep-note">{t("workspace.edit.noIcon", { query: query.trim() })}</p>}
                </div>
              </div>
            </div>
          )}

          {mode === "minecraft" &&
            (hasPictures ? (
              <div className="ep-pane ep-minecraft">
                <div className="ep-tile-color">
                  <span className="ep-label">{t("workspace.edit.tileColor")}</span>
                  <TilePresets value={color} onChange={setColor} />
                  <ColorGraph value={tileColor(color)} onChange={setColor} />
                </div>
                <div className="ep-items">
                  <label className="ep-search">
                    <Icon name="search" size={14} />
                    <input value={query} placeholder={t("workspace.edit.search")} aria-label={t("workspace.edit.search")} spellCheck={false} onChange={(e) => setQuery(e.target.value)} />
                  </label>
                  <div ref={list} className="ep-groups" role="radiogroup" aria-label={t("workspace.edit.itemPicker")}>
                    {groups.map((g) => (
                      <div key={g.name} className="ep-group">
                        <span className="ep-label">{groupLabel(g.name)}</span>
                        <div className="ep-grid">
                          {g.icons.map((n, i) => (
                            <Tooltip key={n} label={itemName(n)}>
                              <button
                                type="button"
                                role="radio"
                                aria-checked={n === item}
                                aria-label={itemName(n)}
                                className={`ep-cell ${n === item ? "is-on" : ""}`}
                                style={{ "--i": Math.min(i, 16) } as React.CSSProperties}
                                onClick={() => setItem(n)}
                              >
                                <ItemTile name={n} color={color} size={42} texture={textures[n]} />
                              </button>
                            </Tooltip>
                          ))}
                        </div>
                      </div>
                    ))}
                    {groups.length === 0 && <p className="ep-note">{t("workspace.edit.noItem", { query: query.trim() })}</p>}
                  </div>
                </div>
              </div>
            ) : (
              <p className="ep-note">{t("workspace.edit.noItems")}</p>
            ))}

          {mode === "picture" && (
            <div className="ep-pane ep-picture">
              {live.icon?.kind === "image" ? (
                <ProfileIcon profile={live} size={88} className="ep-big" />
              ) : (
                <span className="ep-empty" aria-hidden>
                  <Icon name="image" size={26} />
                </span>
              )}
              <Button variant="secondary" icon="image" onClick={() => void choosePicture()} disabled={choosing}>
                {choosing ? <Spinner size={14} /> : null}
                {t(live.icon?.kind === "image" ? "workspace.edit.chooseAnother" : "workspace.edit.choosePicture")}
              </Button>
              <p className="ep-note">{t("workspace.edit.pictureNote")}</p>
            </div>
          )}

          {mode === "version" && (
            <div className="ep-pane ep-version">
              <span
                className="picon picon-version ep-big"
                style={{
                  width: 88,
                  height: 88,
                  backgroundImage: `url(${versionMeta(live.gameVersion).thumb})`,
                }}
              />
              <p className="ep-note">{t("workspace.edit.versionNote", { version: live.gameVersion })}</p>
            </div>
          )}
        </section>

        {live.loader === "fabric" && <LoaderPicker loaders={loaders} flint={flint} error={loaderError} chosen={loader} onChoose={setLoader} />}
      </div>
    </Modal>
  );
}

/**
 * Edit profile → Flint in game: On (Flint's menu, cosmetics and mods go into the game at Play, as always) or Launcher only
 * (runtime.rs: nothing of Flint's goes in, a copy an earlier Play put there is taken out, the player's own mods stay; Flint
 * still starts the game). For a profile built around the player's own mods. One line says what the choice does, or that
 * Settings has Flint's menu off for every profile.
 */
function FlintInGamePicker({ on, onChange }: { on: boolean; onChange: (on: boolean) => void }) {
  const t = useT();
  const { settings } = useSettings();
  const state = flintInGame({ loader: "fabric", flintInGame: on }, settings.inGameMenu !== false);
  const note: MessageKey = state === "allOff" ? "workspace.edit.flintAllOff" : on ? "workspace.edit.flintOnNote" : "workspace.edit.flintOffNote";
  return (
    <section className="ep-section ep-flint" aria-label={t("workspace.edit.flint")}>
      <div className="ep-section-head">
        <strong>{t("workspace.edit.flint")}</strong>
        <Segmented<"on" | "off">
          label={t("workspace.edit.flint")}
          value={on ? "on" : "off"}
          onChange={(v) => onChange(v === "on")}
          options={[
            { value: "on", label: t("workspace.edit.flintOn") },
            { value: "off", label: t("workspace.edit.flintOff") },
          ]}
        />
      </div>
      <p className="ep-note">{t(note)}</p>
    </section>
  );
}

/**
 * Edit profile → Version: the Fabric loader versions this profile may use, newest first, as other launchers' "Edit
 * installation" lists them. Versions that Flint's runtime or a mod can't run on are left out (one line says how many and
 * why); the profile's own version shows even then, with the reason. The recommended one is marked.
 */
function LoaderPicker({
  loaders,
  flint,
  error,
  chosen,
  onChoose,
}: {
  loaders: LoaderVersions | null;
  /** "Flint in game" as chosen in the dialog (before Save): Launcher only lists what only the profile's own mods allow. */
  flint: boolean;
  error: string | null;
  chosen: string | null;
  onChoose: (v: string) => void;
}) {
  const t = useT();
  const all = loaders ? ((flint ? loaders.versionsFlintOn : loaders.versionsFlintOff) ?? loaders.versions) : [];
  const shown = all.filter((v) => v.allowed || v.current);
  const hidden = all.filter((v) => !v.allowed && !v.current);
  const why = hidden.find((v) => v.reason)?.reason;
  return (
    <section className="ep-section ep-loader" aria-label={t("workspace.edit.loader")}>
      <div className="ep-section-head">
        <strong>{t("workspace.edit.loader")}</strong>
        {loaders?.current && <span className="ep-loader-now">{t("workspace.edit.loaderNow", { version: loaders.current })}</span>}
      </div>
      {error ? (
        <p className="ep-note">{error}</p>
      ) : !loaders ? (
        <div className="ep-loader-wait">
          <Spinner size={16} />
        </div>
      ) : (
        <>
          <div className="ep-loader-list" role="listbox" aria-label={t("workspace.edit.loader")}>
            {shown.map((v) => {
              const on = chosen === v.version;
              return (
                <button
                  key={v.version}
                  type="button"
                  role="option"
                  aria-selected={on}
                  disabled={!v.allowed}
                  className={`ep-loader-row${on ? " is-on" : ""}${v.current ? " is-current" : ""}`}
                  onClick={() => onChoose(v.version)}
                >
                  <span className="ep-loader-version">{v.version}</span>
                  <span className="ep-loader-tags">
                    {v.recommended && <Badge tone="accent">{t("workspace.edit.loaderRecommended")}</Badge>}
                    {v.current && <Badge>{t("workspace.edit.loaderCurrent")}</Badge>}
                    {!v.stable && <Badge tone="warning">{t("workspace.edit.loaderBeta")}</Badge>}
                  </span>
                  {v.reason && <span className="ep-loader-reason">{v.reason}</span>}
                  {on && <Icon name="check" size={15} className="ep-loader-check" />}
                </button>
              );
            })}
          </div>
          {hidden.length > 0 && <p className="ep-note">{t("workspace.edit.loaderHidden", { count: hidden.length, reason: why ?? "" })}</p>}
          {loaders.running && <p className="ep-note">{t("workspace.edit.loaderRunning")}</p>}
        </>
      )}
    </section>
  );
}
