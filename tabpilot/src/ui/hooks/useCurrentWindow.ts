import { useEffect, useRef, useState } from 'react';

export interface CurrentWindow {
  windowId: number | null;
  tabCount: number;
  activeTitle: string;
}

/**
 * Describes the browser window that owns this popup. The window id is
 * captured at open time and used explicitly for every save/restore call.
 */
export function useCurrentWindow(): CurrentWindow {
  const [state, setState] = useState<CurrentWindow>({
    windowId: null,
    tabCount: 0,
    activeTitle: '',
  });
  const timer = useRef<number | null>(null);
  const alive = useRef(true);

  useEffect(() => {
    alive.current = true;

    const load = async () => {
      try {
        const [active] = await chrome.tabs.query({ active: true, lastFocusedWindow: true });
        const windowId = active?.windowId;
        if (windowId == null) return;
        const tabs = await chrome.tabs.query({ windowId });
        if (!alive.current) return;
        setState({
          windowId,
          tabCount: tabs.length,
          activeTitle: active.title ?? '',
        });
      } catch {
        // Window closed or permissions missing: the UI shows a waiting state.
      }
    };

    const schedule = () => {
      if (timer.current !== null) window.clearTimeout(timer.current);
      timer.current = window.setTimeout(() => {
        timer.current = null;
        void load();
      }, 150);
    };

    void load();

    chrome.tabs.onCreated.addListener(schedule);
    chrome.tabs.onRemoved.addListener(schedule);
    chrome.tabs.onMoved.addListener(schedule);
    chrome.tabs.onAttached.addListener(schedule);
    chrome.tabs.onUpdated.addListener(schedule);

    return () => {
      alive.current = false;
      if (timer.current !== null) window.clearTimeout(timer.current);
      chrome.tabs.onCreated.removeListener(schedule);
      chrome.tabs.onRemoved.removeListener(schedule);
      chrome.tabs.onMoved.removeListener(schedule);
      chrome.tabs.onAttached.removeListener(schedule);
      chrome.tabs.onUpdated.removeListener(schedule);
    };
  }, []);

  return state;
}
