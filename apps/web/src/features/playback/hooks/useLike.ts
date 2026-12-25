import { useCallback, useEffect, useMemo, useSyncExternalStore } from "react";
import type { Schema } from "../../../shared/schema";
import type { Mutate } from "../../../shared/hooks/useMutation";
import { usePlayer } from "../components/PlaybackProvider";
import { useTrackActions } from "../components/TrackActionsProvider";
import { Likes } from "../likes";

export function useLike(
  track: { id: string; liked?: boolean } | null,
  pageMutate: Mutate,
  onMutationAccepted?: (action: Schema<"Action">) => void,
) {
  const player = usePlayer();
  const actions = useTrackActions();
  const shared = actions?.likes;
  const mutate = actions?.mutate ?? pageMutate;
  const likes = useMemo(() => shared ?? new Likes(async () => []), [shared]);
  const id = track?.id ?? "";
  const listed = track?.liked ?? false;
  const liked = useSyncExternalStore(
    useCallback((changed) => likes.subscribe(id, changed), [likes, id]),
    () => likes.shown(id) ?? listed,
  );
  useEffect(() => likes.compare(id, listed), [likes, id, listed]);
  const toggle = useCallback(async () => {
    if (!id) return;
    await likes.toggle(id, listed, async (next) => {
      const action: Schema<"Action"> = {
        kind: "like_set",
        recording_id: id,
        liked: next,
      };
      if (!(await mutate(action)).ok) return false;
      player.setRecordingLiked?.(id, next);
      onMutationAccepted?.(action);
      return true;
    });
  }, [likes, id, listed, mutate, player, onMutationAccepted]);
  return { liked, toggle };
}
