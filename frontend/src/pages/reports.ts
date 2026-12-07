import './reports.css';
import { h } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, errText, PROPERTY_ID } from '../lib/api';
import { date, money, vnd2 } from '../lib/format';
import { current } from '../lib/router';
import type { RevenueReport } from '../data/types';
import { dateGroupLabels, dateRangeError, dateRangePicker, rangeLabel, rangeParams, suggestDateGroup, thisMonth } from '../ui/dateRange';
import type { DateGroup, DateRange } from '../ui/dateRange';
import { emptyState, errorState, pageHead, panel, skeletonRows, table, toast } from '../ui/kit';
import { pager } from '../ui/pager';

type Period = RevenueReport['periods'][number];
type ExpenseGroup = RevenueReport['expenseBreakdown'][number];
type Figure = { label: string; value: number; note: string | HTMLElement; detail?: HTMLElement };
const reportApi = '/api/reports/revenue';
const NS = 'http://www.w3.org/2000/svg';
const el = (tag: string, attrs: Record<string, string | number>, text?: string): SVGElement => {
  const node = document.createElementNS(NS, tag);
  for (const [key, value] of Object.entries(attrs)) node.setAttribute(key, String(value));
  if (text !== undefined) node.textContent = text;
  return node;
};

function chartPeriods(periods: Period[]): Period[] {
  const block = Math.ceil(periods.length / 30);
  if (block <= 1) return periods;
  const grouped: Period[] = [];
  for (let i = 0; i < periods.length; i += block) {
    const slice = periods.slice(i, i + block);
    const from = slice[0].from;
    const to = slice[slice.length - 1].to;
    grouped.push({
      from, to, label: rangeLabel({ from, to }),
      revenue: slice.reduce((sum, p) => sum + p.revenue, 0),
      expense: slice.reduce((sum, p) => sum + p.expense, 0),
      profit: slice.reduce((sum, p) => sum + p.profit, 0),
      landlordExpense: slice.reduce((sum, p) => sum + p.landlordExpense, 0),
      repairAdvanced: slice.reduce((sum, p) => sum + p.repairAdvanced, 0),
    });
  }
  return grouped;
}

function chart(r: RevenueReport, periods: Period[]): SVGElement {
  const W = 920, H = 300, L = 64, B = 34, T = 16, R = 8;
  const values = periods.flatMap((p) => [p.revenue, p.expense]);
  const min = Math.min(0, ...values), max = Math.max(1, ...values);
  const step = niceStep((max - min) / 4);
  const bottom = Math.floor(min / step) * step, top = Math.ceil(max / step) * step;
  const svg = el('svg', { viewBox: `0 0 ${W} ${H}`, class: 'chart', role: 'img',
    'aria-label': `Biểu đồ doanh thu và tổng chi, ${rangeLabel(r)}` });
  const y = (value: number) => T + (H - T - B) * (top - value) / (top - bottom);
  for (let value = bottom; value <= top; value += step) {
    svg.appendChild(el('line', { x1: L, x2: W - R, y1: y(value), y2: y(value), class: 'grid' }));
    svg.appendChild(el('text', { x: L - 8, y: y(value) + 4, 'text-anchor': 'end' },
      Math.abs(value) >= 1e6 ? `${value / 1e6} tr` : money(value)));
  }
  const slot = (W - L - R) / periods.length;
  const labelEvery = Math.ceil(periods.length / 10);
  periods.forEach((p, i) => {
    const bw = Math.min(slot * 0.34, 42);
    const center = L + slot * (i + 0.5);
    const bar = (value: number, x: number, kind: string, label: string) => {
      const rect = el('rect', { style: `--i:${Math.min(i, 8)}`, x, y: Math.min(y(value), y(0)),
        width: bw, height: Math.abs(y(0) - y(value)), rx: 3, class: kind });
      rect.appendChild(el('title', {}, `${p.label} · ${label} ${vnd2(value)}`));
      return rect;
    };
    svg.append(bar(p.revenue, center - bw - 1.5, 'bar-rev', 'Doanh thu'),
      bar(p.expense, center + 1.5, 'bar-exp', 'Tổng chi'));
    if (i % labelEvery === 0) {
      const label = r.groupBy === 'MONTH' ? `${p.from.slice(5, 7)}/${p.from.slice(2, 4)}` : date(p.from).slice(0, 5);
      svg.append(el('text', { x: center, y: H - 12, 'text-anchor': 'middle' }, label));
    }
  });
  return svg;
}

