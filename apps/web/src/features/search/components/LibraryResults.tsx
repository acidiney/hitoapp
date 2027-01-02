import type { Schema } from "../../../shared/schema";
import { Link } from "@inertiajs/react";

import { time } from "../../../shared/format";
import type { Mutate } from "../../../shared/hooks/useMutation";
import Artwork from "../../artwork/components/Artwork";
import FallbackCover from "../../../shared/ui/FallbackCover";
import { releaseCreditLabel } from "../../catalog/model/albumCredit";
import type { ArtistHit } from "../model/artistHits";
import { artistCounts } from "../../artists/model/artistCounts";
import type { SimilarSongs } from "../../discovery/hooks/useSimilarSongs";
import TrackResultRows from "./TrackResultRows";

export function resultCount(shown: number, total: number): string {
  if (total > shown) return `Showing ${shown} of ${total}`;
  return shown === 1 ? "1 result" : `${shown} results`;
}

function GroupHead({
  id,
  title,
  more,
  note,
}: {
  id: string;
  title: string;
  more?: { label: string; onClick: () => void };
  note?: string;
}) {
  return (
    <div className="search-group-head">
      <h2 id={id}>{title}</h2>
      {note && <span className="muted">{note}</span>}
      {more && (
        <button type="button" className="text-link" onClick={more.onClick}>
          {more.label}
        </button>
      )}
    </div>
  );
}

function MoreInLibrary({
  path,
  query,
  label,
}: {
  path: string;
  query: string;
  label: string;
}) {
  return (
    <div className="search-more">
      <Link className="button" href={`${path}?q=${encodeURIComponent(query)}`}>
        See all matching {label}
      </Link>
    </div>
  );
}

export function TrackResults({
  tracks,
  total,
  limit,
  query,
  playlists,
  mutate,
  similar,
  onChoose,
  onShowAll,
}: {
  tracks: Schema<"Recording">[];
  total: number;
  limit: number | null;
  query: string;
  playlists: Schema<"Playlist">[];
  mutate: Mutate;
  similar: SimilarSongs;
  onChoose: (track: Schema<"Recording">) => void;
  onShowAll: () => void;
}) {
  if (tracks.length === 0) return null;
  const shown = limit === null ? tracks : tracks.slice(0, limit);
  const beyond = limit === null && shown.length < total;
  return (
    <section className="search-group" aria-labelledby="search-tracks">
      <GroupHead
        id="search-tracks"
        title="Tracks"
        more={
          limit !== null && shown.length < total
            ? { label: `Show all ${total}`, onClick: onShowAll }
            : undefined
        }
        note={beyond ? resultCount(shown.length, total) : undefined}
      />
      <TrackResultRows
        tracks={shown.map((track) => ({ ...track, row_id: track.id }))}
        playlists={playlists}
        mutate={mutate}
        similar={similar}
        onChoose={onChoose}
      />
      {beyond && <MoreInLibrary path="/library" query={query} label="tracks" />}
    </section>
  );
}

export function AlbumResults({
  releases,
  total,
  limit,
  query,
  onChoose,
  onShowAll,
}: {
  releases: Schema<"Release">[];
  total: number;
  limit: number | null;
  query: string;
  onChoose: (release: Schema<"Release">) => void;
  onShowAll: () => void;
}) {
  if (releases.length === 0) return null;
  const shown = limit === null ? releases : releases.slice(0, limit);
  return (
    <section className="search-group" aria-labelledby="search-albums">
      <GroupHead
        id="search-albums"
        title="Albums"
        more={
          limit !== null && shown.length < total
            ? { label: `Show all ${total} albums`, onClick: onShowAll }
            : undefined
        }
      />
      <div className="search-cards">
        {shown.map((release) => (
          <Link
            key={release.id}
            className="search-card"
            href={`/albums/${encodeURIComponent(release.id)}`}
            onClick={() => onChoose(release)}
            data-search-row=""
          >
            <Artwork
              size="small"
              release={release.id}
              fallback={{
                id: release.id,
                title: release.title,
                artist: release.artist,
              }}
            />
            <span className="search-card-copy">
              <strong title={release.title}>{release.title}</strong>
              <span>
                {releaseCreditLabel(release) ?? "Unknown artist"} ·{" "}
                {release.track_count}{" "}
                {release.track_count === 1 ? "track" : "tracks"}
                {release.duration_ms > 0 &&
                  ` · ${time(release.duration_ms / 1000)}`}
              </span>
            </span>
          </Link>
        ))}
      </div>
      {limit === null && shown.length < total && (
        <MoreInLibrary path="/albums" query={query} label="albums" />
      )}
    </section>
  );
}

export function ArtistResults({
  artists,
  complete,
  limit,
  query,
  onChoose,
  onShowAll,
}: {
  artists: ArtistHit[];
  complete: boolean;
  limit: number | null;
  query: string;
  onChoose: (artist: ArtistHit) => void;
  onShowAll: () => void;
}) {
  if (artists.length === 0) return null;
  const shown = limit === null ? artists : artists.slice(0, limit);
  return (
    <section className="search-group" aria-labelledby="search-artists">
      <GroupHead
        id="search-artists"
        title="Artists"
        more={
          limit !== null && (shown.length < artists.length || !complete)
            ? { label: "Show all artists", onClick: onShowAll }
            : undefined
        }
      />
      <div className="search-cards">
        {shown.map((artist) => (
          <Link
            key={artist.key}
            className="search-card"
            href={artist.href}
            onClick={() => onChoose(artist)}
            data-search-row=""
          >
            <span
              className="search-card-art"
              data-shape="round"
              aria-hidden="true"
            >
              <FallbackCover
                kind="artist"
                id={artist.key}
                title={artist.name}
              />
            </span>
            <span className="search-card-copy">
              <strong title={artist.name}>{artist.name}</strong>
              <span>{artistCounts(artist.tracks, artist.albums)}</span>
            </span>
          </Link>
        ))}
      </div>
      {limit === null && !complete && (
        <MoreInLibrary path="/artists" query={query} label="artists" />
      )}
    </section>
  );
}
