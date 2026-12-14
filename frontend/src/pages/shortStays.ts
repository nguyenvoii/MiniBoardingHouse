import { h, busy } from '../lib/dom';
import { api, errText, Page, PROPERTY_ID } from '../lib/api';
import { date, isoDay } from '../lib/format';
import { pager } from '../ui/pager';
import { confirmDialog, emptyState, errorState, field, formError, input, openDialog, pageHead, plate, select, table, toast } from '../ui/kit';
import { personProfileLink } from '../ui/personLink';
import { tenantLink } from './tenants';

export interface ShortStay {
  guestId: number; roomId: number; roomCode: string; contractId: number; contractCode: string; tenantId: number; tenantName: string;
  fullName: string; identityNumber: string; phoneNumber: string | null; arrivalDate: string; departureDate: string;
  nights: number; source: 'STAFF' | 'TENANT'; status: 'UPCOMING' | 'STAYING' | 'ENDED' | 'CANCELLED';
  notifiedOn: string | null; notifiedNote: string | null; needsNotice: boolean; createdAt: string; cancelledAt: string | null;
}
interface ContractOption { contractId: number; contractCode: string; roomCode: string; tenantName: string }

const STATUS: Record<ShortStay['status'], [string, string]> = {
  UPCOMING: ['Sắp đến', 'wait'], STAYING: ['Đang ở', 'ok'], ENDED: ['Đã đi', 'off'], CANCELLED: ['Đã hủy', 'off'],
};
const FILTERS: Array<[string, string]> = [['PENDING_NOTICE', 'Chưa thông báo lưu trú'], ['ACTIVE', 'Đang ở hoặc sắp đến'], ['ALL', 'Tất cả']];

const statusBadge = (s: ShortStay) => h('span', { class: `st ${STATUS[s.status][1]}` }, STATUS[s.status][0]);
const noticeCell = (s: ShortStay) => s.notifiedOn
  ? h('span', { class: 'st ok' }, `Đã thông báo ${date(s.notifiedOn)}`)
  : s.status === 'CANCELLED' ? '–' : h('span', { class: 'st warn' }, 'Chưa thông báo');
/** Ngày khách đến và đi theo kiểu ngắn để vừa một ô bảng. */
const stayRange = (s: ShortStay) => `${date(s.arrivalDate)} → ${date(s.departureDate)} (${s.nights} đêm)`;

function guestNameLink(s: ShortStay): HTMLButtonElement {
  return personProfileLink(s.fullName, () => [
    ['Vai trò', 'Khách ở tạm'],
    ['Phòng', plate(s.roomCode)],
    ['Thời gian', stayRange(s)],
    ['Điện thoại', s.phoneNumber],
    ['CCCD', s.identityNumber],
    ['Thông báo lưu trú', noticeCell(s)],
    ['Người thuê mời', tenantLink(s.tenantName, s.tenantId)],
  ]);
}

