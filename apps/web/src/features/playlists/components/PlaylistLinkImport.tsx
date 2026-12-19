import { usePage } from "@inertiajs/react";
import { Link2 } from "lucide-react";
import {
  playlistLinkService,
  type ImportLinkKind,
} from "../model/playlistService";
import PlaylistImportDialog from "./PlaylistImportDialog";

export function PlaylistLinkHint({
  link,
  kind,
  onOpen,
}: {
  link: string;
  kind: ImportLinkKind;
  onOpen: () => void;
}) {
  return (
    <div className="search-link-hint" role="status">
      <Link2 size={18} aria-hidden="true" />
      <span>
        <strong>
          {playlistLinkService(link)} {kind} link
        </strong>
        <small>
          {kind === "playlist"
            ? "Follow it or copy it"
            : "Import it as a playlist"}
        </small>
      </span>
      <button type="button" onClick={onOpen}>
        Open
      </button>
    </div>
  );
}

export default function PlaylistLinkImport({
  link,
  kind,
  onClose,
}: {
  link: string;
  kind: ImportLinkKind;
  onClose: () => void;
}) {
  const { user } = usePage<{ user: { id: string } }>().props;
  return (
    <PlaylistImportDialog
      account={user.id}
      subject={kind}
      initialReference={link}
      onClose={onClose}
    />
  );
}
