import { optionPicker, roomOption } from '../ui/roomPicker';
import { closingMeters } from '../ui/closingMeters';
import { contractTemplateField, manageContractTemplates } from './contractTemplates';
import { h, busy } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, ApiError, errText, Page } from '../lib/api';
import { restoreVi } from '../lib/vi';
import { date, dateTime, money, isoDay } from '../lib/format';
import { loadLive } from '../data/live';
import type { Contract, ContractDetail } from '../data/types';
import { tenantPicker } from '../ui/tenantPicker';
import { primaryResidenceBox, primaryResidences, residentsBox, tempBadge } from '../ui/occupancy';
import { confirmDialog, dl, emptyState, field, formError, input, openDialog, pageHead, plate, select, statusBadge, table, toast } from '../ui/kit';

export const ADJ: Record<string, string> = {
  PRICE_CHANGE: 'Đổi giá thuê', DEPOSIT_CHANGE: 'Đổi tiền cọc', PAYMENT_SCHEDULE: 'Đổi chu kỳ và hạn trả', PAYMENT_TERMS: 'Sửa điều khoản thanh toán',
  UTILITY_TERMS: 'Sửa điều khoản điện nước', PDF_GENERATED: 'Tạo bản PDF', SIGNED: 'Ký hợp đồng', EXTENSION: 'Gia hạn', TENANT_CHANGE: 'Đổi người đứng tên',
  ROOM_TRANSFER: 'Chuyển phòng', TERMINATED: 'Chấm dứt hợp đồng',
};

const PAYMENT_METHODS: Array<[string, string]> = [
  ['', 'Chưa chọn'], ['CASH', 'Tiền mặt'], ['TRANSFER', 'Chuyển khoản'], ['BOTH', 'Cả hai'],
];

export async function contractsPage(view: HTMLElement, _p: Record<string, string>, query: URLSearchParams): Promise<void> {
  const state = { keyword: '', status: '' };
  const holder = h('div');
  const q = input({ type: 'search', placeholder: 'Mã hợp đồng, tên khách hoặc phòng', 'aria-label': 'Tìm hợp đồng' });
  const status = select([['', 'Mọi trạng thái'], ['ACTIVE', 'Đang hiệu lực'], ['EXPIRING_SOON', 'Sắp hết hạn'], ['EXPIRED', 'Đã hết hạn'], ['TERMINATED', 'Đã chấm dứt']], '', { 'aria-label': 'Lọc theo trạng thái hợp đồng' });
  const load = async () => {
    const [r, residenceRows] = await Promise.all([
      api.get<Page<Contract>>(`/api/contracts?keyword=${encodeURIComponent(state.keyword)}&status=${state.status}&size=50`),
      primaryResidences().catch(() => null),
    ]);
    const residences = new Map(residenceRows?.map((row) => [row.contractId, row.residence]));
    holder.replaceChildren(table<Contract>([
      { key: 'c', label: 'Mã hợp đồng', render: (c) => h('span', { class: 'cell-main' }, c.contractCode) },
      { key: 'r', label: 'Phòng', render: (c) => plate(c.roomCode), sort: (a, b) => a.roomCode.localeCompare(b.roomCode) },
      { key: 't', label: 'Người thuê', render: (c) => c.tenantName },
      { key: 'p', label: 'Thời hạn', render: (c) => `${date(c.startDate)} – ${date(c.endDate)}`, sort: (a, b) => a.endDate.localeCompare(b.endDate) },
      { key: 'm', label: 'Giá thuê (₫)', num: true, render: (c) => money(c.monthlyRentPrice), sort: (a, b) => a.monthlyRentPrice - b.monthlyRentPrice },
      { key: 's', label: 'Trạng thái', render: (c) => statusBadge(c.status) },
      { key: 'tr', label: 'Tạm trú', render: (c) => {
        const residence = residences.get(c.contractId);
        return residence ? tempBadge(residence) : residenceRows ? '–' : 'Chưa tải được';
      } },
      { key: 'g', label: 'Ký', render: (c) => c.digitalSignatureUrl ? h('span', { class: 'st ok' }, icon('check', 14), 'Đã ký') : h('span', { class: 'st wait' }, icon('clock', 14), 'Chưa ký') },
    ], r.items, { onRow: (c) => openContract(c.contractId, load),
      empty: emptyState('Chưa có hợp đồng', state.keyword || state.status ? 'Không hợp đồng nào khớp bộ lọc.' : 'Lập hợp đồng đầu tiên từ một phòng đang trống.') }));
  };
  let timer: number | undefined;
  q.addEventListener('input', () => { clearTimeout(timer); timer = window.setTimeout(() => { state.keyword = q.value.trim(); void load(); }, 300); });
  status.addEventListener('change', () => { state.status = status.value; void load(); });

  view.replaceChildren(
    pageHead('Hợp đồng', 'Lập, gia hạn, đổi phòng và chấm dứt hợp đồng thuê.', [h('button', { class: 'btn secondary', onclick: manageContractTemplates }, 'Mẫu hợp đồng'), h('button', { class: 'btn', onclick: () => createContract(null, load) }, icon('plus', 16), 'Lập hợp đồng')]),
    h('section', { class: 'panel panel-flush' }, h('div', { class: 'toolbar' }, h('div', { class: 'grow' }, q), status), holder),
  );
  await load();
  const open = query.get('open');
  const nw = query.get('new');
  if (open) void openContract(Number(open), load);
  else if (nw) createContract(Number(nw), load);
}

