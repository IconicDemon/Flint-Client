import { useEffect, useMemo, useRef, useState } from "react";
import { api, errorText, type OtherScreenshot, type Screenshot, type ScreenshotFolder } from "../../lib/api";
import { bytes } from "../../lib/format";
import { useT } from "../../lib/i18n";
import { Button, Checkbox, EmptyState, IconButton, Spinner } from "../../ui/controls";
import { Icon } from "../../ui/Icon";
import { Menu, Popover, useToast, type MenuItem } from "../../ui/overlays";
import { byDay, takenAt, whenText } from "./shotDates";
import { folderShown, markSeen, pickFolder, readPicks, shownFromFolders, unseenFolders, writePicks, type FolderPicks } from "./shotFolders";

type OtherList = { folders: ScreenshotFolder[]; shots: OtherScreenshot[] };

/** This run's lists per profile (and the other folders' list): coming back to the tab shows them at once while Flint checks again quietly. */
const shownLists = new Map<string, Screenshot[]>();
let shownOthers: OtherList | null = null;

/** The grid's two groups: this profile's own screenshots ("Flint") and the other launchers' folders the player picked. */
type Group = "flint" | "other";

/** One card: this profile's shot (by name) or another folder's (by the path Flint sent). */
type Shown = { key: string; group: Group; shot: Screenshot; path?: string; at: Date };

/**
 * A profile's screenshots and, when Flint finds other launchers' screenshot folders, the ones in the folders the player
 * picks (by path: Flint never names another app). Newest first under day headers, each card with the time it was taken.
 * Read-only: a shot opens in the system's picture viewer or shows in its folder; another folder's can also be copied into
 * this profile. Pictures load as their cards scroll into view (screenshots.rs scales them down once per run).
 */
