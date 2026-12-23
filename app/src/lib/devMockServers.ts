// Browser-only development stand-in for the Servers page's commands (src-tauri/src/servers, store/servers.rs). Never
// bundled into production builds (see devMock.ts).
//
// `?servers=<set>`: live (the default: every server answers, with the counts they had when the catalog was checked),
// offline (no server answers: this computer is offline), error (the list itself fails), loading (no answer ever comes),
// some (a few servers don't answer), nofit (no profile fits any server), noprofiles (the player has none), community
// (ratings and the week's history on, as once the Store has them).
// Server pictures: `globalThis.__demoServerFavicons` ({ id: data URL }) when a screenshot script provides them; else the
// lettered tiles.
import type { Profile } from "./api";
import catalog from "../../src-tauri/src/servers/catalog.json";
import type { Community, MotdSpan, PlayPlan, ServerEntry, ServerList, ServerStatus } from "./servers";

const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms));

/** Players online and the most each lets in, as the servers answered on 2026-12-20; pings made up. */
const LIVE: Record<string, [players: number, max: number, ping: number]> = {
  hypixel: [33_065, 200_000, 38],
  minemen: [5_504, 0, 64],
  wynncraft: [1_331, 2_000, 112],
  cubecraft: [1_218, 5_000, 96],
  manacube: [1_419, 3_500, 71],
  pikanetwork: [1_915, 6_500, 188],
  purpleprison: [166, 1_000, 58],
  blocksmc: [538, 10_000, 241],
  jartex: [849, 5_000, 205],
  complex: [2_073, 3_000, 47],
  lifesteal: [1_565, 2_000, 52],
  opblocks: [1_475, 1_500, 66],
  hoplite: [1_576, 5_000, 79],
  minehut: [5_068, 1_427, 44],
  mccisland: [599, 2_000, 91],
  originrealms: [155, 1_000, 83],
  pvpland: [76, 500, 131],
};

const span = (text: string, color?: string, extra: Partial<MotdSpan> = {}): MotdSpan => ({ text, ...(color ? { color } : {}), ...extra });
const GOLD = "#ffaa00";
const AQUA = "#55ffff";
const GREEN = "#55ff55";
const YELLOW = "#ffff55";
const GRAY = "#aaaaaa";
const PINK = "#ff55ff";
const RED = "#ff5555";
const BLUE = "#5555ff";
const WHITE = "#ffffff";

/** Made-up messages of the day in the game's colours (the real ones come from each server). */
const MOTD: Record<string, MotdSpan[]> = {
  hypixel: [
    span("Hypixel Network ", GREEN, { bold: true }),
    span("[1.8 / 1.21]", RED),
    span("\n"),
    span("NEW: ", YELLOW, { bold: true }),
    span("Winter event, Bed Wars and SkyBlock updates", GOLD),
  ],
  minemen: [
    span("Minemen ", GOLD, { bold: true }),
    span("Club", AQUA, { bold: true }),
    span(" | ", GRAY),
    span("Practice PvP", WHITE),
    span("\n"),
    span("Ranked season live", AQUA),
    span(" · ", GRAY),
    span("1.7, 1.8 and 1.21.4+", GRAY),
  ],
  wynncraft: [span("Wynncraft", GREEN, { bold: true }), span(" - The Minecraft MMORPG", GRAY), span("\n"), span("New raid out now!", AQUA)],
  cubecraft: [span("CubeCraft Games", AQUA, { bold: true }), span("\n"), span("EggWars · SkyWars · Parkour", YELLOW)],
  manacube: [span("ManaCube ", PINK, { bold: true }), span("Survival · Skyblock · Prison", WHITE), span("\n"), span("Winter crates are here", AQUA)],
  pikanetwork: [span("PikaNetwork ", YELLOW, { bold: true }), span("| ", GRAY), span("Bed Wars, Practice, Survival", WHITE)],
  purpleprison: [span("Purple Prison ", PINK, { bold: true }), span("[1.8-1.21]", GRAY), span("\n"), span("Season reset this week", YELLOW)],
  blocksmc: [span("BlocksMC", AQUA, { bold: true }), span(" » ", GRAY), span("Bed Wars · SkyWars", WHITE)],
  jartex: [span("Jartex Network ", GOLD, { bold: true }), span("\n"), span("Minigames, Skyblock and Survival", GRAY)],
  complex: [span("Complex Gaming", RED, { bold: true }), span(" | ", GRAY), span("Survival · Factions · SMP", WHITE)],
  lifesteal: [span("Lifesteal ", RED, { bold: true }), span("SMP", WHITE, { bold: true }), span("\n"), span("Steal hearts. Don't lose yours.", GRAY)],
  opblocks: [span("OPBlocks ", BLUE, { bold: true }), span("Skyblock · Prison", AQUA)],
  hoplite: [span("Hoplite", GOLD, { bold: true }), span(" Battle Royale", WHITE), span("\n"), span("Solos, duos and squads", GRAY)],
  minehut: [span("Minehut", AQUA, { bold: true }), span(" | ", GRAY), span("Free servers for everyone", WHITE)],
  mccisland: [span("MCC Island", PINK, { bold: true }), span("\n"), span("Party games, all day", YELLOW)],
  originrealms: [span("Origin Realms", GREEN, { bold: true }), span(" | ", GRAY), span("Survival reimagined", WHITE)],
  pvpland: [
    span("PvP Land", RED, { bold: true }),
    span(" | ", GRAY),
    span("Duels · Parties · Events", WHITE),
    span("\n"),
    span("??????", AQUA, { obfuscated: true }),
    span(" Winter tournament ", YELLOW),
    span("??????", AQUA, { obfuscated: true }),
  ],
};

