import { useEffect, useState } from "react";
import { api, errorText, subscribe, type RepairFix, type RepairResult, type RepairStep } from "../../lib/api";
import { setAiDraft } from "../../lib/assist";
import { relaunchAfter } from "../../lib/repairRelaunch";
import { useT, type MessageKey, type Translate } from "../../lib/i18n";
import { useSettings } from "../../lib/settings";
import { sound } from "../../lib/sound";
import { useStoreSelect } from "../../lib/store";
import { Button, Spinner } from "../../ui/controls";
import { Icon, type IconName } from "../../ui/Icon";
import type { Navigate } from "../shell/Shell";

/** Repair's steps (repair.rs `repair-step` events), in order. */
const STEPS: { id: RepairStep["step"]; label: MessageKey }[] = [
  { id: "read", label: "home.repair.step.read" },
  { id: "check", label: "home.repair.step.check" },
  { id: "fix", label: "home.repair.step.fix" },
  { id: "files", label: "home.repair.step.files" },
  { id: "verify", label: "home.repair.step.verify" },
];

export type RepairRun = { profileId: string; step: RepairStep["step"]; result: RepairResult | null; error: string | null };

/** Starts Repair for a profile and follows its steps; the run ends with the result card's contents. */
export function useRepair() {
  const [run, setRun] = useState<RepairRun | null>(null);
  const reloadProfiles = useStoreSelect((s) => s.reloadProfiles);
  const { update } = useSettings();
  useEffect(() => subscribe<RepairStep>("repair-step", (s) => setRun((r) => (r && r.profileId === s.profileId && !r.result ? { ...r, step: s.step } : r))), []);
  /** `relaunch`: Fix-it after a failed start (Play in its error state) starts the game again once the fix is in. */
  const start = async (profileId: string, relaunch = false) => {
    setRun({ profileId, step: "read", result: null, error: null });
    let again = false;
    try {
      const result = await api.repairProfile(profileId);
      // Repair cleared the custom Java in settings.json; the window's settings must follow, or its next save (any toggle)
      // writes the old path back and the next launch fails the same way.
      if (result.fixed.some((f) => f.kind === "java")) update({ javaPath: "" });
      setRun({ profileId, step: "done", result, error: null });
      again = relaunch && relaunchAfter(result);
      if (result.fixed.length && !result.remaining.length && !again) sound.play("success");
    } catch (e) {
      setRun({ profileId, step: "done", result: null, error: errorText(e) });
    } finally {
      await reloadProfiles();
    }
    if (!again) return;
    sound.play("launch");
    try {
      await api.launch(profileId);
    } catch (e) {
      // The launch failed again: said on the card; the next Fix-it reads the new failure.
      setRun((r) => (r && r.profileId === profileId ? { ...r, error: errorText(e) } : r));
    }
  };
  return { run, start, close: () => setRun(null) };
}

const ICON: Record<RepairFix["kind"], IconName> = { loader: "layers", installed: "download", updated: "refresh", disabled: "power", java: "cup", memory: "gauge", files: "check", reset: "undo", rosetta: "download" };

function fixLine(t: Translate, f: RepairFix): string {
  switch (f.kind) {
    case "loader":
      return t("home.repair.loader", { from: f.from ?? "?", to: f.to ?? "?" });
    case "installed":
      return t("home.repair.installed", { name: f.name });
    case "updated":
      return t("home.repair.updated", { name: f.name, from: f.from ?? "", to: f.to ?? "" });
    case "disabled":
      return t("home.repair.disabled", { name: f.name });
    case "java":
      return t("home.repair.java");
    case "memory":
      return t("home.repair.memory", { from: f.from ?? "", to: f.to ?? "" });
    case "reset":
      return t("home.repair.reset", { name: f.name });
    case "rosetta":
      return t("home.repair.rosetta");
    default:
      return t("home.repair.files");
  }
}

/**
 * What Repair did, compactly: each change with its reason and Undo, what is still wrong, and, when the rules found nothing,
 * what the log says with View logs and Ask Flint AI (which suggests; the player confirms anything it would install).
 */
