import { useEffect, useMemo, useState } from "react";
import type { Profile, ProfileState } from "../../lib/api";
import { relativeTime } from "../../lib/format";
import { useT } from "../../lib/i18n";
import { useStoreSelect } from "../../lib/store";
import { Dropdown, Modal } from "../../ui/overlays";
import { LogsView } from "./LogsView";

/** "PvP · 26.2", but "Minecraft 26.2" alone: a name that already says its version doesn't say it twice. */
export function withVersion(p: Pick<Profile, "name" | "gameVersion">): string {
  // The version as a whole token: "Survival 1.21.11" doesn't count as saying 1.21.1.
  const said = new RegExp(`(^|[^\\d.])${p.gameVersion.replace(/\./g, "\\.")}($|[^\\d.])`).test(p.name);
  return said ? p.name : `${p.name} · ${p.gameVersion}`;
}

/** Running games first, then the most recently played, then by name: the log the player is after is usually the top one. */
export function logProfileOrder(profiles: Profile[], states: Record<string, ProfileState>): Profile[] {
  const running = (p: Profile) => (states[p.id]?.state === "running" ? 1 : 0);
  return [...profiles].sort((a, b) => running(b) - running(a) || (b.lastPlayed ?? 0) - (a.lastPlayed ?? 0) || a.name.localeCompare(b.name));
}

/**
 * Settings → Troubleshooting → Game logs: any profile's latest.log, Flint's launch log and crash reports in one window,
 * with the same viewer as the profile's Logs tab. Everything stays on this computer: "Save a copy" writes a file for
 * support and nothing is uploaded from here.
 */
export function GameLogsDialog({ open, onClose }: { open: boolean; onClose: () => void }) {
  const t = useT();
  const { profiles, states } = useStoreSelect((st) => ({ profiles: st.profiles, states: st.states }));
  const ordered = useMemo(() => logProfileOrder(profiles, states), [profiles, states]);
  const [picked, setPicked] = useState<string | null>(null);

  // Each opening starts on the top profile (a running game, else the last played).
  useEffect(() => {
    if (open) setPicked(null);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open]);

  const profile = ordered.find((p) => p.id === picked) ?? ordered[0] ?? null;
  const optionHint = (p: Profile) =>
    states[p.id]?.state === "running" ? t("settings.rows.troubleshooting.gameLogs.running") : p.lastPlayed ? relativeTime(p.lastPlayed) : undefined;

  return (
    <Modal open={open} onClose={onClose} title={t("settings.rows.troubleshooting.gameLogs.title")} width={1040}>
      <div className="game-logs">
        {profile && (
          <div className="game-logs-head">
            <Dropdown
              label={t("library.profile.label")}
              value={profile.id}
              onChange={setPicked}
              options={ordered.map((p) => ({ value: p.id, label: withVersion(p), hint: optionHint(p) }))}
            />
            <span className="faint">{t("settings.rows.troubleshooting.gameLogs.local")}</span>
          </div>
        )}
        {profile ? (
          <LogsView key={profile.id} profile={profile} />
        ) : (
          <p className="faint">{t("workspace.logs.noneBody")}</p>
        )}
      </div>
    </Modal>
  );
}
