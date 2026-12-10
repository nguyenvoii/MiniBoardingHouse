import { requestBooking } from './bookings';
import { tenantGuestsSection } from './shortStays';
import { h, busy, mount } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, errText, loadSession, Page } from '../lib/api';
import { date, dateTime, money, monthLabel, isoDay } from '../lib/format';
import type { Contract, ContractDetail, ContractVersion, MaintenanceCharge, Notification, QrInfo } from '../data/types';
import { confirmDialog, dl, emptyState, field, formError, maintenanceStatusBadge, openDialog, plate, select, statusBadge, toast } from '../ui/kit';
import { signPad, ADJ, adjustmentHistoryDetail, visibleAdjustment, contractAddenda, contractError, contractVersions, overstayText } from './contracts';
import { input } from '../ui/kit';
import { invoiceAmount, invoiceMoney, invoiceStatementView, printInvoiceButton, type InvoiceStatement } from './invoiceStatementView';
import { routeLine } from '../ui/route';
import { openRepairForm, repairEstimate, type PricedItem } from './repairForm';

interface MyInvoice { invoiceId: number; invoiceCode: string; issueDate: string; dueDate: string; totalAmount: number; paidAmount: number; remainingAmount: number; paymentStatus: string }

const owed = (i: MyInvoice) => i.paymentStatus !== 'PAID' && i.paymentStatus !== 'CANCELLED';

interface MyCheckout { checkoutId: number; status: string; expectedCheckoutDate: string; actualCheckoutDate: string | null }

const CHECKOUT_TEXT: Record<string, string> = {
  PENDING: 'Đã gửi, chờ chủ trọ hẹn kiểm tra phòng',
  INSPECTING: 'Chủ trọ đang kiểm tra phòng và quyết toán cọc',
  FINALIZED: 'Đã thanh lý hợp đồng',
  CANCELLED: 'Yêu cầu đã hủy',
};

function greeting(name: string): string {
  const hour = new Date().getHours();
  const when = hour < 11 ? 'Chào buổi sáng' : hour < 14 ? 'Chào buổi trưa' : hour < 18 ? 'Chào buổi chiều' : 'Chào buổi tối';
  return `${when}, ${name.split(' ').slice(-1)[0]}`;
}

/** Còn bao nhiêu ngày tới hạn; âm là đã quá hạn. */
function daysTo(iso: string): number {
  const d = new Date(iso); d.setHours(0, 0, 0, 0);
  const t = new Date(); t.setHours(0, 0, 0, 0);
  return Math.round((d.getTime() - t.getTime()) / 86400000);
}