export function ScreenshotsTab({ profileId }: { profileId: string }) {
  const t = useT();
  const [shots, setShots] = useState<Screenshot[] | null>(() => shownLists.get(profileId) ?? null);
  const [others, setOthers] = useState<OtherList | null>(() => shownOthers);
  const [error, setError] = useState<string | null>(null);
  const [group, setGroup] = useState<"all" | Group>("all");
  const [picks, setPicks] = useState<FolderPicks>(readPicks);
  const pick = (next: FolderPicks) => {
    setPicks(next);
    writePicks(next);
  };

  const loadOwn = (live: () => boolean) =>
    api
      .screenshots(profileId)
      .then((got) => {
        shownLists.set(profileId, got);
        if (live()) setShots(got);
      })
      .catch((e) => live() && setError(errorText(e)));

  useEffect(() => {
    let live = true;
    setShots(shownLists.get(profileId) ?? null);
    void loadOwn(() => live);
    void api
      .otherScreenshots()
      .then((got) => {
        shownOthers = got;
        if (live) setOthers(got);
      })
      // Other launchers' folders are a bonus: if they can't be read, the tab shows this profile's own.
      .catch(() => live && setOthers({ folders: [], shots: [] }));
    return () => {
      live = false;
    };
  }, [profileId]);

  const folders = others?.folders ?? [];
  const firstLook = unseenFolders(folders, picks).length > 0;

  const all = useMemo<Shown[]>(() => {
    const own: Shown[] = (shots ?? []).map((shot) => ({ key: `flint/${shot.name}`, group: "flint", shot, at: takenAt(shot) }));
    const theirs: Shown[] = shownFromFolders(others?.shots ?? [], picks).map((o) => ({ key: o.path, group: "other", shot: o, path: o.path, at: takenAt(o) }));
    return [...own, ...theirs];
  }, [shots, others, picks]);

  if (error && !shots) return <EmptyState icon="alert" title={t("workspace.screenshots.readFailed")} body={error} />;
  if (!shots) return <div className="ws-loading"><Spinner /></div>;

  const ownCount = shots.length;
  const otherCount = all.length - ownCount;
  const both = ownCount > 0 && otherCount > 0;
  const picked = both ? group : "all";
  const visible = picked === "all" ? all : all.filter((s) => s.group === picked);
  const groups = byDay(visible, (s) => s.at);
  const toggle = (path: string, show: boolean) => pick(pickFolder(picks, path, show));
  const openFolder = (
    <Button size="sm" onClick={() => void api.revealFolder("screenshots", profileId)}>
      {t("workspace.screenshots.openFolder")}
    </Button>
  );

  // Nothing to show (and no folder list to answer): one message with its actions, no empty bar above it.
  if (all.length === 0 && !firstLook) {
    if (others === null) return <div className="ws-loading"><Spinner /></div>;
    return (
      <EmptyState
        icon="image"
        title={t("workspace.screenshots.none")}
        body={t("workspace.screenshots.noneBody")}
        action={
          <span className="shots-empty-actions">
            {folders.length > 0 && <FolderPicker folders={folders} picks={picks} onToggle={toggle} />}
            {openFolder}
          </span>
        }
      />
    );
  }

  return (
    <section className="shots-tab">
      {firstLook && (
        <section className="shots-found" aria-labelledby="shots-found-title">
          <div className="shots-found-head">
            <span className="shots-found-text">
              <h3 id="shots-found-title">{t("workspace.screenshots.found.title")}</h3>
              <span className="muted">{t("workspace.screenshots.found.body")}</span>
            </span>
            <Button size="sm" onClick={() => pick(markSeen(picks, folders))}>
              {t("common.done")}
            </Button>
          </div>
          <FolderList folders={folders} picks={picks} onToggle={toggle} />
        </section>
      )}
      <div className="shots-bar">
        {both ? (
          <div className="chip-wrap shots-sources" role="radiogroup" aria-label={t("workspace.screenshots.sources")}>
            <GroupChip on={picked === "all"} label={t("workspace.screenshots.all")} count={all.length} onPick={() => setGroup("all")} />
            <GroupChip on={picked === "flint"} label={t("workspace.screenshots.source.flint")} count={ownCount} onPick={() => setGroup("flint")} />
            <GroupChip on={picked === "other"} label={t("workspace.screenshots.otherFolders")} count={otherCount} onPick={() => setGroup("other")} />
          </div>
        ) : (
          <span />
        )}
        <span className="shots-bar-actions">
          {folders.length > 0 && !firstLook && <FolderPicker folders={folders} picks={picks} onToggle={toggle} />}
          {openFolder}
        </span>
      </div>
      {ownCount === 0 && otherCount > 0 && <p className="faint shots-note">{t("workspace.screenshots.othersOnly")}</p>}
      {all.length === 0 ? (
        <EmptyState icon="image" title={t("workspace.screenshots.none")} body={t("workspace.screenshots.noneBody")} />
      ) : (
        groups.map((day) => (
          <section key={day.key} className="shots-day" aria-label={day.label}>
            <h3 className="shots-day-title">
              {day.label}
              <span className="faint">{day.items.length}</span>
            </h3>
            <div className="shots-grid">
              {day.items.map((s) => (
                <ShotCard key={s.key} profileId={profileId} shown={s} onCopied={() => void loadOwn(() => true)} />
              ))}
            </div>
          </section>
        ))
      )}
    </section>
  );
}

function GroupChip({ on, label, count, onPick }: { on: boolean; label: string; count: number; onPick: () => void }) {
  return (
    <button type="button" role="radio" aria-checked={on} className={`chip shots-chip ${on ? "is-on" : ""}`} onClick={onPick}>
      {label}
      <span className="shots-chip-count">{count}</span>
    </button>
  );
}

/** The other launchers' folders by path, each with how many screenshots it holds, ticked when its screenshots show. */
function FolderList({ folders, picks, onToggle }: { folders: ScreenshotFolder[]; picks: FolderPicks; onToggle: (path: string, show: boolean) => void }) {
  return (
    <ul className="shots-folders">
      {folders.map((folder) => (
        <li key={folder.path}>
          <Checkbox className="shots-folder" checked={folderShown(picks, folder.path)} onChange={(show) => onToggle(folder.path, show)}>
            <span className="shots-folder-path">{folder.path}</span>
            <span className="shots-folder-count">{folder.count}</span>
          </Checkbox>
        </li>
      ))}
    </ul>
  );
}

