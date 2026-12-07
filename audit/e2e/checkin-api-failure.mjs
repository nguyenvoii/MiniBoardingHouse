import path from 'node:path';
import { fileURLToPath } from 'node:url';

process.env.BASE_URL ??= 'http://localhost:18086';
const { start, assert } = await import('./lib.mjs');
const { fixtureRoom } = await import('./lib2.mjs');
const screenshot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), 'screens', 'checkin-api-failure.png');
const { browser, page, api, goto } = await start();

try {
  const { contract, room } = await fixtureRoom(api, { label: 'CHECKIN-503' });
  const { contractId } = contract;
  assert.equal((await api('GET', `/api/contracts/${contractId}`)).contract.status, 'ACTIVE');

  const calls = [];
  let failProgress = true;
  const intercept = (endpoint, message) => page.route((url) => url.pathname === endpoint, async (route) => {
    if (route.request().method() !== 'GET') return route.continue();
    calls.push(route.request().url());
    if (!failProgress) return route.continue();
    await route.fulfill({ status: 503, json: { success: false, message } });
  });
  const deposit = `/api/contracts/${contractId}/deposit`;
  const inspections = '/api/chi/checkin-inspections';
  await intercept(deposit, 'QA giả lập lỗi deposit');
  await intercept(inspections, 'QA giả lập lỗi biên bản');

  await goto(`/checkin?contract=${contractId}`);
  const progressError = page.getByRole('alert').filter({ hasText: 'Không thể kiểm tra tiến độ nhận phòng.' });
  await progressError.waitFor();
  await page.getByText(/^Tiền cọc\./).waitFor();
  await page.getByText(/^Biên bản bàn giao\./).waitFor();
  await page.getByText('Thu đủ cọc · Chưa xác minh', { exact: true }).waitFor();
  await page.getByText('Bàn giao phòng · Chưa xác minh', { exact: true }).waitFor();
  assert.deepEqual(calls.map((url) => new URL(url).pathname).sort(), [deposit, inspections].sort());
  assert.equal(await page.getByRole('button', { name: 'Tiếp tục đến tài khoản', exact: true }).count(), 0);
  await page.screenshot({ path: screenshot, fullPage: true });

  failProgress = false;
  await page.getByRole('button', { name: 'Tải lại tiến độ', exact: true }).click();
  await page.getByText(`Đã lưu biên bản bàn giao phòng ${room.roomCode}.`, { exact: true }).waitFor();
  await page.getByText('Thu đủ cọc · Đã xong', { exact: true }).waitFor();
  assert.equal(await page.getByRole('button', { name: 'Tiếp tục đến tài khoản', exact: true }).isEnabled(), true);
  await progressError.waitFor({ state: 'hidden' });
  console.log(JSON.stringify({ contractId, calls, progressErrorShown: true, recovered: true }, null, 2));
} finally {
  await browser.close();
}
