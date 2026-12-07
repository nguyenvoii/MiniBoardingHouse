import { h, busy } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, can, errText, Page } from '../lib/api';
import { getMonth } from '../lib/ctx';
import { date, dateTime, money, monthLabel } from '../lib/format';
import type { Fee, Invoice, Payment } from '../data/types';
import { confirmDialog, emptyState, field, formError, input, openDialog, pageHead, plate, select, statusBadge, table, toast } from '../ui/kit';
import { signedImageError, signedImagePicker, viewSignedImage } from '../ui/signedImage';
import { openPaymentDialog } from './payments';
import { PROPERTY_ID } from '../lib/api';
import { invoiceAmount, invoiceMoney, invoiceStatementView, printInvoiceButton, signedScanStatus, type InvoiceStatement } from './invoiceStatementView';

export { invoiceAmount, invoiceMoney } from './invoiceStatementView';

export interface InvoiceBreakdown {
  invoiceId: number;
  invoiceCode: string;
  monthYear: string;
  dueDate: string | null;
  overdueDays: number;
  totalAmount: number;
  paidAmount: number;
  remainingAmount: number;
  items: Array<{ itemName: string; quantity: number | null; unitPrice: number | null; subtotal: number }>;
}

export function invoicePeriod(i: InvoiceBreakdown): string {
  return `${monthLabel(i.monthYear)} · Hạn ${date(i.dueDate)}${i.overdueDays ? ` · Quá hạn ${i.overdueDays} ngày` : ''}`;
}

export function invoiceBreakdown(i: InvoiceBreakdown): HTMLElement {
  const amountCell = (amount: number) => h('td', { class: 'num', style: 'white-space:nowrap' }, invoiceMoney(amount));
  const totalRow = (label: string, amount: number, strong = false) =>
    h('tr', { class: strong ? 'total-row' : undefined }, h('td', null, label), amountCell(amount));
  return h('div', { class: 'tbl-wrap' },
    h('table', { class: 'tbl', 'aria-label': `Bảng kê hóa đơn ${i.invoiceCode}` },
      h('thead', null, h('tr', null, h('th', { scope: 'col' }, 'Khoản thu'), h('th', { scope: 'col', class: 'num' }, 'Thành tiền'))),
      h('tbody', null, ...i.items.map((line) => h('tr', null,
        h('td', null, line.itemName,
          line.quantity != null && line.unitPrice != null
            ? h('span', { class: 'sub' }, `${invoiceAmount(line.quantity)}${line.itemName === 'Điện' ? ' kWh' : line.itemName === 'Nước' ? ' m³' : ''} × ${invoiceMoney(line.unitPrice)}`)
            : null),
        amountCell(line.subtotal)))),
      h('tfoot', null, totalRow('Tổng hóa đơn', i.totalAmount), totalRow('Đã thanh toán', i.paidAmount),
        totalRow('Còn nợ', i.remainingAmount, true))));
}

