// UC81: trang xem hóa đơn qua liên kết chia sẻ, không cần đăng nhập, chỉ đọc.
import { h } from '../lib/dom';
import { emptyState, errorState } from '../ui/kit';
import { invoiceStatementView, type InvoiceStatement } from './invoiceStatementView';

export async function sharedInvoicePage(app: HTMLElement, token: string): Promise<void> {
  document.title = 'Phiếu thu tiền phòng · Stayly';
  const main = h('main', { style: 'max-width:620px;margin:40px auto;padding:0 16px' },
    h('p', { role: 'status' }, 'Đang tải phiếu thu…'));
  app.replaceChildren(main);
  try {
    const res = await fetch(`/api/invoices/share/${encodeURIComponent(token)}`);
    if (res.status === 404) {
      main.replaceChildren(emptyState('Liên kết không còn hiệu lực', 'Liên hệ chủ trọ để nhận liên kết mới.'));
      return;
    }
    if (!res.ok) throw new Error(String(res.status));
    const { statement } = (await res.json()) as { statement: InvoiceStatement };
    main.replaceChildren(h('div', { class: 'stack' },
      h('h1', null, `Hóa đơn ${statement.invoiceCode}`),
      invoiceStatementView(statement),
      h('div', null, h('a', { class: 'btn', href: '#/login' }, 'Đăng nhập để thanh toán'))));
  } catch {
    main.replaceChildren(errorState('Không tải được phiếu thu.', () => void sharedInvoicePage(app, token)));
  }
}
