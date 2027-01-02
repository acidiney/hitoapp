import type { Schema } from "../../../shared/schema";
import { createElement, type ReactNode } from "react";
import {
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { beforeEach, expect, test, vi } from "vitest";
import SearchPage from "../pages/SearchPage";
import {
  parseRecent,
  RECENT_LIMIT,
  withRecent,
  type RecentSearch,
} from "../model/recentSearches";
import { clearRecent, readRecent } from "../model/recentStorage";

const { player, start } = vi.hoisted(() => {
  const start = vi.fn().mockResolvedValue(true);
  return {
    start,
    player: {
      playQueue: vi.fn().mockResolvedValue(undefined),
      prepareSelection: vi.fn(() => start),
      subscribe: () => () => {},
      snapshot: () => ({ current: null }),
    },
  };
});
vi.mock("../../playback/components/PlaybackProvider", () => ({
  usePlayer: () => player,
}));
vi.mock("../../../shared/hooks/useMutation", () => ({
  useMutation: () => ({
    mutate: vi.fn(async () => ({ ok: true })),
    pending: false,
  }),
}));
vi.mock("@inertiajs/react", () => ({
  router: { get: vi.fn() },
  Link: ({
    href,
    children,
    onClick,
    ...rest
  }: {
    href: string;
    children: ReactNode;
    onClick?: () => void;
  }) =>
    createElement(
      "a",
      {
        href,
        ...rest,
        onClick: (event: Event) => {
          event.preventDefault();
          onClick?.();
        },
      },
      children,
    ),
}));

const track = (id: string, title: string): Schema<"Recording"> => ({
  id,
  title,
  artist: "Shore",
  inherited_title: title,
  inherited_artist: "Shore",
  library_id: "library",
  album: "Tide",
  release_id: "tide",
  duration_ms: 63000,
  available: true,
  liked: false,
  plays_from_services: false,
});
const page = <T>(items: T[]) => ({
  items,
  total: items.length,
  offset: 0,
  limit: 8,
});
const props = (
  query: string,
  over: Partial<Schema<"SearchPageProps">> = {},
): Schema<"SearchPageProps"> => ({
  errors: {},
  native_playback: false,
  lock: { pin_enabled: false, idle_minutes: 0, locked: false },
  user: { id: "alice", username: "Alice", admin: false },
  libraries: [],
  playlists: [],
  query,
  recordings: page(
    query ? [track("r1", "Morning"), track("r2", "Evening")] : [],
  ),
  releases: page(
    query
      ? [
          {
            id: "tide",
            library_id: "library",
            title: "Tide",
            artist: "Shore",
            artist_id: "shore",
            duration_ms: 1000,
            track_count: 3,
            inferred_artist: null,
            year: null,
          },
        ]
      : [],
  ),
  artists: page(
    query
      ? [
          {
            id: "shore",
            library_id: "library",
            name: "Shore",
            recording_count: 3,
            release_count: 1,
          },
        ]
      : [],
  ),
  artist_groups: page([]),
  connections: [],
  service_names: {},
  ...over,
});
const titles = () =>
  within(screen.getByRole("region", { name: "Recent searches" }))
    .getAllByRole("listitem")
    .map((row) => row.querySelector("strong")?.textContent);

function answer(found: Schema<"Recording">[]) {
  const asked: string[][] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init?: RequestInit) => {
      if (path !== "/api/v1/recordings/lookup")
        return new Response("{}", { status: 500 });
      asked.push(JSON.parse(init?.body as string).recording_ids);
      return Response.json(found);
    }),
  );
  return asked;
}

beforeEach(() => {
  clearRecent("alice");
  start.mockClear();
  answer([]);
});

test("what the listener opens from a search is listed when the search is empty, newest first", () => {
  const view = render(createElement(SearchPage, props("tide")));
  const tracks = screen.getByRole("region", { name: "Tracks" });
  fireEvent.click(within(tracks).getByRole("button", { name: "Play Morning" }));
  fireEvent.click(
    within(screen.getByRole("region", { name: "Albums" })).getByRole("link", {
      name: /Tide/,
    }),
  );
  fireEvent.click(
    within(screen.getByRole("region", { name: "Artists" })).getByRole("link", {
      name: /Shore/,
    }),
  );
  fireEvent.click(within(tracks).getByRole("link", { name: "Morning" }));
  expect(screen.queryByRole("region", { name: "Recent searches" })).toBeNull();
  view.rerender(createElement(SearchPage, props("")));
  expect(titles()).toEqual(["Morning", "Shore", "Tide"]);
  expect(screen.getByText("Track · Shore")).toBeTruthy();
  expect(screen.getByText("Album · Shore")).toBeTruthy();
  expect(screen.getByRole("link", { name: /Tide/ }).getAttribute("href")).toBe(
    "/albums/tide",
  );
});

