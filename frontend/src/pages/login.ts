import { busy, h } from '../lib/dom';
import { icon } from '../lib/icons';
import { api, clearMustChangePassword, errText, login, loginWithQr, logout, viaQrSession } from '../lib/api';
import { field, formError, input, openDialog, toast } from '../ui/kit';
import { logo } from '../ui/shell';

type Audience = 'staff' | 'tenant';

export function buildLoginForm({ onDone }: { onDone: () => void }): {
  form: HTMLFormElement;
  setAudience(a: Audience): void;
  focus(): void;
} {
  const id = input({ type: 'text', name: 'identifier', autocomplete: 'username', placeholder: 'email hoặc số điện thoại', required: true });
  const pw = input({ type: 'password', name: 'password', autocomplete: 'current-password', placeholder: '••••••••', required: true });
  const identifierField = field('Email hoặc số điện thoại', id, 'Dùng tài khoản đã đăng ký với khu trọ.');
  const identifierLabel = identifierField.querySelector('label')!;
  const identifierHint = identifierField.querySelector<HTMLElement>('.hint')!;
  identifierHint.id = `${id.id}-hint`;
  id.setAttribute('aria-describedby', identifierHint.id);
  const err = h('div', { class: 'login-feedback' });
  const btn = h('button', { class: 'btn lg block', type: 'submit' }, 'Đăng nhập', icon('arrowRight', 18));
  const form = h('form', { class: 'login-form', novalidate: true },
    err,
    identifierField,
    field('Mật khẩu', pw),
    btn,
    h('button', { type: 'button', class: 'link-btn', onclick: () => forgot() }, 'Quên mật khẩu?'),
  );

  function setAudience(a: Audience): void {
    const tenant = a === 'tenant';
    // Backend nhận email hoặc SĐT cho mọi tài khoản: chỉ đổi ví dụ, giữ bàn phím chữ để gõ được cả hai.
    identifierLabel.textContent = 'Email hoặc số điện thoại';
    identifierHint.textContent = tenant
      ? 'Thường là số điện thoại bạn đã đăng ký với chủ trọ. Mật khẩu tạm do chủ trọ cấp khi bạn ký hợp đồng; lần đầu bạn sẽ được yêu cầu đổi.'
      : 'Dùng email hoặc số điện thoại của tài khoản do chủ trọ cấp.';
    id.placeholder = tenant ? 'Ví dụ: 0901234567' : 'Ví dụ: ten@email.com';
    id.autocomplete = 'username'; // trình quản lý mật khẩu dựa vào username để lưu và điền
    id.inputMode = 'text';
  }

  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    if (btn.disabled) return;
    err.replaceChildren();
    id.removeAttribute('aria-invalid');
    pw.removeAttribute('aria-invalid');
    if (!id.value.trim() || !pw.value) {
      (id.value.trim() ? pw : id).setAttribute('aria-invalid', 'true');
      err.appendChild(formError('Nhập đủ email hoặc số điện thoại và mật khẩu.'));
      return;
    }
    btn.classList.add('loading');
    btn.setAttribute('disabled', '');
    btn.setAttribute('aria-busy', 'true');
    try {
      await login(id.value.trim(), pw.value);
      pw.value = '';
      onDone();
    } catch (ex) {
      err.appendChild(formError(errText(ex)));
      pw.value = '';
      pw.focus();
    } finally {
      btn.classList.remove('loading');
      btn.removeAttribute('disabled');
      btn.removeAttribute('aria-busy');
    }
  });

  function forgot(): void {
    // Hai bước: 1) gửi và nhập mã, mã đúng mới sang 2) đặt mật khẩu mới.
    const dialog = openDialog('Đặt lại mật khẩu');
    dialog.body.classList.add('login-recovery');
    const identifier = input({ value: id.value.trim(), autocomplete: 'username', required: true });
    const code = input({ autocomplete: 'one-time-code', inputmode: 'numeric', required: true });
    const message = h('div', { role: 'status' });
    const cancel = h('button', { class: 'btn secondary', onclick: dialog.close }, 'Hủy');
    let verified = '';

    function stepCode(): void {
      const send = h('button', { class: 'btn secondary' }, 'Gửi mã xác nhận');
      const next = h('button', { class: 'btn' }, 'Tiếp tục');
      message.replaceChildren();
      dialog.body.replaceChildren(message, field('Email hoặc số điện thoại', identifier, 'Mã gửi qua email của tài khoản; nếu không thấy, hãy kiểm tra mục Spam (thư rác). Nhận mã qua SMS: không khả dụng.'), send,
        field('Mã xác nhận', code, 'Nhập mã vừa nhận. Mã chỉ có hiệu lực vài phút, nhập sai tối đa 5 lần.'));
      dialog.foot.replaceChildren(cancel, next);
      send.addEventListener('click', () => busy(send, async () => {
        if (!identifier.value.trim()) {
          message.replaceChildren(formError('Nhập email hoặc số điện thoại.'));
          return;
        }
        try {
          await api.post('/api/auth/forgot-password', { identifier: identifier.value.trim() });
          message.textContent = 'Nếu tài khoản tồn tại, mã xác nhận đã được gửi qua email của tài khoản. Chưa thấy thư sau vài phút? Hãy kiểm tra mục Spam (thư rác) hoặc Quảng cáo trong hộp thư.';
          code.focus();
        } catch (e) { message.replaceChildren(formError(errText(e))); }
      }));
      next.addEventListener('click', () => busy(next, async () => {
        if (!identifier.value.trim() || !code.value.trim()) {
          message.replaceChildren(formError('Nhập tài khoản và mã xác nhận.'));
          return;
        }
        try {
          await api.post('/api/auth/verify-reset-code', { identifier: identifier.value.trim(), code: code.value.trim() });
          verified = code.value.trim();
          stepPassword();
        } catch (e) { message.replaceChildren(formError(errText(e))); }
      }));
    }

    function stepPassword(): void {
      const password = input({ type: 'password', autocomplete: 'new-password', required: true });
      const confirmation = input({ type: 'password', autocomplete: 'new-password', required: true });
      const save = h('button', { class: 'btn' }, 'Đặt lại mật khẩu');
      message.replaceChildren(h('p', { class: 'muted' }, 'Mã đúng. Đặt mật khẩu mới cho tài khoản của bạn.'));
      dialog.body.replaceChildren(message, field('Mật khẩu mới', password, 'Từ 8 ký tự, có cả chữ và số'),
        field('Nhập lại mật khẩu mới', confirmation));
      dialog.foot.replaceChildren(cancel, save);
      password.focus();
      save.addEventListener('click', () => busy(save, async () => {
        if (!password.value || password.value !== confirmation.value) {
          message.replaceChildren(formError('Nhập hai mật khẩu mới giống nhau.'));
          return;
        }
        try {
          await api.post('/api/auth/reset-password', { identifier: identifier.value.trim(), code: verified, newPassword: password.value });
          id.value = identifier.value.trim();
          pw.value = '';
          dialog.close();
          toast('Đã đặt lại mật khẩu. Hãy đăng nhập bằng mật khẩu mới.');
        } catch (e) { message.replaceChildren(formError(errText(e))); }
      }));
    }

    stepCode();
  }

  // Khách quét QR lúc được cấp tài khoản: link có ?qr=<mã>, đăng nhập luôn không cần gõ mật khẩu tạm
  const qr = new URLSearchParams(location.search).get('qr');
  if (qr) {
    history.replaceState(null, '', location.pathname + location.hash); // bỏ mã khỏi thanh địa chỉ và lịch sử
    err.replaceChildren(h('p', { class: 'muted', role: 'status' }, 'Đang đăng nhập bằng mã QR…'));
    loginWithQr(qr).then(onDone, (ex) => { err.replaceChildren(formError(errText(ex))); });
  }

  return { form, setAudience, focus: () => id.focus() };
}

