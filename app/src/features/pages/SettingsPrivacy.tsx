import { useMemo } from "react";
import { api, errorText } from "../../lib/api";
import { useT } from "../../lib/i18n";
import { useSettings } from "../../lib/settings";
import { errorKey, GIFTS_RULES, LAST_SEEN_RULES, type GiftsRule, type LastSeenRule } from "../../lib/social";
import { Segmented, Switch } from "../../ui/controls";
import { useToast } from "../../ui/overlays";
import { useFriendsMaybe } from "../friends/FriendsProvider";
import type { RowDef } from "./SettingsPage";

const LAST_SEEN_KEYS = { friends: "friends.settings.choice.friends", nobody: "friends.settings.choice.nobody" } as const;
const GIFTS_KEYS = { everyone: "friends.settings.choice.everyone", friends: "friends.settings.choice.friends", nobody: "friends.settings.choice.nobody" } as const;

/**
 * Settings → Privacy's Friends rows: who may ask to be friends, see when you were last on and send you gifts. The same rows
 * and words as the Friends page's settings (and the game's), saved on the Friends service so every place agrees. Shown
 * while a Minecraft account is signed in to Friends; the server decides which of Last seen and Gifts exist.
 */
export function usePrivacyRows(): RowDef[] {
  const t = useT();
  const toast = useToast();
  const friends = useFriendsMaybe();
  const me = friends?.snapshot.me ?? null;
  const offline = friends?.snapshot.offline ?? true;
  return useMemo<RowDef[]>(() => {
    // Signed out there is nothing here to change: the Friends rows appear once Friends is signed in (Privacy keeps Discord).
    if (!me) return [];
    const save = (patch: { allowRequests?: boolean; lastSeen?: LastSeenRule; gifts?: GiftsRule }) =>
      void api.socialSettings(patch).catch((e) => toast({ tone: "danger", title: t("friends.errors.title"), body: t(errorKey(errorText(e))) }));
    const rows: RowDef[] = [
      {
        section: "privacy",
        group: "friends.title",
        note: "friends.settings.privacyNote",
        title: t("friends.settings.allowRequests"),
        desc: t("friends.settings.allowRequestsDesc"),
        render: () => <Switch checked={me.allowRequests} disabled={offline} onChange={(allowRequests) => save({ allowRequests })} label={t("friends.settings.allowRequests")} />,
      },
    ];
    if (me.lastSeen) {
      rows.push({
        section: "privacy",
        group: "friends.title",
        title: t("friends.settings.lastSeen"),
        desc: t("friends.settings.lastSeenDesc"),
        render: () => (
          <Segmented
            value={me.lastSeen!}
            label={t("friends.settings.lastSeen")}
            onChange={(lastSeen) => lastSeen !== me.lastSeen && save({ lastSeen })}
            options={LAST_SEEN_RULES.map((value) => ({ value, label: t(LAST_SEEN_KEYS[value]) }))}
          />
        ),
      });
    }
    if (me.gifts) {
      rows.push({
        section: "privacy",
        group: "friends.title",
        title: t("friends.settings.gifts"),
        desc: t("friends.settings.giftsDesc"),
        render: () => (
          <Segmented
            value={me.gifts!}
            label={t("friends.settings.gifts")}
            onChange={(gifts) => gifts !== me.gifts && save({ gifts })}
            options={GIFTS_RULES.map((value) => ({ value, label: t(GIFTS_KEYS[value]) }))}
          />
        ),
      });
    }
    return rows;
  }, [me, offline, t, toast]);
}

/**
 * Settings → Notifications: what Flint tells you about while it's open, and its Friends sounds. The same switches as the
 * Friends page's settings, kept on this computer.
 */
export function useNotificationRows(): RowDef[] {
  const t = useT();
  const { settings, update } = useSettings();
  return useMemo<RowDef[]>(
    () => [
      {
        section: "notifications",
        group: "friends.title",
        note: "friends.settings.thisComputer",
        title: t("friends.settings.online"),
        desc: t("friends.settings.notifyOnlineDesc"),
        render: () => <Switch checked={settings.friendsNotifyOnline} onChange={(friendsNotifyOnline) => update({ friendsNotifyOnline })} label={t("friends.settings.online")} />,
      },
      {
        section: "notifications",
        group: "friends.title",
        title: t("friends.settings.messages"),
        desc: t("friends.settings.messagesDesc"),
        render: () => <Switch checked={settings.friendsNotifyMessages} onChange={(friendsNotifyMessages) => update({ friendsNotifyMessages })} label={t("friends.settings.messages")} />,
      },
      {
        section: "notifications",
        group: "friends.title",
        title: t("friends.settings.requests"),
        desc: t("friends.settings.requestsDesc"),
        render: () => <Switch checked={settings.friendsNotifyRequests} onChange={(friendsNotifyRequests) => update({ friendsNotifyRequests })} label={t("friends.settings.requests")} />,
      },
      {
        // In the same card as the alerts: one Notifications card, and no second "Sounds" heading under General's own.
        section: "notifications",
        group: "friends.title",
        title: t("friends.settings.sounds"),
        desc: t("friends.settings.soundsDesc"),
        render: () => <Switch checked={settings.friendsSounds} onChange={(friendsSounds) => update({ friendsSounds })} label={t("friends.settings.sounds")} />,
      },
    ],
    [settings.friendsNotifyOnline, settings.friendsNotifyMessages, settings.friendsNotifyRequests, settings.friendsSounds, update, t],
  );
}
