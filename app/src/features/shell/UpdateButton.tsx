import { useEffect, useRef, useState, type CSSProperties } from "react";
import { api } from "../../lib/api";
import { useT } from "../../lib/i18n";
import { Markdown } from "../../lib/markdown";
import { useStoreSelect } from "../../lib/store";
import { canInstallNow, installAndRestart, megabytes, progressLabel, releaseName, retryUpdate, startUpdate, useUpdates, WEBSITE } from "../../lib/updater";
import { Button, Progress, Spinner } from "../../ui/controls";
import { Icon } from "../../ui/Icon";
import { FlintMark } from "../../ui/Logo";
import { Popover } from "../../ui/overlays";

/** The release's full notes, tucked below the button as a collapsed "See what's new": the update is one click; the
 * changelog is there for anyone who wants it, never in the way. */
function WhatsNew({ notes }: { notes: string }) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const body = notes.trim();
  if (!body) return null;
  return (
    <div className={`update-whatsnew ${open ? "is-open" : ""}`}>
      <button type="button" className="update-whatsnew-toggle" aria-expanded={open} onClick={() => setOpen((o) => !o)}>
        <Icon name="chevronRight" size={13} />
        {t(open ? "shell.update.whatsNewHide" : "shell.update.whatsNew")}
      </button>
      {open && <Markdown source={body} className="update-notes" />}
    </div>
  );
}

/**
 * The top bar's Update action, beside the account chip. Nothing shows while Flint is current (or while a quiet check
 * runs); once a newer version is published it appears as a compact "Update" chip. Its panel is short on purpose (owner,
 * 1.0.4): the version, the release's name and one Update button. The full notes are in News and on flintclient.com.
 * Update downloads with real progress, checks the signature, then restarts Flint into the new version by itself, unless
 * Minecraft is running: then it waits, so a game is never cut short.
 */
export function UpdateButton() {
  const t = useT();
  const update = useUpdates();
  const gameRunning = useStoreSelect((s) => Object.values(s.states).some((st) => st.state === "running" || st.state === "launching"));
  const [open, setOpen] = useState(false);
  // The release's name is known while the update is "available"; it stays shown through download and install.
  const [name, setName] = useState<string | null>(null);
  // Update was pressed here: once the download is ready, Flint restarts into it by itself (when no game runs).
  const [auto, setAuto] = useState(false);
  const anchor = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (update.phase === "available") setName(releaseName(update.notes));
  }, [update]);
  useEffect(() => {
    if (auto && update.phase === "ready" && canInstallNow(update, gameRunning)) void installAndRestart(gameRunning);
  }, [auto, update, gameRunning]);

  const visible =
    update.phase === "available" ||
    update.phase === "downloading" ||
    update.phase === "ready" ||
    update.phase === "installing" ||
    (update.phase === "error" && update.during !== "check");
  if (!visible) return null;

  const label =
    update.phase === "downloading" ? progressLabel(update.received, update.total)
    : update.phase === "ready" ? t("shell.update.restart")
    : update.phase === "installing" ? t("shell.update.installing")
    : update.phase === "error" ? t("shell.update.failed")
    : t("shell.update.chip");
  const version = "version" in update ? update.version : null;
  const share = update.phase === "downloading" && update.total ? Math.min(1, update.received / update.total) : null;
  const start = () => {
    setAuto(true);
    startUpdate();
  };

  return (
    <>
      <button
        ref={anchor}
        type="button"
        className={`update-chip is-${update.phase}`}
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-label={version ? t("shell.update.chipLabel", { version, label }) : label}
        style={share !== null ? ({ "--update-share": share } as CSSProperties) : undefined}
        onClick={() => setOpen((o) => !o)}
      >
        {/* Text only (audit G4); a spinner only while it works. */}
        {update.phase === "downloading" || update.phase === "installing" ? (
          <span className="update-chip-icon" aria-hidden="true">
            <Spinner size={12} />
          </span>
        ) : (
          // Shown only when the chip's word gives way to the toast rail (overlays.tsx squeeze, "chips").
          <span className="update-chip-icon is-squeeze-only" aria-hidden="true">
            <Icon name={update.phase === "error" ? "alert" : update.phase === "ready" ? "refresh" : "download"} size={13} />
          </span>
        )}
        <span className="update-chip-label">{label}</span>
      </button>
      <Popover anchor={anchor} open={open} onClose={() => setOpen(false)} placement="bottom-end" label={t("shell.update.panelLabel")} className="update-pop">
        {update.phase === "available" ? (
          // The update is one click: the big primary button first (download + apply, no scrolling), a compact line of what
          // it is, and the changelog tucked below as "See what's new".
          <>
            <Button variant="primary" size="lg" className="update-go update-go-primary" onClick={start} data-autofocus>
              {t("shell.update.updateTo", { version: update.version })}
            </Button>
            <div className="update-meta">
              <span className="update-mark is-sm" aria-hidden="true">
                <FlintMark size={16} />
              </span>
              <span className="update-meta-text">
                <strong>Flint {update.version}</strong>
                {name && <span title={name}>{name}</span>}
              </span>
            </div>
            <WhatsNew notes={update.notes} />
          </>
        ) : (
          <>
            <div className="update-card">
              <span className="update-mark" aria-hidden="true">
                <FlintMark size={22} />
              </span>
              <span className="update-title">
                <strong>Flint {version}</strong>
                {name && <span title={name}>{name}</span>}
              </span>
            </div>
            {update.phase === "downloading" && (
              <div className="update-progress">
                <Progress value={update.total ? update.received / update.total : null} label={t("shell.update.downloading")} />
                <span className="faint">
                  {update.total ? t("shell.update.receivedOfTotal", { received: megabytes(update.received), total: megabytes(update.total) }) : megabytes(update.received)}
                </span>
              </div>
            )}
            {update.phase === "ready" && (
              <>
                {gameRunning && <p className="update-note">{t("shell.update.waitForGame")}</p>}
                <Button variant="primary" icon="refresh" className="update-go" disabled={!canInstallNow(update, gameRunning)} onClick={() => void installAndRestart(gameRunning)}>
                  {t("shell.update.restart")}
                </Button>
              </>
            )}
            {update.phase === "installing" && <p className="update-note">{t("shell.update.installingNote")}</p>}
            {update.phase === "error" && (
              <>
                <p className="update-note is-danger">{update.message}</p>
                {/* Retry takes the step the failure called for (updater.ts retryStep); when nothing in Flint can fix it,
                    the last step is the website, never the same failing download again. */}
                {update.next === "website" ? (
                  <Button variant="secondary" icon="download" className="update-go" onClick={() => void api.openExternal(WEBSITE)}>
                    {t("shell.update.website")}
                  </Button>
                ) : (
                  <Button variant="secondary" icon="refresh" className="update-go" onClick={() => retryUpdate()}>
                    {t("common.retry")}
                  </Button>
                )}
              </>
            )}
          </>
        )}
      </Popover>
    </>
  );
}
