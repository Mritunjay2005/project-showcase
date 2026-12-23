import type { Request, Result } from '../shared/protocol';

/**
 * Typed client for talking to the background service worker.
 * Never throws: transport errors come back as a Result too.
 */
export async function send<T>(request: Request): Promise<Result<T>> {
  try {
    const response = (await chrome.runtime.sendMessage(request)) as Result<T> | undefined;
    if (!response || typeof response !== 'object' || typeof response.ok !== 'boolean') {
      return {
        ok: false,
        error: { code: 'INTERNAL', message: 'The background worker did not respond. Try again.' },
      };
    }
    return response;
  } catch (error) {
    return {
      ok: false,
      error: {
        code: 'INTERNAL',
        message: error instanceof Error ? error.message : 'Could not reach the background worker.',
      },
    };
  }
}
