import './contracts.css';
import { optionPicker, roomOption } from '../ui/roomPicker';
import { closingMeters } from '../ui/closingMeters';
import { signedImageError, signedImagePicker, viewSignedImage } from '../ui/signedImage';
import { manageContractTemplates } from './contractTemplates';
import { contractForm } from '../ui/contractForm';
import { routeLine, type Stop } from '../ui/route';
import { contractCharges } from './contractCharges';
import { invoiceMoney } from './invoiceStatementView';
import { h, busy } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, ApiError, can, errText, Page, PROPERTY_ID } from '../lib/api';
import { restoreVi } from '../lib/vi';
import { date, dateTime, money, isoDay } from '../lib/format';
import { loadLive } from '../data/live';
import type { Adjustment, Contract, ContractAddendum, ContractDetail, ContractSignature, ContractSubmit, ContractVersion } from '../data/types';
import { tenantPicker } from '../ui/tenantPicker';
import { residentsBox } from '../ui/occupancy';
import { addendumStatusBadge, confirmDialog, dl, emptyState, errorState, field, formError, input, openDialog, pageHead, plate, secretText, select, skeletonRows, statusBadge, statusLabel, table, toast } from '../ui/kit';
import { residenceReminderLine } from './shortStays';
import { PAGE_SIZES, pager } from '../ui/pager';
import { tenantLink } from './tenants';

export const ADJ: Record<string, string> = {
  PRICE_CHANGE: 'Đổi giá thuê', DEPOSIT_CHANGE: 'Đổi tiền cọc', PAYMENT_SCHEDULE: 'Đổi chu kỳ và hạn trả', PAYMENT_TERMS: 'Sửa điều khoản thanh toán',
  UTILITY_TERMS: 'Sửa điều khoản điện nước', PDF_GENERATED: 'Tạo bản PDF', SIGNED: 'Ký hợp đồng', EXTENSION: 'Gia hạn', TENANT_CHANGE: 'Đổi người đứng tên',
  ROOM_TRANSFER: 'Chuyển phòng', TERMINATED: 'Chấm dứt hợp đồng',
  CHARGE_SETTLED: 'Khoản phát sinh đã tất toán', REPAIR_SETTLED: 'Sửa chữa đã tất toán',
};

export const PAYMENT_METHODS: Array<[string, string]> = [
  ['', 'Chưa chọn'], ['CASH', 'Tiền mặt'], ['TRANSFER', 'Chuyển khoản'], ['BOTH', 'Cả hai'],
];

export const PRE_EFFECTIVE = ['DRAFT', 'PENDING_TENANT_SIGN', 'CHANGE_REQUESTED', 'PENDING_LANDLORD_SIGN'];
const CONTRACT_STATUSES = [...PRE_EFFECTIVE, 'ACTIVE', 'EXPIRING_SOON', 'EXPIRED', 'TERMINATED', 'CANCELLED'];
const STATUS_GROUPS: Array<[string, string]> = [
  ['ACTIVE,EXPIRING_SOON', 'Đang hiệu lực'],
  ['PENDING_TENANT_SIGN,PENDING_LANDLORD_SIGN,CHANGE_REQUESTED', 'Chờ ký'],
  ['EXPIRED,TERMINATED,CANCELLED', 'Đã kết thúc'],
];
const ENDING_OPTIONS: Array<[string, string]> = [['', 'Mọi thời hạn'], ['30', 'Trong 30 ngày'], ['60', 'Trong 60 ngày'], ['90', 'Trong 90 ngày']];
const SORT_OPTIONS: Array<[string, string]> = [
  ['createdAt:desc', 'Mới nhất'], ['endDate:asc', 'Sắp hết hạn trước'],
  ['startDate:asc', 'Ngày bắt đầu'], ['roomCode:asc', 'Mã phòng'], ['rent:asc', 'Giá thuê tăng dần'],
];
const DEFAULT_SORT = SORT_OPTIONS[0][0];

export function contractError(e: unknown): string {
  return e instanceof ApiError && e.status === 409 ? e.message : errText(e);
}

export function overstayText(c: Contract): string {
  const days = Math.round((Date.parse(isoDay()) - Date.parse(c.endDate)) / 86400000);
  return `Ở quá hạn ${Math.max(0, days)} ngày`;
}

