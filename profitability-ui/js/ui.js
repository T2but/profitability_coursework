// Общие элементы интерфейса: построитель DOM, формат, окна, формы, таблица со страницами.
import { api } from './api.js';

export function h(tag, attrs, ...kids) {
  const e = document.createElement(tag);
  let value;
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v === undefined || v === null || v === false) continue;
    if (k === 'class') e.className = v;
    else if (k === 'value') value = v;
    else if (k.startsWith('on') && typeof v === 'function') e.addEventListener(k.slice(2), v);
    else if (v === true) e.setAttribute(k, '');
    else e.setAttribute(k, v);
  }
  append(e, kids);
  if (value !== undefined) e.value = value;
  return e;
}
function append(e, kids) {
  for (const k of kids.flat(Infinity)) {
    if (k === null || k === undefined || k === false) continue;
    e.append(k instanceof Node ? k : document.createTextNode(String(k)));
  }
}
export function clear(e) { while (e.firstChild) e.removeChild(e.firstChild); return e; }

// ---------- формат ----------
const moneyFmt = new Intl.NumberFormat('ru-RU', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
export const money = (v) => (v === null || v === undefined ? '' : moneyFmt.format(Number(v)));
export const num = (v, d = 3) => (v === null || v === undefined ? '' : new Intl.NumberFormat('ru-RU', { maximumFractionDigits: d }).format(Number(v)));
export function date(iso) {
  if (!iso) return '';
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(iso);
  return m ? `${m[3]}.${m[2]}.${m[1]}` : iso;
}
export function dateTime(iso) {
  if (!iso) return '';
  const d = new Date(iso);
  return isNaN(d) ? iso : d.toLocaleString('ru-RU', { dateStyle: 'short', timeStyle: 'short' });
}
export const today = () => {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
};
export const round2 = (x) => Math.round((x + Number.EPSILON) * 100) / 100;

export const ROLE_NAMES = { ADMIN: 'Администратор', ANALYST: 'Аналитик', SALES: 'Менеджер по продажам' };
export const ORDER_STATUS = { NEW: 'Новый', SHIPPED: 'Отгружен', PAID: 'Оплачен', CANCELLED: 'Отменён' };
export const PAY_STATUS = { PAID: 'Оплачен', UNPAID: 'Не оплачен', OVERDUE: 'Просрочен' };

// ---------- уведомления ----------
export function toast(text, isError = false) {
  const root = document.getElementById('toast-root');
  const t = h('div', { class: 'toast' + (isError ? ' err' : ''), role: isError ? 'alert' : 'status' }, text);
  root.append(t);
  setTimeout(() => t.remove(), isError ? 6000 : 3000);
}

// ---------- окна ----------
export function openModal({ title, body, buttons = [], wide = false, onClose }) {
  const root = document.getElementById('modal-root');
  const prevFocus = document.activeElement;
  const footer = h('div', { class: 'modal-f' });
  const dlg = h('div', { class: 'modal' + (wide ? ' wide' : ''), role: 'dialog', 'aria-modal': 'true', 'aria-label': title },
    h('div', { class: 'modal-h' }, title, h('button', { class: 'x', type: 'button', 'aria-label': 'Закрыть', onclick: () => ctl.close() }, '×')),
    h('div', { class: 'modal-b' }, body), footer);
  const overlay = h('div', { class: 'overlay' }, dlg);
  const onKey = (e) => { if (e.key === 'Escape') { e.stopPropagation(); ctl.close(); } };
  const ctl = {
    el: dlg,
    footer,
    close() {
      document.removeEventListener('keydown', onKey, true);
      overlay.remove();
      if (prevFocus && prevFocus.focus) prevFocus.focus();
      if (onClose) onClose();
    },
    setButtons(list) {
      clear(footer);
      for (const b of list) {
        footer.append(h('button', {
          class: 'btn' + (b.primary ? ' primary' : '') + (b.danger ? ' danger' : ''), type: 'button',
          onclick: (ev) => b.onClick(ev.currentTarget, ctl)
        }, b.label));
      }
    }
  };
  ctl.setButtons(buttons);
  document.addEventListener('keydown', onKey, true);
  root.append(overlay);
  const first = dlg.querySelector('input:not([type=hidden]),select,textarea') || dlg.querySelector('.modal-f .btn');
  if (first) first.focus();
  return ctl;
}

export function confirmDialog(message, { title = 'Подтверждение', okLabel = 'Да', danger = false } = {}) {
  return new Promise((resolve) => {
    let done = false;
    const finish = (v, m) => { if (!done) { done = true; resolve(v); } if (m) m.close(); };
    openModal({
      title, body: h('p', null, message),
      onClose: () => finish(false),
      buttons: [
        { label: 'Отмена', onClick: (b, m) => finish(false, m) },
        { label: okLabel, primary: !danger, danger, onClick: (b, m) => finish(true, m) }
      ]
    });
  });
}

// ---------- формы ----------
// field: {name,label,type:text|number|date|select|checkbox|password,required,options:[{value,label}],
//         min,max,step,maxlength,pattern,patternMessage,hint,full,placeholder}
export function buildForm(fields, values = {}, { onEnter } = {}) {
  const controls = {};
  const boxes = {};
  const msgs = {};
  const wrap = h('div', { class: 'fgrid' });
  for (const f of fields) {
    let input;
    const v = values[f.name];
    if (f.type === 'select') {
      input = h('select', { name: f.name },
        ...(f.options || []).map((o) => h('option', { value: o.value ?? '' }, o.label)));
      input.value = v === undefined || v === null ? '' : String(v);
      if (input.value !== (v === undefined || v === null ? '' : String(v))) input.selectedIndex = 0;
    } else if (f.type === 'checkbox') {
      input = h('input', { type: 'checkbox', name: f.name });
      input.checked = !!v;
    } else {
      input = h('input', {
        type: f.type || 'text', name: f.name, min: f.min, max: f.max, step: f.step,
        maxlength: f.maxlength, placeholder: f.placeholder, autocomplete: 'off',
        inputmode: f.inputmode
      });
      if (v !== undefined && v !== null) input.value = v;
    }
    controls[f.name] = input;
    if (onEnter && f.type !== 'select') {
      input.addEventListener('keydown', (e) => { if (e.key === 'Enter') { e.preventDefault(); onEnter(); } });
    }
    const msg = h('span', { class: 'msg', hidden: true });
    msgs[f.name] = msg;
    const box = f.type === 'checkbox'
      ? h('label', { class: 'fld chk' + (f.full ? ' full' : '') }, input, f.label, msg)
      : h('label', { class: 'fld' + (f.full ? ' full' : '') }, f.label + (f.required ? ' *' : ''), input,
        f.hint ? h('span', { class: 'hint' }, f.hint) : null, msg);
    boxes[f.name] = box;
    wrap.append(box);
  }
  const banner = h('div', { class: 'banner err', role: 'alert', hidden: true });

  function setError(name, text) {
    const box = boxes[name], m = msgs[name];
    if (!box) return false;
    box.classList.toggle('err', !!text);
    m.hidden = !text;
    m.textContent = text || '';
    return true;
  }
  const api = {
    el: wrap, banner, controls,
    get() {
      const out = {};
      for (const f of fields) {
        const c = controls[f.name];
        if (f.type === 'checkbox') out[f.name] = c.checked;
        else if (f.type === 'number') out[f.name] = c.value.trim() === '' ? null : Number(c.value);
        else if (f.type === 'select') out[f.name] = c.value === '' ? null : c.value;
        else out[f.name] = c.value.trim() === '' ? null : c.value.trim();
      }
      return out;
    },
    clearErrors() {
      for (const f of fields) setError(f.name, '');
      banner.hidden = true;
      banner.textContent = '';
    },
    // клиентская проверка; возвращает true, если ошибок нет
    validate() {
      api.clearErrors();
      const d = api.get();
      let ok = true;
      for (const f of fields) {
        const val = d[f.name];
        let err = '';
        if (f.type === 'checkbox') continue;
        if (f.required && (val === null || val === '')) err = 'Обязательное поле';
        else if (val !== null && val !== '') {
          if (f.type === 'number') {
            if (Number.isNaN(val)) err = 'Введите число';
            else if (f.min !== undefined && val < Number(f.min)) err = 'Не меньше ' + f.min;
            else if (f.max !== undefined && val > Number(f.max)) err = 'Не больше ' + f.max;
          } else if (f.pattern && !new RegExp('^(?:' + f.pattern + ')$').test(String(val))) {
            err = f.patternMessage || 'Неверный формат';
          } else if (f.maxlength && String(val).length > f.maxlength) err = 'Не длиннее ' + f.maxlength + ' символов';
          else if (f.minlength && String(val).length < f.minlength) err = 'Не короче ' + f.minlength + ' символов';
        }
        if (err) { setError(f.name, err); ok = false; }
      }
      if (!ok) { banner.textContent = 'Исправьте отмеченные поля.'; banner.hidden = false; }
      return ok;
    },
    // ошибки бэкенда: fieldErrors по полям, остальное в общий блок
    showServerError(err) {
      api.clearErrors();
      const rest = [];
      for (const [k, m] of Object.entries(err.fieldErrors || {})) {
        if (!setError(k, m)) rest.push(m);
      }
      banner.textContent = [err.message, ...rest].filter(Boolean).join('. ');
      banner.hidden = false;
    }
  };
  return api;
}

// Окно с формой: onSubmit(data) -> Promise; при ошибке бэкенда окно остаётся открытым.
export function formModal({ title, fields, values, submitLabel = 'Сохранить', onSubmit, wide = false, extra }) {
  return new Promise((resolve) => {
    let result = null;
    let busy = false;
    const form = buildForm(fields, values, { onEnter: () => submit() });
    const body = h('div', { style: 'display:flex;flex-direction:column;gap:12px' }, form.banner, form.el);
    if (extra) body.append(extra);
    const m = openModal({
      title, body, wide,
      onClose: () => resolve(result),
      buttons: [
        { label: 'Отмена', onClick: (b, mm) => mm.close() },
        { label: submitLabel, primary: true, onClick: () => submit() }
      ]
    });
    async function submit() {
      if (busy) return;
      if (!form.validate()) return;
      busy = true;
      const btn = m.footer.querySelector('.primary');
      btn.disabled = true;
      try {
        result = (await onSubmit(form.get())) ?? true;
        m.close();
      } catch (e) {
        if (e && e.fieldErrors !== undefined) form.showServerError(e); else toast(String(e && e.message || e), true);
      } finally { busy = false; btn.disabled = false; }
    }
    m.form = form;
  });
}

// Панель фильтров. fields — как у buildForm; getValues() отдаёт текущие значения.
export function filterBar(fields, values, onApply) {
  const form = buildForm(fields, values, { onEnter: () => apply() });
  const apply = () => onApply(form.get());
  const bar = h('div', { class: 'filters' });
  bar.append(...[...form.el.children]);
  bar.append(
    h('button', { class: 'btn primary', type: 'button', onclick: apply }, 'Применить'),
    h('button', { class: 'btn', type: 'button', onclick: () => {
      for (const f of fields) {
        const c = form.controls[f.name];
        if (f.type === 'checkbox') c.checked = false; else c.value = f.type === 'select' ? (f.options[0]?.value ?? '') : '';
      }
      apply();
    } }, 'Сбросить'));
  return { el: bar, get: form.get };
}

// ---------- таблица со страницами ----------
// columns: {title, key (поле сортировки на бэкенде, необязательно), cls, render(row)}
// load({page,size,sort}) -> PageResponse
export function createGrid({ columns, load, sort, size = 20, actions, onDouble, onLoaded, empty = 'Нет данных' }) {
  const st = { page: 0, size, sort: sort || '' };
  const thead = h('thead'), tbody = h('tbody'), pager = h('div', { class: 'pager' });
  const errBox = h('div', { class: 'banner err', hidden: true });
  const table = h('table', null, thead, tbody);
  const el = h('div', { class: 'box' }, h('div', { class: 'tbl-wrap' }, table), pager);
  const host = h('div', { style: 'display:flex;flex-direction:column;gap:8px' }, errBox, el);
  let lastData = null, seq = 0;

  function drawHead() {
    clear(thead);
    const [sk, sd] = st.sort.split(',');
    const tr = h('tr');
    for (const c of columns) {
      const th = h('th', { class: (c.cls || '') + (c.key ? ' sortable' : '') }, c.title);
      if (c.key) {
        th.addEventListener('click', () => {
          st.sort = c.key + ',' + (sk === c.key && sd === 'asc' ? 'desc' : 'asc');
          st.page = 0; reload();
        });
        if (sk === c.key) th.append(h('span', { class: 'arr' }, sd === 'desc' ? '▼' : '▲'));
        th.setAttribute('aria-sort', sk === c.key ? (sd === 'desc' ? 'descending' : 'ascending') : 'none');
      }
      tr.append(th);
    }
    if (actions) tr.append(h('th', null, 'Действия'));
    thead.append(tr);
  }
  function drawBody(data) {
    clear(tbody);
    if (!data.content.length) {
      tbody.append(h('tr', null, h('td', { class: 'empty', colspan: columns.length + (actions ? 1 : 0) }, empty)));
    }
    for (const row of data.content) {
      const tr = h('tr');
      for (const c of columns) {
        const v = c.render ? c.render(row) : row[c.key];
        tr.append(h('td', { class: c.cls || '' }, v === null || v === undefined ? '' : v));
      }
      if (actions) {
        const td = h('td', { class: 'act' });
        for (const a of actions(row)) {
          td.append(h('button', { class: 'btn sm' + (a.danger ? ' danger' : ''), type: 'button', onclick: () => a.onClick(row) }, a.label));
        }
        tr.append(td);
      }
      if (onDouble) tr.addEventListener('dblclick', () => onDouble(row));
      tbody.append(tr);
    }
  }
  function drawPager(data) {
    clear(pager);
    const from = data.totalElements === 0 ? 0 : data.page * data.size + 1;
    const to = Math.min((data.page + 1) * data.size, data.totalElements);
    const sizeSel = h('select', { 'aria-label': 'Размер страницы', onchange: (e) => { st.size = Number(e.target.value); st.page = 0; reload(); } },
      ...[10, 20, 50, 100].map((n) => h('option', { value: n, selected: n === st.size }, String(n))));
    pager.append(
      h('span', null, `Записи ${from}-${to} из ${data.totalElements}`), h('span', { class: 'sp' }),
      h('span', null, 'На странице:'), sizeSel,
      h('button', { class: 'btn sm', type: 'button', disabled: data.page <= 0, onclick: () => { st.page--; reload(); } }, 'Назад'),
      h('span', null, `Стр. ${data.totalPages === 0 ? 0 : data.page + 1} из ${data.totalPages}`),
      h('button', { class: 'btn sm', type: 'button', disabled: data.page + 1 >= data.totalPages, onclick: () => { st.page++; reload(); } }, 'Вперёд'));
  }
  async function reload() {
    const my = ++seq;
    drawHead();
    try {
      const data = await load({ page: st.page, size: st.size, sort: st.sort || undefined });
      if (my !== seq) return;
      lastData = data;
      errBox.hidden = true;
      if (data.content.length === 0 && data.page > 0 && data.totalPages > 0) { st.page = data.totalPages - 1; return reload(); }
      drawBody(data); drawPager(data);
      if (onLoaded) onLoaded(data);
    } catch (e) {
      if (my !== seq) return;
      errBox.hidden = false;
      clear(errBox).append(`Не удалось загрузить данные: ${e.message} `,
        h('button', { class: 'btn sm', type: 'button', onclick: reload }, 'Повторить'));
    }
  }
  return { el: host, reload, resetPage() { st.page = 0; }, get data() { return lastData; } };
}

// Справочники для списков выбора
export async function loadClientOptions({ activeOnly = false } = {}) {
  const r = await api.get('/api/clients', { size: 200, sort: 'name,asc', active: activeOnly ? true : undefined });
  return r.content;
}
export async function loadProductOptions() {
  return (await api.get('/api/products', { size: 200, sort: 'name,asc' })).content;
}
export async function loadManagers() {
  return api.get('/api/users', { role: 'SALES' });
}
export const opts = (list, valueKey, labelFn, first) =>
  [...(first ? [first] : []), ...list.map((x) => ({ value: x[valueKey], label: labelFn(x) }))];
