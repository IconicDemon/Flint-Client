import { useEffect, useRef, useState } from "react";
import { api, errorText, subscribe } from "../../lib/api";
import { copyText } from "../../lib/clipboard";
import { useT } from "../../lib/i18n";
import { Button, Spinner } from "../../ui/controls";
import { Icon } from "../../ui/Icon";
import { Modal, useToast } from "../../ui/overlays";
import { waitView, type SignInStatus } from "./signInWait";

export type { SignInStatus };

/** The latest sign-in status; `waiting` while the player has to finish in the browser or with the code. */
export function useSignInStatus() {
  const [status, setStatus] = useState<SignInStatus | null>(null);
  useEffect(() => subscribe<SignInStatus>("auth-status", setStatus), []);
  return { status, waiting: waitView(status) !== null, reset: () => setStatus(null) };
}

/** The ways forward while a sign-in waits: the code for another device (microsoft.com/link), and the page's link to copy
 * or open again when there is no code or no browser came up. A player whose browser never opens is never stuck. `alert`
 * off when the caller already says the browser didn't open (the waiting dialog's own card). */
export function SignInHelp({ status, alert = true }: { status: SignInStatus; alert?: boolean }) {
  const t = useT();
  const toast = useToast();
  const [copied, setCopied] = useState<"code" | "link" | null>(null);
  const view = waitView(status);
  const box = useRef<HTMLDivElement>(null);
  // The code and link come below the waiting text: once they show, they scroll into view (smoothly where motion is on),
  // so at the default window size the player sees them without scrolling.
  const shownKey = view ? `${view.notOpened}|${view.code?.value ?? ""}|${view.link ?? ""}` : "";
  useEffect(() => {
    if (!shownKey) return;
    const smooth = document.documentElement.dataset.motion === "full";
    box.current?.scrollIntoView?.({ behavior: smooth ? "smooth" : "auto", block: "nearest" });
  }, [shownKey]);
  if (!view) return null;

  const copy = async (what: "code" | "link", text: string) => {
    try {
      await copyText(text);
      setCopied(what);
      window.setTimeout(() => setCopied((c) => (c === what ? null : c)), 2000);
    } catch (e) {
      toast({ tone: "danger", title: errorText(e) });
    }
  };
  const open = async (url: string) => {
    try {
      await api.openSignInPage(url);
    } catch (e) {
      toast({ tone: "danger", title: errorText(e) });
    }
  };
  const { code, link } = view;
  const showLink = !!link && (!code || view.notOpened);
  // Once the player knows the browser didn't open, the cards just say what they offer.
  // In the waiting dialog the code leads its own section ("Browser didn't open?"); on the welcome screen, a card.
  const codeTitle = view.notOpened ? t("signIn.wait.codeShort") : alert ? t("signIn.wait.codeHead") : t("signIn.wait.linkTitle");
  const linkTitle = code ? t("signIn.wait.linkAlt") : t("signIn.wait.linkTitle");
  if (!code && !showLink && !(alert && view.notOpened)) return null;

  return (
    <div className="sh-help" ref={box}>
      {alert && view.notOpened && (
        <p className="sh-alert" role="alert">
          <Icon name="alert" size={15} />
          {t("signIn.wait.notOpened")}
        </p>
      )}
      {code && (
        <section className="sh-code-section" aria-label={codeTitle}>
          <strong className="sh-card-title">{codeTitle}</strong>
          <span className="sh-card-body">{t.rich("signIn.wait.codeBody", { link: <strong>{code.shown}</strong> })}</span>
          <CodeBoxes value={code.value} />
          <div className="sh-row">
            <Button onClick={() => void copy("code", code.value)}>
              {copied === "code" ? t("signIn.wait.copied") : t("signIn.wait.copyCode")}
            </Button>
            <Button variant="ghost" iconRight="external" onClick={() => void open(code.page)}>
              {t("signIn.wait.openCodePage", { link: code.shown })}
            </Button>
          </div>
        </section>
      )}
      {showLink && link && (
        <section className="sh-card" aria-label={linkTitle}>
          <strong className="sh-card-title">{linkTitle}</strong>
          <span className="sh-card-body">{t("signIn.wait.linkBody")}</span>
          <input className="sh-url mono" readOnly value={link} aria-label={t("signIn.wait.linkTitle")} onFocus={(e) => e.currentTarget.select()} />
          <div className="sh-row">
            <Button onClick={() => void copy("link", link)}>
              {copied === "link" ? t("signIn.wait.copied") : t("signIn.wait.copyLink")}
            </Button>
            <Button variant="ghost" onClick={() => void open(link)}>
              {t("signIn.wait.openAgain")}
            </Button>
          </div>
        </section>
      )}
    </div>
  );
}

/**
 * Microsoft's code, one box per character (as microsoft.com/link asks for it), split in two halves when it has no dash of
 * its own. Selecting or reading it gives the code as one word.
 */
function CodeBoxes({ value }: { value: string }) {
  const chars = [...value.replace(/\s+/g, "")];
  const split = !chars.includes("-") && chars.length >= 8 ? Math.ceil(chars.length / 2) : -1;
  return (
    <div className="sh-code" role="text" aria-label={value}>
      {chars.map((c, i) =>
        c === "-" ? (
          <span key={i} className="sh-code-dash" aria-hidden />
        ) : (
          <span key={i} className="sh-code-wrap" aria-hidden>
            {i === split && <span className="sh-code-dash" />}
            <span className="sh-code-box">{c}</span>
          </span>
        ),
      )}
    </div>
  );
}

/** The waiting dialog for sign-ins started inside the app (account menu, Settings, Friends, Store): one card says Flint is
 * waiting for the browser (and that Microsoft, not Flint, handles the password), or that no browser came up; the code and
 * link follow; Cancel sign-in stops it. */
export function SignInWaitDialog() {
  const t = useT();
  const { status, waiting, reset } = useSignInStatus();
  const cancel = () => {
    void api.cancelSignIn();
    reset();
  };
  const notOpened = status?.opened === false;
  // While the dialog is up, Home's 3D player steps out of view behind it (its head and name tag never show over the dim).
  useEffect(() => {
    document.documentElement.classList.toggle("is-signing-in", waiting);
    return () => document.documentElement.classList.remove("is-signing-in");
  }, [waiting]);
  return (
    <Modal
      open={waiting}
      onClose={cancel}
      title={t("signIn.wait.title")}
      titleIcon={<Icon name="microsoft" size={22} />}
      className="sh-modal"
      width={600}
      footer={
        <div className="sh-foot">
          <span className="sh-foot-note">
            {t("onboarding.account.access.tokens")}
          </span>
          <Button variant="ghost" onClick={cancel}>
            {t("settings.accounts.cancelSignIn")}
          </Button>
        </div>
      }
    >
      <div className="sh-dialog">
        <div className={`sh-card sh-wait ${notOpened ? "is-alert" : ""}`} role="status">
          {notOpened ? <Icon name="alert" size={22} /> : <Spinner size={22} />}
          <span className="sh-wait-text">
            <strong className="sh-card-title">{notOpened ? t("signIn.wait.notOpened") : t("signIn.wait.waitingTitle")}</strong>
            {!notOpened && <span className="sh-card-body">{t("signIn.wait.waitingBody")}</span>}
          </span>
        </div>
        {status && <SignInHelp status={status} alert={false} />}
      </div>
    </Modal>
  );
}
