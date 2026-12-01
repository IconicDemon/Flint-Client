/**
 * One queue for the Store page's strip decodes (the stage's frames and the tiles' thumbnails): a few at a time, the most
 * recently wanted first. Hovering across a grid or clicking through capes used to start every cape's strips at once, so the
 * cape under the pointer waited behind the ones passed over (the "lag" and the capes that seemed not to move). Pure.
 */
export type DecodeQueue = {
  /** Runs `task` when a slot is free and nothing more wanted waits; `priority()` is read each time a slot frees. */
  run<T>(priority: () => number, task: () => Promise<T>): Promise<T>;
  /** Tasks waiting and running (for the tests). */
  readonly size: { waiting: number; running: number };
};

export function createDecodeQueue(slots: number): DecodeQueue {
  const waiting: { priority: () => number; go: () => void }[] = [];
  let running = 0;
  const pump = () => {
    while (running < slots && waiting.length) {
      let best = 0;
      for (let i = 1; i < waiting.length; i++) if (waiting[i].priority() > waiting[best].priority()) best = i;
      const [next] = waiting.splice(best, 1);
      running++;
      next.go();
    }
  };
  return {
    run(priority, task) {
      return new Promise((resolve, reject) => {
        waiting.push({
          priority,
          go: () => {
            let out: Promise<unknown>;
            try {
              out = task();
            } catch (e) {
              out = Promise.reject(e);
            }
            out.then(resolve as (v: unknown) => void, reject).finally(() => {
              running--;
              pump();
            });
          },
        });
        pump();
      });
    },
    get size() {
      return { waiting: waiting.length, running };
    },
  };
}

/** Priorities by key: the latest asked is the highest (asked again, it moves to the front). */
export function createRecency() {
  let clock = 0;
  const at = new Map<string, number>();
  return {
    touch(key: string) {
      at.set(key, ++clock);
    },
    of(key: string) {
      return at.get(key) ?? 0;
    },
    forget(key: string) {
      at.delete(key);
    },
  };
}
