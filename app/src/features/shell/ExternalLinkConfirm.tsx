import { useEffect, useRef, useState } from "react";
import { setExternalConfirm } from "../../lib/externalLinks";
import { useT } from "../../lib/i18n";
import { Button } from "../../ui/controls";
import { Modal } from "../../ui/overlays";

type Ask = { url: string; host: string };

/** "Open external link?": asked once per site (lib/externalLinks.ts remembers a yes); Flint's own sites never ask. */
export function ExternalLinkConfirm() {
  const t = useT();
  const [ask, setAsk] = useState<Ask | null>(null);
  const resolve = useRef<((ok: boolean) => void) | null>(null);

  useEffect(() => {
    setExternalConfirm(
      (url, host) =>
        new Promise<boolean>((done) => {
          resolve.current?.(false);
          resolve.current = done;
          setAsk({ url, host });
        }),
    );
    return () => {
      setExternalConfirm(null);
      resolve.current?.(false);
    };
  }, []);

  const answer = (ok: boolean) => {
    resolve.current?.(ok);
    resolve.current = null;
    setAsk(null);
  };

  return (
    <Modal
      open={ask !== null}
      onClose={() => answer(false)}
      title={t("links.confirm.title")}
      width={460}
      footer={
        <>
          <Button variant="ghost" onClick={() => answer(false)}>
            {t("common.cancel")}
          </Button>
          <Button variant="primary" iconRight="external" data-autofocus onClick={() => answer(true)}>
            {t("links.confirm.open")}
          </Button>
        </>
      }
    >
      <div className="link-confirm">
        <p>{t("links.confirm.body", { host: ask?.host ?? "" })}</p>
        <p className="link-confirm-url" title={ask?.url}>
          {ask?.url}
        </p>
        <p className="faint">{t("links.confirm.remember")}</p>
      </div>
    </Modal>
  );
}
