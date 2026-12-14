import './meterGrid.css';
import { api, can, errText, loadSession } from '../lib/api';
import { h, mount } from '../lib/dom';
import { money } from '../lib/format';
import { confirmDialog, errorState, input, openDialog, plate, select, toast } from '../ui/kit';
import { tenantLink } from './tenants';

interface Alert { utilityType: string; increasePercentage: number; alertMessage: string }
export interface MeterGridRow {
  roomId: number; roomCode: string; floorNumber: number | null; tenantId: number; tenantName: string; contractId: number; contractStatus: string;
  readingId: number | null; verified: boolean; recordedByUserId: number | null; alerts: Alert[];
  oldElectric: number; newElectric: number | null; previousUsedElectric: number | null;
  oldWater: number; newWater: number | null; previousUsedWater: number | null;
  /** false khi hợp đồng không tính loại này theo công tơ (cố định/công tơ tổng): không đòi nhập số. */
  needsElectric?: boolean; needsWater?: boolean;
}
interface Grid {
  periodName: string; closed: boolean; electricUnitPrice: number | null; waterUnitPrice: number | null;
  anomalyThresholdPercent: number; confirmableCount: number; flaggedCount: number; rows: MeterGridRow[];
}
interface Values { electric: string; water: string }
type Utility = keyof Values;
interface BulkResult {
  roomId: number; status: 'SAVED' | 'UPDATED' | 'UNCHANGED' | 'ERROR'; message: string | null;
  readingId: number; newElectric: number; newWater: number; oldElectric: number; oldWater: number;
  recordedByUserId: number; verified: boolean; alerts: Alert[];
}
interface Confirmation { confirmedCount: number; skipped: { roomCode: string; reason: string }[] }
interface DraftRow {
  data: MeterGridRow; values: Values; error?: string; saving: boolean;
  tr: HTMLTableRowElement; controls: Record<Utility, HTMLInputElement>;
  hints: Record<Utility, HTMLElement>; usage: Record<Utility, HTMLElement>;
  charge: HTMLElement; status: HTMLElement; old: Record<Utility, HTMLElement>;
}

const utilities = ['electric', 'water'] as const;
const labels = { electric: 'Điện', water: 'Nước' };
const draftCache = new Map<string, Map<number, Values>>();
const pendingMessage = 'Còn chỉ số chưa lưu. Bản nháp được giữ trong phiên này.';
let gridSequence = 0;

function draftsFor(key: string): Map<number, Values> {
  const known = draftCache.get(key);
  if (known) return known;
  let drafts = new Map<number, Values>();
  try { drafts = new Map(JSON.parse(sessionStorage.getItem(key) ?? '[]')); } catch { /* Giữ bản nháp trong bộ nhớ. */ }
  draftCache.set(key, drafts);
  return drafts;
}

function meterNumber(text: string): number | null {
  const n = Number(text);
  return /^-?\d+$/.test(text) && Number.isSafeInteger(n) && Math.abs(n) <= 2147483647 ? n : null;
}

function searchKey(text: string): string {
  return text.toLowerCase().normalize('NFD').replace(/\p{Diacritic}/gu, '').replace(/đ/g, 'd');
}

