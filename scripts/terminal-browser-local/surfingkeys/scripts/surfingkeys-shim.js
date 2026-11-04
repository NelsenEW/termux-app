(() => {
  const event = () => {
    const listeners = new Set();
    return {
      addListener: (listener) => listeners.add(listener),
      removeListener: (listener) => listeners.delete(listener),
      hasListener: (listener) => listeners.has(listener),
      hasListeners: () => listeners.size > 0,
      dispatch: (...args) => { for (const listener of listeners) listener(...args); },
    };
  };
  const result = (value) => (...args) => {
    const callback = args.at(-1);
    if (typeof callback === 'function') { callback(value); return; }
    return Promise.resolve(value);
  };
  const empty = result(undefined);
  const errorResult = (error, callback) => {
    if (!callback) return Promise.reject(error);
    const descriptor = Object.getOwnPropertyDescriptor(chrome.runtime, 'lastError');
    try {
      Object.defineProperty(chrome.runtime, 'lastError', { configurable: true, value: { message: error.message } });
      callback(undefined);
    } finally {
      if (descriptor) Object.defineProperty(chrome.runtime, 'lastError', descriptor);
      else delete chrome.runtime.lastError;
    }
  };
  let senderTabId;
  const bridgeRequest = async (op, args, originTabId) => {
    const bridge = globalThis.__terminalBrowserBridge;
    if (!bridge) throw new Error('Terminal browser tabs bridge is unavailable');
    const response = await fetch(bridge.url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${bridge.token}` },
      body: JSON.stringify({ op, args, senderTabId: originTabId }),
    });
    const payload = await response.json();
    if (!response.ok || !payload.ok) throw new Error(payload.error ?? `Tabs bridge returned HTTP ${response.status}`);
    return payload.data;
  };
  const withSender = (id, callback) => {
    const previousSenderTabId = senderTabId;
    senderTabId = id;
    try { return callback(); }
    finally { senderTabId = previousSenderTabId; }
  };
  const messageEvent = chrome.runtime.onMessage;
  const addMessageListener = messageEvent.addListener.bind(messageEvent);
  const removeMessageListener = messageEvent.removeListener?.bind(messageEvent);
  const hasMessageListener = messageEvent.hasListener?.bind(messageEvent);
  const wrappedListeners = new WeakMap();
  messageEvent.addListener = (listener) => {
    const wrapped = (message, sender, respond) => {
      senderTabId = sender?.tab?.id ?? senderTabId;
      const originTabId = senderTabId;
      if (message.action === '__terminalBrowserClipboard') {
        bridgeRequest('clipboard', [message.text], originTabId).then(
          () => respond({ ok: true }),
          (error) => respond({ error: error.message }),
        );
        return true;
      }
      if (!sender?.tab) return listener(message, sender, respond);
      bridgeRequest('get', [sender.tab.id], originTabId).then(
        (tab) => withSender(originTabId, () => listener(message, { ...sender, tab: { ...sender.tab, ...tab } }, respond)),
        (error) => respond({ error: error.message }),
      );
      return true;
    };
    wrappedListeners.set(listener, wrapped);
    return addMessageListener(wrapped);
  };
  if (removeMessageListener) messageEvent.removeListener = (listener) => removeMessageListener(wrappedListeners.get(listener) ?? listener);
  if (hasMessageListener) messageEvent.hasListener = (listener) => hasMessageListener(wrappedListeners.get(listener) ?? listener);

  chrome.tabs ??= {};
  for (const name of ['onActivated', 'onRemoved', 'onCreated', 'onUpdated', 'onMoved', 'onDetached', 'onAttached']) {
    const tabEvent = chrome.tabs[name] ??= event();
    const addListener = tabEvent.addListener.bind(tabEvent);
    const removeListener = tabEvent.removeListener?.bind(tabEvent);
    const hasListener = tabEvent.hasListener?.bind(tabEvent);
    const listeners = new WeakMap();
    tabEvent.addListener = (listener) => {
      const wrapped = (...args) => {
        const originTabId = typeof args[0] === 'number' ? args[0] : args[0]?.tabId ?? args[0]?.id;
        return withSender(originTabId, () => listener(...args));
      };
      listeners.set(listener, wrapped);
      return addListener(wrapped);
    };
    if (removeListener) tabEvent.removeListener = (listener) => removeListener(listeners.get(listener) ?? listener);
    if (hasListener) tabEvent.hasListener = (listener) => hasListener(listeners.get(listener) ?? listener);
  }
  for (const op of ['query', 'get', 'create', 'remove', 'update', 'duplicate', 'move']) {
    chrome.tabs[op] = (...args) => {
      const callback = typeof args.at(-1) === 'function' ? args.pop() : undefined;
      const originTabId = senderTabId;
      const request = Promise.resolve().then(() => bridgeRequest(op, args, originTabId));
      if (!callback) return request;
      const respond = (value, error) => {
        withSender(originTabId, () => {
          if (error) errorResult(error, callback);
          else callback(value);
        });
      };
      request.then((value) => respond(value), (error) => respond(undefined, error));
    };
  }

  const window = { id: 1, focused: true, type: 'normal', state: 'normal' };
  chrome.windows = {
    WINDOW_ID_NONE: -1, WINDOW_ID_CURRENT: -2,
    onFocusChanged: event(), onCreated: event(), onRemoved: event(),
    getAll: result([window]), get: result(window), getCurrent: result(window), getLastFocused: result(window),
    create: result(window), update: result(window), remove: empty,
  };
  chrome.commands = { onCommand: event(), getAll: result([]) };
  chrome.downloads = { setShelfEnabled: empty, search: result([]), erase: result([]), download: empty };
  chrome.history = { search: result([]), addUrl: empty, deleteRange: empty, deleteUrl: empty };
  const bookmarkRoot = { id: '0', title: '', children: [] };
  chrome.bookmarks = { search: result([]), getTree: result([bookmarkRoot]), getSubTree: result([bookmarkRoot]), create: empty, remove: empty };
  chrome.topSites = { get: result([]) };
  chrome.sessions = { getRecentlyClosed: result([]), restore: empty };
  chrome.tts = { getVoices: result([]), speak: empty, stop: empty };
  chrome.proxy = { settings: { set: empty, clear: empty, get: result({ value: { mode: 'direct' } }) } };
  chrome.tabGroups = { query: result([]), update: empty };
  chrome.tabs.group ??= empty;
  chrome.tabs.ungroup ??= empty;
  chrome.userScripts = { configureWorld: empty, getScripts: result([]), register: empty, unregister: empty };
  chrome.runtime.onUserScriptMessage ??= event();
  chrome.runtime.connectNative = () => {
    const port = { onDisconnect: event(), onMessage: event(), postMessage() {}, disconnect() {} };
    queueMicrotask(() => port.onDisconnect.dispatch({ error: { message: 'Native messaging is unavailable in terminal-browser' } }));
    return port;
  };
  chrome.runtime.sendNativeMessage = (...args) => errorResult(new Error('Native messaging is unavailable in terminal-browser'), typeof args.at(-1) === 'function' ? args.at(-1) : undefined);
  chrome.runtime.setUninstallURL ??= empty;
  const local = chrome.storage.local;
  for (const name of ['get', 'set', 'remove', 'clear', 'getBytesInUse']) {
    if (!local[name]) continue;
    const native = local[name].bind(local);
    local[name] = (...args) => {
      const originTabId = senderTabId;
      if (typeof args.at(-1) === 'function') {
        const callback = args.pop();
        args.push((...values) => withSender(originTabId, () => callback(...values)));
      }
      return native(...args);
    };
  }
  chrome.storage.sync = {
    QUOTA_BYTES: 102400, MAX_ITEMS: 512, QUOTA_BYTES_PER_ITEM: 8192,
    get: local.get.bind(local), set: local.set.bind(local), remove: local.remove.bind(local), clear: local.clear.bind(local),
    getBytesInUse: local.getBytesInUse?.bind(local) ?? result(0),
  };
  local.set({ showAdvanced: true });
})();