export async function contractsPage(view: HTMLElement, _p: Record<string, string>, query: URLSearchParams): Promise<void> {
  const requestedPage = Number(query.get('page'));
  let page = Number.isSafeInteger(requestedPage) ? Math.max(0, Math.min(requestedPage - 1, 100_000)) : 0;
  const requestedSize = Number(query.get('size'));
  let size = PAGE_SIZES.includes(requestedSize) ? requestedSize : PAGE_SIZES[0];
  const requestedStatuses = [...new Set((query.get('status') ?? '').split(',').map((code) => code.trim()))];
  const statusOptions: Array<[string, string]> = [
    ['', 'Mọi trạng thái'], ...STATUS_GROUPS,
    ...CONTRACT_STATUSES.map((code): [string, string] => [code, code === 'ACTIVE' ? 'Chỉ đang hiệu lực' : statusLabel(code)]),
  ];
  let initialStatus = '';
  if (requestedStatuses.every((code) => CONTRACT_STATUSES.includes(code))) {
    initialStatus = statusOptions.find(([value]) => {
      const codes = value.split(',');
      return codes.length === requestedStatuses.length && codes.every((code) => requestedStatuses.includes(code));
    })?.[0] ?? requestedStatuses.join(',');
    if (!statusOptions.some(([value]) => value === initialStatus)) {
      statusOptions.push([initialStatus, requestedStatuses.map(statusLabel).join(', ')]);
    }
  }
  const search = input({ type: 'search', placeholder: 'Mã hợp đồng, tên khách hoặc phòng', value: query.get('keyword') ?? '' });
  const status = select(statusOptions, initialStatus);
  const ending = select(ENDING_OPTIONS, query.get('endingWithinDays') ?? '');
  const order = select(SORT_OPTIONS, `${query.get('sort') ?? 'createdAt'}:${query.get('dir') ?? 'desc'}`);
  const rangeInputs = [
    { label: 'Ngày bắt đầu', from: 'startFrom', to: 'startTo', type: 'date' },
    { label: 'Ngày kết thúc', from: 'endFrom', to: 'endTo', type: 'date' },
    { label: 'Giá thuê (₫)', from: 'rentMin', to: 'rentMax', type: 'number' },
  ].map(({ label, from, to, type }) => ({
    label, from, to, type,
    min: input({ type, value: query.get(from) ?? '', step: type === 'number' ? '0.01' : undefined }),
    max: input({ type, value: query.get(to) ?? '', step: type === 'number' ? '0.01' : undefined }),
  }));
  const extra = h('details', { class: 'contract-filter-options' }, h('summary', null, 'Lọc thêm'),
    h('div', { class: 'contract-filter-ranges' }, rangeInputs.map((range) => h('fieldset', null,
      h('legend', null, range.label), h('div', { class: 'contract-filter-pair' },
        field(`${range.label} từ`, range.min), field(`${range.label} đến`, range.max))))));
  const resetButton = () => h('button', { type: 'button', class: 'btn secondary', onclick: clearFilters }, 'Xóa lọc');
  const reset = resetButton();
  const summary = h('p', { class: 'contract-filter-summary' });
  const holder = h('div', { class: 'contract-list-results' });
  let requestNo = 0;
  let timer: number | undefined;

  function params() {
    const out = new URLSearchParams();
    const [sort, dir] = order.value.split(':');
    for (const [key, value] of [
      ['keyword', search.value.trim()], ['status', status.value], ['endingWithinDays', ending.value],
      ...rangeInputs.flatMap((range) => [[range.from, range.min.value], [range.to, range.max.value]]),
      ['sort', order.value === DEFAULT_SORT ? '' : sort], ['dir', order.value === DEFAULT_SORT ? '' : dir],
      ['page', page ? String(page + 1) : ''], ['size', size === PAGE_SIZES[0] ? '' : String(size)],
    ]) {
      if (value) out.set(key, value);
    }
    return out;
  }

  function saveUrl(replace = false) {
    const queryString = params().toString();
    const hash = '#/contracts' + (queryString ? `?${queryString}` : '');
    if (hash === location.hash) return;
    // Lưu lịch sử mà không dựng lại trang khi nhập từ khóa. Quay lại vẫn đi qua router hash.
    if (replace) history.replaceState(history.state, '', hash);
    else history.pushState(history.state, '', hash);
  }

  function filterLabels() {
    const labels: string[] = [];
    if (search.value.trim()) labels.push(`Từ khóa “${search.value.trim()}”`);
    if (status.value) labels.push(`Trạng thái ${status.selectedOptions[0].text}`);
    if (ending.value) labels.push(`Hết hạn trong ${ending.value} ngày`);
    for (const { label, type, min, max } of rangeInputs) {
      const format = (value: string) => type === 'date' ? date(value) : money(Number(value));
      if (min.value || max.value) labels.push(`${label} ${min.value ? format(min.value) : '…'} – ${max.value ? format(max.value) : '…'}`);
    }
    return labels;
  }

  function showLoading() {
    holder.replaceChildren(h('div', { class: 'panel-body' },
      h('p', { class: 'contract-list-status', role: 'status' }, 'Đang tải hợp đồng…')), skeletonRows(4));
  }

  async function load(focus?: 'size' | 'page'): Promise<void> {
    if (!view.isConnected) return;
    const request = ++requestNo;
    const labels = filterLabels();
    const sortLabel = order.value === DEFAULT_SORT ? [] : [`Sắp xếp ${order.selectedOptions[0].text}`];
    const applied = [...labels, ...sortLabel];
    reset.disabled = !applied.length;
    summary.textContent = applied.length ? `Đang áp dụng · ${applied.join(' · ')}` : 'Chưa áp dụng bộ lọc.';
    showLoading();
    const searchParams = params();
    searchParams.set('page', String(page));
    searchParams.set('size', String(size));
    searchParams.set('propertyId', String(PROPERTY_ID));
    try {
      const result = await api.get<Page<Contract>>(`/api/contracts?${searchParams}`);
      if (request !== requestNo || !view.isConnected) return;

      const lastPage = Math.max(0, result.totalPages - 1);
      if (page > lastPage) {
        page = lastPage;
        saveUrl(true);
        if (result.totalElements) {
          await load(focus);
          return;
        }
      }
      const navigation = pager({ page, size, totalElements: result.totalElements, onChange: (nextPage, nextSize) => {
        const target = nextSize === size ? 'page' : 'size';
        page = nextPage;
        size = nextSize;
        saveUrl();
        void load(target);
      } });
      holder.replaceChildren(table<Contract>([
        { key: 'c', label: 'Mã hợp đồng', render: (c) => h('span', { class: 'cell-main' }, c.contractCode) },
        { key: 'r', label: 'Phòng', render: (c) => plate(c.roomCode) },
        { key: 't', label: 'Người thuê', render: (c) => tenantLink(c.tenantName, c.tenantId) },
        { key: 'p', label: 'Thời hạn', render: (c) => `${date(c.startDate)} – ${date(c.endDate)}` },
        { key: 'm', label: 'Giá thuê (₫)', num: true, render: (c) => money(c.monthlyRentPrice) },
        { key: 's', label: 'Trạng thái', render: (c) => statusBadge(c.status) },
      ], result.items, { onRow: (c) => openContract(c.contractId, refresh),
        empty: labels.length
          ? emptyState('Không có hợp đồng khớp bộ lọc', `Đang lọc theo ${labels.join(' · ')}.`, resetButton())
          : emptyState('Chưa có hợp đồng', 'Lập hợp đồng đầu tiên từ một phòng đang trống.'),
      }), navigation);
      if (focus && document.activeElement === document.body) {
        navigation.querySelector<HTMLElement>(focus === 'size' ? 'select' : '[aria-current="page"]')?.focus();
      }
    } catch (e) {
      if (request !== requestNo || !view.isConnected) return;
      holder.replaceChildren(errorState(`Không tải được danh sách hợp đồng. ${errText(e)}`, refresh));
    }
  }

  function refresh() {
    void load();
  }

  function applyFilters() {
    clearTimeout(timer);
    if (!view.isConnected) return;
    page = 0;
    saveUrl();
    void load();
  }

  function clearFilters() {
    search.value = status.value = ending.value = '';
    order.value = DEFAULT_SORT;
    for (const { min, max } of rangeInputs) min.value = max.value = '';
    applyFilters();
  }

  search.addEventListener('input', () => {
    ++requestNo;
    clearTimeout(timer);
    showLoading();
    timer = window.setTimeout(applyFilters, 300);
  });
  for (const control of [status, ending, order, ...rangeInputs.flatMap(({ min, max }) => [min, max])]) {
    control.addEventListener('change', applyFilters);
  }

  view.replaceChildren(
    pageHead('Hợp đồng', 'Lập, gia hạn, đổi phòng và chấm dứt hợp đồng thuê.', [h('button', { class: 'btn secondary', onclick: manageContractTemplates }, 'Mẫu hợp đồng'), h('button', { class: 'btn', onclick: () => createContract(null, refresh) }, icon('plus', 16), 'Lập hợp đồng')]),
    h('section', { class: 'panel panel-flush' }, h('div', { class: 'contract-filters' },
      h('div', { class: 'toolbar' }, h('div', { class: 'grow' }, field('Tìm hợp đồng', search)),
        field('Trạng thái hợp đồng', status), field('Sắp hết hạn', ending), field('Sắp xếp', order), reset),
      extra, summary), holder),
  );
  await load();
  if (!view.isConnected) return;
  const open = query.get('open');
  const nw = query.get('new');
  if (open) void openContract(Number(open), refresh);
  else if (nw) void createContract(Number(nw), refresh);
}

