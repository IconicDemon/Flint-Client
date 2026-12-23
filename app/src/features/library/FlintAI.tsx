import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { formatDuration, quotaCount, quotaNow, quotaReset, type Quota } from "../../lib/aiQuota";
import { api, errorText, type LibraryHit, type PlanItem, type Profile } from "../../lib/api";
import { QuotaExhausted, suggestMods, takeAiDraft, type AssistItem, type AssistResult, type AssistStage } from "../../lib/assist";
import { goalLabel, markMissing, sameJobPairs, selectPlan } from "../../lib/assistPlan";
import { flintInGame } from "../../lib/flintInGame";
import { bytes, list } from "../../lib/format";
import { formatLocale, useT, type MessageKey, type Translate } from "../../lib/i18n";
import { liveInstall } from "../../lib/livePacks";
import { cleanDescription } from "../../lib/modDescription";
import { useSettings } from "../../lib/settings";
import { sound } from "../../lib/sound";
import { useStoreSelect } from "../../lib/store";
import { loaderLabel } from "../../lib/versions";
import { onWindowFocus } from "../../lib/windowFocus";
import { Badge, Button, Checkbox, IconButton } from "../../ui/controls";
import { FlintMark } from "../../ui/FlintMark";
import { Icon } from "../../ui/Icon";
import { useToast } from "../../ui/overlays";
import { ProjectIcon } from "./InstallDialog";
import { SourceTag } from "./SourceTag";

/**
 * What players can type without knowing a mod's name. English on purpose: a click puts the example
 * in the request, and Flint's smart search (the answer whenever Flint AI isn't) only reads English.
 */
const EXAMPLES = ["Best PvP mods", "FPS boost for a low-end PC", "Shaders that keep FPS", "A replay mod", "Lower fire and a smaller shield"];

/** How often a quota is read again when the window comes back to the front (a sleeping computer stops the countdown). */
const QUOTA_STALE_MS = 60_000;

type Availability = "checking" | "ready" | "offline" | "off";

const STAGES: { id: AssistStage; label: MessageKey }[] = [
  { id: "connecting", label: "ai.stage.connecting" },
  { id: "thinking", label: "ai.stage.thinking" },
  { id: "matching", label: "ai.stage.matching" },
];

const KIND_NAME: Record<string, MessageKey> = {
  mod: "library.kind.mod",
  resourcepack: "library.kind.resourcepack",
  shader: "ai.kind.shaderPack",
  datapack: "library.kind.datapack",
};

type InspectKind = "mod" | "resourcepack" | "shader";

/** The label on a result card: Iris is a mod, but players know it as the shader loader. */
const kindLabel = (t: Translate, item: PlanItem) => (item.role === "shaderLoader" ? t("ai.kind.shaderLoader") : KIND_NAME[item.kind] ? t(KIND_NAME[item.kind]) : item.kind);

/**
 * Flint AI: describe what you want in your own words; Flint AI works out the goals, and Flint finds
 * real Modrinth projects, checks them against the profile's version and loader, resolves
 * dependencies and installs only what the player ticks. The same panel (and the same server-side
 * search allowance) serves the Library and each profile's Content tab.
 */
