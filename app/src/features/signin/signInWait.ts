/** What the backend says about a Microsoft sign-in (`auth-status`). While it waits for the browser ("browser"), the page's
 * link and, when Microsoft gave one, a code for microsoft.com/link come with it; `opened: false` means no browser came up. */
export type SignInStatus = {
  stage: string;
  url?: string;
  opened?: boolean | null;
  code?: string | null;
  codeUrl?: string | null;
};

export const CODE_PAGE = "https://www.microsoft.com/link";

/** What the waiting card shows for a status: nothing once the sign-in has moved on; otherwise the "didn't open" alert
 * when no browser came up, the code (when there is one) and the page's link with Copy and Open again. */
export function waitView(status: SignInStatus | null) {
  if (!status || status.stage !== "browser") return null;
  const codePage = status.codeUrl || CODE_PAGE;
  return {
    notOpened: status.opened === false,
    code: status.code ? { value: status.code, page: codePage, shown: codePage.replace(/^https:\/\/(www\.)?/, "") } : null,
    link: status.url || null,
  };
}