async function createContract(roomId: number | null, done: () => void): Promise<void> {
  const data = await Promise.all([loadLive(), api.get<number[]>('/api/contracts/occupied-room-ids')])
    .catch((e) => { toast(`Không tải được danh sách phòng trống. ${contractError(e)}`, 'err'); return null; });
  if (!data) return;
  const [{ rooms: liveRooms }, occupiedIds] = data;
  const occupied = new Set(occupiedIds);
  const d = openDialog('Lập hợp đồng thuê', { width: 1180 });
  const err = h('div');
  const tenant = tenantPicker({ label: 'Tìm người thuê' });
  // giữ chỗ đã duyệt: chọn đúng phòng và khách thì tiền giữ chỗ thành tiền cọc
  const bookings = await api.get<Array<{ bookingId: number; roomId: number; roomCode: string; tenantId: number; tenantName: string; depositPaid: number | null }>>('/api/chi/bookings?status=APPROVED').catch(() => null);
  const options = () => liveRooms.filter((r) => r.status === 'VACANT' && !occupied.has(r.roomId)
    && (!r.holdUntil || bookings?.some((b) => b.roomId === r.roomId && b.tenantId === Number(tenant.value()))))
    .map((r) => roomOption(r, money(r.price) + ' ₫/tháng'));
  const room = optionPicker(options, 'Tìm phòng', options().find(([id]) => Number(id) === roomId));
  const bookingError = bookings ? null : formError('Không tải được danh sách giữ chỗ. Mở lại hộp thoại để thử lại.');
  const booking = select([['', 'Không gắn giữ chỗ']], '');
  const roomInfo = () => liveRooms.find((r) => r.roomId === Number(room.value())) ?? null;
  const form = contractForm({
    roomId: () => (room.value() ? Number(room.value()) : null),
    tenantId: () => (tenant.value() ? Number(tenant.value()) : null),
    templateId: () => null, // hợp đồng mới luôn dùng mẫu mặc định
    bookingId: () => (booking.value ? Number(booking.value) : null),
    room: roomInfo() ? { price: roomInfo()!.price, deposit: roomInfo()!.deposit } : null,
  });
  const syncBooking = () => {
    const r = Number(room.value()); const t = Number(tenant.value());
    const fit = (bookings ?? []).filter((b) => b.roomId === r && b.tenantId === t);
    booking.replaceChildren(...[['', !bookings ? 'Không tải được giữ chỗ' : fit.length ? 'Không gắn giữ chỗ' : 'Không có giữ chỗ đã duyệt cho phòng và khách này'], ...fit.map((b) => [String(b.bookingId), `Giữ chỗ #${b.bookingId}${b.depositPaid ? ` · đã giữ ${money(b.depositPaid)} ₫` : ''}`])].map(([v, l]) => h('option', { value: v }, l)));
  };
  // Báo sớm thông tin còn thiếu (chủ trọ, phòng, khách, nội quy...) kèm chỗ sửa, thay vì đợi bấm Lập hợp đồng mới biết.
  const missingBox = h('div', { 'aria-live': 'polite' });
  let missingSeq = 0;
  const checkMissing = async () => {
    const r = room.value(); const tn = tenant.value();
    const seq = ++missingSeq;
    if (!r || !tn) { missingBox.replaceChildren(); return; }
    try {
      const missing = await api.get<string[]>(`/api/contracts/preflight?roomId=${r}&tenantId=${tn}`);
      if (seq !== missingSeq) return;
      missingBox.replaceChildren(...(missing.length ? [h('div', { class: 'form-error', role: 'alert' }, icon('alert'),
        h('div', null, h('b', null, 'Chưa đủ thông tin để lập hợp đồng. Bổ sung rồi mở lại hộp thoại này:'),
          h('ul', { style: 'margin:6px 0 0;padding-left:18px' }, ...missing.map((m) => h('li', null, m)))))] : []));
    } catch { /* lỗi thật sẽ hiện khi bấm Lập hợp đồng */ }
  };
  room.onChange(() => { syncBooking(); const r = roomInfo(); form.setRoom(r ? { price: r.price, deposit: r.deposit } : null); void checkMissing(); });
  tenant.onChange(() => { syncBooking(); form.refresh(); void checkMissing(); });
  syncBooking();
  form.top.append(...(bookingError ? [bookingError] : []), missingBox,
    h('div', { class: 'cf-row' }, field('Phòng', room.root), field('Người thuê', tenant.root)),
    field('Giữ chỗ đã duyệt', booking, 'Tiền giữ chỗ được tính vào tiền cọc'));
  d.body.append(err, form.root);
  const ok = h('button', { class: 'btn' }, 'Lập hợp đồng');
  d.foot.append(form.summary, h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    err.replaceChildren();
    if (!room.value()) { err.replaceChildren(formError('Chưa chọn phòng. Chọn một phòng trống ở ô Phòng.')); return; }
    if (!tenant.value()) { err.replaceChildren(formError('Chưa chọn người thuê. Gõ tên hoặc số điện thoại để tìm; khách mới thì thêm ở màn Khách hàng trước.')); return; }
    const result = form.collect();
    if ('error' in result) { err.replaceChildren(formError(result.error)); result.focus?.focus(); return; }
    try {
      const c = await api.post<Contract>('/api/contracts', result.payload);
      const depositProblem = await form.afterCreate(c.contractId);
      d.close();
      toast(`Đã lập hợp đồng ${c.contractCode}`);
      if (depositProblem) toast(depositProblem, 'err');
      done();
      void openContract(c.contractId, done);
    } catch (e) { err.replaceChildren(formError(contractError(e))); }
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
  const detail = await api.get<ContractDetail>(`/api/contracts/${id}`).catch((e) => { toast(contractError(e), 'err'); return null; });
  if (!detail) return;
  const c = detail.contract;
  const path = `/api/contracts/${id}`;
  const history = detail.adjustments.filter(visibleAdjustment);
  const live = c.status === 'ACTIVE' || c.status === 'EXPIRING_SOON';
  const draft = c.status === 'DRAFT';
  const canManage = can('LANDLORD', 'MANAGER');
  const requested = c.status === 'CHANGE_REQUESTED';
  // hết hạn mà chưa thanh lý: khách vẫn ở, nên vẫn trả phòng, chấm dứt, gia hạn được
  const occupying = live || c.status === 'EXPIRED';
  const d = openDialog(`Hợp đồng ${c.contractCode}`, { drawer: true, width: 620 });
  const refresh = () => { d.close(); reload(); void openContract(id, reload); };
  const status = h('div', { class: 'stack', style: 'gap:8px' });
  if (occupying) void fillStatus(status, c, live, refresh, d.close);

  d.body.append(
    h('div', { style: 'display:flex;gap:10px;align-items:center;flex-wrap:wrap' }, plate(c.roomCode, 'lg'), h('b', { style: 'font-size:16px' }, tenantLink(c.tenantName, c.tenantId)), statusBadge(c.status)),
    dl([
      ['Thời hạn', `${date(c.startDate)} – ${date(c.endDate)}`], ['Giá thuê', `${money(c.monthlyRentPrice)} ₫/tháng`], ['Tiền cọc', `${money(c.depositAmount)} ₫`],
      ['Thanh toán', `${c.paymentCycleMonths} tháng một lần, hạn ngày ${c.paymentDueDay}`], ['Phạt trễ hạn', `${money(c.lateFeePerDay ?? 0)} ₫/ngày`],
      ['Phương thức thanh toán', PAYMENT_METHODS.find(([value]) => value === c.paymentMethod)?.[1] ?? '–'],
      ['Đơn giá điện', c.electricUnitPrice == null ? 'Theo bảng giá khu trọ' : `${money(c.electricUnitPrice)} ₫/kWh`],
      ['Đơn giá nước', c.waterUnitPrice == null ? 'Theo bảng giá khu trọ' : `${money(c.waterUnitPrice)} ₫/m³`],
      ['Báo trước khi tăng giá', c.rentIncreaseNoticeDays == null ? '–' : `${c.rentIncreaseNoticeDays} ngày`],
      ['Chỉ số lúc bàn giao', c.handoverElectricMeter == null && c.handoverWaterMeter == null ? 'Chưa ghi'
        : `điện ${c.handoverElectricMeter ?? '–'} kWh · nước ${c.handoverWaterMeter ?? '–'} m³`],
      ['Điều khoản điện bổ sung', c.electricTerms ?? '–'], ['Điều khoản nước bổ sung', c.waterTerms ?? '–'], ['Dịch vụ chung', c.serviceTerms ?? '–'], ['Điều kiện hoàn cọc', c.depositRefundConditions ?? '–'],
      ...(c.digitalSignatureUrl && !c.signatures.some((s) => s.party === 'TENANT' && s.method === 'PAPER')
        ? [['Ảnh chữ ký khách', h('img', { src: c.digitalSignatureUrl, alt: 'Chữ ký khách thuê',
        style: 'height:56px;border:1px solid var(--line);border-radius:6px;background:#fff' })] as [string, HTMLElement]] : []),
    ]),
    signatureList(c.signatures, c.version == null ? undefined : `${path}/versions/${c.version}`),
    ...(requested && c.openChangeRequest ? [h('section', null, h('h3', null, 'Yêu cầu sửa của khách'),
      dl([['Điều khoản muốn sửa', c.openChangeRequest.clauseText], ['Lý do', c.openChangeRequest.reason]]))] : []),
    status,
    ...(canManage ? [contractCharges(path, c)] : []),
    h('section', null, h('h3', null, 'Phiên bản'), contractVersions(path)),
    h('section', null, h('h3', null, 'Phụ lục'), contractAddenda(path, false, refresh)),
    ...(occupying ? [
      h('section', null, h('h3', null, 'Nhắc đăng ký tạm trú'), residenceReminderLine(c.contractId)),
      residentsSection(c),
    ] : []),
    h('div', null, h('h3', { style: 'margin-bottom:10px' }, 'Lịch sử thay đổi'),
      history.length
        ? h('ol', { class: 'timeline' }, ...history.map((a) => h('li', null, h('span', { class: 'pip' }),
            h('div', null, h('b', null, ADJ[a.adjustmentType] ?? a.adjustmentType), h('span', null, adjustmentHistoryDetail(a))))))
        : h('p', { class: 'muted' }, 'Chưa có thay đổi nào.')),
  );

  const act = (label: string, ic: Parameters<typeof icon>[0], fn: () => void, cls = 'secondary', enabled = live,
    disabledReason = 'Hợp đồng không còn hiệu lực') =>
    h('button', { class: `btn ${cls} sm`, disabled: !enabled, title: enabled ? null : disabledReason, onclick: fn }, icon(ic, 14), label);
  const pdf = h('button', { class: 'btn secondary sm', onclick: () => api.download(`/api/contracts/${id}/pdf`, `hop-dong-${c.contractCode}.pdf`).catch((e) => toast(errText(e), 'err')) }, icon('download', 14), 'Tải PDF');
  const send = h('button', { class: 'btn secondary sm' }, icon('send', 14), 'Gửi khách');
  send.addEventListener('click', async () => {
    let submitted: ContractSubmit | undefined;
    let message = '';
    if (!await confirmDialog('Gửi hợp đồng cho khách',
      `Gửi hợp đồng ${c.contractCode} cho ${c.tenantName}, phòng ${c.roomCode}. ${draft
        ? 'Bản nháp sẽ chuyển sang Chờ khách ký.'
        : 'Khách sẽ nhận thông báo về hợp đồng trong ứng dụng.'}`,
      'Gửi hợp đồng', false, async () => {
        if (draft) submitted = await api.post<ContractSubmit>(`${path}/submit`);
        else {
          message = restoreVi(await sendMsg(id));
          if (/chua co tai khoan|chưa có tài khoản/i.test(message)) throw new Error(message);
        }
      })) return;
    if (!draft) { toast(message); return; }
    toast('Đã gửi hợp đồng cho khách');
    if (submitted?.temporaryPassword) {
      const account = openDialog('Đã cấp tài khoản cho khách', { onClose: refresh });
      account.body.append(h('p', null, 'Khách đăng nhập bằng số điện thoại đã đăng ký. Mật khẩu tạm chỉ hiện một lần.'),
        dl([['Mật khẩu tạm', secretText(submitted.temporaryPassword)]]));
      account.foot.append(h('button', { class: 'btn', onclick: account.close }, 'Xong'));
    } else refresh();
  });
  d.foot.append(h('div', { style: 'display:flex;gap:6px;flex-wrap:wrap;margin-right:auto' },
    pdf, (draft && can('LANDLORD', 'MANAGER', 'CASHIER')) || (live && canManage) ? send : null,
    draft && canManage ? act('Sửa điều khoản', 'edit', () => editTerms(c, refresh), 'secondary', true) : null,
    requested && canManage ? act('Sửa theo yêu cầu', 'edit', () => editTerms(c, refresh), 'secondary', true) : null,
    c.status === 'PENDING_TENANT_SIGN' && can('LANDLORD', 'MANAGER', 'CASHIER')
      ? act(canManage ? 'Ký tại quầy (hai bên)' : 'Ký tại quầy', 'sign', () => signAtCounter(c, canManage, () => refresh()), 'secondary', true) : null,
    c.status === 'PENDING_LANDLORD_SIGN' && canManage
      ? act('Chủ trọ ký', 'sign', () => signAtCounter(c, true, () => refresh()), 'secondary', true) : null,
    canManage && ['DRAFT', 'PENDING_TENANT_SIGN'].includes(c.status)
      ? act('Hủy', 'x', () => cancelContractItem(path, 'hợp đồng', `hợp đồng ${c.contractCode} của ${c.tenantName}, phòng ${c.roomCode}`, refresh,
        c.depositAmount > 0 ? { code: c.contractCode, amount: c.depositAmount } : undefined), 'danger', true) : null,
    occupying && canManage ? act('Gia hạn', 'calendar', () => createAddendum(c, 'EXTENSION', refresh), 'secondary', true) : null,
    occupying && canManage ? act('Đổi giá', 'edit', () => createAddendum(c, 'PRICE', refresh), 'secondary', true) : null,
    live && canManage && !c.digitalSignatureUrl
      ? act('Bổ sung ảnh chữ ký', 'sign', () => signPad(`${path}/sign`, 'Bổ sung ảnh chữ ký khách', refresh, { field: 'file', paperContractId: id })) : null,
    live && canManage ? act('Đổi người đứng tên', 'user', () => changeTenant(c, refresh)) : null,
    live && canManage ? act('Đổi phòng', 'key', () => transfer(c, refresh)) : null,
  ));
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

const isNum = (v: string | null): v is string => v !== null && /^-?\d+(\.\d+)?$/.test(v);
/** Số trong lịch sử (3000000.00) hiện dạng 3.000.000; chữ và ngày giữ nguyên. */
const fmtVal = (v: string): string => (isNum(v) && v.replace(/[-.]/g, '').length >= 5 ? money(v) : v);
const settledAdjustment = (a: Adjustment): boolean => a.adjustmentType === 'CHARGE_SETTLED' || a.adjustmentType === 'REPAIR_SETTLED';

export function visibleAdjustment(a: Adjustment): boolean {
  return settledAdjustment(a) || !(isNum(a.oldValue) && isNum(a.newValue) && Number(a.oldValue) === Number(a.newValue));
}

export function adjustmentHistoryDetail(a: Adjustment): string {
  const time = dateTime(a.adjustedAt);
  if (settledAdjustment(a)) return isNum(a.newValue) ? `${invoiceMoney(Number(a.newValue))} · ${time}` : time;
  return `${a.oldValue ? fmtVal(a.oldValue) + ' → ' : ''}${fmtVal(a.newValue ?? '')} · ${time}`;
}

async function sendMsg(id: number): Promise<string> {
  const r = await api.post<unknown>(`/api/contracts/${id}/send`);
  return typeof r === 'string' ? r : 'Đã gửi';
}

export function editTerms(c: Contract, done: (result: Contract) => void): void {
  const revise = c.status === 'CHANGE_REQUESTED';
  const d = openDialog(revise ? 'Sửa theo yêu cầu' : 'Sửa điều khoản hợp đồng', { width: 640 });
  const err = h('div');
  const rent = input({ type: 'number', min: '0', step: '0.01', required: true, value: String(c.monthlyRentPrice), class: 'input num-in' });
  const dep = input({ type: 'number', min: '0', step: '0.01', required: true, value: String(c.depositAmount), class: 'input num-in' });
  const due = input({ type: 'number', min: '1', max: '28', required: true, value: String(c.paymentDueDay), class: 'input num-in' });
  const cycle = select(c.paymentCycleMonths === 1 ? [['1', 'Mỗi tháng']]
    : [[String(c.paymentCycleMonths), `Mỗi ${c.paymentCycleMonths} tháng (hiện tại)`], ['1', 'Mỗi tháng']]);
  const start = input({ type: 'date', value: c.startDate, required: true });
  const end = input({ type: 'date', value: c.endDate, required: true });
  const reason = input({ maxlength: '255' });
  const method = select(PAYMENT_METHODS, c.paymentMethod ?? '');
  if (c.paymentMethod) method.options[0].disabled = true;
  const late = input({ type: 'number', min: '0', step: '0.01', required: true, value: String(c.lateFeePerDay ?? 0), class: 'input num-in' });
  const el = input({ value: c.electricTerms ?? '' });
  const wa = input({ value: c.waterTerms ?? '' });
  const ePrice = input({ type: 'number', min: '1', step: '1', value: c.electricUnitPrice == null ? '' : String(c.electricUnitPrice), class: 'input num-in', placeholder: 'Ví dụ 3.800' });
  const wPrice = input({ type: 'number', min: '1', step: '1', value: c.waterUnitPrice == null ? '' : String(c.waterUnitPrice), class: 'input num-in', placeholder: 'Ví dụ 16.000' });
  const notice = input({ type: 'number', min: '0', max: '365', step: '1', value: String(c.rentIncreaseNoticeDays ?? 30), class: 'input num-in' });
  const hoE = input({ type: 'number', min: '0', step: '1', value: c.handoverElectricMeter == null ? '' : String(c.handoverElectricMeter), class: 'input num-in' });
  const hoW = input({ type: 'number', min: '0', step: '1', value: c.handoverWaterMeter == null ? '' : String(c.handoverWaterMeter), class: 'input num-in' });
  const refund = h('textarea', { class: 'textarea', 'aria-label': 'Điều kiện hoàn cọc' }, c.depositRefundConditions ?? '') as HTMLTextAreaElement;
  const svc = h('textarea', { class: 'textarea', 'aria-label': 'Dịch vụ chung', placeholder: 'Ví dụ: rác, vệ sinh khu chung, giữ xe, internet, quy định sử dụng' }, c.serviceTerms ?? '') as HTMLTextAreaElement;
  d.body.append(err, h('div', { class: 'form-grid' },
    revise ? field('Ngày bắt đầu', start) : null, revise ? field('Ngày kết thúc', end) : null,
    field('Giá thuê (₫)', rent), field('Tiền cọc (₫)', dep), field('Chu kỳ thanh toán', cycle), field('Hạn trả (ngày)', due), field('Phạt trễ hạn (₫/ngày)', late),
    field('Phương thức thanh toán', method),
    revise ? field('Lý do sửa hợp đồng', reason) : null,
    field('Đơn giá điện (₫/kWh)', ePrice, c.electricUnitPrice == null ? 'Hợp đồng này chưa ghi giá điện. Nhập giá để có thể gửi khách ký.' : undefined),
    field('Đơn giá nước (₫/m³)', wPrice, c.waterUnitPrice == null ? 'Hợp đồng này chưa ghi giá nước. Nhập giá để có thể gửi khách ký.' : undefined),
    field('Chỉ số điện lúc bàn giao', hoE), field('Chỉ số nước lúc bàn giao', hoW),
    field('Báo trước khi tăng giá (ngày)', notice),
    field('Điều khoản điện bổ sung (không bắt buộc)', el), field('Điều khoản nước bổ sung (không bắt buộc)', wa),
    h('div', { class: 'full' }, field('Dịch vụ chung', svc)), h('div', { class: 'full' }, field('Điều kiện hoàn cọc', refund))));
  const ok = h('button', { class: 'btn' }, 'Lưu');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    err.replaceChildren();
    if (![rent, dep, due, late, ePrice, wPrice, notice, hoE, hoW, ...(revise ? [start, end] : [])].every((control) => control.reportValidity())) return;
    const path = `/api/contracts/${c.contractId}`;
    const pricing = { monthlyRentPrice: Number(rent.value), depositAmount: Number(dep.value),
      paymentCycleMonths: Number(cycle.value) === c.paymentCycleMonths ? null : Number(cycle.value), paymentDueDay: Number(due.value) };
    const payment = { lateFeePerDay: Number(late.value), depositRefundConditions: refund.value, paymentMethod: method.value || null };
    const optional = (box: HTMLInputElement) => (box.value.trim() === '' ? null : Number(box.value));
    const utilities = { electricTerms: el.value, waterTerms: wa.value, serviceTerms: svc.value,
      electricUnitPrice: optional(ePrice), waterUnitPrice: optional(wPrice), rentIncreaseNoticeDays: optional(notice),
      handoverElectricMeter: optional(hoE), handoverWaterMeter: optional(hoW) };
    try {
      let updated: Contract;
      if (revise) {
        updated = await api.put<Contract>(`${path}/revise`, { ...pricing, ...payment, ...utilities,
          startDate: start.value, endDate: end.value, reason: reason.value.trim() || null });
      } else {
        await api.put(`${path}/pricing`, pricing);
        await api.put(`${path}/payment-terms`, { ...payment, templateId: null });
        updated = await api.put<Contract>(`${path}/utility-terms`, utilities);
      }
      d.close(); toast(revise ? 'Đã lưu phiên bản mới, chờ khách ký' : 'Đã lưu điều khoản'); done(updated);
    } catch (e) { err.replaceChildren(formError(contractError(e))); }
  }));
}

