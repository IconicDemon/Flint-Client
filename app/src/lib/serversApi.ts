// The Servers page's commands (src-tauri/src/servers, src-tauri/src/store/servers.rs); the types and helpers are lib/servers.ts.
import { callCommand } from "./api";
import type { Community, PlayListing, PlayPlan, ServerEntry, ServerList, ServerStatus } from "./servers";

export const serversApi = {
  list: () => callCommand<ServerList>("servers_list"),
  status: (id: string, fresh = false) => callCommand<ServerStatus>("servers_status", { id, fresh }),
  favorite: (id: string, favorite: boolean) => callCommand<void>("servers_favorite", { id, favorite }),
  add: (name: string, address: string) => callCommand<ServerEntry>("servers_add", { name, address }),
  remove: (id: string) => callCommand<void>("servers_remove", { id }),
  plan: (id: string) => callCommand<PlayPlan>("servers_play_plan", { id }),
  play: (id: string, profileId: string) => callCommand<PlayListing>("servers_play", { id, profileId }),
  community: (uuid: string | null, ids: string[], days = 7) =>
    callCommand<Record<string, Community>>("servers_community", {
      uuid,
      ids,
      days,
    }),
  rate: (uuid: string, id: string, stars: number) => callCommand<Community>("servers_rate", { uuid, id, stars }),
  report: (uuid: string | null, samples: [string, number][]) => callCommand<void>("servers_report", { uuid, samples }),
};
