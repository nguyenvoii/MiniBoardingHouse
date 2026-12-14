import { showPhotos } from '../ui/photo';
import { h, busy, mount } from '../lib/dom';
import { icon } from '../lib/icons';
import { ApiError, api, can, errText, loadSession, Page, PROPERTY_ID } from '../lib/api';
import { dateTime, money } from '../lib/format';
import type { Invoice, MaintenanceCharge, Staff } from '../data/types';
import { invoiceMoney } from './invoices';
import { openRepairForm, repairEstimate, type PricedItem } from './repairForm';
import { tenantLink } from './tenants';
import { emptyState, field, formError, input, maintenanceStatusBadge, openDialog, pageHead, plate, remotePicker, select, statusLabel, table, toast, confirmDialog } from '../ui/kit';

interface Ticket extends MaintenanceCharge {
  issuePhotoUrl?: string | null; requestId: number; roomId: number; roomCode: string; tenantId: number | null; tenantName: string | null; category: string; description: string;
  priority: string; status: string; createdAt: string; pricedItems?: PricedItem[]; estimatedCost?: number | null;
  log: { assignedStaffId: number | null; assignedStaffName: string | null; repairCost: number | null; tenantRating: number | null; resolutionNotes: string | null; completedAt: string | null } | null;
}
interface Category { categoryId: number; categoryCode: string; categoryName: string; categoryType: string; active?: boolean; isActive?: boolean }

const TICKET_STATUSES = ['OPEN', 'ASSIGNED', 'IN_PROGRESS', 'RESOLVED', 'CLOSED', 'REJECTED'];
const STAFF_FILTER_LABEL: Record<string, string> = { RESOLVED: 'Chờ xác nhận hoàn tất', CLOSED: 'Hoàn thành' };
const CHARGE_LABEL: Record<MaintenanceCharge['chargeTo'], string> = {
  LANDLORD: 'Chủ trọ chịu', TENANT: 'Khách chịu', UNDECIDED: 'Chưa quyết',
};
const NEXT: Record<string, string> = {
  OPEN: 'Việc tiếp theo: tự xử lý luôn, hoặc giao cho nhân viên.',
  ASSIGNED: 'Việc tiếp theo: bắt đầu xử lý, hoặc ghi kết quả nếu đã sửa xong.',
  IN_PROGRESS: 'Việc tiếp theo: sửa xong thì ghi chi phí và kết quả.',
  RESOLVED: 'Đã sửa xong. Bấm Xác nhận hoàn tất để kết thúc yêu cầu; khách sẽ được mời đánh giá.',
};
export const PRIORITY: Record<string, string> = { LOW: 'Thấp', NORMAL: 'Bình thường', URGENT: 'Khẩn cấp' };

