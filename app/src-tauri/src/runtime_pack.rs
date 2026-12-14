//! The layout of the packed game runtime jars (`flint-runtimes.br`), shared by build.rs (which writes it and unpacks it
//! again to check it) and runtime.rs (which unpacks a line at launch). No dependencies beyond std: the brotli decoder is
//! handed in as a reader.
//!
//! The nine lines' jars are stored (uncompressed) zips of about 13 MB each, and most of their files are the same on
//! every line: Flint's fonts, textures, catalog and the classes that don't touch Minecraft. Packing the jars one after
//! another left brotli to find each of those again in the previous 32 MiB (a little over two jars), so lines further
//! apart (26.3 and 1.21.x, 1.8.9 and 1.19) carried their own copy. Here each file's bytes are in the stream once: a
//! line's part lists where its jar copies a file an earlier part (or itself) already holds, and carries only the rest.
//!
//! Stream (before brotli), the media part (LEAD_PARTS: the jars' sounds and images, each once), then one part per line in
//! pack order, every part laid out the same:
//! - `u32` LE: the number of steps,
//! - the steps, each three `u32` LE: `literal`, `from`, `copied`: the jar's next `literal` bytes come from this part's
//!   own bytes (in order), then `copied` bytes from `from`, an offset into the parts' own bytes so far (every part's own
//!   bytes, one after another: the offsets never count the step lists);
//! - this part's own bytes (the sum of its steps' `literal`).

use std::io::Read;

// The packing half (SHARED_MIN, write_part, split) is build.rs's; the app only unpacks.

/// Parts before the first line's: the media part (build.rs: the jars' sounds and images, each once, which the lines'
/// parts copy). Line `n` in pack order is part `n + LEAD_PARTS`.
pub const LEAD_PARTS: usize = 1;

/// Files smaller than this are left in place: a step costs 12 bytes, and brotli finds short repeats nearby anyway.
#[cfg_attr(not(test), allow(dead_code))]
pub const SHARED_MIN: usize = 64;

/// One step of a line's jar: `literal` bytes of the part's own, then `copied` bytes from `from`.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Step {
    pub literal: u32,
    pub from: u32,
    pub copied: u32,
}

/// Unpacks the jar of the part at `index` from the (brotli-decoded) stream `stream`, reading only up to the end of that
/// part. `expected` is the jar's size, as recorded when it was packed.
pub fn unpack_part(mut stream: impl Read, index: usize, expected: usize) -> Result<Vec<u8>, String> {
    let mut own: Vec<u8> = Vec::new();
    for part in 0..=index {
        let steps = read_steps(&mut stream)?;
        let literal: usize = steps.iter().map(|s| s.literal as usize).sum();
        let start = own.len();
        own.try_reserve(literal).map_err(|e| e.to_string())?;
        own.resize(start + literal, 0);
        stream.read_exact(&mut own[start..]).map_err(|_| "the packed jars end early".to_string())?;
        if part < index {
            continue;
        }
        let mut jar = Vec::with_capacity(expected);
        let mut at = start;
        for step in steps {
            let (literal, from, copied) = (step.literal as usize, step.from as usize, step.copied as usize);
            jar.extend_from_slice(&own[at..at + literal]);
            at += literal;
            let copy = own.get(from..from + copied).ok_or("a packed jar copies from beyond what was unpacked")?;
            jar.extend_from_slice(copy);
        }
        if jar.len() != expected {
            return Err(format!("the jar unpacked to {} bytes, not {expected}", jar.len()));
        }
        return Ok(jar);
    }
    unreachable!("the loop returns at its last part")
}

fn read_word(stream: &mut impl Read) -> Result<u32, String> {
    let mut word = [0u8; 4];
    stream.read_exact(&mut word).map_err(|_| "the packed jars end early".to_string())?;
    Ok(u32::from_le_bytes(word))
}

fn read_steps(stream: &mut impl Read) -> Result<Vec<Step>, String> {
    let count = read_word(stream)? as usize;
    // A jar has a few thousand files, so a few thousand steps; a damaged count can't ask for gigabytes.
    if count > 1 << 20 {
        return Err("a packed jar lists too many steps".into());
    }
    let mut steps = Vec::with_capacity(count);
    for _ in 0..count {
        steps.push(Step { literal: read_word(stream)?, from: read_word(stream)?, copied: read_word(stream)? });
    }
    Ok(steps)
}

