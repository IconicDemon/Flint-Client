//! A server's message of the day (the `description` of its status answer) as styled runs of text the Servers page draws:
//! a plain string with Minecraft's `§` formatting codes, or a JSON text component (`text`, `color`, `bold`... and `extra`
//! children inheriting their parent's style), or a list of components (the first is the parent of the rest). Colours come
//! out as `#rrggbb`. Only text is kept: no click or hover actions, no fonts, no translations beyond their fallback; at most
//! two lines and `MAX_CHARS` characters, so a hostile server can't flood the page.

use serde::Serialize;
use serde_json::Value;

pub const MAX_CHARS: usize = 256;
const MAX_SPANS: usize = 96;
const MAX_DEPTH: usize = 12;

#[derive(Serialize, Clone, Debug, Default, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Span {
    pub text: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub color: Option<String>,
    #[serde(skip_serializing_if = "is_false")]
    pub bold: bool,
    #[serde(skip_serializing_if = "is_false")]
    pub italic: bool,
    #[serde(skip_serializing_if = "is_false")]
    pub underlined: bool,
    #[serde(skip_serializing_if = "is_false")]
    pub strikethrough: bool,
    #[serde(skip_serializing_if = "is_false")]
    pub obfuscated: bool,
}

fn is_false(b: &bool) -> bool {
    !*b
}

#[derive(Clone, Debug, Default, PartialEq)]
struct Style {
    color: Option<String>,
    bold: bool,
    italic: bool,
    underlined: bool,
    strikethrough: bool,
    obfuscated: bool,
}

/// Minecraft's sixteen chat colours, by legacy code and by name.
const COLORS: [(char, &str, &str); 16] = [
    ('0', "black", "#000000"),
    ('1', "dark_blue", "#0000aa"),
    ('2', "dark_green", "#00aa00"),
    ('3', "dark_aqua", "#00aaaa"),
    ('4', "dark_red", "#aa0000"),
    ('5', "dark_purple", "#aa00aa"),
    ('6', "gold", "#ffaa00"),
    ('7', "gray", "#aaaaaa"),
    ('8', "dark_gray", "#555555"),
    ('9', "blue", "#5555ff"),
    ('a', "green", "#55ff55"),
    ('b', "aqua", "#55ffff"),
    ('c', "red", "#ff5555"),
    ('d', "light_purple", "#ff55ff"),
    ('e', "yellow", "#ffff55"),
    ('f', "white", "#ffffff"),
];

fn named_color(name: &str) -> Option<String> {
    let name = name.trim().to_ascii_lowercase();
    if let Some(hex) = name.strip_prefix('#') {
        return (hex.len() == 6 && hex.bytes().all(|b| b.is_ascii_hexdigit())).then(|| format!("#{hex}"));
    }
    COLORS.iter().find(|(_, n, _)| *n == name).map(|(_, _, hex)| (*hex).to_owned())
}

struct Out {
    spans: Vec<Span>,
    chars: usize,
    lines: usize,
}

impl Out {
    fn full(&self) -> bool {
        self.chars >= MAX_CHARS || self.spans.len() >= MAX_SPANS
    }

    fn push(&mut self, text: &str, style: &Style) {
        let mut kept = String::new();
        for c in text.chars() {
            if self.chars >= MAX_CHARS {
                break;
            }
            if c == '\n' {
                if self.lines >= 2 {
                    break;
                }
                self.lines += 1;
                kept.push('\n');
                self.chars += 1;
                continue;
            }
            // Control, bidirectional-override and zero-width characters never reach the page.
            let hidden = c.is_control() || matches!(c, '\u{200b}'..='\u{200f}' | '\u{202a}'..='\u{202e}' | '\u{2060}'..='\u{206f}' | '\u{feff}');
            if !hidden {
                kept.push(c);
                self.chars += 1;
            }
        }
        if kept.is_empty() {
            return;
        }
        // Next to a run of the same style: one run.
        if let Some(last) = self.spans.last_mut() {
            if same_style(last, style) {
                last.text.push_str(&kept);
                return;
            }
        }
        if self.spans.len() < MAX_SPANS {
            self.spans.push(Span {
                text: kept,
                color: style.color.clone(),
                bold: style.bold,
                italic: style.italic,
                underlined: style.underlined,
                strikethrough: style.strikethrough,
                obfuscated: style.obfuscated,
            });
        }
    }
}

