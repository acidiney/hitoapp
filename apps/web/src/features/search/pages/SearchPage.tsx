import type { Schema } from "../../../shared/schema";
import { useState } from "react";
import { Link } from "@inertiajs/react";

import { usePlayer } from "../../playback/components/PlaybackProvider";
import { useMutation } from "../../../shared/hooks/useMutation";
import Button from "../../../shared/ui/Button";
import EmptyState from "../../../shared/ui/EmptyState";
import {
  AlbumResults,
  ArtistResults,
  TrackResults,
} from "../components/LibraryResults";
import RecentSearches from "../components/RecentSearches";
import SearchBar, { SearchHints } from "../components/SearchBar";
import SearchFilters, { type Scope } from "../components/SearchFilters";
import ServiceSections from "../components/ServiceSections";
import TopResult, { topResult } from "../components/TopResult";
import { useLiveQuery } from "../hooks/useLiveQuery";
import { useRecentPlay } from "../hooks/useRecentPlay";
import { useRecentSearches } from "../hooks/useRecentSearches";
import { useResultKeys } from "../hooks/useResultKeys";
import { useSearchedServices } from "../hooks/useSearchedServices";
import { useAutomaticLookups } from "../../metadata/hooks/useAutomaticLookups";
import { useArtistRadio } from "../../discovery/hooks/useArtistRadio";
import { useSimilarSongs } from "../../discovery/hooks/useSimilarSongs";
import { artistHits } from "../model/artistHits";
import { topResultKind } from "../model/ranking";
import {
  recentAlbum,
  recentArtist,
  recentTrack,
} from "../model/recentSearches";

const TRACK_PREVIEW = 8;
const CARD_PREVIEW = 6;
const ONE_SERVICE_PREVIEW = 10;
const EACH_SERVICE_PREVIEW = 5;

