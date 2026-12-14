import { api } from '../api.js';
import { h, filterBar, formModal, openModal, confirmDialog, toast, money, num } from '../ui.js';
import { dataTable, kv, tag, section } from '../widgets.js';

const DRIVERS = { ORDERS_COUNT: 'Число заказов', REVENUE: 'Выручка клиента', LINES_COUNT: 'Число строк заказов' };
const driverOptions = Object.entries(DRIVERS).map(([value, label]) => ({ value, label }));
const monthLabel = (iso) => (iso ? `${iso.slice(5, 7)}.${iso.slice(0, 4)}` : '');
const thisMonth = () => new Date().toISOString().slice(0, 7);

export default {
  id: 'costs', title: 'Пулы затрат', module: 'costs', roles: ['ADMIN', 'ANALYST'],

  async render(ctx) {
    const st = ctx.state;
    st.filters = st.filters || { period: '', driverType: '' };
    let seq = 0;

    const table = dataTable({
      empty: 'Пулы затрат не найдены',
      columns: [
        { title: 'Название', render: (r) => r.name },
        { title: 'Месяц', render: (r) => monthLabel(r.period) },
        { title: 'Сумма, BYN', cls: 'r', render: (r) => money(r.amount) },
        { title: 'Драйвер', render: (r) => DRIVERS[r.driverType] || r.driverType },
        { title: 'Распределено, BYN', cls: 'r', render: (r) => (r.allocatedClients ? money(r.allocatedTotal) : '') },
        { title: 'Клиентов', cls: 'r', render: (r) => r.allocatedClients },
        { title: 'Статус', render: (r) => (r.allocatedClients ? tag('Распределён', 'ok') : tag('Не распределён', 'warn')) }
      ],
      actions: (r) => [
        { label: 'Распределить', onClick: () => allocate(r) },
        r.allocatedClients > 0 && { label: 'Результат', onClick: () => result(r) },
        { label: 'Изменить', onClick: () => edit(r) },
        { label: 'Удалить', danger: true, onClick: () => remove(r) }
      ].filter(Boolean),
      onDouble: (r) => edit(r)
    });
    const bar = filterBar([
      { name: 'period', label: 'Месяц', type: 'month', placeholder: 'гггг-мм' },
      { name: 'driverType', label: 'Драйвер', type: 'select', options: [{ value: '', label: 'Все' }, ...driverOptions] }
    ], st.filters, (v) => { st.filters = v; load(); });
    ctx.root.append(
      h('div', { class: 'ph' }, h('h1', null, 'Пулы затрат'), h('span', { class: 'sub' }, 'Косвенные затраты месяца и их распределение по клиентам (ABC)')),
      bar.el, table.el);

    async function load() {
      const my = ++seq;
      try {
        const rows = await api.get('/api/cost-pools', st.filters);
        if (my !== seq) return;
        table.set(rows);
        ctx.setInfo(rows.length);
      } catch (e) { if (my === seq) toast('Не удалось загрузить пулы: ' + e.message, true); }
    }

    const fields = [
      { name: 'name', label: 'Название затрат', required: true, maxlength: 150, full: true },
      { name: 'period', label: 'Месяц', type: 'month', required: true, placeholder: 'гггг-мм', pattern: '\\d{4}-\\d{2}', patternMessage: 'Формат гггг-мм' },
      { name: 'amount', label: 'Сумма за месяц, BYN', type: 'number', required: true, min: 0, step: 'any' },
      { name: 'driverType', label: 'Драйвер распределения', type: 'select', required: true, options: driverOptions, full: true }
    ];
    const body = (d) => ({ name: d.name, period: d.period + '-01', amount: d.amount, driverType: d.driverType });

    async function add() {
      const ok = await formModal({
        title: 'Новый пул затрат', fields, submitLabel: 'Создать',
        values: { period: st.filters.period || thisMonth(), driverType: 'REVENUE' },
        onSubmit: (d) => api.post('/api/cost-pools', body(d))
      });
      if (ok) { toast('Пул создан'); load(); }
    }
    async function edit(r) {
      const ok = await formModal({
        title: 'Пул: ' + r.name, fields, values: { ...r, period: r.period.slice(0, 7) },
        onSubmit: (d) => api.put('/api/cost-pools/' + r.id, body(d))
      });
      if (ok) { toast('Изменения сохранены. Пересчитайте распределение пула'); load(); }
    }
    async function remove(r) {
      if (!await confirmDialog(`Удалить пул «${r.name}» за ${monthLabel(r.period)} вместе с его распределением?`,
        { title: 'Удаление пула', okLabel: 'Удалить', danger: true })) return;
      try { await api.del('/api/cost-pools/' + r.id); toast('Пул удалён'); load(); } catch (e) { toast(e.message, true); }
    }

    const allocColumns = [
      { title: 'Клиент', render: (a) => a.clientName },
      { title: 'Значение драйвера', cls: 'r', render: (a) => num(a.driverValue, 4) },
      { title: 'Доля, %', cls: 'r', render: (a) => num(a.sharePct, 2) },
      { title: 'Начислено, BYN', cls: 'r', render: (a) => money(a.allocatedAmount) }
    ];
    function showRows(title, info, rows) {
      const t = dataTable({ columns: allocColumns, empty: 'Ни один клиент не получил затрат (драйвер равен нулю)' });
      const total = rows.reduce((a, x) => a + Number(x.allocatedAmount), 0);
      t.set(rows, ['Итого', '', '', money(total)]);
      openModal({
        title, wide: true,
        body: h('div', { class: 'stack' }, info, section('Распределение по клиентам', t.el)),
        buttons: [{ label: 'Закрыть', onClick: (b, m) => m.close() }]
      });
    }
    async function result(r) {
      try {
        const rows = await api.get(`/api/cost-pools/${r.id}/allocations`);
        showRows('Распределение: ' + r.name, h('div', { class: 'pad' }, kv([
          ['Пул', `${r.name}, ${monthLabel(r.period)}`], ['Драйвер', DRIVERS[r.driverType] || r.driverType], ['Сумма пула, BYN', money(r.amount)]])), rows);
      } catch (e) { toast(e.message, true); }
    }
    function resultInfo(x) {
      return h('div', { class: 'pad' }, kv([
        ['Пул', `${x.poolName}, ${monthLabel(x.period)}`],
        ['Драйвер', DRIVERS[x.driverType] || x.driverType],
        ['Сумма драйверов', num(x.driverTotal, 4)],
        ['Сумма пула, BYN', money(x.poolAmount)],
        ['Распределено, BYN', money(x.allocatedTotal)],
        ['Разница, BYN', money(x.difference)]]));
    }
    async function allocate(r) {
      try {
        const x = await api.post(`/api/cost-pools/${r.id}/allocate`);
        toast('Пул распределён');
        load();
        showRows('Результат распределения: ' + x.poolName, resultInfo(x), x.rows || []);
      } catch (e) { toast(e.message, true); }
    }
    async function allocateMonth() {
      const done = await formModal({
        title: 'Распределить все пулы месяца', submitLabel: 'Распределить',
        fields: [{ name: 'period', label: 'Месяц', type: 'month', required: true, placeholder: 'гггг-мм', pattern: '\\d{4}-\\d{2}', patternMessage: 'Формат гггг-мм' }],
        values: { period: st.filters.period || thisMonth() },
        onSubmit: async (d) => {
          const list = await api.post('/api/cost-pools/allocate', undefined, { period: d.period });
          return { period: d.period, list };
        }
      });
      if (done && done.list) {
        const diff = done.list.reduce((a, x) => a + Number(x.difference || 0), 0);
        toast(`Распределено пулов: ${done.list.length}. Суммарная разница округления: ${money(diff)} BYN`);
        load();
      }
    }

    ctx.setToolbar([
      { label: 'Добавить пул', primary: true, onClick: add },
      { label: 'Распределить месяц', onClick: allocateMonth }
    ]);
    await load();
    return { reload: load };
  }
};
