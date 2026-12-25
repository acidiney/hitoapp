import { useEffect, useMemo } from "react";
import { router } from "@inertiajs/react";
import { onInvalidated } from "../../../shared/invalidation";
import { useRequestScope } from "../../../shared/hooks/useRequestScope";
import { recordingLookupApi } from "../api/recordingLookupApi";
import { Likes, type SavedLikes } from "../likes";

export function useLikes(account: string) {
  const scope = useRequestScope(account);
  const likes = useMemo(
    () =>
      new Likes(async (recordings) => {
        const request = scope.capture();
        const found = await recordingLookupApi.read(
          account,
          recordings,
          request.signal,
        );
        return request.active() ? found : [];
      }),
    [account, scope],
  );
  useEffect(() => {
    const historyKey = `likes:${account}`;
    const recall = () =>
      likes.recall((router.restore(historyKey) ?? {}) as SavedLikes);
    let noting = false;
    const noteInHistory = () => {
      if (noting) return;
      noting = true;
      queueMicrotask(() => {
        noting = false;
        router.remember(likes.saved(), historyKey);
      });
    };
    recall();
    const stopRecalling = router.on("navigate", recall);
    const stopFollowing = onInvalidated("recording", (id, change) => {
      if (!change) likes.doubt(id);
      else if (id && "liked" in change) {
        likes.accept(id, change.liked);
        noteInHistory();
      }
    });
    return () => {
      stopRecalling();
      stopFollowing();
    };
  }, [account, likes]);
  return likes;
}
