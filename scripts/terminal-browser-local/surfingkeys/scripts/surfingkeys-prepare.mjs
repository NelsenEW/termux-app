import { cp, mkdir, readFile, readdir, rm, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const rejectedPermissions = new Set(['tabGroups', 'userScripts', 'nativeMessaging', 'downloads.shelf']);
const supportedPermissions = new Set([
  'tabs', 'history', 'bookmarks', 'scripting', 'storage', 'sessions', 'downloads', 'topSites',
  'clipboardRead', 'clipboardWrite', 'proxy', 'tts', 'favicon',
]);
const supportedWorkerApis = new Set([
  'action', 'bookmarks', 'browserAction', 'commands', 'downloads', 'history', 'proxy', 'runtime',
  'scripting', 'sessions', 'storage', 'tabGroups', 'tabs', 'topSites', 'tts', 'userScripts', 'windows',
]);

export const vendorRoot = path.join(root, 'vendor');

export async function findVendorSource(directory = vendorRoot) {
  const entries = await readdir(directory, { withFileTypes: true }).catch((error) => {
    if (error.code === 'ENOENT') return [];
    throw error;
  });
  const sources = entries.filter((entry) => entry.isDirectory() && entry.name.startsWith('surfingkeys-')).map((entry) => entry.name).sort();
  if (sources.length !== 1) {
    throw new Error(`Expected exactly one vendor/surfingkeys-* directory in ${directory}, found ${sources.length ? sources.join(', ') : 'none'}`);
  }
  return path.join(directory, sources[0]);
}

function assertSupported(condition, message) {
  if (!condition) throw new Error(`${message}; review scripts/surfingkeys-shim.js and scripts/surfingkeys-prepare.mjs before shipping this Surfingkeys version`);
}

async function validateSource(source) {
  const manifest = JSON.parse(await readFile(path.join(source, 'manifest.json'), 'utf8'));
  const background = await readFile(path.join(source, 'background.js'), 'utf8');
  if (manifest.manifest_version !== 3 || manifest.background?.service_worker !== 'background.js') {
    throw new Error('Expected a Surfingkeys manifest v3 service-worker distribution with background.js');
  }
  if (!background.startsWith('(()=>{') || background.includes('terminal-browser-shim.js')) {
    throw new Error('Surfingkeys background anchor missing or source already patched');
  }
  await readFile(path.join(source, 'LICENSE'), 'utf8');
  assertSupported(Array.isArray(manifest.permissions) && Array.isArray(manifest.content_scripts), 'Surfingkeys manifest permissions or content_scripts are not arrays');
  assertSupported(typeof manifest.key === 'string' && manifest.key.length > 0, 'Surfingkeys manifest key missing; the runtime derives the extension ID from it');
  const unknownPermissions = manifest.permissions.filter((permission) => !supportedPermissions.has(permission) && !rejectedPermissions.has(permission));
  assertSupported(!unknownPermissions.length, `Surfingkeys requests unreviewed permissions: ${unknownPermissions.join(', ')}`);
  const unknownApis = [...new Set([...background.matchAll(/\bchrome\.([A-Za-z]+)/g)].map((match) => match[1]))].filter((api) => !supportedWorkerApis.has(api));
  assertSupported(!unknownApis.length, `Surfingkeys background uses unreviewed chrome APIs: ${unknownApis.join(', ')}`);
  assertSupported(background.includes('chrome.runtime.onMessage.addListener'), 'Surfingkeys background no longer registers chrome.runtime.onMessage listeners for the tab bridge');
  const content = await readFile(path.join(source, 'content.js'), 'utf8');
  assertSupported(/execCommand\(\s*["'`]copy["'`]\s*\)/.test(content), 'Surfingkeys content script no longer copies through document.execCommand("copy")');
  const api = await readFile(path.join(source, 'api.js'), 'utf8');
  assertSupported(/export\s*\{[^}]*\bas\s+default\b[^}]*\}|export\s+default\b/.test(api), 'Surfingkeys api.js has no default export for user_snippets.js');
  const exposed = (manifest.web_accessible_resources ?? []).some((entry) => entry.resources?.includes('api.js'));
  assertSupported(exposed, 'Surfingkeys api.js is not a web accessible resource');
  return { manifest, background };
}

export async function prepareSurfingkeys({
  source,
  destination = path.join(root, 'extensions/surfingkeys'),
} = {}) {
  source ??= await findVendorSource();
  const sourcePath = path.resolve(source);
  const destinationPath = path.resolve(destination);
  const relative = path.relative(sourcePath, destinationPath);
  const reverseRelative = path.relative(destinationPath, sourcePath);
  if (!relative || (!relative.startsWith('..' + path.sep) && !path.isAbsolute(relative)) || (!reverseRelative.startsWith('..' + path.sep) && !path.isAbsolute(reverseRelative))) {
    throw new Error('Surfingkeys source and destination must be separate directory trees');
  }
  const { manifest, background } = await validateSource(source);
  const shim = await readFile(path.join(root, 'scripts/surfingkeys-shim.js'), 'utf8');
  const copy = await readFile(path.join(root, 'scripts/surfingkeys-copy.js'), 'utf8');
  manifest.permissions = manifest.permissions.filter((permission) => !rejectedPermissions.has(permission));
  delete manifest.update_url;
  manifest.content_scripts.push({
    all_frames: true,
    match_about_blank: true,
    matches: ['<all_urls>'],
    js: ['terminal-browser-copy.js', 'user_snippets.js'],
    run_at: 'document_end',
  });
  await rm(destination, { recursive: true, force: true });
  await mkdir(path.dirname(destination), { recursive: true });
  await cp(source, destination, { recursive: true });
  await Promise.all([
    writeFile(path.join(destination, 'manifest.json'), JSON.stringify(manifest, null, 2) + '\n'),
    writeFile(path.join(destination, 'background.js'), "importScripts('bridge-config.js', 'terminal-browser-shim.js');\n" + background),
    writeFile(path.join(destination, 'terminal-browser-shim.js'), shim),
    writeFile(path.join(destination, 'bridge-config.js'), 'globalThis.__terminalBrowserBridge = null;\n'),
    writeFile(path.join(destination, 'user_snippets.js'), ''),
    writeFile(path.join(destination, 'terminal-browser-copy.js'), copy),
  ]);
  return destination;
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) await prepareSurfingkeys();