function niceStep(raw: number): number {
  const p = Math.pow(10, Math.floor(Math.log10(Math.max(raw, 1))));
  const f = raw / p;
  return (f <= 1 ? 1 : f <= 2 ? 2 : f <= 5 ? 5 : 10) * p;
}

function comparison(percent: number | null, amount: number): string {
  const previous = `Kỳ trước ${vnd2(amount)}`;
  if (percent == null) return previous;
  if (percent === 0) return `Không đổi · ${previous}`;
  return `${percent > 0 ? '↑ Tăng' : '↓ Giảm'} ${Math.abs(percent).toLocaleString('vi-VN')}% · ${previous}`;
}

function comparisonNote(percent: number | null, amount: number): HTMLElement {
  const direction = percent == null || percent === 0 ? '' : percent > 0 ? 'report-increase' : 'report-decrease';
  return h('span', { class: direction }, comparison(percent, amount));
}

function figures(items: Figure[]): HTMLElement {
  return h('div', { class: 'figures report-figures' }, items.map(({ label, value, note, detail }) =>
    h('div', { class: `figure ${value < 0 ? 'alert' : ''}` }, h('span', { class: 'label' }, label),
      h('span', { class: 'value' }, money(value), h('small', null, '₫')),
      h('span', { class: 'note' }, note), detail)));
}

const bearers: Record<ExpenseGroup['borneBy'], string> = {
  LANDLORD: 'Nhà trọ chịu',
  SHARED: 'Nhà trọ chi, phân bổ cho các phòng',
  TENANT_ADVANCE: 'Khách chịu – nhà trọ ứng trước',
};

function breakdown(r: RevenueReport): HTMLElement {
  const groups = [...r.expenseBreakdown].sort((a, b) => b.amount - a.amount || a.label.localeCompare(b.label, 'vi'));
  const max = Math.max(1, ...groups.map((g) => g.amount));
  return panel('Ai chịu khoản chi?', h('div', { class: 'panel-body report-breakdown' },
    groups.length ? h('ul', { class: 'report-groups', 'aria-label': 'Phân bổ theo nhóm chi' }, groups.map((g) =>
      h('li', null,
        h('div', { class: 'report-group-title' }, h('b', null, g.label), h('span', null, vnd2(g.amount))),
        h('span', { class: 'muted' }, `${bearers[g.borneBy]} · ${g.count} khoản`),
        h('div', { class: 'report-group-track', 'aria-hidden': 'true' },
          h('span', { class: g.borneBy === 'TENANT_ADVANCE' ? 'advance' : '', style: `width:${Math.max(0, g.amount / max * 100)}%` })),
        h('span', { class: 'muted' }, g.description)))) : h('p', { class: 'muted' }, 'Chưa có khoản chi trong khoảng này.')));
}

