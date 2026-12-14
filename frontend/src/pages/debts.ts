import { h, busy, mount } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, can, errText, Page } from '../lib/api';
import { date, dateTime, money } from '../lib/format';
import { confirmDialog, dl, emptyState, field, formError, input, openDialog, pageHead, panel, plate, select, table, toast } from '../ui/kit';
import { invoiceAmount, invoiceBreakdown, invoiceMoney, invoicePeriod, type InvoiceBreakdown } from './invoices';
import { tenantLink } from './tenants';

interface Debt {
  debtId: number; tenantId: number; tenantName: string; roomId: number; roomCode: string; invoiceId: number | null;
  openingDebtBalance: number; currentPeriodDebt: number; totalOutstandingDebt: number; overdueDays: number; debtStatus: string; updatedAt: string;
}
interface DebtDetail {
  debt: Debt; latestPenaltyAmount: number;
  invoices: InvoiceBreakdown[];
  penalties: Array<{ penaltyId: number; overdueDays: number; dailyPenaltyRate: number; calculatedPenaltyAmount: number; createdAt: string }>;
  reminders: Array<{ reminderId: number; reminderLevel: string; messageContent: string; sentAt?: string; createdAt?: string }>;
  processingLogs: Array<{ procLogId: number; promisedPaymentDate: string | null; delayReason: string | null; staffNote: string | null; recordedByName: string | null; recordedAt: string }>;
}
interface DebtSummary { totalOutstanding: number; debtorCount: number; byStatus: Array<{ status: string; count: number; totalAmount: number }> }

const DEBT_STATUS: Record<string, [string, string]> = {
  NORMAL: ['Đang theo dõi', 'wait'], WARNING_OVERDUE: ['Quá hạn cảnh báo', 'danger'], LONG_TERM_DEBT: ['Nợ kéo dài', 'danger'], CLEARED: ['Đã thanh toán hết', 'ok'],
};
const stBadge = (s: string) => { const [l, t] = DEBT_STATUS[s] ?? [s, 'off']; return h('span', { class: `st ${t}` }, l); };

