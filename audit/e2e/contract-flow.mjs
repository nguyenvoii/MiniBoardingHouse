// E2E thật UC40-UC47, UC49, UC51: mẫu hợp đồng, lập hợp đồng (wizard), điều khoản, PDF, ký, tra cứu, đổi người đứng tên, chấm dứt.
// UC48 ký đủ phụ lục gia hạn được kiểm tra trong contract-two-party.mjs.
import { start, assert, tag, log, base, tenantToken, openAs } from './lib.mjs';

const s = await start();
const { page, api, goto, status } = s;
const toast = (t) => page.getByText(t).first().waitFor();
const response = (p, path) => p.waitForResponse((r) => new URL(r.url()).pathname === path && r.request().method() === 'POST');
const sendConfirmation = page.getByRole('dialog', { name: 'Gửi hợp đồng cho khách', exact: true, includeHidden: true });

// ---------- UC40 mẫu hợp đồng
const tplName = `Mẫu E2E ${tag}`;
await goto('/contracts');
await page.getByRole('button', { name: 'Mẫu hợp đồng', exact: true }).click();
let dlg = page.getByRole('dialog').last();
await dlg.getByRole('button', { name: 'Thêm mẫu' }).click();
let ed = page.getByRole('dialog').last();
await ed.getByRole('button', { name: 'Lưu mẫu' }).click();
await ed.getByText('Nhập tên mẫu và nội dung điều khoản.').waitFor();
await ed.getByLabel('Tên mẫu').fill(tplName);
await ed.getByLabel('Nội dung điều khoản').fill('Điều 1: Bên B thuê phòng đúng mục đích ở.\nĐiều 2: Thanh toán đúng hạn.');
await ed.getByRole('button', { name: 'Lưu mẫu' }).click();
await toast('Đã lưu mẫu hợp đồng');
const tpl = (await api('GET', '/api/chi/contract-templates')).find((t) => t.templateName === tplName);
assert.ok(tpl, 'mẫu có trong DB');
await page.getByRole('row').filter({ hasText: tplName }).getByRole('button', { name: 'Sửa mẫu' }).click();
ed = page.getByRole('dialog').last();
await ed.getByLabel('Tên mẫu').fill(`${tplName} (sửa)`);
await ed.getByRole('button', { name: 'Lưu mẫu' }).click();
await page.getByRole('row').filter({ hasText: `${tplName} (sửa)` }).first().waitFor();
log('UC40 thêm/sửa mẫu OK');
await page.getByRole('dialog').last().getByRole('button', { name: 'Đóng', exact: true }).last().click();

