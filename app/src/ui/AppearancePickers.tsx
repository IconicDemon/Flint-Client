import { useT, type MessageKey } from "../lib/i18n";
import { ACCENTS, FONTS, THEMES, type AccentId, type EffectsLevel, type FontId, type ThemeId } from "../lib/settings";
import { Icon } from "./Icon";

/*
 * Theme, font and effects text in the interface language. lib/settings.tsx keeps the English originals. The stored theme ids
 * (ember, moss, bloodstone, dusk, aurora) are older names kept so saved settings still work; what the player reads is the
 * name below: Orange, Ice Cream, Mint, Cherry, Passion Fruit, Blueberry (the game names them the same).
 */
export const THEME_NOTES: Record<ThemeId, MessageKey> = {
  ember: "appearance.themes.ember.note",
  icecream: "appearance.themes.icecream.note",
  moss: "appearance.themes.moss.note",
  bloodstone: "appearance.themes.bloodstone.note",
  dusk: "appearance.themes.dusk.note",
  aurora: "appearance.themes.aurora.note",
};

/** Each theme's name: a word, translated. */
export const THEME_NAMES: Record<ThemeId, MessageKey> = {
  ember: "appearance.themes.ember.name",
  icecream: "appearance.themes.icecream.name",
  moss: "appearance.themes.moss.name",
  bloodstone: "appearance.themes.bloodstone.name",
  dusk: "appearance.themes.dusk.name",
  aurora: "appearance.themes.aurora.name",
};

export const FONT_TEXT: Record<FontId, { name: MessageKey; note: MessageKey }> = {
  default: { name: "appearance.fonts.default.name", note: "appearance.fonts.default.note" },
  minecraft: { name: "appearance.fonts.minecraft.name", note: "appearance.fonts.minecraft.note" },
  gothic: { name: "appearance.fonts.gothic.name", note: "appearance.fonts.gothic.note" },
};

export const EFFECT_TEXT: Record<EffectsLevel, { name: MessageKey; note: MessageKey }> = {
  full: { name: "appearance.effects.full.name", note: "appearance.effects.full.note" },
  balanced: { name: "appearance.effects.balanced.name", note: "appearance.effects.balanced.note" },
  minimal: { name: "appearance.effects.minimal.name", note: "appearance.effects.minimal.note" },
};

const Check = ({ active }: { active: boolean }) =>
  active ? (
    <span className="pick-check" aria-hidden>
      <Icon name="check" size={10} />
    </span>
  ) : null;

/** Each card is a miniature of Flint itself (rail, title, chips, Play) in that theme's own palette. */
export function ThemePicker({ value, onChange }: { value: ThemeId; onChange: (v: ThemeId) => void }) {
  const t = useT();
  return (
    <div className="pick-themes">
      <div className="pick-grid themes" role="radiogroup" aria-label={t("ui.appearance.themes")}>
        {THEMES.map((theme) => (
          <button key={theme.id} type="button" role="radio" aria-checked={value === theme.id} className={`pick-card ${value === theme.id ? "is-active" : ""}`} onClick={() => onChange(theme.id)}>
            <span className="theme-preview" data-theme={theme.id} aria-hidden>
              <span className="tp-rail">
                <i />
                <i />
                <i />
              </span>
              <span className="tp-scene">
                <span className="tp-title" />
                <span className="tp-chips">
                  <i />
                  <i />
                </span>
                <span className="tp-play" />
              </span>
            </span>
            <span className="pick-meta">
              <strong>{t(THEME_NAMES[theme.id])}</strong>
              <span className="pick-note">{t(THEME_NOTES[theme.id])}</span>
            </span>
            <Check active={value === theme.id} />
          </button>
        ))}
      </div>
    </div>
  );
}

/** Each card sets one line in that option's own fonts. */
export function FontPicker({ value, onChange }: { value: FontId; onChange: (v: FontId) => void }) {
  const t = useT();
  return (
    <div className="pick-grid fonts" role="radiogroup" aria-label={t("ui.appearance.fonts")}>
      {FONTS.map((f) => (
        <button key={f.id} type="button" role="radio" aria-checked={value === f.id} className={`pick-card font-card ${value === f.id ? "is-active" : ""}`} data-font-preview={f.id} onClick={() => onChange(f.id)}>
          <span className="font-specimen" aria-hidden>
            <span className="font-aa">Aa</span>
            <span className="font-line">{t("ui.appearance.fontSpecimen")}</span>
          </span>
          <span className="pick-meta">
            <strong>{t(FONT_TEXT[f.id].name)}</strong>
            <span className="pick-note">{t(FONT_TEXT[f.id].note)}</span>
          </span>
          <Check active={value === f.id} />
        </button>
      ))}
    </div>
  );
}

const ACCENT_NAMES: Record<AccentId, MessageKey> = {
  theme: "appearance.accents.theme",
  amber: "appearance.accents.amber",
  rose: "appearance.accents.rose",
  mint: "appearance.accents.mint",
  sky: "appearance.accents.sky",
  violet: "appearance.accents.violet",
};

/** A row of round swatches: the theme's own accent first (drawn in the current theme's colour), then the curated ones. */
export function AccentPicker({ value, onChange }: { value: AccentId; onChange: (v: AccentId) => void }) {
  const t = useT();
  return (
    <div className="accent-pick" role="radiogroup" aria-label={t("settings.appearance.accent.title")}>
      {ACCENTS.map((a) => (
        <button
          key={a.id}
          type="button"
          role="radio"
          aria-checked={value === a.id}
          aria-label={t(ACCENT_NAMES[a.id])}
          title={t(ACCENT_NAMES[a.id])}
          className={`accent-swatch ${a.swatch ? "" : "is-theme"} ${value === a.id ? "is-active" : ""}`}
          style={a.swatch ? { background: a.swatch } : undefined}
          onClick={() => onChange(a.id)}
        >
          {value === a.id && <Icon name="check" size={12} />}
        </button>
      ))}
    </div>
  );
}
