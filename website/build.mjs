// Builds the presentation site published at https://plys.app into dist/: one page per language (English at the root,
// the others under their own folder), with the version, the quick start compose file and the brand assets read from
// the repository, so each release republishes them without editing the site.
//
//   node build.mjs                    # version from ../VERSION
//   PLYS_VERSION=1.2.3 node build.mjs # explicit version
//   node build.mjs --out /tmp/site    # another output folder
import { copyFile, mkdir, readdir, readFile, rm, writeFile } from 'node:fs/promises'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const repo = resolve(here, '..')

export const siteUrl = 'https://plys.app'
export const domain = 'plys.app'
export const githubUrl = 'https://github.com/Glideh/plys'

// English is the default language and lives at the root; `dir` is the URL folder of each language.
export const locales = [
  { code: 'en', dir: '', hreflang: 'en' },
  { code: 'fr', dir: 'fr', hreflang: 'fr' },
  { code: 'pt-BR', dir: 'pt-br', hreflang: 'pt-BR' },
]

export const localePath = (locale) => (locale.dir ? `/${locale.dir}/` : '/')

export async function loadMessages(code) {
  return JSON.parse(await readFile(join(here, 'src/i18n', `${code}.json`), 'utf8'))
}

export async function readVersion() {
  const version = (process.env.PLYS_VERSION || (await readFile(join(repo, 'VERSION'), 'utf8'))).trim()
  if (!/^\d+\.\d+\.\d+$/.test(version)) throw new Error(`invalid version '${version}'`)
  return version
}

const escapeHtml = (s) =>
  String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c])

