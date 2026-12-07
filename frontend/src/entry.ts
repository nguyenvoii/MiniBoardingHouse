import './styles/tokens.css';
import './styles/base.css';
import './styles/components.css';
import './styles/home.css';
import { mountHomeLogin } from './home-login';
import { initMotionPref } from './lib/motion';

initMotionPref(); // hiệu ứng của ứng dụng luôn bật theo yêu cầu chủ dự án
const home = document.getElementById('stayly-home')!;
const app = document.getElementById('app')!;
const homeTitle = document.title;

// Các liên kết QR được phát trước đây có thể chỉ mang query ?qr=…
if (new URLSearchParams(location.search).has('qr') && !location.hash.startsWith('#/')) {
  history.replaceState(history.state, '', '#/login');
}

let homeMounted = false;
let appLoaded: Promise<typeof import('./main')> | undefined;
function showRoute(): void {
  const inApp = location.hash.startsWith('#/');
  home.hidden = inApp;
  app.hidden = !inApp;
  if (inApp) {
    appLoaded ??= import('./main');
  } else {
    document.title = homeTitle;
    if (!homeMounted) {
      mountHomeLogin(document.getElementById('home-login')!);
      homeMounted = true;
    }
  }
}

window.addEventListener('hashchange', showRoute);
showRoute();