export async function invoicesPage(view: HTMLElement, _p: Record<string, string>, query: URLSearchParams): Promise<void> {
  const month = getMonth();
  const state = { q: query.get('q') ?? '', status: query.get('status') ?? '' };
  const holder = h('div');
  const q = input({ type: 'search', value: state.q, placeholder: 'Mã hóa đơn hoặc mã phòng', 'aria-label': 'Tìm hóa đơn' });
  const status = select([['', 'Mọi trạng thái'], ['UNPAID', 'Chưa trả'], ['PARTIALLY_PAID', 'Trả một phần'], ['OVERDUE', 'Quá hạn'], ['PAID', 'Đã trả'], ['CANCELLED', 'Đã hủy']], state.status, { 'aria-label': 'Lọc theo trạng thái hóa đơn' });
  const total = h('span', { class: 'muted' });

  const load = async () => {
    const qs = new URLSearchParams({ propertyId: String(PROPERTY_ID) });
    if (!state.q && !state.status) qs.set('monthYear', month);
    if (state.q) qs.set('code', state.q);
    if (state.status) qs.set('status', state.status);
    let rows = await api.get<Invoice[]>(`/api/invoices?${qs}`);
    if (state.q && !rows.length) rows = await api.get<Invoice[]>(`/api/invoices?propertyId=${PROPERTY_ID}&roomCode=${encodeURIComponent(state.q)}`);
    total.textContent = `${rows.length} hóa đơn · còn phải thu ${money(rows.filter((r) => r.paymentStatus !== 'CANCELLED').reduce((a, r) => a + r.remainingAmount, 0))} ₫`;
    holder.replaceChildren(table<Invoice>([
      { key: 'c', label: 'Mã hóa đơn', render: (i) => h('span', { class: 'cell-main' }, i.invoiceCode), sort: (a, b) => a.invoiceCode.localeCompare(b.invoiceCode) },
      { key: 'r', label: 'Phòng', render: (i) => plate(i.roomCode), sort: (a, b) => a.roomCode.localeCompare(b.roomCode) },
      { key: 't', label: 'Người thuê', render: (i) => i.tenantName },
      { key: 'd', label: 'Hạn trả', render: (i) => date(i.dueDate), sort: (a, b) => a.dueDate.localeCompare(b.dueDate) },
      { key: 'a', label: 'Tổng (₫)', num: true, render: (i) => money(i.totalAmount), sort: (a, b) => a.totalAmount - b.totalAmount },
      { key: 'l', label: 'Còn lại (₫)', num: true, render: (i) => h('b', null, money(i.remainingAmount)), sort: (a, b) => a.remainingAmount - b.remainingAmount },
      { key: 's', label: 'Trạng thái', render: (i) => statusBadge(i.paymentStatus) },
    ], rows, {
      onRow: (i) => openInvoice(i, load),
      empty: emptyState('Không có hóa đơn', state.q ? 'Không hóa đơn nào khớp từ khóa. Thử mã phòng hoặc mã hóa đơn đầy đủ.' : `${monthLabel(month)} chưa phát hành hóa đơn. Duyệt kỳ tính tiền rồi phát hành.`,
        h('a', { class: 'btn secondary', href: '#/billing' }, 'Đi tới Tính tiền')),
    }));
  };

  let timer: number | undefined;
  q.addEventListener('input', () => { clearTimeout(timer); timer = window.setTimeout(() => { state.q = q.value.trim(); void load(); }, 300); });
  status.addEventListener('change', () => { state.status = status.value; void load(); });

  view.replaceChildren(
    pageHead('Hóa đơn', state.q || state.status ? 'Kết quả trong mọi tháng' : monthLabel(month)),
    h('section', { class: 'panel panel-flush' }, h('div', { class: 'toolbar' }, h('div', { class: 'grow' }, q), status, total), holder),
  );
  await load();
}

