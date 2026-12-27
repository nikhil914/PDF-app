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
// Chrome on a server has no voices, so two stand in for them. The online one must never be used.
await page.addInitScript(() => {
    const voices = [
        { voiceURI: 'far', name: 'Far away', lang: 'en-US', localService: false, default: true },
        { voiceURI: 'near', name: 'Close by', lang: 'en_GB', localService: true, default: false },
    ];
    window.spoken = [];
    window.SpeechSynthesisUtterance = class { constructor(text) { this.text = text; } };
    Object.defineProperty(window, 'speechSynthesis', { value: {
        getVoices: () => voices,
        cancel() { clearTimeout(this.timer); },
        resume() {},
        speak(utterance) {
            window.spoken.push([utterance.voice.voiceURI, utterance.text]);
            utterance.onboundary?.({ name: 'word', charIndex: 0 });
            this.timer = setTimeout(() => utterance.onend?.(), 1500);
        },
    } });
});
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

/** The page is one canvas. Its buttons are found through what it tells screen readers. */
async function press(name) {
    const wanted = ['button', 'checkbox', 'tab', 'menuitem'].map(role => page.getByRole(role, { name, exact: true }));
    const box = await wanted.reduce((all, next) => all.or(next)).first().boundingBox({ timeout: 15000 });
    await page.mouse.click(box.x + box.width / 2, box.y + box.height / 2);
    await page.waitForTimeout(700);
}

const shot = name => page.screenshot({ path: `${out}/web-${name}.png` });
const shown = () => page.locator('body').ariaSnapshot();
const title = text => page.waitForFunction(text => document.title === text, `${text} - PDF App`, { timeout: 60000 });

/** Runs one part of the check. A part that fails is reported, and the others still run. */
async function part(name, check) {
    try {
        await check();
        console.log(`Works: ${name}`);
    } catch (failure) {
        problems.push(`Fails: ${name}. ${failure.message}`);
        await shot(`failed-${name.replaceAll(' ', '-')}`);
        console.log(await shown());
    }
}

function expect(isTrue, problem) {
    if (!isTrue) throw new Error(problem);
}

/** Presses Ctrl+S and returns the file that is downloaded. */
async function save(name) {
    const [file] = await Promise.all([page.waitForEvent('download', { timeout: 30000 }), page.keyboard.press('Control+s')]);
    expect(file.suggestedFilename() === name, `saved as ${file.suggestedFilename()}`);
    return file.path();
}

/** What the comments panel lists. */
async function comments() {
    await press('Contents');
    await press('Comments');
    await page.waitForTimeout(500);
    const listed = await shown();
    await shot('comments');
    await press('Close');
    return listed;
}

async function draw(points) {
    await page.mouse.move(...points[0]);
    await page.mouse.down();
    for (const point of points.slice(1)) await page.mouse.move(...point, { steps: 5 });
    await page.mouse.up();
    await page.waitForTimeout(700);
}

