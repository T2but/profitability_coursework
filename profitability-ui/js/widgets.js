// Элементы для разделов анализа и отчётов: показатели, таблица без страниц, столбчатая диаграмма.
import { h, clear, num, toast } from './ui.js';

export const pct = (v) => (v === null || v === undefined ? '' : num(v, 2) + ' %');
export const negCls = (v) => (Number(v) < 0 ? 'neg' : '');
export const tag = (text, cls) => h('span', { class: 'tag ' + (cls || '') }, text);
export const segTag = (s) => (s ? tag(s, s) : '');
export const note = (text) => h('p', { class: 'note' }, text);

export function kpi(title, value, sub, cls = '') {
  return h('div', { class: 'kpi' },
    h('div', { class: 'bh' }, title),
    h('div', { class: 'v ' + cls }, value),
    sub ? h('div', { class: 's' }, sub) : null);
}
export const kpis = (...items) => h('div', { class: 'kpis' }, items);
export const section = (title, ...kids) => h('div', { class: 'box' }, h('div', { class: 'bh' }, title), ...kids);
export const kv = (pairs) => h('dl', { class: 'kv' }, pairs.flatMap(([k, v]) => [h('dt', null, k), h('dd', null, v)]));

// Годовая ставка: пусто (значение по умолчанию на сервере) или число от 0 до 1.
export function checkRate(v) {
  if (v.rate === null || v.rate === undefined || v.rate === '') return true;
  if (Number.isNaN(Number(v.rate)) || Number(v.rate) < 0 || Number(v.rate) > 1) {
    toast('Годовая ставка — число от 0 до 1 (например, 0,18)', true);
    return false;
  }
  return true;
}

// Таблица без страниц. columns: {title, key?, cls, render(row)}. Сортировку выполняет сервер: onSort('поле,asc|desc').
// set(rows, footCells?) — footCells выравниваются по столбцам.
export function dataTable({ columns, actions, empty = 'Нет данных', sort, onSort, onDouble }) {
  const thead = h('thead'), tbody = h('tbody'), tfoot = h('tfoot');
  const el = h('div', { class: 'box' }, h('div', { class: 'tbl-wrap' }, h('table', null, thead, tbody, tfoot)));
  let cur = sort ? { ...sort } : null;

  function drawHead() {
    clear(thead);
    const tr = h('tr');
    for (const c of columns) {
      const sortable = c.key && onSort;
      const th = h('th', { class: (c.cls || '') + (sortable ? ' sortable' : '') }, c.title);
      if (sortable) {
        th.addEventListener('click', () => {
          cur = { key: c.key, dir: cur && cur.key === c.key && cur.dir === 'asc' ? 'desc' : 'asc' };
          drawHead();
          onSort(cur.key + ',' + cur.dir);
        });
        if (cur && cur.key === c.key) th.append(h('span', { class: 'arr' }, cur.dir === 'desc' ? '▼' : '▲'));
      }
      tr.append(th);
    }
    if (actions) tr.append(h('th', null, 'Действия'));
    thead.append(tr);
  }
  function set(rows, foot) {
    clear(tbody); clear(tfoot);
    if (!rows.length) {
      tbody.append(h('tr', null, h('td', { class: 'empty', colspan: columns.length + (actions ? 1 : 0) }, empty)));
    }
    for (const row of rows) {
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
    if (foot && rows.length) {
      const tr = h('tr');
      columns.forEach((c, i) => tr.append(h('th', { class: c.cls || '' }, foot[i] ?? '')));
      if (actions) tr.append(h('th'));
      tfoot.append(tr);
    }
  }
  drawHead();
  return { el, set };
}

// Столбчатая диаграмма из двух рядов (a — выручка, b — чистая прибыль). points: {label, a, b}
const NS = 'http://www.w3.org/2000/svg';
function sv(tag, attrs, text) {
  const e = document.createElementNS(NS, tag);
  for (const [k, v] of Object.entries(attrs || {})) e.setAttribute(k, v);
  if (text !== undefined) e.textContent = text;
  return e;
}
const short = (v) => new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 0 }).format(v);

export function barChart(points, { aLabel = 'Выручка', bLabel = 'Чистая прибыль' } = {}) {
  if (!points.length) return h('div', { class: 'stub' }, 'Нет данных за период');
  const top = 20, plot = 130, W = Math.max(360, 40 + points.length * 120), H = 190;
  const all = points.flatMap((p) => [p.a, p.b]);
  const max = Math.max(0, ...all), min = Math.min(0, ...all);
  const range = max - min || 1;
  const y = (v) => top + ((max - v) / range) * plot;
  const svg = sv('svg', { viewBox: `0 0 ${W} ${H}`, width: '100%', height: H, role: 'img', 'aria-label': `${aLabel} и ${bLabel.toLowerCase()} по месяцам` });
  svg.setAttribute('style', `min-width:${Math.min(W, 360)}px;max-width:${W * 1.6}px`);
  svg.append(sv('line', { x1: 20, x2: W - 10, y1: y(0), y2: y(0), stroke: '#8d98a5' }));
  points.forEach((p, i) => {
    const x = 30 + i * 120;
    for (const [dx, v, color, name] of [[0, p.a, '#2c3e55', aLabel], [38, p.b, '#7a1f2b', bLabel]]) {
      const y0 = y(0), y1 = y(v);
      const r = sv('rect', { x: x + dx, y: Math.min(y0, y1), width: 34, height: Math.max(Math.abs(y1 - y0), 1), fill: color });
      r.append(sv('title', null, `${p.label}: ${name} ${short(v)}`));
      svg.append(r, sv('text', { x: x + dx + 17, y: (v >= 0 ? y1 - 3 : y1 + 11), 'text-anchor': 'middle', 'font-size': 10, fill: '#55606d' }, short(v)));
    }
    svg.append(sv('text', { x: x + 36, y: H - 6, 'text-anchor': 'middle', 'font-size': 11, fill: '#55606d' }, p.label));
  });
  const legend = h('div', { class: 'note' },
    h('span', { style: 'color:#2c3e55' }, '■'), ' ' + aLabel + '   ', h('span', { style: 'color:#7a1f2b' }, '■'), ' ' + bLabel);
  return h('div', { class: 'chart' }, svg, legend);
}
