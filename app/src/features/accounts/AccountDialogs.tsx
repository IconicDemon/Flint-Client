import { useEffect, useState } from "react";
import { api, errorText, type Account } from "../../lib/api";
import { headFromSkin } from "../../lib/avatar";
import { useT } from "../../lib/i18n";
import { NAME_MAX, offlineNameProblem } from "../../lib/offlineName";
import { useStore } from "../../lib/store";
import { Button } from "../../ui/controls";
import { Icon } from "../../ui/Icon";
import { Modal, useToast } from "../../ui/overlays";
import { Avatar } from "../onboarding/steps";

/**
 * The preview's head: the default skin Minecraft gives this name (Steve while the name isn't usable yet), read by the
 * backend from the player's own Minecraft install. Before any Minecraft is installed there's no texture to read, and a
 * plain blocky silhouette stands in. The last head stays up while the next one loads, so typing never flickers.
 */
function useDefaultHead(open: boolean, name: string): string | null | undefined {
  const [head, setHead] = useState<string | null | undefined>(undefined);
  useEffect(() => {
    if (!open) return;
    let live = true;
    const timer = window.setTimeout(
      () =>
        void api.offlineSkin(name).then(
          async (skin) => {
            const next = skin.dataUrl ? await headFromSkin(skin.dataUrl, 128) : null;
            if (live) setHead(next);
          },
          () => live && setHead(null),
        ),
      name ? 120 : 0,
    );
    return () => {
      live = false;
      window.clearTimeout(timer);
    };
  }, [open, name]);
  return head;
}

/**
 * Add offline account (Settings → Accounts and the account menu): the name is checked as Minecraft checks one while it is
 * typed, with a live preview card, a counter, and what an offline account can and can't do side by side. Bad characters
 * and a name already used are said at once; a name that is still too short only once the player leaves the box or tries
 * to add it. Add account is enabled as soon as the name is good.
 */
