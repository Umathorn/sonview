// End-to-end check: fake phone page + real web client through the real server.
// Run: PORT=8091 node src/index.js & node e2e/e2e.mjs   (needs Playwright + Chrome)
import { chromium } from 'playwright';
const base = process.env.BASE ?? 'http://localhost:8091';
const browser = await chromium.launch({ channel: process.env.PW_CHANNEL ?? 'chrome', args: ['--use-fake-ui-for-media-stream'] });
const ctx = await browser.newContext({ viewport: { width: 1000, height: 800 } });
const phone = await ctx.newPage();
await phone.goto(`${base}/dev/phone.html`);
await phone.waitForFunction(() => /^\d{6}$/.test(document.getElementById('code').textContent));
const code = await phone.textContent('#code');

const pcPage = await ctx.newPage();
await pcPage.goto(base);
await pcPage.fill('#code', '999999');
await pcPage.click('#go');
await pcPage.waitForFunction(() => document.getElementById('status').textContent.includes('ไม่พบ'));
console.log('wrong code ->', await pcPage.textContent('#status'));

await pcPage.fill('#code', code);
await pcPage.click('#go');
await pcPage.waitForFunction(() => document.getElementById('video').videoWidth > 0, null, { timeout: 15000 });
console.log('video', await pcPage.evaluate(() => [video.videoWidth, video.videoHeight]));

await pcPage.waitForTimeout(500);
const box = await pcPage.locator('#video').boundingBox();
await pcPage.mouse.click(box.x + box.width * 0.25, box.y + box.height * 0.75);
await pcPage.mouse.move(box.x + box.width / 2, box.y + box.height * 0.8);
await pcPage.mouse.down();
await pcPage.mouse.move(box.x + box.width / 2, box.y + box.height * 0.2, { steps: 5 });
await pcPage.mouse.up();
await pcPage.click('[data-key=home]');
await pcPage.keyboard.type('hi');
await phone.waitForFunction(() => window.inputs.length >= 5);
const inputs = await phone.evaluate(() => window.inputs);
console.log('inputs', JSON.stringify(inputs.slice(0, 3)), '+ text:', inputs.filter((m) => m.t === 'text').map((m) => m.s).join(''));
await pcPage.screenshot({ path: process.env.SHOT ?? '/tmp/sonview-e2e.png' });

const viewer = await phone.evaluate(() => window.lastViewer);
console.log('phone saw viewer', viewer.viewerName, viewer.viewerId.length === 36);

// Owner taps "Deny" on a second fake phone.
const phone2 = await ctx.newPage();
await phone2.goto(`${base}/dev/phone.html?deny`);
await phone2.waitForFunction(() => /^\d{6}$/.test(document.getElementById('code').textContent));
const pc2 = await ctx.newPage();
await pc2.goto(base);
await pc2.fill('#code', await phone2.textContent('#code'));
await pc2.click('#go');
await pc2.waitForFunction(() => document.getElementById('status').textContent.includes('ปฏิเสธ'));
console.log('denied ->', await pc2.textContent('#status'));

await phone.close();
await pcPage.waitForFunction(() => document.getElementById('status').textContent.includes('หยุด'));
console.log('phone left ->', await pcPage.textContent('#status'));
await browser.close();
console.log('E2E OK');
