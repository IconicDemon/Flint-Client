//! All of Flint's saved secrets in ONE macOS Keychain item.
//!
//! macOS asks the player before an app reads a Keychain item that another build created, and it asks per item: Flint's
//! builds are ad-hoc signed, so every update is "another app" to the Keychain. Flint used to keep one item per secret (the
//! Microsoft sign-in, the Flint Store session and the Friends session, per account), so opening the Store or the Wardrobe
//! after an update asked several times in a row, and pages that asked at the same moment each got their own prompt.
//!
//! The vault keeps every secret in one item (`flint-vault`), read once per run behind a lock: callers that arrive while it
//! is being read wait and use the result, including a refusal, so a run asks at most once. Writes skip unchanged values.
//! A secret saved by an older build in its own item is moved in the first time it is asked for, and that name is then
//! never looked up in its old item again.

use crate::auth::CredentialStore;
use serde::{Deserialize, Serialize};
use std::collections::{BTreeMap, HashMap};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::Mutex;

/// The Keychain account (under Flint's service name) of the vault item.
pub const VAULT_ACCOUNT: &str = "flint-vault";

#[derive(Default, Clone, Serialize, Deserialize)]
struct Contents {
    #[serde(default)]
    secrets: BTreeMap<String, String>,
    /// Names whose item from before the vault has been looked at; `true` while that old item still exists (it is removed
    /// when the secret is deleted). A settled name is never read from its old item again.
    #[serde(default)]
    settled: BTreeMap<String, bool>,
}

#[derive(Default)]
struct Inner {
    /// The vault of each service name, once read this run.
    loaded: HashMap<String, Contents>,
    /// The error of the last Keychain read, when it failed (the player chose Deny, or the Keychain is locked).
    last_refusal: Option<String>,
}

/// Wraps the real credential store so every secret lives in one item. Used on macOS (lib.rs); elsewhere the stores don't
/// ask per item, and Windows' Credential Manager limits one secret to 2.5 KB.
pub struct Vault<S> {
    store: S,
    inner: Mutex<Inner>,
    /// Keychain reads finished, so a caller that waited for another's read can tell it already happened.
    attempts: AtomicU64,
}

impl<S: CredentialStore> Vault<S> {
    pub fn new(store: S) -> Self {
        Self { store, inner: Mutex::new(Inner::default()), attempts: AtomicU64::new(0) }
    }

    /// One read of the underlying store, unless a read finished while this caller waited for the lock and was refused:
    /// then that answer is shared instead of asking the player again.
    fn read_store(&self, inner: &mut Inner, seen: u64, service: &str, account: &str) -> Result<Option<String>, String> {
        if self.attempts.load(Ordering::SeqCst) != seen {
            if let Some(refusal) = &inner.last_refusal {
                return Err(refusal.clone());
            }
        }
        let answer = self.store.read(service, account);
        // Counted once finished: everyone who arrived before this answer shares it.
        self.attempts.fetch_add(1, Ordering::SeqCst);
        inner.last_refusal = answer.as_ref().err().cloned();
        answer
    }

    fn load<'a>(&self, inner: &'a mut Inner, seen: u64, service: &str) -> Result<&'a mut Contents, String> {
        if !inner.loaded.contains_key(service) {
            let raw = self.read_store(inner, seen, service, VAULT_ACCOUNT)?;
            // An unreadable vault (never expected) starts empty rather than locking the player out of signing in again.
            let contents = raw.and_then(|raw| serde_json::from_str(&raw).ok()).unwrap_or_default();
            inner.loaded.insert(service.to_owned(), contents);
        }
        Ok(inner.loaded.get_mut(service).expect("just loaded"))
    }

    fn save(&self, service: &str, contents: &Contents) -> Result<(), String> {
        let raw = serde_json::to_string(contents).expect("the vault serializes");
        self.store.write(service, VAULT_ACCOUNT, &raw)
    }
}

impl<S: CredentialStore> CredentialStore for Vault<S> {
    fn read(&self, service: &str, account: &str) -> Result<Option<String>, String> {
        let seen = self.attempts.load(Ordering::SeqCst);
        let mut inner = self.inner.lock().unwrap_or_else(|e| e.into_inner());
        let contents = self.load(&mut inner, seen, service)?;
        if let Some(secret) = contents.secrets.get(account) {
            return Ok(Some(secret.clone()));
        }
        if contents.settled.contains_key(account) {
            return Ok(None);
        }
        // Saved by an older build in its own item: move it in, once.
        let old = self.read_store(&mut inner, seen, service, account)?;
        let contents = inner.loaded.get_mut(service).expect("loaded above");
        contents.settled.insert(account.to_owned(), old.is_some());
        if let Some(secret) = &old {
            contents.secrets.insert(account.to_owned(), secret.clone());
        }
        let snapshot = contents.clone();
        if let Err(error) = self.save(service, &snapshot) {
            eprintln!("[flint] a saved sign-in stays in its old Keychain item for now: {error}");
        }
        Ok(old)
    }

