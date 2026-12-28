async function loadState() {
  const data = await chrome.storage.local.get({
    bridgeUrl: 'ws://127.0.0.1:8765',
    backendUrl: 'http://127.0.0.1:8000',
    paused: false,
    lastStatus: 'Disconnected',
    actionLog: [],
  });
  document.getElementById('bridgeInput').value = data.bridgeUrl;
  document.getElementById('backendInput').value = data.backendUrl;
  document.getElementById('connBadge').textContent = data.paused ? 'Paused (Privacy)' : data.lastStatus;
  document.getElementById('pauseBtn').textContent = data.paused ? 'Resume' : 'Pause';

  const logBox = document.getElementById('logList');
  logBox.innerHTML = '';
  for (const entry of data.actionLog.slice(0, 12)) {
    const div = document.createElement('div');
    div.className = 'item';
    div.textContent = `${entry.ok ? '✓' : '✕'} ${entry.action}`;
    const sm = document.createElement('small');
    sm.textContent = entry.detail;
    div.appendChild(sm);
    logBox.appendChild(div);
  }
}

async function refreshTabs() {
  const res = await chrome.runtime.sendMessage({ type: 'MUSE_LOCAL_ACTION', action: 'list_tabs' });
  const box = document.getElementById('tabsList');
  box.innerHTML = '';
  if (!res?.ok) return;
  for (const t of res.tabs) {
    const div = document.createElement('div');
    div.className = 'item';
    div.textContent = `${t.active ? '● ' : ''}${t.title || 'Untitled tab'}`;
    const sm = document.createElement('small');
    sm.textContent = t.url;
    div.appendChild(sm);
    div.addEventListener('click', async () => {
      await chrome.runtime.sendMessage({
        type: 'MUSE_LOCAL_ACTION',
        action: 'switch_tab',
        params: { tab_id: t.id },
      });
      await refreshTabs();
    });
    box.appendChild(div);
  }
}

document.getElementById('askBtn').addEventListener('click', async () => {
  const prompt = document.getElementById('promptInput').value.trim();
  if (!prompt) return;
  const replyBox = document.getElementById('aiReply');
  replyBox.textContent = 'Thinking...';
  const res = await chrome.runtime.sendMessage({
    type: 'MUSE_ASK_BACKEND',
    prompt,
    language: document.getElementById('langSelect').value,
  });
  replyBox.textContent = res?.ok ? (res.data?.reply || 'Done.') : `Error: ${res?.error || 'Backend unreachable'}`;
  await loadState();
});

document.getElementById('inspectBtn').addEventListener('click', async () => {
  const res = await chrome.runtime.sendMessage({ type: 'MUSE_LOCAL_ACTION', action: 'inspect_active_tab' });
  document.getElementById('aiReply').textContent = res?.ok
    ? `Page: ${res.title}\nElements found: ${res.element_count}\n${res.security_barrier || 'No security barrier detected.'}`
    : (res?.error || 'Failed to inspect tab.');
  await loadState();
});

document.getElementById('amazonBtn').addEventListener('click', async () => {
  await chrome.runtime.sendMessage({
    type: 'MUSE_LOCAL_ACTION',
    action: 'search_site',
    params: { site: 'amazon', query: 'laptop under 50000' },
  });
  await refreshTabs();
});

document.getElementById('canvaBtn').addEventListener('click', async () => {
  await chrome.runtime.sendMessage({
    type: 'MUSE_LOCAL_ACTION',
    action: 'open_url',
    params: { url: 'https://www.canva.com' },
  });
  await refreshTabs();
});

document.getElementById('gmailBtn').addEventListener('click', async () => {
  await chrome.runtime.sendMessage({
    type: 'MUSE_LOCAL_ACTION',
    action: 'open_url',
    params: { url: 'https://mail.google.com' },
  });
  await refreshTabs();
});

document.getElementById('refreshTabsBtn').addEventListener('click', refreshTabs);

document.getElementById('saveCfgBtn').addEventListener('click', async () => {
  await chrome.storage.local.set({
    bridgeUrl: document.getElementById('bridgeInput').value.trim(),
    backendUrl: document.getElementById('backendInput').value.trim(),
  });
  await chrome.runtime.sendMessage({ type: 'MUSE_RECONNECT' });
  setTimeout(loadState, 600);
});

document.getElementById('pauseBtn').addEventListener('click', async () => {
  const { paused = false } = await chrome.storage.local.get({ paused: false });
  await chrome.storage.local.set({ paused: !paused });
  await loadState();
});

loadState();
refreshTabs();
