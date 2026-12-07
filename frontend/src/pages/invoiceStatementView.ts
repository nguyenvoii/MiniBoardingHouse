import { loadSession, errText } from '../lib/api';
import { busy, h } from '../lib/dom';
import { date } from '../lib/format';
import { icon } from '../lib/icons';
import { dl, statusBadge, toast } from '../ui/kit';

export interface InvoiceStatement {
  landlord?: { name?: string; address?: string; phone?: string };
  propertyName: string;
  tenantName: string | null;
  tenantPhone: string | null;
  roomCode: string | null;
  contractCode: string | null;
  invoiceCode: string;
  issueDate: string;
  dueDate: string;
  rentPeriod: string;
  utilityPeriod: string;
  lines: Array<{
    itemName: string;
    period: string | null;
    meterRoomCode: string | null;
    oldReading: number | null;
    newReading: number | null;
    quantity: number | null;
    unit: string | null;
    unitPrice: number | null;
    subtotal: number;
  }>;
  subtotal: number;
  discountAmount: number;
  totalAmount: number;
  totalInWords: string;
  paidAmount: number;
  remainingAmount: number;
  paymentStatus: string;
  hasSignedScan: boolean;
  signedScanCount?: number;
  receivingAccount: { bankName: string; accountNumber: string; accountHolder: string; qrImageUrl: string | null } | null;
}

const number = new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 2 });
export const invoiceAmount = (amount: number): string => number.format(amount);
export const invoiceMoney = (amount: number): string => `${invoiceAmount(amount)} ₫`;

export function signedScanStatus(count: number): string {
  return count ? `Đã có bản ký tay (${count} ảnh)` : 'Chưa có bản ký tay';
}

export function invoiceStatementView(statement: InvoiceStatement, includeCurrency = true,
  scanStatus?: HTMLElement): HTMLElement {
  const landlord = statement.landlord;
  const account = statement.receivingAccount;
  const fields: Array<[string, string | null | undefined]> = [
    ['Khu trọ', statement.propertyName], ['Bên cho thuê', landlord?.name],
    ['Địa chỉ bên cho thuê', landlord?.address], ['Số điện thoại bên cho thuê', landlord?.phone],
    ['Người thuê', statement.tenantName], ['Số điện thoại người thuê', statement.tenantPhone],
    ['Phòng', statement.roomCode], ['Mã hợp đồng', statement.contractCode],
    ['Ngày lập', date(statement.issueDate)], ['Hạn thanh toán', date(statement.dueDate)],
    ['Kỳ tiền phòng', statement.rentPeriod], ['Kỳ điện nước', statement.utilityPeriod],
  ];
  const amountCell = (amount: number) => h('td', { class: 'num', 'data-label': 'Thành tiền' },
    includeCurrency ? invoiceMoney(amount) : invoiceAmount(amount));
  const totalRow = (label: string, amount: number, strong = false) =>
    h('tr', { class: strong ? 'total-row' : undefined }, h('td', null, label), amountCell(amount));
  return h('section', { class: 'stack', 'aria-label': 'Phiếu thu tiền phòng' },
    h('div', null, statusBadge(statement.paymentStatus)),
    scanStatus ?? (statement.hasSignedScan ? h('p', { class: 'muted' }, 'Đã có bản ký tay') : null),
    dl(fields.filter(([, value]) => value)),
    h('div', { class: 'tbl-wrap' },
      h('table', { class: 'tbl', 'aria-label': `Bảng kê hóa đơn ${statement.invoiceCode}` },
        h('thead', null, h('tr', null, h('th', { scope: 'col' }, 'Nội dung'),
          h('th', { scope: 'col', class: 'num' }, includeCurrency ? 'Thành tiền' : 'Thành tiền (₫)'))),
        h('tbody', null,
          ...statement.lines.map((line) => {
            const readings = line.oldReading != null && line.newReading != null
              ? `Chỉ số ${invoiceAmount(line.oldReading)} → ${invoiceAmount(line.newReading)}` : null;
            const quantity = line.quantity != null ? `${invoiceAmount(line.quantity)}${line.unit ? ` ${line.unit}` : ''}` : null;
            const rate = line.unitPrice != null ? invoiceMoney(line.unitPrice) : null;
            return h('tr', null, h('td', null, h('div', null, h('span', null, line.itemName),
              line.period ? h('span', { class: 'sub', 'data-period': line.period }, `Kỳ ${line.period}`) : null,
              line.meterRoomCode ? h('span', { class: 'sub' }, `Chốt chỉ số phòng ${line.meterRoomCode}`) : null,
              readings ? h('span', { class: 'sub' }, readings) : null,
              quantity != null || rate != null ? h('span', { class: 'sub' }, [quantity, rate].filter(Boolean).join(' × ')) : null)),
              amountCell(line.subtotal));
          }),
          totalRow('Tạm tính', statement.subtotal), totalRow('Giảm trừ', statement.discountAmount),
          totalRow('Tổng hóa đơn', statement.totalAmount, true), totalRow('Đã thanh toán', statement.paidAmount),
          totalRow('Còn phải trả', statement.remainingAmount, true)))),
    h('div', null, h('strong', null, 'Bằng chữ '), statement.totalInWords),
    account ? h('section', null, h('h3', null, 'Tài khoản nhận tiền'), dl([
      ['Ngân hàng', account.bankName], ['Số tài khoản', account.accountNumber], ['Chủ tài khoản', account.accountHolder],
    ]), account.qrImageUrl ? h('img', { src: account.qrImageUrl, alt: 'Mã QR tài khoản nhận tiền', width: 128, height: 128,
      style: 'object-fit:contain' }) : null) : null,
    h('p', { class: 'muted' }, 'Phiếu thu/bảng kê, không phải hóa đơn điện tử'));
}

export function printInvoiceButton(path: string): HTMLButtonElement {
  const button = h('button', { class: 'btn secondary', type: 'button' }, icon('print', 16), 'In phiếu thu');
  button.addEventListener('click', () => {
    // Mở thẻ ngay từ thao tác bấm, rồi tải bản in với JWT như các API nội bộ.
    const tab = window.open('', '_blank');
    if (!tab) {
      toast('Hãy cho phép mở thẻ mới để in phiếu thu.', 'err');
      return;
    }
    tab.opener = null;
    tab.document.title = 'Đang tải phiếu thu…';
    tab.document.body.textContent = 'Đang tải phiếu thu…';
    void busy(button, async () => {
      try {
        const session = loadSession();
        const res = await fetch(path, { headers: session ? { Authorization: `Bearer ${session.token}` } : {} });
        if (!res.ok) throw new Error(`Máy chủ trả lỗi ${res.status}.`);
        const url = URL.createObjectURL(new Blob([await res.text()], { type: 'text/html;charset=UTF-8' }));
        tab.location.replace(url);
        window.setTimeout(() => URL.revokeObjectURL(url), 600_000);
      } catch (e) {
        tab.close();
        toast(`Không mở được bản in. ${errText(e)}`, 'err');
      }
    });
  });
  return button;
}