async function createContract(roomId: number | null, done: () => void): Promise<void> {
  const data = await loadLive().catch(() => null);
  if (!data) { toast('Không tải được danh sách phòng, thử lại.', 'err'); return; }
  const { rooms: liveRooms } = data;
  const d = openDialog('Lập hợp đồng thuê', { width: 640 });
  const err = h('div');
  const tenant = tenantPicker({ label: 'Tìm người thuê' });
  const start = input({ type: 'date', value: isoDay() });
  const end = input({ type: 'date' });
  const rent = input({ type: 'number', min: '0', step: '0.01', placeholder: 'Mặc định theo phòng', class: 'input num-in' });
  const dep = input({ type: 'number', min: '0', step: '0.01', placeholder: 'Mặc định theo phòng', class: 'input num-in' });
  const cycle = select([['1', 'Mỗi tháng']]); // hóa đơn luôn lập theo tháng
  const due = input({ type: 'number', min: '1', max: '28', step: '1', required: true, value: '5', class: 'input num-in' });
  const method = select(PAYMENT_METHODS);
  const late = input({ type: 'number', min: '0', step: '0.01', value: '10000', class: 'input num-in' });
  // giữ chỗ đã duyệt: chọn đúng phòng và khách thì tiền giữ chỗ thành tiền cọc
  const bookings = await api.get<Array<{ bookingId: number; roomId: number; roomCode: string; tenantId: number; tenantName: string; depositPaid: number | null }>>('/api/chi/bookings?status=APPROVED').catch(() => null);
  const options = () => liveRooms.filter((r) => r.status === 'VACANT' && (!r.holdUntil || bookings?.some((b) => b.roomId === r.roomId && b.tenantId === Number(tenant.value()))))
    .map((r) => roomOption(r, money(r.price) + ' ₫/tháng'));
  const room = optionPicker(options, 'Tìm phòng', options().find(([id]) => Number(id) === roomId));
  const bookingError = bookings ? null : formError('Không tải được danh sách giữ chỗ. Mở lại hộp thoại để thử lại.');
  const template = contractTemplateField();
  const booking = select([['', 'Không gắn giữ chỗ']], '');
  const syncBooking = () => {
    const r = Number(room.value()); const t = Number(tenant.value());
    const fit = (bookings ?? []).filter((b) => b.roomId === r && b.tenantId === t);
    booking.replaceChildren(...[['', !bookings ? 'Không tải được giữ chỗ' : fit.length ? 'Không gắn giữ chỗ' : 'Không có giữ chỗ đã duyệt cho phòng và khách này'], ...fit.map((b) => [String(b.bookingId), `Giữ chỗ #${b.bookingId}${b.depositPaid ? ` · đã giữ ${money(b.depositPaid)} ₫` : ''}`])].map(([v, l]) => h('option', { value: v }, l)));
  };
  room.onChange(syncBooking); tenant.onChange(syncBooking); syncBooking();
  d.body.append(err,
    ...(bookingError ? [bookingError] : []),
    h('div', { class: 'form-grid' }, field('Phòng', room.root), field('Người thuê', tenant.root),
      field('Ngày bắt đầu', start), field('Ngày kết thúc', end),
      field('Giá thuê (₫/tháng)', rent), field('Tiền cọc (₫)', dep),
      field('Chu kỳ thanh toán', cycle), field('Hạn trả mỗi kỳ (ngày trong tháng)', due, 'Từ 1 đến 28'),
      field('Phương thức thanh toán', method), field('Phạt trễ hạn (₫/ngày)', late),
      template.root, field('Giữ chỗ đã duyệt', booking, 'Tiền giữ chỗ được tính vào tiền cọc')));
  const ok = h('button', { class: 'btn' }, 'Lập hợp đồng');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    err.replaceChildren();
    if (!room.value() || !start.value || !end.value) { err.replaceChildren(formError('Chọn phòng và nhập thời hạn hợp đồng.')); return; }
    if (!tenant.value()) { err.replaceChildren(formError('Chọn người thuê (gõ tên hoặc số điện thoại để tìm). Khách mới thì thêm ở màn Khách hàng trước.')); return; }
    try {
      const c = await api.post<Contract>('/api/contracts', {
        roomId: Number(room.value()), tenantId: Number(tenant.value()), startDate: start.value, endDate: end.value,
        monthlyRentPrice: rent.value ? Number(rent.value) : null, depositAmount: dep.value ? Number(dep.value) : null,
        paymentCycleMonths: Number(cycle.value), paymentDueDay: Number(due.value), lateFeePerDay: Number(late.value),
        paymentMethod: method.value || null,
        templateId: template.value(), bookingId: booking.value ? Number(booking.value) : null,
      });
      d.close();
      toast(`Đã lập hợp đồng ${c.contractCode}`);
      done();
      void openContract(c.contractId, done);
    } catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}

