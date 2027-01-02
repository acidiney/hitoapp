import type { Schema } from "../../../shared/schema";
import { releaseCreditLabel } from "../../catalog/model/albumCredit";
import type { ArtistHit } from "./artistHits";

export const RECENT_LIMIT = 20;

const PAGES = {
  track: "/recordings/",
  album: "/albums/",
  artist: "/artists/",
  artist_group: "/artist-groups/",
} as const;

export type RecentKind = keyof typeof PAGES;

export type RecentSearch = {
  kind: RecentKind;
  id: string;
  title: string;
  artist: string | null;
  release: string | null;
};

const text = (value: unknown): value is string =>
  typeof value === "string" && value !== "";

function readable(value: unknown): value is RecentSearch {
  if (typeof value !== "object" || value === null) return false;
  const item = value as Record<string, unknown>;
  return (
    text(item.kind) &&
    Object.hasOwn(PAGES, item.kind) &&
    text(item.id) &&
    text(item.title) &&
    (item.artist === null || text(item.artist)) &&
    (item.release === null || text(item.release))
  );
}

export function parseRecent(stored: string | null): RecentSearch[] {
  try {
    const parsed: unknown = JSON.parse(stored ?? "[]");
    return Array.isArray(parsed)
      ? parsed.filter(readable).slice(0, RECENT_LIMIT)
      : [];
  } catch {
    return [];
  }
}

export const sameRecent = (
  one: Pick<RecentSearch, "kind" | "id">,
  other: Pick<RecentSearch, "kind" | "id">,
) => one.kind === other.kind && one.id === other.id;

export function withRecent(
  items: RecentSearch[],
  chosen: RecentSearch,
): RecentSearch[] {
  return [chosen, ...items.filter((item) => !sameRecent(item, chosen))].slice(
    0,
    RECENT_LIMIT,
  );
}

export function recentHref(item: Pick<RecentSearch, "kind" | "id">): string {
  return `${PAGES[item.kind]}${encodeURIComponent(item.id)}`;
}

export function recentDetail(item: RecentSearch): string {
  if (item.kind === "track")
    return `Track · ${item.artist ?? "Unknown artist"}`;
  if (item.kind === "album")
    return `Album · ${item.artist ?? "Unknown artist"}`;
  return "Artist";
}

export function recentTrack(
  track: Pick<Schema<"Recording">, "id" | "title" | "artist" | "release_id">,
): RecentSearch {
  return {
    kind: "track",
    id: track.id,
    title: track.title,
    artist: track.artist || null,
    release: track.release_id ?? null,
  };
}

export function recentAlbum(release: Schema<"Release">): RecentSearch {
  return {
    kind: "album",
    id: release.id,
    title: release.title,
    artist: releaseCreditLabel(release),
    release: release.id,
  };
}

export function recentArtist(artist: ArtistHit): RecentSearch {
  return {
    kind: artist.kind,
    id: artist.id,
    title: artist.name,
    artist: null,
    release: null,
  };
}
