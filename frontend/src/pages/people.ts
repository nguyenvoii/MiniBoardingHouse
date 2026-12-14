import { loadProperties } from '../data/live';
import { api, can, errText, PROPERTY_ID } from '../lib/api';
import { busy, h } from '../lib/dom';
import { date } from '../lib/format';
import { icon } from '../lib/icons';
import { emptyState, formError, input, pageHead, panel, plate, skeletonRows, table, toast } from '../ui/kit';
import { vehicleTypeLabel } from '../ui/occupancy';
import { personProfileLink } from '../ui/personLink';
import { tenantLink } from './tenants';

type OwnerKind = 'HOLDER' | 'RESIDENT';
type PersonKind = OwnerKind | 'SHORT_STAY';
type TempStatus = 'PENDING' | 'REGISTERED' | 'EXEMPT';

interface PersonRow {
  kind: PersonKind;
  fullName: string;
  roomCode: string;
  roomId: number;
  since: string | null;
  phone: string | null;
  idNumber: string | null;
  tempResidenceStatus: TempStatus | null;
  livingNoBilling: boolean;
  plates: string[];
  tenantId: number | null;
  holderName: string | null;
  residentId: number | null;
}

interface VehicleHit {
  plate: string;
  vehicleType: string;
  ownerName: string;
  roomCode: string;
  ownerKind: OwnerKind;
  tenantId: number | null;
  holderName: string | null;
}

const PERSON_KINDS: Record<PersonKind, string> = {
  HOLDER: 'Người đứng tên', RESIDENT: 'Người ở cùng', SHORT_STAY: 'Khách ở tạm',
};
const TEMP_STATUSES: Record<TempStatus, string> = {
  PENDING: 'Chưa đăng ký', REGISTERED: 'Đã đăng ký', EXEMPT: 'Miễn đăng ký',
};

const tempStatusText = (status: TempStatus | null) => status ? TEMP_STATUSES[status] : '–';

function personName(row: PersonRow): Node {
  const profile = () => personProfileLink(row.fullName, () => [
    ['Vai trò', PERSON_KINDS[row.kind]],
    ['Phòng', plate(row.roomCode)],
    ['Ở từ', date(row.since)],
    ['Điện thoại', row.phone || '–'],
    ['CCCD', row.idNumber || '–'],
    ['Tạm trú', tempStatusText(row.tempResidenceStatus)],
    ['Biển số xe', row.plates.join(', ') || '–'],
    ['Người đứng tên', row.holderName ? tenantLink(row.holderName, row.tenantId) : '–'],
  ]);
  return row.kind === 'HOLDER' ? tenantLink(row.fullName, row.tenantId, profile) : profile();
}

function vehicleOwnerName(row: VehicleHit): Node {
  const profile = () => personProfileLink(row.ownerName, () => [
    ['Vai trò', PERSON_KINDS[row.ownerKind]],
    ['Phòng', plate(row.roomCode)],
    ['Biển số xe', plate(row.plate)],
    ['Loại xe', vehicleTypeLabel(row.vehicleType)],
    ['Người đứng tên', row.holderName ? tenantLink(row.holderName, row.tenantId) : '–'],
  ], 'Hồ sơ chủ xe');
  return row.ownerKind === 'HOLDER' ? tenantLink(row.ownerName, row.tenantId, profile) : profile();
}

function peopleTable(rows: PersonRow[]): HTMLElement {
  return table<PersonRow>([
    { key: 'name', label: 'Họ tên', render: (r) => h('div', null,
      h('span', { class: 'cell-main' }, personName(r)),
      r.livingNoBilling ? h('span', { class: 'st warn' }, 'Đang ở, chưa tính tiền') : null) },
    { key: 'room', label: 'Phòng', render: (r) => plate(r.roomCode) },
    { key: 'kind', label: 'Vai trò', render: (r) => PERSON_KINDS[r.kind] },
    { key: 'since', label: 'Ở từ', render: (r) => date(r.since) },
    { key: 'phone', label: 'Điện thoại', render: (r) => r.phone || '–' },
    { key: 'id', label: 'CCCD', render: (r) => r.idNumber || '–' },
    { key: 'temp', label: 'Tạm trú', render: (r) => tempStatusText(r.tempResidenceStatus) },
    { key: 'plates', label: 'Xe', render: (r) => r.plates.join(', ') || '–' },
  ], rows);
}

