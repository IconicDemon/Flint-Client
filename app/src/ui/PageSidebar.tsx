import { useEffect, useRef, type ReactNode } from "react";
import { Icon, type IconName } from "./Icon";

/**
 * The left sidebar of a "focus page" (Settings, Cosmetics): the shell's icon rail steps aside and the page shows its
 * own labelled list instead, with a back arrow, the way the in-game menu swaps its sidebar. Groups carry a quiet label
 * (sentence case), items an optional icon (Cosmetics lists text only), a label, an optional one-line hint and an optional
 * count or badge.
 */
export type PageSidebarItem = { id: string; label: string; sub?: string; icon?: IconName; count?: number | string; badge?: ReactNode };
export type PageSidebarGroup = { label?: string; items: PageSidebarItem[] };

export function PageSidebar({
  title,
  onBack,
  backLabel,
  top,
  groups,
  active,
  onSelect,
  footer,
  label,
}: {
  title: string;
  onBack: () => void;
  backLabel: string;
  /** Under the title: a search field, or a mode switch. */
  top?: ReactNode;
  groups: PageSidebarGroup[];
  active: string;
  onSelect: (id: string) => void;
  /** Pinned to the bottom: a version card, a Merits card. */
  footer?: ReactNode;
  /** The list's accessible name (defaults to the title). */
  label?: string;
}) {
  const nav = useRef<HTMLElement>(null);
  // The open entry stays in view, also when a link or a search lands on one below the fold.
  useEffect(() => {
    nav.current?.querySelector(".psb-item.is-active")?.scrollIntoView({ block: "nearest" });
  }, [active]);
  return (
    <aside className="psb">
      <div className="psb-head" data-tauri-drag-region>
        <button type="button" className="psb-back" aria-label={backLabel} title={backLabel} onClick={onBack}>
          <Icon name="arrowLeft" size={18} />
        </button>
        <h1 className="psb-title" data-tauri-drag-region>
          {title}
        </h1>
      </div>
      {top && <div className="psb-top">{top}</div>}
      <nav ref={nav} className="psb-nav" aria-label={label ?? title}>
        {groups.map((group, i) => (
          <div key={group.label ?? i} className="psb-group" role="group" aria-label={group.label}>
            {group.label && <div className="psb-group-label">{group.label}</div>}
            {group.items.map((item) => {
              const on = item.id === active;
              const zero = item.count === 0 || item.count === "0";
              return (
                <button
                  key={item.id}
                  type="button"
                  className={`psb-item${on ? " is-active" : ""}${item.sub ? " has-sub" : ""}${zero ? " is-zero" : ""}`}
                  aria-current={on ? "page" : undefined}
                  onClick={() => onSelect(item.id)}
                >
                  {item.icon && <Icon name={item.icon} size={18} />}
                  <span className="psb-label">
                    <span className="psb-name">{item.label}</span>
                    {item.sub && <span className="psb-sub">{item.sub}</span>}
                  </span>
                  {item.badge ?? (item.count !== undefined && <span className="psb-count">{item.count}</span>)}
                </button>
              );
            })}
          </div>
        ))}
      </nav>
      {footer && <div className="psb-foot">{footer}</div>}
    </aside>
  );
}