/** Người ở ghép của phòng trong hợp đồng: một người đứng tên, những người còn lại khai ở đây (CCCD, ngày vào ở, tạm trú). */
function residentsSection(c: Contract): HTMLElement {
  const roomId = c.roomId;
  const box = h('div', null, h('h3', { style: 'margin-bottom:10px' }, 'Người ở cùng'), h('p', { class: 'muted' }, 'Đang tải…'));
  void api.get<{ maxOccupants: number }>(`/api/chi/rooms/${roomId}`).then((r) => r.maxOccupants, () => 0)
    .then((max) => box.replaceChildren(h('h3', { style: 'margin-bottom:10px' }, 'Người ở cùng'), residentsBox(roomId, max)));
  return box;
}

async function openContract(id: number, reload: () => void): Promise<void> {
  const detail = await api.get<ContractDetail>(`/api/contracts/${id}`).catch((e) => { toast(errText(e), 'err'); return null; });
  if (!detail) return;
  const c = detail.contract;
  const history = detail.adjustments.filter((a) => !(isNum(a.oldValue) && isNum(a.newValue) && Number(a.oldValue) === Number(a.newValue)));
  const live = c.status === 'ACTIVE' || c.status === 'EXPIRING_SOON';
  const draft = c.status === 'DRAFT';
  const editable = draft || c.status === 'CHANGE_REQUESTED';
  // hết hạn mà chưa thanh lý: khách vẫn ở, nên vẫn trả phòng, chấm dứt, gia hạn được
  const occupying = live || c.status === 'EXPIRED';
  const d = openDialog(`Hợp đồng ${c.contractCode}`, { drawer: true, width: 620 });
  const refresh = () => { d.close(); reload(); void openContract(id, reload); };
  const status = h('div', { class: 'stack', style: 'gap:8px' });
  const sendError = h('div', { hidden: true });
  void fillStatus(status, c, live, refresh, d.close);

  d.body.append(
    sendError,
    h('div', { style: 'display:flex;gap:10px;align-items:center;flex-wrap:wrap' }, plate(c.roomCode, 'lg'), h('b', { style: 'font-size:16px' }, c.tenantName), statusBadge(c.status)),
    dl([
      ['Thời hạn', `${date(c.startDate)} – ${date(c.endDate)}`], ['Giá thuê', `${money(c.monthlyRentPrice)} ₫/tháng`], ['Tiền cọc', `${money(c.depositAmount)} ₫`],
      ['Thanh toán', `${c.paymentCycleMonths} tháng một lần, hạn ngày ${c.paymentDueDay}`], ['Phạt trễ hạn', `${money(c.lateFeePerDay ?? 0)} ₫/ngày`],
      ['Phương thức thanh toán', PAYMENT_METHODS.find(([value]) => value === c.paymentMethod)?.[1] ?? '–'],
      ['Điều khoản điện', c.electricTerms ?? '–'], ['Điều khoản nước', c.waterTerms ?? '–'], ['Dịch vụ chung', c.serviceTerms ?? '–'], ['Điều kiện hoàn cọc', c.depositRefundConditions ?? '–'],
      ['Chữ ký', c.digitalSignatureUrl ? h('img', { src: c.digitalSignatureUrl, alt: 'Chữ ký', style: 'height:56px;border:1px solid var(--line);border-radius:6px;background:#fff' }) : 'Chưa ký'],
    ]),
    status,
    ...(occupying ? [
      h('section', null, h('h3', null, 'Tạm trú người đứng tên'), primaryResidenceBox(c.tenantId, c.contractId, undefined, reload)),
      residentsSection(c),
    ] : []),
    h('div', null, h('h3', { style: 'margin-bottom:10px' }, 'Lịch sử thay đổi'),
      history.length
        ? h('ol', { class: 'timeline' }, ...history.map((a) => h('li', null, h('span', { class: 'pip' }),
            h('div', null, h('b', null, ADJ[a.adjustmentType] ?? a.adjustmentType), h('span', null, `${a.oldValue ? fmtVal(a.oldValue) + ' → ' : ''}${fmtVal(a.newValue ?? '')} · ${dateTime(a.adjustedAt)}`)))))
        : h('p', { class: 'muted' }, 'Chưa có thay đổi nào.')),
  );

  const act = (label: string, ic: Parameters<typeof icon>[0], fn: () => void, cls = 'secondary', enabled = live,
    disabledReason = 'Hợp đồng không còn hiệu lực') =>
    h('button', { class: `btn ${cls} sm`, disabled: !enabled, title: enabled ? null : disabledReason, onclick: fn }, icon(ic, 14), label);
  const pdf = h('button', { class: 'btn secondary sm', onclick: () => api.download(`/api/contracts/${id}/pdf`, `hop-dong-${c.contractCode}.pdf`).catch((e) => toast(errText(e), 'err')) }, icon('download', 14), 'Tải PDF');
  const send = h('button', { class: 'btn secondary sm', disabled: !draft && !live }, icon('send', 14), 'Gửi khách');
  send.addEventListener('click', () => busy(send, async () => {
    sendError.hidden = true;
    try {
      if (!draft) {
        const message = restoreVi(await sendMsg(id));
        toast(message, /chua co tai khoan|chưa có tài khoản/i.test(message) ? 'err' : 'ok');
        return;
      }
      const { temporaryPassword } = await api.post<{ temporaryPassword: string | null }>(`/api/contracts/${id}/submit`);
      toast('Đã gửi hợp đồng cho khách');
      if (temporaryPassword) {
        const account = openDialog('Đã cấp tài khoản cho khách', { onClose: refresh });
        account.body.append(h('p', null, 'Khách đăng nhập bằng số điện thoại đã đăng ký. Mật khẩu tạm chỉ hiện một lần.'),
          dl([['Mật khẩu tạm', temporaryPassword]]));
        account.foot.append(h('button', { class: 'btn', onclick: account.close }, 'Xong'));
      } else {
        refresh();
      }
    } catch (e) {
      if (draft) {
        sendError.replaceChildren(formError(errText(e)));
        sendError.hidden = false;
        sendError.scrollIntoView({ block: 'nearest' });
      } else {
        toast(errText(e), 'err');
      }
    }
  }));
  d.foot.append(
    h('div', { style: 'display:flex;gap:6px;flex-wrap:wrap;margin-right:auto' },
      pdf, send,
      act('Ký', 'sign', () => signPad(id, refresh))),
    h('div', { style: 'display:flex;gap:6px;flex-wrap:wrap' },
      act('Sửa điều khoản', 'edit', () => editTerms(c, refresh), 'secondary', editable, 'Điều khoản đã khóa'),
      act('Gia hạn', 'calendar', () => extend(c, refresh), 'secondary', occupying),
      act('Đổi người đứng tên', 'user', () => changeTenant(c, refresh)), act('Đổi phòng', 'key', () => transfer(c, refresh))),
  );
  if (occupying) {
    d.body.append(h('div', { class: 'stack', style: 'gap:10px' },
      h('div', { class: 'panel-body', style: 'border:1px solid var(--line);border-radius:10px;display:flex;gap:12px;align-items:center;justify-content:space-between;flex-wrap:wrap' },
        h('div', null, h('b', null, c.status === 'EXPIRED' ? 'Hợp đồng đã hết hạn, khách còn ở. Khách trả phòng hay gia hạn?' : 'Khách trả phòng?'), h('p', { class: 'muted', style: 'margin:2px 0 0' }, 'Làm thủ tục Trả phòng: kiểm tra phòng, quyết toán công nợ với tiền cọc, hoàn cọc rồi mới thanh lý hợp đồng.')),
        h('a', { class: 'btn', href: `#/checkout?contract=${c.contractId}`, onclick: () => d.close() }, icon('logout', 16), 'Làm thủ tục trả phòng')),
      h('details', { class: 'danger-zone' }, h('summary', { style: 'cursor:pointer;font-weight:600' }, 'Chấm dứt hợp đồng sớm (hiếm, không hoàn tác)'),
        h('p', null, 'Chỉ dùng khi hợp đồng phải dừng ngay mà không qua trả phòng, ví dụ nhập nhầm hoặc hai bên hủy trước khi vào ở. Không chấm dứt được khi còn nợ hoặc khi đang có yêu cầu trả phòng chưa xong.'),
        h('button', { class: 'btn danger', onclick: () => void terminate(c, refresh) }, icon('x', 16), 'Chấm dứt hợp đồng sớm'))));
  }
}