// ---------- UC41/42 lập hợp đồng qua wizard Nhận khách: chọn mẫu, thời hạn, giá, cọc, chu kỳ, hạn trả
const room = await api('POST', '/api/chi/rooms', { propertyId: 1, floorId: 1, roomCode: `E2E-CT-${tag}`, areaSqm: 22, maxOccupants: 2, baseRentPrice: 2500000, depositAmount: 2500000, initialElectricMeter: 100, initialWaterMeter: 10 });
const ph = `09${tag}41`;
const t1 = await api('POST', '/api/chi/tenants', { fullName: `E2E Khách CT ${tag}`, phoneNumber: ph, identityNumber: `0${tag}4141`, dob: '1995-01-01', email: `e2e.ct.${tag}@example.test` });
const t2 = await api('POST', '/api/chi/tenants', { fullName: `E2E Khách CT2 ${tag}`, phoneNumber: `09${tag}42`, identityNumber: `0${tag}4242`, dob: '1996-01-01' });
const property = (await api('GET', '/api/chi/properties')).find((p) => p.propertyId === 1);
assert.ok(property, 'có khu trọ của phòng kiểm thử');
await api('PUT', '/api/chi/properties/1', {
  propertyName: property.propertyName, address: property.address, totalFloors: property.totalFloors,
  supportPhone: property.supportPhone, landlordName: 'Nguyễn Văn Chủ', landlordAddress: '12 Nguyễn Trãi, Quận 1',
  landlordIdentityNumber: '079123456789', landlordPhone: '0901000111', houseRules: 'Giữ yên tĩnh sau 22h.',
});
await api('POST', `/api/chi/furnishings/apply-standard/${room.roomId}`);
await goto(`/checkin?tenant=${t1.tenantId}&room=${room.roomId}`);
await page.getByLabel('Giá thuê (₫/tháng)').fill('2700000');
await page.getByLabel('Tiền cọc (₫)').fill('2700000');
await page.getByLabel('Thời hạn').selectOption('6');
await page.getByLabel('Hạn trả mỗi kỳ (ngày trong tháng)').fill('10');
await page.getByLabel('Phạt trễ hạn (₫/ngày)').fill('15000');
await page.getByLabel('Mẫu hợp đồng', { exact: true }).selectOption({ label: `${tplName} (sửa)` });
await page.getByLabel('Điều khoản điện', { exact: true }).fill('Điện theo công tơ riêng');
await page.getByLabel('Điều khoản nước', { exact: true }).fill('Nước theo công tơ riêng');
// Lưu nháp thiếu phương thức thanh toán, xác nhận gửi để kiểm lỗi, rồi sửa ở chi tiết hợp đồng.
const created = response(page, '/api/contracts');
await page.getByRole('button', { name: 'Lập hợp đồng và tiếp tục', exact: true }).click();
const creation = await created;
assert.equal(creation.status(), 200);
const { contractId } = (await creation.json()).data;
const [conflict] = await Promise.all([
  response(page, `/api/contracts/${contractId}/submit`),
  sendConfirmation.getByRole('button', { name: 'Gửi hợp đồng', exact: true }).click(),
]);
assert.equal(conflict.status(), 409);
const { message } = await conflict.json();
assert.match(message, /Phương thức thanh toán/);
await sendConfirmation.getByRole('alert').getByText(message, { exact: true }).waitFor();
await sendConfirmation.getByRole('button', { name: 'Hủy bỏ', exact: true }).click();
await sendConfirmation.waitFor({ state: 'detached' });
const { contract: c } = await api('GET', `/api/contracts/${contractId}`);
assert.ok(c, 'hợp đồng có trong DB');
assert.equal(c.status, 'DRAFT');
assert.equal((await api('GET', `/api/chi/rooms/${room.roomId}`)).status, 'VACANT');
assert.equal(c.monthlyRentPrice, 2700000);
assert.equal(c.depositAmount, 2700000);
assert.equal(c.paymentDueDay, 10);
assert.equal(c.lateFeePerDay, 15000);
assert.equal(c.templateId, tpl.templateId, 'hợp đồng gắn mẫu đã chọn');
const months = (new Date(c.endDate).getFullYear() - new Date(c.startDate).getFullYear()) * 12 + new Date(c.endDate).getMonth() - new Date(c.startDate).getMonth();
assert.ok(months === 6 || months === 5, `thời hạn 6 tháng (${c.startDate} -> ${c.endDate})`);
// Hợp đồng nháp đã giữ chỗ phòng, nên không được lập hợp đồng thứ hai.
assert.equal(await status(await s.token(), 'POST', '/api/contracts', { roomId: room.roomId, tenantId: t2.tenantId, startDate: c.startDate, endDate: c.endDate, monthlyRentPrice: 2700000, depositAmount: 0, paymentCycleMonths: 1, paymentDueDay: 5, lateFeePerDay: 0 }), 409, 'phòng đã có hợp đồng thì lập chồng bị từ chối');
log('UC41/42 lập hợp đồng + điều khoản giá OK');

