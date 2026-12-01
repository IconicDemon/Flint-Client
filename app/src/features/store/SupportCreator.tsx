import { useEffect, useRef, useState } from "react";
import { api, errorText, type SupportedCreator } from "../../lib/api";
import { useT } from "../../lib/i18n";
import { Button, TextField } from "../../ui/controls";
import { Icon } from "../../ui/Icon";
import { Popover, useToast } from "../../ui/overlays";

/**
 * "Support a creator" in the Store's header (Store contract "Creator referral links" > "Launcher contract"): type a creator's
 * code, the Store names the creator, and the launcher keeps it for 30 days. While kept, the Store pages the launcher opens
 * carry it (`ref=<code>`, added by the app when it opens a link), so purchases there credit that creator.
 */
export function SupportCreator() {
  const t = useT();
  const toast = useToast();
  const anchor = useRef<HTMLButtonElement>(null);
  const [open, setOpen] = useState(false);
  const [current, setCurrent] = useState<SupportedCreator | null>(null);
  const [code, setCode] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let live = true;
    api
      .storeSupportedCreator()
      .then((s) => live && setCurrent(s ?? null))
      .catch(() => null);
    return () => {
      live = false;
    };
  }, []);

  const submit = async () => {
    if (!code.trim() || busy) return;
    setBusy(true);
    setError(null);
    try {
      const result = await api.storeSupportCreator(code.trim());
      switch (result.status) {
        case "supported":
          setCurrent(result);
          setCode("");
          setOpen(false);
          toast({ tone: "success", title: t("store.support.saved", { name: result.name }) });
          break;
        case "invalid":
          setError(t("store.support.err.invalid"));
          break;
        case "notFound":
          setError(t("store.support.err.notFound"));
          break;
        case "limited":
          setError(t("store.support.err.limited"));
          break;
        case "offline":
          setError(t("store.support.err.offline"));
          break;
        case "unavailable":
          setError(t("store.support.err.unavailable"));
          break;
      }
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  };

  const remove = async () => {
    try {
      await api.storeForgetSupportedCreator();
      setCurrent(null);
    } catch (e) {
      toast({ tone: "danger", title: t("store.support.removeFailed"), body: errorText(e) });
    }
  };

  return (
    <>
      <Button
        ref={anchor}
        variant="secondary"
        icon="heart"
        className={`store-support-btn ${current ? "is-supporting" : ""}`}
        aria-expanded={open}
        onClick={() => setOpen((o) => !o)}
      >
        {current ? t("store.support.supporting", { name: current.name }) : t("store.support.button")}
      </Button>
      <Popover anchor={anchor} open={open} onClose={() => setOpen(false)} placement="bottom-end" label={t("store.support.title")} className="store-support-pop">
        <div className="store-support">
          <div className="store-support-head">
            <span className="store-support-mark">
              <Icon name="heart" size={18} />
            </span>
            <div>
              <h3>{t("store.support.title")}</h3>
              <p className="muted">{t("store.support.body")}</p>
            </div>
          </div>
          {current && (
            <div className="store-support-current" role="status">
              <span className="store-support-name">
                <Icon name="heart" size={14} />
                {t("store.support.supporting", { name: current.name })}
              </span>
              <span className="faint store-support-code">{current.code}</span>
              <Button size="sm" variant="ghost" onClick={() => void remove()}>
                {t("store.support.remove")}
              </Button>
            </div>
          )}
          <div className="row-inline">
            <TextField
              placeholder={t("store.support.placeholder")}
              value={code}
              maxLength={20}
              autoComplete="off"
              spellCheck={false}
              aria-label={t("store.support.placeholder")}
              data-autofocus
              onChange={(e) => {
                setCode(e.target.value);
                if (error) setError(null);
              }}
              onKeyDown={(e) => e.key === "Enter" && void submit()}
            />
            <Button size="sm" variant="primary" loading={busy} disabled={!code.trim()} onClick={() => void submit()}>
              {current ? t("store.support.replace") : t("store.support.submit")}
            </Button>
          </div>
          {error && (
            <p className="store-inline-error" role="alert">
              <Icon name="alert" size={14} />
              {error}
            </p>
          )}
          <p className="faint store-support-note">{t("store.support.note")}</p>
        </div>
      </Popover>
    </>
  );
}
