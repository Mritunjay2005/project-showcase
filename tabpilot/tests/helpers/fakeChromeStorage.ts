/**
 * In-memory stand-in for `chrome.storage.local`, used by unit tests that
 * exercise the real storage / handler code without a browser.
 */

export type StoredData = Record<string, unknown>;

function clone<T>(value: T): T {
  return value === undefined ? value : (JSON.parse(JSON.stringify(value)) as T);
}

export interface FakeLocalStorage {
  local: {
    get(keys: string | string[] | Record<string, unknown> | null): Promise<Record<string, unknown>>;
    set(items: Record<string, unknown>): Promise<void>;
    remove(keys: string | string[]): Promise<void>;
    clear(): Promise<void>;
    getBytesInUse(keys: string | string[] | null): Promise<number>;
  };
  /** Deep copy of everything currently stored. */
  snapshot(): StoredData;
  /** Raw read-only peek without cloning, for assertions. */
  peek(key: string): unknown;
  /** Adds a fixed number of bytes to every getBytesInUse() result. */
  setExtraBytes(bytes: number): void;
  /** Overrides the next `set` call to reject. */
  failNextSet(message?: string): void;
}

export function createFakeLocalStorage(initial: StoredData = {}): FakeLocalStorage {
  const data = new Map<string, unknown>(Object.entries(clone(initial)));
  let extraBytes = 0;
  let nextSetError: string | null = null;

  const bytesFor = (key: string, value: unknown) => (key.length + JSON.stringify(value).length) * 2;

  const local: FakeLocalStorage['local'] = {
    async get(keys) {
      if (keys === null) {
        return Object.fromEntries([...data.entries()].map(([key, value]) => [key, clone(value)]));
      }
      if (typeof keys === 'string') {
        return data.has(keys) ? { [keys]: clone(data.get(keys)) } : {};
      }
      if (Array.isArray(keys)) {
        const out: Record<string, unknown> = {};
        for (const key of keys) if (data.has(key)) out[key] = clone(data.get(key));
        return out;
      }
      const out: Record<string, unknown> = {};
      for (const [key, fallback] of Object.entries(keys)) {
        out[key] = data.has(key) ? clone(data.get(key)) : clone(fallback);
      }
      return out;
    },

    async set(items) {
      if (nextSetError !== null) {
        const message = nextSetError;
        nextSetError = null;
        throw new Error(message);
      }
      for (const [key, value] of Object.entries(items)) data.set(key, clone(value));
    },

    async remove(keys) {
      for (const key of Array.isArray(keys) ? keys : [keys]) data.delete(key);
    },

    async clear() {
      data.clear();
    },

    async getBytesInUse(keys) {
      let total = extraBytes;
      for (const [key, value] of data) {
        const wanted =
          keys === null || (typeof keys === 'string' ? key === keys : keys.includes(key));
        if (wanted) total += bytesFor(key, value);
      }
      return total;
    },
  };

  return {
    local,
    snapshot: () =>
      Object.fromEntries([...data.entries()].map(([key, value]) => [key, clone(value)])),
    peek: (key) => data.get(key),
    setExtraBytes(bytes) {
      extraBytes = bytes;
    },
    failNextSet(message = 'QUOTA_BYTES quota exceeded') {
      nextSetError = message;
    },
  };
}

/** Installs a fake `chrome.storage.local` as the global chrome object. */
export function installFakeChrome(local: FakeLocalStorage['local']): void {
  (globalThis as unknown as { chrome: unknown }).chrome = {
    storage: {
      local,
      onChanged: { addListener() {}, removeListener() {} },
    },
  };
}
