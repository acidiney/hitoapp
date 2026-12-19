import { useEffect, useState, type FormEvent } from "react";
import { router } from "@inertiajs/react";
import { Search } from "lucide-react";
import { log } from "../shared/log";
import PlaylistLinkImport, {
  PlaylistLinkHint,
} from "../features/playlists/components/PlaylistLinkImport";
import {
  importLinkKind,
  type ImportLinkKind,
} from "../features/playlists/model/playlistService";
import PluginsPill from "./PluginsPill";
import {
  SHELL_SEARCH_ID,
  isApplePlatform,
  shortcutLabel,
} from "./searchShortcut";

const shortcut = shortcutLabel(isApplePlatform());

export default function LibrarySearch({
  query,
  target = "library",
}: {
  query: string;
  target?: "library" | "albums" | "artists" | "search";
}) {
  const [search, setSearch] = useState(query);
  const [linkDialog, setLinkDialog] = useState<{
    link: string;
    kind: ImportLinkKind;
  } | null>(null);
  useEffect(() => setSearch(query), [query]);
  const global = target === "search";
  const linkKind = global ? importLinkKind(search) : null;
  function submit(event: FormEvent) {
    event.preventDefault();
    if (linkKind) {
      setLinkDialog({ link: search.trim(), kind: linkKind });
      return;
    }
    log.info("navigation.search", { enabled: Boolean(search) });
    const parameters: Record<string, string> = {};
    if (search) parameters.q = search;
    const sort = new URLSearchParams(window.location.search).get("sort");
    if (sort && target !== "search") parameters.sort = sort;
    router.get(`/${target}`, parameters);
  }
  return (
    <header className="topbar">
      <form className="search" onSubmit={submit}>
        <Search size={18} aria-hidden="true" />
        <input
          id={SHELL_SEARCH_ID}
          aria-label={global ? "Search" : `Search ${target}`}
          aria-keyshortcuts={shortcut.keys}
          placeholder={
            global ? "Search, or paste a link" : `Search your ${target}`
          }
          value={search}
          onChange={(event) => setSearch(event.target.value)}
        />
        <kbd aria-hidden="true">{shortcut.text}</kbd>
        <button type="submit" className="sr-only">
          Search
        </button>
        {linkKind && (
          <PlaylistLinkHint
            link={search}
            kind={linkKind}
            onOpen={() =>
              setLinkDialog({ link: search.trim(), kind: linkKind })
            }
          />
        )}
      </form>
      <PluginsPill />
      {linkDialog !== null && (
        <PlaylistLinkImport
          link={linkDialog.link}
          kind={linkDialog.kind}
          onClose={() => setLinkDialog(null)}
        />
      )}
    </header>
  );
}