export const isNum = (v: string | null): v is string => v !== null && /^-?\d+(\.\d+)?$/.test(v);
/** Số trong lịch sử (3000000.00) hiện dạng 3.000.000; chữ và ngày giữ nguyên. */
export const fmtVal = (v: string): string => (isNum(v) && v.replace(/[-.]/g, '').length >= 5 ? money(v) : v);

async function sendMsg(id: number): Promise<string> {
  const r = await api.post<unknown>(`/api/contracts/${id}/send`);
  return typeof r === 'string' ? r : 'Đã gửi';
}

function editTerms(c: Contract, done: () => void): void {
  const d = openDialog('Sửa điều khoản hợp đồng', { width: 640 });
  const err = h('div');
  const rent = input({ type: 'number', min: '0', step: '0.01', required: true, value: String(c.monthlyRentPrice), class: 'input num-in' });
  const dep = input({ type: 'number', min: '0', step: '0.01', required: true, value: String(c.depositAmount), class: 'input num-in' });
  const due = input({ type: 'number', min: '1', max: '28', value: String(c.paymentDueDay), class: 'input num-in' });
  const method = select(PAYMENT_METHODS, c.paymentMethod ?? '');
  if (c.paymentMethod) method.options[0].disabled = true;
  const late = input({ type: 'number', min: '0', step: '0.01', required: true, value: String(c.lateFeePerDay ?? 0), class: 'input num-in' });
  const el = input({ value: c.electricTerms ?? '' });
  const wa = input({ value: c.waterTerms ?? '' });
  const refund = h('textarea', { class: 'textarea', 'aria-label': 'Điều kiện hoàn cọc' }, c.depositRefundConditions ?? '') as HTMLTextAreaElement;
  const svc = h('textarea', { class: 'textarea', 'aria-label': 'Dịch vụ chung', placeholder: 'Ví dụ: rác, vệ sinh khu chung, giữ xe, internet, quy định sử dụng' }, c.serviceTerms ?? '') as HTMLTextAreaElement;
  d.body.append(err, h('div', { class: 'form-grid' }, field('Giá thuê (₫)', rent), field('Tiền cọc (₫)', dep), field('Hạn trả (ngày)', due), field('Phạt trễ hạn (₫/ngày)', late),
    field('Phương thức thanh toán', method),
    field('Điều khoản điện', el), field('Điều khoản nước', wa), h('div', { class: 'full' }, field('Dịch vụ chung', svc)), h('div', { class: 'full' }, field('Điều kiện hoàn cọc', refund))));
  const ok = h('button', { class: 'btn' }, 'Lưu');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    err.replaceChildren();
    if (![rent, dep, due, late].every((control) => control.checkValidity())) { err.replaceChildren(formError('Kiểm tra giá thuê, tiền cọc và hạn thanh toán.')); return; }
    // cọc mới thấp hơn số đã thu: cảnh báo trước vì tiền đã nhận không tự hoàn lại
    const dinfo = await api.get<{ collected: number }>(`/api/contracts/${c.contractId}/deposit`).catch(() => null);
    if (!dinfo) { err.replaceChildren(formError('Không tải được tiền cọc đã thu. Bấm Lưu để thử lại.')); return; }
    if (Number(dep.value) < dinfo.collected && !(await confirmDialog('Cọc thấp hơn số đã thu', `Đã thu ${money(dinfo.collected)} ₫ nhưng cọc mới chỉ ${money(Number(dep.value))} ₫. Tiền đã thu không tự hoàn lại. Vẫn lưu?`, 'Vẫn lưu', true))) return;
    try {
      await api.put(`/api/contracts/${c.contractId}/pricing`, { monthlyRentPrice: Number(rent.value), depositAmount: Number(dep.value), paymentDueDay: Number(due.value) });
      await api.put(`/api/contracts/${c.contractId}/payment-terms`, {
        lateFeePerDay: Number(late.value), depositRefundConditions: refund.value, paymentMethod: method.value || null,
      });
      await api.put(`/api/contracts/${c.contractId}/utility-terms`, { electricTerms: el.value, waterTerms: wa.value, serviceTerms: svc.value });
      d.close(); toast('Đã lưu điều khoản'); done();
    } catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}

