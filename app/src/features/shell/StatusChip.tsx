import { useCallback, useEffect, useRef, useState } from "react";
import { api, subscribe } from "../../lib/api";
import { connectionNotice, SIGN_IN_CHECK_MS, type SignInHealth } from "../../lib/connectionStatus";
import { useT } from "../../lib/i18n";
import { useStoreSelect } from "../../lib/store";
import { Button } from "../../ui/controls";
import { Icon } from "../../ui/Icon";
import { Popover } from "../../ui/overlays";

/**
 * A chip in the top bar, beside the update chip and in its look, while something stops Flint from signing in or reaching
 * the internet: no connection, Minecraft's sign-in services not answering, or the active account signed out. Nothing shows
 * while all is well. The sign-in is checked on start, every few minutes, when the connection comes back, when the window
 * regains focus and when the active account changes; a check makes no request while this run's token is valid.
 */
export function StatusChip({ onManageAccounts }: { onManageAccounts: () => void }) {
  const t = useT();
  const activeUuid = useStoreSelect((s) => s.activeAccount?.uuid ?? null);
  const [online, setOnline] = useState(() => (typeof navigator === "undefined" ? true : navigator.onLine));
  const [health, setHealth] = useState<SignInHealth | null>(null);
  const [open, setOpen] = useState(false);
  const anchor = useRef<HTMLButtonElement>(null);
  const checking = useRef(false);
  const lastCheck = useRef(0);

  const check = useCallback(async () => {
    setOnline(navigator.onLine);
    if (checking.current || !navigator.onLine) return;
    checking.current = true;
    lastCheck.current = Date.now();
    try {
      setHealth(await api.authStatus());
    } catch {
      setHealth(null);
    } finally {
      checking.current = false;
    }
  }, []);

  useEffect(() => {
    void check();
    const timer = window.setInterval(() => void check(), SIGN_IN_CHECK_MS);
    const goOnline = () => {
      setOnline(true);
      void check();
    };
    const goOffline = () => setOnline(false);
    // Coming back to Flint checks again, at most once a minute (a lost sign-in asks Microsoft each time).
    const onFocus = () => Date.now() - lastCheck.current > 60_000 && void check();
    // Signing in again (or switching accounts) answers at once.
    const offAccounts = subscribe("accounts-changed", () => void check());
    window.addEventListener("online", goOnline);
    window.addEventListener("offline", goOffline);
    window.addEventListener("focus", onFocus);
    return () => {
      window.clearInterval(timer);
      window.removeEventListener("online", goOnline);
      window.removeEventListener("offline", goOffline);
      window.removeEventListener("focus", onFocus);
      offAccounts();
    };
  }, [check, activeUuid]);

  const notice = connectionNotice(online, health);
  useEffect(() => {
    if (!notice) setOpen(false);
  }, [notice]);
  if (!notice) return null;

  const label = notice.kind === "offline" ? t("shell.status.offline") : notice.kind === "authDown" ? t("shell.status.authDown") : t("shell.status.signedOut");
  const body =
    notice.kind === "offline"
      ? t("shell.status.offlineBody")
      : notice.kind === "authDown"
        ? t("shell.status.authDownBody")
        : notice.username
          ? t("shell.status.signedOutBody", { name: notice.username })
          : t("shell.status.signedOutBodyUnnamed");

  return (
    <>
      <button ref={anchor} type="button" className="update-chip is-error" aria-haspopup="dialog" aria-expanded={open} aria-label={label} onClick={() => setOpen((o) => !o)}>
        <span className="update-chip-icon" aria-hidden="true">
          <Icon name={notice.kind === "signedOut" ? "user" : "alert"} size={13} />
        </span>
        <span className="update-chip-label">{label}</span>
      </button>
      <Popover anchor={anchor} open={open} onClose={() => setOpen(false)} placement="bottom-end" label={label} className="update-pop">
        <div role="status">
          <strong>{label}</strong>
          <p className="update-note">{body}</p>
        </div>
        {notice.kind === "signedOut" ? (
          <Button
            variant="primary"
            icon="user"
            className="update-go"
            onClick={() => {
              setOpen(false);
              onManageAccounts();
            }}
            data-autofocus
          >
            {t("shell.status.signIn")}
          </Button>
        ) : (
          <Button variant="secondary" icon="refresh" className="update-go" onClick={() => void check()}>
            {t("common.retry")}
          </Button>
        )}
      </Popover>
    </>
  );
}