function detailTable(r: RevenueReport): HTMLElement {
  const holder = h('div');
  const { totals: t, repairAdvance: a } = r;
  const num = (v: number) => h('td', { class: 'num' }, money(v));
  const paint = (page: number, size: number) => {
    holder.replaceChildren(table<Period>([
      { key: 'period', label: 'Kỳ', render: (p) => p.label },
      { key: 'revenue', label: 'Doanh thu (₫)', num: true, render: (p) => money(p.revenue) },
      { key: 'landlord', label: 'Chi nhà trọ chịu (₫)', num: true, render: (p) => money(p.landlordExpense) },
      { key: 'advance', label: 'Ứng sửa chữa (₫)', num: true, render: (p) => money(p.repairAdvanced) },
      { key: 'expense', label: 'Tổng chi (₫)', num: true, render: (p) => money(p.expense) },
      { key: 'profit', label: 'Lợi nhuận (₫)', num: true, render: (p) => money(p.profit) },
    ], r.periods.slice(page * size, (page + 1) * size), {
      footer: [h('td', null, 'Tổng cả khoảng'), num(t.revenue), num(t.landlordExpense), num(a.advanced), num(t.expense), num(t.profit)],
    }));
    if (r.periods.length > 20) holder.append(pager({ page, size, totalElements: r.periods.length, onChange: paint }));
  };
  paint(0, 20);
  return holder;
}

function mainReport(r: RevenueReport): HTMLElement[] {
  const { totals: t, comparison: c, repairAdvance: a, customerAdjustments: adj } = r;
  const periods = chartPeriods(r.periods);
  const hasData = r.periods.some((p) => p.revenue !== 0 || p.expense !== 0) || r.expenseBreakdown.length > 0;
  const hasAdjustments = !!(adj.refunded || adj.unusedRentCredit || adj.discounts);
  return [
    figures([
      { label: 'Doanh thu', value: t.revenue, note: comparisonNote(c.revenueChangePercent, c.totals.revenue) },
      { label: 'Chi phí nhà trọ chịu', value: t.landlordExpense, note: comparisonNote(c.landlordExpenseChangePercent, c.totals.landlordExpense) },
      { label: 'Sửa chữa ứng trước, thu lại từ khách', value: a.advanced, note: `Chưa thu hồi ${vnd2(t.advanceNotRecovered)}`,
        detail: h('dl', { class: 'report-advance' },
          h('div', null, h('dt', null, 'Đã thu hồi'), h('dd', null, vnd2(a.recovered))),
          h('div', null, h('dt', null, 'Còn chờ thu trên hóa đơn'), h('dd', null, vnd2(a.pending))),
          h('div', null, h('dt', null, 'Chưa có hóa đơn hiệu lực'), h('dd', null, vnd2(a.unbilled)))) },
      { label: 'Lợi nhuận', value: t.profit, note: comparisonNote(c.profitChangePercent, c.totals.profit) },
    ]),
    h('div', { class: 'report-notes muted' },
      h('p', null, `So sánh với kỳ liền trước cùng số ngày (${rangeLabel(c)}). Tổng chi kỳ này ${vnd2(t.expense)}. ${comparison(c.expenseChangePercent, c.totals.expense)}.`),
      h('p', null, 'Doanh thu gồm tiền đã thu từ khách theo ngày thu, kể cả thanh toán một phần và tiền cấn trừ vào hóa đơn.'),
      h('p', null, 'Số đã thu hồi và còn chờ thu phản ánh tình trạng hiện tại của sửa chữa hoàn tất trong khoảng đã chọn.'),
      h('p', null, 'Lợi nhuận = Doanh thu − Chi phí nhà trọ chịu − Toàn bộ tiền ứng sửa chữa, vì tiền thu hồi đã nằm trong doanh thu ngày thu.')),
    hasData ? panel('Doanh thu và tổng chi theo kỳ', h('div', { class: 'panel-body' },
      h('div', { class: 'legend report-legend' },
        h('span', null, h('i', { style: 'background:var(--primary)' }), 'Doanh thu'),
        h('span', null, h('i', { class: 'report-expense-swatch' }), 'Tổng chi')),
      periods.length < r.periods.length ? h('p', { class: 'muted' }, 'Biểu đồ gộp các kỳ liền nhau. Bảng giữ từng kỳ đã chọn.') : null,
      h('div', { class: 'report-chart-scroll', role: 'region', 'aria-label': 'Vùng cuộn biểu đồ', tabindex: 0 }, chart(r, periods)))) :
      panel(null, emptyState(`Chưa có thu hoặc chi từ ${rangeLabel(r)}`, 'Chọn khoảng khác để xem các khoản đã phát sinh.')),
    breakdown(r),
    ...(hasAdjustments ? [panel('Hoàn/giảm cho khách', h('div', { class: 'panel-body' },
      h('p', null, `Đã hoàn theo phiếu ${vnd2(adj.refunded)} · Tiền phòng chưa ở trong quyết toán ${vnd2(adj.unusedRentCredit)} · Giảm trừ trên hóa đơn ${vnd2(adj.discounts)}`),
      h('p', { class: 'muted' }, 'Tiền phòng chưa ở có thể đã nằm trong số tiền hoàn theo phiếu. Các khoản này được theo dõi riêng.')))] : []),
    panel(`Chi tiết theo ${dateGroupLabels[r.groupBy].toLowerCase()}`, detailTable(r), { flush: true }),
  ];
}