function extend(c: Contract, done: () => void): void {
  const d = openDialog('Gia hạn hợp đồng');
  const err = h('div');
  const end = input({ type: 'date', min: c.endDate });
  d.body.append(err, h('p', null, `Hiện hết hạn ngày ${date(c.endDate)}.`), field('Ngày hết hạn mới', end));
  const ok = h('button', { class: 'btn' }, 'Gia hạn');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    try { await api.put(`/api/contracts/${c.contractId}/extend`, { newEndDate: end.value }); d.close(); toast('Đã gia hạn'); done(); }
    catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}

async function transfer(c: Contract, done: () => void): Promise<void> {
  const data = await loadLive().catch(() => null);
  if (!data) { toast('Không tải được danh sách phòng, thử lại.', 'err'); return; }
  const { rooms: liveRooms } = data;
  const d = openDialog('Đổi phòng cho khách');
  const err = h('div');
  const room = optionPicker(() => liveRooms.filter((r) => r.status === 'VACANT' && !r.holdUntil && r.roomId !== c.roomId)
    .map((r) => roomOption(r, money(r.price) + ' ₫/tháng')), 'Tìm phòng mới');
  const period = input({ type: 'number', min: '1', step: '1', placeholder: 'Mã kỳ ghi chỉ số (tùy chọn)' });
  const e = input({ type: 'number', min: '0', step: '1', placeholder: 'Số điện chốt phòng cũ', class: 'input num-in' });
  const w = input({ type: 'number', min: '0', step: '1', placeholder: 'Số nước chốt phòng cũ', class: 'input num-in' });
  const meters = closingMeters(c.roomId, e, w);
  d.body.append(err, field('Phòng mới', room.root), meters.status,
    h('p', { class: 'muted' }, 'Nhập mã kỳ và cả hai chỉ số để chốt phòng cũ. Bỏ trống mã kỳ nếu chưa chốt.'),
    h('div', { class: 'form-grid' }, field('Kỳ ghi chỉ số', period), meters.electric, meters.water));
  const ok = h('button', { class: 'btn' }, 'Đổi phòng');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    if (!room.value()) { err.replaceChildren(formError('Chọn phòng mới.')); return; }
    if (period.value && (!period.checkValidity() || !e.value || !w.value || !e.checkValidity() || !w.checkValidity())) {
      err.replaceChildren(formError('Nhập mã kỳ hợp lệ và đủ chỉ số điện, nước.')); return;
    }
    try {
      await api.post(`/api/contracts/${c.contractId}/transfer`, { newRoomId: Number(room.value()), periodId: period.value ? Number(period.value) : null, closingElectric: period.value ? Number(e.value) : null, closingWater: period.value ? Number(w.value) : null });
      d.close(); toast('Đã đổi phòng, phòng cũ đã trống'); done();
    } catch (x) { err.replaceChildren(formError(errText(x))); }
  }));
}

