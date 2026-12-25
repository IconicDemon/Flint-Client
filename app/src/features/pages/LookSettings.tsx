import { useEffect, useId, useState } from "react";
import { relaunch } from "@tauri-apps/plugin-process";
import { api } from "../../lib/api";
import { useT, type MessageKey } from "../../lib/i18n";
import { LOOK_PARTS, lookAll, lookChoices, lookNow, lookSummary, sameLook, type Look, type LookPart, type LookValue } from "../../lib/look";
import { lookAtStart, useSettings } from "../../lib/settings";
import { Button, Segmented } from "../../ui/controls";
import { Icon } from "../../ui/Icon";
import { Modal } from "../../ui/overlays";
import { useGameRunning } from "../home/LoopWallpaper";
import { useSeason } from "../season/Season";

/** Each part's name and what each of its choices means, in the order the panel lists them. */
const PART_TEXT: Record<LookPart, { name: MessageKey } & Partial<Record<LookValue, MessageKey>>> = {
  rshift: { name: "settings.appearance.look.rshift.name", new: "settings.appearance.look.rshift.new", old: "settings.appearance.look.rshift.old" },
  title: { name: "settings.appearance.look.title.name", new: "settings.appearance.look.title.new", old: "settings.appearance.look.title.old" },
  background: {
    name: "settings.appearance.look.background.name",
    new: "settings.appearance.look.background.new",
    old: "settings.appearance.look.background.old",
    winter: "settings.appearance.look.background.winter",
  },
  pause: { name: "settings.appearance.look.pause.name", new: "settings.appearance.look.pause.new", old: "settings.appearance.look.pause.old" },
  font: { name: "settings.appearance.look.font.name", new: "settings.appearance.look.font.new", old: "settings.appearance.look.font.old" },
  logo: { name: "settings.appearance.look.logo.name", new: "settings.appearance.look.logo.new", old: "settings.appearance.look.logo.old" },
  toasts: { name: "settings.appearance.look.toasts.name", new: "settings.appearance.look.toasts.new", old: "settings.appearance.look.toasts.old" },
};

/** The choices' labels: exactly "New UI" and "Old UI" (and Winter for the title background while the event runs). */
const CHOICE: Record<LookValue, MessageKey> = {
  new: "settings.appearance.look.new",
  old: "settings.appearance.look.old",
  winter: "settings.appearance.look.winter",
};

const SUMMARY: Record<"new" | "old" | "mixed", MessageKey> = {
  new: "settings.appearance.look.new",
  old: "settings.appearance.look.old",
  mixed: "settings.appearance.look.mixed",
};

/**
 * Settings → Appearance → Flint look (1.9.1 "New vs Old"), the page's first row: a header that opens a panel of the parts,
 * each New UI or Old UI. Picks are staged here until Save changes; Save writes the `look` setting and asks for a restart
 * (the game reads it at each launch, the app at its start). Closing that prompt keeps the saved picks, and the row says
 * "Restart to apply" until Flint restarts. While the winter event runs the title background can also be Winter; after it,
 * a saved Winter shows (and counts) as New UI.
 */
