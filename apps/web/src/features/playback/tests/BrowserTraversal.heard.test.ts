import { expect, test } from "vitest";
import { BrowserTraversal } from "../browser/BrowserTraversal";
import type { PlaybackView } from "../model";

const entries = Array.from({ length: 12 }, (_, index) => index + 10);

function listen(
  traversal: BrowserTraversal,
  from: number,
  steps = entries.length,
  repeat: PlaybackView["repeat"] = "off",
) {
  const heard: number[] = [];
  let current = from;
  for (let step = 0; step < steps; step++) {
    const next = traversal.next(entries, current, repeat, "completed");
    if (next === null) break;
    current = next;
    traversal.opened(entries[current]);
    heard.push(entries[current]);
  }
  return { heard, current };
}

test("turning shuffle on leaves out what was already heard", () => {
  const traversal = new BrowserTraversal();
  traversal.opened(entries[2]);
  const before = listen(traversal, 2, 4);
  traversal.toggle(entries, entries[before.current]);
  const after = listen(traversal, before.current);
  const all = [entries[2], ...before.heard, ...after.heard];
  expect(all).toHaveLength(entries.length);
  expect(new Set(all)).toEqual(new Set(entries));
  expect(traversal.previous(entries, entries.indexOf(after.heard[0]))).toBe(
    before.current,
  );
});

test("choosing a song while shuffled keeps heard songs out and skips none", () => {
  for (let trial = 0; trial < 20; trial++) {
    const traversal = new BrowserTraversal();
    traversal.opened(entries[0]);
    traversal.toggle(entries, entries[0]);
    const before = listen(traversal, 0, 4);
    const chosen = entries.findIndex(
      (entry) => entry !== entries[0] && !before.heard.includes(entry),
    );
    traversal.select(entries[chosen]);
    traversal.opened(entries[chosen]);
    const after = listen(traversal, chosen);
    const all = [entries[0], ...before.heard, entries[chosen], ...after.heard];
    expect(all).toHaveLength(entries.length);
    expect(new Set(all)).toEqual(new Set(entries));
  }
});

test("a repeated queue can mix every song again", () => {
  const traversal = new BrowserTraversal();
  traversal.opened(entries[0]);
  const round = listen(traversal, 0, entries.length, "all");
  expect(round.current).toBe(0);
  traversal.toggle(entries, entries[0]);
  expect(listen(traversal, 0).heard).toHaveLength(entries.length - 1);
});
