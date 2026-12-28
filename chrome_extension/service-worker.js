/* MUSE Browser Agent MV3 Service Worker (ephemeral-safe, chrome.storage-backed) */

const DEFAULT_SETTINGS = {
  bridgeUrl: 'ws://127.0.0.1:8765',
  backendUrl: 'http://127.0.0.1:8000',
  paused: false,
  lastStatus: 'Disconnected',
  actionLog: [],
};

let activeSocket = null;

async function getSettings() {
  const stored = await chrome.storage.local.get(DEFAULT_SETTINGS);
  return { ...DEFAULT_SETTINGS, ...stored };
}

async function appendLog(action, ok, detail) {
  const { actionLog = [] } = await chrome.storage.local.get({ actionLog: [] });
  const entry = {
    action,
    ok,
    detail: String(detail || '').slice(0, 120),
    time: new Date().toISOString(),
  };
  await chrome.storage.local.set({ actionLog: [entry, ...actionLog].slice(0, 30) });
}

function buildSearchUrl(site, query) {
  const q = encodeURIComponent(String(query || '').trim());
  const s = String(site || '').toLowerCase();
  if (s.includes('amazon')) return `https://www.amazon.in/s?k=${q}`;
  if (s.includes('youtube')) return `https://www.youtube.com/results?search_query=${q}`;
  if (s.includes('gmail')) return `https://mail.google.com/mail/u/0/#search/${q}`;
  if (s.includes('canva')) return `https://www.canva.com/search?q=${q}`;
  if (s.includes('github')) return `https://github.com/search?q=${q}`;
  return `https://www.google.com/search?q=${q}`;
}

async function sendToTabContent(tabId, action, params) {
  try {
    return await chrome.tabs.sendMessage(tabId, {
      type: 'MUSE_PAGE_ACTION',
      action,
      params,
    });
  } catch {
    // Inject content script lazily if the tab was opened before extension install
    await chrome.scripting.executeScript({
      target: { tabId },
      files: ['content-script.js'],
    });
    return await chrome.tabs.sendMessage(tabId, {
      type: 'MUSE_PAGE_ACTION',
      action,
      params,
    });
  }
}

async function executeBrowserAction(action, params = {}) {
  const settings = await getSettings();
  if (settings.paused && action !== 'list_tabs') {
    return { ok: false, error: 'MUSE Browser Agent is paused by the user.' };
  }

  try {
    if (action === 'list_tabs') {
      const tabs = await chrome.tabs.query({});
      const out = tabs.map((t) => ({
        id: t.id,
        windowId: t.windowId,
        active: Boolean(t.active),
        title: t.title || '',
        url: t.url || '',
      }));
      await appendLog(action, true, `${out.length} tabs`);
      return { ok: true, tabs: out };
    }

    if (action === 'open_url' || action === 'search_site') {
      const rawUrl = action === 'search_site'
        ? buildSearchUrl(params.site, params.query)
        : String(params.url || '').trim();
      if (!rawUrl) return { ok: false, error: 'Missing URL or search query.' };
      const finalUrl = rawUrl.startsWith('http://') || rawUrl.startsWith('https://')
        ? rawUrl
        : `https://${rawUrl}`;
      const tab = await chrome.tabs.create({ url: finalUrl, active: true });
      await appendLog(action, true, finalUrl);
      return { ok: true, tab_id: tab.id, url: finalUrl };
    }

    if (action === 'switch_tab') {
      const tabId = Number(params.tab_id);
      if (!tabId) return { ok: false, error: 'Missing numeric tab_id.' };
      const tab = await chrome.tabs.update(tabId, { active: true });
      if (tab.windowId) await chrome.windows.update(tab.windowId, { focused: true });
      await appendLog(action, true, `tab ${tabId}`);
      return { ok: true, tab_id: tab.id, url: tab.url, title: tab.title };
    }

    if (action === 'download_file') {
      if (!params.url) return { ok: false, error: 'Missing download url.' };
      const downloadId = await chrome.downloads.download({
        url: params.url,
        filename: params.filename || undefined,
      });
      await appendLog(action, true, params.url);
      return { ok: true, download_id: downloadId };
    }

    if (action === 'send_email' || action === 'submit_purchase') {
      if (!params._user_approved) {
        return {
          ok: false,
          requires_approval: true,
          error: `Action '${action}' requires explicit user confirmation before executing.`,
        };
      }
      return {
        ok: true,
        message: 'User confirmed. Complete the final confirmation button directly inside the open tab.',
      };
    }

    const [activeTab] = await chrome.tabs.query({ active: true, currentWindow: true });
    if (!activeTab?.id) return { ok: false, error: 'No active Chrome tab found.' };

    if (action === 'go_back') {
      await chrome.tabs.goBack(activeTab.id);
      await appendLog(action, true, activeTab.title);
      return { ok: true, tab_id: activeTab.id };
    }
    if (action === 'reload_tab') {
      await chrome.tabs.reload(activeTab.id);
      await appendLog(action, true, activeTab.title);
      return { ok: true, tab_id: activeTab.id };
    }

    const result = await sendToTabContent(activeTab.id, action, params);
    await appendLog(action, Boolean(result?.ok), result?.error || activeTab.title);
    return result;
  } catch (err) {
    const msg = String(err?.message || err);
    await appendLog(action, false, msg);
    return { ok: false, error: msg };
  }
}

