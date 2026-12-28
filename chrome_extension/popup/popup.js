async function refreshStatus() {
  const { lastStatus = 'Disconnected', paused = false } = await chrome.storage.local.get({
    lastStatus: 'Disconnected',
    paused: false,
  });
  document.getElementById('statusText').textContent = paused ? 'Paused (Privacy)' : lastStatus;
  document.getElementById('pauseBtn').textContent = paused ? 'Resume Agent' : 'Pause Agent';
}

function show(data) {
  document.getElementById('output').textContent =
    typeof data === 'string' ? data : JSON.stringify(data, null, 2).slice(0, 800);
}

document.getElementById('openPanelBtn').addEventListener('click', async () => {
  const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
  if (tab?.windowId) {
    await chrome.sidePanel.open({ windowId: tab.windowId });
    window.close();
  }
});

document.getElementById('inspectBtn').addEventListener('click', async () => {
  const res = await chrome.runtime.sendMessage({ type: 'MUSE_LOCAL_ACTION', action: 'inspect_active_tab' });
  show(res?.ok ? { title: res.title, url: res.url, elements: res.element_count, barrier: res.security_barrier } : res);
});

document.getElementById('listTabsBtn').addEventListener('click', async () => {
  const res = await chrome.runtime.sendMessage({ type: 'MUSE_LOCAL_ACTION', action: 'list_tabs' });
  show(res?.ok ? res.tabs.map((t) => `• ${t.title}`).join('\n') : res);
});

document.getElementById('pauseBtn').addEventListener('click', async () => {
  const { paused = false } = await chrome.storage.local.get({ paused: false });
  await chrome.storage.local.set({ paused: !paused });
  await refreshStatus();
});

document.getElementById('reconnectBtn').addEventListener('click', async () => {
  await chrome.runtime.sendMessage({ type: 'MUSE_RECONNECT' });
  setTimeout(refreshStatus, 500);
});

refreshStatus();