fn same_style(span: &Span, style: &Style) -> bool {
    span.color == style.color
        && span.bold == style.bold
        && span.italic == style.italic
        && span.underlined == style.underlined
        && span.strikethrough == style.strikethrough
        && span.obfuscated == style.obfuscated
}

/// Text with `§` codes, starting from `base`: a colour code resets the formatting (as Minecraft does), `§r` returns to
/// `base`, `§k`..`§o` turn formatting on. An unknown code is dropped with its sign.
fn legacy(text: &str, base: &Style, out: &mut Out) {
    let mut style = base.clone();
    let mut run = String::new();
    let mut chars = text.chars();
    while let Some(c) = chars.next() {
        if c != '§' {
            run.push(c);
            continue;
        }
        let Some(code) = chars.next().map(|c| c.to_ascii_lowercase()) else { break };
        out.push(&run, &style);
        run.clear();
        if let Some((_, _, hex)) = COLORS.iter().find(|(k, _, _)| *k == code) {
            style = Style { color: Some((*hex).to_owned()), ..Style::default() };
            continue;
        }
        match code {
            'k' => style.obfuscated = true,
            'l' => style.bold = true,
            'm' => style.strikethrough = true,
            'n' => style.underlined = true,
            'o' => style.italic = true,
            'r' => style = base.clone(),
            _ => {}
        }
    }
    out.push(&run, &style);
}

fn component(value: &Value, parent: &Style, out: &mut Out, depth: usize) {
    if depth > MAX_DEPTH || out.full() {
        return;
    }
    match value {
        Value::String(s) => legacy(s, parent, out),
        Value::Number(n) => out.push(&n.to_string(), parent),
        Value::Bool(b) => out.push(if *b { "true" } else { "false" }, parent),
        Value::Array(items) => {
            // A list is its first component with the others as its children.
            if let Some((first, rest)) = items.split_first() {
                let style = own_style(first, parent);
                component(first, parent, out, depth + 1);
                for item in rest {
                    component(item, &style, out, depth + 1);
                }
            }
        }
        Value::Object(map) => {
            let style = own_style(value, parent);
            if let Some(text) = map.get("text").and_then(Value::as_str) {
                legacy(text, &style, out);
            } else if let Some(fallback) = map.get("fallback").and_then(Value::as_str) {
                legacy(fallback, &style, out);
            } else if let Some(key) = map.get("translate").and_then(Value::as_str) {
                legacy(key, &style, out);
            }
            if let Some(Value::Array(extra)) = map.get("extra") {
                for child in extra {
                    component(child, &style, out, depth + 1);
                }
            }
        }
        Value::Null => {}
    }
}

fn own_style(value: &Value, parent: &Style) -> Style {
    let mut style = parent.clone();
    let Some(map) = value.as_object() else { return style };
    if let Some(color) = map.get("color").and_then(Value::as_str).and_then(named_color) {
        style.color = Some(color);
    }
    let flag = |key: &str, current: bool| match map.get(key) {
        Some(Value::Bool(b)) => *b,
        // Some servers write "true"/"false" as strings.
        Some(Value::String(s)) => s == "true",
        _ => current,
    };
    style.bold = flag("bold", style.bold);
    style.italic = flag("italic", style.italic);
    style.underlined = flag("underlined", style.underlined);
    style.strikethrough = flag("strikethrough", style.strikethrough);
    style.obfuscated = flag("obfuscated", style.obfuscated);
    style
}

/// The styled runs of a status answer's `description`.
pub fn parse(description: &Value) -> Vec<Span> {
    let mut out = Out { spans: Vec::new(), chars: 0, lines: 0 };
    component(description, &Style::default(), &mut out, 0);
    // Spaces at the ends of each line are only padding (many servers centre their MOTD with them).
    trim_lines(out.spans)
}

/// The legacy ping's MOTD (plain text with `§` codes).
pub fn parse_legacy(text: &str) -> Vec<Span> {
    parse(&Value::String(text.to_owned()))
}