/** Hộp thoại ghi khách ghé: dùng cho nhân viên (chọn hợp đồng) và người thuê (hợp đồng tự xác định). */
export function guestDialog(opts: { contracts?: ContractOption[]; path: string; done: () => void }): void {
  const d = openDialog('Ghi khách lưu trú ngắn hạn', { width: 520 });
  const err = h('div');
  const contract = opts.contracts ? select(opts.contracts.map((c) => [String(c.contractId), `${c.roomCode} · ${c.tenantName}`] as [string, string]),
    String(opts.contracts[0]?.contractId ?? ''), { 'aria-label': 'Phòng có khách ghé' }) : null;
  const name = input({ placeholder: 'Họ tên đầy đủ của khách', maxlength: 100, autocomplete: 'off', required: true });
  const cccd = input({ placeholder: '12 chữ số', inputmode: 'numeric', maxlength: 12, autocomplete: 'off', required: true });
  const phone = input({ type: 'tel', placeholder: 'Không bắt buộc', maxlength: 20, autocomplete: 'off' });
  const arrival = input({ type: 'date', value: isoDay(), min: opts.contracts ? isoDay(-7) : isoDay(), required: true });
  const departure = input({ type: 'date', value: isoDay(1), min: isoDay(), required: true });
  arrival.addEventListener('change', () => { departure.min = arrival.value; if (departure.value < arrival.value) departure.value = arrival.value; });
  d.body.append(err,
    h('p', { class: 'muted' }, 'Dành cho bạn bè, người thân ở dưới 30 ngày. Từ 30 ngày trở lên là tạm trú: hãy thêm họ vào mục Người ở cùng.'),
    h('div', { class: 'form-grid' },
      ...(contract ? [field('Phòng', contract)] : []),
      field('Họ tên khách', name), field('Số CCCD của khách', cccd, 'Chỉ cần số, không cần ảnh'), field('Số điện thoại', phone),
      field('Ngày đến', arrival), field('Ngày đi dự kiến', departure)));
  const ok = h('button', { class: 'btn' }, 'Lưu');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    err.replaceChildren();
    if (![name, cccd, arrival, departure].every((control) => control.reportValidity())) return;
    try {
      await api.post(opts.path, {
        contractId: contract ? Number(contract.value) : null, fullName: name.value.trim(), identityNumber: cccd.value.trim(),
        phoneNumber: phone.value.trim() || null, arrivalDate: arrival.value, departureDate: departure.value,
      });
      d.close();
      toast('Đã ghi khách lưu trú');
      opts.done();
    } catch (e) {
      err.replaceChildren(formError(errText(e)));
    }
  }));
}

