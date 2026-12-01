import { useEffect, useRef, useState } from "react";
import { api, errorText, type Screenshot } from "../../lib/api";
import { bytes, shortDate } from "../../lib/format";
import { useT } from "../../lib/i18n";
import { Button, EmptyState, IconButton, Spinner } from "../../ui/controls";
import { Icon } from "../../ui/Icon";
import { useToast } from "../../ui/overlays";

/** This run's lists per profile: coming back to the tab shows them at once while Flint checks again quietly. */
const shownLists = new Map<string, Screenshot[]>();
/** Shown pictures stay at the size the world cards' icons sit in, at 16:9. */
const PICTURE = { width: 96, height: 54, objectFit: "cover", imageRendering: "auto" } as const;

/**
 * A profile's screenshots, newest first, read-only: each opens in the system's picture viewer or shows in its folder.
 * Pictures load as their cards scroll into view (screenshots.rs scales them down once per run).
 */
export function ScreenshotsTab({ profileId }: { profileId: string }) {
  const t = useT();
  const [shots, setShots] = useState<Screenshot[] | null>(() => shownLists.get(profileId) ?? null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    let live = true;
    setShots(shownLists.get(profileId) ?? null);
    void api
      .screenshots(profileId)
      .then((got) => {
        shownLists.set(profileId, got);
        if (live) setShots(got);
      })
      .catch((e) => live && setError(errorText(e)));
    return () => {
      live = false;
    };
  }, [profileId]);

  if (error && !shots) return <EmptyState icon="alert" title={t("workspace.screenshots.readFailed")} body={error} />;
  if (!shots) return <div className="ws-loading"><Spinner /></div>;
  const openFolder = (
    <Button icon="folder" onClick={() => void api.revealFolder("screenshots", profileId)}>
      {t("workspace.screenshots.openFolder")}
    </Button>
  );
  if (shots.length === 0) return <EmptyState icon="image" title={t("workspace.screenshots.none")} body={t("workspace.screenshots.noneBody")} />;
  return (
    <section className="worlds-tab">
      <div className="world-grid">
        {shots.map((s) => (
          <ShotCard key={s.name} profileId={profileId} shot={s} />
        ))}
      </div>
      {openFolder}
    </section>
  );
}

function ShotCard({ profileId, shot }: { profileId: string; shot: Screenshot }) {
  const t = useT();
  const toast = useToast();
  const ref = useRef<HTMLElement>(null);
  const [picture, setPicture] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    const node = ref.current;
    if (!node) return;
    let live = true;
    const observer = new IntersectionObserver(
      (entries) => {
        if (!entries.some((e) => e.isIntersecting)) return;
        observer.disconnect();
        void api
          .screenshotPicture(profileId, shot.name)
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
  }, [profileId, shot.name, shot.modified]);

  const open = (reveal: boolean) =>
    void api.openScreenshot(profileId, shot.name, reveal).catch((e) => toast({ tone: "danger", title: t("workspace.screenshots.openFailed"), body: errorText(e) }));

  return (
    <article ref={ref} className="world-card">
      {picture ? (
        <img src={picture} alt="" style={PICTURE} draggable={false} />
      ) : (
        <span className="world-icon" style={PICTURE} aria-hidden="true">
          {failed ? <Icon name="image" size={20} /> : <Spinner size={14} />}
        </span>
      )}
      <span>
        <strong title={shot.name}>{shot.name}</strong>
        <span className="faint">
          {shot.modified ? shortDate(shot.modified) : ""} · {bytes(shot.size)}
        </span>
        <span style={{ display: "flex", gap: 6, marginTop: 6 }}>
          <Button size="sm" icon="image" onClick={() => open(false)}>
            {t("workspace.screenshots.open")}
          </Button>
          <IconButton icon="folder" size="sm" label={t("common.showInFolder")} onClick={() => open(true)} />
        </span>
      </span>
    </article>
  );
}