export async function maintenancePage(view: HTMLElement): Promise<void> {
  const state = { status: '' };
  const holder = h('div');
  const cats = await api.get<Category[]>('/api/incident-categories?type=INCIDENT');
  const catName = (code: string) => cats.find((c) => c.categoryCode === code)?.categoryName ?? code;
  const status = select([['', 'Mọi trạng thái'], ...TICKET_STATUSES.map((code): [string, string] => [code, STAFF_FILTER_LABEL[code] ?? statusLabel(code)])], '', { 'aria-label': 'Lọc theo trạng thái sự cố' });
  const tickets = (code: string) => api.get<Page<Ticket>>(`/api/maintenance-requests?status=${code}&size=100`);
  const load = async () => {
    const selected = state.status;
    const page = await tickets(selected);
    if (selected !== state.status) return;
    const rows = page.items.sort((a, b) => b.createdAt.localeCompare(a.createdAt)).slice(0, 100);
    holder.replaceChildren(table<Ticket>([
      { key: 'd', label: 'Gửi lúc', render: (t) => dateTime(t.createdAt), sort: (a, b) => a.createdAt.localeCompare(b.createdAt) },
      { key: 'r', label: 'Phòng', render: (t) => plate(t.roomCode) },
      { key: 'c', label: 'Loại sự cố', render: (t) => catName(t.category) },
      { key: 'n', label: 'Mô tả', render: (t) => t.description.length > 60 ? t.description.slice(0, 60) + '…' : t.description },
      { key: 'p', label: 'Mức độ', render: (t) => (t.priority === 'URGENT' ? h('span', { class: 'st danger' }, icon('alert', 14), PRIORITY[t.priority]) : PRIORITY[t.priority] ?? t.priority) },
      { key: 's', label: 'Trạng thái', render: (t) => maintenanceStatusBadge(t.status, true) },
      { key: 'a', label: 'Người xử lý', render: (t) => t.log?.assignedStaffName ?? '–' },
    ], rows, { onRow: (t) => openTicket(t, catName(t.category), refresh),
      empty: emptyState('Chưa có yêu cầu sửa chữa', 'Người thuê gửi sự cố từ ứng dụng, hoặc bạn tạo giúp khách bằng nút Tạo yêu cầu.') }));
  };
  const refresh = () => void load().catch((e) => {
    toast(errText(e), 'err');
    holder.replaceChildren(formError(`Không tải được danh sách: ${errText(e)}`)); // không để bảng cũ trông như dữ liệu của bộ lọc mới
  });
  status.addEventListener('change', () => { state.status = status.value; refresh(); });
  view.replaceChildren(
    pageHead('Sửa chữa', 'Sự cố người thuê báo: phân công, theo dõi, ghi chi phí và đóng.', [h('button', { class: 'btn', onclick: () => openRepairForm(false, refresh) }, icon('plus', 16), 'Tạo yêu cầu')]),
    h('section', { class: 'panel panel-flush' }, h('div', { class: 'toolbar' }, h('span', { class: 'grow' }), status), holder),
  );
  await load();
}