async function terminate(c: Contract, done: () => void): Promise<void> {
  const d = openDialog('Chấm dứt hợp đồng sớm');
  const err = h('div');
  const reason = h('textarea', { class: 'textarea', placeholder: 'Ví dụ: Hai bên thỏa thuận hủy, khách chưa vào ở (ít nhất 10 ký tự)' }) as HTMLTextAreaElement;
  const code = input({ placeholder: `Gõ ${c.roomCode}`, autocomplete: 'off', 'aria-label': 'Gõ lại mã phòng để xác nhận' });
  const fe = input({ type: 'number', min: '0', class: 'input num-in', placeholder: 'Số điện cuối (tùy chọn)' });
  const fw = input({ type: 'number', min: '0', class: 'input num-in', placeholder: 'Số nước cuối (tùy chọn)' });
  const meters = closingMeters(c.roomId, fe, fw, false);
  const forfeit = h('input', { type: 'checkbox', 'aria-label': 'Tịch thu tiền cọc' }) as HTMLInputElement;
  d.body.append(err,
    h('p', null, `Hợp đồng ${c.contractCode} dừng ngay, phòng ${c.roomCode} trở về trống và không hoàn tác được. Tiền cọc không được quyết toán ở đây: cần hoàn cọc cho khách thì dùng Trả phòng; nếu giữ lại cọc thì tích ô tịch thu bên dưới.`),
    field('Lý do (bắt buộc)', reason),
    h('p', { class: 'muted' }, 'Nhập cả hai chỉ số nếu muốn chốt điện nước.'), meters.status,
    h('div', { class: 'form-grid' }, meters.electric, meters.water),
    h('label', { style: 'display:flex;gap:8px;align-items:center' }, forfeit, 'Tịch thu tiền cọc đã thu (bắt buộc tích nếu hợp đồng đã thu cọc)'),
    field(`Gõ lại mã phòng ${c.roomCode} để xác nhận`, code));
  const ok = h('button', { class: 'btn danger', disabled: true }, 'Chấm dứt hợp đồng');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Giữ hợp đồng'), ok);
  const check = () => { (ok as HTMLButtonElement).disabled = reason.value.trim().length < 10 || code.value.trim().toLowerCase() !== c.roomCode.toLowerCase(); };
  reason.addEventListener('input', check); code.addEventListener('input', check);
  ok.addEventListener('click', () => busy(ok, async () => {
    if (![fe, fw].every((control) => control.checkValidity())) { err.replaceChildren(formError('Chỉ số phải là số nguyên không âm.')); return; }
    if ((fe.value === '') !== (fw.value === '')) { err.replaceChildren(formError('Muốn chốt số cuối thì nhập đủ cả số điện và số nước, hoặc để trống cả hai.')); return; }
    try {
      await api.post(`/api/contracts/${c.contractId}/terminate`, {
        reason: reason.value.trim(), confirmRoomCode: code.value.trim(),
        finalElectricMeter: fe.value === '' ? null : Number(fe.value), finalWaterMeter: fw.value === '' ? null : Number(fw.value),
        forfeitDeposit: forfeit.checked,
      });
      d.close(); toast('Đã chấm dứt hợp đồng, phòng đã trống'); done();
    } catch (x) {
      // 409: phòng đang có yêu cầu trả phòng chưa xong, phải xử lý bên Trả phòng
      if (x instanceof ApiError && x.status === 409 && /tra phong/i.test(x.message)) {
        err.replaceChildren(formError('Hợp đồng đang có yêu cầu trả phòng chưa xử lý. Hãy hoàn tất thanh lý hoặc hủy yêu cầu ở màn Trả phòng trước, rồi chấm dứt lại.'),
          h('a', { class: 'btn secondary sm', href: `#/checkout?contract=${c.contractId}`, onclick: d.close }, 'Mở Trả phòng'));
      } else err.replaceChildren(formError(errText(x)));
    }
  }));
}

