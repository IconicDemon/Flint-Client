/*
 * Files in the chat, as small presentational pieces over lib/attachments.ts: a picture shown in the chat (loaded only near
 * the screen, its box reserved first), a card for any other file, a file on its way with its progress, the composer's
 * chip, and the lightbox. The logic (checks, codes, progress) lives in lib/ and FriendsProvider, so a new chat design can
 * swap these for its own.
 */
import { memo, useCallback, useEffect, useLayoutEffect, useRef, useState, useSyncExternalStore, type KeyboardEvent, type ReactNode } from "react";
import { createPortal } from "react-dom";
import { api, errorText } from "../../lib/api";
import { attachErrorKey, createUrlCache, imageBox, isInlineImage, kindKey, needsTrustNote, progressOf, type Attachment, type UploadStore } from "../../lib/attachments";
import { bytes } from "../../lib/format";
import { useT } from "../../lib/i18n";
import { errorKey, type PendingFile } from "../../lib/social";
import { Spinner } from "../../ui/controls";
import { Icon, type IconName } from "../../ui/Icon";
import { ToastNotice, useToast, useToastHold } from "../../ui/overlays";

/** The largest a picture shows in the chat (the lightbox shows it whole). */
const PICTURE_MAX = { w: 320, h: 260 };
/** Text files show their start, never more. */
const TEXT_PREVIEW = 4000;

const KIND_ICONS: Record<string, IconName> = { image: "image", video: "play", text: "file", schematic: "cube", resource_pack: "package" };
export const kindIcon = (kind: string): IconName => KIND_ICONS[kind] ?? "file";

// ---------- Pictures: bytes from Flint's cache, as object URLs, the most recent kept ----------

const urls = createUrlCache(48, (url) => URL.revokeObjectURL(url));
const loading = new Map<string, Promise<string>>();

/** The picture's object URL, downloaded into Flint's cache first if needed; one request however many ask at once. */
function pictureUrl(a: Attachment): Promise<string> {
  const have = urls.get(a.id);
  if (have) return Promise.resolve(have);
  let promise = loading.get(a.id);
  if (!promise) {
    promise = api
      .socialAttachmentBytes(a.id)
      .then((buffer) => {
        const url = URL.createObjectURL(new Blob([buffer], { type: a.type }));
        urls.set(a.id, url);
        return url;
      })
      .finally(() => loading.delete(a.id));
    loading.set(a.id, promise);
  }
  return promise;
}

// One observer for every picture in the chat: a picture loads when it comes within a screen of being seen.
const nearCallbacks = new WeakMap<Element, () => void>();
let observer: IntersectionObserver | null = null;
function watchNear(el: Element, onNear: () => void): () => void {
  if (typeof IntersectionObserver === "undefined") {
    onNear();
    return () => {};
  }
  observer ??= new IntersectionObserver(
    (entries) => {
      for (const entry of entries) {
        if (!entry.isIntersecting) continue;
        nearCallbacks.get(entry.target)?.();
        observer?.unobserve(entry.target);
        nearCallbacks.delete(entry.target);
      }
    },
    { rootMargin: "600px 0px" },
  );
  nearCallbacks.set(el, onNear);
  observer.observe(el);
  return () => {
    observer?.unobserve(el);
    nearCallbacks.delete(el);
  };
}

/** Saves a message's file where the player chooses; says where (a toast), or what went wrong. `quiet`: the caller says it
 * itself (the lightbox, in its bar): the saved path comes back, a failure is thrown as its words. */
export function useSaveAttachment() {
  const t = useT();
  const toast = useToast();
  return useCallback(
    (a: Attachment, quiet = false): Promise<string | null> =>
      api.socialAttachmentSave(a.id).then(
        (path) => {
          if (path && !quiet) toast({ tone: "success", title: t("friends.files.saved"), body: path });
          return path;
        },
        (e) => {
          const words = t(attachErrorKey(errorText(e), errorKey));
          if (quiet) throw words;
          toast({ tone: "danger", title: t("friends.errors.title"), body: words });
          return null;
        },
      ),
    [t, toast],
  );
}

// ---------- In a message ----------

type ViewProps = { attachment: Attachment; onOpen: (a: Attachment) => void; onSave: (a: Attachment) => void };

/** A message's file: the picture itself, or a card. */
export const AttachmentView = memo(function AttachmentView({ attachment, onOpen, onSave }: ViewProps) {
  if (attachment.deleted) return <GoneCard />;
  if (isInlineImage(attachment)) return <ChatPicture attachment={attachment} onOpen={onOpen} onSave={onSave} />;
  return <FileCard attachment={attachment} onSave={onSave} />;
});

function GoneCard() {
  const t = useT();
  return (
    <div className="file-card is-gone">
      <span className="file-icon">
        <Icon name="file" size={18} />
      </span>
      <span className="file-text">
        <strong>{t("friends.files.gone")}</strong>
      </span>
    </div>
  );
}