interface DailyReport {
  summary: { successfulAmount: number; successfulTransactions: number };
  rows: Array<{ paymentDate: string; receiverName: string; paymentMethod: string; totalAmount: number }>;
}
interface CheckoutReport {
  totals: { totalRefunded: number; pendingCount: number };
  rows: Array<{ roomCode: string; checkoutDate: string; actualRefund: number }>;
}
interface MaintenanceReport {
  total: number; totalCost: number;
  byCategory: Array<{ categoryName: string; count: number; totalCost: number }>;
}

function preview(summary: string, headers: string[], rows: Array<Array<string | number>>): HTMLElement {
  const limit = 20;
  return h('div', { class: 'panel-body' }, h('p', null, summary), rows.length ? h('details', null,
    h('summary', null, 'Xem chi tiết'),
    rows.length > limit ? h('p', { class: 'muted' }, `Hiển thị ${limit} dòng đầu. Tải Excel để xem tất cả.`) : null,
    table(headers.map((label, i) => ({ key: String(i), label, render: (r: Array<string | number>) => r[i] })), rows.slice(0, limit))) : null);
}

function download(path: string, params: URLSearchParams, name: string, format: 'xlsx' | 'pdf'): void {
  const query = new URLSearchParams(params);
  query.set('format', format);
  void api.download(`${path}/export?${query}`, `${name}.${format}`).catch((e) => toast(errText(e), 'err'));
}

function exportButton(format: 'xlsx' | 'pdf', action: () => void): HTMLButtonElement {
  return h('button', { class: 'btn secondary sm', onclick: action }, icon('download', 14), format === 'xlsx' ? 'Excel' : 'PDF');
}

