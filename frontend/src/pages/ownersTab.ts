import { h, busy } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, errText, loadSession } from '../lib/api';
import type { Staff } from '../data/types';
import { confirmDialog, emptyState, field, formError, input, openDialog, statusBadge, table, toast } from '../ui/kit';

/** Cài đặt > Chủ trọ > Đồng chủ trọ: người có quyền LANDLORD đầy đủ. Chỉ chủ trọ thấy (OWNER_ONLY ở settings.ts). */
export async function ownersTab(reload: () => void): Promise<HTMLElement> {
  const list = await api.get<Staff[]>('/api/owners');
  const me = loadSession()?.userId;
  return h('div', null,
    h('div', { class: 'toolbar' }, h('p', { class: 'grow muted' }, 'Đồng chủ trọ có quyền như bạn: xem mọi dữ liệu, quản lý nhân sự, sao lưu và phục hồi. Chỉ thêm người bạn tin tưởng.'),
      h('button', { class: 'btn', onclick: () => add(reload) }, icon('plus', 16), 'Thêm đồng chủ trọ')),
    table<Staff>([
      { key: 'n', label: 'Họ tên', render: (s) => h('span', { class: 'cell-main' }, s.fullName, s.userId === me ? ' (bạn)' : '') },
      { key: 'c', label: 'Liên hệ', render: (s) => h('span', null, s.email ?? '–', h('span', { class: 'sub' }, s.phoneNumber ?? '')) },
      { key: 's', label: 'Trạng thái', render: (s) => statusBadge(s.status) },
      { key: 'a', label: '', render: (s) => s.userId === me ? '' : h('button', { class: `btn sm ${s.status === 'ACTIVE' ? 'danger' : 'secondary'}`, onclick: () => toggle(s, reload) },
        icon('lock', 14), s.status === 'ACTIVE' ? 'Khóa' : 'Mở khóa') },
    ], list, { empty: emptyState('Chưa có chủ trọ nào', 'Thêm người để cùng quản lý khu trọ.') }),
  );
}

function add(done: () => void): void {
  const d = openDialog('Thêm đồng chủ trọ');
  const err = h('div');
  const name = input({ placeholder: 'Họ và tên' });
  const email = input({ type: 'email', placeholder: 'ten@example.com' });
  const phone = input({ type: 'tel', placeholder: '09xx xxx xxx' });
  d.body.append(err, field('Họ tên', name), field('Email', email), field('Số điện thoại', phone));
  const ok = h('button', { class: 'btn' }, 'Tạo tài khoản');
  d.foot.append(h('button', { class: 'btn secondary', onclick: d.close }, 'Hủy'), ok);
  ok.addEventListener('click', () => busy(ok, async () => {
    try {
      const r = await api.post<{ staff: Staff; temporaryPassword: string }>('/api/owners', { fullName: name.value.trim(), email: email.value.trim() || null, phoneNumber: phone.value.trim() || null });
      d.body.replaceChildren(h('p', null, `Đã tạo tài khoản cho ${r.staff.fullName}. Gửi mật khẩu tạm này cho người đó, hệ thống không hiện lại.`),
        h('div', { class: 'qr-box' }, h('span', { class: 'plate lg', style: 'font-size:22px;letter-spacing:0.08em' }, r.temporaryPassword)));
      d.foot.replaceChildren(h('button', { class: 'btn', onclick: () => { d.close(); done(); } }, 'Xong'));
    } catch (e) { err.replaceChildren(formError(errText(e))); }
  }));
}

async function toggle(s: Staff, done: () => void): Promise<void> {
  const lock = s.status === 'ACTIVE';
  const action = lock ? 'Khóa chủ trọ' : 'Mở khóa chủ trọ';
  if (!await confirmDialog(action,
    `${s.fullName} (${s.email ?? s.phoneNumber ?? '#' + s.userId}) ${lock ? 'sẽ mất quyền đăng nhập ngay.' : 'sẽ đăng nhập được trở lại.'}`,
    lock ? 'Khóa' : 'Mở khóa', lock, () => api.patch(`/api/owners/${s.userId}/status`, { status: lock ? 'LOCKED' : 'ACTIVE' }))) return;
  toast(lock ? 'Đã khóa' : 'Đã mở khóa'); done();
}