async function openTicket(t: Ticket, catLabel: string, reload: () => void): Promise<void> {
  const d = openDialog(`Sự cố phòng ${t.roomCode}`, { drawer: true });
  const charge = h('section');
  const showCharge = (current: Ticket) => {
    showTicketCharge(charge, current, (updated) => { showCharge(updated); reload(); });
  };
  showCharge(t);
  mount(d.body,
    h('div', { style: 'display:flex;gap:10px;align-items:center;flex-wrap:wrap' }, plate(t.roomCode, 'lg'), maintenanceStatusBadge(t.status, true), t.priority === 'URGENT' ? h('span', { class: 'st danger' }, icon('alert', 14), 'Khẩn cấp') : null),
    h('dl', { class: 'dl' }, h('dt', null, 'Loại'), h('dd', null, catLabel), h('dt', null, 'Người báo'), h('dd', null, t.tenantName ? tenantLink(t.tenantName, t.tenantId) : '–'), h('dt', null, 'Gửi lúc'), h('dd', null, dateTime(t.createdAt)),
      h('dt', null, 'Người xử lý'), h('dd', null, t.log?.assignedStaffName ?? 'Chưa phân công'), h('dt', null, 'Chi phí thực tế'), h('dd', null, t.repairCost != null ? invoiceMoney(t.repairCost) : '–'),
      t.status === 'REJECTED' && t.rejectReason ? h('dt', null, 'Lý do từ chối') : null,
      t.status === 'REJECTED' && t.rejectReason ? h('dd', null, t.rejectReason) : null,
      h('dt', null, 'Kết quả'), h('dd', null, t.log?.resolutionNotes ?? '–'), h('dt', null, 'Người thuê đánh giá'), h('dd', null, t.log?.tenantRating ? `${t.log.tenantRating}/5 sao` : '–')),
    h('div', null, h('h3', { style: 'margin-bottom:6px' }, 'Mô tả'), h('p', null, t.description),
      t.issuePhotoUrl ? h('button', { class: 'btn secondary sm', onclick: () => showPhotos('Ảnh sự cố', [{ label: `Phòng ${t.roomCode}`, url: t.issuePhotoUrl as string }]) }, 'Xem ảnh sự cố') : null),
    repairEstimate(t.pricedItems, t.estimatedCost), charge,
    NEXT[t.status] ? h('p', { class: 'muted' }, NEXT[t.status]) : null,
  );
  const act = (label: string, fn: () => void, cls = '') => {
    const b = h('button', { class: `btn ${cls}` }, label);
    b.addEventListener('click', () => { b.setAttribute('disabled', ''); setTimeout(() => b.removeAttribute('disabled'), 1500); fn(); });
    return b;
  };
  const subject = `yêu cầu #${t.requestId} “${t.description}” của phòng ${t.roomCode}`;
  const call = async (action: string, message: string, path: string, success: string, danger = false) => {
    if (!await confirmDialog(action, message, action, danger, () => api.patch(path))) return;
    d.close(); toast(success); reload();
  };
  const foot: HTMLElement[] = [h('button', { class: 'btn secondary', onclick: d.close }, 'Thoát')];
  if (t.status === 'OPEN' || t.status === 'ASSIGNED') {
    foot.push(h('button', { class: 'btn secondary', onclick: () => rejectTicket(t, () => { d.close(); reload(); }) }, 'Từ chối'));
    foot.push(act(t.status === 'OPEN' ? 'Giao người khác' : 'Phân công lại', () => { d.close(); assign(t, reload); }, 'secondary'));
  }
  if (t.status === 'OPEN') {
    // Chủ trọ tự sửa luôn: nhận việc rồi ghi kết quả trong một bước, khỏi qua 3 nút liên tiếp
    foot.push(act('Tôi xử lý xong ngay', async () => {
      const me = loadSession();
      if (!me) return;
      if (!await confirmDialog('Nhận xử lý yêu cầu',
        `Phân công ${subject} cho bạn. Sau đó bạn có thể ghi kết quả sửa chữa.`, 'Nhận xử lý', false,
        () => api.patch(`/api/maintenance-requests/${t.requestId}/assign`, { staffId: me.userId }))) return;
      d.close(); toast('Đã nhận xử lý'); resolve(t, reload);
    }));
  }
  if (t.status === 'ASSIGNED') foot.push(act('Bắt đầu xử lý', () => void call('Bắt đầu xử lý', `Chuyển ${subject} sang Đang xử lý.`, `/api/maintenance-requests/${t.requestId}/start`, 'Đã bắt đầu xử lý'), 'secondary'));
  if (t.status === 'ASSIGNED' || t.status === 'IN_PROGRESS') foot.push(act('Ghi kết quả, hoàn tất', () => { d.close(); resolve(t, reload); }));
  if ((t.status === 'RESOLVED' || t.status === 'CLOSED') && can('LANDLORD', 'MANAGER')) foot.push(act('Điều chỉnh hóa đơn', () => { d.close(); void adjustInvoice(t, reload); }, 'secondary'));
  if (t.status === 'RESOLVED') foot.push(act('Xác nhận hoàn tất', () => void call('Đóng yêu cầu sửa chữa', `Đóng ${subject}. Yêu cầu sẽ được ghi nhận đã hoàn tất.`, `/api/maintenance-requests/${t.requestId}/close`, 'Đã hoàn tất yêu cầu', true)));
  d.foot.style.flexWrap = 'wrap';
  d.foot.append(...foot);
}

/** Ticket đã bị người khác đổi (409): hiện lỗi rồi tải lại để nút/trạng thái khớp dữ liệu thật. */
async function resyncOnConflict(e: unknown, t: Ticket, updated: (ticket: Ticket) => void): Promise<void> {
  if (!(e instanceof ApiError) || e.status !== 409) return;
  toast(errText(e), 'err');
  try { updated(await api.get<Ticket>(`/api/maintenance-requests/${t.requestId}`)); } catch (err) { toast(errText(err), 'err'); }
}

