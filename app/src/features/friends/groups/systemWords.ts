import { list } from "../../../lib/format";
import type { SystemWords } from "../../../lib/groups";
import type { Translate } from "../../../lib/i18n";

/** How the group's system lines say people, in the interface language: "Copperleaf added you, Kestrel and Pixelmoss". */
export const systemWords = (t: Translate): SystemWords => ({
  you: t("groups.you"),
  youObject: t("groups.youObject"),
  others: (count) => t("groups.system.others", { count }),
  list: (names) => list(names),
});
