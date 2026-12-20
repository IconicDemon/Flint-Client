import { useCallback, useEffect, useState } from "react";
import { Onboarding } from "./features/onboarding/Onboarding";
import { ExternalLinkConfirm } from "./features/shell/ExternalLinkConfirm";
import { GameLinkConfirm } from "./features/shell/GameLinkConfirm";
import { Shell } from "./features/shell/Shell";
import { SeasonProvider } from "./features/season/Season";
import { nextPaint, PERF, perfMark } from "./lib/perf";
import { reportStartup } from "./lib/startupReport";
import { useStoreSelect } from "./lib/store";

export default function App({ onboarding }: { onboarding: Record<string, unknown> }) {
  // Only what App itself uses, so download progress doesn't re-render the whole tree from here.
  const store = useStoreSelect((s) => ({ info: s.info, reloadProfiles: s.reloadProfiles, reloadAccounts: s.reloadAccounts }));
  const [showOnboarding, setShowOnboarding] = useState(() => !onboarding.completed || store.info.forceOnboarding);
  const finish = useCallback(() => {
    setShowOnboarding(false);
    void store.reloadProfiles();
    void store.reloadAccounts();
  }, [store]);

  useEffect(() => {
    // The first screen painted: how long Flint took to open goes into its log (every build).
    void nextPaint().then((painted) => reportStartup(painted));
    if (!PERF) return;
    perfMark("firstCommit");
    void nextPaint().then(() => perfMark("firstPaint"));
  }, []);

  return (
    <>
      {showOnboarding ? (
        <Onboarding initial={onboarding} onDone={finish} />
      ) : (
        <SeasonProvider>
          <Shell />
        </SeasonProvider>
      )}
      <ExternalLinkConfirm />
      <GameLinkConfirm />
    </>
  );
}
