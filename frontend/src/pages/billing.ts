import { h, busy, mount } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, can, errText, Page, PROPERTY_ID } from '../lib/api';
import { getMonth } from '../lib/ctx';
import { date, money, monthLabel } from '../lib/format';
import type { Anomaly, Calculation, EligibleContract, Fee, Invoice, Issue, Period } from '../data/types';
import { confirmDialog, dl, emptyState, field, formError, input, openDialog, pageHead, panel, plate, select, statusBadge, table, toast } from '../ui/kit';
import { routeLine, Stop } from '../ui/route';
import { openMeterGrid } from './meterGrid';
import { createMeterPeriod } from './meters';
import { CHARGE_TYPES } from './contractCharges';
import { invoiceAmount, invoiceMoney } from './invoiceStatementView';
import { tenantLink } from './tenants';

void ({} as Page<unknown>);

export async function billingPage(view: HTMLElement): Promise<void> {
  const month = getMonth();
  const periods = await api.get<Period[]>(`/api/billing/periods?propertyId=${PROPERTY_ID}`);
  const has = periods.some((p) => p.monthYear === month);
  const create = h('button', { class: 'btn', disabled: has, title: has ? `${monthLabel(month)} đã có kỳ tính tiền, đổi tháng ở thanh trên để tạo kỳ mới` : null, onclick: () => createPeriod(month) }, icon('plus', 16), `Tạo kỳ ${monthLabel(month)}`);

  const mine = periods.find((p) => p.monthYear === month);
  const callout = mine
    ? h('div', { class: 'route-next', style: 'margin:0' }, icon('route', 20),
        h('p', null, h('b', null, `${monthLabel(month)}: `), `kỳ đã có, ${mine.roomCount ? `${mine.roomCount} phòng, ${money(mine.totalAmount)} ₫` : 'chưa tính tiền'}.`),
        statusBadge(mine.status), h('a', { class: 'btn plate', href: `#/billing/${mine.billingPeriodId}` }, 'Mở kỳ này', icon('arrowRight', 16)))
    : null;
  mount(view,
    pageHead('Tính tiền tháng', has ? `${monthLabel(month)} đã có kỳ tính tiền (mở ở bảng dưới). Đổi tháng ở thanh trên để tạo kỳ tháng khác.` : 'Mỗi tháng một kỳ: kiểm tra chỉ số, tính tiền, duyệt, rồi phát hành hóa đơn.', [create]),
    callout,
    panel('Các kỳ tính tiền', table<Period>([
      { key: 'm', label: 'Tháng', render: (p) => h('b', null, monthLabel(p.monthYear)), sort: (a, b) => a.monthYear.localeCompare(b.monthYear) },
      { key: 's', label: 'Trạng thái', render: (p) => statusBadge(p.status) },
      { key: 'r', label: 'Số phòng', num: true, render: (p) => p.roomCount },
      { key: 't', label: 'Tổng phải thu (₫)', num: true, render: (p) => money(p.totalAmount) },
      { key: 'c', label: 'Tạo lúc', render: (p) => date(p.creationDate) },
      { key: 'go', label: '', render: (p) => h('a', { class: 'btn secondary sm', href: `#/billing/${p.billingPeriodId}` }, 'Mở', icon('right', 14)) },
    ], periods, {
      onRow: (p) => (location.hash = `#/billing/${p.billingPeriodId}`),
      empty: emptyState('Chưa có kỳ tính tiền nào', `Tạo kỳ ${monthLabel(month)} để bắt đầu: hệ thống lấy các hợp đồng đang hiệu lực trong tháng.`, create.cloneNode(true) as HTMLElement),
    }), { flush: true }),
  );
  const emptyBtn = view.querySelector('.empty .btn');
  emptyBtn?.addEventListener('click', () => createPeriod(month));
}