// ---------- UC43/44/47 sửa điều khoản, lịch sử thay đổi
await goto(`/contracts?open=${c.contractId}`);
dlg = page.getByRole('dialog').last();
await dlg.getByRole('button', { name: 'Sửa điều khoản' }).click();
let te = page.getByRole('dialog').last();
await te.getByLabel('Hạn trả (ngày)').fill('40'); // ngoài 1-28
await te.getByRole('button', { name: 'Lưu', exact: true }).click();
assert.equal(await te.getByLabel('Hạn trả (ngày)').evaluate((e) => e.checkValidity()), false, 'ngày hạn ngoài 1-28 bị trình duyệt chặn, không gửi lên máy chủ');
await te.getByLabel('Hạn trả (ngày)').fill('12');
await te.getByLabel('Phương thức thanh toán', { exact: true }).selectOption('BOTH');
await te.getByLabel('Phạt trễ hạn (₫/ngày)').fill('20000');
await te.getByLabel('Điều kiện hoàn cọc').fill('Hoàn đủ nếu phòng nguyên vẹn');
await te.getByLabel('Dịch vụ chung').fill('Rác 30.000đ/tháng; giữ xe máy 100.000đ/tháng');
await te.getByRole('button', { name: 'Lưu', exact: true }).click();
await toast('Đã lưu điều khoản');
const c2 = await api('GET', `/api/contracts/${c.contractId}`);
const cc = c2.contract ?? c2;
assert.equal(cc.paymentDueDay, 12);
assert.equal(cc.lateFeePerDay, 20000);
assert.equal(cc.depositRefundConditions, 'Hoàn đủ nếu phòng nguyên vẹn');
assert.equal(cc.serviceTerms, 'Rác 30.000đ/tháng; giữ xe máy 100.000đ/tháng');
await goto(`/contracts?open=${c.contractId}`);
dlg = page.getByRole('dialog').last();
await dlg.getByText('Rác 30.000đ/tháng').first().waitFor();
await dlg.getByText(/Đổi chu kỳ và hạn trả|Sửa điều khoản thanh toán|Sửa điều khoản điện nước/).first().waitFor(); // lịch sử thay đổi
log('UC43/44/47 điều khoản + lịch sử OK');

// ---------- UC45 PDF
const pdf = await s.raw('GET', `/api/contracts/${c.contractId}/pdf`);
assert.equal(pdf.status(), 200);
assert.match(pdf.headers()['content-type'] ?? '', /pdf/);
assert.ok((await pdf.body()).subarray(0, 4).toString() === '%PDF', 'tệp PDF hợp lệ');
const dl = page.waitForEvent('download');
await dlg.getByRole('button', { name: 'Tải PDF' }).click();
assert.match((await dl).suggestedFilename(), /\.pdf$/);
log('UC45 PDF OK');

// ---------- UC46 gửi hợp đồng + ký
const path = `/api/contracts/${c.contractId}`;
const submission = response(page, `${path}/submit`);
await dlg.getByRole('button', { name: 'Gửi khách' }).click();
await sendConfirmation.getByRole('button', { name: 'Gửi hợp đồng', exact: true }).click();
const submitted = await submission;
assert.equal(submitted.status(), 200);
assert.equal((await submitted.json()).data.contract.status, 'PENDING_TENANT_SIGN');
const account = page.getByRole('dialog', { name: 'Đã cấp tài khoản cho khách', exact: true });
assert.ok(await account.locator('dd').innerText(), 'có mật khẩu tạm khi gửi khách');
await account.getByRole('button', { name: 'Xong', exact: true }).click();
const tTok = await tenantToken(s, t1.tenantId);
const tu = await openAs(s, tTok, { width: 420, height: 900 });
await tu.page.goto(`${base}/#/me/contracts`); await tu.page.waitForLoadState('networkidle');
await tu.page.getByText(room.roomCode).first().waitFor();
await tu.page.getByRole('button', { name: 'Ký hợp đồng', exact: true }).click();
const pad = tu.page.locator('dialog[open]').last();
const canvas = pad.locator('canvas');
await canvas.scrollIntoViewIfNeeded();
const box = await canvas.boundingBox();
assert.ok(box, 'hiện khung ký hợp đồng');
await tu.page.mouse.move(box.x + 24, box.y + 30);
await tu.page.mouse.down();
await tu.page.mouse.move(box.x + 80, box.y + 58, { steps: 8 });
await tu.page.mouse.move(box.x + 125, box.y + 35, { steps: 8 });
await tu.page.mouse.up();
const signature = response(tu.page, `/api/me/contracts/${c.contractId}/sign`);
await pad.getByRole('button', { name: 'Lưu chữ ký', exact: true }).click();
await tu.page.getByRole('button', { name: 'Đồng ý ký', exact: true }).click();
const signed = await signature;
assert.equal(signed.status(), 200);
assert.equal((await signed.json()).data.status, 'PENDING_LANDLORD_SIGN');
await tu.page.getByText('Bạn đã ký, đang chờ chủ trọ ký', { exact: true }).waitFor();
assert.equal((await api.sign(`${path}/landlord-sign`)).status, 'ACTIVE');
assert.equal((await api('GET', `/api/chi/rooms/${room.roomId}`)).status, 'RENTED');
log('UC46 gửi hợp đồng và ký đủ hai bên OK');