export async function debtsPage(view: HTMLElement): Promise<void> {
  const state = { status: 'ACTIVE_ONLY' };
  const holder = h('div');
  const search = input({ type: 'search', placeholder: 'Tìm theo phòng hoặc tên người thuê', 'aria-label': 'Tìm công nợ' });
  const status = select([['ACTIVE_ONLY', 'Còn nợ'], ['', 'Tất cả'], ['NORMAL', 'Đang theo dõi'], ['WARNING_OVERDUE', 'Quá hạn cảnh báo'], ['LONG_TERM_DEBT', 'Nợ kéo dài'], ['CLEARED', 'Đã thanh toán hết']], 'ACTIVE_ONLY', { 'aria-label': 'Lọc theo tình trạng công nợ' });
  const canRefresh = can('LANDLORD', 'MANAGER');
  const sum = await api.get<DebtSummary>('/api/debts/summary');
  const load = async () => {
    const q = state.status === 'ACTIVE_ONLY' ? '' : `status=${state.status}&`;
    // nạp hết các trang (mỗi trang 100 dòng) để tìm kiếm và sắp xếp thấy đủ mọi khoản nợ, không chỉ 100 dòng đầu
    let all: Debt[] = [];
    for (let pg = 0; pg < 60; pg++) {
      const r = await api.get<Page<Debt>>(`/api/debts?${q}page=${pg}&size=100`);
      all = all.concat(r.items);
      if (pg + 1 >= r.totalPages) break;
    }
    const k = search.value.trim().toLocaleLowerCase('vi');
    const rows = (state.status === 'ACTIVE_ONLY' ? all.filter((d) => d.debtStatus !== 'CLEARED') : all)
      .filter((d) => !k || `${d.roomCode} ${d.tenantName}`.toLocaleLowerCase('vi').includes(k));
    holder.replaceChildren(table<Debt>([
      { key: 'r', label: 'Phòng', render: (d) => plate(d.roomCode), sort: (a, b) => a.roomCode.localeCompare(b.roomCode) },
      { key: 't', label: 'Người thuê', render: (d) => tenantLink(d.tenantName, d.tenantId) },
      { key: 'o', label: 'Nợ kỳ trước (₫)', num: true, render: (d) => h('span', { title: 'Tổng dư nợ các hóa đơn trước kỳ này' }, invoiceAmount(d.openingDebtBalance)) },
      { key: 'c', label: 'Kỳ này (₫)', num: true, render: (d) => h('span', { title: 'Dư nợ của hóa đơn mới nhất còn nợ' }, invoiceAmount(d.currentPeriodDebt)) },
      { key: 'x', label: 'Tổng nợ (₫)', num: true, render: (d) => h('b', null, invoiceAmount(d.totalOutstandingDebt)), sort: (a, b) => a.totalOutstandingDebt - b.totalOutstandingDebt },
      { key: 'd', label: 'Quá hạn', num: true, render: (d) => (d.overdueDays ? `${d.overdueDays} ngày` : '–'), sort: (a, b) => a.overdueDays - b.overdueDays },
      { key: 's', label: 'Trạng thái', render: (d) => stBadge(d.debtStatus) },
      { key: 'detail', label: 'Bảng kê', render: (d) => h('button', { class: 'btn ghost sm',
        'aria-label': `Chi tiết công nợ phòng ${d.roomCode} · ${d.tenantName}`,
        onclick: (e: Event) => { e.stopPropagation(); void openDebt(d.debtId, () => void load()); },
      }, 'Chi tiết') },
    ], rows, { onRow: (d) => openDebt(d.debtId, () => void load()), empty: emptyState('Không có công nợ', 'Công nợ được tạo khi có hóa đơn chưa trả. Bấm «Tính lại công nợ» để cập nhật.') }));
  };
  status.addEventListener('change', () => { state.status = status.value; void load(); });
  let timer: number | undefined;
  search.addEventListener('input', () => { clearTimeout(timer); timer = window.setTimeout(() => void load(), 250); });

  const recalc = h('button', { class: 'btn secondary' }, icon('refresh', 16), 'Tính lại công nợ');
  recalc.addEventListener('click', async () => {
    let processed = 0;
    if (!await confirmDialog('Tính lại công nợ',
      `Hiện có ${sum.debtorCount} người còn nợ. Hệ thống sẽ cập nhật số dư nợ, tình trạng quá hạn và nhật ký phạt theo hóa đơn hiện tại.`,
      'Tính lại công nợ', false, async () => {
        const r = await api.post<{ processed: number }>('/api/debts/recalculate');
        processed = r.processed;
      })) return;
    toast(`Đã cập nhật ${processed} khoản công nợ`);
    await debtsPage(view).catch((e) => toast(errText(e), 'err'));
  });
  const remind = h('button', { class: 'btn' }, icon('send', 16), 'Gửi nhắc nợ');
  remind.addEventListener('click', async () => {
    let sent = 0;
    if (!await confirmDialog('Gửi nhắc nợ hàng loạt',
      `Có ${sum.debtorCount} người còn nợ. Hệ thống sẽ gửi nhắc nợ cho những người đủ điều kiện theo lịch và ghi vào nhật ký.`,
      'Gửi nhắc nợ', false, async () => {
        const r = await api.post<{ sent: number }>('/api/debts/reminders/run');
        sent = r.sent;
      })) return;
    toast(`Đã gửi ${sent} lời nhắc`);
  });
  const xl = h('button', { class: 'btn secondary' }, icon('download', 16), 'Excel');
  xl.addEventListener('click', () => api.download('/api/debts/export', 'cong-no.xlsx').catch((e) => toast(errText(e), 'err')));

  view.replaceChildren(
    pageHead('Công nợ', canRefresh ? 'Các khoản người thuê còn nợ, số ngày quá hạn và lịch sử xử lý.' : 'Các khoản người thuê còn nợ. Số liệu do chủ trọ hoặc quản lý làm mới, bạn xem được bản gần nhất.', canRefresh ? [xl, recalc, remind] : [xl]),
    h('div', { class: 'stack' },
      h('div', { class: 'figures' },
        h('div', { class: `figure ${sum.totalOutstanding > 0 ? 'alert' : ''}` }, h('span', { class: 'label' }, 'Tổng công nợ'), h('span', { class: 'value' }, money(sum.totalOutstanding), h('small', null, '₫')), h('span', { class: 'note' }, `${sum.debtorCount} người còn nợ`)),
        ...sum.byStatus.filter((s) => s.status !== 'CLEARED').slice(0, 3).map((s) => h('div', { class: 'figure' }, h('span', { class: 'label' }, (DEBT_STATUS[s.status] ?? [s.status])[0]), h('span', { class: 'value' }, String(s.count), h('small', null, 'khoản')), h('span', { class: 'note' }, `${money(s.totalAmount)} ₫`)))),
      h('section', { class: 'panel panel-flush' }, h('div', { class: 'toolbar' }, h('div', { class: 'grow' }, search), status), holder),
    ),
  );
  await load();
}

