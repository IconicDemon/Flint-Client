//! Minecraft's SRV lookup: a server named `example.net` without a port may live at whatever `_minecraft._tcp.example.net`
//! points to (another host and port), as the game itself resolves it. Windows asks its own resolver (DnsQuery_W, the
//! system's DNS settings, VPNs included); macOS and Linux send one standard query to the first name server in
//! /etc/resolv.conf. No other DNS service is ever asked. Any failure is "no record": the address is then used as written.

use std::time::Duration;

pub const TIMEOUT: Duration = Duration::from_secs(2);
const SRV: u16 = 33;
const MAX_RECORDS: usize = 32;

#[derive(Clone, Debug, PartialEq)]
pub struct Record {
    pub target: String,
    pub port: u16,
    pub priority: u16,
    pub weight: u16,
}

/// Where `host`'s Minecraft SRV record points: `(host, port)`, or None (no record, an IP address, a lookup failure).
pub async fn lookup(host: &str) -> Option<(String, u16)> {
    if host.parse::<std::net::IpAddr>().is_ok() || !host.contains('.') || host.eq_ignore_ascii_case("localhost") {
        return None;
    }
    let name = format!("_minecraft._tcp.{}", host.trim_end_matches('.'));
    let records = tokio::time::timeout(TIMEOUT, query(name)).await.ok()??;
    best(records)
}

/// The record to use: the lowest priority, then the highest weight. A target that isn't a plain host name is skipped.
pub fn best(mut records: Vec<Record>) -> Option<(String, u16)> {
    records.retain(|r| {
        let t = r.target.trim_end_matches('.');
        r.port > 0 && !t.is_empty() && t.len() <= 253 && t.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'.')
    });
    records.sort_by(|a, b| a.priority.cmp(&b.priority).then(b.weight.cmp(&a.weight)));
    records.first().map(|r| (r.target.trim_end_matches('.').to_ascii_lowercase(), r.port))
}

#[cfg(windows)]
async fn query(name: String) -> Option<Vec<Record>> {
    tokio::task::spawn_blocking(move || windows_query(&name)).await.ok()?
}

#[cfg(windows)]
fn windows_query(name: &str) -> Option<Vec<Record>> {
    use windows_sys::Win32::NetworkManagement::Dns::{DnsFree, DnsFreeRecordList, DnsQuery_W, DNS_QUERY_STANDARD, DNS_RECORDA, DNS_RECORDW, DNS_TYPE_SRV};
    let wide: Vec<u16> = name.encode_utf16().chain(Some(0)).collect();
    let mut results: *mut DNS_RECORDA = std::ptr::null_mut();
    // SAFETY: `wide` is NUL-terminated and outlives the call; `results` receives a list Windows allocated, freed below.
    let status = unsafe { DnsQuery_W(wide.as_ptr(), DNS_TYPE_SRV, DNS_QUERY_STANDARD, std::ptr::null_mut(), &mut results, std::ptr::null_mut()) };
    if status != 0 || results.is_null() {
        return None;
    }
    let mut out = Vec::new();
    // DnsQuery_W fills wide-string records (the binding names the ANSI type).
    let mut current = results as *const DNS_RECORDW;
    while !current.is_null() && out.len() < MAX_RECORDS {
        // SAFETY: a record of the list Windows returned, valid until DnsFree.
        let record = unsafe { &*current };
        if record.wType == DNS_TYPE_SRV {
            // SAFETY: an SRV record's data is the SRV member; its target is a NUL-terminated wide string or null.
            let srv = unsafe { record.Data.SRV };
            let target = unsafe { wide_string(srv.pNameTarget) };
            out.push(Record { target, port: srv.wPort, priority: srv.wPriority, weight: srv.wWeight });
        }
        current = record.pNext;
    }
    // SAFETY: the list DnsQuery_W allocated, freed once.
    unsafe { DnsFree(results as *const core::ffi::c_void, DnsFreeRecordList) };
    Some(out)
}

#[cfg(windows)]
unsafe fn wide_string(p: *const u16) -> String {
    if p.is_null() {
        return String::new();
    }
    let mut len = 0;
    // SAFETY (caller): `p` is NUL-terminated; a DNS name is at most 255 characters.
    while len < 256 && unsafe { *p.add(len) } != 0 {
        len += 1;
    }
    String::from_utf16_lossy(unsafe { std::slice::from_raw_parts(p, len) })
}