    fn write(&self, service: &str, account: &str, secret: &str) -> Result<(), String> {
        let seen = self.attempts.load(Ordering::SeqCst);
        let mut inner = self.inner.lock().unwrap_or_else(|e| e.into_inner());
        let contents = self.load(&mut inner, seen, service)?;
        if contents.secrets.get(account).map(String::as_str) == Some(secret) && contents.settled.contains_key(account) {
            return Ok(());
        }
        contents.secrets.insert(account.to_owned(), secret.to_owned());
        // A new value supersedes whatever an older build kept; that item, if any, goes when the secret is deleted.
        contents.settled.entry(account.to_owned()).or_insert(true);
        let snapshot = contents.clone();
        self.save(service, &snapshot)
    }

    fn delete(&self, service: &str, account: &str) -> Result<(), String> {
        let seen = self.attempts.load(Ordering::SeqCst);
        let mut inner = self.inner.lock().unwrap_or_else(|e| e.into_inner());
        let contents = self.load(&mut inner, seen, service)?;
        let removed = contents.secrets.remove(account).is_some();
        let old_item = contents.settled.insert(account.to_owned(), false).unwrap_or(true);
        let snapshot = contents.clone();
        if removed || old_item {
            self.save(service, &snapshot)?;
        }
        if old_item {
            self.store.delete(service, account)?;
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::atomic::{AtomicBool, AtomicUsize};
    use std::sync::{Arc, Barrier};
    use std::time::Duration;

    const SERVICE: &str = "com.flintclient.desktop.unit-test";
    const MSA: &str = "msa-refresh:u1";
    const STORE: &str = "store-session:prod:u1";
    const FRIENDS: &str = "friends-session:prod:u1";

    /// A Keychain stand-in that counts every read, write and delete, and is slow like a prompt waiting for the player.
    #[derive(Default)]
    struct Keychain {
        items: Mutex<HashMap<String, String>>,
        reads: AtomicUsize,
        writes: AtomicUsize,
        deletes: AtomicUsize,
        refuse: AtomicBool,
    }

    impl CredentialStore for Arc<Keychain> {
        fn read(&self, _service: &str, account: &str) -> Result<Option<String>, String> {
            self.reads.fetch_add(1, Ordering::SeqCst);
            std::thread::sleep(Duration::from_millis(80));
            if self.refuse.load(Ordering::SeqCst) {
                return Err("User canceled the operation.".into());
            }
            Ok(self.items.lock().unwrap().get(account).cloned())
        }
        fn write(&self, _service: &str, account: &str, secret: &str) -> Result<(), String> {
            self.writes.fetch_add(1, Ordering::SeqCst);
            self.items.lock().unwrap().insert(account.to_owned(), secret.to_owned());
            Ok(())
        }
        fn delete(&self, _service: &str, account: &str) -> Result<(), String> {
            self.deletes.fetch_add(1, Ordering::SeqCst);
            self.items.lock().unwrap().remove(account);
            Ok(())
        }
    }

    fn count(c: &AtomicUsize) -> usize {
        c.load(Ordering::SeqCst)
    }

    /// Runs `per_thread` on 12 threads released at the same moment, like pages firing their commands together.
    fn together(per_thread: impl Fn(usize) -> Result<Option<String>, String> + Sync) -> Vec<Result<Option<String>, String>> {
        let gate = Barrier::new(12);
        std::thread::scope(|scope| {
            let handles: Vec<_> = (0..12)
                .map(|i| {
                    let gate = &gate;
                    let per_thread = &per_thread;
                    scope.spawn(move || {
                        gate.wait();
                        per_thread(i)
                    })
                })
                .collect();
            handles.into_iter().map(|h| h.join().unwrap()).collect()
        })
    }

    fn signed_in() -> Arc<Keychain> {
        let keychain = Arc::new(Keychain::default());
        let vault = Vault::new(keychain.clone());
        vault.write(SERVICE, MSA, "refresh").unwrap();
        vault.write(SERVICE, STORE, "store").unwrap();
        vault.write(SERVICE, FRIENDS, "friends").unwrap();
        keychain.reads.store(0, Ordering::SeqCst);
        keychain.writes.store(0, Ordering::SeqCst);
        keychain
    }

    #[test]
    fn store_wardrobe_and_skins_opening_together_read_the_keychain_once() {
        let keychain = signed_in();
        let vault = Vault::new(keychain.clone());
        let names = [MSA, STORE, FRIENDS];
        let answers = together(|i| vault.read(SERVICE, names[i % 3]));
        assert!(answers.iter().all(|a| a.as_ref().unwrap().is_some()));
        assert_eq!(count(&keychain.reads), 1, "one item, read once: one prompt at most");
        assert_eq!(count(&keychain.writes), 0, "reading never writes");
        // The rest of the run never touches the Keychain to read.
        for name in names {
            vault.read(SERVICE, name).unwrap();
        }
        assert_eq!(count(&keychain.reads), 1);
    }

    #[test]
    fn a_refusal_during_simultaneous_reads_asks_only_once() {
        let keychain = signed_in();
        keychain.refuse.store(true, Ordering::SeqCst);
        let vault = Vault::new(keychain.clone());
        let answers = together(|i| vault.read(SERVICE, [MSA, STORE][i % 2]));
        assert!(answers.iter().all(|a| a.is_err()));
        assert_eq!(count(&keychain.reads), 1, "everyone waiting shares the one refusal");
        // A later request (Play) may ask again, and an Allow then serves everything.
        keychain.refuse.store(false, Ordering::SeqCst);
        assert_eq!(vault.read(SERVICE, MSA).unwrap().as_deref(), Some("refresh"));
        assert_eq!(vault.read(SERVICE, STORE).unwrap().as_deref(), Some("store"));
        assert_eq!(count(&keychain.reads), 2);
    }

    #[test]
    fn unchanged_secrets_are_not_written_again() {
        let keychain = signed_in();
        let vault = Vault::new(keychain.clone());
        vault.write(SERVICE, MSA, "refresh").unwrap();
        vault.write(SERVICE, STORE, "store").unwrap();
        assert_eq!(count(&keychain.writes), 0);
        vault.write(SERVICE, MSA, "rotated").unwrap();
        assert_eq!(count(&keychain.writes), 1, "only a rotated token is saved");
        assert_eq!(count(&keychain.reads), 1);
        let next_run = Vault::new(keychain.clone());
        assert_eq!(next_run.read(SERVICE, MSA).unwrap().as_deref(), Some("rotated"));
        assert_eq!(next_run.read(SERVICE, STORE).unwrap().as_deref(), Some("store"), "other secrets survive a write");
    }

    #[test]
    fn concurrent_rotations_keep_every_secret() {
        let keychain = signed_in();
        let vault = Vault::new(keychain.clone());
        together(|i| vault.write(SERVICE, &format!("friends-session:prod:a{i}"), &format!("s{i}")).map(|_| None));
        assert_eq!(count(&keychain.reads), 1);
        let next_run = Vault::new(keychain.clone());
        for i in 0..12 {
            assert_eq!(next_run.read(SERVICE, &format!("friends-session:prod:a{i}")).unwrap(), Some(format!("s{i}")));
        }
        assert_eq!(next_run.read(SERVICE, MSA).unwrap().as_deref(), Some("refresh"));
    }

    #[test]
    fn secrets_from_older_builds_move_in_once() {
        let keychain = Arc::new(Keychain::default());
        keychain.items.lock().unwrap().insert(MSA.into(), "old-refresh".into());
        keychain.items.lock().unwrap().insert(STORE.into(), "old-store".into());
        let vault = Vault::new(keychain.clone());
        assert_eq!(vault.read(SERVICE, MSA).unwrap().as_deref(), Some("old-refresh"));
        assert_eq!(vault.read(SERVICE, FRIENDS).unwrap(), None);
        assert_eq!(vault.read(SERVICE, FRIENDS).unwrap(), None);
        assert_eq!(count(&keychain.reads), 3, "the vault, then each old item once");
        // The next run reads only the vault, even for names that had nothing saved.
        keychain.reads.store(0, Ordering::SeqCst);
        let next_run = Vault::new(keychain.clone());
        assert_eq!(next_run.read(SERVICE, MSA).unwrap().as_deref(), Some("old-refresh"));
        assert_eq!(next_run.read(SERVICE, FRIENDS).unwrap(), None);
        assert_eq!(count(&keychain.reads), 1);
        // A newer value wins over an old item that was never read.
        next_run.write(SERVICE, STORE, "new-store").unwrap();
        assert_eq!(Vault::new(keychain.clone()).read(SERVICE, STORE).unwrap().as_deref(), Some("new-store"));
    }

    #[test]
    fn a_deleted_secret_stays_deleted() {
        let keychain = Arc::new(Keychain::default());
        keychain.items.lock().unwrap().insert(MSA.into(), "old-refresh".into());
        let vault = Vault::new(keychain.clone());
        assert!(vault.read(SERVICE, MSA).unwrap().is_some());
        vault.delete(SERVICE, MSA).unwrap();
        assert_eq!(vault.read(SERVICE, MSA).unwrap(), None);
        assert!(!keychain.items.lock().unwrap().contains_key(MSA), "the old item goes too");
        assert_eq!(Vault::new(keychain.clone()).read(SERVICE, MSA).unwrap(), None, "and doesn't come back next run");
        // Deleting what was never there doesn't write or delete anything again.
        let (writes, deletes) = (count(&keychain.writes), count(&keychain.deletes));
        vault.delete(SERVICE, MSA).unwrap();
        assert_eq!((count(&keychain.writes), count(&keychain.deletes)), (writes, deletes));
    }

    #[test]
    fn a_fresh_install_never_reads_old_items_for_new_secrets() {
        let keychain = Arc::new(Keychain::default());
        let vault = Vault::new(keychain.clone());
        vault.write(SERVICE, MSA, "refresh").unwrap();
        assert_eq!(vault.read(SERVICE, MSA).unwrap().as_deref(), Some("refresh"));
        assert_eq!(count(&keychain.reads), 1, "only the (missing) vault was looked for");
        assert_eq!(keychain.items.lock().unwrap().len(), 1, "one Keychain item holds everything");
    }
}
