import { useEffect, useRef, useState } from "react";
import { api, errorText, subscribe } from "../../lib/api";
import { copyText } from "../../lib/clipboard";
import { useT } from "../../lib/i18n";
import { Button } from "../../ui/controls";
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

/** The ways forward while a sign-in waits: the code for another device, and the page's link to copy or open again. A
 * player whose browser never opens is never stuck. */
export function SignInHelp({ status }: { status: SignInStatus }) {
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

  return (
    <div className="signin-help" ref={box}>
      {view.notOpened && (
        <p className="signin-help-alert" role="alert">
          <Icon name="alert" size={15} />
          {t("signIn.wait.notOpened")}
        </p>
      )}
      {code && (
        <section className="signin-help-code" aria-label={t("signIn.wait.codeTitle")}>
          <strong>{t("signIn.wait.codeTitle")}</strong>
          <span className="muted">{t("signIn.wait.codeBody", { link: code.shown })}</span>
          <code className="signin-help-code-value">{code.value}</code>
          <div className="signin-help-row">
            <Button size="sm" icon={copied === "code" ? "check" : "copy"} onClick={() => void copy("code", code.value)}>
              {copied === "code" ? t("signIn.wait.copied") : t("signIn.wait.copyCode")}
            </Button>
            <Button size="sm" variant="ghost" icon="external" onClick={() => void open(code.page)}>
              {t("signIn.wait.openCodePage")}
            </Button>
          </div>
        </section>
      )}
      {link && (
        <section className="signin-help-link" aria-label={t("signIn.wait.linkTitle")}>
          <strong>{t("signIn.wait.linkTitle")}</strong>
          <span className="muted">{t("signIn.wait.linkBody")}</span>
          <input className="signin-help-url mono" readOnly value={link} aria-label={t("signIn.wait.linkTitle")} onFocus={(e) => e.currentTarget.select()} />
          <div className="signin-help-row">
            <Button size="sm" icon={copied === "link" ? "check" : "copy"} onClick={() => void copy("link", link)}>
              {copied === "link" ? t("signIn.wait.copied") : t("signIn.wait.copyLink")}
            </Button>
            <Button size="sm" variant="ghost" icon="refresh" onClick={() => void open(link)}>
              {t("signIn.wait.openAgain")}
            </Button>
          </div>
        </section>
      )}
    </div>
  );
}

/** The waiting dialog for sign-ins started inside the app (account menu, Settings, Friends, Store): it shows while the
 * browser sign-in waits, with Cancel. */
export function SignInWaitDialog() {
  const t = useT();
  const { status, waiting, reset } = useSignInStatus();
  const cancel = () => {
    void api.cancelSignIn();
    reset();
  };
  return (
    <Modal open={waiting} onClose={cancel} title={t("signIn.wait.title")} width={460} footer={<Button onClick={cancel}>{t("common.cancel")}</Button>}>
      {status?.opened !== false && <p className="muted">{t("onboarding.account.browserOpened")}</p>}
      {status && <SignInHelp status={status} />}
    </Modal>
  );
}
