import { Heart } from "lucide-react";
import type { Track } from "../model";
import { useLike } from "../hooks/useLike";
import { useTrackActions } from "./TrackActionsProvider";

export default function NowPlayingLike({ track }: { track: Track }) {
  const actions = useTrackActions();
  const { liked, toggle } = useLike(
    track,
    actions?.mutate ?? (async () => ({ ok: false }) as never),
  );
  if (!actions) return null;
  return (
    <button
      type="button"
      className="np-like"
      aria-label={`${liked ? "Unlike" : "Like"} ${track.title}`}
      aria-pressed={liked}
      onClick={() => void toggle()}
    >
      <Heart
        size={22}
        fill={liked ? "currentColor" : "none"}
        aria-hidden="true"
      />
    </button>
  );
}
