import { invalidate } from "../../shared/invalidation";

type Like = { saved: boolean; wanted: boolean; sending: boolean };
type LikedRecording = { id: string; liked: boolean };

export type SavedLikes = Record<string, boolean>;

const LOOKUP_LIMIT = 500;

export class Likes {
  private readonly entries = new Map<string, Like>();
  private readonly listeners = new Map<string, Set<() => void>>();
  private readonly doubted = new Set<string>();
  private asked: Set<string> | null = null;

  constructor(
    private readonly lookup: (
      recordings: string[],
    ) => Promise<LikedRecording[]>,
  ) {}

  shown(recording: string) {
    return this.entries.get(recording)?.wanted;
  }

  saved(): SavedLikes {
    return Object.fromEntries(
      [...this.entries].map(([recording, like]) => [recording, like.saved]),
    );
  }

  subscribe(recording: string, listener: () => void) {
    const listeners = this.listeners.get(recording) ?? new Set();
    this.listeners.set(recording, listeners);
    listeners.add(listener);
    return () => {
      listeners.delete(listener);
      if (listeners.size === 0 && this.listeners.get(recording) === listeners)
        this.listeners.delete(recording);
    };
  }

  async toggle(
    recording: string,
    listed: boolean,
    send: (liked: boolean) => Promise<boolean>,
  ) {
    const like = this.entries.get(recording) ?? this.keep(recording, listed);
    like.wanted = !like.wanted;
    this.publish(recording);
    if (like.sending) return;
    like.sending = true;
    let sent: boolean;
    let accepted: boolean;
    do {
      this.discardAnswer(recording);
      sent = like.wanted;
      accepted = await send(sent);
      if (accepted) like.saved = sent;
    } while (like.wanted !== sent);
    like.sending = false;
    like.wanted = like.saved;
    this.publish(recording);
    if (!accepted) this.doubted.add(recording);
    this.askSoon();
  }

  accept(recording: string, liked: boolean) {
    this.discardAnswer(recording);
    const like = this.entries.get(recording);
    if (like?.sending) like.saved = liked;
    else this.keep(recording, liked);
    this.publish(recording);
  }

  recall(saved: SavedLikes) {
    for (const [recording, liked] of Object.entries(saved)) {
      if (this.entries.has(recording)) continue;
      this.keep(recording, liked);
      this.publish(recording);
      this.doubt(recording);
    }
  }

  compare(recording: string, listed: boolean) {
    const like = this.entries.get(recording);
    if (like && !like.sending && like.saved !== listed) this.doubt(recording);
  }

  doubt(recording: string | null) {
    if (recording === null)
      for (const known of this.entries.keys()) this.doubted.add(known);
    else this.doubted.add(recording);
    this.askSoon();
  }

  private keep(recording: string, liked: boolean) {
    const like = { saved: liked, wanted: liked, sending: false };
    this.entries.set(recording, like);
    return like;
  }

  private publish(recording: string) {
    this.listeners.get(recording)?.forEach((listener) => listener());
  }

  private discardAnswer(recording: string) {
    if (this.asked?.delete(recording)) this.doubted.add(recording);
  }

  private askSoon() {
    if (this.asked || this.doubted.size === 0) return;
    this.asked = new Set();
    void Promise.resolve().then(() => this.ask());
  }

  private async ask() {
    for (;;) {
      const batch = [...this.doubted]
        .filter((recording) => !this.entries.get(recording)?.sending)
        .slice(0, LOOKUP_LIMIT);
      if (batch.length === 0) break;
      batch.forEach((recording) => this.doubted.delete(recording));
      const asked = new Set(batch);
      this.asked = asked;
      const found = await this.lookup(batch).catch(() => []);
      for (const { id, liked } of found)
        if (asked.delete(id) && this.entries.get(id)?.saved !== liked)
          invalidate("recording", id, { liked });
    }
    this.asked = null;
  }
}
