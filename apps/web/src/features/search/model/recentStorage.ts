const PREFIX = "hito:recent-searches:";
const CHANGED = "hito:recent-searches-changed";

export function readRecent(account: string): string | null {
  try {
    return localStorage.getItem(PREFIX + account);
  } catch {
    return null;
  }
}

export function writeRecent(account: string, value: string) {
  try {
    localStorage.setItem(PREFIX + account, value);
  } catch {
    return;
  }
  window.dispatchEvent(new Event(CHANGED));
}

export function clearRecent(account: string) {
  try {
    localStorage.removeItem(PREFIX + account);
  } catch {
    return;
  }
  window.dispatchEvent(new Event(CHANGED));
}

export function followRecent(notify: () => void) {
  window.addEventListener(CHANGED, notify);
  window.addEventListener("storage", notify);
  return () => {
    window.removeEventListener(CHANGED, notify);
    window.removeEventListener("storage", notify);
  };
}