/** A picture, in a box sized before it loads (nothing below it jumps), fetched once it is near the screen. */
function ChatPicture({ attachment, onOpen, onSave }: ViewProps) {
  const t = useT();
  const box = imageBox(attachment.width, attachment.height, PICTURE_MAX);
  const holder = useRef<HTMLButtonElement>(null);
  const [url, setUrl] = useState<string | null>(null);
  const [failed, setFailed] = useState<"gone" | "failed" | null>(null);
  const [shown, setShown] = useState(false);

  useEffect(() => {
    const el = holder.current;
    if (!el) return;
    let live = true;
    const stop = watchNear(el, () => {
      pictureUrl(attachment)
        .then((u) => live && setUrl(u))
        .catch((e) => live && setFailed(errorText(e) === "attachment_not_found" ? "gone" : "failed"));
    });
    return () => {
      live = false;
      stop();
    };
  }, [attachment]);

  if (failed === "gone") return <GoneCard />;
  if (failed) {
    return (
      <div className="file-card is-failed">
        <span className="file-icon">
          <Icon name="image" size={18} />
        </span>
        <span className="file-text">
          <strong>{attachment.name}</strong>
          <span>{t("friends.files.loadFailed")}</span>
        </span>
        <button type="button" className="file-action" onClick={() => onSave(attachment)}>
          {t("friends.files.download")}
        </button>
      </div>
    );
  }
  return (
    <button ref={holder} type="button" className={`chat-picture ${shown ? "is-shown" : ""}`} style={{ width: box.w, height: box.h }} aria-label={t("friends.files.view", { name: attachment.name })} onClick={() => url && onOpen(attachment)}>
      {url && <img src={url} alt={attachment.name} width={box.w} height={box.h} loading="lazy" decoding="async" draggable={false} onLoad={() => setShown(true)} onError={() => setFailed("failed")} />}
    </button>
  );
}

/** Any other file: its kind, name and size, and Download; a text file can show its start; a pack says whom to trust. */
function FileCard({ attachment, onSave }: { attachment: Attachment; onSave: (a: Attachment) => void }) {
  const t = useT();
  const [preview, setPreview] = useState<string | null>(null);
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const text = attachment.kind === "text";
  const togglePreview = () => {
    if (open) return setOpen(false);
    setOpen(true);
    if (preview !== null || busy) return;
    setBusy(true);
    void api
      .socialAttachmentBytes(attachment.id)
      .then((buffer) => setPreview(new TextDecoder().decode(buffer.slice(0, TEXT_PREVIEW * 4)).slice(0, TEXT_PREVIEW)))
      .catch((e) => setPreview(errorText(e) === "attachment_not_found" ? t("friends.files.gone") : t("friends.files.loadFailed")))
      .finally(() => setBusy(false));
  };
  return (
    <div className="file-card">
      <div className="file-row">
        <span className="file-icon">
          <Icon name={kindIcon(attachment.kind)} size={18} />
        </span>
        <span className="file-text">
          <strong title={attachment.name}>{attachment.name}</strong>
          <span>
            {t(kindKey(attachment.kind))} · {bytes(attachment.size)}
          </span>
        </span>
        <button type="button" className="file-action" onClick={() => onSave(attachment)}>
          {t("friends.files.download")}
        </button>
      </div>
      {needsTrustNote(attachment) && <TrustNote />}
      {text && (
        <button type="button" className="file-more" aria-expanded={open} onClick={togglePreview}>
          {open ? t("friends.files.hidePreview") : t("friends.files.preview")}
        </button>
      )}
      {text && open && (busy ? <Spinner size={14} /> : <pre className="file-preview">{preview}</pre>)}
    </div>
  );
}

export function TrustNote() {
  const t = useT();
  return (
    <p className="file-trust">
      <Icon name="alert" size={13} />
      {t("friends.files.trust")}
    </p>
  );
}

/** A file on its way: its card with the upload's progress and Cancel (failed: why, under the message). */
export const PendingFileCard = memo(function PendingFileCard({ file, clientId, uploads, failed, onCancel }: { file: PendingFile; clientId: string; uploads: UploadStore; failed: boolean; onCancel: (clientId: string) => void }) {
  const t = useT();
  const view = useSyncExternalStore(
    useCallback((listener: () => void) => uploads.subscribe(clientId, listener), [uploads, clientId]),
    () => uploads.get(clientId),
  );
  const progress = view ? progressOf(view) : 0;
  const working = !failed && view?.state !== "done";
  return (
    <div className={`file-card is-pending ${failed ? "is-failed" : ""}`}>
      <div className="file-row">
        <span className="file-icon">
          <Icon name={kindIcon(file.kind)} size={18} />
        </span>
        <span className="file-text">
          <strong title={file.name}>{file.name}</strong>
          <span>
            {t(kindKey(file.kind))} · {bytes(file.size)}
          </span>
        </span>
        {working && (
          <button type="button" className="file-action" onClick={() => onCancel(clientId)}>
            {t("common.cancel")}
          </button>
        )}
      </div>
      {working && (
        <div className="file-progress" role="progressbar" aria-label={t("friends.files.uploading")} aria-valuemin={0} aria-valuemax={100} aria-valuenow={Math.round(progress * 100)}>
          <span style={{ transform: `scaleX(${progress})` }} />
        </div>
      )}
    </div>
  );
});