/** Màn nhân viên: ai đang ghé chơi và đã thông báo lưu trú chưa. */
export async function shortStaysPage(view: HTMLElement): Promise<void> {
  const state = { filter: 'PENDING_NOTICE', page: 0, size: 20 };
  let seq = 0;
  const holder = h('div');
  const filter = select(FILTERS, state.filter, { 'aria-label': 'Lọc khách lưu trú' });
  filter.addEventListener('change', () => { state.filter = filter.value; state.page = 0; void load(); });

  const markNotified = async (s: ShortStay) => {
    const day = input({ type: 'date', value: isoDay(), max: isoDay() });
    const note = input({ placeholder: 'Ví dụ: đã báo công an phường qua cổng dịch vụ công', maxlength: 255 });
    const d = openDialog('Đã thông báo lưu trú', { width: 480 });
    const err = h('div');
    d.body.append(err,
      h('p', null, `Ghi nhận bạn đã gửi thông tin lưu trú của ${s.fullName} (phòng ${s.roomCode}, ${stayRange(s)}) cho cơ quan có thẩm quyền.`),
      field('Ngày đã thông báo', day), field('Ghi chú', note));
    const ok = h('button', { class: 'btn' }, 'Xác nhận đã thông báo');
    d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Quay lại'), ok);
    ok.addEventListener('click', () => busy(ok, async () => {
      try {
        await api.put(`/api/short-stays/${s.guestId}/notice`, { notifiedOn: day.value, note: note.value.trim() || null });
        d.close(); toast('Đã ghi nhận thông báo lưu trú'); void load();
      } catch (e) { err.replaceChildren(formError(errText(e))); }
    }));
  };
  const undo = async (s: ShortStay) => {
    if (!await confirmDialog('Hoàn tác thông báo lưu trú', `Bỏ dấu "đã thông báo" của ${s.fullName} (phòng ${s.roomCode}).`, 'Hoàn tác', true,
      () => api.put(`/api/short-stays/${s.guestId}/notice`, { notifiedOn: null, note: null }))) return;
    toast('Đã hoàn tác'); void load();
  };
  const cancel = async (s: ShortStay) => {
    if (!await confirmDialog('Hủy lượt lưu trú', `Hủy lượt lưu trú của ${s.fullName} (phòng ${s.roomCode}, ${stayRange(s)}). Khách không còn nằm trong danh sách.`,
      'Hủy lượt lưu trú', true, () => api.post(`/api/short-stays/${s.guestId}/cancel`, {}))) return;
    toast('Đã hủy lượt lưu trú'); void load();
  };
  const openAdd = async () => {
    try {
      const r = await api.get<Page<{ contractId: number; contractCode: string; roomCode: string; tenantName: string }>>(
        `/api/contracts?status=ACTIVE,EXPIRING_SOON,EXPIRED&propertyId=${PROPERTY_ID}&sort=roomCode&dir=asc&size=100`);
      if (!r.items.length) { toast('Chưa có hợp đồng đang thuê để ghi khách ghé', 'err'); return; }
      guestDialog({ contracts: r.items, path: '/api/short-stays', done: () => void load() });
    } catch (e) { toast(errText(e), 'err'); }
  };

  const load = async () => {
    const mine = ++seq;
    holder.replaceChildren(h('p', { class: 'muted', role: 'status', style: 'margin:16px' }, 'Đang tải…'));
    try {
      const r = await api.get<Page<ShortStay>>(`/api/short-stays?propertyId=${PROPERTY_ID}&filter=${state.filter}&page=${state.page}&size=${state.size}`);
      if (mine !== seq) return;
      holder.replaceChildren(
        table<ShortStay>([
          { key: 'r', label: 'Phòng', render: (s) => h('b', null, s.roomCode) },
          { key: 'g', label: 'Khách ghé', render: (s) => h('div', null, guestNameLink(s),
            h('div', { class: 'muted' }, `CCCD ${s.identityNumber}${s.phoneNumber ? ` · ${s.phoneNumber}` : ''}`)) },
          { key: 'h', label: 'Người thuê mời', render: (s) => h('span', null,
            tenantLink(s.tenantName, s.tenantId), s.source === 'TENANT' ? ' (tự báo)' : null) },
          { key: 'd', label: 'Thời gian', render: (s) => stayRange(s) },
          { key: 's', label: 'Trạng thái', render: statusBadge },
          { key: 'n', label: 'Thông báo lưu trú', render: noticeCell },
          { key: 'x', label: '', render: (s) => s.status === 'CANCELLED' ? '' : h('div', { class: 'row-actions' },
            s.notifiedOn
              ? h('button', { class: 'btn secondary sm', onclick: () => void undo(s) }, 'Hoàn tác')
              : h('button', { class: 'btn sm', onclick: () => void markNotified(s) }, 'Đã thông báo'),
            h('button', { class: 'btn secondary sm', onclick: () => void cancel(s) }, 'Hủy')) },
        ], r.items, { empty: emptyState(state.filter === 'PENDING_NOTICE' ? 'Không có khách nào chờ thông báo lưu trú' : 'Chưa có khách lưu trú ngắn hạn',
          'Bạn bè, người thân ở dưới 30 ngày được ghi ở đây (nhân viên ghi hoặc người thuê tự báo trên ứng dụng).') }),
        r.totalElements > 0 ? pager({ page: r.page, size: r.size, totalElements: r.totalElements, onChange: (p, sz) => { state.page = p; state.size = sz; void load(); } }) : h('span'),
      );
    } catch (e) {
      if (mine === seq) holder.replaceChildren(errorState(errText(e), () => void load()));
    }
  };

  view.replaceChildren(
    pageHead('Khách lưu trú', 'Bạn bè, người thân qua ở dưới 30 ngày. Chủ trọ gửi thông tin cho cơ quan có thẩm quyền rồi đánh dấu đã thông báo; người thuê tự đăng ký tạm trú theo hợp đồng.',
      [h('button', { class: 'btn', onclick: () => void openAdd() }, 'Ghi khách ghé')]),
    h('section', { class: 'panel panel-flush' }, h('div', { class: 'toolbar' }, h('span', { class: 'grow' }), filter), holder),
  );
  await load();
}

