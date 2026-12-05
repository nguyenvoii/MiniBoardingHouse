import { showPhotos } from '../ui/photo';
import { h, busy } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, can, errText, loadSession, Page, PROPERTY_ID } from '../lib/api';
import { dateTime, money } from '../lib/format';
import type { Invoice } from '../data/types';
import { openRepairForm, repairEstimate, type PricedItem } from './repairForm';
import type { Staff } from '../data/types';
import { emptyState, field, formError, input, openDialog, pageHead, plate, remotePicker, select, table, toast } from '../ui/kit';

export interface Ticket {
  issuePhotoUrl?: string | null; requestId: number; roomId: number; roomCode: string; tenantId: number | null; tenantName: string | null; category: string; description: string;
  priority: string; status: string; createdAt: string; pricedItems?: PricedItem[]; estimatedCost?: number | null;
  log: { assignedStaffId: number | null; assignedStaffName: string | null; repairCost: number | null; tenantRating: number | null; resolutionNotes: string | null; completedAt: string | null } | null;
}
interface Category { categoryId: number; categoryCode: string; categoryName: string; categoryType: string; active?: boolean; isActive?: boolean }

export const TICKET_STATUS: Record<string, [string, string]> = {
  OPEN: ['Mới nhận', 'warn'], ASSIGNED: ['Đã phân công', 'info'], IN_PROGRESS: ['Đang xử lý', 'info'], RESOLVED: ['Chờ xác nhận hoàn tất', 'ok'], CLOSED: ['Đã hoàn tất', 'off'],
};
const NEXT: Record<string, string> = {
  OPEN: 'Việc tiếp theo: tự xử lý luôn, hoặc giao cho nhân viên.',
  ASSIGNED: 'Việc tiếp theo: bắt đầu xử lý, hoặc ghi kết quả nếu đã sửa xong.',
  IN_PROGRESS: 'Việc tiếp theo: sửa xong thì ghi chi phí và kết quả.',
  RESOLVED: 'Đã sửa xong. Bấm Xác nhận hoàn tất để kết thúc yêu cầu; khách sẽ được mời đánh giá.',
};
export const PRIORITY: Record<string, string> = { LOW: 'Thấp', NORMAL: 'Bình thường', URGENT: 'Khẩn cấp' };
export const ticketBadge = (s: string) => { const [l, t] = TICKET_STATUS[s] ?? [s, 'off']; return h('span', { class: `st ${t}` }, l); };

export async function maintenancePage(view: HTMLElement): Promise<void> {
  const state = { status: '' };
  const holder = h('div');
  const cats = await api.get<Category[]>('/api/incident-categories?type=INCIDENT');
  const catName = (code: string) => cats.find((c) => c.categoryCode === code)?.categoryName ?? code;
  const status = select([['', 'Mọi trạng thái'], ...Object.entries(TICKET_STATUS).map(([k, v]) => [k, v[0]] as [string, string])], '', { 'aria-label': 'Lọc theo trạng thái sự cố' });
  const load = async () => {
    const r = await api.get<Page<Ticket>>(`/api/maintenance-requests?status=${state.status}&size=100`);
    holder.replaceChildren(table<Ticket>([
      { key: 'd', label: 'Gửi lúc', render: (t) => dateTime(t.createdAt), sort: (a, b) => a.createdAt.localeCompare(b.createdAt) },
      { key: 'r', label: 'Phòng', render: (t) => plate(t.roomCode) },
      { key: 'c', label: 'Loại sự cố', render: (t) => catName(t.category) },
      { key: 'n', label: 'Mô tả', render: (t) => t.description.length > 60 ? t.description.slice(0, 60) + '…' : t.description },
      { key: 'p', label: 'Mức độ', render: (t) => (t.priority === 'URGENT' ? h('span', { class: 'st danger' }, icon('alert', 14), PRIORITY[t.priority]) : PRIORITY[t.priority] ?? t.priority) },
      { key: 's', label: 'Trạng thái', render: (t) => ticketBadge(t.status) },
      { key: 'a', label: 'Người xử lý', render: (t) => t.log?.assignedStaffName ?? '–' },
    ], r.items, { onRow: (t) => openTicket(t, catName(t.category), () => void load()),
      empty: emptyState('Chưa có yêu cầu sửa chữa', 'Người thuê gửi sự cố từ ứng dụng, hoặc bạn tạo giúp khách bằng nút Tạo yêu cầu.') }));
  };
  status.addEventListener('change', () => { state.status = status.value; void load(); });
  view.replaceChildren(
    pageHead('Sửa chữa', 'Sự cố người thuê báo: phân công, theo dõi, ghi chi phí và đóng.', [h('button', { class: 'btn', onclick: () => openRepairForm(false, () => void load()) }, icon('plus', 16), 'Tạo yêu cầu')]),
    h('section', { class: 'panel panel-flush' }, h('div', { class: 'toolbar' }, h('span', { class: 'grow' }), status), holder),
  );
  await load();
}