function createAddendum(c: Contract, type: 'EXTENSION' | 'PRICE', done: () => void): void {
  const extension = type === 'EXTENSION';
  const d = openDialog(extension ? 'Phụ lục gia hạn' : 'Phụ lục đổi giá');
  const err = h('div');
  const end = input({ type: 'date', min: c.endDate, required: true });
  const rent = input({ type: 'number', min: '0.01', step: '0.01', required: true, value: String(c.monthlyRentPrice) });
  const effective = input({ type: 'date', required: true });
  const eNew = input({ type: 'number', min: '1', step: '1', class: 'input num-in', placeholder: c.electricUnitPrice == null ? 'Theo bảng giá khu' : `Hiện ${money(c.electricUnitPrice)}` });
  const wNew = input({ type: 'number', min: '1', step: '1', class: 'input num-in', placeholder: c.waterUnitPrice == null ? 'Theo bảng giá khu' : `Hiện ${money(c.waterUnitPrice)}` });
  d.body.append(h('p', null, `Hợp đồng ${c.contractCode} của ${c.tenantName}, phòng ${c.roomCode}. Khách cần ký phụ lục trước khi thay đổi có hiệu lực.`), err, ...(extension
    ? [h('p', null, `Hiện hết hạn ngày ${date(c.endDate)}.`), field('Ngày hết hạn mới', end)]
    : [field('Giá thuê mới (₫/tháng)', rent, 'Giữ nguyên số hiện tại nếu chỉ đổi giá điện, nước.'),
      field('Đơn giá điện mới (₫/kWh)', eNew, 'Để trống nếu không đổi giá điện.'),
      field('Đơn giá nước mới (₫/m³)', wNew, 'Để trống nếu không đổi giá nước.'),
      field('Ngày hiệu lực', effective, 'Chọn ngày 1 của một tháng. Chủ trọ phải báo khách trước ' + (c.rentIncreaseNoticeDays ?? 30) + ' ngày theo hợp đồng.')]));
  const ok = h('button', { class: 'btn' }, 'Tạo phụ lục');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    err.replaceChildren();
    if (!(extension ? [end] : [rent, effective, eNew, wNew]).every((control) => control.reportValidity())) return;
    if (extension ? end.value <= c.endDate : !effective.value.endsWith('-01')) {
      err.replaceChildren(formError(extension ? 'Ngày hết hạn mới phải sau ngày hết hạn hiện tại.' : 'Ngày hiệu lực đổi giá phải là ngày 1 của một tháng.'));
      return;
    }
    try {
      await api.post(`/api/contracts/${c.contractId}/addenda`, extension ? { type, newEndDate: end.value }
        : { type, newMonthlyRent: Number(rent.value), effectiveFrom: effective.value,
          newElectricPrice: eNew.value.trim() === '' ? null : Number(eNew.value),
          newWaterPrice: wNew.value.trim() === '' ? null : Number(wNew.value) });
      d.close(); toast('Đã tạo phụ lục, chờ khách ký'); done();
    } catch (e) { err.replaceChildren(formError(contractError(e))); }
  }));
}

