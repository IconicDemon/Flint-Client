/*
 * The one connection problem the top bar points out, if any: no internet, Minecraft's sign-in services not answering,
 * or the active account signed out (its saved sign-in expired or was rejected). Pure, so the order is tested.
 */

/** The active account's sign-in, as `auth_status` reports it. */
export type SignInHealth = { state: "ok" | "signedOut" | "unreachable" | "unknown" | "none"; username?: string };

export type ConnectionNotice = { kind: "offline" } | { kind: "authDown" } | { kind: "signedOut"; username: string } | null;

/**
 * No internet explains everything else, so it wins; a lost sign-in comes next (only signing in again fixes it); then
 * sign-in services that didn't answer while the internet works.
 */
export function connectionNotice(online: boolean, health: SignInHealth | null): ConnectionNotice {
  if (!online) return { kind: "offline" };
  if (health?.state === "signedOut") return { kind: "signedOut", username: health.username ?? "" };
  if (health?.state === "unreachable") return { kind: "authDown" };
  return null;
}

/** How often the sign-in is checked while Flint is open (a check is free while this run's token is valid). */
export const SIGN_IN_CHECK_MS = 5 * 60_000;
