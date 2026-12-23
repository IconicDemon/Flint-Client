import { useT } from "../../lib/i18n";
import { Button } from "../../ui/controls";
import type { Navigate } from "../shell/Shell";

/**
 * Home's invite card (1.0.9): OFF until invite rewards are live on Flint's servers with links that count each friend as
 * they join. The owner's amounts (12-20): 100 Merit for the first friend, 350 at three, 550 at five.
 */
export const INVITE_CARD = false;
export const INVITE_REWARDS = { first: 100, three: 350, five: 550 } as const;

export function InviteCard({ navigate }: { navigate: Navigate }) {
  const t = useT();
  if (!INVITE_CARD) return null;
  return (
    <section className="side-section side-invite" aria-labelledby="invite-title">
      <header>
        <h2 id="invite-title">{t("home.invite.title")}</h2>
      </header>
      <p>{t("home.invite.body", { first: INVITE_REWARDS.first, three: INVITE_REWARDS.three, five: INVITE_REWARDS.five })}</p>
      <Button variant="secondary" onClick={() => navigate("friends")}>
        {t("home.invite.button")}
      </Button>
    </section>
  );
}
