import { useEffect, useState } from "react";
import { api, errorText, type QuickPlayEntry } from "../../lib/api";
import { relativeTime } from "../../lib/format";
import { useT } from "../../lib/i18n";
import { useStoreSelect } from "../../lib/store";
import { Spinner } from "../../ui/controls";
import { useToast } from "../../ui/overlays";
import "../../styles/quickplay.css";

/**
 * Home's Quick Play (1.0.9): the last three worlds and servers the player was in, across their profiles (Rust reads them
 * fresh from the saves and the game's logs, src-tauri/src/quickplay.rs), each one click from starting that profile
 * straight into it. Read again each time Home is shown. Nothing shows until there is something to show.
 */
export function QuickPlay({ active }: { active: boolean }) {
  const t = useT();
  const toast = useToast();
  const [entries, setEntries] = useState<QuickPlayEntry[]>([]);
  const [starting, setStarting] = useState<string | null>(null);
  const running = useStoreSelect((s) => Object.entries(s.states).filter(([, st]) => st.state === "running" || st.state === "launching").map(([id]) => id).join("|"));
  useEffect(() => {
    if (!active) return;
    let live = true;
    api.quickPlayRecent().then(
      (list) => live && setEntries(list.slice(0, 3)),
      () => undefined,
    );
    return () => {
      live = false;
    };
  }, [active, running]);
  if (entries.length === 0) return null;
  const busy = new Set(running.split("|").filter(Boolean));
  const start = async (e: QuickPlayEntry) => {
    setStarting(e.key);
    try {
      await api.quickPlayLaunch(e.profileId, e.kind, e.target);
    } catch (error) {
      toast({ tone: "danger", title: t("home.quick.failed", { name: e.name }), body: errorText(error) });
    } finally {
      setStarting(null);
    }
  };
  return (
    <section className="side-section side-quick" aria-labelledby="quick-title">
      <header>
        <h2 id="quick-title">{t("home.quick.title")}</h2>
      </header>
      <ul className="qp-list">
        {entries.map((e) => {
          const inUse = busy.has(e.profileId);
          return (
            <li key={e.key}>
              <button
                type="button"
                className="qp-row"
                disabled={inUse || starting !== null}
                aria-label={t("home.quick.open", { name: e.name, profile: e.profileName })}
                title={e.kind === "server" ? e.detail : undefined}
                onClick={() => void start(e)}
              >
                <span className="qp-icon" aria-hidden>
                  {/* The server's own favicon (servers.dat) or the world's icon.png; without one, its first letter (audit H5: no line icons). */}
                  {e.icon ? <img src={e.icon} alt="" draggable={false} /> : <span className="qp-letter">{[...e.name.replace(/[^\p{L}\p{N}]/gu, "")][0]?.toUpperCase() ?? "?"}</span>}
                </span>
                <span className="qp-text">
                  <strong>{e.name}</strong>
                  <span>
                    {/* "26.2 · 42 min ago": short enough to stay whole at 1280 (launcher audit H9). */}
                    {e.version} · {relativeTime(e.lastPlayed)}
                  </span>
                </span>
                <span className="qp-go">{starting === e.key ? <Spinner size={13} /> : e.kind === "server" ? t("home.quick.join") : t("home.quick.play")}</span>
              </button>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