function cancelContractItem(path: string, label: 'hợp đồng' | 'phụ lục', subject: string, done: () => void,
  deposit?: { code: string; amount: number }): void {
  const action = `Hủy ${label}`;
  const d = openDialog(action);
  const err = h('div');
  const reason = h('textarea', { class: 'textarea' }) as HTMLTextAreaElement;
  const code = deposit ? input({ autocomplete: 'off' }) : null;
  d.body.append(h('p', null, `Hủy ${subject}. ${label === 'hợp đồng' ? 'Hợp đồng' : 'Phụ lục'} sẽ không còn dùng để ký. ${deposit
    ? `Tiền cọc theo hợp đồng là ${invoiceMoney(deposit.amount)}. Tiền cọc đã thu (nếu có) không tự động hoàn.` : ''}`),
    err, field('Lý do hủy', reason, 'Ít nhất 10 ký tự'));
  if (code) d.body.append(field('Gõ lại mã hợp đồng để xác nhận', code));
  const ok = h('button', { class: 'btn danger', disabled: !!code }, action);
  const back = h('button', { class: 'btn secondary', onclick: d.close }, 'Quay lại');
  code?.addEventListener('input', () => { ok.disabled = code.value.trim() !== deposit?.code; });
  d.foot.append(back, ok);
  back.focus();
  ok.addEventListener('click', () => busy(ok, async () => {
    const text = reason.value.trim();
    if (text.length < 10) { err.replaceChildren(formError('Nhập lý do hủy ít nhất 10 ký tự.')); return; }
    if (code && code.value.trim() !== deposit?.code) {
      err.replaceChildren(formError('Gõ đúng mã hợp đồng để xác nhận.'));
      code.focus();
      return;
    }
    try {
      await api.post(`${path}/cancel`, { reason: text });
      d.close(); toast(`Đã hủy ${label}`); done();
    } catch (e) { err.replaceChildren(formError(e instanceof Error ? e.message : contractError(e))); }
  }));
}