async function openInvoice(row: Invoice, reload: () => void): Promise<void> {
  const id = row.invoiceId;
  let statement: InvoiceStatement;
  try {
    statement = await api.get<InvoiceStatement>(`/api/invoices/${id}/statement`);
  } catch (e) {
    toast(`Không tải được phiếu thu. ${errText(e)}`, 'err');
    return;
  }
  const inv = { ...row, totalAmount: statement.totalAmount, paidAmount: statement.paidAmount,
    remainingAmount: statement.remainingAmount, paymentStatus: statement.paymentStatus };
  const d = openDialog(`Hóa đơn ${inv.invoiceCode}`, { drawer: true });
  const scanStatus = h('p', { class: 'muted', role: 'status' }, signedScanStatus(statement.signedScanCount ?? 0));
  d.body.append(invoiceStatementView(statement, false, scanStatus),
    invoiceScans(inv, inv.paymentStatus === 'CANCELLED', scanStatus));
  const subject = `hóa đơn ${inv.invoiceCode}, phòng ${inv.roomCode}, khách ${inv.tenantName}, ${monthLabel(inv.monthYear)}`;
  const pay = h('button', { class: 'btn', disabled: inv.paymentStatus === 'PAID' || inv.paymentStatus === 'CANCELLED' }, icon('wallet', 16), 'Thu tiền');
  pay.addEventListener('click', () => { d.close(); openPaymentDialog(inv, reload); });
  const print = printInvoiceButton(`/api/invoices/${id}/print`);
  const mail = h('button', { class: 'btn secondary' }, icon('mail', 16), 'Gửi email');
  mail.addEventListener('click', async () => {
    let status: string | undefined;
    if (!await confirmDialog('Gửi email hóa đơn',
      `Gửi ${subject} (${invoiceMoney(inv.totalAmount)}) đến địa chỉ email đã đăng ký của khách.`,
      'Gửi email hóa đơn', false, async () => {
        const r = await api.post<{ status: string }>(`/api/invoices/${id}/send-email`);
        status = r?.status;
        if (status === 'FAILED') throw new Error('Gửi email thất bại. Kiểm tra cấu hình thư và địa chỉ email của khách.');
      })) return;
    if (status === 'SENT') toast('Đã gửi hóa đơn qua email');
    else toast('Chưa gửi được: máy chủ chưa cấu hình gửi thư, hóa đơn mới chỉ được ghi vào hàng chờ.', 'err');
  });
  const app = h('button', { class: 'btn secondary' }, icon('send', 16), 'Gửi vào ứng dụng');
  app.addEventListener('click', async () => {
    if (!await confirmDialog('Gửi thông báo hóa đơn',
      `Gửi ${subject} (${invoiceMoney(inv.totalAmount)}) vào ứng dụng của khách.`, 'Gửi thông báo hóa đơn', false, async () => {
        const r = await api.post<{ status: string }>(`/api/invoices/${id}/send-app`);
        if (r?.status !== 'SENT') throw new Error('Chưa gửi được: khách chưa có tài khoản đăng nhập');
      })) return;
    toast('Đã gửi thông báo hóa đơn vào ứng dụng của khách');
    void paintNotifs();
  });
  const share = h('button', { class: 'btn secondary', disabled: inv.paymentStatus === 'CANCELLED' }, icon('route', 16), 'Liên kết chia sẻ');
  share.addEventListener('click', () => shareDialog(inv));
  d.foot.style.flexWrap = 'wrap'; // nhiều nút: xuống dòng thay vì tràn khỏi ngăn
  d.foot.append(print, mail, app, share, pay);

  const notifs = h('div', null, 'Đang tải…');
  const paintNotifs = async () => {
    try {
      const list = await api.get<Array<{ notificationId: number; channel: string; sentAt: string; status: string }>>(`/api/invoices/${id}/notifications`);
      notifs.replaceChildren(list.length ? h('ul', { style: 'margin:0;padding-left:18px' }, ...list.map((n) => h('li', null, `${n.channel === 'EMAIL' ? 'Email' : n.channel === 'SYSTEM_APP' ? 'Ứng dụng' : n.channel} · ${n.status === 'SENT' ? 'đã gửi' : n.status === 'FAILED' ? 'gửi lỗi' : 'chờ gửi'} · ${dateTime(n.sentAt)}`))) : h('p', { class: 'muted', style: 'margin:0' }, 'Chưa gửi hóa đơn này cho khách.'));
    } catch (e) { notifs.replaceChildren(formError(errText(e))); }
  };
  d.body.append(h('section', null, h('h3', { style: 'margin-bottom:8px' }, 'Lịch sử gửi cho khách'), notifs));
  void paintNotifs();

  // UC91: các lần thanh toán (mỗi giao dịch là một lần, theo thứ tự thời gian)
  const inst = h('div', null);
  d.body.append(h('section', null, h('h3', { style: 'margin-bottom:8px' }, 'Các lần thanh toán'), inst));
  const METHOD: Record<string, string> = { CASH: 'tiền mặt', BANK_TRANSFER: 'chuyển khoản', QR_CODE: 'mã QR', GATEWAY: 'cổng thanh toán' };
  const STATE: Record<string, string> = { SUCCESS: '', PENDING: ' · chờ xác nhận', FAILED: ' · thất bại', CANCELLED: ' · đã hủy', REVERSED: ' · đã hủy' };
  void api.get<Page<Payment>>(`/api/payments?invoiceId=${id}&size=50`).then((r) => {
    const rows = [...r.items].sort((a, b) => a.paymentDate.localeCompare(b.paymentDate));
    inst.replaceChildren(rows.length ? h('ul', { style: 'margin:0;padding-left:18px' }, ...rows.map((x, n) => h('li', null,
      `Lần ${n + 1}: ${money(x.amountPaid)} ₫ · ${METHOD[x.method] ?? x.method} · ${dateTime(x.paymentDate)}${x.receivedByName ? ` · ${x.receivedByName} nhận` : ''}${STATE[x.status] ?? ` · ${x.status}`}`)))
      : h('p', { class: 'muted', style: 'margin:0' }, 'Chưa có khoản thanh toán nào.'));
  }).catch((e) => inst.replaceChildren(formError(errText(e))));

  // UC92: khách trả dư thì chuyển phần dư thành số dư trả trước
  if (inv.paidAmount > inv.totalAmount) {
    const toBal = h('button', { class: 'btn secondary sm' }, icon('wallet', 14), 'Chuyển phần trả dư vào số dư');
    toBal.addEventListener('click', async () => {
      if (!await confirmDialog('Chuyển phần trả dư',
        `Chuyển ${invoiceMoney(inv.paidAmount - inv.totalAmount)} trả dư từ ${subject} sang số dư trả trước của khách để cấn trừ sau.`,
        'Chuyển vào số dư', false, () => api.post(`/api/invoices/${id}/overpayment/to-balance`))) return;
      d.close(); toast('Đã chuyển phần trả dư vào số dư trả trước của khách'); reload();
    });
    d.body.append(h('div', { class: 'danger-zone' }, h('p', null, `Khách đã trả dư ${money(inv.paidAmount - inv.totalAmount)} ₫.`), toBal));
  }

  if (inv.paymentStatus !== 'CANCELLED' && can('LANDLORD', 'MANAGER')) {
    const adj = h('button', { class: 'btn secondary sm' }, icon('edit', 14), 'Điều chỉnh tổng tiền');
    adj.addEventListener('click', () => adjustDialog(inv, () => { d.close(); reload(); }));
    d.body.append(h('div', null, adj));
  }

  if (inv.paymentStatus === 'CANCELLED' && can('LANDLORD', 'MANAGER')) {
    const re = h('button', { class: 'btn secondary' }, icon('send', 16), 'Phát hành lại');
    re.addEventListener('click', () => busy(re, async () => {
      const fee = await api.get<Fee>(`/api/billing/fees/${inv.calculatedFeeId}`).catch((e) => {
        toast(e instanceof Error ? e.message : errText(e), 'err');
        return null;
      });
      if (!fee || !re.isConnected) return;
      if (!await confirmDialog('Phát hành lại hóa đơn',
        `Phát hành lại ${subject} với tổng ${invoiceMoney(fee.totalCalculatedAmount)} theo bảng tính đã duyệt. Hóa đơn sẽ hiển thị cho khách.`,
        'Phát hành lại hóa đơn', false, () => api.post('/api/invoices', { calculatedFeeId: inv.calculatedFeeId }))) return;
      d.close(); toast('Đã phát hành lại hóa đơn'); reload();
    }));
    d.body.append(h('div', { class: 'danger-zone' }, h('p', null, 'Hóa đơn này đã hủy. Nếu kỳ tính tiền còn đúng, phát hành lại để người thuê thấy hóa đơn mới.'), re));
  } else if (inv.paymentStatus !== 'CANCELLED') {
    const reason = h('textarea', { class: 'textarea', maxlength: '500', placeholder: 'Lý do hủy (bắt buộc), ví dụ: phát hành nhầm kỳ, sai chỉ số' }) as HTMLTextAreaElement;
    const err = h('div');
    const cancel = h('button', { class: 'btn danger' }, 'Hủy hóa đơn');
    cancel.addEventListener('click', async () => {
      err.replaceChildren();
      if (!reason.value.trim()) { err.replaceChildren(formError('Nhập lý do hủy hóa đơn.')); reason.focus(); return; }
      if (!await confirmDialog('Hủy hóa đơn',
        `Hủy ${subject} (${invoiceMoney(inv.totalAmount)}). Người thuê sẽ không còn thấy hóa đơn này. Chỉ hủy được khi chưa thu tiền.`,
        'Hủy hóa đơn', true, () => api.patch(`/api/invoices/${id}/cancel`, { reason: reason.value.trim() }))) return;
      d.close(); toast('Đã hủy hóa đơn'); reload();
    });
    d.body.append(h('details', { class: 'danger-zone' }, h('summary', { style: 'cursor:pointer;font-weight:600' }, 'Hủy hóa đơn (phát hành nhầm)'),
      h('p', null, 'Chỉ dùng khi phát hành nhầm hoặc sai số liệu và chưa thu tiền.'), err, field('Lý do hủy', reason), cancel));
  }
}