test("a song played from a connected service is listed too", async () => {
  const connection: Schema<"PluginInstallation"> = {
    id: "connection",
    service_id: "service",
    revision: 1,
    checked_at: 1,
    credential_set: false,
    manifest: {
      id: "org.hito.fixture",
      name: "Fixture service",
      protocol_version: 1,
      capabilities: ["search", "sources"],
    },
  };
  const found = track("r9", "Harbour");
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string) =>
      path === "/api/v1/plugins/connection/search"
        ? Response.json({
            items: [
              {
                id: "remote",
                title: found.title,
                artist: found.artist,
                duration_ms: found.duration_ms,
                recording: found,
              },
            ],
          })
        : new Response("{}", { status: 500 }),
    ),
  );
  const view = render(
    createElement(SearchPage, props("tide", { connections: [connection] })),
  );
  fireEvent.click(
    within(screen.getByRole("group", { name: "Searching in" })).getByRole(
      "button",
      { name: /Fixture service/ },
    ),
  );
  fireEvent.click(await screen.findByRole("button", { name: "Play Harbour" }));
  await waitFor(() => expect(readRecent("alice")).toContain("Harbour"));
  view.rerender(createElement(SearchPage, props("")));
  expect(titles()).toEqual(["Harbour"]);
});

test("typing alone keeps nothing", () => {
  const view = render(createElement(SearchPage, props("tide")));
  view.rerender(createElement(SearchPage, props("")));
  expect(screen.queryByRole("region", { name: "Recent searches" })).toBeNull();
  expect(
    screen.getByText("Search your library and connected services"),
  ).toBeTruthy();
});

test("one entry or the whole list can be removed", () => {
  const view = render(createElement(SearchPage, props("tide")));
  fireEvent.click(screen.getByRole("button", { name: "Play Morning" }));
  fireEvent.click(screen.getByRole("button", { name: "Play Evening" }));
  view.rerender(createElement(SearchPage, props("")));
  fireEvent.click(
    screen.getByRole("button", { name: "Remove Morning from recent searches" }),
  );
  expect(titles()).toEqual(["Evening"]);
  fireEvent.click(screen.getByRole("button", { name: "Clear all" }));
  expect(screen.queryByRole("region", { name: "Recent searches" })).toBeNull();
  expect(readRecent("alice")).toBeNull();
});

test("a recent track plays as the server knows it now", async () => {
  const view = render(createElement(SearchPage, props("tide")));
  fireEvent.click(screen.getByRole("button", { name: "Play Morning" }));
  view.rerender(createElement(SearchPage, props("")));
  const asked = answer([track("r1", "Morning, renamed")]);
  fireEvent.click(screen.getByRole("button", { name: /^Play Morning/ }));
  await waitFor(() => expect(titles()).toEqual(["Morning, renamed"]));
  expect(asked).toEqual([["r1"]]);
  expect(start).toHaveBeenCalledTimes(1);
});

test("a recent track that left the library says so and is removed", async () => {
  const view = render(createElement(SearchPage, props("tide")));
  fireEvent.click(screen.getByRole("button", { name: "Play Morning" }));
  view.rerender(createElement(SearchPage, props("")));
  fireEvent.click(screen.getByRole("button", { name: /^Play Morning/ }));
  expect((await screen.findByRole("alert")).textContent).toBe(
    "“Morning” is no longer in your library.",
  );
  expect(start).not.toHaveBeenCalled();
  expect(screen.queryByText("Track · Shore")).toBeNull();
});

test("each account sees only its own recent searches", () => {
  const view = render(createElement(SearchPage, props("tide")));
  fireEvent.click(screen.getByRole("button", { name: "Play Morning" }));
  view.rerender(
    createElement(
      SearchPage,
      props("", { user: { id: "bruno", username: "Bruno", admin: false } }),
    ),
  );
  expect(screen.queryByRole("region", { name: "Recent searches" })).toBeNull();
});

test("the list is bounded and unreadable storage is ignored", () => {
  const items = Array.from({ length: RECENT_LIMIT + 3 }, (_, index) => ({
    kind: "track" as const,
    id: `t${index}`,
    title: `Song ${index}`,
    artist: null,
    release: null,
  })).reduce<RecentSearch[]>(withRecent, []);
  expect(items).toHaveLength(RECENT_LIMIT);
  expect(items[0].title).toBe(`Song ${RECENT_LIMIT + 2}`);
  expect(parseRecent("not json")).toEqual([]);
  expect(parseRecent('[{"kind":"script","id":"x","title":"X"}]')).toEqual([]);
});