const samples = 'core/pdf-engine/src/jvmTest/resources';
const original = readFileSync(`${samples}/sample.pdf`);
let marked;
try {
    await page.goto('http://localhost:8099/');
    await page.waitForTimeout(8000);
    await shot('start');
    await drop(`${samples}/sample.pdf`, 'sample.pdf');
    await title('sample.pdf');
    await page.waitForTimeout(5000);
    await shot('open');

    await part('reading aloud', async () => {
        await press('Read aloud');
        await page.waitForTimeout(3500);
        await shot('aloud');
        await press('Pause');
        const spoken = await page.evaluate(() => window.spoken);
        console.log(JSON.stringify(spoken));
        expect(spoken.length >= 2, 'it did not go on to the next sentence');
        expect(spoken.every(([voice]) => voice === 'near'), 'an online voice was used');
        await press('Stop reading');
        expect(!(await shown()).includes('Stop reading'), 'the controls are still there');
    });
    await part('marking up', async () => {
        await press('Mark up');
        await press('Pen');
        await draw([[700, 400], [760, 340], [820, 460], [900, 400]]);
        await press('Highlight');
        await draw([[312, 377], [400, 377], [510, 377]]);
        await press('Text');
        await draw([[650, 520], [900, 580]]);
        await page.keyboard.type('Paid on Friday');
        await shot('typing');
        await press('Add');
        await press('All tools');
        await press('Box');
        await draw([[650, 620], [900, 700]]);
        await shot('marked');
        await press('Undo: Add rectangle');
        await shot('undone');
    });
    await part('saving', async () => {
        marked = await save('sample.pdf');
        const saved = readFileSync(marked);
        expect(saved.subarray(0, original.length).equals(original), 'what was in the file has changed');
        for (const kind of ['/Ink', '/Highlight', '/FreeText']) expect(saved.includes(kind), `${kind} is not in the file`);
        expect(!saved.includes('/Square'), 'the undone rectangle is in the file');
    });
    await part('opening the saved file', async () => {
        await drop(marked, 'marked.pdf');
        await title('marked.pdf');
        await page.waitForTimeout(3000);
        await shot('reopened');
        const listed = await comments();
        for (const label of ['Drawing', '“The quick brown fox', 'Paid on Friday']) expect(listed.includes(label), `${label} is not listed`);
        await press('Close marked.pdf');
    });
    await part('bringing back unsaved changes', async () => {
        await press('Pen');
        await draw([[650, 620], [900, 700]]);
        await page.waitForTimeout(3000);
        page.once('dialog', dialog => dialog.accept());
        await page.reload();
        await page.waitForTimeout(8000);
        await shot('restore');
        await press('Restore');
        await title('sample.pdf');
        await page.waitForTimeout(3000);
        await shot('restored');
        const saved = readFileSync(await save('sample.pdf'));
        expect(saved.toString('latin1').split('/Ink').length > readFileSync(marked).toString('latin1').split('/Ink').length, 'the last line is missing');
    });
    await part('writing to the chosen file', async () => {
        await page.evaluate(async data => {
            const folder = await navigator.storage.getDirectory();
            const file = await folder.getFileHandle('chosen.pdf', { create: true });
            const stream = await file.createWritable();
            await stream.write(Uint8Array.from(atob(data), letter => letter.charCodeAt(0)));
            await stream.close();
            window.showOpenFilePicker = async () => [file];
        }, original.toString('base64'));
        await page.keyboard.press('Control+o');
        await title('chosen.pdf');
        await page.waitForTimeout(3000);
        if (!(await shown()).includes('All tools')) await press('Mark up');
        await press('Pen');
        await draw([[650, 620], [900, 700]]);
        await page.keyboard.press('Control+s');
        await page.waitForTimeout(3000);
        const text = await page.evaluate(async () => {
            const folder = await navigator.storage.getDirectory();
            const bytes = new Uint8Array(await (await (await folder.getFileHandle('chosen.pdf')).getFile()).arrayBuffer());
            return new TextDecoder('latin1').decode(bytes);
        });
        expect(text.length > original.length && text.includes('/Ink'), 'the file on disk did not change');
    });
    await part('changing pages', async () => {
        await press('Pages');
        await page.waitForTimeout(3000);
        await press('Page 1');
        await press('Rotate right');
        await shot('pages');
        await press('Done');
        await page.waitForTimeout(3000);
        await shot('turned');
    });
    await part('opening with a password', async () => {
        await drop(`${samples}/encrypted.pdf`, 'locked.pdf');
        await page.waitForTimeout(3000);
        await page.keyboard.type('secret');
        await shot('password');
        await press('Open');
        await title('locked.pdf');
        await page.waitForTimeout(2000);
        await shot('unlocked');
    });
} finally {
    await browser.close();
    server.close();
}
if (elsewhere.length) problems.push(`The page asked other servers for: ${elsewhere.join(', ')}`);
if (problems.length) {
    console.error(problems.join('\n'));
    process.exit(1);
}
console.log('Opened, changed and saved PDFs in Chrome.');
