import type { PlaybackView } from "../model";

export class BrowserTraversal {
  private order: number[] | null = null;
  private failed = new Set<number>();
  private heard = new Set<number>();

  toggle(entries: readonly number[], current?: number) {
    this.order = this.order ? null : this.unheardLast(entries, current);
    return this.order !== null;
  }

  opened(entry: number) {
    this.heard.delete(entry);
    this.heard.add(entry);
  }

  select(entry: number) {
    this.resetFailures();
    if (!this.order) return;
    const unheard = this.order.filter(
      (id) => id !== entry && !this.heard.has(id),
    );
    this.order = [...this.heardBefore(entry), entry, ...unheard];
  }

  reset(entries: readonly number[], current?: number) {
    this.resetFailures();
    this.heard.clear();
    if (this.order) this.order = this.shuffled(entries, current);
  }

  append(added: readonly number[], current?: number) {
    const order = this.order;
    if (!order) return;
    const at = current === undefined ? -1 : order.indexOf(current);
    const from = at < 0 ? order.length : at + 2;
    const tail = order.splice(from);
    const mixed = interleave(tail, this.shuffled(added));
    for (const id of mixed) order.push(id);
  }

  remove(entry: number) {
    this.failed.delete(entry);
    this.heard.delete(entry);
    if (!this.order) return;
    const index = this.order.indexOf(entry);
    if (index >= 0) this.order.splice(index, 1);
  }

  resetFailures() {
    this.failed.clear();
  }

  next(
    entries: readonly number[],
    current: number,
    repeat: PlaybackView["repeat"],
    reason: "requested" | "completed" | "failed",
  ) {
    const entry = entries[current];
    if (entry === undefined) return null;
    if (reason === "failed") this.failed.add(entry);
    if (reason === "requested") this.resetFailures();
    if (reason === "completed" && repeat === "one") return current;
    const following = this.following(entries, current);
    if (following !== null || repeat !== "all") return following;
    this.heard.clear();
    return this.wrapped(entries, current);
  }

  previous(entries: readonly number[], current: number) {
    const entry = entries[current];
    if (entry === undefined || !this.order) return Math.max(0, current - 1);
    const index = this.order.indexOf(entry);
    if (index <= 0) return current;
    const found = entries.indexOf(this.order[index - 1]);
    return found < 0 ? current : found;
  }

  completed(
    entries: readonly number[],
    current: number,
    repeat: PlaybackView["repeat"],
  ) {
    if (entries[current] === undefined) return null;
    if (repeat === "one") return current;
    const following = this.following(entries, current);
    if (following !== null || repeat !== "all") return following;
    return this.wrapped(entries, current);
  }

  private following(entries: readonly number[], current: number) {
    const place = this.place(entries, current);
    if (place < 0) return null;
    return this.available(entries, place + 1, (this.order ?? entries).length);
  }

  private wrapped(entries: readonly number[], current: number) {
    return this.available(entries, 0, this.place(entries, current) + 1);
  }

  private place(entries: readonly number[], current: number) {
    return this.order ? this.order.indexOf(entries[current]) : current;
  }

  private available(entries: readonly number[], from: number, to: number) {
    const order = this.order ?? entries;
    for (let next = from; next < to; next++)
      if (!this.failed.has(order[next]))
        return this.order ? entries.indexOf(order[next]) : next;
    return null;
  }

  private heardBefore(entry?: number) {
    return [...this.heard].filter((id) => id !== entry);
  }

  private unheardLast(entries: readonly number[], current?: number) {
    const unheard = entries.filter((id) => !this.heard.has(id));
    return [...this.heardBefore(current), ...this.shuffled(unheard, current)];
  }

  private shuffled(entries: readonly number[], current?: number) {
    const order = entries.filter((id) => id !== current);
    for (let index = order.length - 1; index > 0; index--) {
      const other = Math.floor(Math.random() * (index + 1));
      [order[index], order[other]] = [order[other], order[index]];
    }
    if (current !== undefined) order.unshift(current);
    return order;
  }
}

function interleave(first: number[], second: number[]) {
  const merged: number[] = [];
  let a = 0;
  let b = 0;
  while (a < first.length || b < second.length) {
    const left = first.length - a;
    const right = second.length - b;
    merged.push(
      right === 0 || (left > 0 && Math.random() * (left + right) < left)
        ? first[a++]
        : second[b++],
    );
  }
  return merged;
}
