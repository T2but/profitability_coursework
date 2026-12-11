// Оболочка приложения: вход, меню по ролям, модули, вкладки открытых разделов, панель действий, статус.
import { api, setToken, onUnauthorized, onConnection } from './api.js';
import { h, clear, toast, ROLE_NAMES } from './ui.js';
import clients from './pages/clients.js';
import products from './pages/products.js';
import orders from './pages/orders.js';
import payments from './pages/payments.js';
import { stub } from './pages/stub.js';

const ALL = ['ADMIN', 'ANALYST', 'SALES'];
// Разделы. Страницы со stub появятся в следующих этапах.
const PAGES = {
  clients, products, orders, payments,
  costs: stub('costs', 'Пулы затрат', 'costs', ['ADMIN', 'ANALYST']),
  dashboard: stub('dashboard', 'Панель', 'analysis', ALL),
  profitability: stub('profitability', 'Рентабельность клиентов', 'analysis', ALL),
  discounts: stub('discounts', 'Скидки', 'analysis', ALL),
  reports: stub('reports', 'Отчёты', 'analysis', ALL),
  erp: stub('erp', 'Импорт из ERP', 'integration', ['ADMIN', 'ANALYST']),
  users: stub('users', 'Пользователи', 'admin', ['ADMIN'])
};
const MODULES = [
  { id: 'accounting', title: 'Учёт', pages: ['clients', 'products', 'orders', 'payments'] },
  { id: 'costs', title: 'Затраты', pages: ['costs'] },
  { id: 'analysis', title: 'Анализ', pages: ['dashboard', 'profitability', 'discounts', 'reports'] },
  { id: 'integration', title: 'Интеграция', pages: ['erp'] },
  { id: 'admin', title: 'Администрирование', pages: ['users'] }
];

const $ = (id) => document.getElementById(id);
const SESSION_KEY = 'profitability.session';
let session = null;         // {token, login, fullName, role, expiresAt}
let tabs = [];              // {pageId, state, active}
let activeTab = null;
let curModule = 'accounting';
let pageApi = null;         // то, что вернул render() активной страницы
let toolbarActions = [];

// ---------- сессия ----------
function saveSession() { try { sessionStorage.setItem(SESSION_KEY, JSON.stringify(session)); } catch (e) { /* нет хранилища */ } }
function loadSession() {
  try {
    const s = JSON.parse(sessionStorage.getItem(SESSION_KEY) || 'null');
    if (s && s.token && s.expiresAt > Date.now()) return s;
  } catch (e) { /* пусто */ }
  return null;
}
function dropSession() { try { sessionStorage.removeItem(SESSION_KEY); } catch (e) { /* нет */ } }
export const can = (...roles) => !!session && roles.includes(session.role);
export const currentUser = () => session;

function allowed(pageId) { return PAGES[pageId].roles.includes(session.role); }

// ---------- вход / выход ----------
function showLogin(message) {
  session = null; setToken(null); dropSession();
  tabs = []; activeTab = null; pageApi = null;
  $('app-view').hidden = true;
  $('login-view').hidden = false;
  const err = $('login-error');
  err.hidden = !message; err.textContent = message || '';
  $('login-password').value = '';
  $('login-login').focus();
}
function showApp() {
  $('login-view').hidden = true;
  $('app-view').hidden = false;
  $('hd-user').textContent = `${session.fullName} (${ROLE_NAMES[session.role] || session.role})`;
  $('sb-user').textContent = 'Пользователь: ' + session.login;
  $('sb-role').textContent = 'Роль: ' + (ROLE_NAMES[session.role] || session.role);
  curModule = 'accounting';
  renderMods(); renderTree(); renderDocs();
  openPage('clients');
}

