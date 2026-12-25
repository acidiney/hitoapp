import { afterEach, expect, test, vi } from "vitest";
import { changeMany, change } from "../sync";
import {
  invalidate,
  onInvalidated,
  type InvalidationScope,
  type RecordingChange,
} from "../invalidation";

afterEach(() => vi.unstubAllGlobals());

function acknowledge() {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (_path: string, init: RequestInit) => {
      const batch = JSON.parse(String(init.body));
      return Response.json({
        acknowledged: batch.operations.map((o: { id: string }) => o.id),
      });
    }),
  );
}

test("an accepted like announces the recording to every view", async () => {
  acknowledge();
  const seen: (string | null)[] = [];
  const stop = onInvalidated("recording", (id) => seen.push(id));
  await change("alice", { kind: "like_set", recording_id: "r1", liked: true });
  stop();
  expect(seen).toEqual(["r1"]);
});

test("a rejected change announces nothing", async () => {
  vi.stubGlobal(
    "fetch",
    vi.fn(async () => new Response("no", { status: 500 })),
  );
  const seen: (string | null)[] = [];
  const stop = onInvalidated("recording", (id) => seen.push(id));
  await changeMany("alice", [
    { kind: "like_set", recording_id: "r1", liked: true },
  ]).catch(() => undefined);
  stop();
  expect(seen).toEqual([]);
});

test("playlist changes announce the playlists list and stop after unsubscribe", async () => {
  acknowledge();
  const seen: (string | null)[] = [];
  const stop = onInvalidated("playlists", (id) => seen.push(id));
  await change("alice", {
    kind: "playlist_rename",
    playlist_id: "p1",
    name: "x",
  } as never);
  stop();
  invalidate("playlists");
  expect(seen).toEqual([null]);
});

function listenTo(...scopes: InvalidationScope[]) {
  const seen: [InvalidationScope, string | null, RecordingChange?][] = [];
  const stops = scopes.map((scope) =>
    onInvalidated(scope, (id, change) =>
      seen.push(change ? [scope, id, change] : [scope, id]),
    ),
  );
  return { seen, stop: () => stops.forEach((stop) => stop()) };
}

test("a full batch of playlist entries announces each playlist and the playlists list once", async () => {
  acknowledge();
  const { seen, stop } = listenTo("playlist", "playlists");
  await changeMany(
    "alice",
    Array.from({ length: 100 }, (_, index) => ({
      kind: "entry_insert" as const,
      playlist_id: index < 60 ? "p1" : "p2",
      entry_id: `e${index}`,
      recording_id: `r${index}`,
      position: index,
    })),
  );
  stop();
  expect(seen).toEqual([
    ["playlist", "p1"],
    ["playlists", null],
    ["playlist", "p2"],
  ]);
});

test("a batch announces every value in order and the reset that follows it", async () => {
  acknowledge();
  const { seen, stop } = listenTo("recording");
  await changeMany("alice", [
    { kind: "recording_title_inherit", recording_id: "r1" },
    { kind: "recording_artist_inherit", recording_id: "r1" },
    { kind: "recording_title_set", recording_id: "r1", title: "First" },
    { kind: "recording_title_set", recording_id: "r1", title: "Second" },
    { kind: "recording_title_inherit", recording_id: "r1" },
    { kind: "like_set", recording_id: "r1", liked: true },
    { kind: "like_set", recording_id: "r1", liked: false },
  ]);
  stop();
  expect(seen).toEqual([
    ["recording", "r1"],
    ["recording", "r1", { field: "title", value: "First" }],
    ["recording", "r1", { field: "title", value: "Second" }],
    ["recording", "r1"],
    ["recording", "r1", { liked: true }],
    ["recording", "r1", { liked: false }],
  ]);
});

test("a batch announces a reset of every recording again after a new value", async () => {
  acknowledge();
  const { seen, stop } = listenTo("recording");
  await changeMany("alice", [
    { kind: "release_title_inherit", release_id: "a1" },
    { kind: "release_artist_inherit", release_id: "a1" },
    { kind: "recording_artist_set", recording_id: "r1", artist: "Someone" },
    { kind: "release_artist_inherit", release_id: "a2" },
  ]);
  stop();
  expect(seen).toEqual([
    ["recording", null],
    ["recording", "r1", { field: "artist", value: "Someone" }],
    ["recording", null],
  ]);
});

test("two batches for the same playlist are announced separately", async () => {
  acknowledge();
  const { seen, stop } = listenTo("playlists");
  const remove = (entry_id: string) =>
    ({ kind: "entry_remove", playlist_id: "p1", entry_id }) as const;
  await changeMany("alice", [remove("e1"), remove("e2")]);
  await changeMany("alice", [remove("e3"), remove("e4")]);
  stop();
  expect(seen).toEqual([
    ["playlists", null],
    ["playlists", null],
  ]);
});
