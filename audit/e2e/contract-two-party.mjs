// Chạy trên app dùng MBH_P123_TMP. BASE_URL=http://127.0.0.1:18084 node audit/e2e/contract-two-party.mjs
import { mkdir } from 'node:fs/promises';
import { start, assert, tag, log, base } from './lib.mjs';

const s = await start();
const { page, api, goto } = s;
const shots = process.env.SCREENSHOT_DIR ?? `audit/e2e/artifacts/contract-two-party-${tag}`;
const dialog = (p = page) => p.locator('dialog[open]').last();
const click = (scope, name) => scope.getByRole('button', { name, exact: true }).click();
const sendConfirmation = page.getByRole('dialog', { name: 'Gửi hợp đồng cho khách', exact: true, includeHidden: true });
const screenshot = (p, name, mask = []) => p.screenshot({ path: `${shots}/${name}.png`, fullPage: true, mask });
const response = (p, suffix, method = 'POST') => p.waitForResponse((r) =>
  new URL(r.url()).pathname.endsWith(suffix) && r.request().method() === method);
const contract = async (id) => (await api('GET', `/api/contracts/${id}`)).contract;
const localDay = (offset) => {
  const d = new Date();
  d.setDate(d.getDate() + offset);
  return [d.getFullYear(), String(d.getMonth() + 1).padStart(2, '0'), String(d.getDate()).padStart(2, '0')].join('-');
};

async function drawAndSign(p, suffix, confirm = false) {
  const pad = dialog(p);
  const screenTab = pad.getByRole('tab', { name: 'Ký trên màn hình', exact: true });
  if (await screenTab.count()) await screenTab.click();
  const canvas = pad.locator('canvas');
  await canvas.scrollIntoViewIfNeeded();
  const box = await canvas.boundingBox();
  assert.ok(box, 'Hiện khung ký trên màn hình');
  await p.mouse.move(box.x + 24, box.y + 30);
  await p.mouse.down();
  await p.mouse.move(box.x + 80, box.y + 58, { steps: 8 });
  await p.mouse.move(box.x + 125, box.y + 35, { steps: 8 });
  await p.mouse.up();
  const saved = response(p, suffix);
  await click(pad, 'Lưu chữ ký');
  if (confirm) await click(dialog(p), 'Đồng ý ký');
  const signed = await saved;
  assert.equal(signed.status(), 200, `Lưu chữ ký qua ${suffix}`);
  await canvas.waitFor({ state: 'hidden' });
  return (await signed.json()).data;
}

async function fixture(propertyId, floorId, stage, phoneSuffix) {
  const room = await api('POST', '/api/chi/rooms', {
    propertyId, floorId, roomCode: `E2E-2B-${stage}-${tag}`, areaSqm: 20, maxOccupants: 2,
    baseRentPrice: 3000000, depositAmount: 3000000, initialElectricMeter: 100, initialWaterMeter: 10,
  });
  await api('POST', `/api/chi/furnishings/apply-standard/${room.roomId}`);
  const tenant = await api('POST', '/api/chi/tenants', {
    fullName: `E2E Khách ${stage} ${tag}`, phoneNumber: `09${tag}${phoneSuffix}`,
    identityNumber: `0${tag}90${phoneSuffix}`, dob: '1995-01-01',
  });
  return { room, tenant };
}

