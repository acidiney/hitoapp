import {
  createElement,
  type AnchorHTMLAttributes,
  type ReactNode,
} from "react";
import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import {
  afterEach,
  onTestFinished,
  beforeEach,
  expect,
  test,
  vi,
} from "vitest";
import NowPlayingLike from "../components/NowPlayingLike";
import TrackTable, { type TrackRow } from "../components/TrackTable";
import { TrackActionsProvider } from "../components/TrackActionsProvider";
import LikesPage from "../../catalog/pages/LikesPage";
import HomePage from "../../home/pages/HomePage";
import { useMutation } from "../../../shared/hooks/useMutation";
import { NoticeBanner, NoticeProvider } from "../../../shared/ui/Notices";
import { invalidate } from "../../../shared/invalidation";
import { lockedEvent } from "../../../shared/http";
import { change, changeMany } from "../../../shared/sync";
import { deferred, flush } from "../../../test/async";
import type { Schema } from "../../../shared/schema";

const browser = vi.hoisted(() => {
  const navigated = new Set<() => void>();
  const entry: { kept: Record<string, unknown> } = { kept: {} };
  return {
    entry,
    navigated,
    router: {
      visit: vi.fn(),
      reload: vi.fn(),
      on: (_name: string, listener: () => void) => {
        navigated.add(listener);
        return () => navigated.delete(listener);
      },
      remember: vi.fn((value: unknown, key: string) => {
        entry.kept = { ...entry.kept, [key]: value };
      }),
      restore: (key: string) => entry.kept[key],
    },
  };
});
const { router } = browser;
const player = vi.hoisted(() => ({
  playQueue: vi.fn(async () => {}),
  subscribe: () => () => {},
  snapshot: () => ({ current: null, shuffle: false }),
}));
vi.mock("../components/PlaybackProvider", () => ({ usePlayer: () => player }));
vi.mock("../../artwork/components/Artwork", () => ({ default: () => null }));
vi.mock("@inertiajs/react", () => ({
  router: browser.router,
  Link: ({ children, ...props }: AnchorHTMLAttributes<HTMLAnchorElement>) =>
    createElement("a", props, children),
}));

type Sent = {
  liked: boolean;
  keepalive?: boolean;
  signal?: AbortSignal | null;
  accept(): Promise<void>;
  lose(): Promise<void>;
  refuse(status: number): Promise<void>;
  loseAnswer(): Promise<void>;
};

function connect(saved: Record<string, boolean> = {}) {
  const likes = new Map(Object.entries(saved));
  const sent: Sent[] = [];
  const lookups: string[][] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init: RequestInit) => {
      const body = JSON.parse(String(init.body));
      if (path === "/api/v1/recordings/lookup") {
        lookups.push(body.recording_ids);
        return Response.json(
          body.recording_ids.map((id: string) => ({
            id,
            liked: likes.get(id) ?? false,
          })),
        );
      }
      const answer = deferred<Response>();
      const { id, action } = body.operations[0];
      const save = () => likes.set(action.recording_id, action.liked);
      const settle = async (finish: () => void) => {
        finish();
        await flush();
      };
      init.signal?.addEventListener("abort", () =>
        answer.reject(new DOMException("Aborted", "AbortError")),
      );
      sent.push({
        liked: action.liked,
        keepalive: init.keepalive,
        signal: init.signal,
        accept: () =>
          settle(() => {
            save();
            answer.resolve(Response.json({ acknowledged: [id] }));
          }),
        lose: () => settle(() => answer.reject(new TypeError("offline"))),
        refuse: (status) =>
          settle(() =>
            answer.resolve(Response.json({ error: "Refused" }, { status })),
          ),
        loseAnswer: () =>
          settle(() => {
            save();
            answer.reject(new TypeError("offline"));
          }),
      });
      return answer.promise;
    }),
  );
  return { likes, sent, lookups };
}

const track = (over: Partial<TrackRow> = {}): TrackRow => ({
  id: "r1",
  row_id: "row-1",
  title: "Salt Flats",
  artist: "Cartographers",
  duration_ms: 185_000,
  available: true,
  liked: false,
  inherited_title: "Salt Flats",
  inherited_artist: "Cartographers",
  plays_from_services: false,
  ...over,
});

