import type { Schema } from "../../../shared/schema";
import { useMemo, useState } from "react";
import { pluginsApi } from "../../plugins/api/pluginsApi";
import { useRequestScope } from "../../../shared/hooks/useRequestScope";
import { errorMessage } from "../../../shared/format";
import { log } from "../../../shared/log";
import { credentialFailureMessage } from "../../plugins/model/credentialRequirements";

import type { Player } from "../../playback/model";
import type { SimilarSongs } from "./useSimilarSongs";

const PAGE = 20;
const WIDEST = 50;

type Work = {
  generation: number;
  search: AbortController | null;
  more: AbortController | null;
  adoptions: Map<string, AbortController>;
  saved: ReadonlyMap<string, Schema<"Recording">>;
};
export type SelectionIntent = "play" | "save" | "play_next" | "queue";
export type ProviderSelection = {
  id: string;
  intent: SelectionIntent;
  pending: boolean;
  error: string;
};

const selectionKey = (id: string, intent: SelectionIntent) =>
  JSON.stringify([id, intent]);

function withSelection(
  selections: readonly ProviderSelection[],
  next: ProviderSelection,
) {
  return [
    ...selections.filter(
      (selection) =>
        selection.id !== next.id ||
        (selection.pending && selection.intent !== next.intent),
    ),
    next,
  ];
}
function withOwned(
  saved: ReadonlyMap<string, Schema<"Recording">>,
  results: Schema<"ServiceSearchResult">[],
): ReadonlyMap<string, Schema<"Recording">> {
  const next = new Map(saved);
  for (const { id, recording } of results)
    if (recording && !next.has(id)) next.set(id, recording);
  return next;
}

type Results = {
  owner: Work;
  generation: number;
  query: string;
  items: Schema<"ServiceSearchResult">[];
  next: string | null;
  cursors: (string | null)[];
  page: number;
  pending: boolean;
  asked: number;
  extending: boolean;
  extendError: string;
  error: string;
  saved: ReadonlyMap<string, Schema<"Recording">>;
  selections: readonly ProviderSelection[];
};

const extendable = (results: Results) =>
  !results.pending &&
  (results.next !== null ||
    (results.asked < WIDEST && results.items.length >= results.asked));