#[cfg(unix)]
async fn query(name: String) -> Option<Vec<Record>> {
    let conf = tokio::fs::read_to_string("/etc/resolv.conf").await.ok()?;
    let server = nameserver(&conf)?;
    let socket = tokio::net::UdpSocket::bind(if server.is_ipv4() { "0.0.0.0:0" } else { "[::]:0" }).await.ok()?;
    socket.connect((server, 53)).await.ok()?;
    let id: u16 = rand::random();
    socket.send(&encode_query(id, &name)?).await.ok()?;
    let mut buf = [0u8; 4096];
    let n = socket.recv(&mut buf).await.ok()?;
    parse_response(&buf[..n], id)
}

/// The first `nameserver` of a resolv.conf.
#[cfg_attr(windows, allow(dead_code))]
pub fn nameserver(conf: &str) -> Option<std::net::IpAddr> {
    conf.lines().filter_map(|l| l.trim().strip_prefix("nameserver")).find_map(|rest| rest.split_whitespace().next()?.split('%').next()?.parse().ok())
}

/// A standard recursive query for `name`'s SRV records.
#[cfg_attr(windows, allow(dead_code))]
pub fn encode_query(id: u16, name: &str) -> Option<Vec<u8>> {
    let mut out = Vec::with_capacity(64);
    out.extend_from_slice(&id.to_be_bytes());
    out.extend_from_slice(&[0x01, 0x00]); // recursion desired
    out.extend_from_slice(&[0, 1, 0, 0, 0, 0, 0, 0]); // one question
    for label in name.trim_end_matches('.').split('.') {
        if label.is_empty() || label.len() > 63 {
            return None;
        }
        out.push(label.len() as u8);
        out.extend_from_slice(label.as_bytes());
    }
    out.push(0);
    out.extend_from_slice(&SRV.to_be_bytes());
    out.extend_from_slice(&[0, 1]); // class IN
    Some(out)
}

/// Reads a (possibly compressed) name at `at`; returns it and where the name ended in the message.
fn read_name(msg: &[u8], mut at: usize) -> Option<(String, usize)> {
    let mut labels: Vec<String> = Vec::new();
    let mut end = None;
    for _ in 0..64 {
        let len = *msg.get(at)? as usize;
        if len == 0 {
            return Some((labels.join("."), end.unwrap_or(at + 1)));
        }
        if len & 0xc0 == 0xc0 {
            let pointer = ((len & 0x3f) << 8) | *msg.get(at + 1)? as usize;
            end.get_or_insert(at + 2);
            if pointer >= at {
                return None; // only backwards: no loops
            }
            at = pointer;
            continue;
        }
        let label = msg.get(at + 1..at + 1 + len)?;
        labels.push(String::from_utf8_lossy(label).into_owned());
        at += 1 + len;
    }
    None
}

