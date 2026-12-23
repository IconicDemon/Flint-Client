import { shownProfiles } from "../../lib/skinProfiles";
import { memo, useCallback, useEffect, useMemo, useRef, useState } from "react";
import { IdleAnimation, SkinViewer, WalkingAnimation, type PlayerObject } from "skinview3d";
import { api, errorText, isOffline, type SkinProfile } from "../../lib/api";
import type { ShownCape } from "../../lib/capeSource";
import { createCapeDriver, type CapeDriver } from "../../lib/capeTexture";
import { useDisplayedCape } from "../../lib/displayedCape";
import { useSharpCape } from "../store/storeCape";
import { bytes } from "../../lib/format";
import { useT, type Translate } from "../../lib/i18n";
import { approach, createRenderLoop, motionWanted, pacedDelay, smoothstep, type Next } from "../../lib/renderLoop";
import { useSettings } from "../../lib/settings";
import { sound } from "../../lib/sound";
import { useStore } from "../../lib/store";
import { applyTrueColor } from "../../lib/trueColor";
import { onWindowFocus } from "../../lib/windowFocus";
import { Badge, Button, EmptyState, IconButton, Segmented, Spinner } from "../../ui/controls";
import { Icon } from "../../ui/Icon";
import { Dropdown, Modal, useToast } from "../../ui/overlays";
import { Avatar } from "../onboarding/steps";
import type { Navigate } from "../shell/Shell";
import { PageHeader } from "./PageHeader";

type Variant = "classic" | "slim";
type Pending = { dataUrl: string; base64: string; name: string; legacy: boolean; detected: Variant | null };
type Pose = "idle" | "walk" | "still";

const ZOOM = { min: 0.45, max: 1.3, step: 0.12, initial: 0.62 };
const YAW = 0.42;
const TURN_MS = 420;
/**
 * The preview renders only when something changes. Ambient motion (the Idle/Walk pose) plays at
 * this rate while the user is around, and eases back to rest over SETTLE_S once the window loses
 * focus or after DEEP_IDLE_MS without input; then nothing renders until the next input.
 */
const AMBIENT_FPS = 30;
const SETTLE_S = 0.6;
/** The pose ambient motion rests in: IdleAnimation's centre (arms slightly out, cape at its default tilt). */
const REST = { arm: Math.PI * 0.02, cape: Math.PI * 0.06 };

/** Blends the joints Idle and Walk animate toward REST: `s` = 1 keeps the animated pose, 0 is rest. */
function blendToRest(player: PlayerObject, s: number) {
  if (s >= 1) return;
  const { head, leftArm, rightArm, leftLeg, rightLeg } = player.skin;
  head.rotation.x *= s;
  head.rotation.y *= s;
  leftArm.rotation.x *= s;
  rightArm.rotation.x *= s;
  leftLeg.rotation.x *= s;
  rightLeg.rotation.x *= s;
  leftArm.rotation.z = REST.arm + (leftArm.rotation.z - REST.arm) * s;
  rightArm.rotation.z = -REST.arm + (rightArm.rotation.z + REST.arm) * s;
  player.cape.rotation.x = REST.cape + (player.cape.rotation.x - REST.cape) * s;
}

/** Decodes each skin/cape image once per page visit, so hovering capes back and forth doesn't re-decode them. */
function decodeImage(cache: Map<string, Promise<HTMLImageElement>>, url: string): Promise<HTMLImageElement> {
  let image = cache.get(url);
  if (!image) {
    image = new Promise<HTMLImageElement>((resolve, reject) => {
      const img = new Image();
      // Same as skinview3d's own loader, so remote textures can still be uploaded to WebGL.
      img.crossOrigin = "anonymous";
      img.onload = () => resolve(img);
      img.onerror = reject;
      img.src = url;
    });
    cache.set(url, image);
    image.catch(() => cache.delete(url));
    if (cache.size > 32) cache.delete(cache.keys().next().value!);
  }
  return image;
}

/** Slim skins leave the outer 2px column of each arm's back face transparent. */
function detectVariant(img: HTMLImageElement): Variant | null {
  if (img.height !== 64) return null;
  const c = document.createElement("canvas");
  c.width = 64;
  c.height = 64;
  const g = c.getContext("2d", { willReadFrequently: true });
  if (!g) return null;
  g.drawImage(img, 0, 0);
  const strip = g.getImageData(54, 20, 2, 12).data;
  for (let i = 3; i < strip.length; i += 4) if (strip[i] !== 0) return "classic";
  return "slim";
}

/** Mojang's limit for an uploaded skin file. */
const MAX_SKIN_BYTES = 64 * 1024;