function List({ account, tracks }: { account: string; tracks: TrackRow[] }) {
  const { mutate } = useMutation(account);
  return createElement(TrackTable, {
    rows: tracks.map((row) => ({ kind: "recording" as const, track: row })),
    playlists: [],
    mutate,
  });
}

function shell(page: ReactNode, account = "alice") {
  return createElement(
    NoticeProvider,
    null,
    createElement(TrackActionsProvider, {
      account,
      playlists: [],
      children: page,
    }),
    createElement(NoticeBanner),
  );
}

const rows = (tracks: TrackRow[], account = "alice") =>
  shell(createElement(List, { account, tracks }), account);

const hearts = () =>
  screen
    .getAllByRole("button", { name: /^(Unlike|Like) Salt Flats$/ })
    .map((heart) => heart.getAttribute("aria-pressed") === "true");
const tap = (at = 0) =>
  fireEvent.click(
    screen.getAllByRole("button", { name: /^(Unlike|Like) Salt Flats$/ })[at],
  );
const notice = () => screen.queryByRole("status")?.textContent ?? "";
const announced = async (id: string | null) => {
  act(() => invalidate("recording", id));
  await flush();
};

beforeEach(() => {
  browser.entry.kept = {};
  browser.navigated.clear();
  router.reload.mockClear();
  vi.spyOn(console, "info").mockImplementation(() => {});
  vi.spyOn(console, "warn").mockImplementation(() => {});
});
afterEach(() => vi.useRealTimers());

test("every heart for a recording fills on the tap and the page is not fetched again", async () => {
  const { sent } = connect();
  render(
    shell([
      createElement(List, {
        key: "list",
        account: "alice",
        tracks: [track(), track({ row_id: "row-2" })],
      }),
      createElement(NowPlayingLike, { key: "now", track: track() }),
    ]),
  );
  expect(hearts()).toEqual([false, false, false]);
  tap();
  expect(hearts()).toEqual([true, true, true]);
  expect(sent.map((request) => request.liked)).toEqual([true]);
  await sent[0].accept();
  expect(hearts()).toEqual([true, true, true]);
  expect(router.reload).not.toHaveBeenCalled();
});

test("a like that cannot be saved empties every heart again and says so", async () => {
  const { sent } = connect();
  render(rows([track(), track({ row_id: "row-2" })]));
  tap(1);
  expect(hearts()).toEqual([true, true]);
  await sent[0].lose();
  expect(hearts()).toEqual([false, false]);
  expect(notice()).toContain("Hito cannot be reached right now");
});

test("a like nobody answers is undone after fifteen seconds and says so", async () => {
  vi.useFakeTimers();
  onTestFinished(() => void vi.useRealTimers());
  const { sent } = connect();
  render(rows([track()]));
  tap();
  await act(() => vi.advanceTimersByTimeAsync(14_000));
  expect(hearts()).toEqual([true]);
  await act(() => vi.advanceTimersByTimeAsync(1_000));
  expect(sent[0].signal?.aborted).toBe(true);
  expect(hearts()).toEqual([false]);
  expect(notice()).not.toBe("");
});

test("the last of two quick taps is what the server keeps", async () => {
  const { likes, sent } = connect();
  render(rows([track()]));
  tap();
  tap();
  expect(hearts()).toEqual([false]);
  expect(sent).toHaveLength(1);
  await sent[0].accept();
  expect(hearts()).toEqual([false]);
  expect(sent.map((request) => request.liked)).toEqual([true, false]);
  await sent[1].accept();
  expect(hearts()).toEqual([false]);
  expect(likes.get("r1")).toBe(false);
});

test("three quick taps save one like", async () => {
  const { likes, sent } = connect();
  render(rows([track()]));
  tap();
  tap();
  tap();
  expect(hearts()).toEqual([true]);
  await sent[0].accept();
  expect(sent).toHaveLength(1);
  expect(hearts()).toEqual([true]);
  expect(likes.get("r1")).toBe(true);
});

