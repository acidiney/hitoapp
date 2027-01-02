import { Link } from "@inertiajs/react";
import { X } from "lucide-react";

import FallbackCover from "../../../shared/ui/FallbackCover";
import Artwork from "../../artwork/components/Artwork";
import {
  PlayingBars,
  PlayingStatus,
} from "../../playback/components/PlayingBars";
import {
  rowPlayState,
  useNowPlaying,
} from "../../playback/hooks/useNowPlaying";
import { RESULT_ROW } from "../hooks/useResultKeys";
import {
  recentDetail,
  recentHref,
  type RecentSearch,
} from "../model/recentSearches";

const ROW = { [RESULT_ROW]: "" };

function Cover({ item }: { item: RecentSearch }) {
  if (item.kind === "artist" || item.kind === "artist_group")
    return (
      <FallbackCover kind="artist" id={recentHref(item)} title={item.title} />
    );
  return (
    <Artwork
      release={item.release ?? undefined}
      recording={item.kind === "track" ? item.id : undefined}
      fallback={{
        id: item.release ?? item.id,
        title: item.title,
        artist: item.artist,
      }}
    />
  );
}

export default function RecentSearches({
  items,
  starting,
  problem,
  onPlay,
  onOpen,
  onForget,
  onClear,
}: {
  items: RecentSearch[];
  starting: string | null;
  problem: string;
  onPlay: (item: RecentSearch) => void;
  onOpen: (item: RecentSearch) => void;
  onForget: (item: RecentSearch) => void;
  onClear: () => void;
}) {
  const nowPlaying = useNowPlaying();
  return (
    <section className="search-group" aria-labelledby="search-recent">
      <div className="search-group-head">
        <h2 id="search-recent">Recent searches</h2>
        {items.length > 0 && (
          <button type="button" className="text-link" onClick={onClear}>
            Clear all
          </button>
        )}
      </div>
      {problem && (
        <p className="recent-problem" role="alert">
          {problem}
        </p>
      )}
      <ul className="recent-rows">
        {items.map((item) => {
          const playing =
            item.kind === "track" ? rowPlayState(nowPlaying, item) : null;
          const content = (
            <>
              <span
                className="recent-cover"
                data-shape={
                  item.kind === "track" || item.kind === "album"
                    ? undefined
                    : "round"
                }
                aria-hidden="true"
              >
                <Cover item={item} />
                {playing && <PlayingBars state={playing} />}
              </span>
              <span className="recent-copy">
                <strong>{item.title}</strong>
                <span>{recentDetail(item)}</span>
              </span>
            </>
          );
          return (
            <li
              key={recentHref(item)}
              className="recent-row"
              aria-current={playing ? "true" : undefined}
            >
              {item.kind === "track" ? (
                <button
                  type="button"
                  className="recent-open"
                  aria-label={`Play ${item.title}, ${recentDetail(item)}`}
                  aria-busy={starting === item.id}
                  onClick={() => onPlay(item)}
                  {...ROW}
                >
                  {content}
                </button>
              ) : (
                <Link
                  className="recent-open"
                  href={recentHref(item)}
                  onClick={() => onOpen(item)}
                  {...ROW}
                >
                  {content}
                </Link>
              )}
              {playing && <PlayingStatus state={playing} />}
              <button
                type="button"
                className="icon-button"
                aria-label={`Remove ${item.title} from recent searches`}
                onClick={() => onForget(item)}
              >
                <X size={18} aria-hidden="true" />
              </button>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