async function openDebt(id: number, reload: () => void): Promise<void> {
  const r = await api.get<DebtDetail>(`/api/debts/${id}`).catch((e) => { toast(errText(e), 'err'); return null; });
  if (!r) return;
  const d = openDialog(`Công nợ ${r.debt.roomCode} · ${r.debt.tenantName}`, { drawer: true });
  mount(d.body,
    h('div', { style: 'display:flex;gap:10px;align-items:center;flex-wrap:wrap' }, plate(r.debt.roomCode, 'lg'), stBadge(r.debt.debtStatus)),
    dl([['Tổng nợ', invoiceMoney(r.debt.totalOutstandingDebt)], ['Quá hạn', `${r.debt.overdueDays} ngày`]]),
    h('section', { class: 'stack' },
      h('h3', null, 'Bảng kê công nợ'),
      r.invoices.length ? r.invoices.map((i, index) =>
        h('details', { class: 'panel', open: r.invoices.length <= 3 || index === 0 },
          h('summary', { style: 'cursor:pointer;padding:12px 14px' },
            h('b', null, i.invoiceCode), ' · ', h('span', { class: 'money' }, invoiceMoney(i.remainingAmount)),
            h('span', { class: 'muted', style: 'display:block;margin-top:4px' }, invoicePeriod(i))),
          invoiceBreakdown(i))) : h('p', { class: 'muted' }, 'Không còn hóa đơn phải trả.'),
      dl([['Nợ kỳ trước', invoiceMoney(r.debt.openingDebtBalance)],
        ['Kỳ này', invoiceMoney(r.debt.currentPeriodDebt)],
        ['Tổng cộng', h('b', { class: 'money' }, invoiceMoney(r.debt.totalOutstandingDebt))]]),
      r.invoices.length ? h('p', { class: 'muted' }, 'Kỳ này là hóa đơn mới nhất còn nợ. Nợ kỳ trước gồm các hóa đơn còn lại.') : null,
      r.penalties.length ? h('p', { class: 'muted' },
        `Phạt trễ hạn gần nhất theo nhật ký · ${invoiceMoney(r.latestPenaltyAmount)}. Tổng nợ chỉ tính tiền phạt đã ghi vào hóa đơn.`) : null),
    h('div', null, h('h3', { style: 'margin-bottom:10px' }, 'Lịch sử xử lý'),
      r.processingLogs.length ? h('ol', { class: 'timeline' }, ...r.processingLogs.map((l) => h('li', null, h('span', { class: 'pip' }), h('div', null,
        h('b', null, l.delayReason ?? l.staffNote ?? 'Ghi chú'), h('span', null, `${l.promisedPaymentDate ? 'Hẹn trả ' + date(l.promisedPaymentDate) + ' · ' : ''}${l.recordedByName ?? ''} · ${dateTime(l.recordedAt)}`))))) : h('p', { class: 'muted' }, 'Chưa có ghi chú xử lý.')),
    r.reminders.length ? h('div', null, h('h3', { style: 'margin-bottom:10px' }, 'Đã nhắc nợ'), h('ul', null, ...r.reminders.map((m) => h('li', { class: 'list-row' }, h('div', { class: 'grow' }, h('b', null, m.reminderLevel), h('span', null, m.messageContent)))))) : null,
  );
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Đóng'), h('button', { class: 'btn', onclick: () => { d.close(); logDialog(id, reload); } }, icon('edit', 16), 'Ghi nhận xử lý'));
  void manualReminder(r.debt, d.body);
}

