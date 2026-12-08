// Khách lưu trú ngắn hạn (dưới 30 ngày) + CCCD bắt buộc + nhắc tạm trú tự ghi khi ký hợp đồng.
// BASE_URL=http://127.0.0.1:18084 node audit/e2e/short-stay.mjs   (app bật bảo mật + demo accounts, DB tạm MBH_P123_*)
import { mkdir } from 'node:fs/promises';
import { assert, fixtureInvoice, log, openAs, start, tag, tenantToken } from './lib.mjs';

const s = await start();
const { api, raw, page, goto, status } = s;
const shots = `audit/e2e/artifacts/short-stay-${tag}`;
await mkdir(shots, { recursive: true });
const shot = (p, name) => p.screenshot({ path: `${shots}/${name}.png`, fullPage: true });
const day = (n) => { const d = new Date(); d.setDate(d.getDate() + n); return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`; };
const guest = (n, extra = {}) => ({ fullName: `Bạn khách ${n} ${tag}`, identityNumber: `0791${tag}${String(n).padStart(2, '0')}`, phoneNumber: '0911222333', arrivalDate: day(0), departureDate: day(3), ...extra });

try {
  // ---- CCCD bắt buộc và đúng định dạng khi tạo khách
  const phone = `09${tag}71`;
  for (const bad of ['', 'GUEST-1', '12345', 'abc123456789', '1234567890123']) {
    const r = await raw('POST', '/api/chi/tenants', { fullName: `Khách CCCD ${tag}`, phoneNumber: phone, identityNumber: bad, dob: '1995-01-01' });
    assert.ok(r.status() === 400, `CCCD "${bad}" phải bị từ chối, nhận ${r.status()}`);
  }
  log('CCCD: rỗng, mã tạm, quá ngắn, có chữ, quá dài đều bị 400');

  // ---- dựng hợp đồng ACTIVE và tài khoản khách
  const fx = await fixtureInvoice(api, { label: 'LT', draftOnly: true });
  const contractId = fx.contract.contractId;
  const reminder = await api('GET', `/api/contracts/${contractId}/residence-reminder`);
  assert.ok(reminder.remindedOn, 'Khách ký hợp đồng thì tự ghi đã nhắc đăng ký tạm trú');
  log('nhắc tạm trú tự ghi lúc ký hợp đồng:', reminder.remindedOn);

  // ---- nhân viên ghi khách ghé
  const created = await api('POST', '/api/short-stays', { contractId, ...guest(1) });
  assert.equal(created.status, 'STAYING'); assert.equal(created.nights, 3); assert.equal(created.needsNotice, true);
  for (const [why, body, code] of [
    ['từ 30 ngày trở lên', guest(2, { departureDate: day(30) }), 400],
    ['29 đêm vẫn được', guest(3, { departureDate: day(29) }), 200],
    ['CCCD sai', guest(4, { identityNumber: 'GUEST-4' }), 400],
    ['ngày đi trước ngày đến', guest(5, { departureDate: day(-1) }), 400],
  ]) {
    const r = await raw('POST', '/api/short-stays', { contractId, ...body });
    assert.equal(r.status(), code, why);
  }
  assert.equal(await status((await s.staffToken('METER_READER')).token, 'POST', '/api/short-stays', { contractId, ...guest(6) }), 403, 'ghi số không ghi được khách ghé');
  log('nhân viên: ghi hợp lệ, chặn 30 ngày, CCCD sai, ngày sai, phân quyền');

  // ---- người thuê tự báo trên giao diện
  const tok = await tenantToken(s, fx.tenant.tenantId);
  const tenant = await openAs(s, tok, { width: 390, height: 844 });
  await tenant.page.goto(`${s.base ?? ''}${(await page.evaluate(() => location.origin))}/#/me/support`);
  await tenant.page.waitForLoadState('networkidle');
  await tenant.page.getByRole('button', { name: 'Báo bạn qua ở', exact: true }).click();
  const dlg = tenant.page.getByRole('dialog', { name: 'Ghi khách lưu trú ngắn hạn' });
  const mine = guest(7, { fullName: `Bạn của khách ${tag}` });
  await dlg.getByLabel('Họ tên khách').fill(mine.fullName);
  await dlg.getByLabel('Số CCCD của khách').fill(mine.identityNumber);
  await dlg.getByRole('button', { name: 'Lưu', exact: true }).click();
  await tenant.page.getByText(mine.fullName).first().waitFor();
  await tenant.page.getByText('Chờ chủ trọ thông báo').first().waitFor();
  await shot(tenant.page, '01-nguoi-thue-bao-ban');
  const mineApi = await (await s.raw('GET', '/api/me/short-stays', undefined, tok)).json();
  assert.equal((mineApi.data ?? mineApi).filter((g) => g.fullName === mine.fullName)[0].source, 'TENANT');
  assert.equal(await status(tok, 'POST', '/api/me/short-stays', { ...guest(8), departureDate: day(40) }), 400, 'người thuê cũng bị chặn từ 30 ngày');
  assert.equal(await status(tok, 'POST', '/api/short-stays', { contractId, ...guest(9) }), 403, 'người thuê không gọi endpoint nhân viên');
  log('người thuê tự báo bạn qua ở trên giao diện');

  // ---- nhân viên thấy và đánh dấu đã thông báo
  await goto('/short-stays'); await page.waitForLoadState('networkidle');
  const row = page.getByRole('row').filter({ hasText: mine.fullName });
  await row.waitFor();
  await row.getByText('Chưa thông báo', { exact: true }).waitFor();
  await row.getByText('tự báo', { exact: false }).waitFor();
  await shot(page, '02-nhan-vien-thay-khach');
  await row.getByRole('button', { name: 'Đã thông báo', exact: true }).click();
  const confirm = page.getByRole('dialog', { name: 'Đã thông báo lưu trú' });
  await confirm.getByRole('button', { name: 'Quay lại', exact: true }).click();
  await confirm.waitFor({ state: 'detached' });
  const before = (await (await s.raw('GET', `/api/short-stays?filter=ALL&size=100`)).json()).data.items.find((g) => g.fullName === mine.fullName);
  assert.equal(before.notifiedOn, null, 'Quay lại thì chưa ghi nhận');
  await row.getByRole('button', { name: 'Đã thông báo', exact: true }).click();
  await confirm.getByLabel('Ghi chú').fill('Đã báo công an phường qua cổng dịch vụ công');
  await confirm.getByRole('button', { name: 'Xác nhận đã thông báo', exact: true }).click();
  await confirm.waitFor({ state: 'detached' });
  const after = (await (await s.raw('GET', `/api/short-stays?filter=ALL&size=100`)).json()).data.items.find((g) => g.fullName === mine.fullName);
  assert.ok(after.notifiedOn && after.notifiedNote.includes('công an'), 'Đã ghi ngày và ghi chú thông báo');
  assert.equal(after.needsNotice, false);
  await shot(page, '03-da-thong-bao');
  log('nhân viên thấy khách tự báo, Quay lại không đổi dữ liệu, xác nhận thì ghi ngày thông báo');

  // ---- người thuê thấy đã thông báo và không hủy được nữa
  await tenant.page.reload(); await tenant.page.waitForLoadState('networkidle');
  await tenant.page.getByText('Chủ trọ đã thông báo lưu trú').first().waitFor();
  const cancelMine = await raw('POST', `/api/me/short-stays/${before.guestId}/cancel`, {}, tok);
  assert.equal(cancelMine.status(), 409, 'Đã thông báo thì người thuê không hủy được');
  await shot(tenant.page, '04-nguoi-thue-thay-da-thong-bao');

  // ---- nhắc tạm trú: nhắc lại trong 3 ngày bị chặn
  const again = await raw('POST', `/api/contracts/${contractId}/residence-reminder`, {});
  assert.equal(again.status(), 409, 'Vừa nhắc (tự ghi lúc ký) nên chưa nhắc lại được');
  log('PASS short-stay: người thuê thấy đã thông báo, không hủy được; nhắc tạm trú chặn trong 3 ngày');
  console.log(`PASS short-stay (${shots})`);
} finally {
  await s.browser.close();
}
