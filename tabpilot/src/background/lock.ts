/**
 * Serializes read-modify-write operations inside the service worker.
 * The popup and options page can both send mutations; without this, two
 * concurrent save() calls would each read the old index and one would win.
 */
let tail: Promise<unknown> = Promise.resolve();

export function withLock<T>(task: () => Promise<T>): Promise<T> {
  const run = tail.then(task, task);
  tail = run.then(
    () => undefined,
    () => undefined,
  );
  return run;
}