export default function FlintAI({
  profile,
  onClose,
  onInspect,
  onBrowse,
}: {
  profile: Profile;
  onClose: () => void;
  /** Opens a result's full Modrinth details. */
  onInspect?: (hit: LibraryHit, kind: InspectKind) => void;
  /** Continues in the normal Library search (free, no AI). */
  onBrowse?: (query: string) => void;
}) {
  const t = useT();
  const { configured, running } = useStoreSelect((s) => ({ configured: s.info.gatewayConfigured, running: s.states[profile.id]?.state === "running" }));
  // Flint's own mods (Zoom, Minimap…) are in the game when its runtime is: Fabric with the in-game menu on, in Settings and
  // in this profile (Edit profile → "Flint in game"; launcher only leaves them out).
  const builtins = flintInGame(profile, useSettings().settings.inGameMenu !== false) === "on";
  const toast = useToast();
  const [availability, setAvailability] = useState<Availability>(configured ? "checking" : "off");
  const [quota, setQuota] = useState<Quota | null>(null);
  /** performance.now() when `quota.resetInMs` was measured, so the countdown never depends on the system clock. */
  const quotaAt = useRef(0);
  /** Date.now() at the same read: when the wall clock moved on much more than the monotonic one, the computer slept. */
  const quotaWall = useRef(0);
  /** When the count was last asked for again, so a failing read is retried at most once a minute. */
  const quotaAsked = useRef(0);
  const [, setTick] = useState(0);
  /** Whether the request was handed over by Repair (a failed start): installed mods that clash are named with the answer. */
  const fromRepair = useRef(false);
  const [prompt, setPrompt] = useState(() => {
    const draft = takeAiDraft();
    fromRepair.current = draft !== null;
    return draft ?? "";
  });
  const [sameJob, setSameJob] = useState<[string, string][]>([]);
  /** An FPS wish on 1.8.9 where the Argentum renderer can be turned on and is off: the answer points to its switch. */
  const [argentumHint, setArgentumHint] = useState(false);
  const [stage, setStage] = useState<AssistStage | null>(null);
  const [done, setDone] = useState<AssistStage[]>([]);
  const [result, setResult] = useState<AssistResult | null>(null);
  const [exhausted, setExhausted] = useState(false);
  const [picked, setPicked] = useState<Record<string, boolean>>({});
  const [error, setError] = useState<string | null>(null);
  const [installing, setInstalling] = useState(false);
  const [active, setActive] = useState(true);
  const [alternatives, setAlternatives] = useState<LibraryHit[] | null>(null);
  const requestRef = useRef<string | null>(null);
  /** The profile's installed mods (slug and name), read once, so Flint AI adds no second mod for a job one already does. */
  const installedRef = useRef<Promise<{ slug: string; title: string }[]> | null>(null);
  const installedMods = () =>
    (installedRef.current ??= api
      .content(profile.id)
      .then((c) => c.mods.filter((m) => m.slug).map((m) => ({ slug: m.slug!, title: m.title })))
      .catch(() => []));
  const inputRef = useRef<HTMLTextAreaElement>(null);
  const rootRef = useRef<HTMLElement>(null);
  const busy = stage !== null;

  useEffect(() => onWindowFocus(setActive), []);
  useEffect(() => inputRef.current?.focus(), []);
  useEffect(
    () => () => {
      if (requestRef.current) void api.aiCancel(requestRef.current);
    },
    [],
  );

  const applyQuota = useCallback((q: Quota | null | undefined) => {
    if (!q) return;
    quotaAt.current = performance.now();
    quotaWall.current = Date.now();
    setQuota(q);
    setExhausted(q.remaining <= 0);
  }, []);
  const refreshQuota = useCallback((force = false) => {
    if (!force && quotaAsked.current > 0 && performance.now() - quotaAsked.current < QUOTA_STALE_MS) return;
    quotaAsked.current = performance.now();
    void api
      .aiQuota()
      .then(applyQuota)
      .catch(() => {});
  }, [applyQuota]);

  // Availability is a health check only (no sign-in). The allowance is read once the panel is open,
  // which is the player's own action; it needs the Minecraft sign-in the gateway verifies.
  useEffect(() => {
    if (!configured) return;
    let live = true;
    void api
      .aiStatus()
      .then(async (s) => {
        if (!live) return;
        if (!s.reachable) return setAvailability("offline");
        setAvailability("ready");
        try {
          const q = await api.aiQuota();
          if (live) applyQuota(q);
        } catch {
          // The count shows after the first search instead.
        }
      })
      .catch(() => live && setAvailability("offline"));
    return () => {
      live = false;
    };
  }, [configured, applyQuota]);

  // The allowance now: the server's count, its countdown advanced on a monotonic clock, and every search back once the
  // 12-hour window has ended (the server confirms it on the next read).
  const now = quota ? quotaNow(quota, performance.now() - quotaAt.current) : null;
  const msLeft = now?.msLeft ?? null;
  const outOfSearches = exhausted && !now?.due;
  // A countdown shows from the first search of a window: tick while it runs and the window is in front.
  useEffect(() => {
    if (quota?.resetInMs == null || !active) return;
    const id = window.setInterval(() => {
      // The computer slept (the monotonic countdown stood still while the wall clock moved on): read the count again.
      const slept = Date.now() - quotaWall.current - (performance.now() - quotaAt.current) > QUOTA_STALE_MS;
      // The window ended but the last read didn't confirm it (offline, or an older gateway answering late): ask again,
      // at most once a minute (refreshQuota's throttle), until it does.
      const due = quota !== null && quotaNow(quota, performance.now() - quotaAt.current).due;
      if (slept || due) refreshQuota();
      setTick((n) => n + 1);
    }, 30_000);
    return () => window.clearInterval(id);
  }, [quota, active, refreshQuota]);
  // The window ended: ask the server, which has given every search back.
  useEffect(() => {
    if (now?.due) refreshQuota(true);
  }, [now?.due, refreshQuota]);
  // Back in front after a while (the computer may have slept, which stops the countdown): read it again.
  useEffect(() => {
    const since = Math.max(performance.now() - quotaAt.current, Date.now() - quotaWall.current);
    if (active && availability === "ready" && quota && since > QUOTA_STALE_MS) refreshQuota();
    // Only on coming back to the front, not on every quota change.
  }, [active]);

  // `t` is listed so the "Needs …" notes markMissing writes follow a language change.
  const items = useMemo<AssistItem[]>(() => markMissing(result?.plan.items ?? []), [result, t]);
  const { on: included, titles: includedTitles, forced } = useMemo(() => selectPlan(items, picked), [items, picked]);
  const chosen = items.filter((i) => included.has(i.projectId) && i.versionId && i.status === "ok");
  const size = chosen.reduce((sum, i) => sum + (i.size ?? 0), 0);
  // While the game runs, packs go into it at once (lib/livePacks.ts); mods need a restart.
  const live = liveInstall(running, chosen);
  // Out of searches: the panel keeps working with Flint's free smart search until the reset.
  const useAi = availability === "ready" && !outOfSearches;

  const run = async (opts: { smart?: boolean } = {}) => {
    const text = prompt.trim();
    if (text.length < 2 || busy) return;
    const ai = useAi && !opts.smart;
    const requestId = `fa-${crypto.randomUUID()}`;
    requestRef.current = requestId;
    setError(null);
    setResult(null);
    setAlternatives(null);
    setDone([]);
    setStage(ai ? "connecting" : "matching");
    try {
      const installed = await installedMods();
      const r = await suggestMods({ profileId: profile.id }, text, {
        aiEnabled: ai,
        requestId,
        loader: profile.loader,
        gameVersion: profile.gameVersion,
        builtins,
        installed: installed.map((m) => m.slug),
        onStage: (next) => {
          if (requestRef.current !== requestId) return;
          setStage((cur) => {
            if (cur && cur !== next) setDone((d) => (d.includes(cur) ? d : [...d, cur]));
            return next;
          });
        },
      });
      if (requestRef.current !== requestId) return;
      applyQuota(r.quota);
      // Installed mods that do the same job, for a failed start Repair handed over (local: read from the installed list).
      const titleOf = (slug: string) => installed.find((m) => m.slug === slug)?.title ?? slug;
      setSameJob(fromRepair.current ? sameJobPairs(installed.map((m) => m.slug)).map(([a, b]) => [titleOf(a), titleOf(b)]) : []);
      // On 1.8.9 the real FPS gain is Flint's Argentum renderer (Windows, a switch on the profile's page), not a mod pick.
      setArgentumHint(false);
      if (profile.gameVersion === "1.8.9" && r.categories.some((c) => c === "performance" || c === "lowEnd")) {
        void api
          .enhancedRendering(profile.id)
          .then((e) => {
            if (requestRef.current === requestId) setArgentumHint(e.available && !e.on);
          })
          .catch(() => {});
      }
      // Installed mods that already do a job asked for are named as the player sees them.
      setResult({ ...r, alreadyHave: r.alreadyHave.map((slug) => installed.find((m) => m.slug === slug)?.title ?? slug) });
      // Optional extras and mods that repeat one of Flint's own are offered, not ticked.
      setPicked(Object.fromEntries((r.plan.items as AssistItem[]).filter((i) => i.source !== "dependency").map((i) => [i.projectId, i.source !== "optional" && !i.builtIn])));
      if (r.groups.length) sound.play("success");
      if (!r.groups.length) void findAlternatives(text, r.searchKind);
    } catch (e) {
      if (requestRef.current !== requestId) return;
      if (e instanceof QuotaExhausted) {
        applyQuota(e.quota);
        sound.play("error");
      } else if (errorText(e) !== "AI_CANCELLED") {
        setError(t("ai.error.unreachable", { error: errorText(e) }));
        sound.play("error");
      }
    } finally {
      if (requestRef.current === requestId) {
        requestRef.current = null;
        setStage(null);
      }
    }
  };

  /** Plain Modrinth matches for the words, shown honestly as alternatives when nothing fit. */
  const findAlternatives = async (text: string, kind: InspectKind) => {
    try {
      const r = await api.librarySearch({
        kind: profile.loader === "fabric" ? kind : "resourcepack",
        query: text.slice(0, 80),
        index: "relevance",
        offset: 0,
        limit: 3,
        gameVersion: profile.gameVersion,
        loader: profile.loader,
        categories: [],
      });
      setAlternatives(r.hits);
    } catch {
      setAlternatives([]);
    }
  };

  const stop = () => {
    if (requestRef.current) void api.aiCancel(requestRef.current);
    requestRef.current = null;
    setStage(null);
  };

  const install = async () => {
    if (!chosen.length || installing) return;
    setInstalling(true);
    try {
      await api.installContent(
        profile.id,
        chosen.length === 1 ? t("library.install.jobSingle", { title: chosen[0].title }) : t("ai.install.job", { count: chosen.length }),
        chosen.map((i) => ({
          versionId: i.versionId!,
          kind: i.kind,
          source: i.source,
          reason: i.reason,
        })),
        null,
      );
      sound.play("success");
      toast({
        tone: "neutral",
        title: t("ai.install.downloading", { count: chosen.length }),
        body: t("ai.install.downloadingBody", { profile: profile.name }),
      });
      onClose();
    } catch (e) {
      toast({
        tone: "danger",
        title: t("library.install.failed"),
        body: errorText(e),
      });
    } finally {
      setInstalling(false);
    }
  };

  const onKeyDown = (e: React.KeyboardEvent) => {
    if (e.key === "Escape" && !e.defaultPrevented) {
      e.preventDefault();
      if (busy) stop();
      else onClose();
    }
  };

  // "Survival · Minecraft 26.2 · Fabric"; a profile named after its version isn't named twice.
  const version = `Minecraft ${profile.gameVersion}`;
  const named = profile.name.trim() && profile.name.trim() !== version && profile.name.trim() !== profile.gameVersion;
  const target = [named ? profile.name : null, version, loaderLabel(profile.loader)].filter(Boolean).join(" · ");
  const groups = result?.groups.filter((g) => g.items.some((i) => i.status !== "not-needed")) ?? [];
  const unmatched = result?.plan.unmatched?.length ?? 0;
  // Every request refused for one reason ("Shader packs need Iris, which isn't made for Minecraft 1.8.9."): that reason, not a count.
  const refusals = [...new Set((result?.plan.unmatched ?? []).map((u) => u.message).filter(Boolean))];
  const refusal = refusals.length === 1 && !/^No (matching|project)/.test(refusals[0]) ? refusals[0] : null;
  let index = 0;

  return (
    <section ref={rootRef} className={`flint-ai ${active ? "" : "is-inactive"}`} aria-label="Flint AI" onKeyDown={onKeyDown}>
      <header className="fa-head">
        <FlintMark working={busy} size={30} />
        <div className="fa-title">
          <h2>Flint AI</h2>
          <p className="faint">{t("ai.panel.intro", { profile: profile.name })}</p>
        </div>
        {now && availability === "ready" && <QuotaMeter quota={now} msLeft={msLeft} />}
        <IconButton icon="x" label={t("ai.panel.close")} onClick={onClose} />
      </header>

      {outOfSearches && now ? (
        <div className="fa-exhausted" role="status">
          <Icon name="clock" size={16} />
          <p>
            <strong>{t("ai.exhausted.title", { count: now.limit })}</strong>{" "}
            <span className="muted">
              {msLeft
                ? t.rich("ai.exhausted.resetsAt", {
                    duration: <strong>{formatDuration(msLeft)}</strong>,
                    time: new Date(Date.now() + msLeft).toLocaleTimeString(formatLocale(), {
                      hour: "numeric",
                      minute: "2-digit",
                    }),
                  })
                : t("ai.exhausted.resetsSoon")}{" "}
              {t("ai.exhausted.libraryFree")}
            </span>
          </p>
          {onBrowse && (
            <Button size="sm" variant="ghost" onClick={() => onBrowse(prompt.trim())}>
              {t("ai.exhausted.browse")}
            </Button>
          )}
        </div>
      ) : null}
      <div className="fa-ask">
        <div className="fa-input">
          <textarea
            ref={inputRef}
            rows={2}
            maxLength={600}
            value={prompt}
            disabled={busy}
            placeholder={t(outOfSearches ? "ai.ask.placeholderSmart" : "ai.ask.placeholder")}
            aria-label={t("ai.ask.label")}
            onChange={(e) => setPrompt(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing) {
                e.preventDefault();
                void run();
              }
            }}
          />
          {busy ? (
            <Button variant="secondary" onClick={stop}>
              {t("ai.ask.stop")}
            </Button>
          ) : (
            <Button variant="primary" disabled={prompt.trim().length < 2} onClick={() => void run()}>
              {t(useAi ? "ai.ask.submit" : "common.search")}
            </Button>
          )}
        </div>
        {!result && !busy && (
          <div className="fa-examples" aria-label={t("ai.ask.examples")}>
            {EXAMPLES.map((ex) => (
              <button key={ex} type="button" className="fa-example" onClick={() => (setPrompt(ex), inputRef.current?.focus())}>
                {ex}
              </button>
            ))}
          </div>
        )}
        <p className="fa-meta faint">
          <span>{t("ai.ask.forTarget", { target })}</span>
          {outOfSearches && <span>{t("ai.ask.smartOnly")}</span>}
          {availability === "offline" && <span className="fa-warn">{t("ai.ask.offline")}</span>}
          {availability === "off" && <span>{t("ai.ask.off")}</span>}
        </p>
      </div>

      {busy && (
        <ol className="fa-stages" role="status" aria-live="polite">
          {STAGES.filter((s) => useAi || s.id === "matching").map((s) => (
            <li key={s.id} className={done.includes(s.id) ? "is-done" : stage === s.id ? "is-current" : ""}>
              <span className="fa-dot" aria-hidden>
                {done.includes(s.id) && <Icon name="check" size={11} />}
              </span>
              {t(s.label)}
            </li>
          ))}
        </ol>
      )}

      {error && (
        <p className="install-warn" role="alert">
          <Icon name="alert" size={15} />
          {error}
          <Button size="sm" variant="ghost" onClick={() => void run()}>
            {t("common.tryAgain")}
          </Button>
        </p>
      )}

      {result && !busy && (
        <div className="fa-results">
          <p className="fa-summary">
            {result.mode === "ai" ? <Badge tone="accent">Flint AI</Badge> : <Badge>{t("ai.results.smartBadge")}</Badge>}
            <span className="faint">
              {[
                result.mode === "fallback" && result.reason && useAi ? t("ai.results.fallback", { reason: result.reason }) : "",
                result.lookup ? "" : result.goals.length ? t("ai.results.understood", { goals: result.goals.join(", ") }) : "",
                result.note ?? "",
                result.needsFabric.length ? t("ai.results.needsFabric", { goals: result.needsFabric.join(", "), profile: profile.name }) : "",
                result.alreadyHave.length ? t("ai.results.alreadyHave", { mods: list(result.alreadyHave) }) : "",
                result.otherVersion ? t("ai.results.otherVersion", { asked: result.otherVersion, version: profile.gameVersion }) : "",
                argentumHint ? t("ai.results.enhanced", { name: t("workspace.argentum.chip") }) : "",
                ...sameJob.map(([a, b]) => t("ai.results.sameJob", { a, b })),
                unmatched ? (refusal ?? t("ai.results.unmatched", { count: unmatched, version: profile.gameVersion })) : "",
              ]
                .filter(Boolean)
                .join(" ")}
            </span>
          </p>

          {builtins && result.builtIns.length > 0 && (
            <div className="fa-builtin" role="note">
              <FlintMark size={22} />
              <p>
                <strong>{t("ai.builtin.title")}</strong>
                <span>{t("ai.builtin.body", { features: list(result.builtIns) })}</span>
              </p>
            </div>
          )}

          {result.lookup && (
            <p className={`fa-lookup ${result.lookup.identified ? "" : "is-unsure"}`} role="status">
              <Icon name={result.lookup.identified ? "search" : "alert"} size={14} />
              {lookupText(t, result.lookup)}
              {result.lookup.identified ? ` ${t("ai.lookup.possibleNote")}` : groups.length ? ` ${t("ai.lookup.closestNote")}` : ""}
            </p>
          )}

          {groups.length === 0 && (result.builtIns.length > 0 || result.alreadyHave.length > 0) ? null : groups.length === 0 ? (
            <div className="fa-empty">
              <h3>{t("ai.empty.title")}</h3>
              <p className="muted">{t("ai.empty.body", { version: profile.gameVersion, loader: loaderLabel(profile.loader) })}</p>
              {alternatives && alternatives.length > 0 && (
                <>
                  <p className="eyebrow">{t("ai.empty.alternatives")}</p>
                  <ul className="fa-alts">
                    {alternatives.map((hit) => (
                      <li key={hit.projectId}>
                        <button type="button" onClick={() => onInspect?.(hit, profile.loader === "fabric" ? result.searchKind : "resourcepack")} disabled={!onInspect}>
                          <ProjectIcon src={hit.iconUrl} title={hit.title} kind={hit.projectType} size={28} />
                          <span>
                            <strong>{hit.title}</strong>
                            <span className="faint">{cleanDescription(hit.description)}</span>
                          </span>
                        </button>
                      </li>
                    ))}
                  </ul>
                </>
              )}
              {onBrowse && (
                <Button variant="secondary" onClick={() => onBrowse(prompt.trim())}>
                  {t("ai.empty.search")}
                </Button>
              )}
            </div>
          ) : (
            groups.map((g) => (
              <section key={g.id} className={`fa-group is-${g.kind}`}>
                <header>
                  <span className="eyebrow">{goalLabel(g.title)}</span>
                  {g.kind === "dependency" && <span className="faint">{t("ai.group.dependencyHint")}</span>}
                  {g.kind === "optional" && <span className="faint">{t("ai.group.optionalHint")}</span>}
                </header>
                {g.why && <p className="fa-why">{g.why}</p>}
                <ul>
                  {g.items
                    .filter((i) => i.status !== "not-needed")
                    .map((item) => {
                      const locked =
                        g.kind === "dependency" ||
                        forced.has(item.projectId) ||
                        (g.kind === "optional" && !!item.requiredBy && !includedTitles.has(item.requiredBy));
                      return (
                        <ResultCard
                          key={`${item.kind}-${item.projectId}`}
                          item={item}
                          index={index++}
                          compact={g.kind === "dependency"}
                          profile={profile}
                          checked={included.has(item.projectId)}
                          locked={locked}
                          onToggle={
                            locked
                              ? undefined
                              : (v) =>
                                  setPicked((p) => ({
                                    ...p,
                                    [item.projectId]: v,
                                  }))
                          }
                          onInspect={onInspect}
                        />
                      );
                    })}
                </ul>
              </section>
            ))
          )}

          {groups.length > 0 && (
            <footer className="fa-foot">
              <span className="faint">{chosen.length ? t("ai.foot.summary", { count: chosen.length, size: bytes(size) }) : t("ai.foot.nothing")}</span>
              {live.state === "live" && chosen.length > 0 && (
                <span className="fa-live">{live.nextStart ? t(live.nextStart === "iris" ? "library.install.nextStartIris" : "library.install.nextStartMods") : t("ai.foot.live")}</span>
              )}
              <Button variant="primary" loading={installing} disabled={!chosen.length} onClick={() => void install()}>
                {t("ai.foot.install", { profile: profile.name })}
              </Button>
            </footer>
          )}
        </div>
      )}

      <p className="fa-privacy faint">
        <Icon name="lock" size={12} />
        {t(useAi ? "ai.privacy.ai" : "ai.privacy.smart")}
      </p>
    </section>
  );
}