export function LookSettings() {
  const t = useT();
  const { settings, update } = useSettings();
  const winter = useSeason().inCalendar;
  const saved = lookNow(settings.look, winter);
  const [open, setOpen] = useState(false);
  const [draft, setDraft] = useState<Look>(saved);
  const [prompt, setPrompt] = useState(false);
  const [restarting, setRestarting] = useState(false);
  const gameRunning = useGameRunning();
  const panelId = useId();
  const dirty = !sameLook(draft, saved);
  const waiting = !sameLook(saved, lookNow(lookAtStart(), winter));

  // A reset of every setting (Troubleshooting), or the event ending, changes the saved look: the panel follows when nothing
  // is staged.
  const savedKey = LOOK_PARTS.map((p) => saved[p]).join();
  useEffect(() => {
    if (!dirty) setDraft(saved);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [savedKey]);

  const toggle = () => setOpen((o) => !o);
  const pick = (part: LookPart, value: LookValue) => setDraft((d) => ({ ...d, [part]: value }));
  const save = () => {
    update({ look: draft });
    setPrompt(true);
  };
  const restart = async () => {
    setRestarting(true);
    // Written now rather than after the settings' short save delay, so the restarted Flint reads these picks.
    await api.settingsSet(settings).catch(() => {});
    await relaunch().catch(() => setRestarting(false));
  };

  const summary = lookSummary(saved);
  return (
    <div className={`look ${open ? "is-open" : ""}`}>
      {/* The whole header opens the panel by pointer; the arrow is its button for the keyboard and screen readers. */}
      <div className="look-head" onClick={toggle}>
        <span className="settings-row-text">
          <strong>{t("settings.appearance.look.title")}</strong>
          <span className="muted">{t("settings.appearance.look.desc")}</span>
        </span>
        <span className="look-head-end">
          {waiting && (
            <button type="button" className="look-wait" onClick={(e) => (e.stopPropagation(), setPrompt(true))}>
              {t("settings.appearance.look.restartHint")}
            </button>
          )}
          <span className={`look-sum is-${summary}`}>{t(SUMMARY[summary])}</span>
          <button
            type="button"
            className="look-toggle"
            aria-expanded={open}
            aria-controls={panelId}
            aria-label={t("settings.appearance.look.title")}
            onClick={(e) => (e.stopPropagation(), toggle())}
          >
            <Icon name="chevronDown" size={16} className="look-chev" />
          </button>
        </span>
      </div>
      {open && (
        <div id={panelId} className="look-panel" role="group" aria-label={t("settings.appearance.look.title")}>
          <ul className="look-parts">
            {LOOK_PARTS.map((part) => {
              const text = PART_TEXT[part];
              const value = draft[part];
              return (
                <li key={part} className="look-part">
                  <span className="look-part-text">
                    <strong>{t(text.name)}</strong>
                    <span className="muted">
                      <span className="look-side">{t(CHOICE[value])}</span>
                      {t(text[value] ?? text.new!)}
                    </span>
                  </span>
                  <Segmented
                    label={t(text.name)}
                    value={value}
                    onChange={(v) => pick(part, v)}
                    options={lookChoices(part, winter).map((c) => ({ value: c, label: t(CHOICE[c]) }))}
                  />
                </li>
              );
            })}
          </ul>
          <div className="look-foot">
            <span className="look-all">
              <Button size="sm" variant="ghost" disabled={sameLook(draft, lookAll("new"))} onClick={() => setDraft(lookAll("new"))}>
                {t("settings.appearance.look.allNew")}
              </Button>
              <Button size="sm" variant="ghost" disabled={sameLook(draft, lookAll("old"))} onClick={() => setDraft(lookAll("old"))}>
                {t("settings.appearance.look.allOld")}
              </Button>
            </span>
            <span className="look-save">
              <Button size="sm" variant="ghost" disabled={!dirty} onClick={() => setDraft(saved)}>
                {t("settings.appearance.look.discard")}
              </Button>
              <Button size="sm" variant="primary" disabled={!dirty} onClick={save}>
                {t("settings.appearance.look.save")}
              </Button>
            </span>
          </div>
        </div>
      )}
      <Modal open={prompt} onClose={() => setPrompt(false)} title={t("settings.appearance.look.restartTitle")} width={440}>
        <p className="look-prompt-body">{t("settings.appearance.look.restartBody")}</p>
        {gameRunning && <p className="look-prompt-body faint">{t("settings.appearance.look.restartGame")}</p>}
        <div className="look-prompt-actions">
          <Button variant="primary" loading={restarting} data-autofocus onClick={() => void restart()}>
            {t("settings.appearance.look.restart")}
          </Button>
        </div>
      </Modal>
    </div>
  );
}