async function createPeriod(month: string): Promise<void> {
  const d = openDialog(`Tạo kỳ ${monthLabel(month)}`);
  const err = h('div');
  d.body.append(err, h('p', null, 'Kỳ mới ở trạng thái Nháp. Hệ thống lấy các hợp đồng có hiệu lực trong tháng, kể cả vào ở hoặc trả phòng giữa tháng (tính theo số ngày thực tế).'));
  const go = h('button', { class: 'btn' }, 'Tạo kỳ');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), go);
  go.addEventListener('click', () => busy(go, async () => {
    try {
      const r = await api.post<{ period: Period; contracts: EligibleContract[] }>('/api/billing/periods', { propertyId: PROPERTY_ID, monthYear: month });
      d.close();
      toast(`Đã tạo kỳ với ${r.contracts.length} hợp đồng`);
      location.hash = `#/billing/${r.period.billingPeriodId}`;
    } catch (e) {
      err.replaceChildren(formError(errText(e)));
    }
  }));
}

export async function billingDetailPage(view: HTMLElement, params: Record<string, string>): Promise<void> {
  const id = params.id;
  const [calc, issues, anomalies] = await Promise.all([
    api.get<Calculation>(`/api/billing/periods/${id}`),
    api.get<Issue[]>(`/api/billing/periods/${id}/validate`),
    api.get<Anomaly[]>(`/api/billing/periods/${id}/anomalies`),
  ]);
  const p = calc.period;
  const invoices = await api.get<Invoice[]>(`/api/invoices?propertyId=${PROPERTY_ID}&monthYear=${p.monthYear}`);
  const draft = p.status === 'DRAFT';
  const reload = () => billingDetailPage(view, params).catch((e) => toast(errText(e), 'err'));
  const quickMeter = h('button', { class: 'btn secondary' }, 'Nhập chỉ số nhanh');
  const reloadAfterMeter = () => {
    if (view.isConnected && location.hash.split('?')[0] === `#/billing/${id}`) {
      void reload();
    }
  };
  quickMeter.addEventListener('click', () => busy(quickMeter, async () => {
    try {
      const periods = await api.get<{ periodId: number; periodName: string; startDate: string }[]>(
        `/api/meter-periods?propertyId=${p.propertyId}`);
      if (!view.isConnected) return;
      const period = periods.filter((m) => m.startDate.startsWith(`${p.utilityReadingMonth}-`))
        .sort((a, b) => b.startDate.localeCompare(a.startDate))[0];
      if (period) openMeterGrid(period.periodId, period.periodName, reloadAfterMeter);
      else createMeterPeriod(p.utilityReadingMonth, p.propertyId,
        (created) => openMeterGrid(created.periodId, created.periodName, reloadAfterMeter), true);
    } catch (e) { toast(errText(e), 'err'); }
  }));

  // UC72: cách chia khoản «Điện nước chung» cho các phòng
  const alloc = select([['PER_RESIDENT', 'Chi phí chung: chia theo số người ở'], ['PER_ROOM', 'Chi phí chung: chia đều theo phòng']], 'PER_RESIDENT', { 'aria-label': 'Cách chia chi phí điện nước chung (hành lang, bơm nước)', title: 'Chỉ áp dụng cho khoản điện, nước dùng chung như hành lang, bơm nước. Điện nước trong phòng luôn tính theo công tơ riêng.', disabled: !draft });
  const calcBtn = h('button', { class: draft && p.roomCount ? 'btn secondary' : 'btn', disabled: !draft }, icon('calc', 16), p.roomCount ? 'Tính lại' : 'Tính tiền');
  const periodLabel = monthLabel(p.monthYear);
  calcBtn.addEventListener('click', async () => {
    let calculated: Calculation | undefined;
    const label = p.roomCount ? 'Tính lại kỳ' : 'Tính tiền kỳ';
    if (!await confirmDialog(label, p.roomCount
      ? `Tính lại ${periodLabel} cho ${p.roomCount} phòng. Các dòng tự tính dùng dữ liệu mới nhất và mất chỉnh sửa tay. Khoản thêm một lần được giữ lại.`
      : `Tạo bảng tính nháp cho các hợp đồng đủ điều kiện trong ${periodLabel}. Bạn có thể kiểm tra các khoản trước khi duyệt.`,
    p.roomCount ? 'Tính lại' : 'Tính tiền', p.roomCount > 0, async () => {
      calculated = await api.post<Calculation>(`/api/billing/periods/${id}/calculate?sharedAllocation=${alloc.value}`);
    })) return;
    if (!calculated) return;
    toast(`Đã tính ${calculated.fees.length} phòng${calculated.warnings.length ? `, ${calculated.warnings.length} cảnh báo` : ''}`);
    await reload();
  });
  const approveBtn = h('button', { class: 'btn', disabled: !draft || !p.roomCount || p.needsRecalculation }, icon('check', 16), 'Duyệt kỳ');
  const approvePath = `/api/billing/periods/${id}/approve`;
  approveBtn.addEventListener('click', async () => {
    if (!await confirmDialog('Duyệt kỳ tính tiền',
      `Duyệt ${periodLabel} cho ${p.roomCount} phòng, tổng ${invoiceMoney(p.totalAmount)}. Bảng tính sẽ bị khóa và sẵn sàng phát hành hóa đơn.`, 'Duyệt kỳ', false, async () => {
        await api.post(approvePath); // thiếu chỉ số thì máy chủ trả lỗi kèm cách sửa, hộp thoại hiện nguyên văn
      })) return;
    toast('Đã duyệt kỳ');
    await reload();
  });
  const reopenBtn = h('button', { class: 'btn secondary' }, icon('refresh', 16), 'Mở lại kỳ');
  reopenBtn.addEventListener('click', async () => {
    if (!await confirmDialog('Mở lại kỳ tính tiền',
      `Đưa ${periodLabel} với ${p.roomCount} phòng về Nháp để sửa hoặc tính lại. Bạn cần duyệt lại trước khi phát hành hóa đơn.`,
      'Mở lại kỳ', false, () => api.post(`/api/billing/periods/${id}/reopen`))) return;
    toast('Đã mở lại kỳ về Nháp');
    await reload();
  });
  const activeInvoices = invoices.filter((i) => i.paymentStatus !== 'CANCELLED').length;
  const cancelledInvoices = invoices.filter((i) => i.paymentStatus === 'CANCELLED').length;
  const canReopen = p.status === 'APPROVED' && activeInvoices === 0 && can('LANDLORD', 'MANAGER');
  const invoicedFees = new Set(invoices.map((inv) => inv.calculatedFeeId));
  const unbilled = calc.fees.filter((fee) => !invoicedFees.has(fee.calculatedFeeId));
  const issueBtn = h('button', { class: 'btn plate', disabled: draft || !unbilled.length,
    title: !unbilled.length ? 'Không còn bảng tính chưa có hóa đơn. Hóa đơn đã hủy được phát hành lại từng phòng.' : null }, icon('send', 16), 'Phát hành hóa đơn');
  issueBtn.addEventListener('click', async () => {
    const total = unbilled.reduce((sum, fee) => sum + fee.totalCalculatedAmount, 0);
    let issued: Invoice[] = [];
    if (!await confirmDialog('Phát hành hóa đơn hàng loạt',
      `Phát hành tối đa ${unbilled.length} hóa đơn ${periodLabel} với tổng bảng tính ${invoiceMoney(total)}. Hệ thống bỏ qua hợp đồng đã tất toán trả phòng. Hóa đơn đã phát hành chỉ có thể hủy hoặc điều chỉnh.`,
      `Phát hành ${unbilled.length} hóa đơn`, false, async () => {
        issued = await api.post<Invoice[]>('/api/invoices/batch', { billingPeriodId: Number(id) });
      })) return;
    toast(`Đã phát hành ${issued.length} hóa đơn`);
    await reload();
  });

  const live = invoices.filter((i) => i.paymentStatus !== 'CANCELLED');
  const paidCount = live.filter((i) => i.paymentStatus === 'PAID').length;
  const flags = [true, p.roomCount > 0, !draft, live.length > 0, live.length > 0 && paidCount === live.length];
  const cur = flags.findIndex((f) => !f);
  const st = (i: number): Stop['state'] => (cur === -1 || i < cur ? 'done' : i === cur ? 'current' : 'todo');
  const stuckAt = [0, 0, p.roomCount, Math.max(p.roomCount - live.length, 0), live.length - paidCount];
  const fees = feesPanel(calc.fees, draft, reload, p.rentBillingMode === 'ADVANCE');
  const stops: Stop[] = [
    { name: 'Chỉ số và kỳ', sub: 'Đã tạo', state: st(0), href: '#/meters' },
    { name: 'Tính tiền', sub: p.roomCount ? `${p.roomCount} phòng` : 'Chưa tính', state: st(1), onClick: () => fees.scrollIntoView({ behavior: 'smooth', block: 'start' }) },
    { name: 'Duyệt kỳ', sub: draft ? 'Chờ duyệt' : 'Đã duyệt', state: st(2), onClick: () => window.scrollTo({ top: 0, behavior: 'smooth' }) },
    { name: 'Phát hành', sub: live.length ? `${live.length} hóa đơn${cancelledInvoices ? `, ${cancelledInvoices} đã hủy` : ''}` : 'Chưa phát hành', state: st(3), href: '#/invoices' },
    { name: 'Thu tiền', sub: live.length ? `${paidCount}/${live.length} đã trả` : '–', state: st(4), href: '#/payments' },
  ];
  if (cur >= 0) stops[cur].stuck = stuckAt[cur];
  const why = !draft ? (canReopen ? 'Kỳ đã duyệt nên bị khóa. Cần sửa thì bấm Mở lại kỳ (khi chưa có hóa đơn hiệu lực).' : 'Kỳ đã duyệt nên bị khóa: muốn sửa phải hủy hết hóa đơn hiệu lực rồi mở lại kỳ.') : !p.roomCount ? 'Bấm Tính tiền trước, rồi mới duyệt được.' : '';

  view.replaceChildren(
    h('p', null, h('a', { href: '#/billing' }, '← Các kỳ tính tiền')),
    pageHead(`Kỳ ${monthLabel(p.monthYear).toLowerCase()}`, why, [statusBadge(p.status), alloc, calcBtn, approveBtn, canReopen ? reopenBtn : null, issueBtn].filter(Boolean) as Node[]),
    h('div', { class: 'stack' },
      p.rentBillingMode === 'ADVANCE' ? h('p', { class: 'muted' }, p.rentPeriod, ' · ', p.utilityPeriod) : null,
      h('section', { class: 'panel route' }, routeLine(stops)),
      utilityBillPanel(p, draft, reload),
      h('div', null, quickMeter),
      changeTenantPanel(calc.fees, calc.warnings),
      issues.length || calc.warnings.length ? issuesPanel(issues, calc.warnings) : null,
      cancelledInvoices && !draft && can('LANDLORD', 'MANAGER') ? reissuePanel(invoices.filter((i) => i.paymentStatus === 'CANCELLED'), calc.fees, reload) : null,
      fees,
      anomalies.length ? panel('Phòng có tiền cao bất thường', table<Anomaly>([
        { key: 'r', label: 'Phòng', render: (a) => plate(a.roomCode) },
        { key: 't', label: 'Kỳ này (₫)', num: true, render: (a) => money(a.total) },
        { key: 'a', label: 'Trung bình các kỳ trước (₫)', num: true, render: (a) => money(a.average) },
        { key: 'x', label: 'Mức tăng', num: true, render: (a) => `+${Math.round((a.total / a.average - 1) * 100)}%` },
      ], anomalies), { sub: 'Vượt 150% trung bình của chính phòng đó. Kiểm tra chỉ số trước khi duyệt.', flush: true }) : null,
    ),
  );
}