function versionsText(fits: { min?: string; max?: string }[] | undefined): string | null {
  if (!fits?.length) return null;
  return fits.map((r) => (r.min && r.max ? `${r.min}–${r.max}` : r.min ? `${r.min}+` : `up to ${r.max}`)).join(", ");
}

/** Version order for the demo's fit checks: numbers compared part by part. */
function cmp(a: string, b: string): number {
  const pa = a.split(".").map(Number);
  const pb = b.split(".").map(Number);
  for (let i = 0; i < Math.max(pa.length, pb.length); i++) {
    const d = (pa[i] ?? 0) - (pb[i] ?? 0);
    if (d) return d;
  }
  return 0;
}

export function createServersMock(params: URLSearchParams, profiles: () => Profile[], running: () => string[], launch: (id: string) => Promise<void>) {
  const set = params.get("servers") ?? "live";
  const favicons = () => (globalThis as { __demoServerFavicons?: Record<string, string> }).__demoServerFavicons ?? {};
  let favorites = new Set<string>(["c:minemen"]);
  const added: ServerEntry[] = [];
  const fitsOf = (id: string) => catalog.servers.find((s) => `c:${s.id}` === id) as { fits?: { min?: string; max?: string }[]; prefers?: string } | undefined;
  const fits = (version: string, ranges?: { min?: string; max?: string }[]) =>
    !ranges?.length || ranges.some((r) => (!r.min || cmp(version, r.min) >= 0) && (!r.max || cmp(version, r.max) <= 0));

  const yours: ServerEntry[] = [
    {
      id: "y:demo-lan",
      name: "Friends' SMP",
      address: "192.168.1.40",
      source: "yours",
      tags: [],
      blurb: null,
      prefers: null,
      versions: null,
      profiles: ["Minecraft 26.2"],
      icon: null,
      favorite: false,
      lastPlayed: Date.now() / 1000 - 86_400,
    },
  ];

  const list = (): ServerList => ({
    entries: [
      ...catalog.servers.map((s): ServerEntry => ({
        id: `c:${s.id}`,
        name: s.name,
        address: s.address,
        source: "catalog",
        tags: s.tags,
        blurb: s.blurb,
        prefers: s.prefers,
        versions: versionsText((s as { fits?: { min?: string; max?: string }[] }).fits),
        profiles: s.id === "hypixel" ? ["Minecraft 26.2"] : [],
        icon: null,
        favorite: favorites.has(`c:${s.id}`),
        lastPlayed: null,
      })),
      ...added.map((e) => ({ ...e, favorite: favorites.has(e.id) })),
      ...yours.map((e) => ({ ...e, favorite: favorites.has(e.id) })),
    ],
    tags: catalog.tags,
    community: set === "community",
  });

  const status = (id: string): ServerStatus => {
    const slug = id.slice(2);
    const live = LIVE[slug];
    const down = set === "offline" || (set === "some" && ["jartex", "opblocks", "hoplite"].includes(slug)) || id.startsWith("u:") || id === "y:demo-lan";
    if (down) {
      return {
        online: false,
        playersOnline: null,
        playersMax: null,
        version: null,
        protocol: null,
        motd: [],
        favicon: null,
        pingMs: null,
        legacy: false,
        error: set === "offline" ? "Flint couldn't reach the server." : "The server didn't answer in time.",
        checkedAt: Date.now() / 1000,
      };
    }
    const [players, max, ping] = live ?? [12, 20, 30];
    const jitter = 1 + (Math.random() - 0.5) * 0.02;
    return {
      online: true,
      playersOnline: Math.round(players * jitter),
      playersMax: max,
      version: "Requires MC 1.8 / 1.21",
      protocol: 47,
      motd: MOTD[slug] ?? [span("A Minecraft Server", GRAY)],
      favicon: favicons()[slug] ?? null,
      pingMs: Math.round(ping * jitter),
      legacy: false,
      error: null,
      checkedAt: Date.now() / 1000,
    };
  };

  const community = (ids: string[]): Record<string, Community> => {
    const out: Record<string, Community> = {};
    const now = Math.floor(Date.now() / 3_600_000) * 3600;
    for (const id of ids) {
      const live = LIVE[id.slice(2)];
      if (!live) continue;
      const seed = [...id].reduce((sum, ch) => sum + ch.charCodeAt(0), 0);
      out[id] = {
        rating: Math.round((3.6 + ((seed % 13) / 13) * 1.3) * 10) / 10,
        ratings: 40 + ((seed * 37) % 900),
        mine: id === "c:minemen" ? 5 : null,
        history: Array.from({ length: 168 }, (_, i) => {
          const hour = (i + 6) % 24;
          const day = Math.sin(((hour - 8) / 24) * Math.PI * 2) * 0.32 + 1;
          const weekend = Math.floor(i / 24) % 7 >= 5 ? 1.15 : 1;
          return {
            at: now - (167 - i) * 3600,
            players: Math.round(live[0] * 0.8 * day * weekend * (1 + Math.sin(i * 1.7 + seed) * 0.04)),
          };
        }),
      };
    }
    return out;
  };

  return async function servers(cmd: string, args: Record<string, any>): Promise<unknown> {
    switch (cmd) {
      case "servers_list":
        if (set === "error") throw "Flint couldn't read its server list (servers.json is damaged).";
        return list();
      case "servers_status":
        if (set === "loading") return new Promise(() => {});
        await sleep(160 + Math.random() * 700);
        return status(args.id);
      case "servers_favorite":
        if (args.favorite) favorites.add(args.id);
        else favorites.delete(args.id);
        favorites = new Set(favorites);
        return null;
      case "servers_add": {
        const address = String(args.address ?? "").trim();
        if (!/^[a-z0-9.-]+(:\d{1,5})?$/i.test(address)) throw "That isn't a server address. It looks like play.example.net or play.example.net:25566.";
        const entry: ServerEntry = {
          id: `u:${Math.random().toString(16).slice(2, 14)}`,
          name: String(args.name || address),
          address,
          source: "added",
          tags: [],
          blurb: null,
          prefers: null,
          versions: null,
          profiles: [],
          icon: null,
          favorite: false,
          lastPlayed: null,
        };
        added.push(entry);
        return entry;
      }
      case "servers_remove": {
        const i = added.findIndex((e) => e.id === args.id);
        if (i >= 0) added.splice(i, 1);
        return null;
      }
      case "servers_play_plan": {
        const meta = fitsOf(args.id);
        const ranges = meta?.fits;
        const all = set === "noprofiles" ? [] : profiles();
        const busy = running();
        const plan: PlayPlan = {
          profiles: all.map((p) => ({
            id: p.id,
            name: p.name,
            version: p.gameVersion,
            fits: set !== "nofit" && fits(p.gameVersion, ranges),
            running: busy.includes(p.id),
          })),
          pick: null,
          versions: versionsText(ranges),
          suggest: meta?.prefers ?? "latest",
        };
        const fitting = plan.profiles.filter((p) => p.fits && !p.running);
        plan.pick = fitting.find((p) => meta?.prefers && p.version === meta.prefers)?.id ?? fitting[0]?.id ?? null;
        if (set === "nofit" && !plan.versions) plan.versions = "1.21.4+";
        return plan;
      }
      case "servers_play": {
        void launch(args.profileId);
        const entry = list().entries.find((e) => e.id === args.id);
        return {
          address: entry?.address ?? "",
          added: true,
          alreadyListed: false,
          problem: null,
        };
      }
      case "servers_community":
        return set === "community" ? community(args.ids ?? []) : {};
      case "servers_rate": {
        const c = community([args.id])[args.id];
        return { ...c, mine: args.stars, ratings: (c?.ratings ?? 0) + 1 };
      }
      case "servers_report":
        return null;
      default:
        throw new Error(`devMockServers: no ${cmd}`);
    }
  };
}