function vehicleTable(rows: VehicleHit[]): HTMLElement {
  return table<VehicleHit>([
    { key: 'plate', label: 'Biển số', render: (r) => plate(r.plate) },
    { key: 'type', label: 'Loại xe', render: (r) => vehicleTypeLabel(r.vehicleType) },
    { key: 'owner', label: 'Chủ xe', render: vehicleOwnerName },
    { key: 'room', label: 'Phòng', render: (r) => plate(r.roomCode) },
    { key: 'kind', label: 'Vai trò chủ xe', render: (r) => PERSON_KINDS[r.ownerKind] },
  ], rows);
}

export async function peoplePage(view: HTMLElement, _params: Record<string, string>, query: URLSearchParams): Promise<void> {
  const head = pageHead('Người ở và xe');
  view.replaceChildren(head, panel(null, skeletonRows()));

  const propertyId = String(PROPERTY_ID);
  try {
    const properties = await loadProperties();
    if (!view.isConnected) return;
    if (!properties.some((p) => p.propertyId === PROPERTY_ID)) {
      view.replaceChildren(head, panel(null, properties.length
        ? emptyState('Chưa chọn khu trọ', 'Chọn khu trọ ở thanh trên để tra cứu.')
        : emptyState('Chưa có khu trọ', 'Thêm khu trọ đầu tiên để bắt đầu.')));
      return;
    }
  } catch (e) {
    view.replaceChildren(head, formError(errText(e)));
    return;
  }

  const canSeeFull = can('LANDLORD', 'MANAGER');
  let onlyUnbilled = query.get('filter') === 'chua-tinh-tien';
  const search = input({ type: 'search', value: query.get('q') ?? '', autocomplete: 'off' });
  const full = h('input', { type: 'checkbox', role: 'switch' });
  const fullLabel = h('label', { class: 'people-full-id' }, full, 'Hiện CCCD đầy đủ');
  const exportButton = h('button', { class: 'btn secondary', type: 'button' }, icon('download', 16), 'Xuất Excel');
  exportButton.addEventListener('click', () => busy(exportButton, async () => {
    try { await api.download(`/api/occupancy/people/export?propertyId=${propertyId}`, 'danh-sach-nguoi-o.xlsx'); }
    catch (e) { toast(errText(e), 'err'); }
  }));
  const results = h('div');
  const status = h('p', { class: 'sr-only', role: 'status' });
  const toolbar = h('div', { class: 'toolbar' });
  const searchBox = h('div', { class: 'grow' }, search);
  const tabs = ['Đang ở', 'Xe'].map((label, n) => h('button', {
    type: 'button', role: 'tab', id: `people-tab-${n}`, 'aria-controls': `people-panel-${n}`,
  }, label));
  const tabPanels = tabs.map((tab, n) => h('div', { role: 'tabpanel', id: `people-panel-${n}`, 'aria-labelledby': tab.id }));
  const tablist = h('div', { class: 'tabs', role: 'tablist', 'aria-label': 'Người ở và xe' }, ...tabs);
  let active = query.get('tab') === 'xe' ? 1 : 0;
  let seq = 0;
  let timer: number | undefined;

  const updateUrl = (push: boolean) => {
    const params = new URLSearchParams();
    if (active === 1) params.set('tab', 'xe');
    if (search.value.trim()) params.set('q', search.value.trim());
    const qs = params.toString();
    const url = qs ? `#/people?${qs}` : '#/people';
    if (push) history.pushState(null, '', url);
    else history.replaceState(null, '', url);
  };

  const load = async (mine: number, vehicle: boolean, term: string) => {
    if (!view.isConnected || mine !== seq) return;
    const params = new URLSearchParams({ propertyId });
    try {
      let count: number;
      let content: HTMLElement;
      if (vehicle) {
        params.set('plate', term);
        const hits = await api.get<VehicleHit[]>(`/api/vehicles/lookup?${params}`);
        if (!view.isConnected || mine !== seq) return;
        count = hits.length;
        content = hits.length ? vehicleTable(hits)
          : emptyState('Chưa tìm thấy xe này trong hệ thống.', 'Kiểm tra lại biển số hoặc thử một phần khác của biển số.');
      } else {
        if (term) params.set('q', term);
        if (canSeeFull && full.checked) params.set('full', 'true');
        const all = await api.get<PersonRow[]>(`/api/occupancy/people?${params}`);
        if (!view.isConnected || mine !== seq) return;
        const people = onlyUnbilled ? all.filter((p) => p.livingNoBilling) : all;
        count = people.length;
        content = people.length ? peopleTable(people)
          : emptyState('Chưa có ai khớp', onlyUnbilled ? 'Không còn ai đang ở mà chưa tính tiền.' : 'Thử tìm bằng tên, số điện thoại hoặc mã phòng.');
      }
      if (count) {
        content.classList.add('people-table');
        content.tabIndex = 0;
        content.setAttribute('role', 'region');
        content.setAttribute('aria-label', vehicle ? 'Kết quả tra cứu xe' : 'Danh sách người đang ở');
      }
      results.replaceChildren(...(onlyUnbilled && !vehicle ? [h('div', { class: 'panel-body', style: 'display:flex;gap:10px;align-items:center;flex-wrap:wrap' },
        h('span', { class: 'st wait' }, 'Đang lọc: đã vào ở, chưa tính tiền'),
        h('button', { type: 'button', class: 'btn secondary sm', onclick: () => { onlyUnbilled = false; schedule(); } }, 'Bỏ lọc'))] : []), content);
      status.textContent = count ? `Tìm thấy ${count} ${vehicle ? 'xe' : 'người'}.` : content.querySelector('h2')?.textContent ?? '';
    } catch (e) {
      if (!view.isConnected || mine !== seq) return;
      results.replaceChildren(formError(errText(e)));
      status.textContent = '';
    }
  };

  const schedule = (delay = 0) => {
    window.clearTimeout(timer);
    const mine = ++seq;
    const vehicle = active === 1;
    // Cùng quy tắc với PlateNormalizer của API.
    const term = vehicle ? search.value.replace(/[^A-Za-z0-9]/g, '').toUpperCase() : search.value.trim();
    if (vehicle && term.length < 3) {
      results.replaceChildren(h('p', { class: 'panel-body muted' }, 'Gõ ít nhất 3 ký tự của biển số'));
      status.textContent = 'Gõ ít nhất 3 ký tự của biển số';
      return;
    }
    results.replaceChildren(skeletonRows());
    status.textContent = 'Đang tải kết quả…';
    if (delay) timer = window.setTimeout(() => void load(mine, vehicle, term), delay);
    else void load(mine, vehicle, term);
  };

  const showTab = () => {
    tabs.forEach((tab, n) => {
      tab.tabIndex = n === active ? 0 : -1;
      tab.setAttribute('aria-selected', String(n === active));
      tabPanels[n].hidden = n !== active;
    });
    const vehicle = active === 1;
    search.placeholder = vehicle ? 'Nhập biển số xe' : 'Tên, số điện thoại, CCCD, phòng hoặc biển số';
    search.setAttribute('aria-label', vehicle ? 'Tìm theo biển số xe' : 'Tìm người đang ở');
    toolbar.replaceChildren(searchBox, ...(!vehicle && canSeeFull ? [fullLabel, exportButton] : []));
    tabPanels[active].append(toolbar, status, results);
    schedule();
  };
  const activate = (n: number) => {
    if (n === active) return;
    active = n;
    full.checked = false;
    updateUrl(true);
    showTab();
  };
  tabs.forEach((tab, n) => {
    tab.addEventListener('click', () => activate(n));
    tab.addEventListener('keydown', (e) => {
      if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(e.key)) return;
      e.preventDefault();
      const next = e.key === 'Home' ? 0 : e.key === 'End' ? 1 : 1 - n;
      activate(next);
      tabs[next].focus();
    });
  });
  search.addEventListener('input', () => { updateUrl(false); schedule(250); });
  full.addEventListener('change', () => schedule());
  view.replaceChildren(head, panel(null, [tablist, ...tabPanels], { flush: true }));
  showTab();
}