fn trim_lines(spans: Vec<Span>) -> Vec<Span> {
    let mut out: Vec<Span> = spans;
    // Leading spaces of the whole message and of each line after a newline.
    let mut at_line_start = true;
    for span in out.iter_mut() {
        if at_line_start {
            let trimmed = span.text.trim_start_matches(' ').to_owned();
            span.text = trimmed;
        }
        if !span.text.is_empty() {
            at_line_start = false;
        }
        if let Some(i) = span.text.rfind('\n') {
            // The text after the newline starts a line.
            let (head, tail) = span.text.split_at(i + 1);
            let head = head.trim_end_matches(|c| c == ' ' || c == '\n').to_owned() + "\n";
            let tail = tail.trim_start_matches(' ').to_owned();
            at_line_start = tail.is_empty();
            span.text = head + &tail;
        }
    }
    // Trailing spaces and newlines at the end.
    while let Some(last) = out.last_mut() {
        let trimmed = last.text.trim_end_matches([' ', '\n']).to_owned();
        if trimmed.is_empty() {
            out.pop();
        } else {
            last.text = trimmed;
            break;
        }
    }
    out.retain(|s| !s.text.is_empty());
    out
}

/// The plain text of the runs (for search and the accessible label).
pub fn plain(spans: &[Span]) -> String {
    spans.iter().map(|s| s.text.as_str()).collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn texts(spans: &[Span]) -> Vec<(&str, Option<&str>)> {
        spans.iter().map(|s| (s.text.as_str(), s.color.as_deref())).collect()
    }

    #[test]
    fn legacy_codes_become_coloured_runs() {
        let spans = parse_legacy("§aHypixel Network §c[1.8-1.21]\n§lSKYBLOCK §rnow");
        assert_eq!(texts(&spans), [("Hypixel Network ", Some("#55ff55")), ("[1.8-1.21]\n", Some("#ff5555")), ("SKYBLOCK ", Some("#ff5555")), ("now", None)]);
        assert!(spans[2].bold && !spans[3].bold, "§l is bold until §r");
    }

    #[test]
    fn a_colour_code_resets_formatting() {
        let spans = parse_legacy("§l§nBig§eplain");
        assert!(spans[0].bold && spans[0].underlined);
        assert_eq!((spans[1].text.as_str(), spans[1].bold, spans[1].color.as_deref()), ("plain", false, Some("#ffff55")));
    }

    #[test]
    fn json_components_inherit_their_parent_style() {
        let motd = json!({
            "text": "",
            "extra": [
                { "text": "Mine", "color": "gold", "bold": true, "extra": [{ "text": "men", "color": "#3FA9F5" }] },
                { "text": " Club", "italic": true },
                "\n",
                { "translate": "x.y", "fallback": "Practice", "color": "aqua" }
            ]
        });
        let spans = parse(&motd);
        assert_eq!(texts(&spans), [("Mine", Some("#ffaa00")), ("men", Some("#3fa9f5")), (" Club", None), ("\n", None), ("Practice", Some("#55ffff"))]);
        assert!(spans[0].bold && spans[1].bold, "the child keeps its parent's bold");
        assert!(spans[2].italic);
    }

    #[test]
    fn a_list_is_its_first_component_with_the_rest_as_children() {
        let spans = parse(&json!([{ "text": "A", "color": "red" }, { "text": "B" }]));
        assert_eq!(texts(&spans), [("AB", Some("#ff5555"))]);
    }

    #[test]
    fn hostile_text_is_bounded_and_cleaned() {
        let long = "x".repeat(10_000);
        assert_eq!(plain(&parse_legacy(&long)).chars().count(), MAX_CHARS);
        assert_eq!(plain(&parse_legacy("a\nb\nc\nd")), "a\nb\nc", "two line breaks at most");
        assert_eq!(plain(&parse_legacy("ok\u{202e}evil\u{0007}\u{200b}")), "okevil");
        let mut deep = json!({ "text": "z" });
        for _ in 0..100 {
            deep = json!({ "text": "", "extra": [deep] });
        }
        assert_eq!(plain(&parse(&deep)), "", "too deep: nothing from below the limit");
        assert_eq!(plain(&parse(&json!(null))), "");
        assert!(parse(&json!({ "text": "a", "color": "url(javascript:x)" }))[0].color.is_none(), "only real colours");
    }

    #[test]
    fn padding_spaces_at_line_ends_go() {
        assert_eq!(plain(&parse_legacy("     §6Centred title     \n   §7second line   ")), "Centred title\nsecond line");
        assert_eq!(plain(&parse_legacy("   \n   ")), "");
    }
}
