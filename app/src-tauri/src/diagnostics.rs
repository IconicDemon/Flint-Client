//! Turns what Minecraft leaves behind after a failed start (its log4j console output and any
//! crash report) into a short explanation for players plus redacted technical details.

use crate::content::redact;
use crate::perfcore::ModJar;
use std::io::{Read, Seek, SeekFrom};
use std::path::Path;
use std::time::SystemTime;

/// The longest excerpt of technical details attached to a failure.
const DETAIL_LIMIT: usize = 4000;

/// Reads at most the last `max` bytes of a file, starting at a line boundary.
pub fn read_tail(path: &Path, max: u64) -> std::io::Result<String> {
    let mut file = std::fs::File::open(path)?;
    let len = file.metadata()?.len();
    let start = len.saturating_sub(max);
    file.seek(SeekFrom::Start(start))?;
    let mut bytes = Vec::new();
    file.read_to_end(&mut bytes)?;
    let text = String::from_utf8_lossy(&bytes).into_owned();
    Ok(if start > 0 {
        text.split_once('\n').map(|(_, rest)| rest.to_owned()).unwrap_or_default()
    } else {
        text
    })
}

fn unescape(text: &str) -> String {
    text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
}

/// The text of `<log4j:{tag}>` inside an event: every CDATA section joined (log4j splits a
/// message containing `]]>` into several), or the escaped text when there is no CDATA.
fn element_text(block: &str, tag: &str) -> Option<String> {
    let open = format!("<log4j:{tag}>");
    let close = format!("</log4j:{tag}>");
    let start = block.find(&open)? + open.len();
    let end = start + block[start..].find(&close)?;
    let inner = &block[start..end];
    if !inner.contains("<![CDATA[") {
        return Some(unescape(inner));
    }
    let mut out = String::new();
    let mut rest = inner;
    while let Some(s) = rest.find("<![CDATA[") {
        let body = &rest[s + 9..];
        let Some(e) = body.find("]]>") else { break };
        out.push_str(&body[..e]);
        rest = &body[e + 3..];
    }
    Some(out)
}

fn attribute(head: &str, name: &str) -> Option<String> {
    let key = format!(" {name}=\"");
    let start = head.find(&key)? + key.len();
    let end = start + head[start..].find('"')?;
    Some(unescape(&head[start..end]))
}

fn push_plain(out: &mut String, text: &str) {
    for line in text.lines().map(str::trim_end).filter(|l| !l.trim().is_empty()) {
        out.push_str(line);
        out.push('\n');
    }
}

/// Converts log4j XML console output into ordinary `[thread/LEVEL] logger: message` lines.
/// Anything outside an XML event (for example JVM errors) passes through unchanged, and an event
/// cut off by a crash is dropped rather than shown as raw XML.
pub fn render_log4j(text: &str) -> String {
    const END: &str = "</log4j:Event>";
    let mut out = String::with_capacity(text.len() / 2);
    let mut rest = text;
    while let Some(start) = rest.find("<log4j:Event") {
        push_plain(&mut out, &rest[..start]);
        let Some(length) = rest[start..].find(END) else {
            rest = "";
            break;
        };
        let block = &rest[start..start + length];
        let head = &block[..block.find('>').unwrap_or(block.len())];
        let level = attribute(head, "level").unwrap_or_else(|| "INFO".into());
        let thread = attribute(head, "thread").unwrap_or_default();
        let logger = attribute(head, "logger").map(|l| l.rsplit('.').next().unwrap_or_default().to_owned()).unwrap_or_default();
        let message = element_text(block, "Message").unwrap_or_default();
        out.push_str(&format!("[{thread}/{level}]"));
        if !logger.is_empty() {
            out.push_str(&format!(" {logger}"));
        }
        out.push_str(": ");
        out.push_str(message.trim_end());
        out.push('\n');
        if let Some(throwable) = element_text(block, "Throwable") {
            push_plain(&mut out, &throwable);
        }
        rest = &rest[start + length + END.len()..];
    }
    push_plain(&mut out, rest);
    out
}

/// Why the game stopped when a mod's mixin failed to apply: the known cause a named mod is behind (`summarize_with_mods`).
const MOD_FAILED: &str = "A mod failed to load. It may not support this Minecraft version; try switching off recently added mods.";

