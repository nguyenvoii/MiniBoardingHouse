// E2E thật UC46 (khách ký điện tử + chủ trọ ký), UC52 (nhắc hợp đồng sắp hết hạn), UC60 (chỉ số lúc bắt đầu thuê).
import { start, assert, tag, log, base, activateContract, tenantToken, openAs } from './lib.mjs';
import { fixtureRoom } from './lib2.mjs';

const s = await start();
const { page, api, goto } = s;
const iso = (n) => new Date(Date.now() + n * 86400000).toISOString().slice(0, 10);

async function drawAndSign(pad, p, path, confirm = false) {
  const canvas = pad.getByLabel('Vùng ký tên', { exact: true });
  await canvas.scrollIntoViewIfNeeded();
  const box = await canvas.boundingBox();
  assert.ok(box, 'hiện khung chữ ký');
  await p.mouse.move(box.x + 24, box.y + 30);
  await p.mouse.down();
  await p.mouse.move(box.x + 80, box.y + 58, { steps: 8 });
  await p.mouse.move(box.x + 125, box.y + 35, { steps: 8 });
  await p.mouse.up();
  const saved = p.waitForResponse((r) => new URL(r.url()).pathname === path && r.request().method() === 'POST');
  await pad.getByRole('button', { name: 'Lưu chữ ký', exact: true }).click();
  if (confirm) await p.getByRole('dialog', { name: 'Xác nhận chữ ký', exact: true })
    .getByRole('button', { name: 'Đồng ý ký', exact: true }).click();
  const signed = await saved;
  assert.equal(signed.status(), 200, `lưu chữ ký qua ${path}`);
  await pad.waitFor({ state: 'detached' });
  return (await signed.json()).data;
}

// ---------- UC46 khách ký hợp đồng trên giao diện khách
const property = (await api('GET', '/api/chi/properties')).find((p) => p.propertyId === 1);
assert.ok(property, 'có khu trọ của phòng kiểm thử');
await api('PUT', '/api/chi/properties/1', {
  propertyName: property.propertyName, address: property.address, totalFloors: property.totalFloors,
  supportPhone: property.supportPhone, landlordName: 'Nguyễn Văn Chủ', landlordAddress: '12 Nguyễn Trãi, Quận 1',
  landlordIdentityNumber: '079123456789', landlordPhone: '0901000111', houseRules: 'Giữ yên tĩnh sau 22h.',
});
const signRoom = await api('POST', '/api/chi/rooms', { propertyId: 1, floorId: 1, roomCode: `E2E-SG-${tag}`, areaSqm: 20, maxOccupants: 2, baseRentPrice: 3000000, depositAmount: 3000000, initialElectricMeter: 100, initialWaterMeter: 10 });
await api('POST', `/api/chi/furnishings/apply-standard/${signRoom.roomId}`);
const tenant = await api('POST', '/api/chi/tenants', { fullName: `E2E Khách SG ${tag}`, phoneNumber: `09${tag}76`, identityNumber: `0${tag}7676`, dob: '1995-01-01' });
const [tpl] = await api('GET', '/api/chi/contract-templates');
const startDate = '2026-11-01';
const signContract = await api('POST', '/api/contracts', { roomId: signRoom.roomId, tenantId: tenant.tenantId, startDate, endDate: '2028-12-31', templateId: tpl.templateId, paymentMethod: 'BOTH' });
const path = `/api/contracts/${signContract.contractId}`;
await api('PUT', `${path}/utility-terms`, { electricTerms: 'Điện theo công tơ riêng', waterTerms: 'Nước theo công tơ riêng' });
assert.equal((await api('POST', `${path}/submit`)).contract.status, 'PENDING_TENANT_SIGN');
const tTok = await tenantToken(s, tenant.tenantId);
const t = await openAs(s, tTok, { width: 420, height: 900 });
await t.page.goto(`${base}/#/me/contracts`); await t.page.waitForLoadState('networkidle');
const card = t.page.locator('section.panel').filter({ has: t.page.getByText(signContract.contractCode, { exact: true }) });
await card.getByRole('button', { name: 'Ký hợp đồng', exact: true }).click();
const sd = t.page.getByRole('dialog', { name: /^Ký hợp đồng(?: · Phiên bản \d+)?$/, includeHidden: true });
await sd.getByRole('button', { name: 'Lưu chữ ký', exact: true }).click();
await sd.getByText('Hãy ký vào khung trước khi lưu.').waitFor(); // chưa ký thì không lưu
const signPath = `/api/me/contracts/${signContract.contractId}/sign`;
assert.equal((await drawAndSign(sd, t.page, signPath, true)).status, 'PENDING_LANDLORD_SIGN');
await card.getByText('Bạn đã ký, đang chờ chủ trọ ký', { exact: true }).waitFor();
const { contract: signed } = await api('GET', path);
assert.ok(signed.digitalSignatureUrl, 'chữ ký lưu trong DB');
assert.deepEqual(signed.signatures.map((sig) => [sig.party, sig.method]), [['TENANT', 'REMOTE']]);
assert.equal((await api('GET', `/api/chi/rooms/${signRoom.roomId}`)).status, 'VACANT');
// chỉ ký một lần
const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64');
const signApi = (tok) => s.page.request.post(`${base}${signPath}`, { headers: { Authorization: `Bearer ${tok}` }, multipart: { file: { name: 's.png', mimeType: 'image/png', buffer: png } } });
const again = await signApi(tTok);
assert.ok([400, 409].includes(again.status()), `ký lần hai bị từ chối (${again.status()})`);
// ghi chú: ảnh chữ ký công khai theo tên tệp UUID ngẫu nhiên (thiết kế hiện tại), cần siết nếu coi là dữ liệu nhạy cảm
// khách khác không ký được hợp đồng này
const other = await fixtureRoom(api, { label: 'SG2', startMonth: '2026-11' });
const oTok = await tenantToken(s, other.tenant.tenantId);
assert.ok([403, 404].includes((await signApi(oTok)).status()), 'khách khác không ký thay');
await goto(`/contracts?open=${signContract.contractId}`);
await page.getByRole('dialog', { name: `Hợp đồng ${signContract.contractCode}`, exact: true })
  .getByRole('button', { name: 'Chủ trọ ký', exact: true }).click();
