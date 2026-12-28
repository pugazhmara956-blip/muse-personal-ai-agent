import fs from 'node:fs';
import path from 'node:path';
import assert from 'node:assert/strict';

const extDir = path.resolve(import.meta.dirname, '..');
const manifest = JSON.parse(fs.readFileSync(path.join(extDir, 'manifest.json'), 'utf8'));

assert.equal(manifest.manifest_version, 3, 'Must use Manifest V3');
assert.ok(manifest.permissions.includes('tabs'), 'tabs permission required for tab.url');
assert.ok(manifest.action && manifest.action.default_popup, 'action.default_popup required');
assert.ok(manifest.side_panel && manifest.side_panel.default_path, 'side_panel required');
assert.ok(manifest.background && manifest.background.service_worker, 'background.service_worker required');

for (const [size, rel] of Object.entries(manifest.icons)) {
  const full = path.join(extDir, rel);
  assert.ok(fs.existsSync(full), `Icon ${rel} missing`);
  const buf = fs.readFileSync(full);
  // PNG width/height sit at bytes 16..24 (big endian)
  assert.equal(buf.readUInt32BE(0), 0x89504e47, `${rel} must be valid PNG`);
  const w = buf.readUInt32BE(16);
  const h = buf.readUInt32BE(20);
  assert.equal(w, Number(size), `${rel} width must equal ${size}`);
  assert.equal(h, Number(size), `${rel} height must equal ${size}`);
}

for (const htmlRel of ['popup/popup.html', 'sidepanel/sidepanel.html']) {
  const html = fs.readFileSync(path.join(extDir, htmlRel), 'utf8');
  assert.ok(!/<script[^>]*>[^<\s]/i.test(html), `${htmlRel} must not contain inline scripts`);
  assert.ok(!/\son[a-z]+=/i.test(html), `${htmlRel} must not contain inline event handlers`);
}

console.log('Chrome MV3 extension validation passed!');