/// Graphics drawn by the CPU instead of the graphics card: a missing or broken GPU driver, on Linux most often.
const SOFTWARE_RENDERING: &str = "Minecraft's graphics ran on the CPU instead of your graphics card, so it was very slow. Update your graphics drivers; on Linux, install your distribution's Mesa OpenGL and Vulkan drivers (or the NVIDIA driver). If you use the Flint AppImage, try the .deb package instead.";

/// Known causes of failed starts, matched against the log and crash report. The first match wins.
const KNOWN: &[(&[&str], &str)] = &[
    (
        &["Could not reserve enough space for object heap", "Invalid maximum heap size", "Initial heap size set to a larger value"],
        "Java couldn't reserve the memory set in Settings. Lower the memory setting and try again.",
    ),
    (&["java.lang.OutOfMemoryError"], "Minecraft ran out of memory. Give it more memory in Settings, or remove some mods."),
    (
        &["UnsupportedClassVersionError", "compiled by a more recent version of the Java Runtime"],
        "The Java runtime is too old for this version of Minecraft or one of its mods. Use Flint's managed Java or a newer Java.",
    ),
    (
        &["Incompatible mods found", "Incompatible mod set", "Mod resolution failed", "requires version", "Missing dependency"],
        "Fabric found mods that can't run together or are missing a dependency. Open the log to see which ones, then update or remove them.",
    ),
    (
        &["Mixin apply failed", "MixinApplyError", "InvalidMixinException", "MixinTransformerError"],
        MOD_FAILED,
    ),
    // Mesa's CPU renderers (llvmpipe for OpenGL, lavapipe for Vulkan, softpipe), SwiftShader, and Mesa failing to load the
    // GPU driver (most often because a library from elsewhere, such as an AppImage's, is in its way). Checked before the
    // general graphics failure below, which this one explains.
    (
        &["llvmpipe", "lavapipe", "softpipe", "SwiftShader", "Software Rasterizer", "MESA-LOADER: failed to open"],
        SOFTWARE_RENDERING,
    ),
    (
        &["GLFW error", "Failed to create the GLFW window", "Pixel format not accelerated", "Couldn't set pixel format", "WGL: The driver does not appear to support OpenGL", "Unable to initialise OpenGL"],
        "Minecraft couldn't start its graphics. Make sure your graphics drivers are up to date.",
    ),
    (&["Could not create the Java Virtual Machine", "Unrecognized option"], "Java refused the launch settings. Check the custom Java path and memory in Settings."),
];

/// The `Description:` line of a Minecraft crash report.
pub fn crash_description(report: &str) -> Option<String> {
    report
        .lines()
        .find_map(|l| l.trim().strip_prefix("Description:"))
        .map(|d| d.trim().to_owned())
        .filter(|d| !d.is_empty())
}

/// Fabric's own reasons for refusing to start, from the "More details" list it logs ("Mod 'AppleSkin' (appleskin)
/// 3.0.8 requires any version of fabric-api, which is missing!"), in plain words: the mod's name, without ids,
/// version and exclamation mark.
pub fn fabric_reasons(log: &str) -> Vec<String> {
    log.lines()
        .filter_map(|line| line.trim_start().strip_prefix("- Mod '"))
        // "recommends" and "suggests" lines are Fabric's advice, never why it stopped.
        .filter(|rest| !rest.contains(" recommends ") && !rest.contains(" suggests "))
        .filter_map(|rest| {
            let (name, rest) = rest.split_once("' (")?;
            // "(appleskin) 3.0.8+mc1.21.11 requires …": skip the id and the version.
            let (_, rest) = rest.split_once(") ")?;
            let (_, reason) = rest.split_once(' ')?;
            let reason = reason.trim_end_matches('!').replace(", which is missing", ", which isn't in this profile");
            Some(format!("{name} {reason}"))
        })
        .collect()
}

/// A short, player-facing explanation of why the game stopped.
pub fn summarize(log: &str, crash: Option<&str>, exit: Option<i32>, during_startup: bool) -> String {
    summarize_with_mods(log, crash, exit, during_startup, &[])
}

