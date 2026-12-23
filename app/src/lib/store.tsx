import { createContext, useCallback, useContext, useEffect, useLayoutEffect, useMemo, useRef, useState, useSyncExternalStore, type ReactNode } from "react";
import { api, subscribe, type Account, type AppInfo, type Job, type Profile, type ProfileState } from "./api";
import { defaultSkin } from "./defaultSkin";

/** A skin Flint couldn't get yet (Mojang slow or unreachable) is asked for again after these waits; the last repeats. */
const SKIN_RETRY_MS = [3_000, 10_000, 30_000, 120_000, 600_000];

export type Skin = { dataUrl: string | null; capeUrl?: string | null; model: "classic" | "slim" };

type Store = {
  info: AppInfo;
  accounts: Account[];
  activeAccount: Account | null;
  profiles: Profile[];
  selectedId: string | null;
  selected: Profile | null;
  states: Record<string, ProfileState>;
  skins: Record<string, Skin>;
  jobs: Job[];
  contentRevision: Record<string, number>;
  reloadAccounts: () => Promise<void>;
  reloadProfiles: () => Promise<void>;
  selectProfile: (id: string) => Promise<void>;
  switchAccount: (uuid: string) => Promise<void>;
  refreshSkin: (uuid: string) => Promise<void>;
  touchContent: (profileId: string) => void;
  dismissJob: (id: string) => void;
  /** Downloads → Clear all: the finished entries leave the history; what is still working stays. */
  clearFinishedJobs: () => void;
};

/**
 * The store is published through a stable handle rather than as the context value itself, so a
 * change (for example a download progress event, several a second) only re-renders the components
 * that read the part that changed: `useStoreSelect` compares what a component selects, `useStore`
 * subscribes to everything as before.
 */
type StoreHandle = { get: () => Store; subscribe: (listener: () => void) => () => void };
const StoreContext = createContext<StoreHandle | null>(null);

