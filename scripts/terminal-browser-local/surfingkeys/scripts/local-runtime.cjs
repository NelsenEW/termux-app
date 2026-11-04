const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const {createHash} = require('node:crypto');
const {app} = require('electron');
const {extensionTabs} = require('./surfingkeys-tabs.cjs');
const {startTabsBridge} = require('./surfingkeys-transport.cjs');
const preparations = new WeakMap();
let runtimePath;
async function initialize() {
  const bridge = await startTabsBridge(extensionTabs);
  runtimePath = path.join(app.getPath('userData'), 'extensions/surfingkeys');
  fs.rmSync(runtimePath, {recursive:true, force:true});
  fs.mkdirSync(path.dirname(runtimePath), {recursive:true, mode:0o700});
  fs.cpSync(path.resolve(__dirname, '../../extensions/surfingkeys'), runtimePath, {recursive:true});
  fs.chmodSync(runtimePath, 0o700);
  fs.writeFileSync(path.join(runtimePath,'bridge-config.js'), `globalThis.__terminalBrowserBridge = ${JSON.stringify({url:bridge.url,token:bridge.token})};\n`, {mode:0o600});
  const config = process.env.TERMINAL_BROWSER_SURFINGKEYS_CONFIG || path.join(os.homedir(), '.config/surfingkeys/surfingkeys.js');
  if (process.env.TERMINAL_BROWSER_SURFINGKEYS_CONFIG && !fs.existsSync(config)) throw new Error('Configured Surfingkeys profile is missing: ' + config);
  const snippets = fs.existsSync(config) ? fs.readFileSync(config,'utf8') : 'api.map("gt", "T");';
  fs.writeFileSync(path.join(runtimePath,'user_snippets.js'), `import(chrome.runtime.getURL('api.js')).then(m => m.default(chrome.runtime.getURL(''), (api, settings) => {\n${snippets}\n})).catch(error => console.error('Surfingkeys settings:', error));\n`, {mode:0o600});
  app.once('will-quit', () => bridge.close());
}
function prepare(session) {
  if (!preparations.has(session)) preparations.set(session, (async () => {
    const manifest = JSON.parse(fs.readFileSync(path.join(runtimePath,'manifest.json'),'utf8'));
    const id = createHash('sha256').update(Buffer.from(manifest.key,'base64')).digest('hex').slice(0,32).replace(/[0-9a-f]/g, digit => String.fromCharCode(97+parseInt(digit,16)));
    await session.clearStorageData({origin:`chrome-extension://${id}`,storages:['serviceworkers']});
    await session.extensions.loadExtension(runtimePath,{allowFileAccess:true});
  })());
  return preparations.get(session);
}
function registerSession(owner) {
  const views = () => owner.tabs.all().flatMap((tab,index) => {
    const contents = tab.ref.current?.webContents;
    if (!contents || contents.isDestroyed()) return [];
    return [{id:contents.id,index,windowId:owner.root?.info?.id || 1,url:tab.state.url,title:tab.state.title,active:tab.id===owner.tabs.active?.id,highlighted:tab.id===owner.tabs.active?.id,pinned:false,incognito:false,status:tab.state.loading?'loading':'complete'}];
  });
  return extensionTabs.register({
    key:owner.ctx.key,
    tabs:views,
    setClipboard:text => owner.root?.setClipboard(text),
    create:async (url,active=true) => {
      const tab = owner.tabs.create(url ? normalize(url) : owner.defaultUrl,active);
      for (let attempt=0;attempt<100;attempt++) {
        const view = views().find(candidate => candidate.id===tab.ref.current?.webContents.id);
        if (view) return view;
        if (owner.shuttingDown || !owner.tabs.has(tab.id)) break;
        await new Promise(resolve => setTimeout(resolve,10));
      }
      throw new Error('New tab did not become ready');
    },
    remove:id => {
      const tab = owner.tabs.findByContents(id);
      if (!tab) return false;
      owner.tabs.close(tab.id);
      return true;
    },
    update:(id,properties) => {
      const tab = owner.tabs.findByContents(id);
      if (!tab) return false;
      if (properties.active===true) {
        if (owner.activeRecord()?.reviewing) return false;
        owner.tabs.activate(tab.id);
      }
      if (properties.url!==undefined) tab.ref.current?.loadURL(normalize(properties.url));
      return true;
    }
  });
  function normalize(url) {
    try {return new URL(url).href;} catch {return `https://${url}`;}
  }
}
module.exports = {initialize,prepare,registerSession};