// ---------- The composer's chip ----------

/** The file picked for the next message, before it is sent. */
export function FileChip({ file, onRemove }: { file: PendingFile; onRemove: () => void }) {
  const t = useT();
  return (
    <div className="file-chip">
      <span className="file-icon">
        <Icon name={kindIcon(file.kind)} size={16} />
      </span>
      <span className="file-text">
        <strong title={file.name}>{file.name}</strong>
        <span>
          {t(kindKey(file.kind))} · {bytes(file.size)}
        </span>
      </span>
      <button type="button" className="file-chip-remove" aria-label={t("friends.files.remove")} title={t("friends.files.remove")} onClick={onRemove}>
        <Icon name="x" size={14} />
      </button>
    </div>
  );
}

// ---------- The lightbox ----------

/**
 * A picture shown whole over the window: Esc or a click outside closes it, Tab stays inside it, focus goes back where it
 * was. No sound; its fade and scale are skipped with reduced motion (tokens.css).
 */
export function Lightbox({ attachment, onClose, onSave }: { attachment: Attachment; onClose: () => void; onSave: (a: Attachment, quiet?: boolean) => Promise<string | null> }) {
  const t = useT();
  const dialog = useRef<HTMLDivElement>(null);
  // While it's open the title bar shows no toast; Download answers in the bar itself ("Saved", or what went wrong).
  const host = useToastHold(true);
  const [saved, setSaved] = useState<{ path: string } | { error: string } | null>(null);
  useEffect(() => {
    if (!saved || !("path" in saved)) return;
    const timer = window.setTimeout(() => setSaved(null), 2000);
    return () => window.clearTimeout(timer);
  }, [saved]);
  const save = () =>
    void onSave(attachment, true).then(
      (path) => path && setSaved({ path }),
      (error) => setSaved({ error: String(error) }),
    );
  const [url, setUrl] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    let live = true;
    pictureUrl(attachment)
      .then((u) => live && setUrl(u))
      .catch(() => live && setFailed(true));
    return () => {
      live = false;
    };
  }, [attachment]);

  useLayoutEffect(() => {
    const before = document.activeElement as HTMLElement | null;
    dialog.current?.querySelector<HTMLElement>("[data-autofocus]")?.focus({ preventScroll: true });
    return () => before?.focus?.({ preventScroll: true });
  }, []);

  const onKeyDown = (e: KeyboardEvent) => {
    if (e.key === "Escape") {
      e.stopPropagation();
      onClose();
      return;
    }
    if (e.key !== "Tab") return;
    const focusable = Array.from(dialog.current?.querySelectorAll<HTMLElement>("button:not(:disabled)") ?? []);
    if (focusable.length === 0) return;
    const first = focusable[0];
    const last = focusable[focusable.length - 1];
    if (e.shiftKey && document.activeElement === first) {
      e.preventDefault();
      last.focus();
    } else if (!e.shiftKey && document.activeElement === last) {
      e.preventDefault();
      first.focus();
    }
  };

  return createPortal(
    <div className="lightbox" role="dialog" aria-modal="true" aria-label={attachment.name} ref={dialog} onKeyDown={onKeyDown} onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className="lightbox-bar">
        <span className="lightbox-name">
          <strong>{attachment.name}</strong>
          <span>{bytes(attachment.size)}</span>
        </span>
        {saved && "error" in saved && (
          <span className="lightbox-error" role="alert">
            {saved.error}
          </span>
        )}
        <span className="sr-only" aria-live="polite">
          {saved && "path" in saved ? `${t("friends.files.saved")}: ${saved.path}` : ""}
        </span>
        <button type="button" className={`file-action ${saved && "path" in saved ? "is-saved" : ""}`} title={saved && "path" in saved ? saved.path : undefined} onClick={save}>
          {saved && "path" in saved ? t("friends.files.savedShort") : t("friends.files.download")}
        </button>
        <button type="button" className="lightbox-close" data-autofocus aria-label={t("common.close")} title={t("common.close")} onClick={onClose}>
          <Icon name="x" size={18} />
        </button>
      </div>
      <div className="lightbox-notice">
        <ToastNotice host={host} />
      </div>
      <LightboxBody url={url} failed={failed} attachment={attachment} onClose={onClose} />
    </div>,
    document.body,
  );
}

function LightboxBody({ url, failed, attachment, onClose }: { url: string | null; failed: boolean; attachment: Attachment; onClose: () => void }): ReactNode {
  const t = useT();
  if (failed) return <p className="lightbox-note">{t("friends.files.loadFailed")}</p>;
  if (!url) return <Spinner size={20} />;
  return (
    <img
      className="lightbox-img"
      src={url}
      alt={attachment.name}
      width={attachment.width ?? undefined}
      height={attachment.height ?? undefined}
      decoding="async"
      draggable={false}
      onMouseDown={(e) => e.stopPropagation()}
      onDoubleClick={onClose}
    />
  );
}
