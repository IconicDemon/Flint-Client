import { useCallback, useRef, useState, type RefObject } from "react";
import { useT } from "../../lib/i18n";
import { Icon } from "../../ui/Icon";
import { newestInView } from "./newestView";

/** While a jump scrolls down, the newest message is still out of view; the control stays hidden for that long. */
const JUMP_MS = 1200;

/** The newest message row in a list (a group chat wraps each `.msg` in its sender's row; "Seen by" and system lines are not messages). */
function newestRow(el: HTMLElement): Element | null {
  for (let n = el.lastElementChild; n; n = n.previousElementSibling) {
    if (n.classList.contains("msg")) return n;
    const inner = n.querySelector(".msg");
    if (inner) return inner;
  }
  return null;
}

/** Whether the newest message counts as seen, and whether it is wholly out of view (newestView.ts). */
function measure(el: HTMLElement): { inView: boolean; out: boolean } {
  const r = newestRow(el)?.getBoundingClientRect() ?? null;
  return newestInView(r, el.getBoundingClientRect(), el.scrollHeight - el.scrollTop - el.clientHeight);
}

/**
 * Where a message list is against its newest message: `shown` when the newest message is wholly out of view or new
 * messages came in while the player was scrolled up (`fresh` of them), `atNewest` when the newest message counts as seen
 * (in view, or the list at its end for a message taller than the list): what read receipts wait for. Call `onScroll` from the list's scroll handler, `arrived(n)` when n messages from
 * others come in while the list is not following the newest (and after the rows change), and `reset()` when jumping
 * down or following new messages down. `seesNewest()` reads the list right now (a read receipt goes out only for what is on screen).
 */
export function useNewestJump(scroller: RefObject<HTMLElement | null>) {
  const [away, setAway] = useState(false);
  const [atNewest, setAtNewest] = useState(true);
  const [fresh, setFresh] = useState(0);
  const jumpingUntil = useRef(0);
  const onScroll = useCallback(() => {
    const el = scroller.current;
    if (!el) return;
    const { inView, out } = measure(el);
    setAtNewest(inView);
    if (inView) {
      jumpingUntil.current = 0;
      setFresh(0);
    }
    setAway(out && performance.now() > jumpingUntil.current);
  }, [scroller]);
  const arrived = useCallback((n: number) => setFresh((c) => c + n), []);
  const reset = useCallback(() => {
    jumpingUntil.current = performance.now() + JUMP_MS;
    setAway(false);
    setFresh(0);
  }, []);
  const seesNewest = useCallback(() => !!scroller.current && measure(scroller.current).inView, [scroller]);
  return { shown: away || fresh > 0, atNewest, fresh, onScroll, arrived, reset, seesNewest };
}

/**
 * The way back to the newest message: a round chevron under the message list's foot, outside the list itself (not part of
 * the log, never under its fades, never over a message), with the count of messages that came in while the player was up.
 */
export function NewestJump({ shown, count, onJump }: { shown: boolean; count: number; onJump: () => void }) {
  const t = useT();
  if (!shown) return null;
  const label = count > 0 ? t("friends.chat.newestCount", { count }) : t("friends.chat.newest");
  return (
    <button type="button" className="chat-jump" aria-label={label} title={label} onClick={onJump}>
      <Icon name="chevronDown" size={18} />
      {count > 0 && (
        <span className="chat-jump-count" aria-hidden>
          {count > 99 ? "99+" : count}
        </span>
      )}
    </button>
  );
}
