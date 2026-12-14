import { api } from '../api.js';
import { h, clear, buildForm, toast, today } from '../ui.js';
import { kpi, kpis, section, dataTable, kv, tag, note } from '../widgets.js';

const daysAgo = (n) => {
  const d = new Date(); d.setDate(d.getDate() - n);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
};
const KIND = { SHIPMENT: 'Отгрузка', PAYMENT: 'Оплата' };
const spanDays = (a, b) => Math.round((Date.UTC(...b.split('-').map((x, i) => (i === 1 ? x - 1 : +x))) - Date.UTC(...a.split('-').map((x, i) => (i === 1 ? x - 1 : +x)))) / 86400000);

export default {
  id: 'erp', title: 'Импорт из ERP', module: 'integration', roles: ['ADMIN', 'ANALYST'],

  async render(ctx) {
    const st = ctx.state;
    const statusBox = h('div', { class: 'pad' });
    const resultBox = h('div', { class: 'stack' });
    ctx.root.append(
      h('div', { class: 'ph' }, h('h1', null, 'Импорт из ERP'), h('span', { class: 'sub' }, 'Загрузка отгрузок и оплат из внешней учётной системы')),
      section('Состояние ERP', statusBox));

    async function checkStatus() {
      clear(statusBox).append(note('Проверка связи...'));
      try {
        const s = await api.get('/api/import/erp/status');
        clear(statusBox).append(
          kv([['Состояние', s.available ? tag('Доступна', 'ok') : tag('Недоступна', 'bad')], ['Адрес', s.url], ['Сообщение', s.message]]),
          h('div', { class: 'rowflex' }, h('button', { class: 'btn', type: 'button', onclick: checkStatus }, 'Проверить связь')));
      } catch (e) { clear(statusBox).append(h('div', { class: 'banner err' }, e.message)); }
    }

    const form = buildForm([
      { name: 'from', label: 'Отгрузки с', type: 'date', required: true },
      { name: 'to', label: 'Отгрузки по', type: 'date', required: true, hint: 'Не более 93 дней' }
    ], st.range || { from: daysAgo(7), to: today() });
    const runBtn = h('button', { class: 'btn primary', type: 'button', onclick: run }, 'Импортировать');
    ctx.root.append(section('Параметры импорта', h('div', { class: 'pad' }, form.banner, form.el, h('div', { class: 'rowflex' }, runBtn),
      note('Импорт идемпотентен: повторная загрузка того же периода не создаёт дубликатов. После импорта пересчитывается распределение затрат за затронутые месяцы.'))), resultBox);

    async function run() {
      if (!form.validate()) return;
      const v = form.get();
      if (v.from > v.to) { form.showServerError({ message: 'Дата начала позже даты окончания', fieldErrors: {} }); return; }
      if (spanDays(v.from, v.to) > 93) { form.showServerError({ message: 'Период не может быть длиннее 93 дней', fieldErrors: {} }); return; }
      st.range = v;
      runBtn.disabled = true;
      clear(resultBox).append(h('div', { class: 'banner info' }, 'Импорт выполняется...'));
      try {
        const r = await api.post('/api/import/erp', { from: v.from, to: v.to });
        st.result = r;
        toast(`Импорт завершён: создано заказов ${r.ordersCreated}, оплат ${r.paymentsRegistered}`);
        draw(r);
      } catch (e) {
        clear(resultBox).append(h('div', { class: 'banner err' },
          e.status === 502 ? 'ERP недоступна, данные не изменены. ' + e.message : e.message));
      } finally { runBtn.disabled = false; }
    }

    function draw(r) {
      const skipped = dataTable({ empty: 'Все записи загружены', columns: [
        { title: 'Тип', render: (s) => KIND[s.kind] || s.kind },
        { title: 'Номер в ERP', render: (s) => s.externalId },
        { title: 'Причина пропуска', render: (s) => s.reason }] });
      skipped.set(r.skipped || []);
      ctx.setInfo((r.skipped || []).length);
      clear(resultBox).append(
        kpis(
          kpi('Отгрузок получено', String(r.shipmentsReceived), `${r.from} — ${r.to}`),
          kpi('Заказов создано', String(r.ordersCreated), 'уже были: ' + r.ordersAlreadyImported),
          kpi('Оплат получено', String(r.paymentsReceived)),
          kpi('Оплат зарегистрировано', String(r.paymentsRegistered), 'уже были: ' + r.paymentsAlreadyRegistered),
          kpi('Пулов перераспределено', String(r.reallocatedPools), (r.affectedMonths || []).join(', ') || 'нет затронутых месяцев'),
          kpi('Пропущено записей', String((r.skipped || []).length), '', (r.skipped || []).length ? 'neg' : '')),
        section('Пропущенные записи', skipped.el));
    }

    ctx.setToolbar([]);
    await checkStatus();
    if (st.result) draw(st.result);
    return { reload: checkStatus };
  }
};
