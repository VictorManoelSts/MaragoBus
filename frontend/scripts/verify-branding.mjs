import { createHash } from 'node:crypto'
import { fileURLToPath } from 'node:url'
import { readFile } from 'node:fs/promises'

export function hashSvgContent(data) {
  // Use a byte-preserving encoding so every byte outside CRLF affects the hash.
  const normalized = Buffer.from(data.toString('latin1').replaceAll('\r\n', '\n'), 'latin1')
  return createHash('sha256').update(normalized).digest('hex')
}

async function verifyBranding() {
  const expected = JSON.parse(await readFile(new URL('./branding-sha256.json', import.meta.url), 'utf8'))
  for (const [name, hash] of Object.entries(expected)) {
    const data = await readFile(new URL('../packages/shared/src/assets/branding/' + name, import.meta.url))
    if (hashSvgContent(data) !== hash) throw new Error('SVG alterado: ' + name)
    console.log('SHA-256 OK: ' + name)
  }
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  await verifyBranding()
}