export default function SearchPage({
  user,
  playlists,
  query,
  recordings,
  releases,
  artists,
  artist_groups,
  connections,
  service_names,
}: Schema<"SearchPageProps">) {
  const player = usePlayer();
  const { mutate } = useMutation(user.id);
  const radio = useArtistRadio(user.id, player);
  const live = useLiveQuery(query);
  const keys = useResultKeys();
  const [scope, setScope] = useState<Scope>("all");
  const automatic =
    useAutomaticLookups(user.id).choices?.automatic_service_search ?? false;
  const artistResults = artistHits(artist_groups.items, artists.items);
  const found =
    recordings.items.length + releases.items.length + artistResults.length > 0;
  const similar = useSimilarSongs(user.id, player);
  const recent = useRecentSearches(user.id);
  const recentPlay = useRecentPlay(user.id, player, similar, recent, query);
  const { services, isOn, set } = useSearchedServices(
    user.id,
    connections,
    automatic,
  );
  const songScope = scope === "all" || scope === "tracks";
  const searched = (id: string) => songScope && isOn(id);
  const asked = services.filter((service) => searched(service.id));
  const unasked = services.filter((service) => !searched(service.id));
  const nameOf = (service: Schema<"PluginInstallation">) =>
    service_names[service.service_id] ?? service.manifest.name;
  const topKind = topResultKind(query, {
    tracks: recordings.items.length,
    releases: releases.items.length,
    artistNames: artistResults.map((artist) => artist.name),
  });
  const top = topResult(
    topKind,
    query,
    artistResults,
    artist_groups.items,
    releases.items,
    recordings.items,
  );
  function ask(chosen: Schema<"PluginInstallation">[]) {
    set(
      chosen.map((service) => service.id),
      true,
    );
    if (!songScope) setScope("all");
  }
  function toggleService(service: Schema<"PluginInstallation">) {
    if (searched(service.id)) set([service.id], false);
    else ask([service]);
  }
  function rememberTop() {
    if (top?.kind === "track") recent.remember(recentTrack(top.track));
    if (top?.kind === "release") recent.remember(recentAlbum(top.release));
    if (top?.kind === "artist") recent.remember(recentArtist(top.artist));
  }
  function playTop() {
    rememberTop();
    if (top?.kind === "track")
      void player.playQueue([top.track], 0, undefined, similar(top.track));
    else if (recordings.items.length > 0)
      void player.playQueue(recordings.items);
  }
  const showTop = scope === "all" && top !== null;
  const showTracks = scope === "all" || scope === "tracks";
  const showAlbums = scope === "all" || scope === "albums";
  const showArtists = scope === "artists" || (scope === "all" && !showTop);
  const preview = scope === "all" ? CARD_PREVIEW : null;
  const otherArtists =
    scope === "all" && top?.kind === "artist"
      ? artistResults.filter((artist) => artist.key !== top.artist.key)
      : artistResults;
  return (
    <div className="search-page">
      <h1 className="sr-only">Search</h1>
      <header className="search-header">
        <SearchBar
          value={live.draft}
          onChange={live.change}
          onSubmit={live.submit}
        />
        <SearchHints>
          {automatic && connections.length > 0 && (
            <span>
              Your search also goes to your connected services.{" "}
              <Link className="text-link" href="/settings?section=privacy">
                Change in Settings
              </Link>
            </span>
          )}
        </SearchHints>
        <SearchFilters
          scope={scope}
          onScope={setScope}
          providers={services}
          searched={searched}
          names={service_names}
          onToggle={toggleService}
        />
      </header>
      <div className="search-results" ref={keys.results} onKeyDown={keys.move}>
        {!query && (recent.items.length > 0 || recentPlay.problem) ? (
          <RecentSearches
            items={recent.items}
            starting={recentPlay.starting}
            problem={recentPlay.problem}
            onPlay={(item) => void recentPlay.play(item)}
            onOpen={recent.remember}
            onForget={recent.forget}
            onClear={recent.clear}
          />
        ) : !query ? (
          <EmptyState
            title="Search your library and connected services"
            text="Find an artist, album or track."
            libraryLink={false}
          />
        ) : (
          <>
            {found ? (
              <>
                <div className="search-lead">
                  {showTop && top && (
                    <section
                      className="search-group search-top"
                      aria-labelledby="search-top"
                    >
                      <div className="search-group-head">
                        <h2 id="search-top">Top result</h2>
                      </div>
                      <TopResult
                        result={top}
                        onPlay={playTop}
                        onOpen={rememberTop}
                        onRadio={(group) => void radio.start(group)}
                        radioBusy={radio.pending !== null}
                      />
                    </section>
                  )}
                  {showTracks && (
                    <TrackResults
                      tracks={recordings.items}
                      total={recordings.total}
                      limit={scope === "all" ? TRACK_PREVIEW : null}
                      query={query}
                      playlists={playlists}
                      mutate={mutate}
                      similar={similar}
                      onChoose={(track) => recent.remember(recentTrack(track))}
                      onShowAll={() => setScope("tracks")}
                    />
                  )}
                </div>
                {showAlbums && (
                  <AlbumResults
                    releases={releases.items}
                    total={releases.total}
                    limit={preview}
                    query={query}
                    onChoose={(release) =>
                      recent.remember(recentAlbum(release))
                    }
                    onShowAll={() => setScope("albums")}
                  />
                )}
                {(showArtists ||
                  (scope === "all" && otherArtists.length > 0)) && (
                  <ArtistResults
                    artists={showArtists ? artistResults : otherArtists}
                    complete={
                      artist_groups.items.length >= artist_groups.total &&
                      artists.items.length >= artists.total
                    }
                    limit={preview}
                    query={query}
                    onChoose={(artist) => recent.remember(recentArtist(artist))}
                    onShowAll={() => setScope("artists")}
                  />
                )}
              </>
            ) : asked.length > 0 ? (
              <p className="muted">
                Nothing in your library matches “{query}”.
              </p>
            ) : (
              <EmptyState
                title={`Nothing in your library matches “${query}”`}
                text={
                  unasked.length > 0
                    ? "Check the spelling or try fewer words. You can also turn on a connected service above."
                    : "Check the spelling or try fewer words. Connect a music service to search beyond your library."
                }
                libraryLink={false}
              >
                {unasked.length > 0 ? (
                  <Button variant="primary" onClick={() => ask(unasked)}>
                    Search{" "}
                    {unasked.length === 1
                      ? nameOf(unasked[0])
                      : "your connected services"}
                  </Button>
                ) : connections.length === 0 ? (
                  <Link
                    className="button primary"
                    href="/settings?section=plugins"
                  >
                    Connect a music service
                  </Link>
                ) : null}
              </EmptyState>
            )}
            <ServiceSections
              account={user.id}
              services={services}
              names={service_names}
              searched={searched}
              query={query}
              preview={
                scope === "tracks"
                  ? null
                  : asked.length > 1
                    ? EACH_SERVICE_PREVIEW
                    : ONE_SERVICE_PREVIEW
              }
              shown={{
                recordings: new Set(recordings.items.map((track) => track.id)),
                songs: new Set(),
              }}
              player={player}
              similar={similar}
              onPlayed={(track) => recent.remember(recentTrack(track))}
              onSeeAll={() => setScope("tracks")}
            />
            {found && unasked.length > 0 && (
              <div className="search-more">
                {unasked.map((service) => (
                  <Button key={service.id} onClick={() => ask([service])}>
                    Find more on {nameOf(service)}
                  </Button>
                ))}
              </div>
            )}
            {asked.length > 0 && (
              <p className="search-sent-note">
                This search was sent to {asked.map(nameOf).join(", ")}. Results
                stay outside your library until you add them.{" "}
                <Link className="text-link" href="/settings?section=privacy">
                  Change what gets sent
                </Link>
              </p>
            )}
          </>
        )}
      </div>
      {radio.notice && (
        <p
          className="radio-notice"
          role={radio.notice.tone === "error" ? "alert" : "status"}
          data-tone={radio.notice.tone}
        >
          {radio.notice.text}
        </p>
      )}
    </div>
  );
}
