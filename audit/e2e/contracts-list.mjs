// Chạy trên app dùng SQL Server MBH_P123_TMP, cổng 18084.
import { mkdir } from 'node:fs/promises';
import { assert, base, log, openAs, start, tag, tenantToken } from './lib.mjs';

const s = await start();
const { api, page, raw } = s;
const marker = `E2E-CLS-${tag}`;
const shots = process.env.SCREENSHOT_DIR ?? `audit/e2e/artifacts/contracts-list-${tag}`;
const groups = {
  active: 'ACTIVE,EXPIRING_SOON',
  pending: 'PENDING_TENANT_SIGN,PENDING_LANDLORD_SIGN,CHANGE_REQUESTED',
  closed: 'EXPIRED,TERMINATED,CANCELLED',
};
const occupying = [...groups.active.split(','), ...groups.pending.split(','), 'DRAFT', 'EXPIRED'];
const today = new Date();

function day(offset) {
  const d = new Date(today);
  d.setDate(d.getDate() + offset);
  return [d.getFullYear(), String(d.getMonth() + 1).padStart(2, '0'), String(d.getDate()).padStart(2, '0')].join('-');
}

async function property(label) {
  const p = await api('POST', '/api/chi/properties', {
    propertyName: `${marker} ${label}`, address: 'Địa chỉ kiểm thử', totalFloors: 1,
    landlordName: 'Nguyễn Văn Chủ', landlordIdentityNumber: '079123456789', landlordPhone: '0901000111',
    landlordAddress: 'Địa chỉ bên cho thuê', houseRules: 'Giữ yên tĩnh sau 22h.',
  });
  const f = await api('POST', '/api/chi/floors', { propertyId: p.propertyId, floorNumber: 1, floorName: 'Tầng 1' });
  return { propertyId: p.propertyId, floorId: f.floorId };
}

async function fixture({ propertyId, floorId }, index, templateId) {
  const suffix = String(index).padStart(2, '0');
  const roomCode = `${marker}-${suffix}`;
  const rent = 1500000 + (index % 7) * 175000;
  const endingDays = [12, 31, 30, 60, 91, 12, 12, 0, -1, 60, 61, 90, 365, 366];
  const intendedStatus = new Map([
    [0, 'ACTIVE'], [1, 'PENDING_TENANT_SIGN'], [2, 'ACTIVE'], [3, 'PENDING_LANDLORD_SIGN'],
    [4, 'ACTIVE'], [5, 'CANCELLED'], [6, 'TERMINATED'], [9, 'PENDING_TENANT_SIGN'], [10, 'CHANGE_REQUESTED'],
  ]).get(index) ?? 'DRAFT';
  const paymentMethod = ['CASH', 'TRANSFER', 'BOTH'][index % 3];
  const room = await api('POST', '/api/chi/rooms', {
    propertyId, floorId, roomCode, areaSqm: 20, maxOccupants: 2, baseRentPrice: rent, depositAmount: 0,
  });
  const tenant = await api('POST', '/api/chi/tenants', {
    fullName: `Khách thử ${marker} ${suffix}`, phoneNumber: `09${tag}${suffix}`,
    identityNumber: `0${tag}005${suffix}`, dob: '1995-01-01',
  });
  const contract = await api('POST', '/api/contracts', {
    roomId: room.roomId, tenantId: tenant.tenantId, templateId, paymentMethod,
    startDate: day(-55 + index % 7 * 5), endDate: day(endingDays[index % endingDays.length]),
    monthlyRentPrice: rent, depositAmount: 0, paymentCycleMonths: 1, paymentDueDay: 5,
  });
  assert.equal(contract.status, 'DRAFT', `Trạng thái khi lập ${roomCode}`);
  const path = `/api/contracts/${contract.contractId}`;
  if (intendedStatus === 'CANCELLED') {
    await api('POST', `${path}/cancel`, { reason: 'Hủy bản nháp dùng cho kiểm thử danh sách' });
  } else if (intendedStatus !== 'DRAFT') {
    await api('POST', `/api/chi/furnishings/apply-standard/${room.roomId}`);
    await api('PUT', `${path}/utility-terms`, { electricTerms: 'Điện theo công tơ', waterTerms: 'Nước theo công tơ' });
    await api('POST', `${path}/submit`);
    if (intendedStatus === 'CHANGE_REQUESTED') {
      const token = await tenantToken(s, tenant.tenantId);
      const response = await raw('POST', `/api/me/contracts/${contract.contractId}/change-request`, {
        clauseText: 'Ngày thanh toán', reason: 'Đề nghị đổi ngày thanh toán theo thỏa thuận.',
      }, token);
      assert.equal(response.status(), 200, 'Tạo yêu cầu sửa cho hợp đồng đối chiếu');
    } else if (intendedStatus !== 'PENDING_TENANT_SIGN') {
      await api.sign(`${path}/sign-in-person`);
    }
    if (intendedStatus === 'ACTIVE' || intendedStatus === 'TERMINATED') await api.sign(`${path}/landlord-sign`);
    if (intendedStatus === 'TERMINATED') {
      await api('POST', `${path}/terminate`, { reason: 'Hai bên thỏa thuận kết thúc hợp đồng thử', confirmRoomCode: roomCode });
    }
  }
  const state = (await api('GET', path)).contract;
  assert.equal(state.status, intendedStatus, `Trạng thái fixture ${roomCode}`);
  return { ...state, status: intendedStatus, roomCode, monthlyRentPrice: rent, paymentMethod };
}