/** Bảng vẽ chữ ký bằng chuột hoặc ngón tay, gửi lên dạng ảnh PNG. */
export function signPad(id: number, done: () => void, mine = false): void {
  const d = openDialog('Ký hợp đồng');
  const err = h('div');
  const canvas = h('canvas', { width: 520, height: 200, style: 'width:100%;height:auto;touch-action:none;border:1.5px dashed var(--line-strong);border-radius:8px;background:#fff;cursor:crosshair', 'aria-label': 'Vùng ký tên' }) as HTMLCanvasElement;
  const ctx = canvas.getContext('2d')!;
  ctx.lineWidth = 3; ctx.lineCap = 'round'; ctx.strokeStyle = '#14231c';
  let drawing = false; let dirty = false;
  const pos = (e: PointerEvent) => { const r = canvas.getBoundingClientRect(); return [(e.clientX - r.left) * (canvas.width / r.width), (e.clientY - r.top) * (canvas.height / r.height)]; };
  canvas.addEventListener('pointerdown', (e) => { drawing = true; canvas.setPointerCapture(e.pointerId); const [x, y] = pos(e); ctx.beginPath(); ctx.moveTo(x, y); });
  canvas.addEventListener('pointermove', (e) => { if (!drawing) return; const [x, y] = pos(e); ctx.lineTo(x, y); ctx.stroke(); dirty = true; });
  canvas.addEventListener('pointerup', () => (drawing = false));
  d.body.append(err, h('p', { class: 'muted' }, 'Ký vào khung bên dưới. Chữ ký chỉ lưu được một lần cho mỗi hợp đồng.'), canvas);
  const clearBtn = h('button', { class: 'btn ghost', onclick: () => { ctx.clearRect(0, 0, canvas.width, canvas.height); dirty = false; } }, 'Xóa để ký lại');
  const ok = h('button', { class: 'btn' }, 'Lưu chữ ký');
  d.foot.append(clearBtn, h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    if (!dirty) { err.replaceChildren(formError('Hãy ký vào khung trước khi lưu.')); return; }
    const blob = await new Promise<Blob | null>((res) => canvas.toBlob(res, 'image/png'));
    if (!blob) return;
    if (mine && !(await confirmDialog('Xác nhận ký hợp đồng', 'Chữ ký chỉ lưu được một lần và không sửa lại được. Bạn đã đọc kỹ điều khoản và đồng ý ký?', 'Đồng ý ký'))) return;
    try { await api.upload(mine ? `/api/me/contracts/${id}/sign` : `/api/contracts/${id}/sign`, blob); d.close(); toast('Đã lưu chữ ký'); done(); }
    catch (x) { err.replaceChildren(formError(errText(x))); }
  }));
}

