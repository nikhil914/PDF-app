// Serves the built page, drops PDFs on it in Chrome and takes screenshots.
// Usage: node check-web.mjs <folder with playwright-core>
import { createServer } from 'node:http';
import { createRequire } from 'node:module';
import { mkdirSync, readFileSync } from 'node:fs';
import { extname, join, normalize } from 'node:path';

const { chromium } = createRequire(join(process.argv[2], 'index.js'))('playwright-core');
const root = 'webApp/build/dist/wasmJs/productionExecutable';
const out = 'build/check';
const types = { '.html': 'text/html', '.js': 'text/javascript', '.wasm': 'application/wasm', '.png': 'image/png' };
mkdirSync(out, { recursive: true });

const server = createServer((request, response) => {
    const path = normalize(new URL(request.url, 'http://localhost').pathname);
    try {
        const body = readFileSync(join(root, path === '/' ? 'index.html' : path));
        response.writeHead(200, { 'content-type': types[extname(path)] ?? 'text/html' }).end(body);
    } catch {
        response.writeHead(404).end();
    }
}).listen(8099);

const browser = await chromium.launch({ channel: 'chrome' });
const page = await browser.newPage({ viewport: { width: 1200, height: 860 } });
const problems = [];
const elsewhere = [];
page.on('pageerror', error => problems.push(error.message));
page.on('console', message => { if (message.type() === 'error') problems.push(message.text()); });
page.on('request', request => { if (!/^(http:\/\/localhost:8099|data:|blob:)/.test(request.url())) elsewhere.push(request.url()); });

async function drop(file, name) {
    await page.evaluate(({ data, name }) => {
        const bytes = Uint8Array.from(atob(data), letter => letter.charCodeAt(0));
        const files = new DataTransfer();
        files.items.add(new File([bytes], name, { type: 'application/pdf' }));
        document.dispatchEvent(new DragEvent('drop', { dataTransfer: files, bubbles: true, cancelable: true }));
    }, { data: readFileSync(file).toString('base64'), name });
}

const samples = 'core/pdf-engine/src/jvmTest/resources';
try {
    await page.goto('http://localhost:8099/');
    await page.waitForTimeout(8000);
    await page.screenshot({ path: `${out}/web-start.png` });
    await drop(`${samples}/sample.pdf`, 'sample.pdf');
    await page.waitForFunction(() => document.title === 'sample.pdf - PDF App', null, { timeout: 60000 });
    await page.waitForTimeout(6000);
    await page.screenshot({ path: `${out}/web-open.png` });
    await drop(`${samples}/encrypted.pdf`, 'locked.pdf');
    await page.waitForTimeout(4000);
    await page.screenshot({ path: `${out}/web-password.png` });
} finally {
    await browser.close();
    server.close();
}
if (elsewhere.length) problems.push(`The page asked other servers for: ${elsewhere.join(', ')}`);
if (problems.length) {
    console.error(problems.join('\n'));
    process.exit(1);
}
console.log('Opened a PDF in Chrome.');