const inStatuses = (rows, statuses) => rows.filter((r) => statuses.split(',').includes(r.status));
const inWindow = (rows, days) => rows.filter((r) => occupying.includes(r.status) && r.endDate >= day(0) && r.endDate <= day(days));
const sortFields = { createdAt: 'createdAt', startDate: 'startDate', endDate: 'endDate', roomCode: 'roomCode', rent: 'monthlyRentPrice' };

function ordered(rows, sort = 'createdAt', dir = 'desc') {
  const key = sortFields[sort];
  return [...rows].sort((a, b) => {
    if (a[key] === b[key]) return b.contractId - a.contractId;
    return (a[key] < b[key] ? -1 : 1) * (dir === 'asc' ? 1 : -1);
  });
}

const codes = (rows) => rows.map((r) => r.contractCode);
const endpoint = (filters) => `/api/contracts?${new URLSearchParams(filters)}`;
const listRequest = (url) => url.pathname === '/api/contracts';

async function assertApi(filters, expected, label) {
  const result = await api('GET', endpoint({ keyword: marker, ...filters }));
  const pg = Number(filters.page ?? 0);
  const size = Math.min(Number(filters.size ?? 20), 100);
  const expectedPage = ordered(expected, filters.sort, filters.dir).slice(pg * size, (pg + 1) * size);
  assert.equal(result.page, pg, `${label}: chỉ số trang`);
  assert.equal(result.size, size, `${label}: số dòng tối đa`);
  assert.equal(result.totalElements, expected.length, `${label}: tổng số hợp đồng`);
  assert.equal(result.totalPages, Math.ceil(expected.length / size), `${label}: tổng số trang`);
  assert.deepEqual(codes(result.items), codes(expectedPage), `${label}: đúng hợp đồng và thứ tự`);
  for (const [i, row] of result.items.entries()) {
    assert.equal(row.version, expectedPage[i].version, `${label}: số phiên bản ${row.contractCode}`);
    assert.deepEqual(row.signatures, expectedPage[i].signatures, `${label}: chữ ký ${row.contractCode}`);
    assert.deepEqual(row.openChangeRequest, expectedPage[i].openChangeRequest, `${label}: yêu cầu sửa ${row.contractCode}`);
  }
  return result;
}