/** "Choose folders": the same checklist, any time after the first look. */
function FolderPicker({ folders, picks, onToggle }: { folders: ScreenshotFolder[]; picks: FolderPicks; onToggle: (path: string, show: boolean) => void }) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const anchor = useRef<HTMLButtonElement>(null);
  return (
    <>
      <Button ref={anchor} size="sm" aria-haspopup="dialog" aria-expanded={open} onClick={() => setOpen((o) => !o)}>
        {t("workspace.screenshots.chooseFolders")}
      </Button>
      <Popover anchor={anchor} open={open} onClose={() => setOpen(false)} placement="bottom-end" label={t("workspace.screenshots.folders")} className="shots-folders-pop">
        <span className="shots-folders-pop-title">{t("workspace.screenshots.folders")}</span>
        <FolderList folders={folders} picks={picks} onToggle={onToggle} />
      </Popover>
    </>
  );
}

function ShotCard({ profileId, shown, onCopied }: { profileId: string; shown: Shown; onCopied: () => void }) {
  const t = useT();
  const toast = useToast();
  const ref = useRef<HTMLElement>(null);
  const more = useRef<HTMLButtonElement>(null);
  const [menu, setMenu] = useState(false);
  const [picture, setPicture] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);
  const { shot, path } = shown;

  useEffect(() => {
    const node = ref.current;
    if (!node) return;
    let live = true;
    const observer = new IntersectionObserver(
      (entries) => {
        if (!entries.some((e) => e.isIntersecting)) return;
        observer.disconnect();
        void (path ? api.otherScreenshotPicture(path) : api.screenshotPicture(profileId, shot.name))
          .then((url) => live && setPicture(url))
          .catch(() => live && setFailed(true));
      },
      { rootMargin: "200px" },
    );
    observer.observe(node);
    return () => {
      live = false;
      observer.disconnect();
    };
  }, [profileId, shot.name, shot.modified, path]);

  const open = (reveal: boolean) =>
    void (path ? api.openOtherScreenshot(path, reveal) : api.openScreenshot(profileId, shot.name, reveal)).catch((e) =>
      toast({ tone: "danger", title: t("workspace.screenshots.openFailed"), body: errorText(e) }),
    );
  const copy = (from: string) =>
    void api
      .copyOtherScreenshot(profileId, from)
      .then(() => {
        toast({ tone: "success", title: t("workspace.screenshots.copied") });
        onCopied();
      })
      .catch((e) => toast({ tone: "danger", title: t("workspace.screenshots.copyFailed"), body: errorText(e) }));
  const when = whenText(shown.at);
  // The same menu on every card; another folder's screenshot can also be copied into this profile.
  const items: MenuItem[] = [
    { label: t("workspace.screenshots.open"), onSelect: () => open(false) },
    { label: t("common.showInFolder"), onSelect: () => open(true) },
    ...(path ? [{ label: t("workspace.screenshots.copyToFlint"), onSelect: () => copy(path) }] : []),
  ];

  return (
    <article ref={ref} className={`shot-card ${menu ? "is-menu" : ""}`} title={path ? t("workspace.screenshots.readOnlyOther") : shot.name}>
      <button type="button" className="shot-pic" onClick={() => open(false)} aria-label={`${t("workspace.screenshots.open")}: ${when}`}>
        {picture ? (
          <img src={picture} alt="" draggable={false} />
        ) : (
          <span className="shot-pic-wait" aria-hidden="true">
            {failed ? <Icon name="image" size={20} /> : <Spinner size={14} />}
          </span>
        )}
      </button>
      <div className="shot-meta">
        <span className="shot-text">
          <strong>{when}</strong>
          <span className="faint">
            {t(path ? "workspace.screenshots.otherFolder" : "workspace.screenshots.source.flint")} · {bytes(shot.size)}
          </span>
        </span>
        <IconButton ref={more} icon="more" size="sm" label={t("workspace.screenshots.actions")} aria-haspopup="menu" aria-expanded={menu} onClick={() => setMenu((m) => !m)} />
        <Popover anchor={more} open={menu} onClose={() => setMenu(false)} placement="bottom-end" label={t("workspace.screenshots.actions")}>
          <Menu items={items} onClose={() => setMenu(false)} />
        </Popover>
      </div>
    </article>
  );
}