// Translated text: escaped, then `code` and **strong** spans, and {placeholders} from vars.
export function fmt(s, vars = {}) {
  return escapeHtml(s)
    .replace(/\{(\w+)\}/g, (m, k) => (k in vars ? escapeHtml(vars[k]) : m))
    .replace(/`([^`]+)`/g, '<code>$1</code>')
    .replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
}

const icons = {
  folder: '<path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/>',
  film: '<rect x="3" y="3" width="18" height="18" rx="2"/><path d="M7 3v18M17 3v18M3 8h4M3 16h4M17 8h4M17 16h4"/>',
  search: '<circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/>',
  bookmark: '<path d="M6 3h12v18l-6-4-6 4z"/>',
  captions: '<rect x="3" y="5" width="18" height="14" rx="2"/><path d="M7 15h4M13 15h4M7 11h10"/>',
  cpu: '<rect x="6" y="6" width="12" height="12" rx="2"/><path d="M9 2v4M15 2v4M9 18v4M15 18v4M2 9h4M2 15h4M18 9h4M18 15h4"/>',
  users: '<circle cx="9" cy="8" r="3.5"/><path d="M2.5 20a6.5 6.5 0 0 1 13 0M16 4.5a3.5 3.5 0 0 1 0 7M18 14a6 6 0 0 1 3.5 6"/>',
  network: '<circle cx="12" cy="5" r="2.5"/><circle cx="5" cy="18" r="2.5"/><circle cx="19" cy="18" r="2.5"/><path d="M10.8 7.2 6.2 15.8M13.2 7.2l4.6 8.6M7.5 18h9"/>',
  tv: '<rect x="2" y="4" width="20" height="13" rx="2"/><path d="M8 21h8M12 17v4"/>',
  phone: '<rect x="7" y="2" width="10" height="20" rx="2"/><path d="M11 18h2"/>',
  tablet: '<rect x="4" y="2" width="16" height="20" rx="2"/><path d="M11 18h2"/>',
  browser: '<rect x="2" y="4" width="20" height="16" rx="2"/><path d="M2 9h20M6 6.5h.01M9 6.5h.01"/>',
  languages: '<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18"/>',
  code: '<path d="m8 7-5 5 5 5M16 7l5 5-5 5"/>',
  sparkle: '<path d="M12 3v4M12 17v4M3 12h4M17 12h4M6 6l2.5 2.5M15.5 15.5 18 18M6 18l2.5-2.5M15.5 8.5 18 6"/>',
  layers: '<path d="m12 3 9 5-9 5-9-5z"/><path d="m3 13 9 5 9-5"/>',
  download: '<path d="M12 3v12M7 10l5 5 5-5M4 20h16"/>',
  arrow: '<path d="M5 12h14M13 6l6 6-6 6"/>',
  close: '<path d="M6 6l12 12M18 6 6 18"/>',
  copy: '<rect x="9" y="9" width="12" height="12" rx="2"/><path d="M5 15V5a2 2 0 0 1 2-2h10"/>',
}

const icon = (name) =>
  `<svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${icons[name]}</svg>`

const githubMark =
  '<svg class="icon" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M12 .5C5.65.5.5 5.65.5 12a11.5 11.5 0 0 0 7.86 10.92c.58.1.79-.25.79-.56v-2c-3.2.7-3.87-1.37-3.87-1.37-.52-1.33-1.28-1.69-1.28-1.69-1.05-.72.08-.7.08-.7 1.16.08 1.77 1.19 1.77 1.19 1.03 1.77 2.7 1.26 3.36.96.1-.75.4-1.26.73-1.55-2.55-.29-5.24-1.28-5.24-5.68 0-1.26.45-2.28 1.19-3.09-.12-.29-.52-1.46.11-3.05 0 0 .97-.31 3.17 1.18a11 11 0 0 1 5.77 0c2.2-1.49 3.17-1.18 3.17-1.18.63 1.59.23 2.76.11 3.05.74.81 1.19 1.83 1.19 3.09 0 4.41-2.69 5.39-5.25 5.67.41.36.78 1.06.78 2.14v3.17c0 .31.21.67.8.56A11.5 11.5 0 0 0 23.5 12C23.5 5.65 18.35.5 12 .5z"/></svg>'

// Download links of each platform. Release assets keep the same name across versions, so /latest/download/ always
// points at the newest one.
const latest = `${githubUrl}/releases/latest`
const platformLinks = {
  web: { href: '#install' },
  androidtv: { href: `${latest}/download/plys-tv.apk`, download: true, docs: `${githubUrl}/blob/master/apps/android-tv/README.md` },
  firetv: { href: `${latest}/download/plys-fire.apk`, download: true, docs: `${githubUrl}/blob/master/apps/fire/README.md` },
  // Experimental, and missing from a release when its build fails: no direct download.
  vega: { href: `${githubUrl}/releases`, docs: `${githubUrl}/blob/master/apps/vega/README.md` },
  android: { href: `${latest}/download/plys-mobile.apk`, download: true, docs: `${githubUrl}/blob/master/apps/android/README.md` },
  ios: { href: `${githubUrl}/releases`, docs: `${githubUrl}/blob/master/apps/ios/README.md` },
}

// Screenshots of the web interface, in src/screenshots/<id>.webp (1600×1000). Their order and texts come from the
// `screenshots.items` of each language.
export const screenshotSize = { width: 1600, height: 1000 }

// Decorative poster wall of the hero: colours only, no artwork.
const posterHues = [212, 28, 268, 190, 340, 150, 230, 12, 200, 290, 45, 175, 250, 320, 95, 220, 5, 260]
const posters = posterHues.map((h, i) => `<span class="poster" style="--h:${h};--d:${(i % 6) * 0.35}s"></span>`).join('')

export function renderPage({ locale, t, version, compose, logo, allMessages }) {
  const v = { version }
  const path = localePath(locale)
  const alternates = locales
    .map((l) => `<link rel="alternate" hreflang="${l.hreflang}" href="${siteUrl}${localePath(l)}">`)
    .concat(`<link rel="alternate" hreflang="x-default" href="${siteUrl}/">`)
    .join('\n    ')
  const languageLinks = locales
    .map((l) => {
      const name = escapeHtml(allMessages[l.code].languageName)
      const current = l.code === locale.code ? ' aria-current="true"' : ''
      const short = l.code.slice(0, 2).toUpperCase()
      return `<a href="${localePath(l)}" hreflang="${l.hreflang}" lang="${l.hreflang}" data-lang="${l.code}" aria-label="${name}" title="${name}"${current}>${short}</a>`
    })
    .join('')

  const card = (it) => `
          <li class="card">
            <span class="card-icon">${icon(it.icon)}</span>
            <h3>${fmt(it.title, v)}</h3>
            <p>${fmt(it.text, v)}</p>
          </li>`

  const screenshot = (it, i) => `
          <li class="shot">
            <a class="shot-frame" href="/screenshots/${it.id}.webp" aria-label="${escapeHtml(`${it.title}: ${t.screenshots.open}`)}">
              <img src="/screenshots/${it.id}.webp?v=${version}" width="${screenshotSize.width}" height="${screenshotSize.height}" alt="${escapeHtml(it.text)}"${i === 0 ? '' : ' loading="lazy"'} decoding="async">
            </a>
            <h3>${fmt(it.title, v)}</h3>
            <p>${fmt(it.text, v)}</p>
          </li>`

  const platform = (it) => {
    const link = platformLinks[it.id]
    const cta = link.download
      ? `<a class="button button-small" href="${link.href}">${icon('download')}${fmt(it.cta, v)}</a>`
      : `<a class="button button-small button-ghost" href="${link.href}">${fmt(it.cta, v)}${icon('arrow')}</a>`
    const docs = link.docs ? `<a class="text-link" href="${link.docs}">${fmt(t.platforms.docs)}</a>` : ''
    return `
          <li class="card platform">
            <span class="card-icon">${icon(it.icon)}</span>
            <h3>${fmt(it.title, v)}</h3>
            <p>${fmt(it.text, v)}</p>
            <div class="platform-actions">${cta}${docs}</div>
          </li>`
  }

  // The root page sends a first-time visitor to their browser's language; choosing a language in the switcher is
  // remembered and stops that redirect.
  const redirect =
    locale.dir === ''
      ? `
    <script>
      try {
        if (!localStorage.getItem('plys-site-lang')) {
          var langs = navigator.languages || [navigator.language || '']
          for (var i = 0; i < langs.length; i++) {
            var l = String(langs[i]).toLowerCase()
            if (l.indexOf('en') === 0) break
            if (l.indexOf('fr') === 0) { location.replace('/fr/'); break }
            if (l.indexOf('pt') === 0) { location.replace('/pt-br/'); break }
          }
        }
      } catch (e) {}
    </script>`
      : ''

  return `<!doctype html>