interface InvoiceScan {
  scanId: number;
  originalName: string | null;
  uploadedAt: string;
  uploadedByName: string;
  fileUrl: string;
}

function invoiceScans(inv: Invoice, cancelled: boolean, status: HTMLElement): HTMLElement {
  const path = `/api/invoices/${inv.invoiceId}/scans`;
  const loading = h('p', { class: 'muted' }, 'Đang tải ảnh bản ký…');
  const list = h('div', { class: 'stack' }, loading);
  const error = h('div');
  let latestLoad = 0;
  const upload = h('button', { class: 'btn secondary sm', type: 'button',
    onclick: () => uploadInvoiceScan(path, () => void refresh()) }, 'Tải ảnh bản ký');
  const refresh = async () => {
    const load = ++latestLoad;
    error.replaceChildren();
    try {
      const scans = await api.get<InvoiceScan[]>(path);
      if (load !== latestLoad) return;
      status.textContent = signedScanStatus(scans.length);
      list.replaceChildren(...scans.map((scan) => {
        const name = scan.originalName ?? `Ảnh bản ký #${scan.scanId}`;
        const view = h('button', { class: 'btn secondary sm', type: 'button', 'aria-label': `Xem ảnh ${name}`,
          onclick: () => viewSignedImage(scan.fileUrl, name, scan.originalName ?? undefined) }, 'Xem ảnh');
        const remove = can('LANDLORD', 'MANAGER') ? h('button', { class: 'btn ghost sm', type: 'button',
          'aria-label': `Xóa ảnh ${name}` }, 'Xóa ảnh') : null;
        remove?.addEventListener('click', () => busy(remove, async () => {
          if (!await confirmDialog('Xóa ảnh bản ký',
            `Xóa ảnh “${name}” khỏi phiếu thu ${inv.invoiceCode} của phòng ${inv.roomCode}. Ảnh bị xóa vĩnh viễn và cần tải lại nếu muốn sử dụng.`,
            'Xóa ảnh', true, () => api.del(`${path}/${scan.scanId}`), inv.invoiceCode)) return;
          toast('Đã xóa ảnh bản ký');
          await refresh();
        }));
        return h('div', { class: 'stack', style: 'gap:6px' },
          h('strong', { style: 'overflow-wrap:anywhere' }, name),
          h('span', { class: 'muted' }, `${dateTime(scan.uploadedAt)} · ${scan.uploadedByName}`),
          h('div', { style: 'display:flex;gap:8px;flex-wrap:wrap' }, view, remove));
      }));
    } catch (e) {
      if (load !== latestLoad) return;
      loading.remove();
      error.replaceChildren(signedImageError(e), h('button', { class: 'btn secondary sm', onclick: refresh }, 'Thử lại'));
    }
  };
  void refresh();
  return h('section', { class: 'stack', 'aria-label': 'Ảnh bản ký tay' },
    h('h3', null, 'Ảnh bản ký tay'), error, list, cancelled ? null : h('div', null, upload));
}