async function assertRows(p, expected, label) {
  const from = expected.totalElements ? expected.page * expected.size + 1 : 0;
  const to = expected.page * expected.size + expected.items.length;
  const range = `Hiển thị ${from}–${to} / ${expected.totalElements}`;
  const expectedCodes = codes(expected.items);
  const rows = '.contract-list-results tbody tr';
  // Đợi đúng thế hệ dữ liệu, kể cả khi hai bộ lọc có cùng số lượng kết quả.
  await p.waitForFunction(({ range, rows, expectedCodes }) => {
    const summary = document.querySelector('.pager-range')?.textContent;
    const found = [...document.querySelectorAll(`${rows} .cell-main`)].map((cell) => cell.textContent);
    return summary === range && JSON.stringify(found) === JSON.stringify(expectedCodes);
  }, { range, rows, expectedCodes });
  assert.equal(await p.locator(rows).count(), expected.items.length, `${label}: số dòng`);
  assert.deepEqual(await p.locator(`${rows} .cell-main`).allTextContents(), expectedCodes, `${label}: mã và thứ tự`);
  const navigation = p.getByRole('navigation', { name: 'Phân trang' });
  assert.equal(await navigation.locator('.pager-range').innerText(), range, `${label}: tóm tắt`);
  assert.equal(await navigation.locator('[aria-current="page"]').innerText(), String(expected.page + 1), `${label}: trang đang chọn`);
}

