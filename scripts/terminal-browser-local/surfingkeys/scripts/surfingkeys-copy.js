(() => {
  const execute = document.execCommand.bind(document);
  document.execCommand = (command, ...args) => {
    if (String(command).toLowerCase() !== 'copy') return execute(command, ...args);
    const active = document.activeElement;
    const text = active && typeof active.value === 'string' && typeof active.selectionStart === 'number'
      ? active.value.slice(active.selectionStart, active.selectionEnd)
      : String(document.getSelection() ?? '');
    const copied = execute(command, ...args);
    chrome.runtime.sendMessage({ action: '__terminalBrowserClipboard', text }, () => { void chrome.runtime.lastError; });
    return copied;
  };
})();
