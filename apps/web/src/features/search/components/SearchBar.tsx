import { useState } from "react";
import type { ReactNode } from "react";
import { Search, X } from "lucide-react";
import { SHELL_SEARCH_ID } from "../../../app/searchShortcut";
import PlaylistLinkImport, {
  PlaylistLinkHint,
} from "../../playlists/components/PlaylistLinkImport";
import {
  importLinkKind,
  type ImportLinkKind,
} from "../../playlists/model/playlistService";

export default function SearchBar({
  value,
  onChange,
  onSubmit,
}: {
  value: string;
  onChange: (value: string) => void;
  onSubmit: (value: string) => void;
}) {
  const [linkDialog, setLinkDialog] = useState<{
    link: string;
    kind: ImportLinkKind;
  } | null>(null);
  const linkKind = importLinkKind(value);
  return (
    <>
      <form
        className="search-bar"
        role="search"
        onSubmit={(event) => {
          event.preventDefault();
          if (linkKind) setLinkDialog({ link: value.trim(), kind: linkKind });
          else onSubmit(value);
        }}
      >
        <label>
          <Search size={20} aria-hidden="true" />
          <span className="sr-only">Search</span>
          <input
            id={SHELL_SEARCH_ID}
            type="search"
            placeholder="Search, or paste a link"
            value={value}
            maxLength={512}
            autoComplete="off"
            onChange={(event) => onChange(event.target.value)}
          />
        </label>
        {linkKind && (
          <PlaylistLinkHint
            link={value}
            kind={linkKind}
            onOpen={() => setLinkDialog({ link: value.trim(), kind: linkKind })}
          />
        )}
        {value && (
          <button
            type="button"
            className="search-bar-clear"
            aria-label="Clear search"
            onClick={() => onSubmit("")}
          >
            <X size={18} aria-hidden="true" />
          </button>
        )}
      </form>
      {linkDialog !== null && (
        <PlaylistLinkImport
          link={linkDialog.link}
          kind={linkDialog.kind}
          onClose={() => setLinkDialog(null)}
        />
      )}
    </>
  );
}

export function SearchHints({ children }: { children?: ReactNode }) {
  const apple = /Mac|iPhone|iPad/.test(
    typeof navigator === "undefined" ? "" : navigator.platform,
  );
  return (
    <p className="search-hints">
      <span>
        <kbd>↑</kbd> <kbd>↓</kbd> move
      </span>
      <span>
        <kbd>↵</kbd> play
      </span>
      <span>
        <kbd>{apple ? "⌘↵" : "Ctrl ↵"}</kbd> add to queue
      </span>
      <span>Results update as you type</span>
      {children}
    </p>
  );
}
