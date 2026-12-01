import { useState } from "react";
import { api, errorText, type LogFile } from "../../lib/api";
import { copyText } from "../../lib/clipboard";
import { useT } from "../../lib/i18n";
import { Button, IconButton } from "../../ui/controls";
import { Modal, useToast } from "../../ui/overlays";

/**
 * The Logs tab's "Share a link" button: after a confirm that says the log becomes public and what Flint takes out first,
 * uploads the open log to mclo.gs (logshare.rs) and copies its link, for asking for help on Discord or a forum. Nothing is
 * uploaded without that confirm.
 */
export function ShareLog({ profileId, log }: { profileId: string; log: LogFile | null }) {
  const t = useT();
  const toast = useToast();
  const [asking, setAsking] = useState(false);
  const [busy, setBusy] = useState(false);
  const compressed = !!log?.name.endsWith(".gz");

  const share = async () => {
    if (!log) return;
    setBusy(true);
    try {
      const { url, shortened } = await api.shareLog(profileId, log.folder, log.name);
      setAsking(false);
      let copied = true;
      await copyText(url).catch(() => (copied = false));
      toast({
        tone: "success",
        title: t(copied ? "workspace.logs.share.doneCopied" : "workspace.logs.share.done"),
        body: shortened ? `${url} · ${t("workspace.logs.share.shortened")}` : url,
        action: { label: t("workspace.logs.share.open"), onClick: () => void api.openExternal(url) },
      });
    } catch (e) {
      toast({ tone: "danger", title: t("workspace.logs.share.failed"), body: errorText(e) });
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      <IconButton icon="upload" label={t("workspace.logs.share.button")} size="sm" disabled={!log || compressed} onClick={() => setAsking(true)} />
      <Modal
        open={asking}
        onClose={() => !busy && setAsking(false)}
        title={t("workspace.logs.share.title")}
        width={460}
        footer={
          <>
            <Button variant="ghost" onClick={() => setAsking(false)} disabled={busy}>
              {t("common.cancel")}
            </Button>
            <Button variant="primary" icon="upload" loading={busy} onClick={() => void share()} data-autofocus>
              {t("workspace.logs.share.confirm")}
            </Button>
          </>
        }
      >
        <p>{t("workspace.logs.share.body", { name: log?.name ?? "" })}</p>
        <p className="faint" style={{ marginTop: 10 }}>
          {t("workspace.logs.share.hidden")}
        </p>
      </Modal>
    </>
  );
}