async function openTicket(t: Ticket, catLabel: string, reload: () => void): Promise<void> {
  const d = openDialog(`Sự cố phòng ${t.roomCode}`, { drawer: true });
  d.body.append(
    h('div', { style: 'display:flex;gap:10px;align-items:center;flex-wrap:wrap' }, plate(t.roomCode, 'lg'), ticketBadge(t.status), t.priority === 'URGENT' ? h('span', { class: 'st danger' }, icon('alert', 14), 'Khẩn cấp') : null),
    h('dl', { class: 'dl' }, h('dt', null, 'Loại'), h('dd', null, catLabel), h('dt', null, 'Người báo'), h('dd', null, t.tenantName ?? '–'), h('dt', null, 'Gửi lúc'), h('dd', null, dateTime(t.createdAt)),
      h('dt', null, 'Người xử lý'), h('dd', null, t.log?.assignedStaffName ?? 'Chưa phân công'), h('dt', null, 'Chi phí thực tế'), h('dd', null, t.log?.repairCost != null ? `${money(t.log.repairCost)} ₫` : '–'),
      h('dt', null, 'Kết quả'), h('dd', null, t.log?.resolutionNotes ?? '–'), h('dt', null, 'Người thuê đánh giá'), h('dd', null, t.log?.tenantRating ? `${t.log.tenantRating}/5 sao` : '–')),
    h('div', null, h('h3', { style: 'margin-bottom:6px' }, 'Mô tả'), h('p', null, t.description),
      t.issuePhotoUrl ? h('button', { class: 'btn secondary sm', onclick: () => showPhotos('Ảnh sự cố', [{ label: `Phòng ${t.roomCode}`, url: t.issuePhotoUrl as string }]) }, 'Xem ảnh sự cố') : null),
    h('div', null, repairEstimate(t.pricedItems, t.estimatedCost), h('p', { class: 'muted' }, NEXT[t.status] ?? '')),
  );
  const act = (label: string, fn: () => void, cls = '') => {
    const b = h('button', { class: `btn ${cls}` }, label);
    b.addEventListener('click', () => { b.setAttribute('disabled', ''); setTimeout(() => b.removeAttribute('disabled'), 1500); fn(); });
    return b;
  };
  const call = async (path: string, body?: unknown, msg = 'Đã cập nhật') => {
    try { await api.patch(path, body); d.close(); toast(msg); reload(); } catch (e) { toast(errText(e), 'err'); }
  };
  const foot: HTMLElement[] = [h('button', { class: 'btn secondary', onclick: d.close }, 'Thoát')];
  if (t.status === 'OPEN' || t.status === 'ASSIGNED') foot.push(act(t.status === 'OPEN' ? 'Giao người khác' : 'Phân công lại', () => { d.close(); assign(t, reload); }, 'secondary'));
  if (t.status === 'OPEN') {
    // Chủ trọ tự sửa luôn: nhận việc rồi ghi kết quả trong một bước, khỏi qua 3 nút liên tiếp
    foot.push(act('Tôi xử lý xong ngay', async () => {
      const me = loadSession();
      if (!me) return;
      try { await api.patch(`/api/maintenance-requests/${t.requestId}/assign`, { staffId: me.userId }); d.close(); resolve(t, reload); } catch (e) { toast(errText(e), 'err'); }
    }));
  }
  if (t.status === 'ASSIGNED') foot.push(act('Bắt đầu xử lý', () => void call(`/api/maintenance-requests/${t.requestId}/start`, undefined, 'Đã bắt đầu xử lý'), 'secondary'));
  if (t.status === 'ASSIGNED' || t.status === 'IN_PROGRESS') foot.push(act('Ghi kết quả, hoàn tất', () => { d.close(); resolve(t, reload); }));
  if ((t.status === 'RESOLVED' || t.status === 'CLOSED') && can('LANDLORD', 'MANAGER')) foot.push(act('Điều chỉnh hóa đơn', () => { d.close(); void adjustInvoice(t, reload); }, 'secondary'));
  if (t.status === 'RESOLVED') foot.push(act('Xác nhận hoàn tất', () => void call(`/api/maintenance-requests/${t.requestId}/close`, undefined, 'Đã hoàn tất yêu cầu')));
  d.foot.append(...foot);
}