export async function meHomePage(view: HTMLElement): Promise<void> {
  const s = loadSession()!;
  const [invoices, contracts, checkouts] = await Promise.all([
    api.get<MyInvoice[]>('/api/me/debts/invoices'),
    api.get<Contract[]>('/api/me/contracts'),
    api.get<MyCheckout[]>('/api/me/checkout-requests').catch(() => null),
  ]);
  const due = invoices.filter(owed).sort((a, b) => a.dueDate.localeCompare(b.dueDate));
  const next = due[0];
  const total = due.reduce((a, i) => a + i.remainingAmount, 0);
  const live = contracts.find((x) => x.status === 'ACTIVE' || x.status === 'EXPIRING_SOON');
  const c = live ?? contracts[0];
  const unsigned = contracts.filter((x) => !x.digitalSignatureUrl && (x.status === 'ACTIVE' || x.status === 'EXPIRING_SOON'));
  const openCheckout = checkouts?.find((x) => x.status === 'PENDING' || x.status === 'INSPECTING');
  const doneCheckout = checkouts?.find((x) => x.status === 'FINALIZED');

  // Câu mở đầu nói thẳng việc cần làm, không bắt khách đọc bảng
  const headline = next
    ? daysTo(next.dueDate) < 0 ? `Bạn có hóa đơn quá hạn ${-daysTo(next.dueDate)} ngày.`
      : daysTo(next.dueDate) === 0 ? 'Hóa đơn của bạn đến hạn hôm nay.'
      : `Hóa đơn tiếp theo đến hạn sau ${daysTo(next.dueDate)} ngày.`
    : 'Bạn đã trả đủ tiền phòng.';

  const bill = next
    ? h('section', { class: 'panel bill-card' },
        h('div', { style: 'display:flex;justify-content:space-between;align-items:center;gap:8px' }, h('span', { style: 'font-weight:650' }, 'Tiền phòng cần trả'), statusBadge(next.paymentStatus)),
        h('div', { class: 'amount' }, money(next.remainingAmount), h('small', null, '₫')),
        h('p', { class: 'muted' }, `Hóa đơn ${next.invoiceCode} · hạn ${date(next.dueDate)}`),
        due.length > 1 ? h('p', { class: 'muted' }, `Còn ${due.length - 1} hóa đơn khác chưa trả, tổng cộng ${money(total)} ₫`) : null,
        h('button', { class: 'btn lg block', onclick: (e: Event) => payQr(next, e.currentTarget as HTMLElement, () => void meHomePage(view)) }, icon('qr', 20), 'Trả bằng mã QR'),
        h('p', { class: 'muted', style: 'font-size:13px' }, 'Mở ứng dụng ngân hàng, quét mã, giữ nguyên nội dung chuyển khoản. Hóa đơn tự cập nhật sau khi chủ trọ nhận được tiền.'))
    : h('section', { class: 'panel bill-card' }, h('span', { class: 'st ok', style: 'align-self:flex-start' }, icon('check', 14), 'Không còn khoản nợ'),
        h('div', { class: 'amount' }, '0', h('small', null, '₫')), h('p', { class: 'muted' }, 'Hóa đơn tháng sau sẽ hiện ở đây khi chủ trọ phát hành.'));

  // Hành trình của khách trong nhà trọ: tới đâu rồi, bước tiếp theo là gì
  const stage = doneCheckout ? 3 : openCheckout ? 2 : 1;
  const journey = h('section', { class: 'panel', style: 'padding:18px 20px' },
    h('h2', { style: 'font-size:16px;margin-bottom:16px' }, 'Hành trình ở trọ của bạn'),
    routeLine([
      { name: 'Nhận phòng', sub: c ? date(c.startDate) : '–', state: c ? 'done' : 'current' },
      { name: 'Đang ở', sub: c ? `đến ${date(c.endDate)}` : '–', state: stage === 1 ? 'current' : 'done' },
      { name: 'Báo trả phòng', sub: !checkouts ? 'Chưa tải được' : openCheckout ? 'Đang xử lý' : doneCheckout ? 'Xong' : 'Khi bạn cần', state: stage === 2 ? 'current' : stage === 3 ? 'done' : 'todo' },
      { name: 'Nhận lại cọc', sub: doneCheckout ? 'Đã thanh lý' : '–', state: stage === 3 ? 'done' : 'todo' },
    ]),
    !checkouts ? h('div', null, formError('Không tải được yêu cầu trả phòng.'), h('button', { class: 'btn secondary sm', onclick: () => meHomePage(view) }, 'Thử lại')) : openCheckout
      ? h('div', { class: 'route-next' }, icon('route', 20), h('p', null, h('b', null, `Báo trả phòng ngày ${date(openCheckout.expectedCheckoutDate)}. `), CHECKOUT_TEXT[openCheckout.status] ?? ''))
      : live && !doneCheckout
        ? h('div', { class: 'route-next' }, icon('info', 20), h('p', { style: 'flex:1' }, 'Sắp chuyển đi? Báo trước để chủ trọ hẹn kiểm tra phòng và hoàn tiền cọc.'),
            h('button', { class: 'btn secondary sm', onclick: () => requestCheckout(live, () => void meHomePage(view)) }, icon('logout', 14), 'Báo trả phòng'))
        : null,
  );

  const recent = invoices.slice().sort((a, b) => b.dueDate.localeCompare(a.dueDate)).slice(0, 4);
  const history = h('section', { class: 'panel panel-flush' },
    h('div', { class: 'panel-head' }, h('h2', null, 'Hóa đơn gần đây'), h('a', { class: 'btn ghost sm', href: '#/me/invoices' }, 'Xem tất cả')),
    recent.length ? h('div', null, ...recent.map((i) => h('div', { class: 'list-row' },
        h('div', { class: 'grow' }, h('b', { class: 'money' }, `${money(i.totalAmount)} ₫`), h('span', null, `${i.invoiceCode} · hạn ${date(i.dueDate)}`)), statusBadge(i.paymentStatus))))
      : emptyState('Chưa có hóa đơn', 'Hóa đơn hàng tháng sẽ hiện ở đây khi chủ trọ phát hành.'));

  const room = c
    ? h('section', { class: 'panel' }, h('div', { class: 'panel-head' }, h('h2', null, 'Phòng của bạn'), statusBadge(c.status)),
        h('div', { class: 'panel-body' }, h('div', { style: 'display:flex;gap:12px;align-items:center;margin-bottom:12px' }, plate(c.roomCode, 'lg'), h('span', { class: 'muted' }, `Hết hạn ${date(c.endDate)}`)),
          dl([['Giá thuê', `${money(c.monthlyRentPrice)} ₫/tháng`], ['Tiền cọc', `${money(c.depositAmount)} ₫`], ['Hạn trả mỗi kỳ', `ngày ${c.paymentDueDay}`]])))
    : null;

  const shortcuts = h('section', { class: 'panel panel-flush' },
    unsigned.length ? h('a', { class: 'list-row', href: '#/me/contracts', style: 'background:var(--warn-bg)' }, icon('sign', 22), h('div', { class: 'grow' }, h('b', null, 'Hợp đồng chờ bạn ký'), h('span', null, unsigned[0].contractCode)), icon('right', 18)) : null,
    h('a', { class: 'list-row', href: '#/me/support' }, icon('wrench', 22), h('div', { class: 'grow' }, h('b', null, 'Báo sự cố trong phòng'), h('span', null, 'Điện, nước, máy lạnh, ổ khóa...')), icon('right', 18)),
    h('a', { class: 'list-row', href: '#/me/contracts' }, icon('file', 22), h('div', { class: 'grow' }, h('b', null, 'Xem hợp đồng'), h('span', null, 'Điều khoản, tiền cọc, hạn trả')), icon('right', 18)));

  mount(view,
    h('div', { class: 'me-hello' }, h('h2', null, greeting(s.name)), h('p', { class: 'muted' }, headline)),
    h('div', { class: 'me-grid' },
      h('div', { class: 'stack' }, bill, journey, history),
      h('div', { class: 'stack' }, room, shortcuts),
    ),
  );
}