function signatureList(signatures: ContractSignature[], staffVersionPath?: string): HTMLElement {
  const method: Record<string, string> = {
    LEGACY: 'Hợp đồng cũ', IN_PERSON: 'Ký trên màn hình', REMOTE: 'Ký trên màn hình', PAPER: 'Ký giấy',
  };
  if (!signatures.length) return h('p', { class: 'muted' }, 'Chưa có chữ ký cho phiên bản này.');
  return h('div', { class: 'stack', style: 'gap:6px' },
    signatures.some((s) => s.hasPaperScan) ? h('p', null, 'Đã có bản ký tay') : null,
    h('ul', null, ...signatures.map((s) => {
      const party = s.party === 'TENANT' ? 'Khách thuê' : 'Bên cho thuê';
      return h('li', null, `${party} · ${dateTime(s.signedAt)} · ${method[s.method] ?? s.method}`,
        s.hasPaperScan && staffVersionPath ? h('button', { class: 'btn ghost sm', type: 'button',
          'aria-label': `Xem bản ký giấy của ${party.toLowerCase()}`,
          onclick: () => viewSignedImage(`${staffVersionPath}/paper-signatures/${s.party}`, `Bản ký giấy · ${party}`) }, 'Xem ảnh') : null);
    })));
}

function snapshot(text: string): HTMLElement {
  return h('div', { style: 'white-space:pre-wrap;overflow-wrap:anywhere' }, text);
}

function contractSection<T>(path: string, label: string, empty: string, render: (row: T) => HTMLElement): HTMLElement {
  const box = h('div', { class: 'stack', style: 'gap:8px', 'aria-live': 'polite' });
  const load = async () => {
    box.replaceChildren(h('p', { class: 'muted' }, `Đang tải ${label}…`));
    try {
      const list = await api.get<T[]>(path);
      box.replaceChildren(...(list.length ? list.map(render) : [h('p', { class: 'muted' }, empty)]));
    } catch (e) {
      box.replaceChildren(formError(contractError(e)), h('button', { class: 'btn secondary sm', onclick: load }, 'Thử lại'));
    }
  };
  void load();
  return box;
}

export function contractVersions(path: string): HTMLElement {
  return contractSection<ContractVersion>(`${path}/versions`, 'phiên bản', 'Chưa có phiên bản đã gửi.', (v) =>
    h('details', null,
      h('summary', null, `Phiên bản ${v.versionNo} · ${dateTime(v.createdAt)}`),
      v.reason ? h('p', null, `Lý do sửa: ${v.reason}`) : null,
      signatureList(v.signatures, path.startsWith('/api/contracts/') ? `${path}/versions/${v.versionNo}` : undefined),
      snapshot(v.contentSnapshot)));
}

export function contractAddenda(path: string, mine: boolean, done: () => void): HTMLElement {
  return contractSection<ContractAddendum>(`${path}/addenda`, 'phụ lục', 'Chưa có phụ lục.', (a) => {
    const item = `${path}/addenda/${a.addendumNo}`;
    const manage = !mine && can('LANDLORD', 'MANAGER');
    const waitingTenant = a.status === 'PENDING_TENANT_SIGN';
    const waitingLandlord = a.status === 'PENDING_LANDLORD_SIGN';
    return h('div', { class: 'panel-body', style: 'border:1px solid var(--line);border-radius:8px' },
      h('div', { style: 'display:flex;gap:8px;align-items:center;flex-wrap:wrap' },
        h('b', null, `Phụ lục ${a.addendumNo} · ${a.type === 'EXTENSION' ? 'Gia hạn' : a.type === 'PRICE' ? 'Đổi giá' : 'Điều khoản khác'}`), addendumStatusBadge(a.status)),
      dl([
        ...(a.newEndDate ? [['Ngày hết hạn mới', date(a.newEndDate)] as [string, string]] : []),
        ...(a.newMonthlyRent !== null ? [['Giá thuê mới', `${money(a.newMonthlyRent)} ₫/tháng`] as [string, string]] : []),
        ...(a.newElectricPrice ? [['Giá điện mới', `${money(a.newElectricPrice)} ₫/kWh`] as [string, string]] : []),
        ...(a.newWaterPrice ? [['Giá nước mới', `${money(a.newWaterPrice)} ₫/m³`] as [string, string]] : []),
        ...(a.effectiveFrom ? [['Ngày hiệu lực', date(a.effectiveFrom)] as [string, string]] : []),
        ...(a.note ? [['Ghi chú', a.note] as [string, string]] : []),
        ['Khách thuê', a.tenantSigned ? `Đã ký · ${dateTime(a.tenantSignedAt)}` : 'Chưa ký'],
        ['Bên cho thuê', a.landlordSigned ? `Đã ký · ${dateTime(a.landlordSignedAt)}` : 'Chưa ký'],
      ]),
      h('div', { style: 'display:flex;gap:8px;flex-wrap:wrap' },
        waitingTenant && mine ? h('button', { class: 'btn sm', onclick: () => signPad(`${item}/sign`, 'Ký phụ lục', done, { field: 'file', confirm: true }) }, 'Ký phụ lục') : null,
        waitingTenant && !mine && can('LANDLORD', 'MANAGER', 'CASHIER') ? h('button', { class: 'btn secondary sm', onclick: () => signPad(`${item}/sign-in-person`, 'Ký phụ lục tại quầy', done) }, 'Ký tại quầy') : null,
        waitingLandlord && manage ? h('button', { class: 'btn secondary sm', onclick: () => signPad(`${item}/landlord-sign`, 'Chủ trọ ký phụ lục', done) }, 'Chủ trọ ký') : null,
        (waitingTenant || waitingLandlord) && manage ? h('button', { class: 'btn secondary sm', onclick: () => cancelContractItem(item, 'phụ lục', `phụ lục số ${a.addendumNo} của hợp đồng #${path.split('/').pop()}`, done) }, 'Hủy') : null));
  });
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
  d.body.append(h('p', null, `Chuyển ${c.tenantName} theo hợp đồng ${c.contractCode} từ phòng ${c.roomCode} sang phòng đã chọn. Phòng cũ sẽ được chuyển về trống.`), err, field('Phòng mới', room.root), meters.status,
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
    } catch (x) { err.replaceChildren(formError(contractError(x))); }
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
  const back = h('button', { class: 'btn secondary', onclick: d.close }, 'Giữ hợp đồng');
  d.foot.append(back, ok);
  back.focus();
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
      if (x instanceof ApiError && x.status === 409 && /tra phong|trả phòng/i.test(x.message)) {
        err.replaceChildren(formError(x.message),
          h('a', { class: 'btn secondary sm', href: `#/checkout?contract=${c.contractId}`, onclick: d.close }, 'Mở Trả phòng'));
      } else err.replaceChildren(formError(contractError(x)));
    }
  }));
}

