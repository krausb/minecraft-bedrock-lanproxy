import { readFile, writeFile } from 'node:fs/promises';
import { basename, dirname, extname, join, resolve, sep } from 'node:path';
import { fileURLToPath } from 'node:url';
import { parseArgs } from 'node:util';
import MarkdownIt from 'markdown-it';
import { chromium } from 'playwright-core';

const usage = 'Aufruf: node convert.mjs <datei.md> [--output datei.pdf] [--force]';
const origin = 'https://markdown.invalid';
const imageTypes = {
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.gif': 'image/gif',
  '.webp': 'image/webp',
  '.svg': 'image/svg+xml',
  '.avif': 'image/avif',
};

async function convert() {
  const { values, positionals } = parseArgs({
    allowPositionals: true,
    options: {
      output: { type: 'string', short: 'o' },
      force: { type: 'boolean' },
      help: { type: 'boolean', short: 'h' },
    },
  });
  if (values.help) {
    console.log(usage);
    return;
  }
  if (positionals.length !== 1 || !/^\.(md|markdown)$/i.test(extname(positionals[0]))) {
    throw new Error(usage);
  }

  const input = resolve(positionals[0]);
  const source = await readFile(input, 'utf8');
  const title = basename(input, extname(input));
  const output = resolve(values.output ?? join(dirname(input), title + '.pdf'));
  if (extname(output).toLowerCase() !== '.pdf') {
    throw new Error('Die Ausgabedatei braucht die Endung .pdf.');
  }

  const markdown = new MarkdownIt();
  const renderFence = markdown.renderer.rules.fence;
  markdown.renderer.rules.fence = (tokens, index, ...args) => {
    const token = tokens[index];
    if (token.info.trim() === 'mermaid') {
      return '<pre class="mermaid">' + markdown.utils.escapeHtml(token.content) + '</pre>\n';
    }
    return renderFence(tokens, index, ...args);
  };
  const css = await readFile(new URL('./print.css', import.meta.url), 'utf8');
  const html = '<!doctype html><html lang="de"><meta charset="utf-8"><title>' +
    markdown.utils.escapeHtml(title) + '</title><style>' + css + '</style><main>' +
    markdown.render(source) + '</main></html>';

  const browser = await chromium.launch({ channel: 'msedge', chromiumSandbox: true });
  let pdf;
  try {
    const page = await browser.newPage({ viewport: { width: 680, height: 1000 } });
    const root = dirname(input);
    await page.route('**/*', async (route) => {
      const url = new URL(route.request().url());
      if (url.href === origin + '/' && route.request().isNavigationRequest()) {
        await route.fulfill({ contentType: 'text/html; charset=utf-8', body: html });
        return;
      }
      if (url.origin === origin && route.request().resourceType() === 'image') {
        try {
          const asset = resolve(root, '.' + decodeURIComponent(url.pathname));
          const type = imageTypes[extname(asset).toLowerCase()];
          if (asset.startsWith(root.endsWith(sep) ? root : root + sep) && type) {
            await route.fulfill({ contentType: type, body: await readFile(asset) });
            return;
          }
        } catch {
          // Failed image loads are reported together below.
        }
      }
      await route.abort();
    });
    await page.goto(origin);
    if (await page.locator('pre.mermaid').count()) {
      const mermaidDist = dirname(fileURLToPath(import.meta.resolve('mermaid')));
      await page.addScriptTag({ path: join(mermaidDist, 'mermaid.js') });
      await page.evaluate(async () => {
        await document.fonts.ready;
        window.mermaid.initialize({ startOnLoad: false, securityLevel: 'strict', theme: 'neutral' });
        await window.mermaid.run({ querySelector: 'pre.mermaid' });
      });
    }
    const broken = await page.locator('img').evaluateAll((images) =>
      images.filter((img) => !img.complete || !img.naturalWidth)
        .map((img) => img.getAttribute('src')));
    if (broken.length) {
      throw new Error('Bilder konnten nicht geladen werden: ' + broken.join(', '));
    }
    pdf = await page.pdf({ preferCSSPageSize: true, printBackground: true });
  } finally {
    await browser.close();
  }
  try {
    await writeFile(output, pdf, { flag: values.force ? 'w' : 'wx' });
  } catch (error) {
    if (error.code === 'EEXIST') {
      throw new Error('Die PDF existiert bereits. Zum Überschreiben --force verwenden.');
    }
    throw error;
  }
  console.log(output);
}

convert().catch((error) => {
  console.error(error.message);
  process.exitCode = 1;
});
