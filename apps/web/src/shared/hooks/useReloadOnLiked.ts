import { useEffect } from "react";
import { router } from "@inertiajs/react";
import { onInvalidated } from "../invalidation";

export function useReloadOnLiked(prop: string) {
  useEffect(() => {
    let cancelPrevious = () => {};
    return onInvalidated("recording", (_id, change) => {
      if (!change || !("liked" in change)) return;
      cancelPrevious();
      router.reload({
        only: [prop],
        onCancelToken: (token) => {
          cancelPrevious = token.cancel;
        },
      });
    });
  }, [prop]);
}