function readPng(file: File, t: Translate): Promise<Pending> {
  return new Promise((resolve, reject) => {
    if (file.type && file.type !== "image/png") return reject(new Error(t("skins.file.notPng", { name: file.name })));
    if (file.size > MAX_SKIN_BYTES) return reject(new Error(t("skins.file.tooLarge", { name: file.name, size: bytes(file.size), limit: bytes(MAX_SKIN_BYTES) })));
    const reader = new FileReader();
    reader.onerror = () => reject(new Error(t("skins.file.unreadable")));
    reader.onload = () => {
      const dataUrl = String(reader.result);
      const img = new Image();
      img.onload = () => {
        const ok = img.width === 64 && (img.height === 64 || img.height === 32);
        if (!ok) return reject(new Error(t("skins.file.wrongSize", { width: img.width, height: img.height })));
        resolve({ dataUrl, base64: dataUrl.split(",")[1] ?? "", name: file.name, legacy: img.height === 32, detected: detectVariant(img) });
      };
      img.onerror = () => reject(new Error(t("skins.file.invalid")));
      img.src = dataUrl;
    };
    reader.readAsDataURL(file);
  });
}

export default function SkinsPageClassic({ navigate }: { navigate: Navigate }) {
  const t = useT();
  const store = useStore();
  const toast = useToast();
  const { motionOk } = useSettings();
  const account = store.activeAccount;
  const current = account ? store.skins[account.uuid] : undefined;
  const [profile, setProfile] = useState<SkinProfile | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  /** The capes list needs the saved sign-in, which this run hasn't read yet. */
  const [locked, setLocked] = useState(false);
  const [pending, setPending] = useState<Pending | null>(null);
  const [variant, setVariant] = useState<Variant>("classic");
  const [fileError, setFileError] = useState<string | null>(null);
  const [uploadError, setUploadError] = useState<string | null>(null);
  const [confirming, setConfirming] = useState(false);
  const [resetting, setResetting] = useState(false);
  const [busy, setBusy] = useState<string | null>(null);
  const [dragging, setDragging] = useState(false);
  /** undefined = not previewing; null = previewing "no cape". */
  const [capePreview, setCapePreview] = useState<string | null | undefined>(undefined);
  const fileInput = useRef<HTMLInputElement>(null);
  const previewOnly = isOffline(account);
  const accountVariant: Variant = profile?.variant ?? current?.model ?? "classic";
  // Keyed on the account's identity, not the object: every reloadAccounts() (including the one after
  // each skin or cape change below) hands out new account objects, which used to clear the profile
  // and fetch it from Minecraft again.
  const accountUuid = account?.uuid ?? null;
  const accountQa = isOffline(account);
  const profileRequest = useRef(0);
  /** The account the page shows now, for answers that come back after a switch (they belong to the account they began on). */
  const shownAccount = useRef(accountUuid);
  shownAccount.current = accountUuid;
  // The Flint Store cape the account wears, else its Minecraft cape (fresher here once its capes list loaded: the cached skin
  // can lag a cape change), else none. Right after an account switch the list is still the previous account's: not used.
  const ownProfile = profile && account && profile.name.toLowerCase() === account.username.toLowerCase() ? profile : null;
  const activeCapeUrl = ownProfile ? (ownProfile.capes.find((c) => c.active)?.dataUrl ?? null) : undefined;
  const displayedCape = useDisplayedCape(accountUuid, { minecraftCape: activeCapeUrl });
  /** A Minecraft cape hovered in the list is previewed as it is; otherwise the cape shown everywhere. */
  const shownCape = useMemo<ShownCape<ImageBitmap>>(() => (capePreview === undefined ? displayedCape : capePreview ? { source: "minecraft", url: capePreview } : { source: "none" }), [capePreview, displayedCape]);

  /** Opening the page never asks macOS for the saved sign-in; "Show my capes" (interactive) may. */
  const loadProfile = useCallback(
    async (interactive: boolean) => {
      const request = ++profileRequest.current;
      if (!accountUuid || accountQa) return setProfile(null);
      setLoadError(null);
      setLocked(false);
      if (interactive) setProfile(null);
      try {
        const result = await api.skinProfile(accountUuid, interactive);
        // A newer request (another account, or Retry) owns the panel now.
        if (request !== profileRequest.current) return;
        if ("locked" in result) setLocked(true);
        else {
          shownProfiles.set(accountUuid, result);
          setProfile(result);
        }
      } catch (e) {
        if (request === profileRequest.current) setLoadError(errorText(e));
      }
    },
    [accountUuid, accountQa],
  );

  useEffect(() => {
    setPending(null);
    setProfile((accountUuid && !accountQa && shownProfiles.get(accountUuid)) || null);
    setFileError(null);
    // A change still out for the previous account no longer holds this one's buttons.
    setBusy(null);
    setUploadError(null);
    setConfirming(false);
    setResetting(false);
    void loadProfile(false);
  }, [loadProfile]);

  useEffect(() => {
    if (!pending) setVariant(accountVariant);
  }, [accountVariant, pending]);

  const choose = async (file?: File | null) => {
    if (!file) return;
    setFileError(null);
    try {
      const next = await readPng(file, t);
      setPending(next);
      setVariant(next.detected ?? accountVariant);
    } catch (e) {
      setFileError(errorText(e));
    }
  };

  const drop = {
    onDragOver: (e: React.DragEvent) => {
      e.preventDefault();
      setDragging(true);
    },
    onDragLeave: (e: React.DragEvent) => {
      if (!e.currentTarget.contains(e.relatedTarget as Node | null)) setDragging(false);
    },
    onDrop: (e: React.DragEvent) => {
      e.preventDefault();
      setDragging(false);
      void choose(e.dataTransfer.files[0]);
    },
  };

  /**
   * A change's answer, for the account it was made on (`uuid`). When the active account changed while it was out, the
   * answer is that other account's: its skin cache is refreshed, but the panel (now the new account's) is left alone.
   */
  const after = async (uuid: string, result: SkinProfile, title: string) => {
    const still = () => shownAccount.current === uuid;
    if (still()) {
      profileRequest.current++; // this answer is newer than any load still in flight
      setProfile(result);
    }
    shownProfiles.set(uuid, result);
    await store.refreshSkin(uuid).catch(() => null);
    await store.reloadAccounts().catch(() => null);
    if (!still()) return;
    sound.play("success");
    toast({ tone: "success", title });
  };

  const upload = async () => {
    if (!account || !pending) return;
    const uuid = account.uuid;
    setBusy("upload");
    setUploadError(null);
    try {
      const result = await api.skinUpload(uuid, pending.base64, variant);
      if (shownAccount.current === uuid) {
        setPending(null);
        setConfirming(false);
      }
      await after(uuid, result, t("skins.toast.updated"));
    } catch (e) {
      if (shownAccount.current === uuid) setUploadError(errorText(e));
    } finally {
      if (shownAccount.current === uuid) setBusy(null);
    }
  };

  const reset = async () => {
    if (!account) return;
    const uuid = account.uuid;
    setBusy("reset");
    try {
      const result = await api.skinReset(uuid);
      if (shownAccount.current === uuid) setResetting(false);
      await after(uuid, result, t("skins.toast.reset"));
    } catch (e) {
      if (shownAccount.current === uuid) toast({ tone: "danger", title: t("skins.toast.resetFailed"), body: errorText(e) });
    } finally {
      if (shownAccount.current === uuid) setBusy(null);
    }
  };

  const setCape = async (id: string | null) => {
    if (!account) return;
    const uuid = account.uuid;
    setBusy(`cape:${id ?? "none"}`);
    try {
      await after(uuid, await api.capeSet(uuid, id), id ? t("skins.toast.capeEquipped") : t("skins.toast.capeHidden"));
    } catch (e) {
      if (shownAccount.current === uuid) toast({ tone: "danger", title: t("skins.toast.capeFailed"), body: errorText(e) });
    } finally {
      if (shownAccount.current === uuid) setBusy(null);
    }
  };

  if (!account) {
    return (
      <div className="page-body">
        <PageHeader title={t("skins.page.title")} subtitle={t("skins.page.subtitleSignedOut")} />
        <EmptyState
          icon="shirt"
          title={t("skins.signIn.title")}
          body={t("skins.signIn.body")}
          action={
            <Button variant="primary" onClick={() => navigate("settings", "accounts")}>
              {t("skins.signIn.manageAccounts")}
            </Button>
          }
        />
      </div>
    );
  }

  const shownSkin = pending?.dataUrl ?? current?.dataUrl ?? null;
  const activeCape = profile?.capes.find((c) => c.active) ?? null;
  const shownVariant = pending ? variant : accountVariant;
  const previewCape = (url: string | null) => ({
    onPointerEnter: () => setCapePreview(url),
    onPointerLeave: () => setCapePreview(undefined),
    onFocus: () => setCapePreview(url),
    onBlur: () => setCapePreview(undefined),
  });

  return (
    <div className="page-body skins-page">
      <PageHeader
        title={t("skins.page.title")}
        subtitle={t("skins.page.subtitle")}
        actions={
          store.accounts.length > 1 && (
            <Dropdown
              label={t("skins.account.label")}
              value={account.uuid}
              onChange={(uuid) => void store.switchAccount(uuid)}
              options={store.accounts.map((a) => ({ value: a.uuid, label: a.username, hint: a.qa ? t("skins.account.testHint") : undefined }))}
            />
          )
        }
      />

      <div className="skins-layout">
        <section className={`skins-stage ${dragging ? "is-drop" : ""}`} {...drop}>
          {pending && <span className="skins-preview-tag">{t("skins.stage.previewTag")}</span>}
          <SkinViewport
            skin={shownSkin}
            cape={shownCape}
            uuid={accountUuid}
            model={shownVariant}
            animate={motionOk}
            showBack={capePreview !== undefined && !!capePreview}
            label={t("skins.stage.viewerLabel", { name: account.username })}
          />
          {!shownSkin && !dragging && (
            <div className="skins-drop is-hint">
              <Icon name="shirt" size={26} />
              {current === undefined ? t("skins.stage.loading") : t("skins.stage.noSkin")}
              <span className="faint">{t("skins.stage.dropHint")}</span>
            </div>
          )}
          {dragging && (
            <div className="skins-drop">
              <Icon name="upload" size={26} />
              {t("skins.stage.dropping")}
            </div>
          )}
        </section>

        <aside className="skins-panel">
          <div className="skins-card skins-who">
            <Avatar account={account} size={40} />
            <span>
              <strong>{account.username}</strong>
              {/* The edition's name, which Mojang doesn't translate. */}
              <span className="faint">{previewOnly ? t("skins.who.localTest") : "Minecraft: Java Edition"}</span>
            </span>
            {previewOnly ? (
              <Badge tone="warning">{t("skins.who.previewOnly")}</Badge>
            ) : (
              <Badge>{accountVariant === "slim" ? t("skins.who.slimArms") : t("skins.who.classicArms")}</Badge>
            )}
            {loadError && (
              <p className="skins-error" role="alert">
                <Icon name="alert" size={14} /> {loadError}
                <button type="button" onClick={() => void loadProfile(true)}>
                  {t("common.retry")}
                </button>
              </p>
            )}
          </div>

          <div className="skins-card">
            <h2 className="skins-h">{pending ? t("skins.change.previewTitle") : t("skins.change.title")}</h2>
            {pending ? (
              <>
                <div className="skins-file">
                  <img src={pending.dataUrl} alt="" />
                  <span>
                    <strong title={pending.name}>{pending.name}</strong>
                    <span className="faint">{pending.legacy ? t("skins.change.legacySkin") : t("skins.change.modernSkin")}</span>
                  </span>
                </div>
                <span className="skins-label">{t("skins.change.armStyle")}</span>
                <Segmented
                  label={t("skins.change.armStyle")}
                  value={variant}
                  onChange={setVariant}
                  options={[
                    { value: "classic", label: t("skins.change.classic") },
                    { value: "slim", label: t("skins.change.slim") },
                  ]}
                />
                <p className="faint skins-note">
                  {pending.detected === "slim"
                    ? t("skins.change.detectedSlim")
                    : pending.detected === "classic"
                      ? t("skins.change.detectedClassic")
                      : t("skins.change.legacyNote")}
                </p>
                <div className="skins-actions">
                  <Button variant="ghost" onClick={() => setPending(null)}>
                    {t("common.cancel")}
                  </Button>
                  <Button
                    variant="primary"
                    icon="upload"
                    disabled={previewOnly}
                    onClick={() => {
                      setUploadError(null);
                      setConfirming(true);
                    }}
                  >
                    {t("skins.change.apply")}
                  </Button>
                </div>
                {previewOnly && <p className="faint skins-note">{account?.offline ? t("skins.change.offlineNote") : t("skins.change.testNote")}</p>}
              </>
            ) : (
              <>
                <div className={`skins-upload ${dragging ? "is-over" : ""}`} {...drop}>
                  <span className="skins-upload-icon" aria-hidden>
                    <Icon name="shirt" size={22} />
                  </span>
                  <span className="skins-upload-text">
                    <strong>{t("skins.upload.title")}</strong>
                    <span className="faint">{t("skins.upload.formats", { limit: bytes(MAX_SKIN_BYTES) })}</span>
                  </span>
                  <Button variant="primary" icon="upload" className="skins-upload-btn" onClick={() => fileInput.current?.click()}>
                    {t("skins.upload.choose")}
                  </Button>
                  <span className="skins-upload-hint">{t("skins.upload.hint")}</span>
                </div>
                {fileError && (
                  <p className="skins-error" role="alert">
                    <Icon name="alert" size={14} /> {fileError}
                  </p>
                )}
                {!previewOnly && (
                  <button type="button" className="skins-link" onClick={() => setResetting(true)}>
                    <Icon name="undo" size={14} /> {t("skins.upload.reset")}
                  </button>
                )}
              </>
            )}
            <input
              ref={fileInput}
              type="file"
              accept="image/png"
              hidden
              onChange={(e) => {
                void choose(e.target.files?.[0]);
                e.target.value = "";
              }}
            />
          </div>

          {!previewOnly && (
            <div className="skins-card">
              <h2 className="skins-h">
                {t("skins.capes.title")}
                {profile && profile.capes.length > 0 && <span className="faint"> · {t("skins.capes.owned", { count: profile.capes.length })}</span>}
              </h2>
              {locked && !profile ? (
                <>
                  <p className="faint skins-note">{t("skins.capes.locked")}</p>
                  <Button size="sm" onClick={() => void loadProfile(true)}>
                    {t("skins.capes.show")}
                  </Button>
                </>
              ) : !profile && !loadError ? (
                <Spinner />
              ) : profile && profile.capes.length === 0 ? (
                <p className="faint skins-note">{t("skins.capes.empty")}</p>
              ) : profile ? (
                <>
                  <div className="cape-grid" role="radiogroup" aria-label={t("skins.capes.groupLabel")}>
                    <button
                      type="button"
                      role="radio"
                      aria-checked={!activeCape}
                      className={`cape-tile ${!activeCape ? "is-active" : ""}`}
                      disabled={!!busy}
                      onClick={() => activeCape && void setCape(null)}
                      {...previewCape(null)}
                    >
                      <span className="cape-none">
                        <Icon name="x" size={16} />
                      </span>
                      <span>{t("skins.capes.none")}</span>
                    </button>
                    {profile.capes.map((c) => (
                      <button
                        key={c.id}
                        type="button"
                        role="radio"
                        aria-checked={c.active}
                        className={`cape-tile ${c.active ? "is-active" : ""}`}
                        disabled={!!busy}
                        title={c.alias}
                        onClick={() => !c.active && void setCape(c.id)}
                        {...previewCape(c.dataUrl)}
                      >
                        {busy === `cape:${c.id}` ? (
                          <span className="cape-none">
                            <Spinner size={14} />
                          </span>
                        ) : (
                          <span className="cape-art" style={c.dataUrl ? { backgroundImage: `url(${c.dataUrl})` } : undefined} />
                        )}
                        <span>{c.alias}</span>
                      </button>
                    ))}
                  </div>
                  <p className="faint skins-note">{t("skins.capes.hint")}</p>
                  {displayedCape.source === "flint" && !displayedCape.pending && <p className="faint skins-note">{t("skins.capes.flintWorn")}</p>}
                </>
              ) : null}
            </div>
          )}
        </aside>
      </div>

      <Modal
        open={confirming}
        onClose={() => busy !== "upload" && setConfirming(false)}
        title={t("skins.apply.title")}
        width={440}
        footer={
          <>
            <Button variant="ghost" onClick={() => setConfirming(false)} disabled={busy === "upload"}>
              {t("common.cancel")}
            </Button>
            <Button variant="primary" loading={busy === "upload"} onClick={() => void upload()}>
              {uploadError ? t("common.tryAgain") : t("skins.apply.confirm", { name: account.username })}
            </Button>
          </>
        }
      >
        <p className="muted modal-copy">
          {t.rich(variant === "slim" ? "skins.apply.bodySlim" : "skins.apply.bodyClassic", { file: <strong>{pending?.name}</strong> })}
        </p>
        {uploadError && (
          <p className="install-warn" role="alert">
            <Icon name="alert" size={15} />
            {uploadError}
          </p>
        )}
      </Modal>

      <Modal
        open={resetting}
        onClose={() => busy !== "reset" && setResetting(false)}
        title={t("skins.reset.title")}
        width={440}
        footer={
          <>
            <Button variant="ghost" onClick={() => setResetting(false)} disabled={busy === "reset"}>
              {t("common.cancel")}
            </Button>
            <Button variant="danger" loading={busy === "reset"} onClick={() => void reset()}>
              {t("skins.reset.confirm")}
            </Button>
          </>
        }
      >
        <p className="muted modal-copy">{t("skins.reset.body")}</p>
      </Modal>
    </div>
  );
}

