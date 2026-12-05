import { api } from '../lib/api';
import { h } from '../lib/dom';
import { date } from '../lib/format';
import { field, formError } from './kit';

interface Reference { value: number; recordedOn: string | null; source: string }

export function closingMeters(roomId: number, electric: HTMLInputElement, water: HTMLInputElement, prefill = true) {
  const status = h('div', { 'aria-live': 'polite' });
  const meterField = (label: string, control: HTMLInputElement, id: string) => {
    const hint = h('small', { class: 'hint', 'aria-live': 'polite' });
    const warning = h('small', { class: 'hint', 'aria-live': 'polite', style: 'color:var(--danger)' });
    hint.id = id + '-reference';
    warning.id = id + '-warning';
    control.setAttribute('aria-describedby', hint.id + ' ' + warning.id);
    const showReference = (ref: Reference) => {
      if (prefill && !control.value) control.value = String(ref.value);
      const label = ref.source === 'INITIAL' ? 'Số khởi đầu' : ref.source === 'REPLACEMENT' ? 'Số lúc lắp công tơ' : 'Số cuối kỳ trước';
      hint.textContent = label + ': ' + ref.value + (ref.recordedOn ? ' (ngày ' + date(ref.recordedOn) + ')' : '');
      const showWarning = () => {
        warning.textContent = control.value !== '' && control.valueAsNumber < ref.value
          ? 'Số vừa nhập thấp hơn mốc gần nhất. Kiểm tra lại công tơ.' : '';
      };
      control.addEventListener('input', showWarning);
      showWarning();
    };
    return { root: h('div', null, field(label, control), hint, warning), showReference };
  };
  const e = meterField('Chỉ số điện cuối (kWh)', electric, 'closing-electric-' + roomId);
  const w = meterField('Chỉ số nước cuối (m³)', water, 'closing-water-' + roomId);
  const load = async () => {
    status.textContent = 'Đang tải chỉ số gần nhất…';
    try {
      const refs = await api.get<{ electric: Reference; water: Reference }>('/api/chi/checkin-inspections/room-meters?roomId=' + roomId);
      e.showReference(refs.electric);
      w.showReference(refs.water);
      status.replaceChildren();
    } catch {
      status.replaceChildren(formError('Không tải được chỉ số gần nhất.'), h('button', { class: 'btn secondary sm', onclick: load }, 'Thử lại'));
    }
  };
  void load();
  return { status, electric: e.root, water: w.root };
}