export function RepairCard({ run, profileId, navigate, onClose }: { run: RepairRun; profileId: string; navigate: Navigate; onClose: () => void }) {
  const t = useT();
  const { update } = useSettings();
  const [undone, setUndone] = useState<number[]>([]);
  const [undoError, setUndoError] = useState<string | null>(null);
  const result = run.result;
  const busy = !result && !run.error;
  const fixed = result?.fixed ?? [];
  const remaining = result?.remaining ?? [];
  const nothing = !!result && fixed.length === 0;
  const title = run.error ? t("home.repair.failed") : busy ? t("home.repair.title") : nothing ? t("home.repair.nothing") : t("home.repair.done");
  const undo = async (i: number, f: RepairFix) => {
    if (!f.undo) return;
    setUndoError(null);
    try {
      await api.undoRepair(profileId, f.undo);
      // Same for Undo: the restored custom Java must reach the window's settings too.
      if (f.undo.kind === "javaPath") update({ javaPath: f.undo.path });
      setUndone((u) => [...u, i]);
    } catch (e) {
      setUndoError(errorText(e));
    }
  };
  const askAi = () => {
    const said = result?.logSays ?? remaining[0] ?? "";
    setAiDraft(`${t("home.repair.aiPrompt")} ${said}`.slice(0, 600));
    navigate("library", `${profileId}:mod:ai`);
  };
  const current = STEPS.findIndex((s) => s.id === run.step);
  return (
    <section className={`repair-card${busy ? " is-busy" : ""}${run.error || (nothing && remaining.length === 0) ? " is-plain" : ""}`} aria-live="polite" aria-label={t("home.repair.title")}>
      <header className="repair-head">
        <span className="repair-icon">{busy ? <Spinner size={14} /> : <Icon name={run.error ? "alert" : nothing ? "info" : "wrench"} size={15} />}</span>
        <strong>{title}</strong>
        {!busy && (
          <button type="button" className="repair-close" aria-label={t("home.repair.close")} onClick={onClose}>
            <Icon name="x" size={14} />
          </button>
        )}
      </header>
      {busy && (
        <ol className="repair-steps">
          {STEPS.map((s, i) => (
            <li key={s.id} className={i < current ? "is-done" : i === current ? "is-now" : ""}>
              <span className="repair-step-dot">{i < current ? <Icon name="check" size={11} /> : null}</span>
              {t(s.label)}
            </li>
          ))}
        </ol>
      )}
      {run.error && <p className="repair-text">{run.error}</p>}
      {fixed.length > 0 && (
        <ul className="repair-fixes">
          {fixed.map((f, i) => (
            <li key={i} className={undone.includes(i) ? "is-undone" : ""}>
              <Icon name={ICON[f.kind] ?? "check"} size={14} className="repair-fix-icon" />
              <span className="repair-fix-text">
                <span className="repair-fix-what">{fixLine(t, f)}</span>
                {f.reason && <span className="repair-fix-why">{f.reason}</span>}
              </span>
              {f.undo &&
                (undone.includes(i) ? (
                  <span className="repair-undone">{t("home.repair.undone")}</span>
                ) : (
                  <button type="button" className="repair-undo" onClick={() => void undo(i, f)}>
                    <Icon name="undo" size={13} />
                    {t("home.repair.undo")}
                  </button>
                ))}
            </li>
          ))}
        </ul>
      )}
      {undoError && <p className="repair-text is-danger">{undoError}</p>}
      {remaining.length > 0 && (
        <div className="repair-left">
          <span className="repair-label">{t("home.repair.still")}</span>
          <ul>
            {remaining.slice(0, 3).map((r) => (
              <li key={r}>{r}</li>
            ))}
          </ul>
        </div>
      )}
      {nothing && result?.logSays && (
        <div className="repair-left">
          <span className="repair-label">{t("home.repair.logSays")}</span>
          <p className="repair-text">{result.logSays}</p>
        </div>
      )}
      {!busy && (nothing || remaining.length > 0 || run.error) && (
        <div className="repair-actions">
          <Button size="sm" variant="ghost" icon="file" onClick={() => navigate("profiles", `${profileId}:logs`)}>
            {t("home.repair.viewLogs")}
          </Button>
          <Button size="sm" variant="ghost" icon="sparkle" onClick={askAi}>
            {t("home.repair.askAi")}
          </Button>
        </div>
      )}
    </section>
  );
}