/** How the React side drives the viewer's render loop (inert until the viewer exists). */
type Stage = {
  /** Something visible changed (camera, size): render it. */
  request(): void;
  /** New content or a pose change: render it and let ambient motion play again. */
  wake(): void;
  /** Turns the character to `yaw`, eased when `smooth`. */
  turnTo(yaw: number, smooth: boolean): void;
};
const INERT_STAGE: Stage = { request() {}, wake() {}, turnTo() {} };

/**
 * The page's 3D view outlives a visit by five minutes on Windows (Chromium), so opening Skins again reuses its WebGL context and
 * compiled shaders instead of building them again (measured 70-120 ms of a blocked frame on every visit). WebKit (macOS,
 * Linux) allows only a few contexts at once and Home's character needs one: there it's given back as the page closes.
 */
const KEEP_VIEWER_MS = 5 * 60_000;
let parked: { viewer: SkinViewer; canvas: HTMLCanvasElement; timer: number } | null = null;
const keepsViewer = () => document.documentElement.dataset.platform === "windows";

function freeViewer(viewer: SkinViewer, canvas: HTMLCanvasElement) {
  viewer.renderer.forceContextLoss();
  viewer.dispose();
  canvas.remove();
}

/** The kept view when there is one (reset to how a new one starts), else a new one; null when WebGL is unavailable. */
function takeViewer(el: HTMLElement): { viewer: SkinViewer; canvas: HTMLCanvasElement } | null {
  const kept = parked;
  parked = null;
  if (kept) {
    window.clearTimeout(kept.timer);
    if (!kept.viewer.disposed) {
      el.appendChild(kept.canvas);
      kept.viewer.setSize(el.clientWidth || 480, el.clientHeight || 600);
      kept.viewer.resetCameraPose();
      kept.viewer.zoom = ZOOM.initial;
      kept.viewer.playerWrapper.rotation.y = YAW;
      kept.viewer.animation = null;
      return kept;
    }
  }
  const canvas = document.createElement("canvas");
  el.appendChild(canvas);
  try {
    const viewer = new SkinViewer({
      canvas,
      width: el.clientWidth || 480,
      height: el.clientHeight || 600,
      enableControls: true,
      // Rendering is driven by the page's loop, never by skinview3d's own every-frame loop.
      renderPaused: true,
      // The screen's full pixel density (up to 3x): drawn on demand only, and a lower ratio left the skin soft on 2x screens.
      pixelRatio: Math.min(window.devicePixelRatio || 1, 3),
    });
    viewer.fov = 30;
    viewer.zoom = ZOOM.initial;
    applyTrueColor(viewer);
    viewer.controls.enablePan = false;
    viewer.controls.minDistance = 20;
    viewer.controls.maxDistance = 120;
    viewer.playerWrapper.rotation.y = YAW;
    return { viewer, canvas };
  } catch {
    canvas.remove();
    return null;
  }
}