export function StoreProvider({ info, children }: { info: AppInfo; children: ReactNode }) {
  const [accounts, setAccounts] = useState<Account[]>([]);
  const [activeUuid, setActiveUuid] = useState<string | null>(null);
  const [profiles, setProfiles] = useState<Profile[]>([]);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [states, setStates] = useState<Record<string, ProfileState>>({});
  const [skins, setSkins] = useState<Record<string, Skin>>({});
  const [jobs, setJobs] = useState<Job[]>([]);
  const [contentRevision, setContentRevision] = useState<Record<string, number>>({});

  const touchContent = useCallback((profileId: string) => {
    setContentRevision((prev) => ({ ...prev, [profileId]: (prev[profileId] ?? 0) + 1 }));
  }, []);

  const reloadAccounts = useCallback(async () => {
    const result = await api.accounts();
    setAccounts(result.accounts);
    setActiveUuid(result.active);
  }, []);

  const reloadProfiles = useCallback(async () => {
    const [result, live] = await Promise.all([api.profiles(), api.profileStates()]);
    setProfiles(result.profiles);
    setSelectedId(result.selected ?? result.profiles[0]?.id ?? null);
    // The newer of the fetched state and the last event wins, by the backend's sequence number: a
    // fetch answered just before a final event can't put a finished download back to "Downloading",
    // and a missed final event can't leave a spinner forever.
    setStates((prev) => Object.fromEntries(Object.entries(live).map(([id, fetched]) => [id, prev[id] && seqOf(prev[id]) > seqOf(fetched) ? prev[id] : fetched])));
  }, []);

  // The profiles' states only, asked again: a game's last event can be missed while Flint sits minimized behind it, and
  // "Running" must never outlast the game. Merged by sequence number as above.
  const refreshStates = useCallback(async () => {
    const live = await api.profileStates();
    setStates((prev) => {
      const next = Object.entries(live).map(([id, fetched]) => [id, prev[id] && seqOf(prev[id]) > seqOf(fetched) ? prev[id] : fetched] as const);
      // Nothing new (the usual answer, on every return to the window and every 5 s while a game runs): the same object,
      // so nothing that reads the states renders again.
      if (next.every(([id, state]) => prev[id] === state || JSON.stringify(prev[id]) === JSON.stringify(state))) return prev;
      return { ...prev, ...Object.fromEntries(next) };
    });
  }, []);

  // When Flint comes back to the front.
  useEffect(() => {
    const onBack = () => {
      if (document.visibilityState === "visible") void refreshStates().catch(() => {});
    };
    window.addEventListener("focus", onBack);
    document.addEventListener("visibilitychange", onBack);
    return () => {
      window.removeEventListener("focus", onBack);
      document.removeEventListener("visibilitychange", onBack);
    };
  }, [refreshStates]);

  // And every few seconds while a game runs (a read of Flint's own state, nothing more).
  const gameRunning = Object.values(states).some((s) => s.state === "running");
  useEffect(() => {
    if (!gameRunning) return;
    const timer = window.setInterval(() => void refreshStates().catch(() => {}), 5000);
    return () => window.clearInterval(timer);
  }, [gameRunning, refreshStates]);

  useEffect(() => {
    void reloadAccounts();
    void reloadProfiles();
    void api.jobs().then(setJobs).catch(() => {});
    const offState = subscribe<ProfileState>("profile-state", (state) => {
      setStates((prev) => (prev[state.profileId] && seqOf(prev[state.profileId]) > seqOf(state) ? prev : { ...prev, [state.profileId]: state }));
      if (state.state === "ready" || state.state === "running") {
        void api.profiles().then((r) => setProfiles(r.profiles)).catch(() => {});
      }
    });
    const offJobs = subscribe<Job>("job", (job) => {
      setJobs((prev) => {
        const index = prev.findIndex((j) => j.id === job.id);
        if (index === -1) return [...prev, job];
        const next = prev.slice();
        next[index] = job;
        return next;
      });
      if (job.state === "done") {
        if (job.profileId) touchContent(job.profileId);
        if (job.kind === "modpack" || job.kind === "import") void reloadProfiles();
      }
    });
    // A running game switched to another account, or added one, through Flint (its main menu's account card).
    const offAccounts = subscribe<{ added: string | null }>("accounts-changed", () => void reloadAccounts());
    return () => {
      offState();
      offJobs();
      offAccounts();
    };
  }, [reloadAccounts, reloadProfiles, touchContent]);

  // Each account's skin, for its head, the Home character and the Skins page. Flint answers from its cache at once; a
  // player it has no skin for yet (Mojang slow or unreachable) is asked for again, sooner first, until one arrives.
  // The retries live outside the effect (it runs again whenever a skin arrives) and stop only when the app closes.
  const skinTimers = useRef(new Set<number>());
  useEffect(() => () => skinTimers.current.forEach((t) => window.clearTimeout(t)), []);
  useEffect(() => {
    for (const account of accounts) {
      const uuid = account.uuid;
      if (skins[uuid]) continue;
      setSkins((prev) => ({ ...prev, [uuid]: { dataUrl: null, model: account.skinModel ?? "classic" } }));
      const retry = (attempt: number) => {
        const timer = window.setTimeout(() => {
          skinTimers.current.delete(timer);
          load(attempt + 1);
        }, SKIN_RETRY_MS[Math.min(attempt, SKIN_RETRY_MS.length - 1)]);
        skinTimers.current.add(timer);
      };
      // Until the player's own skin arrives, the default skin the game gives that UUID (Steve or Alex) stands in, never a
      // blank or Flint's mannequin; it is asked for once, after the first try fails.
      const standIn = () =>
        void defaultSkin(uuid).then(
          (fallback) => setSkins((prev) => (prev[uuid]?.dataUrl ? prev : { ...prev, [uuid]: fallback })),
          () => {},
        );
      const failed = (attempt: number) => {
        if (attempt === 0) standIn();
        retry(attempt);
      };
      const load = (attempt: number) => {
        void api.skin(uuid).then(
          (skin) => {
            if (skin.dataUrl) setSkins((prev) => ({ ...prev, [uuid]: skin }));
            else failed(attempt);
          },
          () => failed(attempt),
        );
      };
      load(0);
    }
  }, [accounts, skins]);

  // A skin Flint refreshed in the background changed (a new skin, arm model or cape): show the new one.
  useEffect(
    () =>
      subscribe<{ uuid: string }>("skin-updated", ({ uuid }) => {
        void api
          .skin(uuid)
          .then((skin) => setSkins((prev) => ({ ...prev, [uuid]: skin })))
          .catch(() => {});
      }),
    [],
  );

  const dismissJob = useCallback((id: string) => {
    setJobs((prev) => prev.filter((j) => j.id !== id));
    void api.dismissJob(id).catch(() => {});
  }, []);

  const clearFinishedJobs = useCallback(() => {
    setJobs((prev) => prev.filter(jobActive));
    void api.clearFinishedJobs().catch(() => {});
  }, []);

  const refreshSkin = useCallback(async (uuid: string) => {
    const skin = await api.skin(uuid);
    setSkins((prev) => ({ ...prev, [uuid]: skin }));
  }, []);

  const selectProfile = useCallback(async (id: string) => {
    let previous: string | null = null;
    setSelectedId((current) => {
      previous = current;
      return id;
    });
    try {
      await api.selectProfile(id);
    } catch (e) {
      setSelectedId(previous);
      throw e;
    }
  }, []);

  const switchAccount = useCallback(async (uuid: string) => {
    setActiveUuid(uuid);
    try {
      await api.setActiveAccount(uuid);
    } catch {
      // Refused (that account was signed out meanwhile, e.g. from a game): show the accounts as they really are instead of
      // a wrong active one. Every caller fires and forgets, so nothing else would handle the error.
      await reloadAccounts().catch(() => {});
    }
  }, [reloadAccounts]);

  const value = useMemo<Store>(() => {
    const activeAccount = accounts.find((a) => a.uuid === activeUuid) ?? null;
    const selected = profiles.find((p) => p.id === selectedId) ?? profiles[0] ?? null;
    return {
      info,
      accounts,
      activeAccount,
      profiles,
      selectedId: selected?.id ?? null,
      selected,
      states,
      skins,
      jobs,
      contentRevision,
      reloadAccounts,
      reloadProfiles,
      selectProfile,
      switchAccount,
      refreshSkin,
      touchContent,
      dismissJob,
      clearFinishedJobs,
    };
  }, [info, accounts, activeUuid, profiles, selectedId, states, skins, jobs, contentRevision, reloadAccounts, reloadProfiles, selectProfile, switchAccount, refreshSkin, touchContent, dismissJob, clearFinishedJobs]);

  const current = useRef(value);
  const listeners = useRef(new Set<() => void>());
  useLayoutEffect(() => {
    if (current.current === value) return;
    current.current = value;
    for (const listener of listeners.current) listener();
  }, [value]);
  const handle = useMemo<StoreHandle>(
    () => ({
      get: () => current.current,
      subscribe: (listener) => {
        listeners.current.add(listener);
        return () => listeners.current.delete(listener);
      },
    }),
    [],
  );

  return <StoreContext.Provider value={handle}>{children}</StoreContext.Provider>;
}