/// `summarize`, plus the mods from the profile's `mods` folder that the crash names (`suspected_mods`) when the cause is a
/// crash or a mod failing to load, rather than memory, Java or graphics.
pub fn summarize_with_mods(log: &str, crash: Option<&str>, exit: Option<i32>, during_startup: bool, mods: &[ModJar]) -> String {
    let haystack = |needle: &str| log.contains(needle) || crash.is_some_and(|c| c.contains(needle));
    // Fabric names exactly which mods it refused and why; say that rather than the general explanation below.
    let reasons = fabric_reasons(log);
    if !reasons.is_empty() {
        let more = if reasons.len() > 2 { format!(" (and {} more; the log lists them all)", reasons.len() - 2) } else { String::new() };
        return format!("Fabric couldn't start this profile: {}{more}.", reasons.iter().take(2).cloned().collect::<Vec<_>>().join("; "));
    }
    let suspects = || suspects_sentence(&suspected_mods(log, crash, mods));
    for (needles, explanation) in KNOWN {
        if needles.iter().any(|n| haystack(n)) {
            return if *explanation == MOD_FAILED { format!("{explanation}{}", suspects()) } else { (*explanation).to_owned() };
        }
    }
    let how = match exit {
        Some(code) => format!("exit code {code}"),
        None => "stopped by the system".to_owned(),
    };
    let meaning = exit.and_then(exit_meaning).map(|m| format!(" {m}")).unwrap_or_default();
    match crash.and_then(crash_description) {
        Some(description) => format!("Minecraft crashed: {description} ({how}).{}", suspects()),
        None if during_startup => format!("Minecraft closed while starting ({how}).{meaning}{}", suspects()),
        None => format!("Minecraft closed unexpectedly ({how}).{meaning}{}", suspects()),
    }
}

/// What a Windows exit code that Java itself never returns says about why the game closed. Java exits with a small
/// number (Minecraft's own crash is -1, with a crash report), so these large codes come from Windows ending the process.
fn exit_meaning(code: i32) -> Option<&'static str> {
    match code as u32 {
        // STATUS_ACCESS_VIOLATION: native code (most often the graphics driver) touched memory it doesn't own.
        0xC000_0005 => Some("This code means native code crashed, most often the graphics driver: updating the graphics driver usually fixes it."),
        // STATUS_STACK_BUFFER_OVERRUN, which is also what a fail-fast in a driver or native library reports.
        0xC000_0409 => Some("This code means a driver or native library stopped the game after an error: updating the graphics driver usually fixes it."),
        // Windows' "not responding" dialog: the program was closed after it hung.
        0xCFFF_FFFF => Some("Windows closed it after it stopped responding."),
        _ => None,
    }
}

/// Mixin's injector kinds, as they prefix the methods they add to a class.
const INJECTOR_KINDS: &[&str] = &[
    "handler",
    "redirect",
    "modify",
    "localvar",
    "constant",
    "wrapOperation",
    "wrapWithCondition",
    "modifyExpressionValue",
    "modifyReturnValue",
    "modifyReceiver",
    "modifyVariable",
];

fn is_id_char(c: char) -> bool {
    c.is_ascii_alphanumeric() || c == '_' || c == '-'
}

/// Mod ids a stack trace or a mixin error names, in the order they first appear. Fabric's Mixin gives every injected
/// method the id of the mod it came from (`handler$zza000$sodium$onRender`; likewise `redirect$`, `modify$`,
/// `wrapOperation$`…), and its errors say which mod a failing mixin is `from mod <id>`.
fn named_mod_ids(text: &str) -> Vec<String> {
    let mut ids: Vec<String> = Vec::new();
    let mut push = |id: &str| {
        if !id.is_empty() && !ids.iter().any(|known| known == id) {
            ids.push(id.to_owned());
        }
    };
    for line in text.lines() {
        // `…class_757.handler$zza000$sodium$onRender(…)`: the id follows the injector kind and its 6-character unique part.
        let mut rest = line;
        while let Some(at) = rest.find('$') {
            let kind = rest[..at].rsplit(|c: char| !c.is_ascii_alphanumeric()).next().unwrap_or("");
            let after = &rest[at + 1..];
            if INJECTOR_KINDS.contains(&kind) {
                let mut parts = after.splitn(3, '$');
                if let (Some(unique), Some(id), Some(_)) = (parts.next(), parts.next(), parts.next()) {
                    if unique.len() == 6 && unique.chars().all(|c| c.is_ascii_alphanumeric()) && id.chars().all(is_id_char) {
                        push(id);
                    }
                }
            }
            rest = after;
        }
        // `… sodium.mixins.json:features.SomeMixin from mod sodium -> …`
        let mut rest = line;
        while let Some(at) = rest.find(" from mod ") {
            let after = &rest[at + " from mod ".len()..];
            let id: String = after.chars().take_while(|c| is_id_char(*c)).collect();
            push(&id);
            rest = after;
        }
    }
    ids
}