function uploadInvoiceScan(path: string, done: () => void): void {
  const picker = signedImagePicker();
  const d = openDialog('Tải ảnh bản ký', { onClose: picker.release });
  const error = h('div');
  const save = h('button', { class: 'btn', type: 'button', disabled: true }, 'Tải lên');
  picker.input.addEventListener('change', () => {
    error.replaceChildren();
    save.disabled = !picker.input.files?.length;
  });
  d.body.append(picker.view, error);
  d.foot.append(h('button', { class: 'btn secondary', type: 'button', onclick: d.close }, 'Hủy'), save);
  save.addEventListener('click', () => busy(save, async () => {
    const file = picker.input.files?.[0];
    if (!file) return;
    picker.input.disabled = true;
    error.replaceChildren();
    try {
      await api.upload(path, file);
    } catch (e) {
      // Hộp thoại có thể đã bị đóng trong lúc gửi: lỗi phải hiện bằng toast chứ không vẽ vào DOM đã gỡ
      if (d.body.isConnected) error.replaceChildren(signedImageError(e)); else toast(errText(e), 'err');
      picker.input.disabled = false;
      return;
    }
    d.close();
    toast('Đã tải ảnh bản ký');
    done();
  }));
}

function shareDialog(inv: Invoice): void {
  const id = inv.invoiceId;
  const d = openDialog('Liên kết chia sẻ hóa đơn');
  const box = h('div', { class: 'stack' });
  const create = h('button', { class: 'btn' }, 'Tạo liên kết chia sẻ');
  d.body.append(h('p', null, `Ai có liên kết đều xem được tổng tiền và hạn trả của hóa đơn ${inv.invoiceCode}, phòng ${inv.roomCode}, mà không cần đăng nhập.`), box);
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Quay lại'), create);
  create.addEventListener('click', () => busy(create, async () => {
    try {
      const r = await api.post<{ shareLink: string }>(`/api/invoices/${id}/share-link`);
      const url = `${location.origin}${location.pathname}#/share/${r.shareLink.split('/').pop()}`;
      const copy = h('button', { class: 'btn secondary' }, icon('check', 16), 'Chép liên kết');
      copy.addEventListener('click', async () => { try { await navigator.clipboard.writeText(url); toast('Đã chép liên kết'); } catch { toast('Không chép được, hãy chép tay', 'err'); } });
      const revoke = h('button', { class: 'btn danger' }, 'Thu hồi liên kết');
      revoke.addEventListener('click', async () => {
        if (!await confirmDialog('Thu hồi liên kết hóa đơn',
          `Thu hồi liên kết của hóa đơn ${inv.invoiceCode}, phòng ${inv.roomCode}. Người đang giữ liên kết sẽ mất quyền xem qua liên kết này.`,
          'Thu hồi liên kết', true, () => api.del(`/api/invoices/${id}/share-link`))) return;
        d.close(); toast('Đã thu hồi liên kết');
      });
      create.remove();
      box.replaceChildren(h('input', { class: 'input', readonly: true, value: url, 'aria-label': 'Liên kết chia sẻ' }),
        h('div', { style: 'display:flex;gap:8px' }, copy, revoke));
      toast('Đã tạo liên kết chia sẻ');
    } catch (e) { box.replaceChildren(formError(e instanceof Error ? e.message : errText(e))); }
  }));
}