/** "Flint looked for one project that matches lower fire and no fog, starting with “L”.": what a lookup searched for. */
function lookupText(t: Translate, lookup: { identified: boolean; features: string[]; nameHint: string | null }): string {
  const features = list(lookup.features);
  const hint = lookup.nameHint;
  if (!hint) return t(lookup.identified ? "ai.lookup.found" : "ai.lookup.unsure", { features });
  if (hint.length === 1) return t(lookup.identified ? "ai.lookup.foundLetter" : "ai.lookup.unsureLetter", { features, letter: hint.toUpperCase() });
  return t(lookup.identified ? "ai.lookup.foundName" : "ai.lookup.unsureName", { features, name: hint });
}

function ResultCard({
  item,
  index,
  compact,
  profile,
  checked,
  locked,
  onToggle,
  onInspect,
}: {
  item: AssistItem;
  index: number;
  compact: boolean;
  profile: Profile;
  checked: boolean;
  locked: boolean;
  onToggle?: (v: boolean) => void;
  onInspect?: (hit: LibraryHit, kind: InspectKind) => void;
}) {
  const t = useT();
  const blocked = item.status === "unavailable" || item.status === "conflict";
  const inspect =
    onInspect && (item.kind === "mod" || item.kind === "resourcepack" || item.kind === "shader")
      ? () =>
          onInspect(
            {
              projectId: item.projectId,
              slug: item.slug,
              title: item.title,
              description: item.description ?? "",
              iconUrl: item.iconUrl,
              author: item.author ?? "",
              downloads: 0,
              follows: 0,
              projectType: item.kind,
            },
            item.kind as InspectKind,
          )
      : undefined;
  return (
    <li className={`fa-card ${compact ? "is-compact" : ""} status-${item.status}`} style={{ "--i": Math.min(index, 10) } as React.CSSProperties}>
      <ProjectIcon src={item.iconUrl} title={item.title} kind={item.kind} size={compact ? 28 : 40} />
      <span className="fa-card-text">
        <span className="fa-card-title">
          {inspect ? (
            <button type="button" className="fa-link" onClick={inspect}>
              {item.title}
            </button>
          ) : (
            <strong>{item.title}</strong>
          )}
          {item.author && <span className="faint">{t("library.card.by", { author: item.author })}</span>}
          <span className="fa-kind">{kindLabel(t, item)}</span>
          <SourceTag projectId={item.projectId} />
        </span>
        {compact && item.requiredBy && (
          <span className="fa-needed faint">{t("ai.card.neededBy", { titles: item.requiredByAll?.length ? item.requiredByAll.join(", ") : item.requiredBy })}</span>
        )}
        {!compact && cleanDescription(item.description) && <span className="fa-desc">{cleanDescription(item.description)}</span>}
        {!compact && item.match && <span className="fa-match">{item.match}</span>}
        {item.builtIn && <span className="fa-same">{t("ai.card.builtIn", { feature: item.builtIn })}</span>}
        <span className={`fa-compat ${blocked ? "is-bad" : ""}`}>
          {blocked ? (
            <>
              <Icon name="alert" size={12} />
              {item.message ?? t("ai.card.noVersion", { version: profile.gameVersion })}
            </>
          ) : item.status === "installed" ? (
            <>
              <Icon name="check" size={12} />
              {t("library.plan.alreadyInstalled")}
            </>
          ) : (
            <>
              <Icon name="check" size={12} />
              {item.versionNumber ? `${item.versionNumber} · ` : ""}Minecraft {profile.gameVersion}
              {item.kind === "mod" ? ` · ${loaderLabel(profile.loader)}` : item.kind === "shader" ? " · Iris" : ""}
              {item.size ? ` · ${bytes(item.size)}` : ""}
            </>
          )}
        </span>
      </span>
      {item.status === "ok" && (onToggle || locked) ? (
        <Checkbox checked={checked} disabled={locked} onChange={onToggle ?? (() => {})} label={t("library.plan.include", { title: item.title })} />
      ) : null}
    </li>
  );
}

/** Searches left in this 12-hour window, as three marks, with the countdown once a search is used. */
function QuotaMeter({ quota, msLeft }: { quota: Quota; msLeft: number | null }) {
  const t = useT();
  const reset = quotaReset(msLeft);
  return (
    <div className={`fa-quota ${quota.remaining === 0 ? "is-empty" : ""}`} title={t("ai.quota.hint", { limit: quota.limit })} role="status">
      <span className="fa-quota-marks" aria-hidden>
        {Array.from({ length: Math.min(quota.limit, 10) }, (_, i) => (
          <i key={i} className={i < quota.remaining ? "is-on" : ""} />
        ))}
      </span>
      <span className="fa-quota-text">
        <strong>{quotaCount(quota)}</strong>
        {reset && <span>{reset}</span>}
      </span>
    </div>
  );
}