export function renderLogin(root: HTMLElement, onDone: () => void): void {
  const { form, focus } = buildLoginForm({ onDone });
  root.replaceChildren(h('main', { class: 'login' },
    h('div', { class: 'login-main' },
      h('a', { class: 'home-wordmark', href: '/' }, logo(), 'Stayly'),
      h('h1', null, 'Đăng nhập'),
      form,
    ),
  ));
  focus();
}

let forceOpen = false;
/** Tài khoản đang dùng mật khẩu tạm: hộp thoại không đóng được cho tới khi đổi mật khẩu (hoặc đăng xuất). */
export function forcePasswordChange(): void {
  if (forceOpen) return;
  forceOpen = true;
  const qr = viaQrSession(); // vào bằng mã QR: chưa biết mật khẩu tạm, đặt thẳng mật khẩu mới
  const d = openDialog(qr ? 'Đặt mật khẩu mới' : 'Đổi mật khẩu trước khi làm việc', {
    locked: true,
    onClose: () => { forceOpen = false; },
  });
  const err = h('div');
  const cur = input({ type: 'password', autocomplete: 'current-password' });
  const nw = input({ type: 'password', autocomplete: 'new-password' });
  const again = input({ type: 'password', autocomplete: 'new-password' });
  d.body.append(err, h('p', null, qr ? 'Bạn vừa vào bằng mã QR. Hãy đặt mật khẩu của riêng bạn để đăng nhập những lần sau.'
      : 'Bạn đang dùng mật khẩu tạm do chủ trọ cấp. Hãy đặt mật khẩu của riêng bạn.'),
    ...(qr ? [] : [field('Mật khẩu tạm hiện tại', cur)]), field('Mật khẩu mới', nw, 'Từ 8 ký tự, có cả chữ và số'),
    ...(qr ? [field('Nhập lại mật khẩu mới', again)] : []));
  const ok = h('button', { class: 'btn' }, 'Đổi mật khẩu');
  const out = h('button', { class: 'btn secondary' }, 'Đăng xuất');
  out.addEventListener('click', () => { d.close(); logout(); });
  d.foot.append(out, ok);
  ok.addEventListener('click', async () => {
    err.replaceChildren();
    if (qr ? !nw.value : !cur.value || !nw.value) { err.append(formError(qr ? 'Nhập mật khẩu mới.' : 'Nhập mật khẩu tạm và mật khẩu mới.')); return; }
    if (qr && nw.value !== again.value) { err.append(formError('Hai lần nhập mật khẩu mới chưa giống nhau.')); return; }
    ok.setAttribute('disabled', '');
    try {
      if (qr) await api.post('/api/auth/qr-set-password', { newPassword: nw.value });
      else await api.post('/api/auth/password', { currentPassword: cur.value, newPassword: nw.value });
      clearMustChangePassword();
      d.close();
      toast(qr ? 'Đã đặt mật khẩu mới' : 'Đã đổi mật khẩu');
    } catch (e) {
      err.append(formError(errText(e)));
    } finally {
      ok.removeAttribute('disabled');
    }
  });
  (qr ? nw : cur).focus();
}
