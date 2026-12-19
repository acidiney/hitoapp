import type { Schema } from "../../../shared/schema";
import { createElement, useState, type ReactNode } from "react";
import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { beforeEach, expect, test, vi } from "vitest";
import { router } from "@inertiajs/react";
import AlbumIndexPage from "../pages/AlbumIndexPage";
import { pluginsApi } from "../../plugins/api/pluginsApi";

vi.mock("@inertiajs/react", () => ({
  router: { get: vi.fn(), visit: vi.fn() },
  useRemember: (initial: unknown) => useState(initial),
  Link: ({ children, href, ...rest }: { children: ReactNode; href: string }) =>
    createElement("a", { href, ...rest }, children),
}));
vi.mock("../../artwork/components/ArtworkProvider", () => ({
  useArtwork: () => ({
    generation: 0,
    revision: 0,
    loaded: () => {},
    missing: () => {},
  }),
}));
vi.mock("../../plugins/api/pluginsApi", () => ({
  pluginsApi: { settings: vi.fn(), importPlaylist: vi.fn() },
}));

beforeEach(() => {
  vi.mocked(router.visit).mockClear();
  vi.mocked(pluginsApi.settings).mockResolvedValue({
    credential_storage_ready: true,
    services: [
      { id: "svc", name: "Spotify public", base_url: "x", revision: 1 },
    ],
    installations: [
      {
        id: "installation",
        service_id: "svc",
        revision: 4,
        checked_at: 1,
        credential_set: true,
        manifest: {
          id: "org.hito.spotify",
          name: "Spotify public",
          protocol_version: 1,
          capabilities: ["playlists"],
        },
      },
    ],
  } as unknown as Schema<"PluginSettings">);
});

function props(items: Schema<"Release">[]): Schema<"AlbumIndexPageProps"> {
  return {
    user: { id: "alice" },
    query: "",
    releases: { items, total: items.length, offset: 0, limit: 50 },
  } as unknown as Schema<"AlbumIndexPageProps">;
}

const release = {
  id: "a",
  title: "Album a",
  artist: "Lume Areia",
  artist_id: "artist-1",
  track_count: 4,
  duration_ms: 1000,
} as unknown as Schema<"Release">;

test("Albums imports an album link as a playlist copy and opens it", async () => {
  vi.mocked(pluginsApi.importPlaylist).mockImplementation(
    async (_account, _installation, body) => ({
      request_id: body.request_id,
      playlist_id: "playlist-from-album",
    }),
  );
  render(createElement(AlbumIndexPage, props([release])));
  fireEvent.click(screen.getByRole("button", { name: "Import from a link" }));
  const dialog = await screen.findByRole("dialog", { name: "Import an album" });
  const input = await within(dialog).findByRole("textbox", {
    name: "Album link or identifier",
  });
  expect(within(dialog).getByText(/open\.spotify\.com\/album\//)).toBeTruthy();
  const link = "https://open.spotify.com/album/1A2b3C";
  fireEvent.change(input, { target: { value: link } });
  expect(
    within(dialog).getByText(
      "Album link recognised. Hito adds it to your playlists.",
    ),
  ).toBeTruthy();
  await act(async () => {
    fireEvent.click(
      within(dialog).getByRole("button", { name: "Import a copy" }),
    );
  });
  await waitFor(() =>
    expect(router.visit).toHaveBeenCalledExactlyOnceWith(
      "/playlists/playlist-from-album",
    ),
  );
  expect(vi.mocked(pluginsApi.importPlaylist).mock.calls[0]).toEqual([
    "alice",
    "installation",
    {
      request_id: expect.any(String),
      installation_revision: 4,
      playlist_reference: link,
    },
    expect.any(AbortSignal),
  ]);
});

test("an empty Albums page still offers to import from a link", async () => {
  render(createElement(AlbumIndexPage, props([])));
  fireEvent.click(screen.getByRole("button", { name: "Import from a link" }));
  expect(
    await screen.findByRole("dialog", { name: "Import an album" }),
  ).toBeTruthy();
});
