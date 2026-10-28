import { readFileSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { resolve } from 'node:path';
const root = fileURLToPath(new URL('../', import.meta.url));
const manifest = JSON.parse(readFileSync(resolve(root, 'docs/melox-import.json'), 'utf8'));
const changes = new Map((manifest.localChanges ?? []).map(file => [file.path, file]));
for (const file of manifest.files) {
    const change = changes.get(file.path);
    if (change && (change.baselineSha256 !== file.sha256 || !change.reason)) {
        throw new Error(`Invalid local MeloX change record: ${file.path}`);
    }
    const actual = createHash('sha256').update(readFileSync(resolve(root, file.path))).digest('hex');
    if (actual !== (change?.mergedSha256 ?? file.sha256)) throw new Error(`MeloX source changed: ${file.path}`);
}
for (const path of changes.keys()) {
    if (!manifest.files.some(file => file.path === path)) throw new Error(`Unknown MeloX change: ${path}`);
}
console.log(`PASS: ${manifest.files.length - changes.size} imported files unchanged; ${changes.size} documented local changes verified against merged hashes (original baseline hashes preserved).`);