function adjustDialog(inv: Invoice, done: () => void): void {
  const d = openDialog(`Điều chỉnh hóa đơn ${inv.invoiceCode}`);
  const err = h('div');
  const total = input({ type: 'number', min: '0', step: '1000', value: String(inv.totalAmount), class: 'input num-in', 'aria-label': 'Tổng tiền mới' });
  const reason = h('textarea', { class: 'textarea', maxlength: '500', placeholder: 'Lý do điều chỉnh (bắt buộc)', 'aria-label': 'Lý do điều chỉnh' }) as HTMLTextAreaElement;
  d.body.append(err, h('p', { class: 'muted' }, `Tổng hiện tại ${money(inv.totalAmount)} ₫, đã trả ${money(inv.paidAmount)} ₫. Khách được báo trong ứng dụng khi hóa đơn thay đổi. Nếu tổng mới thấp hơn số đã trả, phần dư chuyển thành số dư trả trước của khách.`), field('Tổng tiền mới (₫)', total), field('Lý do', reason));
  const ok = h('button', { class: 'btn' }, 'Lưu điều chỉnh');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    if (!reason.value.trim()) { err.replaceChildren(formError('Nhập lý do điều chỉnh.')); return; }
    try { await api.put(`/api/invoices/${inv.invoiceId}/total`, { newTotalAmount: Number(total.value), reason: reason.value.trim() }); d.close(); toast('Đã điều chỉnh hóa đơn và báo cho khách'); done(); }
    catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}