function showTicketCharge(root: HTMLElement, t: Ticket, updated: (ticket: Ticket) => void): void {
  const err = h('div');
  const canManage = can('LANDLORD', 'MANAGER');
  const canEdit = canManage && !t.chargeConfirmed && ['OPEN', 'ASSIGNED', 'IN_PROGRESS', 'RESOLVED', 'CLOSED'].includes(t.status);
  const edit = h('button', { class: 'btn secondary sm', onclick: () => editTicketCharge(t, updated) }, 'Đổi bên chịu phí');
  mount(root, h('h3', null, 'Ai chịu phí'),
    h('p', null, CHARGE_LABEL[t.chargeTo]),
    t.chargeReason ? h('p', { class: 'muted' }, `Lý do đổi bên chịu phí: ${t.chargeReason}`) : null,
    t.chargeConfirmed ? h('p', { role: 'status' }, h('span', { class: 'st ok' }, 'Đã xác nhận'), ' ',
      h('span', null, t.billed ? 'Đã lên hóa đơn' : 'Chờ lên hóa đơn kỳ tới')) : null,
    err, canEdit ? edit : null);
  if (canManage && t.chargeTo === 'TENANT' && ['RESOLVED', 'CLOSED'].includes(t.status) && (t.repairCost ?? 0) > 0 && !t.chargeConfirmed) {
    const confirm = h('button', { class: 'btn sm' }, 'Xác nhận tính vào khách');
    confirm.addEventListener('click', () => void busy(confirm, async () => {
      let saved: Ticket | undefined;
      if (!await confirmDialog('Xác nhận phí sửa chữa',
        `Tính ${invoiceMoney(t.repairCost ?? 0)} cho ${t.tenantName ?? 'khách thuê'}, phòng ${t.roomCode}, yêu cầu #${t.requestId}. Khoản phí sẽ lên hóa đơn kỳ phù hợp.`,
        'Xác nhận tính vào khách', false, async () => {
          saved = await api.post<Ticket>(`/api/maintenance/${t.requestId}/confirm-charge`);
        }) || !saved) return;
      updated(saved);
      toast('Đã xác nhận phí sửa chữa');
    }));
    root.append(h('div', { style: 'margin-top:8px' }, confirm));
  }
}

function editTicketCharge(t: Ticket, updated: (ticket: Ticket) => void): void {
  const d = openDialog('Đổi bên chịu phí');
  const err = h('div');
  const payer = select(Object.entries(CHARGE_LABEL), t.chargeTo);
  const payers = [...new Set(t.pricedItems?.map((item) => item.payer))];
  const defaultPayer = payers.length === 1 && (payers[0] === 'LANDLORD' || payers[0] === 'TENANT') ? payers[0] : 'UNDECIDED';
  const reason = h('textarea', { class: 'textarea', rows: 3, maxlength: 255 });
  const reasonField = h('div', { hidden: true }, field('Lý do đổi bên chịu phí', reason, 'Nhập ít nhất 10 ký tự khi chọn khác mặc định.'));
  d.body.append(err, field('Ai chịu phí', payer, `Mặc định: ${CHARGE_LABEL[defaultPayer]}`), reasonField);
  const ok = h('button', { class: 'btn', disabled: true }, 'Lưu');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  payer.addEventListener('change', () => {
    err.replaceChildren();
    ok.disabled = payer.value === t.chargeTo;
    reason.required = payer.value !== defaultPayer && !ok.disabled;
    reasonField.hidden = !reason.required;
  });
  ok.addEventListener('click', () => void busy(ok, async () => {
    err.replaceChildren();
    const note = reason.required ? reason.value.trim() : null;
    if (note !== null && note.length < 10) {
      err.replaceChildren(formError('Lý do đổi bên chịu phí phải có ít nhất 10 ký tự'));
      reason.focus();
      return;
    }
    payer.disabled = true;
    reason.disabled = true;
    try {
      const saved = await api.put<Ticket>(`/api/maintenance/${t.requestId}/charge`, { chargeTo: payer.value, reason: note });
      d.foot.inert = true;
      d.close(); updated(saved); toast('Đã cập nhật bên chịu phí');
    } catch (e) {
      err.replaceChildren(formError(errText(e)));
      if (e instanceof ApiError && e.status === 409) await resyncOnConflict(e, t, updated);
    } finally { payer.disabled = false; reason.disabled = false; }
  }));
}