/// Mods never named as suspects: the game, the loader and the libraries every mod runs through, and Flint itself, which a
/// player can't switch off from the profile (its hooks sit in most rendering stacks without being the cause).
fn never_suspected(id: &str) -> bool {
    matches!(id, "minecraft" | "java" | "fabricloader" | "fabric" | "fabric-api" | "mixinextras" | "flintclient") || id.starts_with("fabric-")
}

/// The display names of the mods in `mods` (the profile's `mods` folder) that the crash report names, or without one the
/// log's errors and stack lines (not its warnings: Fabric warns "from mod" about harmless optional targets): at most three,
/// each once, in the order the crash names them.
pub fn suspected_mods(log: &str, crash: Option<&str>, mods: &[ModJar]) -> Vec<String> {
    if mods.is_empty() {
        return Vec::new();
    }
    let text = match crash {
        Some(report) => report.to_owned(),
        None => log
            .lines()
            .filter(|l| l.contains("/ERROR]") || l.contains("/FATAL]") || l.starts_with("\tat ") || l.starts_with("Caused by"))
            .collect::<Vec<_>>()
            .join("\n"),
    };
    let mut names: Vec<String> = Vec::new();
    for id in named_mod_ids(&text).iter().filter(|id| !never_suspected(id)) {
        let Some(jar) = mods.iter().find(|m| m.ids().any(|known| known == id)) else { continue };
        if !names.contains(&jar.name) {
            names.push(jar.name.clone());
        }
    }
    names.truncate(3);
    names
}

/// " Mods named in the crash: Sodium and Iris. Update them or switch them off first.", or nothing.
fn suspects_sentence(names: &[String]) -> String {
    match names {
        [] => String::new(),
        [one] => format!(" Mod named in the crash: {one}. Update it or switch it off first."),
        [init @ .., last] => format!(" Mods named in the crash: {} and {last}. Update them or switch them off first.", init.join(", ")),
    }
}

/// The most useful lines for someone diagnosing a failure: the last errors and stack traces in
/// the log, preceded by the crash report's description. Tokens are redacted.
pub fn details(log: &str, crash: Option<(&str, &str)>) -> String {
    let lines: Vec<&str> = log.lines().collect();
    let interesting = |l: &str| {
        l.contains("/ERROR]") || l.contains("/FATAL]") || l.contains("/WARN]") || l.starts_with("\tat ") || l.starts_with("Caused by") || l.contains("Exception") || l.contains("Error:")
    };
    let mut picked: Vec<&str> = lines.iter().copied().filter(|l| interesting(l)).collect();
    if picked.is_empty() {
        picked = lines.iter().rev().take(25).rev().copied().collect();
    }
    let mut out = String::new();
    if let Some((name, report)) = crash {
        out.push_str(&format!("Crash report: {name}\n"));
        if let Some(description) = crash_description(report) {
            out.push_str(&format!("Description: {description}\n"));
        }
        out.push('\n');
    }
    for line in picked.iter().rev().take(40).collect::<Vec<_>>().into_iter().rev() {
        out.push_str(line);
        out.push('\n');
    }
    let mut out = redact(&out);
    if out.len() > DETAIL_LIMIT {
        let cut = out.len() - DETAIL_LIMIT;
        let boundary = (cut..out.len()).find(|i| out.is_char_boundary(*i)).unwrap_or(out.len());
        out = format!("…\n{}", &out[boundary..]);
    }
    out
}