async function connectBridge() {
  if (activeSocket && activeSocket.readyState <= WebSocket.OPEN) return;
  const settings = await getSettings();
  try {
    const ws = new WebSocket(settings.bridgeUrl);
    activeSocket = ws;

    ws.addEventListener('open', async () => {
      await chrome.storage.local.set({ lastStatus: 'Connected' });
      await chrome.action.setBadgeText({ text: 'ON' });
      await chrome.action.setBadgeBackgroundColor({ color: '#22c55e' });
    });

    ws.addEventListener('message', async (event) => {
      try {
        const msg = JSON.parse(event.data);
        if (msg.type === 'execute_action') {
          const result = await executeBrowserAction(msg.action, msg.params || {});
          ws.send(JSON.stringify({
            type: 'action_result',
            request_id: msg.request_id,
            result,
          }));
        }
      } catch (err) {
        console.error('MUSE SW message error:', err);
      }
    });

    ws.addEventListener('close', async () => {
      if (activeSocket === ws) activeSocket = null;
      await chrome.storage.local.set({ lastStatus: 'Disconnected' });
      await chrome.action.setBadgeText({ text: '' });
    });

    ws.addEventListener('error', async () => {
      await chrome.storage.local.set({ lastStatus: 'Offline (waiting for Windows agent)' });
    });
  } catch {
    await chrome.storage.local.set({ lastStatus: 'Offline' });
  }
}

chrome.runtime.onInstalled.addListener(async () => {
  await chrome.storage.local.set(DEFAULT_SETTINGS);
  await chrome.alarms.create('muse-reconnect', { periodInMinutes: 0.5 });
  await connectBridge();
});

chrome.runtime.onStartup.addListener(async () => {
  await chrome.alarms.create('muse-reconnect', { periodInMinutes: 0.5 });
  await connectBridge();
});

chrome.alarms.onAlarm.addListener(async (alarm) => {
  if (alarm.name === 'muse-reconnect') {
    await connectBridge();
  }
});

chrome.runtime.onMessage.addListener((message, _sender, sendResponse) => {
  (async () => {
    try {
      if (message?.type === 'MUSE_LOCAL_ACTION') {
        const res = await executeBrowserAction(message.action, message.params || {});
        sendResponse(res);
      } else if (message?.type === 'MUSE_RECONNECT') {
        await connectBridge();
        sendResponse({ ok: true });
      } else if (message?.type === 'MUSE_ASK_BACKEND') {
        const { backendUrl } = await getSettings();
        const resp = await fetch(`${backendUrl.replace(/\/$/, '')}/api/chat`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ message: message.prompt, language: message.language || 'auto' }),
        });
        const data = await resp.json();
        sendResponse({ ok: resp.ok, data });
      } else {
        sendResponse({ ok: false, error: 'Unknown message type' });
      }
    } catch (err) {
      sendResponse({ ok: false, error: String(err?.message || err) });
    }
  })();
  return true;
});