function rejectTicket(t: Ticket, done: () => void): void {
  const d = openDialog('Từ chối yêu cầu sửa chữa');
  const err = h('div');
  const reason = h('textarea', { class: 'textarea', rows: 3, maxlength: 255, required: true });
  d.body.append(h('p', null, `Từ chối yêu cầu #${t.requestId} “${t.description}” của ${t.tenantName ?? 'khách thuê'}, phòng ${t.roomCode}. Khách sẽ thấy lý do; yêu cầu này sẽ ngừng xử lý và không phát sinh phí.`),
    err, field('Lý do từ chối', reason, 'Nhập ít nhất 10 ký tự.'));
  const ok = h('button', { class: 'btn danger' }, 'Từ chối yêu cầu');
  const back = h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy bỏ');
  d.foot.append(back, ok);
  back.focus();
  ok.addEventListener('click', () => void busy(ok, async () => {
    err.replaceChildren();
    const note = reason.value.trim();
    if (note.length < 10) {
      err.replaceChildren(formError('Lý do từ chối phải từ 10 đến 255 ký tự'));
      reason.focus();
      return;
    }
    try {
      await api.post(`/api/maintenance/${t.requestId}/reject`, { reason: note });
      d.foot.inert = true;
      d.close(); done(); toast('Đã từ chối yêu cầu');
    } catch (e) { err.replaceChildren(formError(e instanceof Error ? e.message : errText(e))); }
  }));
}

async function assign(t: Ticket, done: () => void): Promise<void> {
  const d = openDialog('Phân công xử lý');
  const err = h('div');
  d.body.append(err);
  const staff = await api.get<Page<Staff>>('/api/staff?size=100').catch((e) => {
    err.replaceChildren(formError(errText(e)));
    return null;
  });
  // Chủ nhà, quản lý tự nhận xử lý cũng được: người đang đăng nhập luôn có trong danh sách, kẻo chưa có nhân viên nào thì không phân công được
  const me = loadSession();
  const options: Array<[string, string]> = me ? [[String(me.userId), `${me.name} (tôi)`]] : [];
  for (const s of staff?.items ?? []) {
    if (s.status === 'ACTIVE' && (!me || s.userId !== me.userId)) options.push([String(s.userId), s.fullName]);
  }
  const who = remotePicker(async (q) => options.filter(([, name]) => name.toLowerCase().includes(q.toLowerCase())).slice(0, 12),
    { label: 'Người xử lý', placeholder: 'Tìm theo tên người xử lý…' });
  const hint = staff && !staff.items.length ? 'Chưa có nhân viên nào. Bạn có thể tự nhận xử lý, hoặc thêm nhân viên ở mục Nhân viên' : undefined;
  d.body.append(field('Người xử lý', who.root, hint));
  const ok = h('button', { class: 'btn' }, 'Phân công');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    if (!who.value()) { err.replaceChildren(formError('Chọn người xử lý.')); who.input.focus(); return; }
    try { await api.patch(`/api/maintenance-requests/${t.requestId}/assign`, { staffId: Number(who.value()) }); d.close(); toast(t.status === 'OPEN' ? 'Đã tiếp nhận yêu cầu' : 'Đã đổi người xử lý'); done(); }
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
