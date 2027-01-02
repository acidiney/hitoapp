import { useEffect, useState } from "react";

import { errorMessage } from "../../../shared/format";
import { useRequestScope } from "../../../shared/hooks/useRequestScope";
import { log } from "../../../shared/log";
import type { SimilarSongs } from "../../discovery/hooks/useSimilarSongs";
import { recordingLookupApi } from "../../playback/api/recordingLookupApi";
import type { Player } from "../../playback/model";
import { recentTrack, type RecentSearch } from "../model/recentSearches";
import type { useRecentSearches } from "./useRecentSearches";

export function useRecentPlay(
  account: string,
  player: Pick<Player, "prepareSelection">,
  similar: SimilarSongs,
  recent: Pick<ReturnType<typeof useRecentSearches>, "remember" | "forget">,
  query: string,
) {
  const scope = useRequestScope(account);
  const [starting, setStarting] = useState<string | null>(null);
  const [problem, setProblem] = useState("");
  useEffect(() => setProblem(""), [query]);
  async function play(item: RecentSearch) {
    const request = scope.capture();
    const start = player.prepareSelection();
    setStarting(item.id);
    setProblem("");
    try {
      const [track] = await recordingLookupApi.read(
        account,
        [item.id],
        request.signal,
      );
      if (!request.active()) return;
      if (!track) {
        recent.forget(item);
        setProblem(`“${item.title}” is no longer in your library.`);
        return;
      }
      const more = similar(track);
      if (!(await start(more ? { queue: [track], more } : track))) return;
      recent.remember(recentTrack(track));
      log.info("search.recent_played", {
        account_id: account,
        recording_id: track.id,
      });
    } catch (error) {
      if (request.active())
        setProblem(
          `“${item.title}” couldn't be played. ${errorMessage(error)}`,
        );
    } finally {
      if (request.active())
        setStarting((current) => (current === item.id ? null : current));
    }
  }
  return { play, starting, problem };
}