function requestCheckout(c: Contract, done: () => void): void {
  const d = openDialog('Báo trả phòng', { width: 440 });
  const err = h('div');
  const tomorrow = isoDay(1);
  const when = h('input', { type: 'date', class: 'input', min: isoDay(), value: tomorrow }) as HTMLInputElement;
  d.body.append(err,
    h('p', null, `Phòng ${c.roomCode}. Chủ trọ sẽ hẹn giờ kiểm tra phòng cùng bạn, trừ các khoản còn nợ hoặc hư hỏng (nếu có) vào tiền cọc ${money(c.depositAmount)} ₫ rồi hoàn phần còn lại. Tiền phòng vẫn được tính cho đến ngày trả phòng thực tế, nên hãy chọn đúng ngày bạn dọn đi.`),
    field('Ngày bạn dự định trả phòng', when, 'Báo trước càng sớm càng dễ sắp xếp'));
  const ok = h('button', { class: 'btn' }, 'Gửi báo trả phòng');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Để sau'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    try { await api.post('/api/me/checkout-requests', { contractId: c.contractId, expectedCheckoutDate: when.value }); d.close(); toast('Đã gửi báo trả phòng'); done(); }
    catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}

async function openMyInvoice(i: MyInvoice): Promise<void> {
  const path = `/api/me/invoices/${i.invoiceId}`;
  let statement: InvoiceStatement;
  try {
    statement = await api.get<InvoiceStatement>(`${path}/statement`);
  } catch (e) {
    toast(`Không tải được phiếu thu. ${errText(e)}`, 'err');
    return;
  }
  const d = openDialog(`Hóa đơn ${i.invoiceCode}`, { width: 460 });
  const lateDays = owed(i) ? Math.floor((Date.parse(isoDay()) - Date.parse(i.dueDate)) / 86_400_000) : 0;
  if (lateDays > 0) d.body.append(h('p', { class: 'st danger', role: 'status' }, `Quá hạn ${lateDays} ngày so với hạn ${date(i.dueDate)}`));
  d.body.append(invoiceStatementView(statement));
  const pays = h('div', null, h('span', { class: 'muted' }, 'Đang tải lịch sử thanh toán…'));
  d.body.append(h('section', null, h('h3', { style: 'margin:10px 0 6px' }, 'Lịch sử thanh toán'), pays));
  const PAY_METHOD: Record<string, string> = { CASH: 'tiền mặt', BANK_TRANSFER: 'chuyển khoản', QR_CODE: 'mã QR', GATEWAY: 'cổng thanh toán', PREPAYMENT: 'trừ vào số dư' };
  void api.get<Array<{ id: number; method: string | null; status: string | null; amount: number; paidAt: string | null }>>(`/api/me/debts/invoices/${i.invoiceId}/payments`).then((l) => {
    pays.replaceChildren(l.length ? h('ul', { style: 'margin:0;padding-left:18px' }, ...l.map((x) => h('li', null, `${money(x.amount)} ₫ · ${PAY_METHOD[x.method ?? ''] ?? x.method ?? ''}${x.paidAt ? ` · ${dateTime(x.paidAt)}` : ''}${x.status && x.status !== 'SUCCESS' ? ' · chờ chủ trọ xác nhận' : ''}`))) : h('p', { class: 'muted', style: 'margin:0' }, 'Chưa có khoản thanh toán nào.'));
  }).catch((e) => pays.replaceChildren(formError(errText(e))));
  d.foot.append(printInvoiceButton(`${path}/print`), h('button', { class: 'btn', onclick: d.close }, 'Đóng'));
}

function openHistory(code: string, d0: ContractDetail): void {
  const hist = d0.adjustments.filter(visibleAdjustment);
  const d = openDialog(`Lịch sử hợp đồng ${code}`, { width: 480 });
  d.body.append(hist.length
    ? h('ol', { class: 'timeline' }, ...hist.map((a) => h('li', null, h('span', { class: 'pip' }),
        h('div', null, h('b', null, ADJ[a.adjustmentType] ?? a.adjustmentType), h('span', null, adjustmentHistoryDetail(a))))))
    : h('p', { class: 'muted' }, 'Hợp đồng chưa có thay đổi nào kể từ lúc lập.'));
  d.foot.append(h('button', { class: 'btn', onclick: d.close }, 'Đóng'));
}

/** Trả bằng QR: mở thẳng màn "đang chờ chuyển khoản"; tiền về thì SePay tự gạch hóa đơn và màn này chuyển xanh. */
async function payQr(inv: MyInvoice, btn: HTMLElement, reload: () => void): Promise<void> {
  await busy(btn, async () => {
    let q: QrInfo;
    try { q = await api.post<QrInfo>('/api/me/payments/qr', { invoiceId: inv.invoiceId, method: 'QR_CODE' }); }
    catch (e) { toast(errText(e), 'err'); return; }
    waitingDialog(inv, q, reload);
  });
}

function copyButton(text: string, label: string): HTMLElement {
  const b = h('button', { class: 'btn secondary sm', type: 'button', 'aria-label': `Chép ${label}` }, icon('check', 14), 'Chép');
  b.addEventListener('click', async () => {
    try { await navigator.clipboard.writeText(text); toast(`Đã chép ${label}`); } catch { toast('Không chép được, hãy chép tay', 'err'); }
  });
  return b;
}