export function meterGrid({ periodId, onChange, onLoad, showTitle = true }: {
  periodId: number; onChange?: () => void; onLoad?: (rows: MeterGridRow[]) => void; showTitle?: boolean;
}): { root: HTMLElement; refresh: () => Promise<void>; hasPending: () => boolean } {
  const id = ++gridSequence;
  const path = `/api/meter-periods/${periodId}`;
  const manager = can('LANDLORD', 'MANAGER');
  const actorId = loadSession()?.userId;
  const key = `stayly.meter-drafts.${actorId}.${periodId}`;
  const drafts = draftsFor(key);
  const queued = new Set<number>();
  const rows = new Map<number, DraftRow>();
  let grid: Grid | undefined;
  let timer: number | undefined;
  let saving = false;
  let explicitSave = false;
  let confirming = false;
  let reloadAfterSave = false;
  let reloadSequence = 0;

  const root = h('section', { class: 'panel meter-grid', 'aria-label': 'Nhập chỉ số điện nước dạng lưới' });
  const notice = h('div', { class: 'meter-grid-notice', role: 'status', 'aria-live': 'polite' });
  const count = h('strong', { role: 'status', 'aria-live': 'polite' });
  const search = input({ type: 'search', placeholder: 'Mã phòng hoặc tên người thuê', 'aria-label': 'Tìm mã phòng hoặc tên người thuê' });
  const floor = select([['', 'Tất cả tầng']], '', { 'aria-label': 'Lọc theo tầng' });
  const missing = input({ type: 'checkbox' });
  const warnings = input({ type: 'checkbox' });
  const saveButton = h('button', { class: 'btn', type: 'button', onclick: () => void flush(true) }, 'Lưu tất cả');
  const exportButton = h('button', { class: 'btn secondary', type: 'button', onclick: () => void download() }, 'Xuất Excel');
  const confirmButton = h('button', { class: 'btn secondary', type: 'button', onclick: () => void confirmAll() }, 'Xác nhận tất cả');
  const tbody = h('tbody');
  const columns = ['Phòng', 'Người thuê', 'Điện cũ', 'Điện mới', 'kWh', 'Nước cũ', 'Nước mới', 'm³', 'Thành tiền ước tính', 'Trạng thái'];
  const scroller = h('div', { class: 'meter-grid-scroll', tabindex: '0', role: 'region', 'aria-label': 'Bảng chỉ số có thể cuộn ngang' },
    h('table', { class: 'meter-grid-table' }, h('thead', null, h('tr', null,
      columns.map((name) => h('th', { scope: 'col' }, name)))), tbody));
  const empty = h('p', { class: 'meter-grid-empty muted', hidden: true }, 'Không có phòng phù hợp.');
  const toolbar = h('div', { class: 'meter-grid-toolbar' },
    h('div', { class: 'meter-grid-heading' }, showTitle ? h('h2', null, 'Nhập chỉ số nhanh') : null, count),
    h('div', { class: 'meter-grid-actions' }, exportButton, manager ? confirmButton : null, saveButton));
  const content = [
    toolbar,
    h('div', { class: 'meter-grid-filters' }, search, floor,
      h('label', null, missing, 'Chỉ phòng chưa nhập'), h('label', null, warnings, 'Chỉ dòng có cảnh báo')),
    h('p', { class: 'meter-grid-help muted' }, 'Enter hoặc ↑ ↓ để chuyển phòng. Tab để đổi ô. Có thể dán cả cột số từ Excel.'),
    notice, scroller, empty,
  ];
  root.append(h('p', { class: 'meter-grid-empty muted', role: 'status' }, 'Đang tải lưới chỉ số…'));
  search.addEventListener('input', filterRows);
  [floor, missing, warnings].forEach((element) => element.addEventListener('change', filterRows));

  function editable(row: MeterGridRow): boolean {
    return !grid?.closed && (!row.readingId || (!row.verified && (manager || row.recordedByUserId === actorId)));
  }

  const needs = (row: MeterGridRow, kind: Utility): boolean => (kind === 'electric' ? row.needsElectric : row.needsWater) !== false;

  // Loại không dùng công tơ: giữ nguyên chỉ số cũ để dòng vẫn hợp lệ (mức dùng = 0), người ghi không phải nhập.
  function savedValues(row: MeterGridRow): Values {
    return {
      electric: String(row.newElectric ?? (needs(row, 'electric') ? '' : row.oldElectric)),
      water: String(row.newWater ?? (needs(row, 'water') ? '' : row.oldWater)),
    };
  }

  function keepDraft(row: DraftRow, values: Values): void {
    row.values = values;
    const saved = savedValues(row.data);
    if (!row.saving && values.electric === saved.electric && values.water === saved.water) drafts.delete(row.data.roomId);
    else drafts.set(row.data.roomId, values);
    try { sessionStorage.setItem(key, JSON.stringify([...drafts])); } catch { /* Bản nháp vẫn ở trong bộ nhớ. */ }
  }

  function oldValue(row: MeterGridRow, kind: Utility): number {
    return kind === 'electric' ? row.oldElectric : row.oldWater;
  }

  function preview(row: DraftRow, kind: Utility): { used: number | null; invalid: string; warning: string } {
    const value = meterNumber(row.values[kind]);
    const old = oldValue(row.data, kind);
    if (row.values[kind] !== '' && value == null) return { used: null, invalid: 'Nhập số nguyên hợp lệ', warning: '' };
    if (value != null && value < old) return { used: null, invalid: 'Nhỏ hơn số cũ', warning: '' };
    const used = value == null ? null : value - old;
    const previous = kind === 'electric' ? row.data.previousUsedElectric : row.data.previousUsedWater;
    const stored = row.data.alerts.find((a) => a.utilityType === kind.toUpperCase());
    const saved = !drafts.has(row.data.roomId);
    const pct = previous && used != null ? Math.round((used - previous) * 10000 / previous) / 100 : 0;
    const storedPct = stored?.increasePercentage === 999.99
      ? Number(stored.alertMessage.match(/([\d.]+)%/)?.[1] ?? stored.increasePercentage)
      : stored?.increasePercentage;
    const change = saved ? storedPct : pct >= (grid?.anomalyThresholdPercent ?? 50) ? pct : null;
    return { used, invalid: '', warning: change == null ? '' : `${labels[kind]} tăng ${change}% so với kỳ trước` };
  }

  function renderRow(row: DraftRow): void {
    let amount: number | null = null;
    for (const kind of utilities) {
      if (!needs(row.data, kind)) {
        const unused = row.controls[kind];
        unused.disabled = true; unused.value = ''; unused.placeholder = 'Không dùng';
        row.hints[kind].className = 'meter-grid-warning'; row.hints[kind].textContent = '';
        row.old[kind].textContent = '—'; row.usage[kind].textContent = '—';
        continue;
      }
      const { used, invalid, warning } = preview(row, kind);
      const field = row.controls[kind];
      field.readOnly = !editable(row.data);
      field.setAttribute('aria-invalid', String(!!invalid));
      field.classList.toggle('warn', !!warning);
      row.hints[kind].className = invalid ? 'meter-grid-error' : 'meter-grid-warning';
      row.hints[kind].textContent = invalid || warning;
      row.old[kind].textContent = String(oldValue(row.data, kind));
      row.usage[kind].textContent = used == null ? '—' : String(used);
      const price = kind === 'electric' ? grid?.electricUnitPrice : grid?.waterUnitPrice;
      if (used != null && price != null) amount = (amount ?? 0) + used * price;
      row.usage[kind].title = price == null ? '' : `${money(price)} ₫/${kind === 'electric' ? 'kWh' : 'm³'}`;
    }
    row.charge.textContent = amount == null ? '—' : `${money(amount)} ₫`;
    const dirty = drafts.has(row.data.roomId);
    const status = row.saving ? 'Đang lưu' : row.error ? `Lỗi: ${row.error}` : dirty ? 'Chưa lưu'
      : row.data.readingId ? 'Đã lưu' : 'Chưa nhập';
    row.status.classList.toggle('meter-grid-error', !!row.error && !row.saving);
    const verified = row.data.readingId ? (row.data.verified ? 'Đã xác nhận' : 'Chờ xác nhận') : '';
    const statusText = verified ? `${status} · ${verified}` : status;
    if (row.status.textContent !== statusText) row.status.textContent = statusText;
  }

  function filterRows(): void {
    const q = searchKey(search.value.trim());
    let visible = 0;
    let entered = 0;
    for (const row of rows.values()) {
      const data = row.data;
      if (data.readingId) entered++;
      const alert = data.alerts.length || utilities.some((kind) => preview(row, kind).warning);
      row.tr.hidden = (floor.value !== '' && floor.value !== String(data.floorNumber)) ||
        (missing.checked && !!data.readingId) || (warnings.checked && !alert) ||
        !searchKey(`${data.roomCode} ${data.tenantName}`).includes(q);
      if (!row.tr.hidden) visible++;
    }
    count.textContent = `${entered}/${rows.size} phòng đã nhập`;
    empty.hidden = visible !== 0;
    empty.textContent = rows.size ? 'Không có phòng phù hợp với bộ lọc.' : 'Không có phòng phát sinh chỉ số trong kỳ này.';
    saveButton.disabled = !grid || grid.closed || !drafts.size || confirming;
    confirmButton.disabled = !grid || grid.closed || confirming ||
      (!grid.confirmableCount && !grid.flaggedCount &&
       !Array.from(rows.values()).some((row) => row.data.readingId && !row.data.verified));
  }

  function nextRows(from: DraftRow): DraftRow[] {
    return Array.from(rows.values()).filter((row) => !row.tr.hidden && (editable(row.data) || row === from));
  }

  function changed(row: DraftRow, kind: Utility, value: string): void {
    if (!needs(row.data, kind)) return;
    row.error = undefined;
    keepDraft(row, { ...row.values, [kind]: value.trim() });
    renderRow(row);
    // Giữ dòng đang nhập nếu bộ lọc cảnh báo vừa hết khớp.
    saveButton.disabled = !drafts.size || confirming;
  }

  function buildRow(data: MeterGridRow): DraftRow {
    const controls = { electric: input(), water: input() };
    const hints = { electric: h('small'), water: h('small') };
    const old = { electric: h('td', { class: 'num' }), water: h('td', { class: 'num' }) };
    const usage = { electric: h('td', { class: 'num' }), water: h('td', { class: 'num' }) };
    const charge = h('td', { class: 'num' });
    const status = h('td', { 'aria-live': 'polite' });
    const tr = h('tr');
    const row: DraftRow = { data, values: drafts.get(data.roomId) ?? savedValues(data), saving: false,
      tr, controls, hints, old, usage, charge, status };
    for (const kind of utilities) {
      const field = controls[kind];
      const hintId = `meter-${id}-${data.roomId}-${kind}`;
      hints[kind].id = hintId;
      field.className = 'input meter-grid-input';
      field.inputMode = 'numeric';
      field.autocomplete = 'off';
      field.setAttribute('aria-label', `${labels[kind]} mới phòng ${data.roomCode}`);
      field.setAttribute('aria-describedby', hintId);
      field.value = row.values[kind];
      field.addEventListener('focus', () => field.select());
      field.addEventListener('input', () => changed(row, kind, field.value));
      field.addEventListener('blur', () => queue(row));
      field.addEventListener('keydown', (e) => {
        if (!['Enter', 'ArrowDown', 'ArrowUp'].includes(e.key) || field.readOnly) return;
        e.preventDefault();
        queue(row);
        const visible = nextRows(row);
        const offset = e.key === 'ArrowUp' || (e.key === 'Enter' && e.shiftKey) ? -1 : 1;
        visible[visible.indexOf(row) + offset]?.controls[kind].focus();
      });
      field.addEventListener('paste', (e) => {
        const text = e.clipboardData?.getData('text/plain').replace(/\r\n?/g, '\n').replace(/\n$/, '');
        if (field.readOnly || !text || !/[\t\n]/.test(text)) return;
        e.preventDefault();
        // Theo ĐÚNG thứ tự các dòng đang hiện: dòng bị khóa (đã xác nhận / người khác ghi) bỏ số tương ứng, không dồn số xuống phòng sau
        const shown = Array.from(rows.values()).filter((r) => !r.tr.hidden);
        const start = shown.indexOf(row);
        let skipped = 0;
        text.split('\n').forEach((line, index) => {
          const target = shown[start + index];
          if (!target) return;
          if (target !== row && !editable(target.data)) { skipped++; return; }
          const cells = line.split('\t');
          const pasteKinds = kind === 'electric' ? utilities : ['water'] as const;
          pasteKinds.forEach((col, i) => {
            const raw = cells[i];
            if (raw == null) return;
            target.controls[col].value = raw.trim();
            changed(target, col, raw);
          });
          queue(target);
        });
        if (skipped) toast(`${skipped} dòng bị khóa (đã xác nhận hoặc do người khác ghi) không nhận số đã dán.`, 'err');
      });
    }
    tr.append(h('th', { scope: 'row' }, plate(data.roomCode),
      data.floorNumber == null ? null : h('small', { class: 'muted' }, `Tầng ${data.floorNumber}`)),
      h('td', null, tenantLink(data.tenantName, data.tenantId)), old.electric, h('td', null, controls.electric, hints.electric), usage.electric,
      old.water, h('td', null, controls.water, hints.water), usage.water, charge, status);
    renderRow(row);
    return row;
  }

  function queue(row: DraftRow): void {
    if (!drafts.has(row.data.roomId) || !editable(row.data)) return;
    queued.add(row.data.roomId);
    window.clearTimeout(timer);
    timer = window.setTimeout(() => void flush(false), 600);
  }

  async function flush(all: boolean): Promise<void> {
    if (all) explicitSave = true;
    if (saving || confirming || !grid || grid.closed || !root.isConnected) return;
    window.clearTimeout(timer);
    const ids = explicitSave ? [...drafts.keys()] : [...queued];
    const reportIncomplete = explicitSave;
    explicitSave = false;
    queued.clear();
    const jobs = ids.flatMap((roomId) => {
      const row = rows.get(roomId);
      if (!row || !drafts.has(roomId)) return [];
      if (!editable(row.data)) {
        row.error = 'Bản ghi đã khóa hoặc do người khác ghi. Kiểm tra lại trước khi điều chỉnh.';
        renderRow(row);
        return [];
      }
      const snapshot = row.values;
      const newElectric = meterNumber(snapshot.electric), newWater = meterNumber(snapshot.water);
      if (newElectric == null || newWater == null) {
        if (reportIncomplete) {
          row.error = snapshot.electric === '' || snapshot.water === '' ? 'Nhập đủ số điện và số nước mới.' : 'Chỉ số phải là số nguyên hợp lệ.';
          renderRow(row);
        }
        return [];
      }
      return [{ row, snapshot, payload: { roomId, newElectric, newWater } }];
    });
    if (!jobs.length) return;
    saving = true;
    notice.textContent = '';
    let saved = false;
    const batchSize = reportIncomplete ? 200 : 50;
    try {
      for (let i = 0; i < jobs.length && root.isConnected; i += batchSize) {
        const batch = jobs.slice(i, i + batchSize);
        for (const { row } of batch) { row.saving = true; row.error = undefined; renderRow(row); }
        try {
          const result = await api.post<BulkResult[]>(`${path}/readings/bulk`, { rows: batch.map((j) => j.payload) });
          const byRoom = new Map(result.map((r) => [r.roomId, r]));
          for (const { row, snapshot } of batch) {
            row.saving = false;
            const r = byRoom.get(row.data.roomId);
            if (!r || r.status === 'ERROR') {
              row.error = r?.message ?? 'Máy chủ chưa trả kết quả lưu.';
            } else {
              Object.assign(row.data, { readingId: r.readingId, oldElectric: r.oldElectric, oldWater: r.oldWater,
                newElectric: r.newElectric, newWater: r.newWater, recordedByUserId: r.recordedByUserId,
                verified: r.verified, alerts: r.alerts });
              if (row.values === snapshot) {
                keepDraft(row, savedValues(row.data));
                for (const kind of utilities) row.controls[kind].value = row.values[kind];
              } else keepDraft(row, row.values);
              saved = true;
            }
            renderRow(row);
          }
        } catch (e) {
          const message = e instanceof Error ? e.message : 'Không lưu được chỉ số, vui lòng thử lại.';
          for (const { row } of batch) { row.saving = false; row.error = message; renderRow(row); }
        }
      }
    } finally {
      saving = false;
      if (root.isConnected) {
        filterRows();
        if (saved) {
          onLoad?.(Array.from(rows.values(), (row) => row.data));
          onChange?.();
        }
        if (reloadAfterSave) { reloadAfterSave = false; void refresh(); }
        if (queued.size || explicitSave) void flush(false);
      }
    }
  }

  async function download(): Promise<void> {
    if (!grid) return;
    if (drafts.size && !(await confirmDialog('Xuất Excel', 'Còn chỉ số chưa lưu. File Excel chỉ chứa dữ liệu đã lưu. Vẫn xuất?', 'Vẫn xuất'))) return;
    const name = grid.periodName.replace(/[\\/:*?"<>|\u0000-\u001f\u007f]/g, '').replace(/[ .]+$/, '').trim();
    try { await api.download(`${path}/export?format=xlsx`, `chi-so-dien-nuoc-${name || periodId}.xlsx`); }
    catch (e) { toast(errText(e), 'err'); }
  }

  async function confirmAll(): Promise<void> {
    if (confirming) return;
    if (drafts.size) { toast('Hãy lưu chỉ số trước khi xác nhận tất cả.', 'err'); return; }
    confirming = true;
    filterRows();
    try {
      const latest = await api.get<Grid>(`${path}/grid`);
      if (!root.isConnected) return;
      let result: Confirmation | undefined;
      if (!await confirmDialog('Xác nhận chỉ số điện nước',
        `Kỳ ${latest.periodName} có ${latest.confirmableCount + latest.flaggedCount} bản ghi chưa xác nhận${latest.flaggedCount ? `, trong đó ${latest.flaggedCount} bản ghi có cảnh báo bất thường (chỉ để bạn xem lại số, không chặn tính tiền)` : ''}. Xác nhận tất cả để tính tiền.`,
        'Xác nhận tất cả', false, async () => {
          if (!root.isConnected || drafts.size) throw new Error('Mở lại kỳ và lưu chỉ số trước khi xác nhận.');
          result = await api.post<Confirmation>(`${path}/readings/confirm-all`);
        }) || !result) return;
      await refresh();
      mount(notice, h('p', null, `Đã xác nhận ${result.confirmedCount} bản ghi.`),
        result.skipped.length ? h('ul', { class: 'meter-grid-warning' },
          result.skipped.map((r) => h('li', null, `${r.roomCode} · ${r.reason}`))) : null);
      onChange?.();
    } catch (e) { notice.textContent = `Lỗi: ${errText(e)}`; }
    finally { confirming = false; filterRows(); }
  }

  async function refresh(): Promise<void> {
    if (saving) { reloadAfterSave = true; return; }
    const sequence = ++reloadSequence;
    try {
      const data = await api.get<Grid>(`${path}/grid`);
      if (!root.isConnected || sequence !== reloadSequence) return;
      if (saving) { reloadAfterSave = true; return; }
      const first = !grid;
      const floorValue = floor.value;
      grid = data;
      rows.clear();
      const levels = [...new Set(data.rows.map((r) => r.floorNumber).filter((n): n is number => n != null))];
      floor.replaceChildren(h('option', { value: '' }, 'Tất cả tầng'),
        ...levels.map((n) => h('option', { value: String(n) }, `Tầng ${n}`)));
      floor.value = levels.some((n) => String(n) === floorValue) ? floorValue : '';
      for (const entry of data.rows) rows.set(entry.roomId, buildRow(entry));
      tbody.replaceChildren(...Array.from(rows.values(), (r) => r.tr));
      if (!toolbar.isConnected) root.replaceChildren(...content);
      filterRows();
      if (data.closed) notice.textContent = 'Kỳ ghi số đã đóng.';
      onLoad?.(data.rows);
      if (first) [...rows.values()].find((r) => !r.data.readingId && editable(r.data))?.controls.electric.focus({ preventScroll: true });
    } catch (e) {
      if (!root.isConnected || sequence !== reloadSequence) return;
      const error = errorState(`Không tải được lưới chỉ số. ${errText(e)}`, () => void refresh());
      if (grid) notice.replaceChildren(error);
      else root.replaceChildren(error);
    }
  }

  const beforeUnload = (event: BeforeUnloadEvent) => {
    if (!drafts.size) return;
    event.preventDefault();
    event.returnValue = '';
  };
  const warnNavigation = (event: MouseEvent) => {
    if (!drafts.size || !(event.target instanceof Element)) return;
    const target = event.target.closest('a[href^="#/"], .month-switch button');
    if (target && !window.confirm(`${pendingMessage} Rời trang?`)) {
      event.preventDefault();
      event.stopPropagation();
    }
  };
  const lifecycle = new MutationObserver(() => {
    if (root.isConnected) return;
    lifecycle.disconnect();
    window.removeEventListener('beforeunload', beforeUnload);
    document.removeEventListener('click', warnNavigation, true);
    window.clearTimeout(timer);
    if (drafts.size) toast(pendingMessage, 'err');
  });
  queueMicrotask(() => {
    if (!root.isConnected) return;
    lifecycle.observe(document.body, { childList: true, subtree: true });
    window.addEventListener('beforeunload', beforeUnload);
    document.addEventListener('click', warnNavigation, true);
    void refresh();
  });
  return { root, refresh, hasPending: () => drafts.size > 0 };
}

export function openMeterGrid(periodId: number, periodName: string, onClose: () => void): void {
  const grid = meterGrid({ periodId, showTitle: false });
  const navigateAway = () => dialog.close();
  const dialog = openDialog(`Nhập chỉ số nhanh · ${periodName}`, { width: 1320, locked: true, onClose: () => {
    window.removeEventListener('hashchange', navigateAway);
    onClose();
  } });
  window.addEventListener('hashchange', navigateAway);
  dialog.body.append(grid.root);
  dialog.foot.append(h('button', { class: 'btn secondary', onclick: async () => {
    if (!grid.hasPending() || await confirmDialog('Còn chỉ số chưa lưu', pendingMessage, 'Đóng lưới')) dialog.close();
  } }, 'Đóng'));
}
