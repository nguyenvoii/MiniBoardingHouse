import { h } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, errText, PROPERTY_ID } from '../lib/api';
import { date } from '../lib/format';

/** Người đã vào ở nhưng hợp đồng chưa hiệu lực nên chưa được tính tiền (từ /api/occupancy/people). */
export interface LivingPerson { fullName: string; roomCode: string; roomId: number; since: string; contractId: number | null; livingNoBilling: boolean; kind: string }

export async function loadLivingNoBilling(): Promise<LivingPerson[]> {
  const rows = await api.get<LivingPerson[]>(`/api/occupancy/people?propertyId=${PROPERTY_ID}`);
  return rows.filter((p) => p.kind === 'HOLDER' && p.livingNoBilling && p.contractId != null);
}

interface Step { label: string; done: boolean }

/** Việc còn thiếu để nhận phòng xong, đọc từ các API đang dùng ở màn Nhận khách. */
export async function loadChecklist(contractId: number, roomId: number): Promise<Step[]> {
  const { contract } = await api.get<{ contract: { status: string; tenantId: number; depositAmount: number } }>(`/api/contracts/${contractId}`);
  const [dep, ins, acct] = await Promise.allSettled([
    api.get<{ remaining: number; paidInFull?: boolean }>(`/api/contracts/${contractId}/deposit`),
    api.get<Array<{ contractId: number | null }>>(`/api/chi/checkin-inspections?roomId=${roomId}`),
    api.get<{ exists: boolean }>(`/api/tenants/${contract.tenantId}/account`),
  ]);
  const depositOk = contract.depositAmount <= 0 || (dep.status === 'fulfilled' && (dep.value.paidInFull ?? dep.value.remaining <= 0));
  return [
    { label: 'Ký hợp đồng', done: contract.status === 'ACTIVE' || contract.status === 'EXPIRING_SOON' || contract.status === 'EXPIRED' },
    { label: 'Thu tiền cọc', done: depositOk },
    { label: 'Lập biên bản bàn giao', done: ins.status === 'fulfilled' && ins.value.some((x) => x.contractId === contractId) },
    { label: 'Cấp tài khoản người thuê', done: acct.status === 'fulfilled' && acct.value.exists },
  ];
}

/** Khung "Đang ở, chưa tính tiền" kèm việc còn thiếu và nút mở đúng bước nhận phòng. */
export function livingNoBillingPanel(person: LivingPerson, onNavigate?: () => void): HTMLElement {
  const list = h('ul', { class: 'stack', style: 'gap:4px;margin:8px 0' }, h('li', { class: 'muted' }, 'Đang kiểm tra việc còn thiếu…'));
  const box = h('section', { class: 'form-error', style: 'display:block;border-color:var(--warn, #b7791f)', 'aria-label': 'Đang ở, chưa tính tiền' },
    h('strong', null, `Đang ở, chưa tính tiền · ${person.fullName} từ ${date(person.since)}`),
    h('p', { class: 'muted', style: 'margin:4px 0' }, 'Hợp đồng chưa hiệu lực nên hệ thống chưa tính tiền phòng cho người này. Hoàn tất các việc dưới đây để tính tiền đúng từ ngày vào ở.'),
    list,
    h('a', { class: 'btn', href: `#/checkin?contract=${person.contractId}`, onclick: () => onNavigate?.() }, 'Hoàn tất nhận phòng', icon('right', 16)));
  void loadChecklist(person.contractId as number, person.roomId).then((steps) => {
    list.replaceChildren(...steps.map((s) => h('li', null, s.done ? '✓ ' : '○ ', h('span', { class: s.done ? 'muted' : '' }, s.label))));
  }).catch((e) => list.replaceChildren(h('li', { class: 'muted' }, `Chưa đọc được việc còn thiếu. ${errText(e)}`)));
  return box;
}
