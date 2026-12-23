import type { MessageKey } from "../../../lib/i18n";
import { errorKey } from "../../../lib/social";

/** What the server's group and invite codes say (backend 8600); anything else as the Friends page says it. */
const GROUP_ERRORS: Record<string, MessageKey> = {
  disabled: "groups.errors.disabled",
  too_few: "groups.errors.tooFew",
  too_many: "groups.errors.tooMany",
  group_limit: "groups.errors.groupLimit",
  forbidden: "groups.errors.forbidden",
  not_allowed: "groups.errors.forbidden",
  not_found: "groups.errors.notFound",
  invalid_code: "groups.invite.errors.invalidCode",
  own_code: "groups.invite.errors.ownCode",
  already_claimed: "groups.invite.errors.alreadyClaimed",
  already_invited: "groups.invite.errors.alreadyClaimed",
  too_late: "groups.invite.errors.tooLate",
  daily_cap_reached: "groups.invite.errors.dailyCap",
  locked: "groups.invite.errors.locked",
  store_account_required: "groups.invite.errors.storeAccount",
};

export const groupErrorKey = (code: unknown): MessageKey => (typeof code === "string" && GROUP_ERRORS[code]) || errorKey(code);