function waitingDialog(inv: MyInvoice, q: QrInfo, reload: () => void): void {
  let timer: number | undefined;
  const d = openDialog('Chờ chuyển khoản', { width: 440, onClose: () => { window.clearInterval(timer); reload(); } });
  const state = h('div', { role: 'status', 'aria-live': 'polite', style: 'padding:10px 12px;border-radius:10px;background:var(--primary-faint);display:flex;gap:10px;align-items:center' },
    icon('clock', 18), h('span', null, q.autoConfirm
      ? 'Đang chờ chuyển khoản. Tiền về là hóa đơn tự chuyển sang đã trả, bạn không cần làm gì thêm.'
      : 'Đang chờ chuyển khoản. Chủ trọ sẽ xác nhận khi nhận được tiền, hóa đơn sẽ tự cập nhật.'));
  const row = (...nodes: Array<Node | string>) => h('span', { style: 'display:inline-flex;gap:8px;align-items:center;flex-wrap:wrap' }, ...nodes);
  const pay = h('div', { class: 'stack' },
    h('div', { class: 'qr-box' }, q.qrImageUrl ? h('img', { src: q.qrImageUrl, alt: 'Mã QR chuyển khoản' }) : h('p', { class: 'muted' }, 'Chủ trọ chưa tải ảnh QR. Hãy chuyển khoản theo thông tin bên dưới.')),
    dl([['Số tiền', row(h('b', null, `${money(q.payment.amountPaid)} ₫`), copyButton(String(q.payment.amountPaid), 'số tiền'))],
      ['Ngân hàng', q.bankName], ['Chủ tài khoản', q.accountHolder],
      ['Số tài khoản', row(q.accountNumber, copyButton(q.accountNumber, 'số tài khoản'))],
      ['Nội dung', row(h('span', { class: 'plate' }, q.transferContent), copyButton(q.transferContent, 'nội dung'))]]),
    h('p', { class: 'muted' }, 'Chuyển đúng số tiền và giữ nguyên nội dung để hệ thống tự nhận. Bạn có thể đóng cửa sổ này: hóa đơn vẫn báo "Đang chờ chuyển khoản" và bạn mở lại mã QR được.'));
  d.body.append(state, pay,
    h('button', { class: 'link-btn', type: 'button', onclick: () => supportDialog(inv) }, 'Chuyển nhầm hoặc chưa được ghi nhận? Báo hỗ trợ'));

  const paidNow = async (): Promise<boolean> => {
    const fresh = (await api.get<MyInvoice[]>('/api/me/debts/invoices')).find((i) => i.invoiceId === inv.invoiceId);
    return !!fresh && (fresh.paymentStatus === 'PAID' || fresh.paidAmount > (inv.paidAmount ?? 0));
  };
  const success = () => {
    window.clearInterval(timer);
    d.body.replaceChildren(h('div', { class: 'stack', style: 'align-items:center;text-align:center;padding:18px 0' },
      h('span', { style: 'color:var(--primary)' }, icon('check', 44)),
      h('h3', null, 'Đã nhận tiền'),
      h('p', null, `Hóa đơn ${inv.invoiceCode} đã được ghi nhận thanh toán. Cảm ơn bạn!`)));
    d.foot.replaceChildren(h('button', { class: 'btn', onclick: d.close }, 'Xong'));
  };
  const done = h('button', { class: 'btn' }, icon('check', 16), 'Tôi đã chuyển xong');
  done.addEventListener('click', () => busy(done, async () => {
    try {
      if (await paidNow()) { success(); return; }
      if (q.autoConfirm) { toast('Chưa thấy tiền về. Ngân hàng thường báo trong vài chục giây, bạn đợi chút rồi bấm lại.', 'err'); return; }
      toast('Đã ghi nhận. Hóa đơn sẽ chuyển sang đã trả khi chủ trọ xác nhận.');
      d.close();
    } catch (e) { toast(errText(e), 'err'); }
  }));
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Để sau'), done);
  if (q.autoConfirm) timer = window.setInterval(() => { void paidNow().then((ok) => { if (ok) success(); }).catch(() => undefined); }, 4000);
}