async function assign(t: Ticket, done: () => void): Promise<void> {
  const staff = await api.get<Page<Staff>>('/api/staff?size=100').catch(() => ({ items: [] as Staff[] }));
  const d = openDialog('Phân công xử lý');
  const err = h('div');
  // Chủ nhà, quản lý tự nhận xử lý cũng được: người đang đăng nhập luôn có trong danh sách, kẻo chưa có nhân viên nào thì không phân công được
  const me = loadSession();
  const options: Array<[string, string]> = me ? [[String(me.userId), `${me.name} (tôi)`]] : [];
  for (const s of staff.items) {
    if (s.status === 'ACTIVE' && (!me || s.userId !== me.userId)) options.push([String(s.userId), s.fullName]);
  }
  const who = remotePicker(async (q) => options.filter(([, name]) => name.toLowerCase().includes(q.toLowerCase())).slice(0, 12),
    { label: 'Người xử lý', placeholder: 'Tìm theo tên người xử lý…' });
  d.body.append(err, field('Người xử lý', who.root, staff.items.length ? undefined : 'Chưa có nhân viên nào. Bạn có thể tự nhận xử lý, hoặc thêm nhân viên ở mục Nhân viên'));
  const ok = h('button', { class: 'btn' }, 'Phân công');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    if (!who.value()) { err.replaceChildren(formError('Chọn người xử lý.')); who.input.focus(); return; }
    try { await api.patch(`/api/maintenance-requests/${t.requestId}/assign`, { staffId: Number(who.value()) }); d.close(); toast('Đã phân công'); done(); }
    catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}

function resolve(t: Ticket, done: () => void): void {
  const d = openDialog('Hoàn tất sửa chữa');
  const err = h('div');
  const cost = input({ type: 'number', min: '0', step: '1', class: 'input num-in', placeholder: '0' });
  const notes = h('textarea', { class: 'textarea', placeholder: 'Đã làm gì, thay linh kiện gì' }) as HTMLTextAreaElement;
  d.body.append(h('div', null, err, repairEstimate(t.pricedItems, t.estimatedCost)), field('Chi phí thực tế (₫)', cost), field('Ghi chú kết quả', notes));
  const ok = h('button', { class: 'btn' }, 'Hoàn tất');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    try { await api.patch(`/api/maintenance-requests/${t.requestId}/resolve`, { repairCost: Number(cost.value || 0), resolutionNotes: notes.value.trim() }); d.close(); toast('Đã hoàn tất'); done(); }
    catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}

/** UC111: sau khi xử lý xong yêu cầu kiểm tra công tơ/sự cố, giảm số tiền còn nợ của hóa đơn của khách đó. */
async function adjustInvoice(t: Ticket, done: () => void): Promise<void> {
  const d = openDialog(`Điều chỉnh hóa đơn · phòng ${t.roomCode}`);
  const err = h('div');
  let invoices: Invoice[] = [];
  try { invoices = (await api.get<Invoice[]>(`/api/invoices?propertyId=${PROPERTY_ID}&roomCode=${encodeURIComponent(t.roomCode)}`)).filter((i) => i.remainingAmount > 0 && i.paymentStatus !== 'CANCELLED'); } catch (e) { err.replaceChildren(formError(errText(e))); }
  const inv = remotePicker(async (q) => invoices.filter((i) => i.invoiceCode.toLowerCase().includes(q.toLowerCase())).slice(0, 12)
    .map((i) => [String(i.invoiceId), `${i.invoiceCode} · còn ${money(i.remainingAmount)} ₫`]),
    { label: 'Hóa đơn cần điều chỉnh', placeholder: 'Tìm theo mã hóa đơn…' });
  const amount = input({ type: 'number', min: '0', step: '1000', class: 'input num-in', 'aria-label': 'Số tiền giảm' });
  const reason = h('textarea', { class: 'textarea', placeholder: 'Kết quả kiểm tra, vì sao giảm (bắt buộc)', 'aria-label': 'Lý do điều chỉnh' }) as HTMLTextAreaElement;
  d.body.append(err, h('p', { class: 'muted' }, 'Chỉ giảm được phần còn nợ của hóa đơn chưa thanh toán đủ. Khách được báo trong ứng dụng.'),
    invoices.length ? field('Hóa đơn', inv.root) : emptyState('Không có hóa đơn còn nợ', 'Phòng này không có hóa đơn nào cần điều chỉnh.'),
    field('Số tiền giảm (₫)', amount), field('Lý do', reason));
  const ok = h('button', { class: 'btn', disabled: !invoices.length }, 'Điều chỉnh hóa đơn');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    if (!inv.value()) { err.replaceChildren(formError('Chọn hóa đơn cần điều chỉnh.')); return; }
    if (!(Number(amount.value) > 0) || !reason.value.trim()) { err.replaceChildren(formError('Nhập số tiền giảm lớn hơn 0 và lý do.')); return; }
    try { await api.post(`/api/maintenance-requests/${t.requestId}/invoice-adjustment`, { invoiceId: Number(inv.value()), reduceAmount: Number(amount.value), reason: reason.value.trim() }); d.close(); toast('Đã điều chỉnh hóa đơn theo kết quả kiểm tra'); done(); }
    catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}
