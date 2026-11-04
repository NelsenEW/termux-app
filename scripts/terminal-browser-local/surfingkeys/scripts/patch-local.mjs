import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {stripTypeScriptTypes} from 'node:module';
import {createHash} from 'node:crypto';
import {prepareSurfingkeys} from './surfingkeys-prepare.mjs';
import {verifyVendor} from './verify-vendor.mjs';
const source = path.resolve(path.dirname(fileURLToPath(import.meta.url)),'..');
const app = path.resolve(process.argv[2]);
if (fs.readFileSync(path.join(app,'VERSION'),'utf8').trim()!=='v0.13.4-termux.3') throw new Error('Expected pinned terminal-browser 0.13.4-termux.3');
verifyVendor();
const bundle = path.join(app,'browser/dist/main.js');
const original = bundle+'.before-surfingkeys';
if (!fs.existsSync(original)) fs.copyFileSync(bundle,original,fs.constants.COPYFILE_EXCL);
let text = fs.readFileSync(original,'utf8');
const sha256 = createHash('sha256').update(text).digest('hex');
if (sha256 !== '7cd57a7b31b378fb5dc4202b29aa488d423702811db074af94c1681316918c39') throw new Error('Pinned release bundle SHA-256 differs; review integration anchors');
function replace(before,after) {
 if (text.split(before).length!==2) throw new Error(`Expected unique bundle anchor: ${before}`);
 text = text.replace(before,after);
}
replace('    function prepareSession(ses) {\n      if (prepared.has(ses))\n        return;', '    function prepareSession(ses) {\n      if (prepared.has(ses))\n        return require("./surfingkeys-runtime.cjs").prepare(ses);');
replace('      ses.registerPreloadScript({ type: "frame", filePath: apiPreloadPath() });','      ses.registerPreloadScript({ type: "frame", filePath: apiPreloadPath() });\n      return require("./surfingkeys-runtime.cjs").prepare(ses);');
replace('        (0, session_1.prepareSession)(this.window.webContents.session);','        this.extensionsReady = (0, session_1.prepareSession)(this.window.webContents.session);');
replace('        void this.window.loadURL(options.url);','        void Promise.resolve(this.extensionsReady).then(() => this.window.loadURL(options.url));');
replace('    this.tabs.create(this.fallbackState.url);','    this.unregisterExtensionTabs = require("./surfingkeys-runtime.cjs").registerSession(this);\n    this.tabs.create(this.fallbackState.url);');
replace('    this.tabs.stopAll();','    this.unregisterExtensionTabs?.();\n    this.tabs.stopAll();');
replace('  await import_electron7.app.whenReady();','  await import_electron7.app.whenReady();\n  await require("./surfingkeys-runtime.cjs").initialize();');
const inputStart = text.indexOf('// pixel/packages/pixel/dist/web/input.js\n');
const inputEnd = text.indexOf('// pixel/packages/pixel/dist/web/offscreen.js\n', inputStart);
if (inputStart < 0 || inputEnd <= inputStart) throw new Error('Expected input module boundaries');
text = text.slice(0,inputStart) + `var require_input = __commonJS({
  "pixel/packages/pixel/dist/web/input.js"(exports2) {
    Object.assign(exports2, require("./page-input.cjs"));
  }
});
\n` + text.slice(inputEnd);
let pageInput = stripTypeScriptTypes(fs.readFileSync(path.join(source,'pixel/input.ts'),'utf8'));
pageInput = pageInput.replace(/^import type[^\n]*\n/gm,'').replace('import { clipboard, ClipboardItem, nativeImage } from "electron";', 'const {clipboard,ClipboardItem,nativeImage} = require("electron");').replaceAll('export ','');
pageInput += '\nmodule.exports = {PageInput};\n';
fs.writeFileSync(path.join(app,'browser/dist/page-input.cjs'),pageInput);
await prepareSurfingkeys({source:path.join(source,'vendor/surfingkeys-1.19.2'),destination:path.join(app,'extensions/surfingkeys')});
for (const name of ['tabs','transport']) {
 let js = stripTypeScriptTypes(fs.readFileSync(path.join(source,`browser/src/extensions/${name}.ts`),'utf8'));
 js = js.replace(/^import type[^\n]*\n/gm,'').replace('import { randomBytes, timingSafeEqual } from "node:crypto";','const {randomBytes,timingSafeEqual} = require("node:crypto");').replace('import http from "node:http";','const http = require("node:http");').replaceAll('export ','');
 js += name==='tabs'?'\nmodule.exports = {extensionTabs};\n':'\nmodule.exports = {startTabsBridge};\n';
 fs.writeFileSync(path.join(app,`browser/dist/surfingkeys-${name}.cjs`),js);
}
fs.copyFileSync(path.join(source,'scripts/local-runtime.cjs'),path.join(app,'browser/dist/surfingkeys-runtime.cjs'));
fs.writeFileSync(bundle,text);
console.log('Surfingkeys 1.19.2 runtime patched; original '+sha256);