/** Chuyển nhầm số tiền, nhầm nội dung hoặc chuyển rồi mà hóa đơn chưa đổi: báo cho chủ trọ, không tự chuyển lại. */
function supportDialog(inv: MyInvoice): void {
  const d = openDialog('Hỗ trợ chuyển khoản', { width: 440 });
  const err = h('div');
  const msg = h('textarea', { class: 'textarea', maxlength: '500', placeholder: 'Ví dụ: Em chuyển 3.000.000 lúc 9h20 từ Vietcombank nhưng nhập nhầm nội dung', 'aria-label': 'Mô tả vấn đề' }) as HTMLTextAreaElement;
  d.body.append(err,
    h('p', null, `Hóa đơn ${inv.invoiceCode}. Nếu đã chuyển nhầm số tiền, nhầm nội dung hoặc chuyển rồi mà hóa đơn chưa đổi sau vài phút, hãy mô tả để chủ trọ đối chiếu sao kê.`),
    h('p', { class: 'muted' }, 'Đừng chuyển lại lần nữa khi chưa hỏi chủ trọ. Giữ ảnh chụp màn hình chuyển khoản để chủ trọ kiểm tra.'),
    field('Mô tả (thời gian, số tiền, ngân hàng)', msg));
  const send = h('button', { class: 'btn' }, 'Gửi cho chủ trọ');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Đóng'), send);
  send.addEventListener('click', () => busy(send, async () => {
    err.replaceChildren();
    if (msg.value.trim().length < 5) { err.replaceChildren(formError('Hãy mô tả vấn đề (ít nhất 5 ký tự): chuyển lúc mấy giờ, số tiền, ngân hàng nào.')); msg.focus(); return; }
    try {
      await api.post('/api/me/payments/report', { invoiceId: inv.invoiceId, message: msg.value.trim() });
      d.close(); toast('Đã gửi cho chủ trọ. Chủ trọ sẽ đối chiếu và liên hệ bạn.');
    } catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}

export async function meInvoicesPage(view: HTMLElement): Promise<void> {
  const [all, pendingList] = await Promise.all([api.get<MyInvoice[]>('/api/me/debts/invoices'),
    api.get<Array<{ invoiceId: number }>>('/api/me/payments/pending').catch(() => [])]);
  const list = all.filter((i) => i.paymentStatus !== 'CANCELLED');
  const waiting = new Set(pendingList.map((p) => p.invoiceId));
  const reload = () => void meInvoicesPage(view);
  const due = list.filter(owed);
  mount(view,
    h('h2', null, 'Hóa đơn của tôi'),
    due.length ? h('p', { class: 'muted' }, `${due.length} hóa đơn còn nợ · Tổng cộng `, h('b', { class: 'money' },
      invoiceMoney(due.reduce((total, invoice) => total + invoice.remainingAmount, 0)))) : null,
    list.length
      ? h('section', { class: 'panel panel-flush' }, ...[...list].sort((a, b) => Number(owed(b)) - Number(owed(a)) || a.dueDate.localeCompare(b.dueDate)).map((i) => h('div', { class: 'inv-row' },
          h('div', { class: 'inv-top' }, h('b', { class: 'money', style: 'font-size:18px' }, invoiceMoney(i.totalAmount)), statusBadge(i.paymentStatus)),
          h('span', { class: 'muted' }, `${i.invoiceCode} · hạn ${date(i.dueDate)}`),
          h('button', { class: 'btn secondary', onclick: () => void openMyInvoice(i) }, icon('receipt', 16), 'Xem chi tiết các khoản'),
          owed(i) ? h('span', { class: 'muted' }, `Đã thanh toán ${invoiceMoney(i.paidAmount ?? 0)} · Còn nợ ${invoiceMoney(i.remainingAmount)}`) : null,
          owed(i) && waiting.has(i.invoiceId) ? h('span', { class: 'st wait' }, icon('clock', 14), 'Đang chờ chuyển khoản') : null,
          owed(i) ? h('button', { class: 'btn block', onclick: (e: Event) => payQr(i, e.currentTarget as HTMLElement, reload) }, icon('qr', 16),
            waiting.has(i.invoiceId) ? 'Mở lại mã QR và nội dung chuyển khoản' : `Trả ${invoiceMoney(i.remainingAmount)} bằng QR`) : null)))
      : h('section', { class: 'panel' }, emptyState('Chưa có hóa đơn', 'Hóa đơn hàng tháng sẽ hiện ở đây khi chủ trọ phát hành.')),
    receiptsBox(),
  );
}

export async function meContractsPage(view: HTMLElement): Promise<void> {
  const list = await api.get<Contract[]>('/api/me/contracts');
  const refresh = () => void meContractsPage(view).catch((e) => toast(contractError(e), 'err'));
  view.replaceChildren(
    h('h2', null, 'Hợp đồng của tôi'),
    myRoomsBox(),
    list.length ? h('div', { class: 'stack' }, ...list.map((c) => {
      const path = `/api/me/contracts/${c.contractId}`;
      const ready = c.status === 'PENDING_TENANT_SIGN';
      const legacySign = !c.digitalSignatureUrl && ['ACTIVE', 'EXPIRING_SOON'].includes(c.status);
      const historyDialog = (title: string, render: (close: () => void) => HTMLElement) => {
        const d = openDialog(`${title} · ${c.contractCode}`, { width: 600 });
        d.body.append(render(d.close));
        d.foot.append(h('button', { class: 'btn', onclick: d.close }, 'Đóng'));
      };
      const sign = h('button', { class: 'btn lg block' }, icon('sign', 20), 'Ký hợp đồng');
      sign.addEventListener('click', () => busy(sign, async () => {
        if (!ready) {
          signPad(`${path}/sign`, 'Ký hợp đồng', refresh, { field: 'file', confirm: true });
          return;
        }
        try {
          const versions = await api.get<ContractVersion[]>(`${path}/versions`);
          const current = versions[0];
          if (!current || current.versionNo !== c.version) {
            toast('Phiên bản hợp đồng đã thay đổi. Hãy xem bản mới trước khi ký.', 'err');
            refresh();
            return;
          }
          signPad(`${path}/sign`, `Ký hợp đồng · Phiên bản ${current.versionNo}`, refresh,
            { field: 'file', confirm: true, versionNo: current.versionNo, content: current.contentSnapshot });
        } catch (e) { toast(contractError(e), 'err'); }
      }));
      return h('section', { class: 'panel' },
        h('div', { class: 'panel-head' },
          h('div', { style: 'display:flex;gap:10px;align-items:center' }, plate(c.roomCode), h('b', null, c.contractCode)), statusBadge(c.status)),
        h('div', { class: 'panel-body stack', style: 'gap:14px' },
          dl([['Thời hạn', `${date(c.startDate)} – ${date(c.endDate)}`], ['Giá thuê', `${money(c.monthlyRentPrice)} ₫/tháng`],
            ['Tiền cọc', `${money(c.depositAmount)} ₫`], ['Hạn trả mỗi kỳ', `ngày ${c.paymentDueDay}`], ['Phạt trễ hạn', `${money(c.lateFeePerDay ?? 0)} ₫/ngày`]]),
          c.status === 'EXPIRED' ? h('span', { class: 'st danger', style: 'align-self:flex-start' }, icon('alert', 14), overstayText(c)) : null,
          c.status === 'CHANGE_REQUESTED' ? h('p', null, 'Đang chờ chủ trọ sửa theo yêu cầu của bạn') : null,
          c.status === 'PENDING_LANDLORD_SIGN' ? h('p', null, 'Bạn đã ký, đang chờ chủ trọ ký') : null,
          ready || legacySign ? sign : null,
          ready ? h('button', { class: 'btn secondary block', onclick: () => requestContractChange(path, refresh) }, 'Yêu cầu sửa') : null,
          h('div', { style: 'display:flex;gap:8px;flex-wrap:wrap' },
            h('button', { class: 'btn secondary', onclick: () => historyDialog('Phiên bản', () => contractVersions(path)) }, 'Phiên bản'),
            h('button', { class: 'btn secondary', onclick: () => historyDialog('Phụ lục', (close) => contractAddenda(path, true, () => { close(); refresh(); })) }, 'Phụ lục')),
          h('button', { class: 'btn secondary block', onclick: async () => {
            try { openHistory(c.contractCode, await api.get<ContractDetail>(path)); }
            catch (e) { toast(contractError(e), 'err'); }
          } }, 'Xem lịch sử thay đổi')));
    })) : h('section', { class: 'panel' }, emptyState('Chưa có hợp đồng', 'Hợp đồng sẽ hiện ở đây sau khi chủ trọ gửi cho bạn.')),
  );
}

function requestContractChange(path: string, done: () => void): void {
  const d = openDialog('Yêu cầu sửa hợp đồng');
  const err = h('div');
  const clause = h('textarea', { class: 'textarea', maxlength: 1000, required: true }) as HTMLTextAreaElement;
  const reason = h('textarea', { class: 'textarea', maxlength: 500, required: true }) as HTMLTextAreaElement;
  d.body.append(err, field('Điều khoản muốn sửa', clause), field('Lý do', reason));
  const send = h('button', { class: 'btn' }, 'Gửi yêu cầu');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), send);
  send.addEventListener('click', () => busy(send, async () => {
    if (!clause.value.trim() || !reason.value.trim()) { err.replaceChildren(formError('Nhập điều khoản muốn sửa và lý do.')); return; }
    try {
      await api.post(`${path}/change-request`, { clauseText: clause.value.trim(), reason: reason.value.trim() });
      d.close(); toast('Đã gửi yêu cầu sửa hợp đồng'); done();
    } catch (e) { err.replaceChildren(formError(contractError(e))); }
  }));
}

export async function meNotificationsPage(view: HTMLElement): Promise<void> {
  const r = await api.get<Page<Notification>>('/api/me/notifications?size=30');
  const action = (label: string, apply: () => Promise<unknown>, removeTitle?: string) => {
    const button = h('button', { class: 'btn ghost sm' }, label);
    button.addEventListener('click', () => busy(button, async () => {
      try {
        if (removeTitle === undefined) await apply();
        else {
          if (!await confirmDialog('Xóa thông báo', `Xóa “${removeTitle}” khỏi hộp thông báo của bạn.`, 'Xóa thông báo', true, apply)) return;
          toast('Đã xóa thông báo');
        }
        await meNotificationsPage(view);
      }
      catch (e) { toast(errText(e), 'err'); }
    }));
    return button;
  };
  const readAll = action('Đánh dấu đã đọc hết', () => api.patch('/api/me/notifications/read-all'));
  view.replaceChildren(
    h('div', { style: 'display:flex;justify-content:space-between;align-items:center' }, h('h2', null, 'Thông báo'), r.items.some((n) => !n.isRead) ? readAll : null),
    r.items.length
      ? h('section', { class: 'panel panel-flush' }, ...r.items.map((n) => h('div', { class: 'list-row', style: n.isRead ? '' : 'background:var(--primary-faint)' },
          h('div', { class: 'grow' }, h('b', null, n.title), h('span', { style: 'display:block' }, n.content), h('span', null, dateTime(n.createdAt))),
          h('div', { class: 'stack' },
            n.isRead
              ? action('Xóa', () => api.del('/api/me/notifications/' + n.userNotificationId), n.title)
              : action('Đánh dấu đã đọc', () => api.patch(`/api/me/notifications/${n.userNotificationId}/read`))))))
      : h('section', { class: 'panel' }, emptyState('Chưa có thông báo', 'Hóa đơn mới, nhắc hạn và xác nhận thanh toán sẽ hiện ở đây.')),
  );
}

void monthLabel;

// ------------------------------------------------------------------ hỗ trợ: báo sự cố, theo dõi, đánh giá
const SUPPORT_CATEGORIES: Array<[string, string]> = [
  ['ELECTRIC_ISSUE', 'Điện: mất điện, chập, nhảy aptomat'], ['WATER_ISSUE', 'Nước: yếu, rò rỉ, tắc'], ['AIR_CONDITIONER', 'Máy lạnh'],
  ['DOOR_LOCK', 'Cửa, ổ khóa'], ['INTERNET', 'Mạng Internet'], ['METER_CHECK', 'Nghi ngờ công tơ tính sai'], ['OTHER_INCIDENT', 'Sự cố khác'],
];
interface MyTicket extends MaintenanceCharge { requestId: number; roomCode: string; category: string; description: string; priority: string; status: string; createdAt: string; pricedItems?: PricedItem[]; estimatedCost?: number | null;
  log: { resolutionNotes: string | null; tenantRating: number | null } | null }

function repairChargeNote(t: MyTicket): string | null {
  if (t.status === 'REJECTED') return t.rejectReason ? `Lý do từ chối: ${t.rejectReason}` : null;
  // Chỉ nói về ai chịu phí khi đã sửa xong và có chi phí thật; trước đó ghi chú còn sớm và có thể đổi
  if (!['RESOLVED', 'CLOSED'].includes(t.status) || !(Number(t.repairCost) > 0)) return null;
  if (t.chargeTo === 'LANDLORD') return 'Chủ trọ chịu';
  if (t.chargeTo !== 'TENANT') return null;
  if (!t.chargeConfirmed) return 'Chờ chủ trọ xác nhận chi phí';
  return t.repairCost != null ? `Khách chịu ${invoiceAmount(t.repairCost)} đ, sẽ cộng vào hóa đơn tháng` : null;
}

interface MyEquip { equipmentRequestId: number; roomCode: string; equipmentName: string; requestType: string; estimatedMonthlyFee: number | null; status: string; note: string | null }
const EQ_LABEL: Record<string, [string, string]> = { PENDING: ['Chờ chủ trọ duyệt', 'warn'], APPROVED: ['Đã duyệt, chờ lắp đặt', 'info'], REJECTED: ['Bị từ chối', 'off'], INSTALLED: ['Đã lắp đặt, tính phụ phí hàng tháng', 'ok'], REMOVED: ['Đã tháo', 'off'] };

export async function meSupportPage(view: HTMLElement): Promise<void> {
  const list = await api.get<MyTicket[]>('/api/me/maintenance-requests');
  const equip = await api.get<MyEquip[]>('/api/me/equipment-requests').catch(() => null);
  const refresh = () => void meSupportPage(view).catch((e) => toast(errText(e), 'err'));
  const booking = h('button', { class: 'btn secondary block', onclick: () => requestBooking() }, 'Gửi yêu cầu thuê phòng');
  const send = h('button', { class: 'btn lg block', onclick: () => openRepairForm(true, refresh) }, icon('plus', 20), 'Báo sự cố');
  const guests = await tenantGuestsSection(refresh);
  mount(view,
    h('h2', null, 'Hỗ trợ'),
    send,
    h('button', { class: 'btn secondary block', onclick: () => newEquipment(refresh) }, icon('plus', 20), 'Xin lắp hoặc dùng thêm thiết bị'),
    booking,
    guests,
    !equip ? h('p', { role: 'alert' }, 'Không tải được yêu cầu thiết bị, thử lại.') : equip.length ? h('section', { class: 'panel panel-flush' }, h('h3', { style: 'padding:12px 16px 0' }, 'Yêu cầu thiết bị của bạn'), ...equip.map((q) => h('div', { class: 'inv-row' },
      h('div', { class: 'inv-top' }, h('b', null, q.equipmentName), (() => { const [l, tone] = EQ_LABEL[q.status] ?? [q.status, 'off']; return h('span', { class: `st ${tone}` }, l); })()),
      h('span', { class: 'muted' }, `Phòng ${q.roomCode} · ${q.requestType === 'INSTALL' ? 'Lắp mới' : 'Dùng thêm'}${q.estimatedMonthlyFee ? ` · phí dự kiến ${money(q.estimatedMonthlyFee)} ₫/tháng` : ''}`),
      q.note ? h('span', { class: 'muted' }, `Ghi chú của chủ trọ: ${q.note}`) : null))) : null,
    list.length
      ? h('section', { class: 'panel panel-flush' }, ...list.map((t) => {
        const chargeNote = repairChargeNote(t);
        return h('div', { class: 'inv-row' },
          h('div', { class: 'inv-top' }, h('b', null, SUPPORT_CATEGORIES.find((c) => c[0] === t.category)?.[1] ?? t.category), maintenanceStatusBadge(t.status)),
          h('span', null, t.description),
          h('span', { class: 'muted' }, `Phòng ${t.roomCode} · ${dateTime(t.createdAt)}`),
          t.status === 'REJECTED' ? null : repairEstimate(t.pricedItems, t.estimatedCost, true),
          t.repairCost != null ? h('span', null, `Chi phí thực tế ${invoiceMoney(t.repairCost)}`) : null,
          chargeNote ? h('span', null, chargeNote) : null,
          t.log?.resolutionNotes ? h('span', { class: 'muted' }, `Kết quả: ${t.log.resolutionNotes}`) : null,
          t.status === 'RESOLVED' || t.status === 'CLOSED'
            ? (t.log?.tenantRating ? h('span', { class: 'st ok', style: 'align-self:flex-start' }, `Bạn đã đánh giá ${t.log.tenantRating}/5 sao`) : h('button', { class: 'btn secondary', onclick: () => rate(t.requestId, refresh) }, 'Đánh giá chất lượng xử lý'))
            : null);
      }))
      : h('section', { class: 'panel' }, emptyState('Chưa có yêu cầu nào', 'Điện nước hư, máy lạnh, ổ khóa... bấm Báo sự cố, chủ trọ sẽ phân công người xử lý.')),
  );
}

function rate(id: number, done: () => void): void {
  const d = openDialog('Đánh giá chất lượng xử lý');
  const stars = select([['5', '5 sao: rất hài lòng'], ['4', '4 sao'], ['3', '3 sao'], ['2', '2 sao'], ['1', '1 sao: không hài lòng']]);
  d.body.append(field('Mức độ hài lòng', stars));
  const ok = h('button', { class: 'btn' }, 'Gửi đánh giá');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    try { await api.post(`/api/me/maintenance-requests/${id}/rating`, { rating: Number(stars.value) }); d.close(); toast('Cảm ơn bạn đã đánh giá'); done(); } catch (e) { toast(errText(e), 'err'); }
  }));
}