export function OfflineAccountDialog({ open, onClose }: { open: boolean; onClose: () => void }) {
  const t = useT();
  const store = useStore();
  const toast = useToast();
  const [name, setName] = useState("");
  const [touched, setTouched] = useState(false);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  useEffect(() => {
    if (!open) return;
    setName("");
    setTouched(false);
    setFailure(null);
  }, [open]);

  const problem = name ? offlineNameProblem(name, store.accounts.map((a) => a.username)) : null;
  const shown = problem === "length" && !touched ? null : problem;
  const valid = !!name && !problem;
  const head = useDefaultHead(open, valid ? name : "");
  const error =
    failure ??
    (shown === "chars"
      ? t("settings.accounts.offline.invalid")
      : shown === "length"
        ? t("settings.accounts.offline.length")
        : shown === "taken"
          ? t("settings.accounts.offline.exists", { name })
          : null);

  const submit = async () => {
    setTouched(true);
    if (!valid || busy) return;
    setBusy(true);
    try {
      const account = await api.addOfflineAccount(name);
      await store.reloadAccounts();
      toast({ tone: "success", title: t("settings.accounts.offline.added", { name: account.username }) });
      onClose();
    } catch (e) {
      setFailure(errorText(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal
      open={open}
      onClose={onClose}
      title={t("settings.accounts.offline.title")}
      width={540}
      footer={
        <>
          <Button variant="ghost" onClick={onClose}>
            {t("common.cancel")}
          </Button>
          <Button variant="primary" icon="userPlus" loading={busy} disabled={!valid} onClick={() => void submit()}>
            {t("settings.accounts.offline.confirm")}
          </Button>
        </>
      }
    >
      <div className="ac-offline">
        <div className="ac-preview" aria-live="polite">
          <span className={`ac-preview-head ${head === undefined ? "is-loading" : ""}`} aria-hidden>
            {head ? (
              <img src={head} alt="" />
            ) : (
              <svg viewBox="0 0 16 16" width="40" height="40">
                <rect x="4" y="2" width="8" height="8" rx="0.5" />
                <rect x="2" y="11" width="12" height="5" rx="0.5" />
              </svg>
            )}
          </span>
          <span className="ac-preview-text">
            <strong>{valid ? name : t("settings.accounts.offline.placeholder")}</strong>
            <span className="ac-preview-line">
              <span className="badge">{t("settings.accounts.offline.badge")}</span>
              {/* No game files to read the default skins from yet: say when the skin will show, not that it was picked. */}
              <span>{t(head === null ? "settings.accounts.offline.skinLater" : "settings.accounts.offline.skinFromName")}</span>
            </span>
          </span>
        </div>

        <div className={`field ac-field ${error ? "has-error" : valid ? "is-valid" : ""}`}>
          <label htmlFor="ac-offline-name">{t("settings.accounts.offline.label")}</label>
          <div className="field-control">
            <input
              id="ac-offline-name"
              value={name}
              placeholder={t("settings.accounts.offline.placeholder")}
              maxLength={NAME_MAX}
              autoComplete="off"
              spellCheck={false}
              data-autofocus
              aria-invalid={!!error}
              aria-describedby="ac-offline-note"
              onChange={(e) => {
                setName(e.target.value.replace(/\s/g, ""));
                setFailure(null);
              }}
              onBlur={() => name && setTouched(true)}
              onKeyDown={(e) => e.key === "Enter" && void submit()}
            />
            {(error || valid) && <Icon name={error ? "alert" : "circleCheck"} size={17} className="ac-field-mark" />}
          </div>
          <p className="ac-field-meta">
            <span id="ac-offline-note" className={error ? "ac-field-error" : valid ? "ac-field-ok" : "ac-field-hint"} role={error ? "alert" : undefined}>
              {error ? (
                error
              ) : valid ? (
                <>
                  <Icon name="check" size={13} />
                  {t("settings.accounts.offline.looksGood")}
                </>
              ) : (
                t("settings.accounts.offline.hint")
              )}
            </span>
            <span className="ac-count">{t("settings.accounts.offline.count", { count: name.length, max: NAME_MAX })}</span>
          </p>
        </div>

        <div className="ac-compare">
          <section>
            {/* Two plain headings: no icon beside one and a brand mark beside the other (audit P2-13). */}
            <h3>{t("settings.accounts.offline.worksTitle")}</h3>
            <ul>
              <li>{t("settings.accounts.offline.worksSingle")}</li>
              <li>{t("settings.accounts.offline.worksLan")}</li>
              <li>{t("settings.accounts.offline.worksServers")}</li>
            </ul>
          </section>
          <section>
            <h3>{t("settings.accounts.offline.needsTitle")}</h3>
            <ul>
              <li>{t("settings.accounts.offline.needsServers")}</li>
              <li>{t("settings.accounts.offline.needsStore")}</li>
              <li>{t("settings.accounts.offline.needsSkins")}</li>
            </ul>
          </section>
        </div>
      </div>
    </Modal>
  );
}

/**
 * Sign out a Microsoft account, or remove an offline one (Settings → Accounts and the account menu): who it is, what Flint
 * forgets and what stays, and one clear action. A failure is told in a toast; the list reloads either way.
 */
export function RemoveAccountDialog({ account, onClose }: { account: Account | null; onClose: () => void }) {
  const t = useT();
  const store = useStore();
  const toast = useToast();
  const [busy, setBusy] = useState(false);
  // The dialog keeps showing the account while it closes.
  const [held, setHeld] = useState<Account | null>(account);
  useEffect(() => {
    if (account) setHeld(account);
  }, [account]);
  const a = account ?? held;
  const offline = !!a?.offline;

  const remove = async () => {
    if (!a || busy) return;
    setBusy(true);
    try {
      await api.removeAccount(a.uuid);
    } catch (e) {
      toast({ tone: "danger", title: t("settings.accounts.remove.failed"), body: errorText(e) });
    }
    await store.reloadAccounts();
    setBusy(false);
    onClose();
  };

  return (
    <Modal
      open={!!account}
      onClose={() => !busy && onClose()}
      title={offline ? t("settings.accounts.offline.removeTitle", { name: a?.username ?? "" }) : t("settings.accounts.remove.title", { name: a?.username ?? "" })}
      width={480}
      footer={
        <>
          <Button variant="ghost" onClick={onClose} disabled={busy}>
            {t("common.cancel")}
          </Button>
          <Button variant="danger" className="ac-danger" icon={offline ? "trash" : "logout"} loading={busy} onClick={() => void remove()}>
            {offline ? t("settings.accounts.offline.removeConfirm") : t("settings.accounts.remove.confirm")}
          </Button>
        </>
      }
    >
      <div className="ac-remove">
        <Avatar account={a} size={48} />
        <p>{offline ? t("settings.accounts.offline.removeBody") : t("settings.accounts.remove.body")}</p>
      </div>
    </Modal>
  );
}
