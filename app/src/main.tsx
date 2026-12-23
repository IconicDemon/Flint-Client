import React from "react";
import ReactDOM from "react-dom/client";
import App from "./App";
import { api, initBridge } from "./lib/api";
import { describeBootFailure, withTimeout } from "./lib/boot";
import { markBootMounted, resetUiData, shortErrorMessage } from "./lib/bootGuard";
import { applyAppearance, normalizeSettings, SettingsProvider, useSettings } from "./lib/settings";
import { setLanguage, useT } from "./lib/i18n";
import { StoreProvider } from "./lib/store";
import { ToastProvider } from "./ui/overlays";
import { PerfArea, perfMark } from "./lib/perf";
import { markStartup } from "./lib/startupReport";
import "./styles/tokens.css";
import "./styles/base.css";
import "./styles/components.css";
import "./styles/shell.css";
import "./styles/sidebar.css";
import "./styles/home.css";
import "./styles/pages.css";
import "./styles/library.css";
import "./styles/flintai.css";
import "./styles/profiles.css";
import "./styles/onboarding.css";
import "./styles/import.css";
import "./styles/friends.css";
import "./styles/groups.css";
import "./styles/store.css";
import "./styles/wardrobe.css";
import "./styles/cosmetics.css";
import "./styles/panels.css";
import "./styles/partners.css";
import "./styles/servers.css";
import "./styles/season.css";

const root = ReactDOM.createRoot(document.getElementById("root") as HTMLElement);

// The web view's own menu (Back, Refresh, Save as, Print, Emoji…) doesn't belong in the app, text fields included;
// Ctrl+C/Ctrl+V still copy and paste.
if (import.meta.env.PROD) window.addEventListener("contextmenu", (e) => e.preventDefault());

perfMark("script");
markStartup("script");

async function boot() {
  await initBridge();
  // Only what the first screen needs is awaited here; accounts, profiles, skins and news load
  // after it renders. Each request is local, so a long silence means the backend is stuck.
  const [info, rawSettings, onboarding] = await Promise.all([
    withTimeout(api.appInfo(), "App info"),
    withTimeout(api.settingsGet(), "Settings"),
    withTimeout(api.onboardingGet(), "Onboarding state"),
  ]);
  perfMark("bootData");
  markStartup("bootData");
  const settings = normalizeSettings(rawSettings);
  applyAppearance(settings, window.matchMedia("(prefers-reduced-motion: reduce)").matches);
  // The first screen appears in the player's language, never English first.
  await setLanguage(settings.language);
  document.documentElement.dataset.platform = info.platform;
  root.render(
    <React.StrictMode>
      <RootErrorBoundary>
        <ToastProvider>
          <SettingsProvider initial={settings}>
            <StoreProvider info={info}>
              <PerfArea id="app">
                <LanguageSync />
                <App onboarding={onboarding} />
              </PerfArea>
            </StoreProvider>
          </SettingsProvider>
        </ToastProvider>
      </RootErrorBoundary>
    </React.StrictMode>,
  );
  // Spelled out (not PERF) so the bundler drops the scenarios chunk entirely from normal builds.
  if (import.meta.env.MODE === "perf" && info.perfRun) {
    // Measurement builds only: the scripted scenarios start once the app has settled.
    void import("./lib/perfScenarios").then((m) => (!info.perfRun!.startsWith("snappy") ? m.runSuite(info.perfRun!) : info.perfRun!.startsWith("snappy-early") ? m.runSnappyEarly(info.perfRun!) : sessionStorage.getItem("snappy-reloaded") === "1" ? m.runSnappyAfterReload(info.perfRun!) : m.runSnappy(info.perfRun!)));
  }
}

/** Settings → Language applies at once; "System default" also follows the computer's language when it changes. */
function LanguageSync() {
  const { language } = useSettings().settings;
  React.useEffect(() => {
    void setLanguage(language);
    if (language !== "system") return;
    const onChange = () => void setLanguage("system");
    window.addEventListener("languagechange", onChange);
    return () => window.removeEventListener("languagechange", onChange);
  }, [language]);
  return null;
}

/**
 * Last line of defence: if the interface crashes while drawing (for example on data an earlier run saved), this
 * shows Reload and "Reset interface data and reload" instead of an empty window. Plain English on purpose, like the
 * start-up screen in index.html: it must work even if the crash is in loading a language.
 */
class RootErrorBoundary extends React.Component<{ children: React.ReactNode }, { error: unknown }> {
  state: { error: unknown } = { error: null };

  static getDerivedStateFromError(error: unknown) {
    return { error: error ?? new Error("Unknown error") };
  }

  componentDidMount() {
    // Drawn (the app, the start-up failure or this screen): the start-up watchdog stands down.
    markBootMounted();
  }

  componentDidCatch(error: unknown, info: React.ErrorInfo) {
    console.error("Flint interface crashed:", error, info.componentStack);
  }

  render() {
    if (this.state.error === null) return this.props.children;
    return <InterfaceCrash error={this.state.error} />;
  }
}

function InterfaceCrash({ error }: { error: unknown }) {
  const [busy, setBusy] = React.useState(false);
  const reload = (reset: boolean) => {
    setBusy(true);
    if (reset) resetUiData(window.localStorage, window.sessionStorage);
    window.location.reload();
  };
  return (
    <div className="fatal" role="alert">
      <h1>Flint couldn't show this screen</h1>
      <p>Reload to try again. If it keeps happening, reset the interface data: your accounts, settings, profiles and worlds are kept.</p>
      <div className="fatal-actions">
        <button type="button" className="btn btn-primary btn-md" disabled={busy} onClick={() => reload(false)}>
          Reload
        </button>
        <button type="button" className="btn btn-secondary btn-md" disabled={busy} onClick={() => reload(true)}>
          Reset interface data and reload
        </button>
      </div>
      <details className="fatal-details">
        <summary>Show details</summary>
        <pre>{shortErrorMessage(error)}</pre>
      </details>
    </div>
  );
}

function StartupFailure({ error }: { error: unknown }) {
  const t = useT();
  const failure = describeBootFailure(error);
  const [retrying, setRetrying] = React.useState(false);
  return (
    <div className="fatal" role="alert">
      <h1>{failure.title}</h1>
      <p>{failure.body}</p>
      {/* Reloading restarts only the interface. The backend keeps running, so this can't start a
          second sign-in, download or game. */}
      <button
        type="button"
        className="btn btn-secondary btn-md"
        disabled={retrying}
        onClick={() => {
          setRetrying(true);
          window.location.reload();
        }}
      >
        {retrying ? t("boot.retrying") : t("common.tryAgain")}
      </button>
      <details className="fatal-details">
        <summary>{t("common.showDetails")}</summary>
        <pre>{failure.detail}</pre>
      </details>
    </div>
  );
}

boot().catch((error) => {
  console.error("Flint start-up failed:", error);
  root.render(
    <RootErrorBoundary>
      <StartupFailure error={error} />
    </RootErrorBoundary>,
  );
});