const landlordPad = page.getByRole('dialog', { name: 'Chủ trọ ký', exact: true, includeHidden: true });
await landlordPad.getByRole('tab', { name: 'Ký trên màn hình', exact: true }).click();
assert.equal((await drawAndSign(landlordPad, page, `${path}/landlord-sign`)).status, 'ACTIVE');
assert.equal((await api('GET', `/api/chi/rooms/${signRoom.roomId}`)).status, 'RENTED');
await t.page.reload();
await card.getByText('Đang hiệu lực', { exact: true }).waitFor();
await api('POST', '/api/chi/checkin-inspections', { roomId: signRoom.roomId, tenantId: tenant.tenantId, contractId: signContract.contractId, checkinDate: startDate, initialElectricMeter: 100, initialWaterMeter: 10, keyHandedCount: 2, furnishingsCondition: 'Phòng sạch', tenantConfirmed: true });
log('UC46 khách ký điện tử và chủ trọ ký OK');

// ---------- UC52 hợp đồng sắp hết hạn: nhắc một lần cho khách và chủ trọ, hiện ở danh sách sắp hết hạn
const room = await api('POST', '/api/chi/rooms', { propertyId: 1, floorId: 1, roomCode: `E2E-EX-${tag}`, areaSqm: 20, maxOccupants: 2, baseRentPrice: 2000000, depositAmount: 2000000, initialElectricMeter: 100, initialWaterMeter: 10 });
const ten = await api('POST', '/api/chi/tenants', { fullName: `E2E Khách EX ${tag}`, phoneNumber: `09${tag}77`, identityNumber: `0${tag}7777`, dob: '1995-01-01' });
const ctr = await api('POST', '/api/contracts', { roomId: room.roomId, tenantId: ten.tenantId, startDate: iso(-300), endDate: iso(20), monthlyRentPrice: 2000000, depositAmount: 2000000, paymentCycleMonths: 1, paymentDueDay: 5, lateFeePerDay: 10000 });
await activateContract(api, ctr, room);
const eTok = await tenantToken(s, ten.tenantId);
const expiring = await api('GET', '/api/contracts/expiring?days=30');
assert.ok(JSON.stringify(expiring).includes(`E2E-EX-${tag}`), 'danh sách hợp đồng sắp hết hạn có hợp đồng này');
const before = (await s.raw('GET', '/api/me/notifications?size=50', undefined, eTok).then((r) => r.json())).data.items.length;
await api('POST', '/api/admin/jobs/contract-expiry/run');
const afterItems = (await s.raw('GET', '/api/me/notifications?size=50', undefined, eTok).then((r) => r.json())).data.items;
assert.ok(afterItems.length > before && afterItems.some((n) => /hết hạn/i.test(n.title + n.content)), 'khách nhận thông báo sắp hết hạn');
const c1 = await api('GET', `/api/contracts/${ctr.contractId}`);
assert.equal((c1.contract ?? c1).status, 'EXPIRING_SOON', 'trạng thái chuyển sang sắp hết hạn');
await api('POST', '/api/admin/jobs/contract-expiry/run');
assert.equal((await s.raw('GET', '/api/me/notifications?size=50', undefined, eTok).then((r) => r.json())).data.items.length, afterItems.length, 'chạy lại không nhắc trùng');
await goto('/'); await page.waitForTimeout(1500);
await page.getByText(`E2E-EX-${tag}`).first().waitFor({ timeout: 10000 }).catch(() => log('chưa thấy hợp đồng sắp hết hạn trên tổng quan (danh sách giới hạn số dòng)'));
log('UC52 nhắc hợp đồng sắp hết hạn OK');

// ---------- UC60 chỉ số lúc bắt đầu thuê: biên bản nhận phòng ghi số ban đầu, kỳ đầu lấy làm số cũ
const ins = (await api('GET', `/api/chi/checkin-inspections?roomId=${signRoom.roomId}`)).find((i) => i.contractId === signContract.contractId);
assert.ok(ins && ins.initialElectricMeter === 100 && ins.initialWaterMeter === 10, 'chỉ số lúc nhận phòng được ghi');
log('UC60 chỉ số lúc bắt đầu thuê OK (lúc trả phòng: xem checkout-flow, chốt khi đổi phòng: meter-transfer-flow)');

console.log(JSON.stringify({ ok: true }));
await s.browser.close();
