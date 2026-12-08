import { useEffect, useState } from "react";
import { api, subscribe } from "../../lib/api";
import { useT } from "../../lib/i18n";
import { Button } from "../../ui/controls";
import { Modal } from "../../ui/overlays";

/** A running game's question (src-tauri gamelink.rs `Confirm`): play as another of Flint's accounts, or sign one out. */
type Ask = { id: number; kind: "play" | "remove"; uuid: string; username: string; profile: string | null };

/**
 * "Minecraft wants to play as …": a game Flint started asks for another account's session (its Minecraft token), or to sign
 * an account out. Anything in the game, a mod too, can use the game's link to Flint, so only the player's click here lets
 * it. Flint brings its window forward for the question; Deny, Escape or a minute without an answer refuses. Questions from
 * several games wait their turn.
 */
export function GameLinkConfirm() {
  const t = useT();
  const [asks, setAsks] = useState<Ask[]>([]);
  const ask = asks[0] ?? null;

  useEffect(() => {
    const offAsk = subscribe<Ask>("game-link-confirm", (next) => setAsks((open) => [...open.filter((a) => a.id !== next.id), next]));
    // Timed out, or the game quit or gave up: the question is gone.
    const offClosed = subscribe<{ id: number }>("game-link-confirm-closed", ({ id }) => setAsks((open) => open.filter((a) => a.id !== id)));
    return () => {
      offAsk();
      offClosed();
    };
  }, []);

  const answer = (allow: boolean) => {
    if (!ask) return;
    setAsks((open) => open.filter((a) => a.id !== ask.id));
    void api.gameLinkAnswer(ask.id, allow).catch(() => {});
  };

  const remove = ask?.kind === "remove";
  const name = ask?.username ?? "";
  return (
    <Modal
      key={ask?.id}
      open={ask !== null}
      onClose={() => answer(false)}
      title={remove ? t("shell.gameAsk.removeTitle", { name }) : t("shell.gameAsk.playTitle", { name })}
      width={460}
      footer={
        <>
          {/* Deny has the focus: Enter never allows by accident. */}
          <Button variant="ghost" data-autofocus onClick={() => answer(false)}>
            {t("shell.gameAsk.deny")}
          </Button>
          <Button variant={remove ? "danger" : "primary"} onClick={() => answer(true)}>
            {remove ? t("shell.gameAsk.remove") : t("shell.gameAsk.allow")}
          </Button>
        </>
      }
    >
      <div className="link-confirm">
        <p>{remove ? t("shell.gameAsk.removeBody", { name }) : t("shell.gameAsk.playBody", { name })}</p>
        {ask?.profile && <p className="muted">{t("shell.gameAsk.profile", { profile: ask.profile })}</p>}
        <p className="faint">{t("shell.gameAsk.timeout")}</p>
      </div>
    </Modal>
  );
}