try {
  await mkdir(shots, { recursive: true });
  const main = await property('Khu kiểm thử');
  const other = await property('Khu đối chứng');
  const template = await api('POST', '/api/chi/contract-templates', {
    templateName: `Mẫu danh sách ${tag}`, termsContent: 'Hai bên thanh toán đúng hạn và tuân thủ nội quy khu trọ.', isDefault: false,
  });
  const fixtures = [];
  for (let i = 0; i < 28; i++) fixtures.push(await fixture(main, i, template.templateId));
  const foreign = await fixture(other, 99, template.templateId);
  const scope = { propertyId: main.propertyId };
  const first = await assertApi(scope, fixtures, 'Trang đầu ở khu đang chọn');
  const second = await assertApi({ ...scope, page: 1 }, fixtures, 'Trang hai ở khu đang chọn');
  assert.equal(first.items.length, 20);
  assert.equal(second.items.length, 8);
  assert.equal(first.items.some((a) => second.items.some((b) => a.contractId === b.contractId)), false);
  await assertApi({ propertyId: other.propertyId }, [foreign], 'Khu đối chứng');
  await assertApi({ size: 999 }, [...fixtures, foreign], 'Bỏ propertyId và chặn size ở 100');
  await assertApi({ status: 'DRAFT' }, inStatuses([...fixtures, foreign], 'DRAFT'), 'Tương thích trạng thái đơn');
  for (const status of Object.values(groups)) {
    await assertApi({ ...scope, status }, inStatuses(fixtures, status), `Nhóm trạng thái ${status}`);
  }
  for (const days of [1, 30, 60, 90, 365]) {
    await assertApi({ ...scope, endingWithinDays: days }, inWindow(fixtures, days), `Khoảng sắp hết hạn ${days} ngày`);
  }
  const expiringActive = inWindow(inStatuses(fixtures, groups.active), 30);
  await assertApi({ ...scope, status: groups.active, endingWithinDays: 30 }, expiringActive, 'Giao của trạng thái và hạn');
  await assertApi({ ...scope, keyword: fixtures[10].roomCode.toLowerCase() }, [fixtures[10]], 'Tìm mã phòng khác hoa thường');
  await assertApi({ ...scope, keyword: fixtures[11].contractCode }, [fixtures[11]], 'Tìm mã hợp đồng');
  const named = await assertApi({ ...scope, keyword: `KHÁCH THỬ ${marker} 12` }, [fixtures[12]], 'Tìm tên người thuê');
  assert.equal(named.items.length, 1);

  const startRange = { startFrom: day(-50), startTo: day(-40) };
  const endRange = { endFrom: day(12), endTo: day(31) };
  const rentRange = { rentMin: 1675000, rentMax: 2025000 };
  const started = fixtures.filter((r) => r.startDate >= startRange.startFrom && r.startDate <= startRange.startTo);
  const ended = fixtures.filter((r) => r.endDate >= endRange.endFrom && r.endDate <= endRange.endTo);
  const priced = fixtures.filter((r) => r.monthlyRentPrice >= rentRange.rentMin && r.monthlyRentPrice <= rentRange.rentMax);
  await assertApi({ ...scope, ...startRange }, started, 'Khoảng ngày bắt đầu');
  await assertApi({ ...scope, ...endRange }, ended, 'Khoảng ngày kết thúc');
  await assertApi({ ...scope, ...rentRange }, priced, 'Khoảng giá thuê');
  for (const [method, stored] of [['CASH', 'CASH'], ['BANK_TRANSFER', 'TRANSFER'], ['BOTH', 'BOTH']]) {
    await assertApi({ ...scope, paymentMethod: method }, fixtures.filter((r) => r.paymentMethod === stored), `Phương thức ${method}`);
  }
  for (const sort of Object.keys(sortFields)) {
    for (const dir of ['asc', 'desc']) await assertApi({ ...scope, sort, dir, size: 50 }, fixtures, `Sắp xếp ${sort} ${dir}`);
  }
  for (const filters of [
    { status: 'ACTIVE,SOMETHING' }, { endingWithinDays: 0 }, { endingWithinDays: 366 },
    { startFrom: '2026-02-30' }, { endTo: '31/12/2026' }, { sort: 'propertyId' }, { dir: 'sideways' },
    { rentMin: 100, rentMax: 10 }, { paymentMethod: 'QR_CODE' },
  ]) {
    const response = await raw('GET', endpoint(filters));
    assert.equal(response.status(), 400, JSON.stringify(filters));
    assert.match((await response.json()).message, /[ạảáệếỉộứưịầỗ]/u, 'Thông báo tiếng Việt có dấu');
  }
  log('API SQL Server: phân trang, khu trọ, các bộ lọc, sắp xếp và lỗi 400');

  await page.evaluate((propertyId) => localStorage.setItem('stayly.property', String(propertyId)), main.propertyId);
  const taggedHash = `/contracts?${new URLSearchParams({ keyword: marker })}`;
  await s.goto(`${taggedHash}&size=50`);
  await page.reload();
  await assertRows(page, await assertApi({ ...scope, size: 50 }, fixtures, 'API cho size 50'), 'Size 50');
  const pager = page.getByRole('navigation', { name: 'Phân trang' });
  const sizeSelect = pager.getByLabel('Số dòng mỗi trang');
  const nav = (name) => pager.getByRole('button', { name, exact: true });
  const search = page.getByRole('searchbox', { name: 'Tìm hợp đồng', exact: true });
  const statusSelect = page.getByLabel('Trạng thái hợp đồng', { exact: true });
  const endingSelect = page.getByLabel('Sắp hết hạn', { exact: true });
  const orderSelect = page.getByLabel('Sắp xếp', { exact: true });
  const extra = page.locator('.contract-filter-options');
  const rangeField = (name) => extra.getByLabel(name, { exact: true });
  const reset = page.locator('.contract-filters').getByRole('button', { name: 'Xóa lọc', exact: true });
  const hash = () => new URLSearchParams(new URL(page.url()).hash.split('?')[1]);
  const check = async (filters, expected, label) => assertRows(page, await assertApi({ ...scope, ...filters }, expected, label), label);

  await sizeSelect.selectOption('100');
  await check({ size: 100 }, fixtures, 'Đổi thành 100 dòng');
  await sizeSelect.selectOption('20');
  await assertRows(page, first, 'Đổi thành 20 dòng');
  assert.equal(await nav('Trang trước').isDisabled(), true);
  await nav('Trang sau').click();
  await assertRows(page, second, 'Sang trang hai');
  assert.equal(hash().get('page'), '2');
  await nav('Trang trước').click();
  await assertRows(page, first, 'Về trang trước');
  await nav('Trang cuối').click();
  await assertRows(page, second, 'Nhảy cuối');
  assert.equal(await nav('Trang sau').isDisabled(), true);
  await nav('Trang đầu').click();
  await assertRows(page, first, 'Nhảy đầu');
  await nav('Trang 2').click();
  await assertRows(page, second, 'Chọn số trang');

  for (const [name, value] of Object.entries(groups)) {
    await statusSelect.selectOption(value);
    await check({ status: value }, inStatuses(fixtures, value), `Lọc nhóm ${name}`);
    assert.equal(hash().get('page'), null, 'Đổi bộ lọc trở về trang đầu');
  }
  await statusSelect.selectOption('');
  for (const days of [30, 60, 90]) {
    await endingSelect.selectOption(String(days));
    await check({ endingWithinDays: days }, inWindow(fixtures, days), `Lọc hết hạn trong ${days} ngày`);
  }
  await endingSelect.selectOption('');
  await extra.locator('summary').click();
  await rangeField('Ngày bắt đầu từ').fill(startRange.startFrom);
  await rangeField('Ngày bắt đầu đến').fill(startRange.startTo);
  await check(startRange, started, 'Lọc ngày bắt đầu');
  await rangeField('Ngày kết thúc từ').fill(endRange.endFrom);
  await rangeField('Ngày kết thúc đến').fill(endRange.endTo);
  await check({ ...startRange, ...endRange }, started.filter((r) => ended.includes(r)), 'Kết hợp hai khoảng ngày');
  await rangeField('Ngày bắt đầu từ').fill('');
  await rangeField('Ngày bắt đầu đến').fill('');
  await check(endRange, ended, 'Lọc riêng ngày kết thúc');
  await rangeField('Ngày kết thúc từ').fill('');
  await rangeField('Ngày kết thúc đến').fill('');
  await rangeField('Giá thuê (₫) từ').fill(String(rentRange.rentMin));
  await rangeField('Giá thuê (₫) đến').fill(String(rentRange.rentMax));
  await rangeField('Giá thuê (₫) đến').press('Tab');
  await check(rentRange, priced, 'Lọc giá thuê');
  assert.match(await page.locator('.contract-filter-summary').innerText(), /Giá thuê/u);
  await page.reload();
  await check(rentRange, priced, 'Giữ khoảng giá khi tải lại');
  assert.equal(await rangeField('Giá thuê (₫) từ').inputValue(), String(rentRange.rentMin));
  assert.equal(await rangeField('Giá thuê (₫) đến').inputValue(), String(rentRange.rentMax));

  await reset.click();
  await assertRows(page, first, 'Xóa lọc trên thanh công cụ');
  assert.equal(new URL(page.url()).hash, '#/contracts');
  assert.equal(await search.inputValue(), '');
  assert.equal(await rangeField('Giá thuê (₫) đến').inputValue(), '');
  const keyword = fixtures[10].roomCode.toLowerCase();
  await search.fill(keyword);
  await check({ keyword }, [fixtures[10]], 'Tìm đúng một phòng');
  const unmatched = `${marker}-KHONGCO`;
  await search.fill(unmatched);
  await check({ keyword: unmatched }, [], 'Không có kết quả');
  const results = page.locator('.contract-list-results');
  assert.match(await results.locator('.empty p').innerText(), new RegExp(unmatched));
  await results.getByRole('button', { name: 'Xóa lọc', exact: true }).click();
  await assertRows(page, first, 'Xóa lọc từ trạng thái rỗng');

  await search.fill(marker);
  await page.waitForURL((url) => new URLSearchParams(url.hash.split('?')[1]).get('keyword') === marker);
  await assertRows(page, first, 'Tìm theo tiền tố fixture');
  for (const sort of ['endDate', 'startDate', 'roomCode', 'rent']) {
    await nav('Trang sau').click();
    await nav('Trang 2').and(pager.locator('[aria-current="page"]')).waitFor();
    await orderSelect.selectOption(`${sort}:asc`);
    await check({ sort, dir: 'asc' }, fixtures, `Sắp xếp ${sort} trên toàn bộ danh sách`);
    assert.equal(hash().get('page'), null, 'Đổi sắp xếp trở về trang đầu');
  }
  await nav('Trang sau').click();
  const sortedSecond = await assertApi({ ...scope, sort: 'rent', dir: 'asc', page: 1 }, fixtures, 'API đối chiếu trang sau khi sắp xếp');
  await assertRows(page, sortedSecond, 'Trang hai theo giá');
  await page.reload();
  await assertRows(page, sortedSecond, 'Giữ bộ lọc và trang sau tải lại');
  assert.equal(await search.inputValue(), marker);
  assert.equal(await orderSelect.inputValue(), 'rent:asc');
  await page.goBack();
  await check({ sort: 'rent', dir: 'asc' }, fixtures, 'Quay lại giữ bộ lọc và trang trước đó');

  let unavailable = true;
  const failRoute = async (route) => {
    if (!unavailable) return route.continue();
    await route.fulfill({ status: 503, json: { success: false, message: 'Danh sách tạm thời chưa sẵn sàng' } });
  };
  await page.route(listRequest, failRoute);
  await page.reload();
  const retry = results.getByRole('button', { name: 'Thử lại', exact: true });
  await retry.waitFor();
  assert.match(await results.locator('.empty p').innerText(), /Không tải được danh sách hợp đồng/u);
  assert.equal(await results.locator('tbody tr').count(), 0);
  unavailable = false;
  await retry.click();
  await check({ sort: 'rent', dir: 'asc' }, fixtures, 'Thử lại khôi phục danh sách theo bộ lọc');
  await page.unroute(listRequest, failRoute);

  let release;
  const delayed = new Promise((resolve) => { release = resolve; });
  let requestSeen;
  const seen = new Promise((resolve) => { requestSeen = resolve; });
  const oldKeyword = fixtures[8].roomCode;
  const raceRoute = async (route) => {
    if (new URL(route.request().url()).searchParams.get('keyword') !== oldKeyword) return route.continue();
    requestSeen();
    await delayed;
    await route.continue();
  };
  await page.route(listRequest, raceRoute);
  try {
    const startedOld = page.waitForRequest((req) => new URL(req.url()).searchParams.get('keyword') === oldKeyword);
    await search.fill(oldKeyword);
    await startedOld;
    await seen;
    await results.getByText('Đang tải hợp đồng…', { exact: true }).waitFor();
    await search.fill(keyword);
    await check({ keyword, sort: 'rent', dir: 'asc' }, [fixtures[10]], 'Lượt tải mới xong trước');
    const oldResponse = page.waitForResponse((res) => new URL(res.url()).searchParams.get('keyword') === oldKeyword);
    release();
    await (await oldResponse).finished();
    await page.waitForLoadState('networkidle');
    await check({ keyword, sort: 'rent', dir: 'asc' }, [fixtures[10]], 'Lượt tải cũ không ghi đè');
  } finally {
    release();
    await page.unroute(listRequest, raceRoute);
  }

  await s.goto(taggedHash);
  await assertRows(page, first, 'Ảnh desktop');
  await page.screenshot({ path: `${shots}/desktop-1440.png`, fullPage: true });

  const mobile = await openAs(s, await s.token(), { width: 390, height: 844 });
  try {
    await mobile.ctx.addInitScript((propertyId) => localStorage.setItem('stayly.property', String(propertyId)), main.propertyId);
    await mobile.page.goto(`${base}/#${taggedHash}`);
    await assertRows(mobile.page, first, 'Ảnh điện thoại');
    const mobileExtra = mobile.page.locator('.contract-filter-options');
    assert.equal(await mobileExtra.evaluate((details) => details.open), false, 'Mặc định thu gọn trên điện thoại');
    await mobile.page.screenshot({ path: `${shots}/mobile-390.png`, fullPage: true });
    await mobileExtra.locator('summary').click();
    assert.ok(await mobileExtra.getByLabel('Ngày bắt đầu từ', { exact: true }).isVisible());
    await mobile.page.getByRole('button', { name: 'Trang sau', exact: true }).click();
    await assertRows(mobile.page, second, 'Chuyển trang trên điện thoại');
  } finally {
    await mobile.ctx.close();
  }
  log(`Giao diện danh sách hợp đồng và ảnh desktop/điện thoại: ${shots}`);
} finally {
  await s.browser.close();
}