/** Khối của người thuê trong màn Hỗ trợ: tự báo bạn qua ở và xem các lượt đã báo. */
export async function tenantGuestsSection(refresh: () => void): Promise<HTMLElement> {
  let rows: ShortStay[] | null = null;
  let error: string | null = null;
  try { rows = await api.get<ShortStay[]>('/api/me/short-stays'); } catch (e) { error = errText(e); }
  const cancel = async (s: ShortStay) => {
    if (!await confirmDialog('Hủy báo khách ghé', `Hủy lượt báo ${s.fullName} (${stayRange(s)}).`, 'Hủy lượt báo', true,
      () => api.post(`/api/me/short-stays/${s.guestId}/cancel`, {}))) return;
    toast('Đã hủy lượt báo'); refresh();
  };
  return h('section', { class: 'panel', style: 'padding:16px' },
    h('h3', { style: 'margin:0 0 4px' }, 'Bạn bè qua ở'),
    h('p', { class: 'muted', style: 'margin:0 0 10px' }, 'Báo cho chủ trọ khi có bạn bè, người thân ở dưới 30 ngày để chủ trọ thông báo lưu trú. Từ 30 ngày trở lên bạn cần liên hệ chủ trọ để đăng ký tạm trú.'),
    h('button', { class: 'btn secondary block', onclick: () => guestDialog({ path: '/api/me/short-stays', done: refresh }) }, 'Báo bạn qua ở'),
    error ? formError(error) : null,
    rows && rows.length ? h('div', { class: 'stack', style: 'margin-top:12px' }, ...rows.map((s) => h('div', { class: 'inv-row' },
      h('div', { class: 'inv-top' }, h('b', null, s.fullName), statusBadge(s)),
      h('span', { class: 'muted' }, `${stayRange(s)}${s.notifiedOn ? ' · Chủ trọ đã thông báo lưu trú' : ' · Chờ chủ trọ thông báo'}`),
      s.status === 'UPCOMING' || s.status === 'STAYING' ? (s.notifiedOn ? null : h('button', { class: 'btn ghost sm', onclick: () => void cancel(s) }, 'Hủy báo')) : null))) : null,
  );
}

/** Dòng "Nhắc đăng ký tạm trú" trong chi tiết hợp đồng: mặc định đã nhắc khi người thuê ký hợp đồng (có điều khoản). */
export function residenceReminderLine(contractId: number): HTMLElement {
  const box = h('div', { class: 'stack', style: 'gap:6px' });
  const load = async () => {
    try {
      const r = await api.get<{ remindedOn: string | null }>(`/api/contracts/${contractId}/residence-reminder`);
      const remind = h('button', { class: 'btn secondary sm', style: 'align-self:flex-start' }, r.remindedOn ? 'Nhắc lại' : 'Nhắc người thuê');
      remind.addEventListener('click', () => busy(remind, async () => {
        if (!await confirmDialog('Nhắc đăng ký tạm trú', 'Gửi thông báo nhắc người thuê tự đăng ký tạm trú với công an nơi ở trong 30 ngày kể từ ngày đến ở, rồi báo lại cho chủ trọ.',
          'Gửi nhắc', false, () => api.post(`/api/contracts/${contractId}/residence-reminder`))) return;
        toast('Đã nhắc người thuê'); void load();
      }));
      box.replaceChildren(
        h('p', { style: 'margin:0' }, r.remindedOn
          ? h('span', { class: 'st ok' }, `Đã nhắc đăng ký tạm trú · ${date(r.remindedOn)}`)
          : h('span', { class: 'st wait' }, 'Chưa nhắc đăng ký tạm trú')),
        h('p', { class: 'muted', style: 'margin:0' }, 'Người thuê tự đăng ký tạm trú theo điều khoản hợp đồng; hệ thống tự ghi đã nhắc khi người thuê ký.'),
        remind);
    } catch (e) {
      box.replaceChildren(formError(`Không tải được trạng thái nhắc tạm trú. ${errText(e)}`),
        h('button', { class: 'btn secondary sm', onclick: () => void load() }, 'Thử lại'));
    }
  };
  void load();
  return box;
}