try {
  await mkdir(shots, { recursive: true });
  // Dữ liệu mẫu phục vụ định nghĩa hợp đồng đầy đủ trên DB tạm.
  const property = await api('GET', '/api/chi/properties/default');
  await api('PUT', `/api/chi/properties/${property.propertyId}`, {
    propertyName: property.propertyName, address: property.address, totalFloors: property.totalFloors,
    supportPhone: property.supportPhone, landlordName: 'Nguyễn Văn Chủ',
    landlordAddress: '12 Nguyễn Trãi, Quận 1', landlordIdentityNumber: '079123456789',
    landlordPhone: '0901000111', houseRules: 'Giữ yên tĩnh sau 22h.',
  });
  const tpl = await api('POST', '/api/chi/contract-templates', {
    templateName: `Mẫu hợp đồng hai bên ${tag}`, termsContent: 'Bên thuê sử dụng phòng đúng mục đích và thanh toán đúng hạn.',
    isDefault: false,
  });
  const { room: roomA, tenant: tenantA } = await fixture(property.propertyId, 1, 'A', '81');
  const { room: roomB, tenant: tenantB } = await fixture(property.propertyId, 1, 'B', '82');

  // A. Nhận khách tại quầy, phục hồi từ nháp sau lỗi thiếu điều khoản.
  await goto(`/checkin?tenant=${tenantA.tenantId}`);
  const roomSearch = page.getByRole('searchbox', { name: 'Tìm phòng' });
  await roomSearch.fill(roomA.roomCode);
  await page.getByRole('option', { name: new RegExp(roomA.roomCode) }).click();
  await screenshot(page, 'a1-chon-khach-va-phong');
  await click(page, 'Chọn và tiếp tục');
  await page.getByLabel('Điều khoản điện', { exact: true }).fill('3.500 đồng/kWh theo công tơ');
  await page.getByLabel('Điều khoản nước', { exact: true }).fill('15.000 đồng/m³ theo công tơ');
  await page.getByLabel('Mẫu hợp đồng', { exact: true }).selectOption(String(tpl.templateId));
  await screenshot(page, 'a2-lap-hop-dong');
  const creation = response(page, '/api/contracts');
  await click(page, 'Lập hợp đồng và tiếp tục');
  const cA = (await (await creation).json()).data;
  const [conflict] = await Promise.all([
    response(page, `/api/contracts/${cA.contractId}/submit`),
    click(sendConfirmation, 'Gửi hợp đồng'),
  ]);
  assert.equal(conflict.status(), 409);
  await sendConfirmation.getByRole('alert').getByText((await conflict.json()).message, { exact: true }).waitFor();
  await click(sendConfirmation, 'Hủy bỏ');
  await sendConfirmation.waitFor({ state: 'detached' });
  await page.getByRole('button', { name: 'Sửa điều khoản', exact: true }).waitFor();
  assert.equal(await page.getByRole('button', { name: 'Lập hợp đồng và tiếp tục', exact: true }).count(), 0);
  assert.equal((await contract(cA.contractId)).status, 'DRAFT');
  assert.equal((await api('GET', `/api/chi/rooms/${roomA.roomId}`)).status, 'VACANT');
  assert.ok((await api('GET', '/api/contracts/occupied-room-ids')).includes(roomA.roomId));

  await goto(`/contracts?new=${roomA.roomId}`);
  await dialog().getByRole('searchbox', { name: 'Tìm phòng' }).fill(roomA.roomCode);
  await dialog().getByText('Không tìm thấy kết quả', { exact: true }).waitFor();
  await click(dialog(), 'Hủy');
  await goto(`/checkin?contract=${cA.contractId}`);
  assert.ok(await page.getByRole('button', { name: 'Bàn giao phòng', exact: true }).isDisabled());
  await click(page, 'Sửa điều khoản');
  await dialog().getByLabel('Phương thức thanh toán', { exact: true }).selectOption('BOTH');
  await click(dialog(), 'Lưu');
  await page.getByText('Đã lưu điều khoản', { exact: true }).waitFor();
  await click(page, 'Gửi khách');
  await click(sendConfirmation, 'Gửi hợp đồng');
  const account = page.getByRole('dialog', { name: 'Đã cấp tài khoản', exact: true });
  const tempA = account.locator('dd').last();
  assert.ok(await tempA.innerText());
  await screenshot(page, 'a3-mat-khau-tam', [account.locator('.dlg-body')]);
  await click(account, 'Xong');
  await click(page, 'Ký tại quầy');
  assert.equal((await drawAndSign(page, `/api/contracts/${cA.contractId}/sign-in-person`)).status, 'PENDING_LANDLORD_SIGN');
  await page.reload();
  await page.getByText('Chờ chủ trọ ký', { exact: true }).waitFor();
  assert.ok(await page.getByRole('button', { name: 'Bàn giao phòng', exact: true }).isDisabled());
  await screenshot(page, 'a4-cho-chu-tro-ky');
  await click(page, 'Chủ trọ ký');
  assert.equal((await drawAndSign(page, `/api/contracts/${cA.contractId}/landlord-sign`)).status, 'ACTIVE');
  assert.equal((await api('GET', `/api/chi/rooms/${roomA.roomId}`)).status, 'RENTED');
  await page.reload();
  await page.getByRole('heading', { name: /^3\. Bàn giao phòng/ }).waitFor();
  await screenshot(page, 'a5-ban-giao');
  const items = page.getByRole('checkbox', { name: /có và nguyên vẹn/ });
  await items.first().waitFor();
  for (const item of await items.all()) await item.check();
  await click(page, 'Lưu biên bản và tiếp tục');
  await click(page, 'Ghi nhận thu cọc');
  await click(page, 'Tiếp tục đến tài khoản');
  await page.getByText(/Khách đăng nhập bằng số điện thoại/).waitFor();
  await screenshot(page, 'a6-tai-khoan');
  await click(page, 'Hoàn tất nhận phòng');
  await page.getByRole('heading', { name: 'Đã nhận phòng xong' }).waitFor();
  log('A. Nhận khách tại quầy và tiếp tục hồ sơ đã lưu');

  // B. Từ xa, gửi từ chi tiết hợp đồng và dùng mật khẩu tạm qua màn đăng nhập.
  const cB = await api('POST', '/api/contracts', {
    roomId: roomB.roomId, tenantId: tenantB.tenantId, templateId: tpl.templateId,
    startDate: localDay(0), endDate: localDay(365), paymentMethod: 'BOTH',
  });
  const path = `/api/contracts/${cB.contractId}`;
  await api('PUT', `${path}/utility-terms`, { electricTerms: 'Điện theo công tơ', waterTerms: 'Nước theo công tơ' });
  await goto(`/contracts?open=${cB.contractId}`);
  await click(dialog(), 'Gửi khách');
  await click(sendConfirmation, 'Gửi hợp đồng');
  const remoteAccount = page.getByRole('dialog', { name: 'Đã cấp tài khoản cho khách', exact: true });
  const password = await remoteAccount.locator('dd').innerText();
  assert.ok(password);
  await click(remoteAccount, 'Xong');
  await dialog().getByText('Chờ khách ký', { exact: true }).waitFor();
  await screenshot(page, 'b1-da-gui');

  const tenantContext = await s.browser.newContext({ viewport: { width: 420, height: 900 } });
  const customer = await tenantContext.newPage();
  const showMine = async () => {
    if (customer.url().endsWith('/me/contracts')) await customer.reload();
    else await customer.goto(`${base}/#/me/contracts`);
    await customer.getByText(cB.contractCode, { exact: true }).waitFor();
  };
  await customer.goto(`${base}/#/login`);
  await customer.getByLabel('Email hoặc số điện thoại', { exact: true }).fill(tenantB.phoneNumber);
  await customer.getByLabel('Mật khẩu', { exact: true }).fill(password);
  await click(customer, 'Đăng nhập');
  await dialog(customer).getByLabel('Mật khẩu tạm hiện tại', { exact: true }).fill(password);
  await dialog(customer).getByLabel('Mật khẩu mới', { exact: true }).fill(`Qa#${tag}2Ben`);
  await click(dialog(customer), 'Đổi mật khẩu');
  await customer.getByText('Đã đổi mật khẩu', { exact: true }).waitFor();
  await showMine();
  const card = customer.locator('section.panel').filter({ has: customer.getByText(cB.contractCode, { exact: true }) });
  await click(card, 'Yêu cầu sửa');
  await dialog(customer).getByLabel('Điều khoản muốn sửa', { exact: true }).fill('Giá thuê');
  await dialog(customer).getByLabel('Lý do', { exact: true }).fill('Đã thống nhất giảm còn 2.800.000 đồng');
  await click(dialog(customer), 'Gửi yêu cầu');
  await card.getByText('Đang chờ chủ trọ sửa theo yêu cầu của bạn', { exact: true }).waitFor();
  await screenshot(customer, 'b2-yeu-cau-sua');

  await page.reload();
  await dialog().getByText('Đã thống nhất giảm còn 2.800.000 đồng', { exact: true }).waitFor();
  await click(dialog(), 'Sửa theo yêu cầu');
  await dialog().getByLabel('Giá thuê (₫)', { exact: true }).fill('2800000');
  await dialog().getByLabel('Lý do sửa hợp đồng', { exact: true }).fill('Đã thống nhất với khách');
  await click(dialog(), 'Lưu');
  await dialog().getByText('Chờ khách ký', { exact: true }).waitFor();
  assert.equal((await contract(cB.contractId)).version, 2);
  await showMine();
  await click(card, 'Phiên bản');
  for (const no of [1, 2]) await dialog(customer).locator('summary').filter({ hasText: `Phiên bản ${no} ·` }).click();
  await dialog(customer).getByText(/Lý do sửa: Đã thống nhất với khách/).waitFor();
  await screenshot(customer, 'b3-hai-phien-ban');
  await dialog(customer).getByRole('button', { name: 'Đóng', exact: true }).last().click();
  await click(card, 'Ký hợp đồng');
  assert.equal((await drawAndSign(customer, `/api/me/contracts/${cB.contractId}/sign`, true)).status, 'PENDING_LANDLORD_SIGN');
  await card.getByText('Bạn đã ký, đang chờ chủ trọ ký', { exact: true }).waitFor();
  await screenshot(customer, 'b4-khach-da-ky');
  await page.reload();
  await click(dialog(), 'Chủ trọ ký');
  assert.equal((await drawAndSign(page, `${path}/landlord-sign`)).status, 'ACTIVE');
  await showMine();
  await card.getByText('Đang hiệu lực', { exact: true }).waitFor();
  assert.equal(await card.getByRole('button', { name: 'Ký hợp đồng', exact: true }).count(), 0);
  assert.equal((await api('GET', `/api/chi/rooms/${roomB.roomId}`)).status, 'RENTED');
  await screenshot(customer, 'b5-hop-dong-hieu-luc');

  // Phụ lục gia hạn chỉ cập nhật thời hạn khi đã ký đủ, lịch sử hợp đồng giữ đúng hai chữ ký.
  await click(dialog(), 'Gia hạn');
  const end = localDay(500);
  await dialog().getByLabel('Ngày hết hạn mới', { exact: true }).fill(end);
  await click(dialog(), 'Tạo phụ lục');
  await dialog().getByText('Chờ khách ký phụ lục', { exact: true }).waitFor();
  await click(card, 'Phụ lục');
  await click(dialog(customer), 'Ký phụ lục');
  assert.equal((await drawAndSign(customer, `/api/me/contracts/${cB.contractId}/addenda/1/sign`, true)).status,
    'PENDING_LANDLORD_SIGN');
  assert.equal((await contract(cB.contractId)).endDate, cB.endDate);
  await page.reload();
  await click(dialog().locator('.panel-body').filter({ hasText: 'Phụ lục 1 · Gia hạn' }), 'Chủ trọ ký');
  assert.equal((await drawAndSign(page, `${path}/addenda/1/landlord-sign`)).status, 'SIGNED');
  assert.equal((await contract(cB.contractId)).endDate, end);
  const versions = await api('GET', `${path}/versions`);
  assert.deepEqual(versions.map((v) => [v.versionNo, v.signatures.map((sig) => sig.party)]), [[2, ['TENANT', 'LANDLORD']], [1, []]]);
  await dialog().getByText('Đã ký', { exact: true }).waitFor();
  await screenshot(page, 'b6-phu-luc-da-ky');
  log('B. Yêu cầu sửa, ký bản 2 từ xa và hoàn tất phụ lục');
} finally {
  await s.browser.close();
}
