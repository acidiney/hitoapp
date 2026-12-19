import type { Schema } from "../../../shared/schema";
import { useState } from "react";
import { Link2 } from "lucide-react";

import LibraryHeading from "../../../app/LibraryHeading";
import AlbumGrid from "../components/AlbumGrid";
import EmptyState from "../../../shared/ui/EmptyState";
import LoadMore from "../../../shared/ui/LoadMore";
import { useInfinitePage } from "../../../shared/hooks/useInfinitePage";
import { albumListApi } from "../api/albumListApi";
import SortControl from "../../../shared/ui/SortControl";
import Button from "../../../shared/ui/Button";
import {
  PHONE_QUERY,
  useMediaQuery,
} from "../../../shared/hooks/useMediaQuery";
import PlaylistImportDialog from "../../playlists/components/PlaylistImportDialog";
import {
  ALBUM_SORTS,
  useCatalogSort,
} from "../../../shared/hooks/useCatalogSort";

export default function AlbumIndexPage({
  user,
  releases,
  query,
}: Schema<"AlbumIndexPageProps">) {
  const order = useCatalogSort("/albums", ALBUM_SORTS);
  const [importing, setImporting] = useState(false);
  const phone = useMediaQuery(PHONE_QUERY);
  const loaded = useInfinitePage({
    memory: "albums",
    scope: JSON.stringify({ query, sort: order.sort }),
    initial: releases,
    fetchPage: (offset, signal) =>
      albumListApi.releases(
        user.id,
        { query, sort: order.sort },
        offset,
        signal,
      ),
  });
  return (
    <>
      <LibraryHeading path="/albums" title="Albums">
        <div className="library-heading-actions">
          <Button
            className={phone ? "icon-only" : undefined}
            aria-haspopup="dialog"
            aria-label={phone ? "Import from a link" : undefined}
            onClick={() => setImporting(true)}
          >
            <Link2 size={phone ? 18 : 17} aria-hidden="true" />
            {!phone && "Import from a link"}
          </Button>
        </div>
      </LibraryHeading>
      <div className="library-filters">
        <SortControl
          options={order.options}
          value={order.sort}
          onChange={order.change}
        />
      </div>
      {loaded.items.length ? (
        <AlbumGrid releases={loaded.items} layout="library" />
      ) : (
        <EmptyState
          title={query ? "No matching albums" : "Your albums will be here"}
          text={
            query
              ? "Try another album or artist name."
              : "Albums come from the tags in your music folders."
          }
          libraryLink
        />
      )}
      <LoadMore
        {...loaded}
        loaded={loaded.items.length}
        noun="albums"
        onLoad={() => void loaded.loadMore()}
      />
      {importing && (
        <PlaylistImportDialog
          account={user.id}
          subject="album"
          onClose={() => setImporting(false)}
        />
      )}
    </>
  );
}