/** Khung vẽ chữ ký: canvas, đã ký chưa, xóa để ký lại, lấy ảnh PNG. */
function drawPad() {
  const canvas = h('canvas', { width: 520, height: 200, style: 'width:100%;height:auto;touch-action:none;border:1.5px dashed var(--line-strong);border-radius:8px;background:#fff;cursor:crosshair', 'aria-label': 'Vùng ký tên' }) as HTMLCanvasElement;
  const ctx = canvas.getContext('2d')!;
  ctx.lineWidth = 3; ctx.lineCap = 'round'; ctx.strokeStyle = '#14231c';
  let drawing = false; let dirty = false;
  const pos = (e: PointerEvent) => { const r = canvas.getBoundingClientRect(); return [(e.clientX - r.left) * (canvas.width / r.width), (e.clientY - r.top) * (canvas.height / r.height)]; };
  canvas.addEventListener('pointerdown', (e) => { drawing = true; canvas.setPointerCapture(e.pointerId); const [x, y] = pos(e); ctx.beginPath(); ctx.moveTo(x, y); });
  canvas.addEventListener('pointermove', (e) => { if (!drawing) return; const [x, y] = pos(e); ctx.lineTo(x, y); ctx.stroke(); dirty = true; });
  canvas.addEventListener('pointerup', () => (drawing = false));
  canvas.addEventListener('pointercancel', () => (drawing = false));
  return {
    canvas,
    isDirty: () => dirty,
    clear: () => { ctx.clearRect(0, 0, canvas.width, canvas.height); dirty = false; },
    toBlob: () => new Promise<Blob | null>((res) => canvas.toBlob(res, 'image/png')),
  };
}

/** Nút mở PDF hợp đồng ở thẻ mới để in; lỗi hiện vào errorBox. */
function printPdfButton(contractId: number, errorBox: HTMLElement, label = 'In hợp đồng'): HTMLElement {
  const print = h('button', { class: 'btn secondary sm', type: 'button' }, icon('print', 16), label);
  print.addEventListener('click', () => {
    const tab = window.open('', '_blank');
    if (!tab) { errorBox.replaceChildren(formError('Hãy cho phép mở thẻ mới để in hợp đồng.')); return; }
    tab.opener = null;
    tab.document.body.textContent = 'Đang tải hợp đồng…';
    errorBox.replaceChildren();
    void busy(print, async () => {
      try {
        const url = await api.blobUrl(`/api/contracts/${contractId}/pdf`);
        if (!url) throw new Error('Không tải được PDF hợp đồng.');
        tab.location.replace(url);
        window.setTimeout(() => URL.revokeObjectURL(url), 600_000);
      } catch (e) {
        tab.close();
        errorBox.replaceChildren(signedImageError(e));
      }
    });
  });
  return print;
}

let signDialogSequence = 0;

/** Bảng vẽ chữ ký và, ở luồng ký của nhân viên, ảnh hợp đồng đã ký tay. */
export function signPad<T>(path: string, title: string, done: (result: T) => void,
  options: { field?: 'file' | 'image'; confirm?: boolean; versionNo?: number; content?: string; paperContractId?: number } = {}): void {
  const picker = options.paperContractId === undefined ? null : signedImagePicker();
  const d = openDialog(title, { onClose: picker?.release });
  const err = h('div');
  let saving = false;
  const drawn = drawPad();
  const canvas = drawn.canvas;
  const content = options.content ? snapshot(options.content) : null;
  const pad = h('div', null, content, err, h('p', { class: 'muted' }, 'Ký vào khung bên dưới. Chữ ký đã lưu không thể sửa.'), canvas);
  const clearBtn = h('button', { class: 'btn ghost', onclick: drawn.clear }, 'Xóa để ký lại');
  const ok = h('button', { class: 'btn' }, 'Lưu chữ ký');
  const cancel = h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy');
  const send = async (form: FormData) => {
    saving = true;
    let result: T;
    try { result = await api.uploadForm<T>(path, form); } finally { saving = false; }
    d.close();
    toast('Đã lưu chữ ký');
    window.setTimeout(() => done(result), 0); // lỗi của bước sau không được hiện như lỗi lưu chữ ký
  };
  // Hộp thoại có thể bị đóng (Esc, nền, X) trong lúc đang gửi: lỗi phải hiện bằng toast chứ không vẽ vào DOM đã gỡ
  const fail = (message: string, render: () => void) => { if (d.body.isConnected) render(); else toast(message, 'err'); };
  ok.addEventListener('click', () => busy(ok, async () => {
    err.replaceChildren();
    if (!drawn.isDirty()) { err.replaceChildren(formError('Hãy ký vào khung trước khi lưu.')); return; }
    const blob = await drawn.toBlob();
    if (!blob) { err.replaceChildren(formError('Không tạo được ảnh chữ ký. Vui lòng thử lại.')); return; }
    if (options.confirm && !(await confirmDialog('Xác nhận chữ ký', 'Bạn đã đọc kỹ điều khoản và đồng ý ký?', 'Đồng ý ký'))) return;
    const form = new FormData();
    form.append(options.field ?? 'image', blob, 'signature.png');
    if (options.versionNo !== undefined) form.append('versionNo', String(options.versionNo));
    if (picker) form.append('method', 'PAD');
    try { await send(form); }
    catch (x) { fail(contractError(x), () => err.replaceChildren(formError(contractError(x)))); }
  }));

  if (!picker) {
    d.body.append(pad);
    d.foot.append(clearBtn, cancel, ok);
    return;
  }

  const paperError = h('div');
  const print = printPdfButton(options.paperContractId!, paperError);
  const paper = h('div', { class: 'stack' },
    h('ol', { style: 'margin:0;padding-left:1.5em' },
      h('li', null, print),
      h('li', null, 'Hai bên ký tay trên giấy.'),
      h('li', null, 'Chụp hoặc scan bản đã ký rồi tải ảnh lên.')),
    picker.view, paperError);
  const savePaper = h('button', { class: 'btn', type: 'button', disabled: true }, 'Xác nhận bản ký giấy');
  picker.input.addEventListener('change', () => {
    paperError.replaceChildren();
    savePaper.disabled = !picker.input.files?.length;
  });
  savePaper.addEventListener('click', () => busy(savePaper, async () => {
    const file = picker.input.files?.[0];
    if (!file) return;
    picker.input.disabled = true;
    paperError.replaceChildren();
    const form = new FormData();
    form.append(options.field ?? 'image', file);
    form.append('method', 'PAPER');
    if (options.versionNo !== undefined) form.append('versionNo', String(options.versionNo));
    try { await send(form); }
    catch (e) {
      fail(contractError(e), () => paperError.replaceChildren(signedImageError(e)));
      picker.input.disabled = false;
    }
  }));

  const id = `contract-sign-${++signDialogSequence}`;
  const tabs = ['Ký giấy', 'Ký trên màn hình'].map((label, n) =>
    h('button', { type: 'button', role: 'tab', id: `${id}-tab-${n}`, 'aria-controls': `${id}-panel-${n}` }, label));
  const panels = [paper, pad].map((view, n) =>
    h('div', { role: 'tabpanel', id: `${id}-panel-${n}`, 'aria-labelledby': tabs[n].id }, view));
  const tablist = h('div', { class: 'tabs', role: 'tablist', 'aria-label': 'Phương thức ký' }, ...tabs);
  const show = (index: number) => {
    if (saving) return;
    tabs.forEach((tab, n) => {
      tab.setAttribute('aria-selected', String(index === n));
      tab.tabIndex = index === n ? 0 : -1;
      panels[n].hidden = index !== n;
    });
    d.foot.replaceChildren(...(index === 0 ? [cancel, savePaper] : [clearBtn, cancel, ok]));
  };
  tabs.forEach((tab, n) => {
    tab.addEventListener('click', () => show(n));
    tab.addEventListener('keydown', (e) => {
      if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(e.key) || saving) return;
      e.preventDefault();
      const next = e.key === 'Home' ? 0 : e.key === 'End' ? 1 : 1 - n;
      show(next);
      tabs[next].focus();
    });
  });
  d.body.append(tablist, ...panels);
  d.foot.style.flexWrap = 'wrap';
  show(0);
}