test("a first tap that fails still sends the second tap", async () => {
  const { likes, sent } = connect({ r1: true });
  render(rows([track({ liked: true })]));
  tap();
  tap();
  await sent[0].loseAnswer();
  expect(likes.get("r1")).toBe(false);
  expect(sent.map((request) => request.liked)).toEqual([false, true]);
  await sent[1].accept();
  expect(hearts()).toEqual([true]);
  expect(likes.get("r1")).toBe(true);
});

test("a second tap that fails goes back to what the first tap saved", async () => {
  const { sent } = connect();
  render(rows([track()]));
  tap();
  tap();
  await sent[0].accept();
  await sent[1].refuse(500);
  expect(hearts()).toEqual([true]);
  expect(notice()).toContain("Refused");
});

test("a saved like whose answer was lost is found again", async () => {
  const { sent, lookups } = connect();
  render(rows([track()]));
  tap();
  await sent[0].loseAnswer();
  await waitFor(() => expect(hearts()).toEqual([true]));
  expect(lookups).toEqual([["r1"]]);
});

test("a change from another tab reaches the heart and our own echo does not move it", async () => {
  const { likes, sent } = connect();
  render(rows([track()]));
  tap();
  await announced("r1");
  expect(hearts()).toEqual([true]);
  await sent[0].accept();
  await announced("r1");
  expect(hearts()).toEqual([true]);
  likes.set("r1", false);
  await announced("r1");
  expect(hearts()).toEqual([false]);
  likes.set("r1", true);
  await announced(null);
  expect(hearts()).toEqual([true]);
  expect(router.reload).not.toHaveBeenCalled();
});

test("another tab's change during our own request is checked once ours settles", async () => {
  const { likes, sent } = connect();
  render(rows([track()]));
  tap();
  const accept = sent[0].accept;
  await announced("r1");
  await act(async () => {
    const settled = accept();
    likes.set("r1", false);
    await settled;
  });
  expect(hearts()).toEqual([false]);
});

test("leaving the page and coming back before the answer keeps the like", async () => {
  const { sent } = connect();
  const view = render(rows([track()]));
  tap();
  view.rerender(shell(createElement("p", null, "Elsewhere")));
  expect(sent[0].signal?.aborted).toBe(false);
  view.rerender(rows([track()]));
  expect(hearts()).toEqual([true]);
  await sent[0].accept();
  expect(hearts()).toEqual([true]);
});

test("only a single like asks the browser to finish it while the tab closes", async () => {
  const { sent } = connect();
  render(rows([track()]));
  tap();
  expect(sent[0].keepalive).toBe(true);
  const like = { kind: "like_set" as const, recording_id: "r2", liked: true };
  void changeMany("alice", [like, like]).catch(() => {});
  void change("alice", { ...like, kind: "recording_title_inherit" }).catch(
    () => {},
  );
  expect(sent.slice(1).map((request) => request.keepalive)).toEqual([
    false,
    false,
  ]);
});

test("a page that disagrees with this tab's like is checked without the change stream", async () => {
  const { likes, sent, lookups } = connect();
  const view = render(rows([track()]));
  tap();
  await sent[0].accept();
  view.rerender(shell(createElement("p", null, "Elsewhere")));
  likes.set("r1", false);
  view.rerender(rows([track()]));
  await waitFor(() => expect(hearts()).toEqual([false]));
  expect(lookups).toEqual([["r1"]]);
});

test("a page brought back from history after a full load shows the like it was left with", async () => {
  const { sent } = connect();
  const before = render(rows([track()]));
  tap();
  await sent[0].accept();
  before.unmount();
  const left = browser.entry.kept;
  browser.entry.kept = {};
  render(rows([track()]));
  expect(hearts()).toEqual([false]);
  browser.entry.kept = left;
  act(() => browser.navigated.forEach((listener) => listener()));
  expect(hearts()).toEqual([true]);
  await flush();
  expect(hearts()).toEqual([true]);
});

