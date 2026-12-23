import { handleRequest } from './router';
import { refreshBadge } from './badge';
import { onInstalled, onStartup } from './lifecycle';

/**
 * Service worker entry point.
 *
 * MV3 workers are terminated aggressively, so every listener is registered
 * synchronously here and all state is derived from chrome.storage on demand.
 */

chrome.runtime.onInstalled.addListener((details) => {
  void onInstalled(details.reason).catch(() => undefined);
  refreshBadge();
});

chrome.runtime.onStartup.addListener(() => {
  void onStartup().catch(() => undefined);
  refreshBadge();
});

chrome.runtime.onMessage.addListener((message, sender, sendResponse) => {
  // Only our own extension pages may talk to the worker.
  if (sender.id !== chrome.runtime.id) {
    sendResponse({
      ok: false,
      error: { code: 'INVALID_PAYLOAD', message: 'Untrusted sender.' },
    });
    return false;
  }

  // handleRequest already maps handler failures to a Result, but the message
  // channel must always receive a reply, even on an unexpected rejection.
  handleRequest(message)
    .then(sendResponse)
    .catch(() => {
      try {
        sendResponse({
          ok: false,
          error: { code: 'INTERNAL', message: 'Something went wrong. Try again.' },
        });
      } catch {
        // The sender went away; nothing left to reply to.
      }
    });
  return true; // keep the message channel open for the async response
});

chrome.tabs.onCreated.addListener(() => refreshBadge());
chrome.tabs.onRemoved.addListener(() => refreshBadge());
chrome.tabs.onReplaced.addListener(() => refreshBadge());
chrome.tabs.onUpdated.addListener((_tabId, changeInfo) => {
  if (changeInfo.url || changeInfo.status === 'complete') refreshBadge();
});
chrome.windows.onRemoved.addListener(() => refreshBadge());
chrome.windows.onCreated.addListener(() => refreshBadge());
