import { useCallback, useEffect, useState } from "react";
import { api, errorText } from "../../../lib/api";
import { copyText } from "../../../lib/clipboard";
import { number } from "../../../lib/format";
import { useT } from "../../../lib/i18n";
import { cleanInviteCode, INVITE_TIERS, minutesLeft, onInvitesChanged, type InviteTier, type InviteView, type Invited } from "../../../lib/groups";
import { Button } from "../../../ui/controls";
import { useToast } from "../../../ui/overlays";
import { FriendHead } from "../FriendHead";
import { groupErrorKey } from "./groupErrors";
import { MeritStar } from "./MeritStar";

/**
 * Invite friends, kept calm and flat, in plain text rows: a line on what it is, the player's link, the rewards at 1, 3 and
 * 5 friends (each one's Merit, the cape at 3, and Claim, Claimed or how many friends to go), the friends who used the
 * link and how long each has left to count, and how it works.
 * It updates as soon as the server says something changed (a friend signed up, played, or counts now). Shows nothing
 * until the server has invite rewards on (`enabled`), or when it can't be reached.
 */
export function InviteCard({ compact }: { compact?: boolean }) {
  const t = useT();
  const toast = useToast();
  const [view, setView] = useState<InviteView | null>(null);
  const [claiming, setClaiming] = useState<number | null>(null);
  // Tiers claimed while the card is open, with the Merit they gave: the row itself confirms it ("Claimed · +100 Merits"), no toast over the rows.
  const [justClaimed, setJustClaimed] = useState<Record<number, number>>({});
  const [code, setCode] = useState("");
  const [entering, setEntering] = useState(false);

  const load = useCallback(() => {
    void api
      .socialInvites()
      .then(setView)
      .catch(() => {});
  }, []);
  useEffect(() => {
    load();
    window.addEventListener("focus", load);
    const stop = onInvitesChanged(load);
    return () => {
      window.removeEventListener("focus", load);
      stop();
    };
  }, [load]);

  if (!view?.enabled) return null;

  const copy = () =>
    void copyText(view.link || view.code).then(
      () => toast({ tone: "success", title: view.link ? t("groups.invite.copied") : t("groups.invite.codeCopied") }),
      (e) => toast({ tone: "danger", title: errorText(e) }),
    );

  const redeem = async (tier: InviteTier) => {
    setClaiming(tier.tier);
    try {
      const got = await api.socialInviteRedeem(tier.tier);
      setJustClaimed((c) => ({ ...c, [tier.tier]: got.merit }));
      load();
    } catch (e) {
      toast({ tone: "danger", title: t("friends.errors.title"), body: t(groupErrorKey(errorText(e))) });
      load();
    } finally {
      setClaiming(null);
    }
  };

  const enter = async () => {
    const clean = cleanInviteCode(code);
    if (!clean) {
      toast({ tone: "danger", title: t("groups.invite.errors.invalidCode") });
      return;
    }
    setEntering(true);
    try {
      const said = await api.socialInviteClaim(clean);
      toast({
        tone: said.counts ? "success" : "neutral",
        title: t("groups.invite.entered", { name: said.inviter ?? "?" }),
        body: said.counts ? t("groups.invite.enteredBody") : t(said.reason === "same_device" ? "groups.invite.reason.sameDevice" : said.reason === "same_network" ? "groups.invite.reason.sameNetwork" : "groups.invite.enteredNoCount"),
      });
      setCode("");
      load();
    } catch (e) {
      toast({ tone: "danger", title: t("friends.errors.title"), body: t(groupErrorKey(errorText(e))) });
    } finally {
      setEntering(false);
    }
  };

  const tiers = INVITE_TIERS.map((n) => view.tiers.find((x) => x.tier === n) ?? { tier: n, merit: 0, cosmetic: null, state: "locked" as const });
  const hours = Math.max(1, Math.round(view.neededSeconds / 3600));
  const people = view.invited.slice(0, 8);

  return (
    <section className={`invite-card ${compact ? "is-compact" : ""}`} aria-label={t("groups.invite.title")}>
      <header className="invite-head">
        <h3>{t("groups.invite.title")}</h3>
        <p>{t("groups.invite.body")}</p>
      </header>

      <div className="invite-link">
        <span className="invite-url" title={view.link || view.code}>
          {view.link ? (
            <>
              <span className="invite-url-base">{view.link.replace(/^https:\/\//, "").replace(view.code, "")}</span>
              <strong>{view.code}</strong>
            </>
          ) : (
            <strong>{view.code}</strong>
          )}
        </span>
        <Button variant="primary" size="sm" onClick={copy}>
          {view.link ? t("groups.invite.copy") : t("groups.invite.copyCode")}
        </Button>
      </div>

      <div className="invite-section">
        <div className="invite-section-head">
          <h4>{t("groups.invite.rewards")}</h4>
          <span className="invite-count">{t("groups.invite.progress", { count: view.counted })}</span>
        </div>
        <ul className="invite-rewards">
          {tiers.map((tier) => (
            <li key={tier.tier} className={`invite-tier is-${justClaimed[tier.tier] !== undefined ? "claimed" : tier.state}`}>
              <span className="invite-tier-at">{t("groups.invite.friends", { count: tier.tier })}</span>
              <span className="invite-tier-gift">
                <MeritStar />
                <strong>{number(tier.merit)}</strong>
                {tier.cosmetic && <span className="invite-tier-cosmetic">+ {tier.cosmetic.name}</span>}
              </span>
              <span className="invite-tier-state">
                {justClaimed[tier.tier] !== undefined ? (
                  t("groups.invite.claimed", { merit: number(justClaimed[tier.tier]), count: justClaimed[tier.tier] })
                ) : tier.state === "ready" ? (
                  <Button variant="primary" size="sm" loading={claiming === tier.tier} onClick={() => void redeem(tier)}>
                    {t("groups.invite.claim")}
                  </Button>
                ) : tier.state === "claimed" ? (
                  t("groups.invite.claimedShort")
                ) : (
                  t("groups.invite.toGo", { count: Math.max(1, tier.tier - view.counted) })
                )}
              </span>
            </li>
          ))}
        </ul>
      </div>

      {!compact && people.length > 0 && (
        <div className="invite-section">
          <h4>{t("groups.invite.people")}</h4>
          <ul className="invite-people">
            {people.map((friend) => (
              <InvitedRow key={friend.uuid} friend={friend} needed={view.neededSeconds} />
            ))}
          </ul>
        </div>
      )}

      <div className="invite-section">
        <h4>{t("groups.invite.how.title")}</h4>
        <ol className="invite-how">
          <li>{t("groups.invite.how.send")}</li>
          <li>{t("groups.invite.how.join")}</li>
          <li>{t("groups.invite.how.play", { hours })}</li>
        </ol>
      </div>

      {view.invitedBy ? (
        <p className="invite-by">{t("groups.invite.invitedBy", { name: view.invitedBy })}</p>
      ) : (
        view.canEnterCode && (
          <form
            className="invite-enter"
            onSubmit={(e) => {
              e.preventDefault();
              void enter();
            }}
          >
            <label htmlFor="invite-code">{t("groups.invite.haveCode")}</label>
            <input id="invite-code" value={code} maxLength={64} spellCheck={false} autoComplete="off" placeholder="K7QF2MZP" onChange={(e) => setCode(e.target.value)} />
            <Button type="submit" size="sm" loading={entering} disabled={!code.trim()}>
              {t("groups.invite.use")}
            </Button>
          </form>
        )
      )}
    </section>
  );
}

/** One friend who used the link: how long they have left to count, "Counts", or why they don't. Text only. */
function InvitedRow({ friend, needed }: { friend: Invited; needed: number }) {
  const t = useT();
  return (
    <li className={`invite-person is-${friend.state}`}>
      <FriendHead uuid={friend.uuid} name={friend.name} size={24} />
      <span className="invite-person-name">{friend.name}</span>
      <span className="invite-person-state">
        {friend.state === "not_counted"
          ? t(friend.reason === "same_device" ? "groups.invite.reason.sameDevice" : friend.reason === "same_network" ? "groups.invite.reason.sameNetwork" : "groups.invite.reason.unknown")
          : friend.state === "counted"
            ? t("groups.invite.counts")
            : t("groups.invite.minutesLeft", { count: minutesLeft(friend, needed) })}
      </span>
    </li>
  );
}