test("many changes at once rewrite the history entry once", async () => {
  connect();
  render(rows([track()]));
  router.remember.mockClear();
  act(() => {
    for (let at = 0; at < 50; at++)
      invalidate("recording", `r${at}`, { liked: true });
  });
  await flush();
  expect(router.remember).toHaveBeenCalledTimes(1);
  expect(hearts()).toEqual([true]);
});

test("one account never sees another account's like", async () => {
  const { sent } = connect();
  const view = render(rows([track()], "alice"));
  tap();
  await sent[0].accept();
  tap();
  tap();
  expect(hearts()).toEqual([true]);
  view.rerender(rows([track()], "bob"));
  expect(hearts()).toEqual([false]);
  await flush();
  expect(hearts()).toEqual([false]);
  expect(
    sent.slice(1).every((request) => request.signal?.aborted === true),
  ).toBe(true);
  expect(notice()).toBe("");
});

test("an answer meant for the last account does not reach the next one", async () => {
  const answer = deferred<Response>();
  vi.stubGlobal(
    "fetch",
    vi.fn(async () => answer.promise),
  );
  const view = render(rows([track()], "alice"));
  await announced("r1");
  view.rerender(rows([track()], "bob"));
  answer.resolve(Response.json([{ id: "r1", liked: true }]));
  await flush();
  expect(hearts()).toEqual([false]);
});

test("a session locked during the request raises the lock and undoes the heart", async () => {
  const locked = vi.fn();
  window.addEventListener(lockedEvent, locked);
  const { sent } = connect();
  render(rows([track()]));
  tap();
  await sent[0].refuse(423);
  window.removeEventListener(lockedEvent, locked);
  expect(locked).toHaveBeenCalled();
  expect(hearts()).toEqual([false]);
});

const shared = {
  errors: {},
  native_playback: false,
  lock: { pin_enabled: false, idle_minutes: 0, locked: false },
  user: { id: "alice", username: "alice", admin: false },
  libraries: [],
  playlists: [],
  connections: [],
  service_names: {},
} as unknown as Schema<"SharedPageProps">;

test("the liked tracks page fetches its list again once a like is saved", async () => {
  const { sent } = connect({ r1: true });
  render(
    shell(
      createElement(LikesPage, {
        ...shared,
        query: "",
        recordings: {
          items: [track({ liked: true })],
          total: 1,
          offset: 0,
          limit: 100,
        },
      } as unknown as Schema<"CatalogPageProps">),
    ),
  );
  tap();
  expect(hearts()).toEqual([false]);
  expect(router.reload).not.toHaveBeenCalled();
  await sent[0].accept();
  expect(router.reload).toHaveBeenCalledTimes(1);
  expect(router.reload).toHaveBeenCalledWith(
    expect.objectContaining({ only: ["recordings"] }),
  );
});

test("a newer like replaces the liked tracks fetch that is still running", async () => {
  const cancel = vi.fn();
  router.reload.mockImplementation((options) =>
    options.onCancelToken({ cancel }),
  );
  connect();
  render(
    shell(
      createElement(LikesPage, {
        ...shared,
        query: "",
        recordings: { items: [], total: 0, offset: 0, limit: 100 },
      } as unknown as Schema<"CatalogPageProps">),
    ),
  );
  act(() => invalidate("recording", "r1", { liked: true }));
  expect(cancel).not.toHaveBeenCalled();
  act(() => invalidate("recording", "r2", { liked: true }));
  expect(cancel).toHaveBeenCalledTimes(1);
  expect(router.reload).toHaveBeenCalledTimes(2);
});

test("home counts liked tracks again once a like is saved", async () => {
  connect();
  render(
    shell(
      createElement(HomePage, {
        ...shared,
        home: {
          has_music: true,
          liked_count: 1,
          recent_albums: [],
          recently_added: [],
          unheard: [],
        },
        artists: { items: [], total: 0, offset: 0, limit: 20 },
      } as unknown as Schema<"HomePageProps">),
    ),
  );
  act(() => invalidate("recording", "r1", { liked: true }));
  expect(router.reload).toHaveBeenCalledWith(
    expect.objectContaining({ only: ["home"] }),
  );
});