/**
 * Ký tại quầy liền một mạch: người thuê ký rồi chủ trọ ký ngay trong cùng một hộp thoại, không đóng mở lại.
 * Ký giấy: in một bản, hai bên cùng ký tay, tải một ảnh dùng cho cả hai chữ ký.
 * Ký trên màn hình: lần lượt hai lần ký, xong người thuê thì tự sang chủ trọ.
 * canLandlord = false (thu ngân): chỉ ghi chữ ký của người thuê, phần chủ trọ để người có quyền ký sau.
 */
export function signAtCounter(c: Contract, canLandlord: boolean, done: (signed: Contract) => void): void {
  const path = `/api/contracts/${c.contractId}`;
  let cur = c;
  let saving = false;
  let mode: 'paper' | 'screen' = 'paper';
  const tenantTurn = () => cur.status === 'PENDING_TENANT_SIGN';
  const signable = () => tenantTurn() || (cur.status === 'PENDING_LANDLORD_SIGN' && canLandlord);
  const picker = signedImagePicker();
  const d = openDialog(`Ký hợp đồng ${c.contractCode}`, { width: 560, onClose: picker.release, canDismiss: () => !saving });
  const strip = h('div', { class: 'panel', style: 'padding:14px 8px 10px' });
  const err = h('div');
  const drawn = drawPad();
  const body = h('div', { class: 'stack' });
  const modeSwitch = h('div', { class: 'seg', role: 'group', 'aria-label': 'Cách ký' },
    ...(['paper', 'screen'] as const).map((m) => h('button', { type: 'button', onclick: () => { if (!saving) { mode = m; render(); } } },
      m === 'paper' ? 'Ký giấy (in một lần)' : 'Ký trên màn hình')));
  const savePaper = h('button', { class: 'btn', type: 'button', disabled: true });
  const saveScreen = h('button', { class: 'btn', type: 'button' });
  const clear = h('button', { class: 'btn ghost', type: 'button', onclick: () => drawn.clear() }, 'Xóa để ký lại');
  const cancel = h('button', { class: 'btn secondary', type: 'button', onclick: d.close }, 'Hủy');
  const paperError = h('div');

  const stops = (): Stop[] => [
    { name: 'Người thuê ký', sub: c.tenantName, state: tenantTurn() ? 'current' : 'done' },
    { name: 'Chủ trọ ký', sub: cur.status === 'PENDING_LANDLORD_SIGN' ? 'Đến lượt' : tenantTurn() ? 'Kế tiếp' : 'Đã ký', state: tenantTurn() ? 'todo' : cur.status === 'PENDING_LANDLORD_SIGN' ? 'current' : 'done' },
    { name: 'Bàn giao phòng', sub: cur.status === 'ACTIVE' ? 'Sẵn sàng' : 'Bước tiếp theo', state: 'todo' },
  ];

  const finish = () => {
    d.close();
    toast(cur.status === 'ACTIVE' ? 'Hợp đồng đã ký xong hai bên' : 'Đã lưu chữ ký người thuê, chờ chủ trọ ký');
    window.setTimeout(() => done(cur), 0); // lỗi của bước sau không được hiện như lỗi lưu chữ ký
  };
  const post = async (form: FormData) => {
    form.append('method', mode === 'paper' ? 'PAPER' : 'PAD');
    if (cur.version != null) form.append('versionNo', String(cur.version));
    cur = await api.uploadForm<Contract>(tenantTurn() ? `${path}/sign-in-person` : `${path}/landlord-sign`, form);
  };

  function render(): void {
    strip.replaceChildren(routeLine(stops(), 'Các bước ký hợp đồng'));
    modeSwitch.querySelectorAll('button').forEach((b, n) => b.setAttribute('aria-pressed', String((n === 0) === (mode === 'paper'))));
    const who = tenantTurn() ? (canLandlord ? 'Người thuê và chủ trọ' : 'Người thuê') : 'Chủ trọ';
    savePaper.textContent = tenantTurn() && canLandlord ? 'Xác nhận bản ký giấy của cả hai bên' : 'Xác nhận bản ký giấy';
    saveScreen.textContent = tenantTurn() ? (canLandlord ? 'Lưu chữ ký người thuê, sang chủ trọ' : 'Lưu chữ ký người thuê') : 'Lưu chữ ký chủ trọ';
    if (mode === 'paper') {
      body.replaceChildren(h('ol', { style: 'margin:0;padding-left:1.5em;display:grid;gap:8px;list-style:decimal' },
        h('li', null, printPdfButton(c.contractId, paperError, 'In hợp đồng (một bản)')),
        h('li', null, `${who} cùng ký tay trên bản giấy.`),
        h('li', null, tenantTurn() && canLandlord ? 'Chụp bản đã ký rồi tải ảnh lên: một ảnh dùng cho cả hai chữ ký.' : 'Chụp bản đã ký rồi tải ảnh lên.')),
        picker.view, paperError);
      d.foot.replaceChildren(cancel, savePaper);
    } else {
      drawn.clear();
      body.replaceChildren(h('b', null, tenantTurn() ? `Người thuê ký: ${c.tenantName}` : 'Chủ trọ ký'),
        h('p', { class: 'muted', style: 'margin:0' }, 'Ký vào khung bên dưới. Chữ ký đã lưu không thể sửa.'), drawn.canvas);
      d.foot.replaceChildren(clear, cancel, saveScreen);
    }
  }

  savePaper.disabled = true;
  picker.input.addEventListener('change', () => { paperError.replaceChildren(); savePaper.disabled = !picker.input.files?.length; });
  savePaper.addEventListener('click', () => busy(savePaper, async () => {
    const file = picker.input.files?.[0];
    if (!file) return;
    paperError.replaceChildren();
    saving = true; picker.input.disabled = true;
    try {
      // Một ảnh cho cả hai bên: ghi lần lượt chữ ký người thuê rồi chủ trọ (tối đa hai lần)
      for (let i = 0; i < 2 && signable(); i++) {
        const form = new FormData();
        form.append('image', file);
        await post(form);
      }
      finish();
    } catch (e) {
      strip.replaceChildren(routeLine(stops(), 'Các bước ký hợp đồng'));
      paperError.replaceChildren(signedImageError(e), h('p', { class: 'muted' }, 'Chữ ký đã lưu thành công trước đó vẫn được giữ. Bấm lại để ghi phần còn lại.'));
      render();
    } finally { saving = false; picker.input.disabled = false; }
  }));
  saveScreen.addEventListener('click', () => busy(saveScreen, async () => {
    err.replaceChildren();
    if (!drawn.isDirty()) { err.replaceChildren(formError('Hãy ký vào khung trước khi lưu.')); return; }
    const blob = await drawn.toBlob();
    if (!blob) { err.replaceChildren(formError('Không tạo được ảnh chữ ký. Vui lòng thử lại.')); return; }
    saving = true;
    try {
      const form = new FormData();
      form.append('image', blob, 'signature.png');
      await post(form);
      if (signable()) render(); // sang lượt chủ trọ ngay trong hộp thoại này
      else finish();
    } catch (e) { err.replaceChildren(formError(contractError(e))); }
    finally { saving = false; }
  }));

  d.body.append(strip, err, modeSwitch, body);
  d.foot.style.flexWrap = 'wrap';
  render();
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
    catch (e) { err.replaceChildren(formError(contractError(e))); }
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
    catch (e) { err.replaceChildren(formError(contractError(e))); }
  }));
}
