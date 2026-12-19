import type { ImportLinkKind } from "./playlistService";

export const IMPORT_SUBJECTS: Record<
  ImportLinkKind,
  { title: string; field: string; placeholder: string; help: string }
> = {
  playlist: {
    title: "Import a playlist",
    field: "Playlist link or identifier",
    placeholder: "Paste a playlist link",
    help: "A link looks like open.spotify.com/playlist/… or youtube.com/playlist?list=…",
  },
  album: {
    title: "Import an album",
    field: "Album link or identifier",
    placeholder: "Paste an album link",
    help: "A link looks like open.spotify.com/album/…",
  },
  song: {
    title: "Import a song",
    field: "Song link or identifier",
    placeholder: "Paste a song link",
    help: "A link looks like open.spotify.com/track/…",
  },
};

export function recognisedText(kind: ImportLinkKind): string {
  if (kind === "album")
    return "Album link recognised. Hito adds it to your playlists.";
  if (kind === "song")
    return "Song link recognised. Hito adds it to your playlists.";
  return "Playlist link recognised";
}
