import { createContext, useContext, useMemo, type ReactNode } from "react";
import type { Schema } from "../../../shared/schema";
import { useMutation, type Mutate } from "../../../shared/hooks/useMutation";
import { useLikes } from "../hooks/useLikes";
import type { Likes } from "../likes";

type TrackActions = {
  account: string;
  mutate: Mutate;
  playlists: Schema<"Playlist">[];
  likes: Likes;
};

const TrackActionsContext = createContext<TrackActions | null>(null);

export function TrackActionsProvider({
  account,
  playlists,
  children,
}: {
  account: string;
  playlists: Schema<"Playlist">[];
  children: ReactNode;
}) {
  const { mutate } = useMutation(account);
  const likes = useLikes(account);
  const value = useMemo(
    () => ({ account, mutate, playlists, likes }),
    [account, mutate, playlists, likes],
  );
  return (
    <TrackActionsContext.Provider value={value}>
      {children}
    </TrackActionsContext.Provider>
  );
}

export function useTrackActions() {
  return useContext(TrackActionsContext);
}