/// The SRV answers of a reply to query `id`, or None when it isn't a good answer to it.
#[cfg_attr(windows, allow(dead_code))]
pub fn parse_response(msg: &[u8], id: u16) -> Option<Vec<Record>> {
    if msg.len() < 12 || u16::from_be_bytes([msg[0], msg[1]]) != id || msg[2] & 0x80 == 0 {
        return None;
    }
    let rcode = msg[3] & 0x0f;
    if rcode != 0 {
        return None;
    }
    let questions = u16::from_be_bytes([msg[4], msg[5]]) as usize;
    let answers = u16::from_be_bytes([msg[6], msg[7]]) as usize;
    let mut at = 12;
    for _ in 0..questions {
        let (_, end) = read_name(msg, at)?;
        at = end + 4;
    }
    let mut out = Vec::new();
    for _ in 0..answers.min(MAX_RECORDS) {
        let (_, end) = read_name(msg, at)?;
        let head = msg.get(end..end + 10)?;
        let kind = u16::from_be_bytes([head[0], head[1]]);
        let len = u16::from_be_bytes([head[8], head[9]]) as usize;
        let data = end + 10;
        msg.get(data..data + len)?;
        if kind == SRV && len >= 7 {
            let priority = u16::from_be_bytes([msg[data], msg[data + 1]]);
            let weight = u16::from_be_bytes([msg[data + 2], msg[data + 3]]);
            let port = u16::from_be_bytes([msg[data + 4], msg[data + 5]]);
            let (target, _) = read_name(msg, data + 6)?;
            out.push(Record { target, port, priority, weight });
        }
        at = data + len;
    }
    Some(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn name(out: &mut Vec<u8>, n: &str) {
        for l in n.split('.') {
            out.push(l.len() as u8);
            out.extend_from_slice(l.as_bytes());
        }
        out.push(0);
    }

    /// A reply with two SRV answers, the second target written with a compression pointer.
    fn reply(id: u16) -> Vec<u8> {
        let q = "_minecraft._tcp.example.net";
        let mut m = encode_query(id, q).unwrap();
        m[2] = 0x81;
        m[3] = 0x80;
        m[7] = 2; // two answers
        for (prio, weight, port, target) in [(10u16, 5u16, 25570u16, Some("mc.example.net")), (5, 1, 25580, None)] {
            m.extend_from_slice(&[0xc0, 12]); // the question's name
            m.extend_from_slice(&SRV.to_be_bytes());
            m.extend_from_slice(&[0, 1, 0, 0, 0, 60]);
            let mut data = Vec::new();
            data.extend_from_slice(&prio.to_be_bytes());
            data.extend_from_slice(&weight.to_be_bytes());
            data.extend_from_slice(&port.to_be_bytes());
            match target {
                Some(t) => name(&mut data, t),
                // "play" + pointer to "example.net" inside the question (offset 12 + 1 + 10 + 1 + 4 = 28).
                None => data.extend_from_slice(&[4, b'p', b'l', b'a', b'y', 0xc0, 28]),
            }
            m.extend_from_slice(&(data.len() as u16).to_be_bytes());
            m.extend_from_slice(&data);
        }
        m
    }

    #[test]
    fn a_query_is_a_standard_srv_question() {
        let q = encode_query(0x1234, "_minecraft._tcp.example.net").unwrap();
        assert_eq!(&q[..4], &[0x12, 0x34, 0x01, 0x00]);
        assert_eq!(&q[q.len() - 4..], &[0, 33, 0, 1]);
        assert!(encode_query(1, "bad..name").is_none());
    }

    #[test]
    fn answers_are_read_with_compressed_names_and_the_best_is_chosen() {
        let records = parse_response(&reply(7), 7).unwrap();
        assert_eq!(records.len(), 2);
        assert_eq!(records[0], Record { target: "mc.example.net".into(), port: 25570, priority: 10, weight: 5 });
        assert_eq!(records[1].target, "play.example.net");
        assert_eq!(best(records), Some(("play.example.net".into(), 25580)), "priority 5 beats 10");
        assert!(parse_response(&reply(7), 8).is_none(), "another query's reply");
    }

    #[test]
    fn broken_replies_are_no_record() {
        let good = reply(9);
        for cut in [0, 5, 12, 30, good.len() - 3] {
            assert!(parse_response(&good[..cut], 9).is_none_or(|r| r.len() < 2), "cut at {cut}");
        }
        let mut looped = good.clone();
        // An answer name pointing at itself.
        let at = encode_query(9, "_minecraft._tcp.example.net").unwrap().len();
        looped[at] = 0xc0;
        looped[at + 1] = at as u8;
        assert!(parse_response(&looped, 9).is_none());
    }

    #[test]
    fn targets_must_be_host_names() {
        let r = |t: &str| Record { target: t.into(), port: 1, priority: 0, weight: 0 };
        assert_eq!(best(vec![r("evil host"), r("ok.example.net.")]), Some(("ok.example.net".into(), 1)));
        assert_eq!(best(vec![Record { port: 0, ..r("a.example") }]), None);
    }

    #[test]
    fn resolv_conf_name_servers() {
        assert_eq!(nameserver("# x\nsearch lan\nnameserver 192.168.1.1\nnameserver 8.8.8.8\n"), Some("192.168.1.1".parse().unwrap()));
        assert_eq!(nameserver("nameserver fe80::1%eth0\n"), Some("fe80::1".parse().unwrap()));
        assert_eq!(nameserver(""), None);
    }

    #[tokio::test]
    async fn addresses_and_single_names_are_never_looked_up() {
        assert_eq!(lookup("127.0.0.1").await, None);
        assert_eq!(lookup("localhost").await, None);
        assert_eq!(lookup("server").await, None);
    }
}