/** Tổng tiền trên hóa đơn của điện lực trong kỳ (tùy chọn): để hệ thống cảnh báo khi tiền điện thu vượt (Thông tư 60/2025). */
function utilityBillPanel(p: Period, draft: boolean, reload: () => void): HTMLElement {
  const box = input({ type: 'number', min: '0', step: '1000', class: 'input num-in', value: p.utilityProviderBill == null ? '' : String(p.utilityProviderBill),
    disabled: !draft, placeholder: 'Ví dụ 12500000', 'aria-label': 'Tổng hóa đơn điện lực của kỳ' });
  const save = h('button', { class: 'btn secondary sm', disabled: !draft }, 'Lưu');
  const err = h('div');
  save.addEventListener('click', () => busy(save, async () => {
    err.replaceChildren();
    try {
      await api.put(`/api/billing/periods/${p.billingPeriodId}/utility-bill`, { amount: box.value.trim() === '' ? null : Number(box.value) });
      toast('Đã lưu hóa đơn điện lực của kỳ'); reload();
    } catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
  return h('details', { class: 'panel', open: p.utilityProviderBill != null },
    h('summary', { style: 'padding:12px 18px;cursor:pointer;font-weight:600' },
      'Đối chiếu hóa đơn điện lực (không bắt buộc)', h('span', { class: 'muted', style: 'font-weight:400' }, p.utilityProviderBill == null ? ' · chưa nhập' : ' · đã nhập ' + money(p.utilityProviderBill) + ' ₫')),
    h('div', { class: 'stack', style: 'padding:0 18px 14px' },
      err,
      h('div', { style: 'display:flex;gap:10px;align-items:flex-end;flex-wrap:wrap' }, field('Tổng tiền trên hóa đơn điện của điện lực (₫)', box), save),
      h('p', { class: 'muted' }, draft ? 'Chủ trọ không được thu tiền điện vượt hóa đơn của điện lực (Thông tư 60/2025). Nhập số tiền ghi trên hóa đơn điện của cả khu, hệ thống sẽ cảnh báo ở mục Cần xem lại nếu tổng tiền điện thu của các phòng vượt số này.' : 'Kỳ đã duyệt nên không sửa được số này.')));
}

/** Phòng đổi khách giữa tháng: có từ 2 bảng tính cùng một phòng, mỗi bảng tính theo số ngày của từng hợp đồng. */
function changeTenantPanel(fees: Fee[], warnings: Issue[]): HTMLElement | null {
  const byRoom = new Map<string, Fee[]>();
  for (const f of fees) byRoom.set(f.roomCode, [...(byRoom.get(f.roomCode) ?? []), f]);
  const multi = [...byRoom.entries()].filter(([, l]) => l.length > 1);
  const fromWarn = warnings.filter((w) => /doi khach|đổi khách/i.test(w.message)).map((w) => w.roomCode);
  if (!multi.length && !fromWarn.length) return null;
  const rooms = [...new Set([...multi.map(([r]) => r), ...fromWarn.filter(Boolean) as string[]])];
  return h('div', { class: 'route-next', style: 'margin:0;background:var(--warn-bg);border-color:#e8c46a', role: 'alert' }, icon('alert', 20),
    h('p', { style: 'flex:1' }, h('b', null, `Phòng đổi khách giữa tháng: ${rooms.join(', ')}. `),
      'Mỗi phòng có hai bảng tính riêng, mỗi bảng chỉ tính tiền phòng theo số ngày của khách đó. Mở từng bảng kiểm tra chỉ số điện nước cuối của khách cũ và đầu của khách mới, rồi hãy duyệt.'));
}

function reissuePanel(cancelled: Invoice[], fees: Fee[], reload: () => void): HTMLElement {
  return panel('Hóa đơn đã hủy, có thể phát hành lại', table<Invoice>([
    { key: 'r', label: 'Phòng', render: (i) => plate(i.roomCode) },
    { key: 'c', label: 'Mã hóa đơn', render: (i) => i.invoiceCode },
    { key: 't', label: 'Người thuê', render: (i) => tenantLink(i.tenantName, i.tenantId) },
    { key: 'a', label: 'Tổng (₫)', num: true, render: (i) => money(i.totalAmount) },
    { key: 'x', label: '', render: (i) => {
      const b = h('button', { class: 'btn secondary sm' }, icon('send', 14), 'Phát hành lại');
      b.addEventListener('click', async () => {
        const fee = fees.find((f) => f.calculatedFeeId === i.calculatedFeeId);
        const total = fee ? ` với tổng ${invoiceMoney(fee.totalCalculatedAmount)}` : '';
        if (!await confirmDialog('Phát hành lại hóa đơn',
          `Phát hành lại ${i.invoiceCode} cho ${i.tenantName}, phòng ${i.roomCode}, ${monthLabel(i.monthYear)}${total}. Hệ thống lấy số tiền từ bảng tính đã duyệt và hiển thị hóa đơn cho khách.`,
          'Phát hành lại hóa đơn', false, () => api.post('/api/invoices', { calculatedFeeId: i.calculatedFeeId }))) return;
        toast(`Đã phát hành lại hóa đơn phòng ${i.roomCode}`);
        reload();
      });
      return b;
    } },
  ], cancelled), { sub: 'Phát hành hàng loạt không lấy lại hóa đơn đã hủy; bấm từng phòng. Nếu số liệu sai, hãy Mở lại kỳ để sửa trước.', flush: true });
}

function issuesPanel(issues: Issue[], warnings: Issue[]): HTMLElement {
  const all = [...issues.map((i) => ({ ...i, kind: 'Kiểm tra' })), ...warnings.map((w) => ({ ...w, kind: 'Khi tính' }))];
  return panel('Cần xem lại trước khi duyệt', h('ul', null, ...all.map((i) => h('li', { class: 'list-row' },
    h('span', { class: 'st warn' }, icon('warn', 14), i.kind), i.roomCode ? plate(i.roomCode) : null, h('div', { class: 'grow' }, i.message)))), { flush: true });
}

function feesPanel(fees: Fee[], draft: boolean, reload: () => void, showPeriod: boolean): HTMLElement {
  if (!fees.length) return panel('Bảng tính tiền', emptyState('Chưa tính tiền', 'Bấm Tính tiền để tạo bảng tính cho từng phòng có hợp đồng trong tháng.'));
  const sum = (f: (x: Fee) => number) => fees.reduce((a, x) => a + f(x), 0);
  const tdn = (v: number) => h('td', { class: 'num' }, money(v));
  return panel('Bảng tính tiền từng phòng', table<Fee>([
    { key: 'r', label: 'Phòng', render: (f) => plate(f.roomCode), sort: (a, b) => a.roomCode.localeCompare(b.roomCode) },
    { key: 'p', label: 'Người thuê', render: (f) => tenantLink(f.tenantName, f.tenantId) },
    { key: 'rent', label: 'Tiền phòng', num: true, render: (f) => money(f.rentAmount) },
    { key: 'e', label: 'Điện', num: true, render: (f) => money(f.electricAmount) },
    { key: 'w', label: 'Nước', num: true, render: (f) => money(f.waterAmount) },
    { key: 's', label: 'Dịch vụ', num: true, render: (f) => money(f.serviceAmount) },
    { key: 'x', label: 'Phụ thu/giảm', num: true, render: (f) => money(f.surchargeAmount - f.discountAmount + f.latePenaltyAmount) },
    { key: 't', label: 'Tổng (₫)', num: true, render: (f) => h('b', null, money(f.totalCalculatedAmount)), sort: (a, b) => a.totalCalculatedAmount - b.totalCalculatedAmount },
  ], fees, {
    onRow: (f) => openFee(f.calculatedFeeId, draft, reload, showPeriod),
    footer: [h('td', { colspan: 2 }, 'Tổng cộng'), tdn(sum((f) => f.rentAmount)), tdn(sum((f) => f.electricAmount)), tdn(sum((f) => f.waterAmount)), tdn(sum((f) => f.serviceAmount)),
      tdn(sum((f) => f.surchargeAmount - f.discountAmount + f.latePenaltyAmount)), tdn(sum((f) => f.totalCalculatedAmount))],
  }), { sub: draft ? 'Bấm một phòng để xem và sửa từng dòng phí' : 'Kỳ đã khóa, chỉ xem', flush: true });
}

async function openFee(feeId: number, draft: boolean, reload: () => void, showPeriod: boolean): Promise<void> {
  const fee = await api.get<Fee>(`/api/billing/fees/${feeId}`).catch((e) => { toast(errText(e), 'err'); return null; });
  if (!fee) return;
  const d = openDialog(`Phòng ${fee.roomCode} · ${fee.tenantName}`, { drawer: true });
  const render = (f: Fee) => {
    mount(d.body, table<Fee['items'][number]>([
      { key: 'n', label: 'Khoản', render: (i) => h('div', null,
        i.itemName.startsWith('✎ ') ? i.itemName.slice(2) : i.itemName,
        showPeriod ? h('span', { class: 'sub' }, `Kỳ ${i.period}`) : null) },
      { key: 'source', label: 'Nguồn', render: feeItemSource },
      { key: 'q', label: 'Số lượng', num: true, render: (i) => draft && i.sourceChargeId == null ? qtyInput(i) : i.quantity },
      { key: 'u', label: 'Đơn giá', num: true, render: (i) => draft && i.sourceChargeId == null ? priceInput(i) : invoiceAmount(i.unitPrice) },
      { key: 's', label: 'Thành tiền', num: true, render: (i) => invoiceAmount(i.subtotal) },
      { key: 'x', label: '', render: (i) => (draft && i.sourceChargeId == null ? h('button', { class: 'btn secondary sm', 'aria-label': `Xóa dòng ${i.itemName}`, onclick: () => void removeItem(i) }, 'Xóa') : '') },
    ], f.items, { footer: [h('td', { colspan: 4 }, 'Tổng'), h('td', { class: 'num' }, invoiceAmount(f.totalCalculatedAmount)), h('td')] }),
    draft ? h('div', { class: 'stack', style: 'gap:10px' },
      h('button', { class: 'btn', style: 'align-self:flex-start', onclick: () => addItemDialog(f.calculatedFeeId, (nf) => { render(nf); toast('Đã thêm khoản một lần'); reload(); }) }, icon('plus', 16), 'Thêm khoản một lần'),
      h('p', { class: 'muted' }, 'Khoản một lần chỉ áp dụng cho kỳ này và được giữ khi tính lại. Khoản đã ghi trên Hợp đồng được giữ nguyên. Sửa số lượng hoặc đơn giá rồi bấm ra ngoài ô để xem lại trước khi lưu. Dòng giảm trừ có đơn giá âm.')) : null);
  };
  const removeItem = async (item: Fee['items'][number]) => {
    let updated: Fee | undefined;
    if (!await confirmDialog('Xóa dòng phí',
      `Xóa “${item.itemName}” (${invoiceMoney(item.subtotal)}) của phòng ${fee.roomCode}, khách ${fee.tenantName}. Tổng bảng tính nháp sẽ được cập nhật.`,
      'Xóa dòng phí', true, async () => { updated = await api.del<Fee>(`/api/billing/fee-items/${item.detailId}`); })) return;
    if (updated) render(updated);
    toast('Đã xóa dòng');
    reload();
  };
  const save = async (item: Fee['items'][number], fieldName: 'quantity' | 'unitPrice', value: number) => {
    const label = fieldName === 'quantity' ? 'số lượng' : 'đơn giá';
    const format = fieldName === 'quantity' ? String : invoiceMoney;
    let updated: Fee | undefined;
    if (!await confirmDialog(`Đổi ${label} dòng phí`,
      `Đổi ${label} của “${item.itemName}”, phòng ${fee.roomCode}, từ ${format(item[fieldName])} thành ${format(value)}. Tổng bảng tính nháp sẽ được cập nhật.`,
      `Lưu ${label} mới`, false, async () => {
        updated = await api.put<Fee>(`/api/billing/fee-items/${item.detailId}`, { [fieldName]: value });
      })) return false;
    if (updated) render(updated);
    toast('Đã lưu dòng phí');
    reload();
    return true;
  };
  const qtyInput = (i: Fee['items'][number]) => numInput(i.quantity, (v) => save(i, 'quantity', v));
  const priceInput = (i: Fee['items'][number]) => numInput(i.unitPrice, (v) => save(i, 'unitPrice', v));
  render(fee);
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Đóng'));
}

function feeItemSource(item: Fee['items'][number]): string {
  const name = item.itemName;
  if (item.sourceChargeId != null || name.startsWith('✎ ')) return 'Một lần';
  if (item.sourceRequestId != null || name.startsWith('Sửa chữa: ')) return 'Sửa chữa';
  if (['Tiền phòng', 'Điện', 'Nước', 'Phạt trễ hạn'].includes(name) || /^(Phụ thu|Giảm trừ)(:|$)/.test(name)) return 'Hàng tháng';
  return 'Dịch vụ';
}

function addItemDialog(feeId: number, done: (f: Fee) => void): void {
  const d = openDialog('Thêm khoản một lần');
  const err = h('div');
  const type = select(Object.entries(CHARGE_TYPES), 'DAMAGE');
  const reason = input({ required: true, maxlength: '90', placeholder: 'Ví dụ: Thay tay nắm cửa phòng' });
  const amount = input({ type: 'number', min: '0.01', max: '100000000', step: '0.01', required: true });
  d.body.append(err, field('Loại khoản', type), field('Lý do / ghi chú', reason),
    field('Số tiền (₫)', amount, 'Nhập số dương. Hệ thống tự trừ nếu chọn giảm trừ.'));
  const ok = h('button', { class: 'btn' }, 'Tiếp tục');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    err.replaceChildren();
    const label = CHARGE_TYPES[type.value];
    const limit = 90 - label.length - 2;
    if (reason.value.trim().length < 3 || reason.value.trim().length > limit || !amount.checkValidity()) {
      err.append(formError(`Nhập lý do từ 3 đến ${limit} ký tự và số tiền từ 0,01 đến 100.000.000 đồng.`));
      return;
    }
    const itemName = `${label}: ${reason.value.trim()}`;
    const unitPrice = Number(amount.value) * (type.value === 'DISCOUNT' ? -1 : 1);
    if (!await confirmDialog('Xác nhận thêm khoản một lần',
      `${itemName} · ${invoiceMoney(unitPrice)}. Khoản này được tính vào kỳ đang mở.`, 'Xác nhận thêm khoản')) return;
    try {
      const f = await api.post<Fee>(`/api/billing/fees/${feeId}/items`, { itemName, quantity: 1, unitPrice });
      d.close();
      done(f);
    }
    catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}

function numInput(v: number, onSave: (n: number) => Promise<boolean>): HTMLElement {
  const i = input({ type: 'number', step: 'any', value: String(v), class: 'input num-in', style: 'width:130px;min-height:32px;padding:4px 8px', 'aria-label': 'Giá trị' });
  i.addEventListener('change', async () => {
    const n = i.valueAsNumber;
    if (Number.isFinite(n) && n !== v && !await onSave(n)) i.value = String(v);
  });
  return i;
}

void field; void dl;
