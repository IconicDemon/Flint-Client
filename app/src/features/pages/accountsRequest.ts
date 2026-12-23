// The game's account menu (its Add offline account link, gamelink `showAccounts`) asks for Settings → Accounts with the Add
// offline account dialog open. The ask waits here until the Accounts section is on screen to take it.

let pending = false;
const takers = new Set<() => void>();

/** Asks for the Add offline account dialog: opened now if Accounts is on screen, else as soon as it is. */
export function requestOfflineAdd(): void {
  pending = true;
  for (const take of [...takers]) take();
}

/** While mounted, `open` runs for each ask (one waiting now included). Returns the unsubscribe. */
export function takeOfflineAdd(open: () => void): () => void {
  const take = () => {
    if (!pending) return;
    pending = false;
    open();
  };
  takers.add(take);
  take();
  return () => {
    takers.delete(take);
  };
}