function useHandle() {
  const handle = useContext(StoreContext);
  if (!handle) throw new Error("StoreProvider missing");
  return handle;
}

/** The whole store; the component re-renders on every change. Prefer `useStoreSelect` in components that stay mounted. */
export function useStore() {
  const handle = useHandle();
  return useSyncExternalStore(handle.subscribe, handle.get);
}

/**
 * Part of the store; the component re-renders only when the selected value changes (compared
 * shallowly by default: equal primitives, or objects and arrays whose entries are the same).
 */
export function useStoreSelect<T>(selector: (store: Store) => T, isEqual: (a: T, b: T) => boolean = shallowEqual): T {
  const handle = useHandle();
  const last = useRef<{ value: T } | null>(null);
  const snapshot = () => {
    const next = selector(handle.get());
    if (last.current && isEqual(last.current.value, next)) return last.current.value;
    last.current = { value: next };
    return next;
  };
  return useSyncExternalStore(handle.subscribe, snapshot);
}

export function shallowEqual<T>(a: T, b: T): boolean {
  if (Object.is(a, b)) return true;
  if (typeof a !== "object" || typeof b !== "object" || a === null || b === null) return false;
  const ka = Object.keys(a);
  const kb = Object.keys(b);
  if (ka.length !== kb.length) return false;
  for (const k of ka) {
    if (!Object.is((a as Record<string, unknown>)[k], (b as Record<string, unknown>)[k])) return false;
  }
  return true;
}

/** The backend numbers every state it reports; states it computed without an event have none. */
export const seqOf = (s: ProfileState) => (s as ProfileState & { seq?: number }).seq ?? 0;

export const isBusy = (s?: ProfileState) =>
  !!s && (s.state === "checking" || s.state === "downloading" || s.state === "installing" || s.state === "launching");

export const jobActive = (j: Job) => j.state === "queued" || j.state === "running";

export function stateOf(states: Record<string, ProfileState>, profile: Profile | null): ProfileState {
  if (!profile) return { profileId: "", state: "uninstalled" };
  return states[profile.id] ?? { profileId: profile.id, state: profile.installed ? "ready" : "uninstalled" };
}
