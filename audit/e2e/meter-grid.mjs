// Chạy trên app QA với SQL Server tạm. Fixture ghi dữ liệu, không chạy trên DB thật.
import { mkdir, readFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import { start, openAs, base, assert, tag, log } from './lib.mjs';
import { fixtureRoom, gotoMonth } from './lib2.mjs';

const s = await start();
const { api, page, goto, raw } = s;
const artifacts = new URL(`./artifacts/meter-grid-${tag}/`, import.meta.url);
await mkdir(artifacts, { recursive: true });
const screenshot = (p, name) => p.screenshot({ path: fileURLToPath(new URL(name, artifacts)), fullPage: true });
const monthKey = (date) => `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}`;
const excelType = 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet';
const propertyId = 1;

try {
  const oldPeriods = await api('GET', `/api/meter-periods?propertyId=${propertyId}`);
  const billings = await api('GET', `/api/billing/periods?propertyId=${propertyId}`);
  const months = [];
  const now = new Date();
  for (let i = 3; i < 36 && months.length < 2; i++) {
    const month = monthKey(new Date(now.getFullYear(), now.getMonth() + i, 1));
    if (oldPeriods.some((p) => p.startDate.slice(0, 7) <= month && p.endDate.slice(0, 7) >= month) ||
        billings.some((p) => p.monthYear === month)) months.length = 0;
    else months.push(month);
  }
  assert.equal(months.length, 2, 'Cần hai tháng trống liên tiếp');
  const [previousMonth, month] = months;
  const fixtures = [];
  for (let i = 1; i <= 4; i++) {
    const suffix = String(30 + i);
    const tenant = await api('POST', '/api/chi/tenants', {
      fullName: `Khách lưới ${i} ${tag}`, phoneNumber: `07${tag}${suffix}`,
      identityNumber: `0${tag}48${suffix}`, dob: '1995-01-01',
    });
    fixtures.push(await fixtureRoom(api, { label: `GRID${i}`, startMonth: previousMonth, tenant }));
  }
  const [a, b, c, d] = fixtures.map((f) => f.room);
  const periodFor = (m) => api('POST', '/api/meter-periods', {
    propertyId, periodName: `Lưới ${m} ${tag}`, startDate: `${m}-01`,
    endDate: `${m}-${new Date(Number(m.slice(0, 4)), Number(m.slice(5)), 0).getDate()}`,
  });
  const previous = await periodFor(previousMonth);
  const upperRoom = await api('POST', '/api/meter-readings', {
    periodId: previous.periodId, roomId: c.roomId, newElectric: 110, newWater: 11,
  });
  await api('POST', `/api/meter-readings/${upperRoom.readingId}/confirm`);
  const period = await periodFor(month);
  const path = `/api/meter-periods/${period.periodId}`;
  const readGrid = () => api('GET', `${path}/grid`);
  const initialGrid = await readGrid();
  for (const room of [a, b, c, d]) {
    const row = initialGrid.rows.find((x) => x.roomId === room.roomId);
    assert.equal(row.contractStatus, 'ACTIVE');
    assert.equal(row.readingId, null);
    assert.deepEqual([row.oldElectric, row.oldWater], room === c ? [110, 11] : [100, 10]);
  }
  const limit = await raw('POST', `${path}/readings/bulk`, {
    rows: Array.from({ length: 201 }, () => ({ roomId: a.roomId, newElectric: 110, newWater: 12 })),
  });
  assert.equal(limit.status(), 400);

  await goto('/meters');
  await gotoMonth(page, month);
  const grid = page.getByRole('region', { name: 'Nhập chỉ số điện nước dạng lưới' });
  const field = (room, utility) => grid.getByRole('textbox', { name: `${utility} mới phòng ${room.roomCode}`, exact: true });
  const row = (room) => grid.getByRole('row').filter({ hasText: room.roomCode });
  await field(a, 'Điện').waitFor();
  const first = initialGrid.rows.find((r) => !r.readingId);
  assert.equal(await page.evaluate(() => document.activeElement?.getAttribute('aria-label')), `Điện mới phòng ${first.roomCode}`);
  await grid.getByRole('searchbox').fill(tag);
  await field(a, 'Điện').fill('115');
  await field(a, 'Điện').press('Enter');
  await page.waitForFunction((label) => document.activeElement?.getAttribute('aria-label') === label, `Điện mới phòng ${b.roomCode}`, { timeout: 5000 });
  await field(b, 'Điện').fill('99');
  await row(b).getByText('Nhỏ hơn số cũ', { exact: true }).waitFor();
  assert.equal(await field(b, 'Điện').getAttribute('aria-invalid'), 'true');
  await field(b, 'Nước').fill('12');
  await field(a, 'Nước').fill('12');
  await grid.getByRole('button', { name: 'Lưu tất cả', exact: true }).click();
  await row(a).getByText(/Đã lưu/).waitFor();
  await row(b).getByText('Lỗi: Chỉ số điện mới (99) nhỏ hơn chỉ số cũ (100)', { exact: true }).waitFor();
  assert.equal(await field(b, 'Điện').inputValue(), '99');

  const saveUrl = `**${path}/readings/bulk`;
  await page.route(saveUrl, (route) => route.abort('internetdisconnected'));
  await field(b, 'Điện').fill('120');
  await grid.getByRole('button', { name: 'Lưu tất cả', exact: true }).click();
  await row(b).getByText(/Lỗi: Không kết nối được máy chủ/).waitFor();
  assert.equal(await field(b, 'Điện').inputValue(), '120');
  await page.unroute(saveUrl);
  await grid.getByRole('button', { name: 'Lưu tất cả', exact: true }).click();
  await row(b).getByText(/Đã lưu/).waitFor();

  await field(c, 'Điện').evaluate((el) => {
    el.focus();
    const clipboardData = new DataTransfer();
    clipboardData.setData('text/plain', '150\r\n113\r\n');
    el.dispatchEvent(new ClipboardEvent('paste', { bubbles: true, cancelable: true, clipboardData }));
  });
  assert.equal(await field(c, 'Điện').inputValue(), '150');
  assert.equal(await field(d, 'Điện').inputValue(), '113');
  await row(c).getByText('Điện tăng 300% so với kỳ trước', { exact: true }).waitFor();
  await field(d, 'Điện').fill('');
  await field(c, 'Nước').fill('12');
  await field(c, 'Nước').press('Enter');
  await row(c).getByText(/Đã lưu/).waitFor();
  const missing = grid.getByRole('checkbox', { name: 'Chỉ phòng chưa nhập' });
  await missing.check();
  await row(d).waitFor();
  assert.equal(await row(a).count(), 0);
  assert.equal(await grid.getByRole('row').count(), 2, 'Một dòng tiêu đề và một phòng chưa nhập');
  await missing.uncheck();
  const flagged = grid.getByRole('checkbox', { name: 'Chỉ dòng có cảnh báo' });
  await flagged.check();
  assert.equal(await grid.getByRole('row').count(), 2, 'Một dòng tiêu đề và một phòng có cảnh báo');
  await flagged.uncheck();

  await grid.getByRole('button', { name: 'Xác nhận tất cả', exact: true }).click();
  const confirm = page.getByRole('dialog', { name: 'Xác nhận chỉ số điện nước' });
  await confirm.getByText(/2 bản ghi đủ điều kiện/).waitFor();
  await confirm.getByText(period.periodName, { exact: false }).waitFor();
  await confirm.getByRole('button', { name: 'Xác nhận tất cả', exact: true }).click();
  await grid.getByText('Đã xác nhận 2 bản ghi.', { exact: true }).waitFor();
  await grid.getByText(`${c.roomCode} · Còn cảnh báo bất thường chưa xử lý`, { exact: true }).waitFor();

  const exportedRows = (await readGrid()).rows.filter((r) => fixtures.some((f) => f.room.roomId === r.roomId));
  assert.deepEqual(exportedRows.map((r) => [r.newElectric, r.usedElectric, r.newWater, r.usedWater, r.verified]), [
    [115, 15, 12, 2, true], [120, 20, 12, 2, true], [150, 40, 12, 1, false], [null, null, null, null, false],
  ]);
  const pendingDownload = page.waitForEvent('download');
  await grid.getByRole('button', { name: 'Xuất Excel', exact: true }).click();
  const download = await pendingDownload;
  assert.equal(download.suggestedFilename(), `chi-so-dien-nuoc-${period.periodName}.xlsx`);
  const file = await readFile(await download.path());
  const exportResponse = await raw('GET', `${path}/export?format=xlsx`);
  assert.equal(exportResponse.status(), 200);
  assert.ok(exportResponse.headers()['content-type'].startsWith(excelType));
  assert.ok(file.length > 1000);
  assert.equal(file.subarray(0, 2).toString(), 'PK');
  const xlsx = await import('xlsx').catch((e) => {
    if (e.code === 'ERR_MODULE_NOT_FOUND') return null;
    throw e;
  });
  if (xlsx) {
    const workbook = xlsx.read(file, { type: 'buffer' });
    const rows = xlsx.utils.sheet_to_json(workbook.Sheets[workbook.SheetNames[0]], { header: 1, defval: null });
    const rowA = rows.find((r) => r[0] === a.roomCode);
    const rowD = rows.find((r) => r[0] === d.roomCode);
    assert.deepEqual([rowA[3], rowA[4], rowA[5], rowA[8], rowA[9], rowA[10]], [100, 115, 15, 10, 12, 2]);
    assert.deepEqual(rowD.slice(3, 13).map((v) => v ?? ''), Array(10).fill(''));
  } else {
    log('Đã kiểm kiểu và kích thước XLSX cùng dữ liệu JSON của lưới; JUnit đọc lại các ô bằng Apache POI.');
  }
  await screenshot(page, 'desktop-1440.png');

  const billing = (await api('POST', '/api/billing/periods', { propertyId, monthYear: month })).period;
  await goto(`/billing/${billing.billingPeriodId}`);
  const missingIssue = page.getByRole('listitem').filter({ hasText: d.roomCode }).filter({ hasText: 'Thiếu chỉ số điện nước' });
  await missingIssue.waitFor();
  await page.getByRole('button', { name: 'Nhập chỉ số nhanh', exact: true }).click();
  const dialog = page.getByRole('dialog', { name: `Nhập chỉ số nhanh · ${period.periodName}` });
  await dialog.getByRole('textbox', { name: `Điện mới phòng ${d.roomCode}` }).fill('118');
  await dialog.getByRole('textbox', { name: `Nước mới phòng ${d.roomCode}` }).fill('13');
  await dialog.getByRole('button', { name: 'Lưu tất cả' }).click();
  await dialog.getByRole('row').filter({ hasText: d.roomCode }).getByText(/Đã lưu/).waitFor();
  await dialog.getByRole('button', { name: 'Đóng', exact: true }).click();
  await missingIssue.waitFor({ state: 'hidden' });

  const mobile = await openAs(s, await s.token(), { width: 390, height: 844 });
  await mobile.page.goto(`${base}/#/billing/${billing.billingPeriodId}`);
  await mobile.page.getByRole('button', { name: 'Nhập chỉ số nhanh', exact: true }).click();
  const mobileDialog = mobile.page.getByRole('dialog', { name: `Nhập chỉ số nhanh · ${period.periodName}` });
  const mobileInput = mobileDialog.getByRole('textbox', { name: `Điện mới phòng ${d.roomCode}` });
  await mobileInput.waitFor();
  const mobileHeight = (await mobileInput.boundingBox()).height;
  assert.ok(mobileHeight >= 44, `Ô nhập trên điện thoại cao ${mobileHeight}px`);
  const scroll = mobileDialog.getByRole('region', { name: 'Bảng chỉ số có thể cuộn ngang' });
  assert.ok(await scroll.evaluate((el) => el.scrollWidth > el.clientWidth));
  assert.ok(await mobile.page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
  await screenshot(mobile.page, 'mobile-390.png');
  await mobile.ctx.close();
  log('Lưới, lỗi từng dòng, mất mạng, xác nhận, Excel và hộp thoại Tính tiền OK', { month, periodId: period.periodId });
} finally {
  await s.browser.close();
}
