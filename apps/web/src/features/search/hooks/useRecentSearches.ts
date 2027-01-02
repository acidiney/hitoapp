import { useCallback, useMemo, useSyncExternalStore } from "react";

import {
  parseRecent,
  sameRecent,
  withRecent,
  type RecentSearch,
} from "../model/recentSearches";
import {
  clearRecent,
  followRecent,
  readRecent,
  writeRecent,
} from "../model/recentStorage";

export type Remember = (chosen: RecentSearch) => void;

export function useRecentSearches(account: string) {
  const stored = useSyncExternalStore(followRecent, () => readRecent(account));
  const items = useMemo(() => parseRecent(stored), [stored]);
  const remember = useCallback<Remember>(
    (chosen) =>
      writeRecent(
        account,
        JSON.stringify(withRecent(parseRecent(readRecent(account)), chosen)),
      ),
    [account],
  );
  const forget = useCallback(
    (gone: RecentSearch) =>
      writeRecent(
        account,
        JSON.stringify(
          parseRecent(readRecent(account)).filter(
            (item) => !sameRecent(item, gone),
          ),
        ),
      ),
    [account],
  );
  const clear = useCallback(() => clearRecent(account), [account]);
  return { items, remember, forget, clear };
}
