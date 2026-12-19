import type { Schema } from "../../../shared/schema";
import { useEffect, useState } from "react";
import Dialog from "../../../shared/ui/Dialog";
import { pluginsApi } from "../../plugins/api/pluginsApi";
import PlaylistImport from "./PlaylistImport";
import { IMPORT_SUBJECTS } from "../model/importSubject";
import type { ImportLinkKind } from "../model/playlistService";

type Loaded = {
  connections: Schema<"PluginInstallation">[];
  names: Record<string, string>;
};

export default function PlaylistImportDialog({
  account,
  connections,
  names,
  subject = "playlist",
  initialReference,
  onClose,
}: {
  account: string;
  connections?: Schema<"PluginInstallation">[];
  names?: Record<string, string>;
  subject?: ImportLinkKind;
  initialReference?: string;
  onClose: () => void;
}) {
  const [fetched, setLoaded] = useState<Loaded | null>(null);
  const isSupplied = Boolean(connections && names);
  const loaded = connections && names ? { connections, names } : fetched;
  useEffect(() => {
    if (isSupplied) return;
    const controller = new AbortController();
    void pluginsApi
      .settings(account, controller.signal)
      .then((settings) =>
        setLoaded({
          connections: settings.installations,
          names: Object.fromEntries(
            settings.services.map((service) => [service.id, service.name]),
          ),
        }),
      )
      .catch(() => {
        if (!controller.signal.aborted)
          setLoaded({ connections: [], names: {} });
      });
    return () => controller.abort();
  }, [account, isSupplied]);
  return (
    <Dialog
      title={IMPORT_SUBJECTS[subject].title}
      className="dialog-import"
      onClose={onClose}
    >
      {loaded ? (
        <PlaylistImport
          key={account}
          account={account}
          connections={loaded.connections}
          names={loaded.names}
          subject={subject}
          initialReference={initialReference}
          onCancel={onClose}
        />
      ) : (
        <p role="status" className="muted">
          Loading your plugins…
        </p>
      )}
    </Dialog>
  );
}
