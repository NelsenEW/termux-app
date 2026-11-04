import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {createHash} from 'node:crypto';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

export function verifyVendor(directory = path.join(root, 'vendor/surfingkeys-1.19.2')) {
  const expected = JSON.parse(fs.readFileSync(path.join(root, 'provenance.json'), 'utf8')).vendorSHA256;
  const actual = [];
  function walk(directory, prefix = '') {
    for (const entry of fs.readdirSync(directory, {withFileTypes:true})) {
      const relative = prefix + entry.name;
      if (entry.isSymbolicLink()) throw new Error(`Vendor symlink refused: ${relative}`);
      if (entry.isDirectory()) walk(path.join(directory, entry.name), relative + '/');
      else if (entry.isFile()) actual.push(relative);
      else throw new Error(`Vendor entry refused: ${relative}`);
    }
  }
  walk(directory);
  if (JSON.stringify(actual.sort()) !== JSON.stringify(Object.keys(expected).sort())) throw new Error('Surfingkeys vendor file set differs from pinned distribution');
  for (const relative of actual) {
    const digest = createHash('sha256').update(fs.readFileSync(path.join(directory, relative))).digest('hex');
    if (digest !== expected[relative]) throw new Error(`Surfingkeys vendor SHA-256 differs: ${relative}`);
  }
  return actual.length;
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) console.log(`Verified ${verifyVendor()} Surfingkeys 1.19.2 files`);