/** The page closed: its view is kept for the next visit (Windows), or given back now. */
function releaseViewer(viewer: SkinViewer, canvas: HTMLCanvasElement) {
  if (!keepsViewer() || viewer.disposed) return freeViewer(viewer, canvas);
  if (parked) {
    window.clearTimeout(parked.timer);
    freeViewer(parked.viewer, parked.canvas);
  }
  canvas.remove();
  const timer = window.setTimeout(() => {
    if (parked?.viewer !== viewer) return;
    parked = null;
    freeViewer(viewer, canvas);
  }, KEEP_VIEWER_MS);
  parked = { viewer, canvas, timer };
}

const SkinViewport = memo(function SkinViewport({ skin, cape: given, uuid, model, animate, showBack, label }: { skin: string | null; cape: ShownCape<ImageBitmap>; uuid: string | null; model: Variant; animate: boolean; showBack: boolean; label: string }) {
  const t = useT();
  const host = useRef<HTMLDivElement>(null);
  const viewerRef = useRef<SkinViewer | null>(null);
  const stage = useRef<Stage>(INERT_STAGE);
  const capeDriver = useRef<CapeDriver | null>(null);
  const images = useRef(new Map<string, Promise<HTMLImageElement>>());
  /** The skin texture currently in the viewer, so an arm-style change doesn't reload it. */
  const loadedSkin = useRef<{ viewer: SkinViewer; url: string } | null>(null);
  const yaw = useRef(YAW);
  const [failed, setFailed] = useState(false);
  const [pose, setPose] = useState<Pose>("idle");
  // Bug 8 (1.0.9): an HD cape's full set while the viewer draws it past one device pixel per texel of its 16 px copy (zoomed in).
  const [sharpWanted, setSharpWanted] = useState(false);
  const cape = useSharpCape(uuid, given, sharpWanted);

  useEffect(() => {
    const el = host.current;
    if (!el) return;
    const taken = takeViewer(el);
    if (!taken) {
      setFailed(true);
      return;
    }
    const { viewer, canvas } = taken;
    viewerRef.current = viewer;

    const player = viewer.playerObject;
    let focused = document.hasFocus();
    let visible = !document.hidden;
    let inputAt = performance.now();
    /** Strength of the ambient pose: 1 playing, 0 at rest. Eased so motion never starts or stops abruptly. */
    let amp = 0;
    let dragging = false;
    let inStep = false;
    let tween: { from: number; to: number; start: number } | null = null;
    const wanted = (now: number) => motionWanted({ enabled: !!viewer.animation, visible, focused, now, inputAt });

    const step = (now: number, dt: number): Next => {
      if (tween) {
        const progress = Math.min(1, Math.max(0, (now - tween.start) / TURN_MS));
        viewer.playerWrapper.rotation.y = tween.from + (tween.to - tween.from) * (1 - Math.pow(1 - progress, 3));
        if (progress >= 1) tween = null;
      }
      const animation = viewer.animation;
      const want = wanted(now);
      if (animation) {
        amp = approach(amp, want ? 1 : 0, dt, SETTLE_S);
        if (amp > 0) animation.update(player, dt);
        blendToRest(player, smoothstep(amp));
      }
      try {
        // update() reports camera moves made outside the controls (zoom buttons, reset view) as
        // `change`; this frame draws them, so that event mustn't queue another one.
        inStep = true;
        viewer.controls.update();
      } finally {
        inStep = false;
      }
      viewer.render();
      // Turning and dragging follow the display; ambient motion sleeps between its frames.
      if (tween || dragging) return 0;
      if (animation && (want || amp > 0)) return pacedDelay(now, performance.now(), AMBIENT_FPS);
      return null;
    };
    const loop = createRenderLoop(step);
    // The cape (an animated one draws its frames at their own timings; each asks for one render).
    capeDriver.current = createCapeDriver(viewer, () => loop.request(), setSharpWanted);

    /** Any input resets the deep-idle clock and restarts ambient motion if it had come to rest. */
    const onInput = () => {
      inputAt = performance.now();
      if (!loop.running && wanted(inputAt)) loop.request();
    };
    /** A click or key press only reaches the focused window, so it also repairs a missed focus event. */
    const onActivate = () => {
      focused = true;
      onInput();
    };
    const setFocused = (next: boolean) => {
      focused = next;
      if (next) return onInput();
      // A drag cut short by switching apps may never see its pointerup; don't keep rendering for it.
      // Otherwise nothing to do: a running loop eases to rest and stops by itself.
      dragging = false;
    };
    const onBlur = () => setFocused(false);
    const onFocus = () => setFocused(true);
    const onVisibility = () => {
      visible = !document.hidden;
      if (!visible) return loop.halt();
      inputAt = performance.now();
      loop.request();
    };
    const onChange = () => {
      if (!inStep) loop.request();
    };
    const onDragStart = () => {
      dragging = true;
      onInput();
      loop.request();
    };
    const onDragEnd = () => (dragging = false);
    const onRestored = () => loop.request();
    const resize = new ResizeObserver(([entry]) => {
      const width = Math.max(1, Math.round(entry.contentRect.width));
      const height = Math.max(1, Math.round(entry.contentRect.height));
      // The window's zoom (it follows the window's size) and a move to another monitor change the pixel density: follow it.
      const ratio = Math.min(window.devicePixelRatio || 1, 3);
      if (viewer.pixelRatio !== ratio) viewer.pixelRatio = ratio;
      viewer.setSize(width, height);
      // Resizing clears the canvas; draw again before this frame is painted.
      viewer.render();
    });
    resize.observe(el);
    viewer.controls.addEventListener("change", onChange);
    viewer.controls.addEventListener("start", onDragStart);
    viewer.controls.addEventListener("end", onDragEnd);
    canvas.addEventListener("webglcontextrestored", onRestored);
    window.addEventListener("pointermove", onInput, { passive: true });
    window.addEventListener("pointerdown", onActivate, { passive: true });
    window.addEventListener("wheel", onInput, { passive: true });
    window.addEventListener("keydown", onActivate);
    window.addEventListener("blur", onBlur);
    window.addEventListener("focus", onFocus);
    document.addEventListener("visibilitychange", onVisibility);
    // Native focus events are reliable when another app comes to the front (and when minimized).
    const offFocus = onWindowFocus(setFocused);

    loadedSkin.current = null;
    stage.current = {
      request: () => loop.request(),
      wake: () => {
        inputAt = performance.now();
        loop.request();
      },
      turnTo: (to, smooth) => {
        const from = viewer.playerWrapper.rotation.y;
        if (!smooth || Math.abs(to - from) < 1e-4) {
          tween = null;
          viewer.playerWrapper.rotation.y = to;
        } else tween = { from, to, start: performance.now() };
        loop.request();
      },
    };
    loop.request();

    return () => {
      stage.current = INERT_STAGE;
      capeDriver.current?.dispose();
      capeDriver.current = null;
      loop.dispose();
      offFocus();
      viewer.controls.removeEventListener("change", onChange);
      viewer.controls.removeEventListener("start", onDragStart);
      viewer.controls.removeEventListener("end", onDragEnd);
      canvas.removeEventListener("webglcontextrestored", onRestored);
      window.removeEventListener("pointermove", onInput);
      window.removeEventListener("pointerdown", onActivate);
      window.removeEventListener("wheel", onInput);
      window.removeEventListener("keydown", onActivate);
      window.removeEventListener("blur", onBlur);
      window.removeEventListener("focus", onFocus);
      document.removeEventListener("visibilitychange", onVisibility);
      resize.disconnect();
      releaseViewer(viewer, canvas);
      viewerRef.current = null;
    };
  }, []);

  // Textures change only when the skin or cape does; stale loads (a cape hovered past) are dropped.
  useEffect(() => {
    const viewer = viewerRef.current;
    if (!viewer) return;
    const modelType = model === "slim" ? "slim" : "default";
    if (!skin) {
      loadedSkin.current = null;
      viewer.loadSkin(null);
      stage.current.wake();
      return;
    }
    if (loadedSkin.current?.viewer === viewer && loadedSkin.current.url === skin) {
      viewer.playerObject.skin.modelType = modelType;
      stage.current.wake();
      return;
    }
    let stale = false;
    decodeImage(images.current, skin).then(
      (img) => {
        if (stale || viewer.disposed) return;
        viewer.loadSkin(img, { model: modelType });
        loadedSkin.current = { viewer, url: skin };
        stage.current.wake();
      },
      () => {},
    );
    return () => {
      stale = true;
    };
  }, [skin, model, failed]);

  useEffect(() => {
    capeDriver.current?.show(cape);
    stage.current.wake();
  }, [cape, failed]);

  // An animated cape plays while motion is on (the page's viewer exists only while it is open).
  useEffect(() => {
    capeDriver.current?.setPlaying(animate);
  }, [animate, failed]);

  useEffect(() => {
    const viewer = viewerRef.current;
    if (!viewer) return;
    const effective = animate ? pose : "still";
    viewer.animation = effective === "walk" ? new WalkingAnimation() : effective === "idle" ? new IdleAnimation() : null;
    if (viewer.animation) viewer.animation.speed = effective === "walk" ? 0.7 : 1;
    stage.current.wake();
  }, [pose, animate, failed]);

  const spin = useCallback((to: number) => stage.current.turnTo(to, animate), [animate]);

  useEffect(() => {
    spin(showBack ? yaw.current + Math.PI : yaw.current);
  }, [showBack, spin]);

  const zoomBy = (d: number) => {
    const v = viewerRef.current;
    if (!v) return;
    v.zoom = Math.max(ZOOM.min, Math.min(ZOOM.max, v.zoom + d));
    stage.current.request();
  };
  const turn = (d: number) => {
    yaw.current += d;
    spin(yaw.current);
  };
  const reset = () => {
    const v = viewerRef.current;
    if (!v) return;
    v.resetCameraPose();
    v.zoom = ZOOM.initial;
    yaw.current = YAW;
    spin(YAW);
  };

  if (failed) return <EmptyState icon="shirt" title={t("skins.viewer.unavailableTitle")} body={t("skins.viewer.unavailableBody")} />;
  return (
    <>
      <div className="skins-floor" aria-hidden />
      <div ref={host} className="skins-canvas" role="img" aria-label={label} />
      <div className="skins-tools" role="toolbar" aria-label={t("skins.viewer.controls")}>
        <IconButton icon="chevronLeft" label={t("skins.viewer.turnLeft")} onClick={() => turn(-Math.PI / 4)} />
        <IconButton icon="chevronRight" label={t("skins.viewer.turnRight")} onClick={() => turn(Math.PI / 4)} />
        <span className="skins-tools-sep" />
        <IconButton icon="zoomOut" label={t("skins.viewer.zoomOut")} onClick={() => zoomBy(-ZOOM.step)} />
        <IconButton icon="zoomIn" label={t("skins.viewer.zoomIn")} onClick={() => zoomBy(ZOOM.step)} />
        <IconButton icon="rotate" label={t("skins.viewer.resetView")} onClick={reset} />
        {animate && (
          <>
            <span className="skins-tools-sep" />
            <Segmented
              label={t("skins.viewer.pose")}
              value={pose}
              onChange={setPose}
              options={[
                { value: "idle", label: t("skins.viewer.idle") },
                { value: "walk", label: t("skins.viewer.walk") },
                { value: "still", label: t("skins.viewer.still") },
              ]}
            />
          </>
        )}
      </div>
    </>
  );
});