// ---------- UC49 đổi người đứng tên, giá hợp đồng có hiệu lực đổi qua phụ lục
await page.reload();
assert.equal(await status(await s.token(), 'PUT', `/api/contracts/${c.contractId}/pricing`, { monthlyRentPrice: 2900000 }), 409);
dlg = page.getByRole('dialog', { name: `Hợp đồng ${c.contractCode}`, exact: true });
await dlg.getByRole('button', { name: 'Đổi giá', exact: true }).click();
const addendum = page.getByRole('dialog', { name: 'Phụ lục đổi giá', exact: true });
await addendum.getByRole('button', { name: 'Tạo phụ lục', exact: true }).waitFor();
await addendum.getByRole('button', { name: 'Hủy', exact: true }).click();
await dlg.getByRole('button', { name: 'Đổi người đứng tên' }).click();
const ct = page.getByRole('dialog', { name: 'Đổi người đứng tên hợp đồng', exact: true });
await ct.getByRole('searchbox', { name: 'Tìm người đứng tên mới' }).fill(t2.phoneNumber);
await ct.getByRole('option', { name: new RegExp(t2.phoneNumber) }).click();
await ct.getByRole('button', { name: 'Đổi người đứng tên' }).click();
await toast('Đã đổi người đứng tên');
const after = await api('GET', `/api/contracts/${c.contractId}`);
const a = after.contract ?? after;
assert.equal(a.tenantId, t2.tenantId);
assert.equal(a.monthlyRentPrice, c.monthlyRentPrice);
log('UC49 đổi người đứng tên, giá hợp đồng được giữ nguyên');

// ---------- UC51 chấm dứt hợp đồng (lỗi: gõ sai mã phòng)
await page.evaluate(() => document.querySelectorAll('dialog[open]').forEach((d) => d.close()));
await goto('/contracts'); await goto(`/contracts?open=${c.contractId}`);
dlg = page.getByRole('dialog').last();
await dlg.getByText(/Chấm dứt hợp đồng sớm \(hiếm/).click();
await dlg.getByRole('button', { name: 'Chấm dứt hợp đồng sớm', exact: true }).click();
const td = page.getByRole('dialog').last();
await td.getByRole('button', { name: 'Chấm dứt hợp đồng', exact: true }).waitFor();
assert.equal(await td.getByRole('button', { name: 'Chấm dứt hợp đồng', exact: true }).isDisabled(), true, 'chưa xác nhận thì nút bị khóa');
await td.getByPlaceholder(/Ví dụ: Hai bên/).fill('Hai bên thỏa thuận hủy trước khi vào ở');
await td.getByLabel('Gõ lại mã phòng để xác nhận').fill('SAI-PHONG');
assert.equal(await td.getByRole('button', { name: 'Chấm dứt hợp đồng', exact: true }).isDisabled(), true, 'sai mã phòng thì nút bị khóa');
await td.getByLabel('Gõ lại mã phòng để xác nhận').fill(room.roomCode);
await td.getByRole('button', { name: 'Chấm dứt hợp đồng', exact: true }).click();
await toast('Đã chấm dứt hợp đồng, phòng đã trống');
const done = await api('GET', `/api/contracts/${c.contractId}`);
assert.equal((done.contract ?? done).status, 'TERMINATED');
assert.equal((await api('GET', `/api/chi/rooms/${room.roomId}`)).status, 'VACANT', 'phòng trống ngay sau khi chấm dứt (ContractEndService)');
log('UC51 chấm dứt OK');

// ---------- phân quyền
const reader = await s.staffToken('METER_READER');
for (const [m, u] of [['GET', '/api/contracts'], ['POST', '/api/contracts'], ['PUT', `/api/contracts/${c.contractId}/extend`], ['GET', `/api/contracts/${c.contractId}/pdf`], ['GET', '/api/chi/contract-templates']]) {
  assert.equal(await status(reader.token, m, u, m === 'GET' ? undefined : {}), 403, `METER_READER ${m} ${u} phải 403`);
}
assert.equal(await status(tTok, 'PUT', `/api/contracts/${c.contractId}/pricing`, { monthlyRentPrice: 1 }), 403, 'khách không sửa giá hợp đồng');
log('phân quyền hợp đồng OK');

console.log(JSON.stringify({ ok: true, contract: c.contractCode }));
await s.browser.close();
