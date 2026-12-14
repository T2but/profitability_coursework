import { api } from '../api.js';
import { h, clear, buildForm, filterBar, toast, money, num } from '../ui.js';
import { kpi, kpis, section, dataTable, pct, note, checkRate } from '../widgets.js';

const TABS = [
  { id: 'receivables', title: 'Дебиторская задолженность' },
  { id: 'products', title: 'Товары' },
  { id: 'discounts', title: 'Скидки' },
  { id: 'profit', title: 'Рентабельность (CSV)' }
];
const monthFields = [
  { name: 'from', label: 'Период с (месяц)', type: 'month', placeholder: 'гггг-мм' },
  { name: 'to', label: 'Период по (месяц)', type: 'month', placeholder: 'гггг-мм' }
];

export default {
  id: 'reports', title: 'Отчёты', module: 'analysis', roles: ['ADMIN', 'ANALYST', 'SALES'],

  async render(ctx) {
    const st = ctx.state;
    st.tab = st.tab || 'receivables';
    st.f = st.f || { receivables: { asOf: '' }, products: { from: '', to: '' }, discounts: { from: '', to: '' }, profit: { from: '', to: '', rate: '' } };
    const nav = h('div', { class: 'seg' });
    const out = h('div', { class: 'stack' });
    let seq = 0;
    ctx.root.append(h('div', { class: 'ph' }, h('h1', null, 'Отчёты'), h('span', { class: 'sub' }, 'Аналитические отчёты и выгрузки в CSV')), nav, out);

    const fail = (my, e) => { if (my === seq) clear(out).append(h('div', { class: 'banner err' }, e.message)); };
    const csv = (path, query, name) => async () => {
      try { await api.download(path, query, name); } catch (e) { toast(e.message, true); }
    };

    const views = {
      async receivables() {
        const f = st.f.receivables;
        const body = h('div', { class: 'stack' });
        const bar = filterBar([{ name: 'asOf', label: 'На дату', type: 'date' }], f, (v) => { st.f.receivables = v; show('receivables'); });
        clear(out).append(bar.el, body);
        ctx.setToolbar([{ label: 'Экспорт CSV', onClick: csv('/api/reports/receivables.csv', { asOf: f.asOf }, 'receivables.csv') }]);
        const my = ++seq;
        try {
          const r = await api.get('/api/reports/receivables', { asOf: f.asOf });
          if (my !== seq) return;
          const buckets = dataTable({ empty: 'Задолженности нет', columns: [
            { title: 'Срок просрочки', render: (b) => b.label },
            { title: 'Платежей', cls: 'r', render: (b) => b.payments },
            { title: 'Сумма, BYN', cls: 'r', render: (b) => money(b.amount) }] });
          buckets.set(r.buckets || []);
          const clients = dataTable({ empty: 'Задолженности нет', columns: [
            { title: 'Клиент', render: (c) => c.clientName },
            { title: 'Платежей', cls: 'r', render: (c) => c.payments },
            { title: 'Всего, BYN', cls: 'r', render: (c) => money(c.total) },
            { title: 'Просрочено, BYN', cls: 'r', render: (c) => h('span', { class: Number(c.overdue) > 0 ? 'neg' : '' }, money(c.overdue)) },
            { title: 'Макс. просрочка, дн.', cls: 'r', render: (c) => c.maxOverdueDays }] });
          clients.set(r.clients || []);
          ctx.setInfo((r.clients || []).length);
          body.append(
            kpis(kpi('Задолженность на ' + r.asOf, money(r.total), 'BYN'), kpi('В том числе просрочено', money(r.overdueTotal), 'BYN', Number(r.overdueTotal) > 0 ? 'neg' : '')),
            section('По срокам просрочки', buckets.el), section('По клиентам', clients.el));
        } catch (e) { fail(my, e); }
      },

      async products() {
        const f = st.f.products;
        const body = h('div');
        const bar = filterBar(monthFields, f, (v) => { st.f.products = v; show('products'); });
        clear(out).append(bar.el, body);
        ctx.setToolbar([]);
        const my = ++seq;
        try {
          const rows = await api.get('/api/reports/products', f);
          if (my !== seq) return;
          const t = dataTable({ empty: 'Продаж за период нет', columns: [
            { title: 'Артикул', render: (r) => r.sku },
            { title: 'Товар', render: (r) => r.name },
            { title: 'Количество', cls: 'r', render: (r) => num(r.quantity, 3) },
            { title: 'Выручка, BYN', cls: 'r', render: (r) => money(r.revenue) },
            { title: 'Себестоимость, BYN', cls: 'r', render: (r) => money(r.cogs) },
            { title: 'Маржа, BYN', cls: 'r', render: (r) => money(r.margin) },
            { title: 'Маржа, %', cls: 'r', render: (r) => h('span', { class: Number(r.marginPct) < 0 ? 'neg' : '' }, pct(r.marginPct)) }] });
          t.set(rows);
          ctx.setInfo(rows.length);
          body.append(t.el);
        } catch (e) { fail(my, e); }
      },

      async discounts() {
        const f = st.f.discounts;
        const body = h('div', { class: 'stack' });
        const bar = filterBar(monthFields, f, (v) => { st.f.discounts = v; show('discounts'); });
        clear(out).append(bar.el, body);
        ctx.setToolbar([]);
        const my = ++seq;
        try {
          const r = await api.get('/api/reports/discounts', f);
          if (my !== seq) return;
          ctx.setInfo(r.total);
          body.append(
            kpis(kpi('Заявок за период', String(r.total), `${r.from} — ${r.to}`),
              kpi('На рассмотрении', String(r.pending)), kpi('Одобрено', String(r.approved)), kpi('Отклонено', String(r.rejected)),
              kpi('Доля одобрения', pct(r.approvalRatePct), 'одобрено / решено'),
              kpi('Одобрено ниже порога', String(r.approvedBelowThreshold), 'с комментарием', r.approvedBelowThreshold > 0 ? 'neg' : '')),
            kpis(kpi('Средняя скидка', pct(r.avgDiscountPct)), kpi('Средняя прогнозная маржа', pct(r.avgProjectedMarginPct))));
        } catch (e) { fail(my, e); }
      },

      async profit() {
        const f = st.f.profit;
        ctx.setToolbar([]);
        ctx.setInfo(null);
        seq++;
        const form = buildForm([...monthFields,
          { name: 'rate', label: 'Годовая ставка', type: 'number', min: 0, max: 1, step: 0.01, placeholder: '0.18' }], f);
        const go = h('button', { class: 'btn primary', type: 'button', onclick: async () => {
          const v = form.get();
          if (!checkRate(v)) return;
          st.f.profit = v;
          csv('/api/reports/profitability.csv', v, 'profitability.csv')();
        } }, 'Скачать CSV');
        clear(out).append(section('Выгрузка рентабельности клиентов', h('div', { class: 'pad' }, form.el, h('div', { class: 'rowflex' }, go),
          note('Файл в кодировке UTF-8 с разделителем «;», открывается в Excel. Пустой период — три последних завершённых месяца.'))));
      }
    };

    function show(id) {
      st.tab = id;
      clear(nav);
      for (const t of TABS) nav.append(h('button', { class: 'btn' + (t.id === id ? ' primary' : ''), type: 'button', onclick: () => show(t.id) }, t.title));
      return views[id]();
    }
    await show(st.tab);
    return { reload: () => show(st.tab) };
  }
};
