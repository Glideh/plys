import assert from 'node:assert/strict'
import { mkdtemp, readFile, rm, stat } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { test } from 'node:test'
import { build, fmt, loadMessages, locales } from './build.mjs'

// Shape of a message tree: keys, array lengths and item ids, without the translated text.
function shape(value) {
  if (Array.isArray(value)) return value.map(shape)
  if (value && typeof value === 'object') {
    return Object.fromEntries(
      Object.keys(value)
        .sort()
        .map((k) => [k, k === 'id' || k === 'icon' ? value[k] : shape(value[k])]),
    )
  }
  return typeof value
}

test('every language has the same keys, lists and icons as English', async () => {
  const en = shape(await loadMessages('en'))
  for (const l of locales) {
    assert.deepEqual(shape(await loadMessages(l.code)), en, `${l.code} differs from en`)
  }
})

test('placeholders and code spans are kept by every translation', async () => {
  const marks = (s) => [...String(s).matchAll(/\{\w+\}/g)].map((m) => m[0]).sort()
  const en = await loadMessages('en')
  const walk = (a, b, path) => {
    if (typeof a === 'string') {
      assert.deepEqual(marks(b), marks(a), `placeholders of ${path}`)
      assert.equal((b.match(/`/g) || []).length % 2, 0, `unbalanced backticks in ${path}`)
      return
    }
    for (const k of Object.keys(a)) walk(a[k], b[k], `${path}.${k}`)
  }
  for (const l of locales) walk(en, await loadMessages(l.code), l.code)
})

test('fmt escapes HTML before adding code and strong spans', () => {
  assert.equal(fmt('Open `http://<host>:8096` **now** {v}', { v: '1.0.0' }), 'Open <code>http://&lt;host&gt;:8096</code> <strong>now</strong> 1.0.0')
})

test('build writes one page per language with the version, the compose file and the domain', async () => {
  const out = await mkdtemp(join(tmpdir(), 'plys-site-'))
  try {
    await build({ outDir: out, version: '9.8.7' })
    const compose = (await readFile(new URL('../docker/compose.minimal.yaml', import.meta.url), 'utf8')).trimEnd()
    const escaped = compose.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&#39;')
    for (const l of locales) {
      const html = await readFile(join(out, l.dir, 'index.html'), 'utf8')
      assert.match(html, new RegExp(`<html lang="${l.hreflang}">`))
      assert.match(html, /9\.8\.7/)
      assert.ok(html.includes(escaped), `${l.code} embeds docker/compose.minimal.yaml`)
      assert.match(html, /releases\/latest\/download\/plys-tv\.apk/)
      for (const other of locales) assert.match(html, new RegExp(`hreflang="${other.hreflang}" href="https://plys.app/`))
      assert.doesNotMatch(html, /\{\w+\}/, `${l.code} has an unreplaced placeholder`)
    }
    assert.equal(await readFile(join(out, 'CNAME'), 'utf8'), 'plys.app\n')
    const en = await loadMessages('en')
    const shots = en.screenshots.items.map((it) => `screenshots/${it.id}.webp`)
    for (const l of locales) {
      const html = await readFile(join(out, l.dir, 'index.html'), 'utf8')
      for (const shot of shots) assert.ok(html.includes(`src="/${shot}?v=9.8.7"`), `${l.code} shows ${shot}`)
      assert.match(html, /<dialog class="lightbox" id="lightbox">/, `${l.code} opens screenshots in a dialog`)
    }
    for (const f of ['404.html', 'sitemap.xml', 'robots.txt', 'style.css', 'favicon.svg', 'favicon.ico', 'apple-touch-icon.png', ...shots]) {
      assert.ok((await stat(join(out, f))).size > 0, f)
    }
  } finally {
    await rm(out, { recursive: true, force: true })
  }
})
