import { useCallback, useEffect, useRef, useState } from "react";
import { api, errorText, onFileDrop, type AddFilesResult, type AddedFile, type Profile } from "../../lib/api";
import { useT, type MessageKey } from "../../lib/i18n";
import { sound } from "../../lib/sound";
import { Spinner } from "../../ui/controls";
import { Icon, type IconName } from "../../ui/Icon";
import { useToast } from "../../ui/overlays";

/**
 * The player's own mod jars, resource packs and shader packs into a profile: Add from file (the system's picker) and files dropped on the Content tab from
 * the computer's file manager. The backend (src-tauri/src/custommods.rs) checks each one and says what became of it;
 * `result` holds that until the player closes it.
 */
export function useAddModFiles(profile: Profile, onChanged: () => void) {
  const t = useT();
  const toast = useToast();
  const [adding, setAdding] = useState(false);
  const [dragging, setDragging] = useState(false);
  const [result, setResult] = useState<AddFilesResult | null>(null);
  const busy = useRef(false);

  const add = useCallback(
    async (paths: string[]) => {
      if (!paths.length || busy.current) return;
      busy.current = true;
      setAdding(true);
      setResult(null);
      try {
        const out = await api.addContentFiles(profile.id, paths);
        setResult(out);
        const ok = out.results.some((r) => r.status === "added" || r.status === "off");
        sound.play(ok ? "success" : "error");
      } catch (e) {
        toast({ tone: "danger", title: t("workspace.added.failed"), body: errorText(e) });
      } finally {
        busy.current = false;
        setAdding(false);
        onChanged();
      }
    },
    [profile.id, onChanged, t, toast],
  );

  const pick = useCallback(async () => {
    try {
      const paths = await api.pickModFiles();
      if (paths.length) await add(paths);
    } catch (e) {
      toast({ tone: "danger", title: t("workspace.added.failed"), body: errorText(e) });
    }
  }, [add, t, toast]);

  // Files from the file manager, while this tab shows: dragged over (the drop area shows), dropped (added), or taken away.
  useEffect(
    () =>
      onFileDrop((drop) => {
        if (drop.type === "over") setDragging(true);
        else if (drop.type === "leave") setDragging(false);
        else {
          setDragging(false);
          void add(drop.paths);
        }
      }),
    [add],
  );

  return { adding, dragging, result, pick, add, close: () => setResult(null) };
}

/** Over the Content tab while files are dragged over the window. A vanilla profile takes resource packs only. */
export function DropArea({ profile, takesMods }: { profile: Profile; takesMods: boolean }) {
  const t = useT();
  return (
    <div className="ct-drop" role="status" aria-live="polite">
      <div className="ct-drop-card">
        <Icon name="upload" size={30} />
        <strong>{t("workspace.drop.title", { name: profile.name })}</strong>
        <span>{takesMods ? t("workspace.drop.body", { version: profile.gameVersion }) : t("workspace.drop.vanilla")}</span>
      </div>
    </div>
  );
}

const STATUS: Record<AddedFile["status"], { label: MessageKey; icon: IconName; tone: string }> = {
  added: { label: "workspace.added.status.added", icon: "check", tone: "is-ok" },
  off: { label: "workspace.added.status.off", icon: "alert", tone: "is-warn" },
  same: { label: "workspace.added.status.same", icon: "info", tone: "is-same" },
  refused: { label: "workspace.added.status.refused", icon: "x", tone: "is-bad" },
};

const fileOf = (path: string) => path.split(/[\\/]/).pop() ?? path;

/** What became of the files just added (or "Adding…" while they're checked). */
export function AddedPanel({ adding, result, onClose }: { adding: boolean; result: AddFilesResult | null; onClose: () => void }) {
  const t = useT();
  if (adding) {
    return (
      <div className="ct-added is-busy" role="status">
        <Spinner size={16} /> {t("workspace.added.adding")}
      </div>
    );
  }
  if (!result) return null;
  const went = result.results.filter((r) => r.status === "added" || r.status === "off").length;
  return (
    <section className="ct-added" aria-label={t("workspace.added.label")}>
      <header>
        <strong>{t("workspace.added.summary", { added: went, total: result.results.length })}</strong>
        {result.restart && <span className="faint">{t("workspace.added.restart")}</span>}
        <button type="button" className="ct-added-close" aria-label={t("workspace.added.close")} onClick={onClose}>
          <Icon name="x" size={15} />
        </button>
      </header>
      <ul>
        {result.results.map((r) => {
          const s = STATUS[r.status];
          return (
            <li key={r.source} className={s.tone}>
              <Icon name={s.icon} size={15} />
              <div>
                <span className="ct-added-name">
                  <strong>{r.name ?? fileOf(r.source)}</strong>
                  {r.version && <span className="faint">{r.version}</span>}
                  <span className="ct-added-status">{t(s.label)}</span>
                </span>
                {r.name && <span className="faint ct-added-file">{r.fileName ?? fileOf(r.source)}</span>}
                {r.reason && <span className="ct-added-reason">{r.reason}</span>}
                {r.notes.map((n) => (
                  <span key={n} className="ct-added-note">
                    {n}
                  </span>
                ))}
              </div>
            </li>
          );
        })}
      </ul>
      {(result.loader || result.installed.length > 0 || result.missing.length > 0) && (
        <footer>
          {result.loader && <p>{t("workspace.added.loader", { from: result.loader.from ?? "—", to: result.loader.to, names: result.loader.by.join(", ") })}</p>}
          {result.installed.length > 0 && <p>{t("workspace.added.installed", { names: result.installed.join(", ") })}</p>}
          {result.missing.map((m) => (
            <p key={m} className="is-warn">
              {m}
            </p>
          ))}
        </footer>
      )}
    </section>
  );
}