// Nhắc tay: nhắc trong ứng dụng chỉ tới khách có tài khoản, nên luôn có sẵn tin soạn sẵn + mở Zalo/gọi điện cho khách chưa có.
async function manualReminder(debt: Debt, body: HTMLElement): Promise<void> {
  const t = await api.get<{ phoneNumber?: string | null }>(`/api/chi/tenants/${debt.tenantId}`).catch(() => null);
  const phone = t?.phoneNumber?.trim();
  const text = `Chào ${debt.tenantName}, phòng ${debt.roomCode} hiện còn nợ ${money(debt.totalOutstandingDebt)} ₫${debt.overdueDays ? `, đã quá hạn ${debt.overdueDays} ngày` : ''}. Bạn vui lòng thanh toán giúp chủ trọ. Cảm ơn bạn.`;
  const copy = h('button', { class: 'btn secondary' }, icon('send', 16), 'Chép tin nhắn');
  copy.addEventListener('click', () => { void navigator.clipboard.writeText(text).then(() => toast('Đã chép tin nhắn nhắc nợ'), () => toast('Trình duyệt không cho chép, hãy chọn và chép tay', 'err')); });
  const links = phone ? [
    h('a', { class: 'btn secondary', href: `https://zalo.me/${phone.replace(/\D/g, '')}`, target: '_blank', rel: 'noopener' }, 'Mở Zalo'),
    h('a', { class: 'btn secondary', href: `tel:${phone}` }, `Gọi ${phone}`),
  ] : [];
  body.append(h('div', null, h('h3', { style: 'margin-bottom:10px' }, 'Nhắc trực tiếp'),
    h('p', { class: 'muted' }, 'Khách chưa dùng ứng dụng sẽ không nhận được thông báo trong app; hãy nhắc qua Zalo hoặc điện thoại.'),
    !t ? formError('Không tải được số điện thoại, mở lại để thử lại.') : null,
    h('p', null, text), h('div', { style: 'display:flex;gap:8px;flex-wrap:wrap' }, copy, ...links)));
}

function logDialog(id: number, done: () => void): void {
  const d = openDialog('Ghi nhận xử lý công nợ');
  const err = h('div');
  const promised = input({ type: 'date' });
  const reason = input({ placeholder: 'Lý do chậm trả' });
  const note = h('textarea', { class: 'textarea', placeholder: 'Ghi chú của nhân viên' }) as HTMLTextAreaElement;
  d.body.append(err, field('Ngày khách hẹn trả', promised), field('Lý do chậm', reason), field('Ghi chú', note));
  const ok = h('button', { class: 'btn' }, 'Lưu');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    try { await api.post(`/api/debts/${id}/processing-logs`, { promisedPaymentDate: promised.value || null, delayReason: reason.value.trim() || null, staffNote: note.value.trim() || null }); d.close(); toast('Đã ghi nhận'); done(); }
    catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}

void panel;

export interface DebtInvoiceRow {
  invoiceCode: string;
  dueDate: string;
  remainingAmount: number;
  roomCode?: string;
  tenantId?: number;
  tenantName?: string;
}

export function debtInvoiceTable(rows: DebtInvoiceRow[]): HTMLElement {
  return table<DebtInvoiceRow>([
    { key: 'invoice', label: 'Hóa đơn', render: (i) => h('div', null, i.invoiceCode,
      i.roomCode ? h('div', { class: 'muted' }, i.roomCode,
        i.tenantName ? [' · ', tenantLink(i.tenantName, i.tenantId)] : null) : null) },
    { key: 'due', label: 'Hạn trả', render: (i) => date(i.dueDate) },
    { key: 'left', label: 'Còn nợ (₫)', num: true, render: (i) => money(i.remainingAmount) },
  ], rows, { empty: emptyState('Không còn hóa đơn phải trả', '') });
}

export function debtDetailsButton(title: string, rows: DebtInvoiceRow[], summary?: HTMLElement): HTMLButtonElement {
  return h('button', { class: 'btn secondary sm', onclick: () => {
    const d = openDialog(title, { drawer: true });
    if (summary) d.body.append(summary);
    d.body.append(debtInvoiceTable(rows));
    d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Đóng'));
  } }, 'Xem chi tiết');
}