function newEquipment(done: () => void): void {
  const d = openDialog('Xin lắp hoặc dùng thêm thiết bị');
  const err = h('div');
  const kind = select([['INSTALL', 'Lắp thiết bị mới trong phòng'], ['EXTRA_USAGE', 'Dùng thêm thiết bị (tính thêm phí)']]);
  const cat = select([['', 'Không chọn nhóm']]);
  void api.get<Array<{ categoryId: number; categoryName: string }>>('/api/me/incident-categories?type=EQUIPMENT').then((l) => l.forEach((c) => cat.append(new Option(c.categoryName, String(c.categoryId))))).catch(() => undefined);
  const name = input({ placeholder: 'Ví dụ: Tủ lạnh mini, máy giặt', maxlength: '100', 'aria-label': 'Tên thiết bị' });
  const fee = input({ type: 'number', min: '0', step: '1000', placeholder: 'Nếu đã thỏa thuận', class: 'input num-in', 'aria-label': 'Phí dự kiến mỗi tháng' });
  d.body.append(err, field('Loại yêu cầu', kind), field('Nhóm thiết bị', cat), field('Tên thiết bị', name), field('Phí dự kiến mỗi tháng (₫, không bắt buộc)', fee));
  const ok = h('button', { class: 'btn' }, 'Gửi yêu cầu');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    if (!name.value.trim()) { err.replaceChildren(formError('Nhập tên thiết bị.')); return; }
    try { await api.post('/api/me/equipment-requests', { requestType: kind.value, categoryId: cat.value ? Number(cat.value) : null, equipmentName: name.value.trim(), estimatedMonthlyFee: fee.value ? Number(fee.value) : null }); d.close(); toast('Đã gửi yêu cầu, chờ chủ trọ duyệt'); done(); }
    catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}

