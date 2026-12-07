// Kiểm thật qua API (SQL Server, không mock): sửa chữa -> bên chịu phí -> chủ trọ xác nhận -> dòng "Sửa chữa: ..." vào bảng tính kỳ DRAFT.
// BASE_URL=http://127.0.0.1:18084 node repair-charge-api.mjs   (app bật bảo mật + demo accounts, DB tạm MBH_P123_TMP)
import { execFileSync } from 'node:child_process';
import { assert, start, fixtureInvoice, tenantToken, log } from './lib.mjs';
const sql = (q) => execFileSync('sqlcmd', ['-S', 'localhost', '-E', '-C', '-d', process.env.TMP_DB ?? 'MBH_P123_TMP', '-h', '-1', '-W', '-Q', `SET NOCOUNT ON; ${q}`], { encoding: 'utf8' }).trim();

const s = await start();
const { api, raw, status } = s;
try {
  const cat = 'WATER_ISSUE';
  const fx = await fixtureInvoice(api, { label: 'RC', draftOnly: true });
  const tok = await tenantToken(s, fx.tenant.tenantId);
  const tcall = (method, url, data) => s.raw(method, url, data, tok);
  const create = async (desc) => {
    const r = await tcall('POST', '/api/me/maintenance-requests', { category: cat, description: desc });
    const b = await r.json(); assert.ok(r.ok(), `khách tạo yêu cầu: ${r.status()} ${JSON.stringify(b).slice(0, 200)}`); return (b.data ?? b);
  };
  const lines = (id) => Number(sql(`SELECT COUNT(*) FROM fee_item_details WHERE source_request_id=${id}`));
  const feeTotal = () => Number(sql(`SELECT total_calculated_amount FROM calculated_monthly_fees WHERE billing_period_id=${fx.billingPeriodId} AND contract_id=${fx.contract.contractId}`).split('\n')[0]);
  const base = feeTotal(); assert.ok(Number.isFinite(base) && base > 0, 'đọc được tổng bảng tính');

  // A. Khách chịu: xác nhận -> đúng 1 dòng 200.000, tổng bảng tính +200.000, tính lại vẫn giữ 1 dòng
  const a = await create(`Vòi nước hỏng do khách ${fx.month}`);
  await api('PATCH', `/api/maintenance-requests/${a.requestId}/assign`, { staffId: 1 });
  await api('PATCH', `/api/maintenance-requests/${a.requestId}/start`);
  const done = await api('PATCH', `/api/maintenance-requests/${a.requestId}/resolve`, { repairCost: 200000, resolutionNotes: 'Thay vòi' });
  assert.equal(done.chargeConfirmed, false, 'resolve không tự xác nhận');
  const noChoice = await raw('POST', `/api/maintenance/${a.requestId}/confirm-charge`);
  assert.equal(noChoice.status(), 409, 'chưa chọn khách chịu thì không xác nhận được');
  assert.equal((await raw('PUT', `/api/maintenance/${a.requestId}/charge`, { chargeTo: 'TENANT' })).status(), 400, 'khác mặc định bắt buộc lý do');
  await api('PUT', `/api/maintenance/${a.requestId}/charge`, { chargeTo: 'TENANT', reason: 'Khách làm gãy vòi khi vặn mạnh' });
  const cashier = await s.staffToken('CASHIER');
  assert.equal(await status(cashier.token, 'POST', `/api/maintenance/${a.requestId}/confirm-charge`), 403, 'CASHIER không xác nhận được');
  const conf = await api('POST', `/api/maintenance/${a.requestId}/confirm-charge`);
  assert.equal(conf.chargeConfirmed, true); assert.equal(conf.billed, true, 'có kỳ DRAFT nên lên bảng tính ngay');
  assert.equal(lines(a.requestId), 1); assert.equal(feeTotal(), base + 200000, 'bảng tính cộng đúng 200.000');
  await raw('POST', `/api/maintenance/${a.requestId}/confirm-charge`);
  assert.equal(lines(a.requestId), 1, 'xác nhận lần hai không nhân đôi dòng');
  assert.equal((await raw('PUT', `/api/maintenance/${a.requestId}/charge`, { chargeTo: 'LANDLORD', reason: 'đổi ý sau khi đã xác nhận' })).status(), 409, 'đã xác nhận thì không đổi bên chịu phí');
  await api('POST', `/api/billing/periods/${fx.billingPeriodId}/calculate`);
  assert.equal(lines(a.requestId), 1, 'tính lại kỳ vẫn giữ đúng 1 dòng sửa chữa'); assert.equal(feeTotal(), base + 200000, 'tổng sau tính lại không đổi');
  const mine = await (await tcall('GET', '/api/me/maintenance-requests')).json();
  const seen = (mine.data ?? mine).find((x) => x.requestId === a.requestId);
  assert.equal(seen.billed, true); assert.equal(seen.chargeTo, 'TENANT');
  log('A. khách chịu OK: xác nhận 1 dòng +200.000, 403 CASHIER, 409/400 chặn, tính lại giữ nguyên, khách thấy billed');

  // B. Chủ trọ chịu: không có dòng
  const b = await create(`Bóng đèn cháy tự nhiên ${fx.month}`);
  await api('PATCH', `/api/maintenance-requests/${b.requestId}/assign`, { staffId: 1 });
  await api('PATCH', `/api/maintenance-requests/${b.requestId}/start`);
  await api('PATCH', `/api/maintenance-requests/${b.requestId}/resolve`, { repairCost: 50000 });
  await api('PUT', `/api/maintenance/${b.requestId}/charge`, { chargeTo: 'LANDLORD', reason: 'Hao mòn tự nhiên thiết bị cũ' });
  assert.equal((await raw('POST', `/api/maintenance/${b.requestId}/confirm-charge`)).status(), 409, 'chủ trọ chịu thì không tính vào khách');
  assert.equal(lines(b.requestId), 0);
  log('B. chủ trọ chịu OK: không có dòng hóa đơn');

  // C. Từ chối
  const c = await create(`Yêu cầu không hợp lệ ${fx.month}`);
  assert.equal((await raw('POST', `/api/maintenance/${c.requestId}/reject`, { reason: 'ngắn' })).status(), 400);
  const rj = await api('POST', `/api/maintenance/${c.requestId}/reject`, { reason: 'Không thuộc phạm vi sửa chữa của chủ trọ' });
  assert.equal(rj.status, 'REJECTED'); assert.ok(rj.rejectReason);
  assert.equal((await raw('POST', `/api/maintenance/${c.requestId}/reject`, { reason: 'Từ chối lần hai nữa nhé' })).status(), 409);
  assert.equal((await raw('PUT', `/api/maintenance/${c.requestId}/charge`, { chargeTo: 'TENANT', reason: 'lý do đủ dài ở đây' })).status(), 409);
  log('C. từ chối OK: lý do >= 10, không từ chối hai lần, không đổi bên chịu phí');

  // D. Chi phí 0 không tạo dòng
  const d = await create(`Chỉnh bản lề ${fx.month}`);
  await api('PATCH', `/api/maintenance-requests/${d.requestId}/assign`, { staffId: 1 });
  await api('PATCH', `/api/maintenance-requests/${d.requestId}/start`);
  await api('PATCH', `/api/maintenance-requests/${d.requestId}/resolve`, { repairCost: 0 });
  await api('PUT', `/api/maintenance/${d.requestId}/charge`, { chargeTo: 'TENANT', reason: 'Khách làm lệch bản lề cửa' });
  assert.equal((await raw('POST', `/api/maintenance/${d.requestId}/confirm-charge`)).status(), 400, 'chi phí 0 không xác nhận');
  assert.equal(lines(d.requestId), 0);
  log('D. chi phí 0 OK');

  // E. Phát hành hóa đơn: dòng sửa chữa nằm trong bảng kê
  await api('POST', `/api/billing/periods/${fx.billingPeriodId}/approve?force=true`);
  await api('POST', '/api/invoices/batch', { billingPeriodId: fx.billingPeriodId });
  const invs = await api('GET', `/api/invoices?propertyId=1&monthYear=${fx.month}`);
  const inv = invs.find((i) => i.roomCode === fx.room.roomCode);
  assert.ok(inv, 'hóa đơn phát hành');
  assert.equal(Number(inv.totalAmount), base + 200000, 'hóa đơn gồm tiền sửa chữa');
  log('E. hóa đơn phát hành tổng', inv.totalAmount);
  // F. Đóng yêu cầu trước khi chọn bên chịu phí vẫn chọn được; kỳ đã phát hành thì khoản chờ (billed=false) chứ không mất
  const f = await create(`Hỏng ổ khóa ${fx.month}`);
  await api('PATCH', `/api/maintenance-requests/${f.requestId}/assign`, { staffId: 1 });
  await api('PATCH', `/api/maintenance-requests/${f.requestId}/start`);
  await api('PATCH', `/api/maintenance-requests/${f.requestId}/resolve`, { repairCost: 120000 });
  await api('PATCH', `/api/maintenance-requests/${f.requestId}/close`);
  await api('PUT', `/api/maintenance/${f.requestId}/charge`, { chargeTo: 'TENANT', reason: 'Khách làm mất chìa, phải thay ổ' });
  const pend = await api('POST', `/api/maintenance/${f.requestId}/confirm-charge`);
  assert.equal(pend.chargeConfirmed, true); assert.equal(pend.billed, false, 'kỳ đã phát hành không bị sửa, khoản chờ kỳ sau/quyết toán');
  assert.equal(lines(f.requestId), 0);
  log('F. đóng trước vẫn chọn được bên chịu phí; kỳ đã phát hành -> chờ (billed=false), không sửa kỳ cũ');
  console.log('PASS repair-charge-api');
} finally {
  await s.browser.close();
}