<html lang="${locale.hreflang}">
  <head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>${fmt(t.meta.title)}</title>
    <meta name="description" content="${escapeHtml(t.meta.description)}">
    <meta name="theme-color" content="#10141b">
    <link rel="canonical" href="${siteUrl}${path}">
    ${alternates}
    <link rel="icon" href="/favicon.svg" type="image/svg+xml">
    <link rel="icon" href="/favicon.ico" sizes="any">
    <link rel="apple-touch-icon" href="/apple-touch-icon.png">
    <meta property="og:type" content="website">
    <meta property="og:site_name" content="Plys">
    <meta property="og:title" content="${escapeHtml(t.meta.title)}">
    <meta property="og:description" content="${escapeHtml(t.meta.description)}">
    <meta property="og:url" content="${siteUrl}${path}">
    <meta property="og:image" content="${siteUrl}/apple-touch-icon.png">
    <meta property="og:locale" content="${locale.hreflang.replace('-', '_')}">
    <link rel="stylesheet" href="/style.css?v=${version}">${redirect}
  </head>
  <body>
    <a class="skip" href="#main">${fmt(t.nav.skip)}</a>
    <header class="site-header">
      <div class="wrap header-inner">
        <a class="brand" href="${path}">${logo}<span>Plys</span></a>
        <nav class="nav" aria-label="${escapeHtml(t.nav.label)}">
          <a href="#screenshots">${fmt(t.nav.screenshots)}</a>
          <a href="#features">${fmt(t.nav.features)}</a>
          <a href="#platforms">${fmt(t.nav.platforms)}</a>
          <a href="#install">${fmt(t.nav.install)}</a>
        </nav>
        <div class="header-end">
          <div class="languages" role="group" aria-label="${escapeHtml(t.nav.language)}">${languageLinks}</div>
          <a class="icon-link" href="${githubUrl}" aria-label="GitHub">${githubMark}</a>
        </div>
      </div>
    </header>

    <main id="main">
      <section class="hero">
        <div class="poster-wall" aria-hidden="true">${posters}</div>
        <div class="wrap hero-inner">
          <p class="eyebrow">${fmt(t.hero.eyebrow, v)}</p>
          <h1>${fmt(t.hero.title, v)}</h1>
          <p class="lead">${fmt(t.hero.lead, v)}</p>
          <div class="actions">
            <a class="button" href="#install">${fmt(t.hero.install)}${icon('arrow')}</a>
            <a class="button button-ghost" href="${githubUrl}">${githubMark}${fmt(t.hero.github)}</a>
          </div>
          <p class="hero-note"><a href="${latest}">${fmt(t.hero.version, v)}</a> · ${fmt(t.hero.license)}</p>
        </div>
      </section>

      <section class="section section-alt" id="screenshots">
        <div class="wrap">
          <h2>${fmt(t.screenshots.title)}</h2>
          <p class="section-lead">${fmt(t.screenshots.lead)}</p>
          <ul class="shots">${t.screenshots.items.map(screenshot).join('')}
          </ul>
          <p class="shots-credit">${fmt(t.screenshots.credit)}</p>
          <dialog class="lightbox" id="lightbox">
            <button class="lightbox-close" type="button" aria-label="${escapeHtml(t.screenshots.close)}" title="${escapeHtml(t.screenshots.close)}">${icon('close')}</button>
            <img alt="" width="${screenshotSize.width}" height="${screenshotSize.height}">
          </dialog>
        </div>
      </section>

      <section class="section" id="why">
        <div class="wrap">
          <h2>${fmt(t.why.title)}</h2>
          <ul class="grid grid-4">${t.why.items.map(card).join('')}
          </ul>
        </div>
      </section>

      <section class="section section-alt" id="features">
        <div class="wrap">
          <h2>${fmt(t.features.title)}</h2>
          <p class="section-lead">${fmt(t.features.lead)}</p>
          <ul class="grid grid-3">${t.features.items.map(card).join('')}
          </ul>
        </div>
      </section>

      <section class="section" id="platforms">
        <div class="wrap">
          <h2>${fmt(t.platforms.title)}</h2>
          <p class="section-lead">${fmt(t.platforms.lead)}</p>
          <ul class="grid grid-3 platforms">${t.platforms.items.map(platform).join('')}
          </ul>
        </div>
      </section>

      <section class="section section-alt" id="install">
        <div class="wrap install">
          <div>
            <h2>${fmt(t.install.title)}</h2>
            <p class="section-lead">${fmt(t.install.lead)}</p>
            <ol class="steps">${t.install.steps.map((s) => `\n              <li>${fmt(s, v)}</li>`).join('')}
            </ol>
            <p><a class="text-link" href="${githubUrl}#installation">${fmt(t.install.more)}${icon('arrow')}</a></p>
          </div>
          <figure class="code">
            <figcaption>
              <span>compose.yaml</span>
              <button type="button" class="copy" data-copied="${escapeHtml(t.install.copied)}">${icon('copy')}<span>${fmt(t.install.copy)}</span></button>
            </figcaption>
            <pre><code>${escapeHtml(compose)}</code></pre>
          </figure>
        </div>
      </section>
    </main>

    <footer class="site-footer">
      <div class="wrap footer-inner">
        <div>
          <a class="brand" href="${path}">${logo}<span>Plys</span></a>
          <p>${fmt(t.footer.tagline)}</p>
        </div>
        <ul class="footer-links">
          <li><a href="${githubUrl}">${fmt(t.footer.source)}</a></li>
          <li><a href="${githubUrl}/releases">${fmt(t.footer.releases)}</a></li>
          <li><a href="${githubUrl}/issues">${fmt(t.footer.issues)}</a></li>
          <li><a href="${githubUrl}/blob/master/docs/development.md">${fmt(t.footer.contribute)}</a></li>
        </ul>
        <p class="footer-legal">${fmt(t.footer.license, v)} ${fmt(t.footer.tmdb)}</p>
      </div>
    </footer>

    <script>
      document.querySelectorAll('.languages a').forEach(function (a) {
        a.addEventListener('click', function () {
          try { localStorage.setItem('plys-site-lang', a.dataset.lang) } catch (e) {}
        })
      })
      // Screenshots open large in a dialog; without JavaScript (or with a modifier key) the link opens the image itself.
      var lightbox = document.getElementById('lightbox')
      if (lightbox && lightbox.showModal) {
        var large = lightbox.querySelector('img')
        // A click anywhere in the dialog (image, backdrop or close button) closes it, like Escape.
        lightbox.addEventListener('click', function () { lightbox.close() })
        lightbox.addEventListener('close', function () { large.removeAttribute('src') })
        document.querySelectorAll('.shot-frame').forEach(function (a) {
          a.addEventListener('click', function (e) {
            if (e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return
            e.preventDefault()
            var thumb = a.querySelector('img')
            large.src = thumb.currentSrc || thumb.src
            large.alt = thumb.alt
            lightbox.showModal()
          })
        })
      }
      document.querySelectorAll('.copy').forEach(function (button) {
        var label = button.querySelector('span')
        var text = label.textContent
        button.addEventListener('click', function () {
          var code = button.closest('.code').querySelector('pre').textContent
          navigator.clipboard.writeText(code).then(function () {
            label.textContent = button.dataset.copied
            setTimeout(function () { label.textContent = text }, 2000)
          })
        })
      })
    </script>
  </body>
</html>
`
}

function render404({ t, logo }) {
  return `<!doctype html>
<html lang="en">
  <head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>${fmt(t.notFound.title)}</title>
    <meta name="robots" content="noindex">
    <link rel="icon" href="/favicon.svg" type="image/svg+xml">
    <link rel="stylesheet" href="/style.css">
  </head>
  <body>
    <main class="not-found">
      <a class="brand" href="/">${logo}<span>Plys</span></a>
      <h1>${fmt(t.notFound.title)}</h1>
      <p><a class="button" href="/">${fmt(t.notFound.home)}</a></p>
    </main>
  </body>
</html>
`
}

function renderSitemap() {
  const alternates = locales
    .map((l) => `      <xhtml:link rel="alternate" hreflang="${l.hreflang}" href="${siteUrl}${localePath(l)}"/>`)
    .join('\n')
  const urls = locales
    .map((l) => `  <url>\n    <loc>${siteUrl}${localePath(l)}</loc>\n${alternates}\n  </url>`)
    .join('\n')
  return `<?xml version="1.0" encoding="UTF-8"?>
<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9" xmlns:xhtml="http://www.w3.org/1999/xhtml">
${urls}
</urlset>
`
}

export async function build({ outDir = join(here, 'dist'), version } = {}) {
  version ??= await readVersion()
  const compose = (await readFile(join(repo, 'docker/compose.minimal.yaml'), 'utf8')).trimEnd()
  // The app's favicon: the lys on its dark rounded tile, inlined in the header and the footer.
  const logo = (await readFile(join(repo, 'apps/web/public/favicon.svg'), 'utf8'))
    .replace(/<!--[\s\S]*?-->\s*/g, '')
    .replace('<svg ', '<svg class="logo" aria-hidden="true" ')
    .trim()
  const allMessages = Object.fromEntries(
    await Promise.all(locales.map(async (l) => [l.code, await loadMessages(l.code)])),
  )

  await rm(outDir, { recursive: true, force: true })
  await mkdir(outDir, { recursive: true })
  for (const locale of locales) {
    const dir = join(outDir, locale.dir)
    await mkdir(dir, { recursive: true })
    const html = renderPage({ locale, t: allMessages[locale.code], version, compose, logo, allMessages })
    await writeFile(join(dir, 'index.html'), html)
  }
  await writeFile(join(outDir, '404.html'), render404({ t: allMessages.en, logo }))
  await writeFile(join(outDir, 'sitemap.xml'), renderSitemap())
  await writeFile(join(outDir, 'robots.txt'), `User-agent: *\nAllow: /\nSitemap: ${siteUrl}/sitemap.xml\n`)
  // GitHub Pages custom domain.
  await writeFile(join(outDir, 'CNAME'), `${domain}\n`)
  await copyFile(join(here, 'src/style.css'), join(outDir, 'style.css'))
  await mkdir(join(outDir, 'screenshots'))
  for (const file of await readdir(join(here, 'src/screenshots'))) {
    if (file.endsWith('.webp')) await copyFile(join(here, 'src/screenshots', file), join(outDir, 'screenshots', file))
  }
  for (const asset of ['favicon.svg', 'favicon.ico', 'apple-touch-icon.png']) {
    await copyFile(join(repo, 'apps/web/public', asset), join(outDir, asset))
  }
  return { outDir, version }
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const i = process.argv.indexOf('--out')
  const { outDir, version } = await build(i > 0 ? { outDir: resolve(process.argv[i + 1]) } : {})
  console.log(`Built plys.app ${version} into ${outDir}`)
}