// ------------------------------------------------------------------ UC90: biên nhận của tôi
interface MyReceipt { voucherId: number; voucherCode: string; invoiceCode: string; voucherType: string; amount: number; createdAt: string }

function receiptsBox(): HTMLElement {
  const box = h('section', { class: 'panel panel-flush' }, h('p', { class: 'muted', style: 'padding:12px 16px' }, 'Đang tải biên nhận…'));
  void api.get<MyReceipt[]>('/api/me/receipts').then((l) => {
    box.replaceChildren(h('h3', { style: 'padding:12px 16px 0' }, 'Biên nhận đã nhận'), ...(l.length ? l.map((r) => h('div', { class: 'inv-row' },
      h('div', { class: 'inv-top' }, h('b', null, r.voucherCode), h('b', { class: 'money' }, `${money(r.amount)} ₫`)),
      h('span', { class: 'muted' }, `Hóa đơn ${r.invoiceCode} · ${dateTime(r.createdAt)}`),
      h('button', { class: 'btn secondary', onclick: async () => {
        const s = loadSession();
        const res = await fetch(`/api/me/receipts/${r.voucherId}/print`, { headers: s ? { Authorization: `Bearer ${s.token}` } : {} });
        if (!res.ok) { toast(`Không mở được biên nhận (lỗi ${res.status}).`, 'err'); return; }
        window.open(URL.createObjectURL(new Blob([await res.text()], { type: 'text/html' })), '_blank');
      } }, icon('print', 16), 'Xem và in biên nhận'))) : [h('p', { class: 'muted', style: 'padding:0 16px 12px' }, 'Chưa có biên nhận nào. Biên nhận hiện ở đây sau khi chủ trọ lập phiếu thu.')]));
  }).catch((e) => box.replaceChildren(formError(errText(e))));
  return box;
}

