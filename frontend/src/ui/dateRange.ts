import './dateRange.css';
import { h } from '../lib/dom';
import { date, isoDay } from '../lib/format';
import { field, input, select } from './kit';

export type DateGroup = 'DAY' | 'WEEK' | 'MONTH';
export interface DateRange { from: string; to: string }
export const dateGroupLabels: Record<DateGroup, string> = { DAY: 'Ngày', WEEK: 'Tuần', MONTH: 'Tháng' };

const DAY_MS = 86_400_000;
const iso = (d: Date) => d.toISOString().slice(0, 10);
const utcDay = (day: string) => new Date(`${day}T00:00:00Z`);
const monthBounds = (y: number, start: number, end: number): DateRange => ({
  from: iso(new Date(Date.UTC(y, start, 1))),
  to: iso(new Date(Date.UTC(y, end, 0))),
});

export const rangeLabel = (range: DateRange) => `${date(range.from)} – ${date(range.to)}`;
export const rangeParams = (range: DateRange) => new URLSearchParams({ from: range.from, to: range.to });

export function thisMonth(): DateRange {
  const [year, month] = isoDay().split('-').map(Number);
  return monthBounds(year, month - 1, month);
}

export function suggestDateGroup(range: DateRange): DateGroup {
  const days = (+utcDay(range.to) - +utcDay(range.from)) / DAY_MS + 1;
  return days <= 31 ? 'DAY' : days <= 180 ? 'WEEK' : 'MONTH';
}

export function dateRangeError({ from, to }: DateRange): string {
  const valid = (day: string) => /^\d{4}-\d{2}-\d{2}$/.test(day)
    && Number.isFinite(+utcDay(day)) && iso(utcDay(day)) === day;
  if (!valid(from) || !valid(to)) return 'Nhập đủ Từ ngày và Đến ngày hợp lệ.';
  if (from < '0005-01-01' || to >= '9999-12-31') return 'Ngày nằm ngoài giới hạn báo cáo.';
  if (from > to) return 'Từ ngày phải trước hoặc bằng Đến ngày.';
  const limit = utcDay(from);
  const month = limit.getUTCMonth();
  limit.setUTCFullYear(limit.getUTCFullYear() + 3);
  if (limit.getUTCMonth() !== month) limit.setUTCDate(0);
  return +utcDay(to) > +limit ? 'Khoảng thời gian tối đa 3 năm.' : '';
}

function presets(): Array<[string, DateRange]> {
  const today = isoDay();
  const [y, m] = today.split('-').map(Number);
  const q = Math.floor((m - 1) / 3) * 3;
  return [
    ['Hôm nay', { from: today, to: today }],
    ['7 ngày qua', { from: isoDay(-6), to: today }],
    ['30 ngày qua', { from: isoDay(-29), to: today }],
    ['Tháng này', monthBounds(y, m - 1, m)],
    ['Tháng trước', monthBounds(y, m - 2, m - 1)],
    ['Quý này', monthBounds(y, q, q + 3)],
    ['Năm nay', monthBounds(y, 0, 12)],
    ['Năm trước', monthBounds(y - 1, 0, 12)],
  ];
}

export function dateRangePicker(
  initial: DateRange,
  onApply: (range: DateRange, group: DateGroup) => void,
  groupBy?: DateGroup,
): HTMLElement {
  const id = groupBy ? 'report-range-error' : 'expense-range-error';
  const from = input({ type: 'date', value: initial.from, 'aria-describedby': id, required: true });
  const to = input({ type: 'date', value: initial.to, 'aria-describedby': id, required: true });
  const grouping = select(Object.entries(dateGroupLabels), groupBy);
  const err = h('div', { id, role: 'alert', class: 'date-range-error' });
  const buttons = presets().map(([label, range]) => ({ range, button: h('button', {
    type: 'button', class: 'btn secondary sm', onclick: () => {
      from.value = range.from;
      to.value = range.to;
      suggest();
      apply();
    },
  }, label) }));
  const read = () => ({ from: from.value, to: to.value });
  const highlight = (range: DateRange) => {
    for (const preset of buttons) {
      const active = preset.range.from === range.from && preset.range.to === range.to;
      preset.button.setAttribute('aria-pressed', String(active));
    }
  };
  const showError = (message: string) => {
    err.textContent = message;
    from.setAttribute('aria-invalid', String(!!message));
    to.setAttribute('aria-invalid', String(!!message));
  };
  const suggest = () => {
    const range = read();
    if (!dateRangeError(range)) grouping.value = suggestDateGroup(range);
    highlight(range);
    showError('');
  };
  const apply = () => {
    const range = read();
    const message = dateRangeError(range);
    showError(message);
    if (!message) onApply(range, grouping.value as DateGroup);
  };
  from.addEventListener('change', suggest);
  to.addEventListener('change', suggest);
  highlight(initial);
  return h('form', { class: 'date-range panel-body', novalidate: true, onsubmit: (e: SubmitEvent) => {
    e.preventDefault();
    apply();
  } }, h('div', { class: 'date-range-presets', role: 'group', 'aria-label': 'Khoảng thời gian nhanh' },
    buttons.map(({ button }) => button)),
  h('div', { class: 'date-range-fields' }, field('Từ ngày', from), field('Đến ngày', to),
    groupBy ? field('Nhóm theo', grouping) : null, h('button', { type: 'submit', class: 'btn' }, 'Áp dụng')),
  err);
}
