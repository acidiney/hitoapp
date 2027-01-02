import type { Schema } from "../../../shared/schema";
import { useEffect, useRef } from "react";

import { resultCovers } from "../../discovery/api/resultCovers";
import ProviderResults from "../../discovery/components/ProviderResults";
import { useDiscovery } from "../../discovery/hooks/useDiscovery";
import type { SimilarSongs } from "../../discovery/hooks/useSimilarSongs";
import type { Player } from "../../playback/model";
import Button from "../../../shared/ui/Button";
import SectionWarning from "../../../shared/ui/SectionWarning";
import { unrepeated, type Shown } from "../model/unrepeated";

type SectionsProps = {
  account: string;
  services: Schema<"PluginInstallation">[];
  names: Record<string, string>;
  searched: (id: string) => boolean;
  query: string;
  preview: number | null;
  shown: Shown;
  player: Pick<Player, "prepareSelection" | "addToQueue" | "playNext">;
  similar: SimilarSongs;
  onPlayed: (track: Schema<"Recording">) => void;
  onSeeAll: () => void;
};

export default function ServiceSections(props: SectionsProps) {
  const [service, ...rest] = props.services;
  return service ? (
    <ServiceSection key={service.id} {...props} service={service} rest={rest} />
  ) : null;
}

function ServiceSection({
  service,
  rest,
  ...props
}: SectionsProps & {
  service: Schema<"PluginInstallation">;
  rest: Schema<"PluginInstallation">[];
}) {
  const { account, query, preview, player, similar, onPlayed, onSeeAll } =
    props;
  const name = props.names[service.service_id] ?? service.manifest.name;
  const on = props.searched(service.id);
  const discovery = useDiscovery(account, service, player, similar, onPlayed);
  const latestSearch = useRef(discovery.search);
  latestSearch.current = discovery.search;
  useEffect(() => {
    if (on && query) void latestSearch.current(query);
  }, [on, query, service.id, service.revision]);
  const acted = new Set(discovery.selections.map((selection) => selection.id));
  const { items, shown } = unrepeated(
    on ? discovery.items : [],
    props.shown,
    (id) => acted.has(id),
  );
  const heading = `search-service-${service.id}`;
  const visible = preview === null ? items : items.slice(0, preview);
  const answered =
    !discovery.pending && !discovery.error && discovery.query === query;
  return (
    <>
      {on && (
        <section className="search-group" aria-labelledby={heading}>
          <div className="search-group-head" data-caption="">
            <h2 id={heading}>From {name}</h2>
            {items.length > 0 && (
              <span className="muted">
                {items.length} {items.length === 1 ? "result" : "results"}
              </span>
            )}
          </div>
          {discovery.error && (
            <SectionWarning
              tone="error"
              title={`${name} could not be searched.`}
            >
              {discovery.error} Your other results are unaffected.
            </SectionWarning>
          )}
          {discovery.pending && items.length === 0 && (
            <p className="muted" role="status">
              Searching {name}…
            </p>
          )}
          {visible.length > 0 && (
            <ProviderResults
              cover={resultCovers(service)}
              items={visible}
              saved={discovery.saved}
              selections={discovery.selections}
              pending={discovery.pending}
              canPlay={service.manifest.capabilities.includes("sources")}
              service={name}
              onSelect={(hit, intent) => void discovery.select(hit, intent)}
            />
          )}
          {preview !== null &&
            (items.length > preview || discovery.hasMore) && (
              <button type="button" className="text-link" onClick={onSeeAll}>
                See all results from {name}
              </button>
            )}
          {preview === null && discovery.extendError && (
            <p className="search-more-error" role="alert">
              {discovery.extendError}
            </p>
          )}
          {preview === null && discovery.hasMore && (
            <div className="search-more">
              <Button
                disabled={discovery.extending}
                onClick={() => void discovery.more()}
              >
                {discovery.extending
                  ? `Searching ${name}…`
                  : `Show more from ${name}`}
              </Button>
            </div>
          )}
          {answered && items.length === 0 && (
            <p className="muted">
              {discovery.items.length > 0
                ? `Everything ${name} found is already shown above.`
                : `No matching tracks from ${name}.`}
            </p>
          )}
        </section>
      )}
      <ServiceSections {...props} services={rest} shown={shown} />
    </>
  );
}