// ------------------------------------------------------------------ UC36: phòng của tôi và người ở cùng
interface MyRoom { roomId: number; roomCode: string; areaSqm: number; maxOccupants: number; contractCode: string; residents: Array<{ fullName: string; relationshipWithPrimary: string | null }> }

export function myRoomsBox(): HTMLElement {
  const box = h('section', { class: 'panel' }, h('p', { class: 'muted' }, 'Đang tải thông tin phòng…'));
  void api.get<MyRoom[]>('/api/me/rooms').then((l) => {
    box.replaceChildren(...(l.length ? l.map((r) => h('div', { class: 'panel-body stack', style: 'gap:10px' },
      h('div', { style: 'display:flex;gap:10px;align-items:center' }, plate(r.roomCode, 'lg'), h('span', { class: 'muted' }, `Hợp đồng ${r.contractCode}`)),
      dl([['Diện tích', `${r.areaSqm} m²`], ['Số người tối đa', String(r.maxOccupants)], ['Người ở cùng', r.residents.length ? r.residents.map((x) => `${x.fullName}${x.relationshipWithPrimary ? ` (${x.relationshipWithPrimary})` : ''}`).join(', ') : 'Chưa khai báo']]))) : [emptyState('Chưa có phòng', 'Thông tin phòng hiện ở đây khi bạn có hợp đồng.')]));
  }).catch((e) => box.replaceChildren(formError(errText(e))));
  return box;
}