interface DepositInfo { required: number; collected: number; remaining: number }

/** Hợp đồng đã đủ thủ tục nhận phòng chưa: biên bản bàn giao và tiền cọc đã thu. */
async function fillStatus(box: HTMLElement, c: Contract, live: boolean, refresh: () => void, closeDrawer: () => void): Promise<void> {
  box.replaceChildren(h('p', { class: 'muted' }, 'Đang tải tình trạng nhận phòng…'));
  const [deposit, inspection] = await Promise.allSettled([
    api.get<DepositInfo>(`/api/contracts/${c.contractId}/deposit`),
    api.get<Array<{ contractId: number | null }>>(`/api/chi/checkin-inspections?roomId=${c.roomId}`),
  ]);
  const dep = deposit.status === 'fulfilled' ? deposit.value : null;
  const handed = inspection.status === 'fulfilled' ? inspection.value.some((x) => x.contractId === c.contractId) : null;
  const retry = () => void fillStatus(box, c, live, refresh, closeDrawer);
  const failed = (label: string) => h('div', null, formError('Không tải được ' + label + '.'),
    h('button', { class: 'btn secondary sm', onclick: retry }, 'Thử lại'));
  const row = (ok: boolean, title: string, text: string, action?: HTMLElement) =>
    h('div', { style: 'display:flex;gap:10px;align-items:center;justify-content:space-between;flex-wrap:wrap;padding:10px 12px;border:1px solid var(--line);border-radius:8px' },
      h('span', { style: 'display:flex;gap:8px;align-items:center' }, icon(ok ? 'check' : 'alert', 16), h('span', null, h('b', null, title), ` ${text}`)), action ?? null);
  box.replaceChildren(
    h('h3', { style: 'margin-bottom:2px' }, 'Tình trạng nhận phòng'),
    handed === null ? failed('biên bản bàn giao') : row(handed, 'Bàn giao phòng:', handed ? 'đã có biên bản' : 'chưa có biên bản',
      !handed && live ? h('a', { class: 'btn sm', href: `#/checkin?contract=${c.contractId}`, onclick: closeDrawer }, 'Bàn giao phòng') : undefined),
    !dep ? failed('tiền cọc') : row(dep.remaining <= 0, 'Tiền cọc:', `đã thu ${money(dep.collected)} trên ${money(dep.required)} ₫`,
      dep.remaining > 0 && live ? h('button', { class: 'btn sm', onclick: () => collectDeposit(c, dep.remaining, refresh) }, 'Thu cọc') : undefined),
  );
}

function collectDeposit(c: Contract, remaining: number, done: () => void): void {
  const d = openDialog('Thu tiền cọc', { width: 420 });
  const err = h('div');
  const amount = input({ type: 'number', min: '0.01', step: '0.01', required: true, value: String(remaining), class: 'input num-in' });
  d.body.append(err, h('p', null, `Hợp đồng ${c.contractCode} còn thiếu ${money(remaining)} ₫ tiền cọc.`), field('Số tiền vừa nhận (₫)', amount));
  const ok = h('button', { class: 'btn' }, 'Ghi nhận thu cọc');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    if (!amount.checkValidity()) { err.replaceChildren(formError('Nhập số tiền vừa nhận lớn hơn 0.')); return; }
    try { await api.post(`/api/contracts/${c.contractId}/deposit`, { amount: Number(amount.value) }); d.close(); toast('Đã lập phiếu thu cọc'); done(); }
    catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}

/** UC49: đổi người đứng tên hợp đồng (người mới phải ký lại). */
async function changeTenant(c: Contract, done: () => void): Promise<void> {
  const d = openDialog('Đổi người đứng tên hợp đồng');
  const err = h('div');
  const who = tenantPicker({ available: true, exclude: c.tenantId, label: 'Tìm người đứng tên mới' });
  d.body.append(err, h('p', null, `Hợp đồng ${c.contractCode} hiện đứng tên ${c.tenantName}. Người mới phải ký lại và chưa có hợp đồng nào khác.`), field('Người đứng tên mới', who.root));
  const ok = h('button', { class: 'btn' }, 'Đổi người đứng tên');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    if (!who.value()) { err.replaceChildren(formError('Chọn người đứng tên mới.')); return; }
    try { await api.patch(`/api/contracts/${c.contractId}`, { tenantId: Number(who.value()) }); d.close(); toast('Đã đổi người đứng tên, người mới cần ký lại'); done(); }
    catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}