export async function reportsPage(view: HTMLElement): Promise<void> {
  const { query } = current();
  const linkedRange = { from: query.get('from') ?? '', to: query.get('to') ?? '' };
  let range = dateRangeError(linkedRange) ? thisMonth() : linkedRange;
  const linkedGroup = query.get('by')?.toUpperCase();
  let group: DateGroup = linkedGroup === 'DAY' || linkedGroup === 'WEEK' || linkedGroup === 'MONTH'
    ? linkedGroup : suggestDateGroup(range);
  let generation = 0;
  const result = h('div', { class: 'stack', 'aria-label': 'Kết quả doanh thu và chi phí' });
  const extra = h('div', { class: 'stack' });
  const params = (dates: DateRange, by: DateGroup) => {
    const p = rangeParams(dates);
    p.set('propertyId', String(PROPERTY_ID));
    p.set('groupBy', by);
    return p;
  };
  const fileRange = (dates: DateRange) => `${dates.from}_${dates.to}`;
  const exportMain = (format: 'xlsx' | 'pdf') =>
    download(reportApi, params(range, group), `doanh-thu-${fileRange(range)}`, format);
  const extras = <T,>(title: string, path: string, filename: string, pdf: boolean, dates: DateRange,
    isCurrent: () => boolean, show: (value: T) => HTMLElement) => {
    const child = h('div');
    const p = rangeParams(dates);
    const load = async () => {
      child.replaceChildren(skeletonRows(2));
      try {
        const data = await api.get<T>(`${path}?${p}`);
        if (isCurrent()) child.replaceChildren(show(data));
      } catch (e) {
        if (isCurrent()) child.replaceChildren(errorState(errText(e), () => void load()));
      }
    };
    void load();
    const exportFile = (format: 'xlsx' | 'pdf') => download(path, p, `${filename}-${fileRange(dates)}`, format);
    return panel(title, child, { sub: rangeLabel(dates), actions: [
      exportButton('xlsx', () => exportFile('xlsx')), ...(pdf ? [exportButton('pdf', () => exportFile('pdf'))] : []),
    ] });
  };
  const load = async () => {
    const request = ++generation;
    const dates = range;
    const isCurrent = () => request === generation && result.isConnected;
    result.replaceChildren(panel(null, skeletonRows()));
    extra.replaceChildren(
      extras<DailyReport>('Thu tiền theo ngày', '/api/payment-reports/daily', 'bao-cao-thu-tien', false, dates,
        isCurrent, (data) => preview(`${data.summary.successfulTransactions} giao dịch thành công · ${vnd2(data.summary.successfulAmount)}`,
          ['Ngày thu', 'Người thu', 'Số tiền'], data.rows.map((r) => [date(r.paymentDate), r.receiverName, vnd2(r.totalAmount)]))),
      extras<CheckoutReport>('Hoàn cọc và quyết toán trả phòng', '/api/checkout-reports', 'hoan-coc', true, dates,
        isCurrent, (data) => preview(`Đã hoàn ${vnd2(data.totals.totalRefunded)} · ${data.totals.pendingCount} phiếu chờ hoàn`,
          ['Phòng', 'Ngày trả', 'Số tiền hoàn'], data.rows.map((r) => [r.roomCode, date(r.checkoutDate), vnd2(r.actualRefund)]))),
      extras<MaintenanceReport>('Sự cố và bảo trì', '/api/maintenance-requests/statistics', 'thong-ke-su-co', true, dates,
        isCurrent, (data) => preview(`${data.total} sự cố tiếp nhận · Chi sửa chữa ${vnd2(data.totalCost)}`,
          ['Nhóm sự cố', 'Số yêu cầu', 'Chi sửa chữa'], data.byCategory.map((r) => [r.categoryName, r.count, vnd2(r.totalCost)]))),
    );
    try {
      const data = await api.get<RevenueReport>(`${reportApi}?${params(dates, group)}`);
      if (isCurrent()) result.replaceChildren(...mainReport(data));
    } catch (e) {
      if (isCurrent()) result.replaceChildren(panel(null, errorState(errText(e), () => void load())));
    }
  };
  const saveRange = (dates: DateRange, by: DateGroup) => {
    const p = rangeParams(dates);
    p.set('by', by.toLowerCase());
    history.replaceState(history.state, '', `#/reports?${p}`);
  };
  const apply = (dates: DateRange, by: DateGroup) => {
    range = dates;
    group = by;
    saveRange(range, group);
    void load();
  };
  view.replaceChildren(pageHead('Doanh thu và chi phí', 'Theo dõi tiền thu, tiền chi và lợi nhuận trong khoảng ngày đã chọn.', [
    exportButton('xlsx', () => exportMain('xlsx')), exportButton('pdf', () => exportMain('pdf')),
  ]), h('div', { class: 'stack report-range' }, panel('Khoảng thời gian', dateRangePicker(range, apply, group)), result, extra));
  saveRange(range, group);
  await load();
}