export function useDiscovery(
  account: string,
  connection: Schema<"PluginInstallation"> | null,
  player: Pick<Player, "prepareSelection" | "addToQueue" | "playNext">,
  similar?: SimilarSongs,
  onPlayed?: (track: Schema<"Recording">) => void,
) {
  const scope = useRequestScope(
    JSON.stringify([account, connection?.id, connection?.revision]),
  );
  const owner = useMemo<Work>(
    () => ({
      generation: 0,
      search: null,
      more: null,
      adoptions: new Map(),
      saved: new Map(),
    }),
    [scope],
  );
  const [snapshot, setSnapshot] = useState<Results | null>(null);
  const current = snapshot?.owner === owner ? snapshot : null;
  async function loadPage(
    query: string,
    cursors: (string | null)[],
    page: number,
    previous: Results | null,
  ) {
    const request = scope.capture();
    if (
      !request.active() ||
      !connection?.manifest.capabilities.includes("search")
    )
      return false;
    owner.search?.abort();
    owner.more?.abort();
    owner.more = null;
    for (const adoption of owner.adoptions.values()) adoption.abort();
    owner.adoptions.clear();
    const controller = new AbortController();
    owner.search = controller;
    const generation = ++owner.generation;
    query = query.trim();
    const initial: Results = {
      owner,
      generation,
      query,
      items: previous?.items ?? [],
      next: previous?.next ?? null,
      cursors: previous?.cursors ?? [null],
      page: previous?.page ?? 0,
      pending: Boolean(query),
      asked: PAGE,
      extending: false,
      extendError: "",
      error: "",
      saved: owner.saved,
      selections: [],
    };
    setSnapshot(initial);
    if (!query) {
      owner.search = null;
      return true;
    }
    const signal = AbortSignal.any([request.signal, controller.signal]);
    const active = () =>
      request.active() && owner.generation === generation && !signal.aborted;
    try {
      const result = await pluginsApi.search(
        account,
        connection.id,
        {
          installation_revision: connection.revision,
          query,
          cursor: cursors[page],
          limit: PAGE,
        },
        signal,
      );
      if (!active()) return false;
      const next = result.next_cursor ?? null;
      const repeated =
        next !== null && cursors.slice(0, page + 1).includes(next);
      owner.saved = withOwned(owner.saved, result.items);
      setSnapshot({
        ...initial,
        saved: owner.saved,
        items: result.items,
        cursors,
        page,
        next: repeated ? null : next,
        pending: false,
        error: repeated
          ? "This service repeated a results page. Search again to continue."
          : "",
      });
      log.info("discovery.search_completed", {
        account_id: account,
        count: result.items.length,
        index: page,
      });
      return true;
    } catch (error) {
      if (active())
        setSnapshot({
          ...initial,
          pending: false,
          error:
            credentialFailureMessage(account, error) ?? errorMessage(error),
        });
      return false;
    } finally {
      if (owner.search === controller) owner.search = null;
    }
  }
  async function more() {
    const request = scope.capture();
    if (
      !request.active() ||
      !connection ||
      !current ||
      !extendable(current) ||
      current.generation !== owner.generation ||
      owner.search ||
      owner.more
    )
      return false;
    const { generation, query, next } = current;
    const controller = new AbortController();
    owner.more = controller;
    const signal = AbortSignal.any([request.signal, controller.signal]);
    const update = (change: (value: Results) => Results) => {
      if (
        request.active() &&
        owner.generation === generation &&
        !signal.aborted
      )
        setSnapshot((value) =>
          value?.owner === owner && value.generation === generation
            ? change(value)
            : value,
        );
    };
    update((value) => ({ ...value, extending: true, extendError: "" }));
    try {
      const result = await pluginsApi.search(
        account,
        connection.id,
        {
          installation_revision: connection.revision,
          query,
          cursor: next,
          limit: next === null ? WIDEST : PAGE,
        },
        signal,
      );
      if (
        request.active() &&
        owner.generation === generation &&
        !signal.aborted
      )
        owner.saved = withOwned(owner.saved, result.items);
      update((value) => {
        const known = new Set(value.items.map((item) => item.id));
        const cursor = result.next_cursor ?? null;
        return {
          ...value,
          saved: owner.saved,
          items: [
            ...value.items,
            ...result.items.filter((item) => !known.has(item.id)),
          ],
          next: cursor === next ? null : cursor,
          asked: WIDEST,
          extending: false,
        };
      });
      log.info("discovery.more_completed", {
        account_id: account,
        count: result.items.length,
      });
      return true;
    } catch (error) {
      update((value) => ({
        ...value,
        extending: false,
        extendError:
          credentialFailureMessage(account, error) ?? errorMessage(error),
      }));
      return false;
    } finally {
      if (owner.more === controller) owner.more = null;
    }
  }
  async function turn(direction: 1 | -1) {
    if (!current || current.generation !== owner.generation || owner.search)
      return false;
    const page = current.page + direction;
    if (page < 0 || (direction === 1 && current.next === null)) return false;
    const cursors =
      direction === 1
        ? [...current.cursors.slice(0, current.page + 1), current.next]
        : current.cursors;
    return loadPage(current.query, cursors, page, current);
  }
  async function select(
    hit: Schema<"ServiceSearchResult">,
    intent: SelectionIntent,
  ) {
    const request = scope.capture();
    const key = selectionKey(hit.id, intent);
    if (
      !request.active() ||
      !current ||
      current.generation !== owner.generation ||
      owner.search ||
      owner.adoptions.has(key) ||
      (intent !== "save" &&
        !connection?.manifest.capabilities.includes("sources")) ||
      !connection?.manifest.capabilities.includes("search") ||
      !current.items.some((item) => item.id === hit.id)
    )
      return null;
    const generation = owner.generation;
    const controller = new AbortController();
    owner.adoptions.set(key, controller);
    const signal = AbortSignal.any([request.signal, controller.signal]);
    const active = () =>
      request.active() && owner.generation === generation && !signal.aborted;
    const update = (change: (value: Results) => Results) => {
      if (active())
        setSnapshot((value) =>
          value?.owner === owner && value.generation === generation
            ? change(value)
            : value,
        );
    };
    const settle = (pending: boolean, error: string) =>
      update((value) => ({
        ...value,
        selections: withSelection(value.selections, {
          id: hit.id,
          intent,
          pending,
          error,
        }),
      }));
    settle(true, "");
    let failure = "";
    try {
      const play = intent === "play" ? player.prepareSelection() : null;
      const recording = hit.recording?.available
        ? hit.recording
        : await pluginsApi.adopt(
            account,
            connection.id,
            {
              installation_revision: connection.revision,
              provider_recording_id: hit.id,
            },
            signal,
          );
      if (!active()) return null;
      owner.saved = new Map(owner.saved).set(hit.id, recording);
      update((value) => ({ ...value, saved: owner.saved }));
      const queueing = intent === "play_next" || intent === "queue";
      if (play && recording.available) {
        const more = similar?.(recording);
        if (await play(more ? { queue: [recording], more } : recording))
          onPlayed?.(recording);
      } else if (queueing && recording.available)
        await (intent === "queue"
          ? player.addToQueue?.(recording)
          : player.playNext?.(recording));
      else if (play || queueing)
        failure = `No source is ready to ${play ? "play" : "queue"}. This track was added to your library.`;
      if (!active()) return null;
      log.info("discovery.selection_completed", {
        account_id: account,
        action: intent,
        recording_id: recording.id,
      });
      return recording;
    } catch (error) {
      failure = errorMessage(error);
      return null;
    } finally {
      if (owner.adoptions.get(key) === controller) owner.adoptions.delete(key);
      settle(false, failure);
    }
  }
  return {
    items: current?.items ?? [],
    query: current?.query ?? "",
    page: current?.page ?? 0,
    hasNext: Boolean(current?.next),
    hasPrevious: (current?.page ?? 0) > 0,
    pending: current?.pending ?? false,
    error: current?.error ?? "",
    saved: current?.saved ?? new Map<string, Schema<"Recording">>(),
    selections: current?.selections ?? [],
    hasMore: current !== null && extendable(current),
    extending: current?.extending ?? false,
    extendError: current?.extendError ?? "",
    more,
    select,
    search: (query: string) => loadPage(query, [null], 0, null),
    next: () => turn(1),
    previous: () => turn(-1),
  };
}