$('login-form').addEventListener('submit', async (e) => {
  e.preventDefault();
  const login = $('login-login').value.trim(), password = $('login-password').value;
  const err = $('login-error'), btn = $('login-submit');
  if (!login || !password) { err.hidden = false; err.textContent = 'Введите логин и пароль.'; return; }
  btn.disabled = true; err.hidden = true;
  try {
    const r = await api.post('/api/auth/login', { login, password });
    session = { token: r.token, login: r.login, fullName: r.fullName || r.login, role: r.role,
      expiresAt: Date.now() + (r.expiresInSeconds || 3600) * 1000 - 5000 };
    setToken(session.token); saveSession();
    showApp();
  } catch (ex) {
    err.hidden = false;
    err.textContent = ex.status === 401 ? 'Неверный логин или пароль.' : ex.message;
  } finally { btn.disabled = false; }
});
$('btn-logout').addEventListener('click', () => showLogin());
onUnauthorized(() => { if (session) showLogin('Сеанс истёк. Войдите снова.'); });
onConnection((ok) => {
  const c = $('sb-conn');
  c.textContent = 'Связь с сервером: ' + (ok ? 'есть' : 'нет');
  c.classList.toggle('bad', !ok);
});

// ---------- модули, меню, вкладки ----------
function visiblePages(m) { return m.pages.filter(allowed); }
function renderMods() {
  const box = clear($('mods'));
  for (const m of MODULES) {
    if (!visiblePages(m).length) continue;
    box.append(h('button', { type: 'button', class: m.id === curModule ? 'on' : '', onclick: () => { curModule = m.id; renderMods(); renderTree(); } }, m.title));
  }
}
function renderTree() {
  const box = clear($('tree'));
  const m = MODULES.find((x) => x.id === curModule);
  for (const id of visiblePages(m)) {
    box.append(h('button', { type: 'button', class: activeTab && activeTab.pageId === id ? 'on' : '', onclick: () => openPage(id) }, PAGES[id].title));
  }
}
function renderDocs() {
  const box = clear($('docs'));
  for (const t of tabs) {
    box.append(h('div', { class: 'doc' + (t === activeTab ? ' on' : ''), role: 'presentation' },
      h('button', { type: 'button', role: 'tab', 'aria-selected': t === activeTab ? 'true' : 'false', onclick: () => activate(t) }, PAGES[t.pageId].title),
      h('button', { type: 'button', class: 'x', 'aria-label': 'Закрыть вкладку', onclick: () => closeTab(t) }, '×')));
  }
}
function openPage(pageId) {
  if (!allowed(pageId)) return;
  let t = tabs.find((x) => x.pageId === pageId);
  if (!t) { t = { pageId, state: {} }; tabs.push(t); }
  activate(t);
}
function closeTab(t) {
  const i = tabs.indexOf(t);
  tabs.splice(i, 1);
  if (t === activeTab) {
    activeTab = null;
    const next = tabs[i] || tabs[i - 1];
    if (next) return activate(next);
    pageApi = null; setToolbar([]); clear($('main')).append(h('div', { class: 'stub' }, 'Выберите раздел в меню слева.'));
    setInfo(null);
  }
  renderDocs(); renderTree();
}
function activate(t) {
  activeTab = t;
  curModule = PAGES[t.pageId].module;
  renderMods(); renderTree(); renderDocs();
  const main = clear($('main'));
  setInfo(null);
  setToolbar([]);
  const ctx = {
    root: main, state: t.state, session,
    setToolbar: (a) => { if (activeTab === t) setToolbar(a); },
    setInfo: (n) => { if (activeTab === t) setInfo(n); },
    can
  };
  pageApi = null;
  Promise.resolve(PAGES[t.pageId].render(ctx)).then((p) => { if (activeTab === t) pageApi = p || null; })
    .catch((e) => { clear(main).append(h('div', { class: 'banner err' }, 'Ошибка раздела: ' + e.message)); });
}
function setInfo(n) { $('sb-info').textContent = 'Записей: ' + (n === null || n === undefined ? '-' : n); }
function setToolbar(actions) {
  toolbarActions = actions;
  const box = clear($('tool'));
  box.append(h('button', { class: 'btn', type: 'button', onclick: () => pageApi && pageApi.reload && pageApi.reload() }, 'Обновить'));
  if (actions.length) box.append(h('span', { class: 'sep' }));
  for (const a of actions) {
    box.append(h('button', { class: 'btn' + (a.primary ? ' primary' : ''), type: 'button', onclick: a.onClick }, a.label));
  }
}

// ---------- старт ----------
const saved = loadSession();
if (saved) { session = saved; setToken(session.token); showApp(); } else { showLogin(); }