/// The newest crash report written since `since`, as (file name, text).
pub fn new_crash_report(game_dir: &Path, since: SystemTime) -> Option<(String, String)> {
    let entries = std::fs::read_dir(game_dir.join("crash-reports")).ok()?;
    let newest = entries
        .flatten()
        .filter_map(|e| Some((e.metadata().ok()?.modified().ok()?, e)))
        .filter(|(modified, _)| *modified >= since)
        .max_by_key(|(modified, _)| *modified)?;
    // Bytes, read leniently: 1.8.9 on Java 8 writes its report in the system code page (a "ö" in a Windows user's folder
    // isn't UTF-8), and the 256 KiB cut can split a character; strict UTF-8 dropped the whole report then.
    let mut bytes = Vec::new();
    std::fs::File::open(newest.1.path()).ok()?.take(256 * 1024).read_to_end(&mut bytes).ok()?;
    Some((newest.1.file_name().to_string_lossy().into_owned(), String::from_utf8_lossy(&bytes).into_owned()))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn fabrics_own_reasons_are_said_in_plain_words() {
        // As Fabric Loader 0.19 logged them for a 1.21.11 profile copied from another launcher without Fabric API.
        let log = "[00:05:02] [main/ERROR]: Incompatible mods found!
More details:
	 - Mod 'AppleSkin' (appleskin) 3.0.8+mc1.21.11 requires any version of fabric-api, which is missing!
	 - Mod 'Continuity' (continuity) 3.0.1-beta.1+1.21.11 requires version 0.140.0 or later of fabric-api, which is missing!
	 - Mod 'Capes' (capes) 1.5.10+1.21.11 requires any version of fabric, which is missing!
";
        assert_eq!(fabric_reasons(log)[1], "Continuity requires version 0.140.0 or later of fabric-api, which isn't in this profile");
        assert_eq!(
            summarize(log, None, Some(1), true),
            "Fabric couldn't start this profile: AppleSkin requires any version of fabric-api, which isn't in this profile; Continuity requires version 0.140.0 or later of fabric-api, which isn't in this profile (and 1 more; the log lists them all)."
        );
        assert!(fabric_reasons("[main/INFO]: Loading 40 mods").is_empty());
    }

    const XML: &str = r#"<log4j:Event logger="net.minecraft.client.Minecraft" timestamp="1791917449086" level="INFO" thread="Render thread">
  <log4j:Message><![CDATA[Setting user: Steve]]></log4j:Message>
</log4j:Event>
<log4j:Event logger="FabricLoader" timestamp="1791917449087" level="ERROR" thread="main">
  <log4j:Message><![CDATA[Incompatible mods found!]]></log4j:Message>
  <log4j:Throwable><![CDATA[net.fabricmc.loader.impl.FormattedException: Mod resolution failed
	at net.fabricmc.loader.impl.FabricLoaderImpl.load(FabricLoaderImpl.java:198)
]]></log4j:Throwable>
</log4j:Event>
"#;

    #[test]
    fn renders_log4j_events_as_plain_lines() {
        let text = render_log4j(XML);
        assert!(!text.contains("<log4j"), "no XML may remain: {text}");
        assert!(text.contains("[Render thread/INFO] Minecraft: Setting user: Steve"));
        assert!(text.contains("[main/ERROR] FabricLoader: Incompatible mods found!"));
        assert!(text.contains("\tat net.fabricmc.loader.impl.FabricLoaderImpl.load"));
    }

    #[test]
    fn keeps_plain_jvm_output_and_drops_a_truncated_event() {
        let raw = "Error: Could not create the Java Virtual Machine.\n<log4j:Event logger=\"x\" level=\"INFO\" thread=\"main\">\n  <log4j:Message><![CDATA[half";
        let text = render_log4j(raw);
        assert_eq!(text, "Error: Could not create the Java Virtual Machine.\n");
    }

    #[test]
    fn joins_split_cdata_and_unescapes_text() {
        let raw = "<log4j:Event logger=\"a\" level=\"WARN\" thread=\"t\"><log4j:Message><![CDATA[a]]]]><![CDATA[>b]]></log4j:Message></log4j:Event>\n<log4j:Event logger=\"a\" level=\"INFO\" thread=\"t\"><log4j:Message>1 &lt; 2 &amp; 3</log4j:Message></log4j:Event>";
        let text = render_log4j(raw);
        assert!(text.contains(": a]]>b"), "{text}");
        assert!(text.contains(": 1 < 2 & 3"), "{text}");
    }

    #[test]
    fn explains_common_failures() {
        assert!(summarize("java.lang.OutOfMemoryError: Java heap space", None, Some(1), true).contains("ran out of memory"));
        assert!(summarize("Error: Could not reserve enough space for object heap", None, Some(1), true).contains("Lower the memory"));
        assert!(summarize(&render_log4j(XML), None, Some(1), true).contains("Fabric found mods"));
        assert!(summarize("UnsupportedClassVersionError: x has been compiled by a more recent version of the Java Runtime", None, Some(1), true).contains("too old"));
        assert!(summarize("[Render thread/ERROR]: GLFW error 65543", None, Some(1), true).contains("graphics"));
    }

    #[test]
    fn graphics_on_the_cpu_are_explained() {
        let logs = [
            "[Render thread/INFO]: Backend library: LWJGL version 3.3.3\n[Render thread/INFO]: OpenGL: llvmpipe (LLVM 17.0.6, 256 bits) GL version 4.5 (Core Profile) Mesa 24.0.5",
            "MESA-LOADER: failed to open radeonsi: /tmp/.mount_Flint/usr/lib/libLLVM-17.so.1: version `LLVM_17' not found (search paths /usr/lib/x86_64-linux-gnu/dri)",
            "[Render thread/INFO]: Vulkan device: lavapipe",
            "Renderer: SwiftShader Device (Subzero)",
            "Renderer: Software Rasterizer",
            "Renderer: softpipe",
        ];
        for log in logs {
            let message = summarize(log, None, Some(1), true);
            assert!(message.contains("ran on the CPU") && message.contains("drivers") && message.contains(".deb"), "{log}: {message}");
        }
        // In a crash report too, and ahead of the general graphics failure it causes.
        let crash = "---- Minecraft Crash Report ----\nDescription: Initializing game\n\n-- System Details --\n\tGraphics card #0 name: llvmpipe";
        assert!(summarize("[Render thread/ERROR]: GLFW error 65543", Some(crash), Some(1), true).contains("ran on the CPU"));
        // A real graphics card is not mistaken for it.
        assert!(!summarize("OpenGL: AMD Radeon RX 7800 XT (radeonsi, navi32, LLVM 17.0.6) GL version 4.6", None, Some(1), true).contains("CPU"));
        assert!(summarize("[Render thread/ERROR]: GLFW error 65543", None, Some(1), true).contains("couldn't start its graphics"));
    }

    #[test]
    fn falls_back_to_crash_description_or_exit_code() {
        let report = "---- Minecraft Crash Report ----\nTime: now\nDescription: Rendering overlay\n\njava.lang.NullPointerException";
        assert_eq!(summarize("", Some(report), Some(-1), false), "Minecraft crashed: Rendering overlay (exit code -1).");
        assert_eq!(summarize("", None, Some(1), true), "Minecraft closed while starting (exit code 1).");
        assert_eq!(summarize("", None, None, false), "Minecraft closed unexpectedly (stopped by the system).");
    }

    #[test]
    fn windows_crash_codes_are_explained() {
        // 0xC0000005, as Java's exit code reads it.
        let access = summarize("", None, Some(-1_073_741_819), false);
        assert!(access.starts_with("Minecraft closed unexpectedly (exit code -1073741819). This code means native code crashed"), "{access}");
        assert!(summarize("", None, Some(-805_306_369), false).ends_with("Windows closed it after it stopped responding."));
        assert!(summarize("", None, Some(-1_073_740_791), true).contains("updating the graphics driver"));
        // Ordinary codes stay as they were.
        assert_eq!(summarize("", None, Some(1), false), "Minecraft closed unexpectedly (exit code 1).");
    }

    fn jar(id: &str, name: &str) -> ModJar {
        ModJar { id: id.into(), name: name.into(), file: format!("{id}.jar"), ..Default::default() }
    }

    #[test]
    fn crashes_name_the_mods_in_their_stack() {
        let mods = [jar("sodium", "Sodium"), jar("iris", "Iris"), jar("flintclient", "Flint"), jar("appleskin", "AppleSkin")];
        let report = "---- Minecraft Crash Report ----\nDescription: Rendering entity in world\n\njava.lang.NullPointerException: x\n\
\tat net.minecraft.class_757.handler$zza000$flintclient$onRender(class_757.java:10)\n\
\tat net.minecraft.class_757.handler$bcd123$iris$beforeRender(class_757.java:12)\n\
\tat net.minecraft.class_757.wrapOperation$aaa000$sodium$draw(class_757.java:14)\n\
\tat net.minecraft.class_757.redirect$xyz999$fabric-rendering-v1$call(class_757.java:16)\n\
\tat net.minecraft.class_757.handler$bcd124$iris$again(class_757.java:18)\n";
        assert_eq!(suspected_mods("", Some(report), &mods), vec!["Iris", "Sodium"]);
        assert_eq!(
            summarize_with_mods("", Some(report), Some(-1), false, &mods),
            "Minecraft crashed: Rendering entity in world (exit code -1). Mods named in the crash: Iris and Sodium. Update them or switch them off first."
        );
        // Without the profile's mods (Repair's use), the message is unchanged.
        assert_eq!(summarize("", Some(report), Some(-1), false), "Minecraft crashed: Rendering entity in world (exit code -1).");
    }

    #[test]
    fn a_failed_mixin_names_its_mod_but_warnings_do_not() {
        let mods = [jar("sodium", "Sodium"), jar("appleskin", "AppleSkin")];
        let log = "[main/WARN]: @Mixin target x was not found appleskin.mixins.json:HudMixin from mod appleskin\n\
[main/ERROR]: Mixin apply failed sodium.mixins.json:core.MixinWindow from mod sodium -> net.minecraft.class_1041\n";
        assert_eq!(
            summarize_with_mods(log, None, Some(1), true, &mods),
            "A mod failed to load. It may not support this Minecraft version; try switching off recently added mods. Mod named in the crash: Sodium. Update it or switch it off first."
        );
        // Mods that aren't in the profile's folder (the game, the loader) are never named.
        assert!(suspected_mods("[main/ERROR]: x from mod minecraft\n[main/ERROR]: y from mod lithium", None, &mods).is_empty());
        // Memory and Java causes don't blame mods.
        assert!(!summarize_with_mods("java.lang.OutOfMemoryError\n[main/ERROR]: from mod sodium", None, Some(1), false, &mods).contains("Sodium"));
    }

    #[test]
    fn details_are_redacted_and_bounded() {
        let token = format!("eyJ{}.{}.{}", "a".repeat(30), "b".repeat(30), "c".repeat(30));
        let log = format!("[main/ERROR]: boom --accessToken {token}\n[main/ERROR]: leaked {token}\n");
        let out = details(&log, Some(("crash-1.txt", "Description: Boom")));
        assert!(!out.contains(&token), "{out}");
        assert!(out.contains("Crash report: crash-1.txt") && out.contains("Description: Boom"));
        let long = "[main/ERROR]: ".to_owned() + &"x".repeat(9000);
        assert!(details(&long, None).len() <= DETAIL_LIMIT + 8);
    }

    #[test]
    fn reads_only_the_tail_from_a_line_boundary() {
        let dir = crate::core::TestDir::new();
        let path = dir.0.join("log.txt");
        std::fs::write(&path, "first line\nsecond line\nthird line\n").unwrap();
        assert_eq!(read_tail(&path, 1024).unwrap(), "first line\nsecond line\nthird line\n");
        assert_eq!(read_tail(&path, 15).unwrap(), "third line\n");
    }

    #[test]
    fn finds_only_crash_reports_written_after_launch() {
        let dir = crate::core::TestDir::new();
        let reports = dir.0.join("crash-reports");
        std::fs::create_dir_all(&reports).unwrap();
        std::fs::write(reports.join("crash-old.txt"), "Description: old").unwrap();
        let since = SystemTime::now() + std::time::Duration::from_secs(3600);
        assert!(new_crash_report(&dir.0, since).is_none());
        let (name, text) = new_crash_report(&dir.0, SystemTime::UNIX_EPOCH).unwrap();
        assert_eq!(name, "crash-old.txt");
        assert_eq!(crash_description(&text).as_deref(), Some("old"));
    }

    #[test]
    fn a_crash_report_in_the_system_code_page_is_still_read() {
        let dir = crate::core::TestDir::new();
        let reports = dir.0.join("crash-reports");
        std::fs::create_dir_all(&reports).unwrap();
        // "C:\Users\Jöhn" as Java 8 writes it on a Windows-1252 system: 0xF6 is not UTF-8.
        std::fs::write(reports.join("crash-1.txt"), b"Description: Initializing game\nat C:\\Users\\J\xF6hn\\x\n").unwrap();
        let (_, text) = new_crash_report(&dir.0, SystemTime::UNIX_EPOCH).unwrap();
        assert_eq!(crash_description(&text).as_deref(), Some("Initializing game"));
    }
}
