import { useCallback, useEffect, useRef, useState, type ClipboardEvent, type KeyboardEvent, type ReactNode } from "react";
import { api, errorText } from "../../lib/api";
import { useT } from "../../lib/i18n";
import { CODE_LENGTH, CODE_LIFETIME_MS, codeOf, expiresText, fillCode } from "../../lib/storeCode";
import { Button } from "../../ui/controls";
import { Icon } from "../../ui/Icon";
import { Modal, useToast } from "../../ui/overlays";

const emptyBoxes = () => Array.from({ length: CODE_LENGTH }, () => "");

/**
 * Approving a Flint Store sign-in shown in a browser (from the Cosmetics page's menu), in three numbered steps: open the
 * Store website, it shows a code, type or paste the code into eight boxes. Continue (only once every box is filled) signs
 * that browser in as this account. The code lives 10 minutes on the Store; the timer counts from when the player opened the
 * website from here (or opened this dialog). The one rule that defeats a sent code is said plainly, and which Store's codes
 * this Flint approves is the step 1 button's address.
 */
export function StoreApproveDialog({ open, onClose, uuid, name, host, disabled }: { open: boolean; onClose: () => void; uuid: string; name: string; host: string; disabled: boolean }) {
  const t = useT();
  const toast = useToast();
  const [boxes, setBoxes] = useState<string[]>(emptyBoxes);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [opened, setOpened] = useState(false);
  const [startedAt, setStartedAt] = useState(() => Date.now());
  const [now, setNow] = useState(() => Date.now());
  const inputs = useRef<(HTMLInputElement | null)[]>([]);
  const code = codeOf(boxes);

  // A fresh start each time the dialog opens; the timer ticks only while it is open.
  useEffect(() => {
    if (!open) return;
    setBoxes(emptyBoxes());
    setError(null);
    setOpened(false);
    setStartedAt(Date.now());
    setNow(Date.now());
    const id = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(id);
  }, [open]);

  const latest = useRef({ busy, onClose });
  latest.current = { busy, onClose };
  // One function for the dialog's whole life: the Modal sets focus and Escape up again whenever it changes.
  const close = useCallback(() => {
    if (latest.current.busy) return;
    latest.current.onClose();
  }, []);

  const focusBox = (i: number) => {
    const box = inputs.current[Math.max(0, Math.min(CODE_LENGTH - 1, i))];
    box?.focus();
    box?.select();
  };
  const put = (index: number, text: string) => {
    const next = fillCode(boxes, index, text);
    setBoxes(next.boxes);
    setError(null);
    focusBox(next.focus);
  };
  /** What was typed into box `i` (its old character may still be in the value, before or after the new one). */
  const change = (i: number, value: string) => {
    const old = boxes[i];
    if (!value) {
      const next = [...boxes];
      next[i] = "";
      setBoxes(next);
      return;
    }
    const typed = old && value.length > 1 && value.startsWith(old) ? value.slice(old.length) : old && value.length > 1 && value.endsWith(old) ? value.slice(0, -old.length) : value;
    put(i, typed);
  };
  const onKey = (i: number, e: KeyboardEvent<HTMLInputElement>) => {
    if (e.key === "Backspace") {
      e.preventDefault();
      const next = [...boxes];
      const at = boxes[i] ? i : Math.max(0, i - 1);
      next[at] = "";
      setBoxes(next);
      focusBox(at);
    } else if (e.key === "ArrowLeft") {
      e.preventDefault();
      focusBox(i - 1);
    } else if (e.key === "ArrowRight") {
      e.preventDefault();
      focusBox(i + 1);
    } else if (e.key === "Enter" && code) {
      e.preventDefault();
      void approve();
    }
  };
  const onPaste = (i: number, e: ClipboardEvent<HTMLInputElement>) => {
    e.preventDefault();
    put(i, e.clipboardData.getData("text"));
  };

  const openStore = () => {
    void api.openExternal(`https://${host}/`).catch((e) => toast({ tone: "danger", title: t("store.openFailed"), body: errorText(e) }));
    setOpened(true);
    setStartedAt(Date.now());
    setNow(Date.now());
  };

  const approve = async () => {
    if (!code || busy || disabled) return;
    setBusy(true);
    setError(null);
    try {
      await api.storeApproveLink(uuid, code);
      onClose();
      toast({ tone: "success", title: t("store.approve.done"), body: t("store.approve.doneBody", { name }) });
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  };

  const left = CODE_LIFETIME_MS - (now - startedAt);
  const step = (n: number, title: string, body: string, state: "done" | "now" | "", action?: ReactNode) => (
    <li className={`sc-step ${state ? `is-${state}` : ""}`}>
      <span className="sc-step-num" aria-hidden>
        {state === "done" ? <Icon name="check" size={13} /> : n}
      </span>
      <span className="sc-step-text">
        <strong>{title}</strong>
        <span>{body}</span>
      </span>
      {action}
    </li>
  );

  return (
    <Modal
      open={open}
      onClose={close}
      title={t("store.approve.title")}
      width={600}
      footer={
        <>
          <span className="sc-foot-who">{t.rich("store.approve.signsInAs", { name: <strong>{name}</strong> })}</span>
          <Button variant="ghost" onClick={close} disabled={busy}>
            {t("common.cancel")}
          </Button>
          <Button variant="primary" loading={busy} disabled={disabled || !code} onClick={() => void approve()}>
            {t("common.continue")}
          </Button>
        </>
      }
    >
      <div className="sc-dialog">
        {disabled && (
          <p className="sc-offline" role="note">
            <Icon name="wifiOff" size={15} />
            {t("store.approve.offline")}
          </p>
        )}
        <ol className="sc-steps">
          {step(
            1,
            t("store.approve.step1"),
            t("store.approve.step1Body"),
            opened ? "done" : "",
            <Button size="sm" icon="external" onClick={openStore} disabled={disabled}>
              {t("store.approve.open", { host })}
            </Button>,
          )}
          {step(2, t("store.approve.step2"), t("store.approve.step2Body"), "")}
          {step(3, t("store.approve.step3"), t("store.approve.step3Body"), "now")}
        </ol>
        <div className="sc-boxes" role="group" aria-label={t("store.approve.codeLabel")}>
          {boxes.map((c, i) => (
            <span key={i} className="sc-box-wrap">
              {i === CODE_LENGTH / 2 && <span className="sc-dash" aria-hidden />}
              <input
                ref={(el) => {
                  inputs.current[i] = el;
                }}
                className={`sc-box ${c ? "is-filled" : ""}`}
                value={c}
                inputMode="text"
                autoComplete="off"
                autoCapitalize="characters"
                spellCheck={false}
                maxLength={CODE_LENGTH + 2}
                disabled={disabled || busy}
                aria-label={t("store.approve.boxLabel", { n: i + 1, total: CODE_LENGTH })}
                data-autofocus={i === 0 ? true : undefined}
                onFocus={(e) => e.currentTarget.select()}
                onChange={(e) => change(i, e.target.value)}
                onKeyDown={(e) => onKey(i, e)}
                onPaste={(e) => onPaste(i, e)}
              />
            </span>
          ))}
        </div>
        <div className="sc-meta">
          {code ? (
            <span className="sc-complete">
              <Icon name="circleCheck" size={15} />
              {t("store.approve.complete")}
            </span>
          ) : (
            <span className="sc-hint">{t("store.approve.step3Body")}</span>
          )}
          <span className={`sc-timer ${left <= 0 ? "is-over" : ""}`}>
            {left > 0 ? t("store.approve.expires", { time: expiresText(left) }) : t("store.approve.expired")}
          </span>
        </div>
        {error && (
          <p className="sc-error" role="alert">
            <Icon name="alert" size={15} />
            {error}
          </p>
        )}
        <p className="sc-safety" role="note">
          <Icon name="shield" size={16} />
          {t("store.approve.ownCodeOnly")}
        </p>
      </div>
    </Modal>
  );
}