/// Writes one part: the steps, then the part's own bytes.
#[cfg_attr(not(test), allow(dead_code))]
pub fn write_part(out: &mut Vec<u8>, steps: &[Step], own: &[u8]) {
    out.extend_from_slice(&(steps.len() as u32).to_le_bytes());
    for step in steps {
        for word in [step.literal, step.from, step.copied] {
            out.extend_from_slice(&word.to_le_bytes());
        }
    }
    out.extend_from_slice(own);
}

/// Splits `jar` into steps given its files' byte ranges (`files`: start and length of each file's data, in any order)
/// and the files already in the stream (`known`: a file's content key → its offset in the parts' own bytes, of which
/// `own_before` came before this part). Files met for the first time are added to `known`. Returns the steps and the
/// part's own bytes.
#[cfg_attr(not(test), allow(dead_code))]
pub fn split<K: Eq + std::hash::Hash>(
    jar: &[u8],
    files: &[(usize, usize)],
    known: &mut std::collections::HashMap<K, usize>,
    own_before: usize,
    key: impl Fn(&[u8]) -> K,
) -> (Vec<Step>, Vec<u8>) {
    let mut ranges: Vec<(usize, usize)> = files.iter().copied().filter(|&(_, len)| len >= SHARED_MIN).collect();
    ranges.sort_unstable();
    let mut steps = Vec::new();
    let mut own = Vec::new();
    let mut at = 0; // the first byte of `jar` not yet in a step or in `own`
    for (start, len) in ranges {
        if start < at || start + len > jar.len() {
            continue; // overlapping or out of range: leave it in place
        }
        let k = key(&jar[start..start + len]);
        if let Some(&from) = known.get(&k) {
            own.extend_from_slice(&jar[at..start]);
            steps.push(Step { literal: (start - at) as u32, from: from as u32, copied: len as u32 });
            at = start + len;
        } else {
            // It lands in `own` after the bytes already there and the ones still pending before it.
            known.insert(k, own_before + own.len() + (start - at));
        }
    }
    own.extend_from_slice(&jar[at..]);
    steps.push(Step { literal: (jar.len() - at) as u32, from: 0, copied: 0 });
    (steps, own)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashMap;

    #[test]
    fn jars_sharing_files_unpack_to_exactly_themselves() {
        let file_a: Vec<u8> = (0..200u32).map(|i| (i * 7) as u8).collect();
        let file_b: Vec<u8> = (0..300u32).map(|i| (i * 13 + 1) as u8).collect();
        let small = b"tiny".to_vec();
        // jar 1: hdr a hdr small hdr b tail; jar 2: hdr b hdr a (twice) hdr small; jar 3: empty (a line not built)
        let mut j1 = b"H1".to_vec();
        let a1 = (j1.len(), file_a.len());
        j1.extend(&file_a);
        j1.extend(b"H2");
        let s1 = (j1.len(), small.len());
        j1.extend(&small);
        j1.extend(b"H3");
        let b1 = (j1.len(), file_b.len());
        j1.extend(&file_b);
        j1.extend(b"END");
        let mut j2 = b"X".to_vec();
        let b2 = (j2.len(), file_b.len());
        j2.extend(&file_b);
        let a2 = (j2.len(), file_a.len());
        j2.extend(&file_a);
        let a3 = (j2.len(), file_a.len());
        j2.extend(&file_a);
        j2.extend(&small);
        type Jar = (Vec<u8>, Vec<(usize, usize)>);
        let jars: Vec<Jar> = vec![(j1, vec![b1, s1, a1]), (j2, vec![a2, b2, a3]), (Vec::new(), vec![])];

        let mut stream = Vec::new();
        let mut known = HashMap::new();
        let mut own_total = 0;
        let mut own_sizes = Vec::new();
        for (jar, files) in &jars {
            let (steps, own) = split(jar, files, &mut known, own_total, |b| b.to_vec());
            own_total += own.len();
            own_sizes.push(own.len());
            write_part(&mut stream, &steps, &own);
        }
        // Each shared file is in the stream once: the second jar carries only its header byte and the short file.
        assert_eq!(own_sizes[1], 1 + small.len());
        for (index, (jar, _)) in jars.iter().enumerate() {
            assert_eq!(&unpack_part(stream.as_slice(), index, jar.len()).unwrap(), jar, "jar {index}");
        }
        assert!(unpack_part(&stream[..stream.len() - 1], 2, 0).is_err(), "a cut stream is an error");
        assert!(unpack_part(&stream[..20], 0, jars[0].0.len()).is_err(), "a cut stream is an error");
        assert!(unpack_part(stream.as_slice(), 0, jars[0].0.len() + 1).is_err(), "a size mismatch is an error");
    }
}
