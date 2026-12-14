import { api } from '../api.js';
import { h, filterBar, openModal, toast, money, round2 } from '../ui.js';
import { dataTable, kv, pct, negCls, segTag, section, checkRate } from '../widgets.js';

export default {
  id: 'profitability', title: 'Рентабельность клиентов', module: 'analysis', roles: ['ADMIN', 'ANALYST', 'SALES'],

  async render(ctx) {
    const st = ctx.state;
    st.filters = st.filters || { from: '', to: '', rate: '', q: '', abcClass: '', onlyLoss: '' };
    st.sort = st.sort || 'netProfit,desc';
    const [sk, sd] = st.sort.split(',');
    let seq = 0;

    const money0 = (v) => h('span', { class: negCls(v) }, money(v));
    const table = dataTable({
      sort: { key: sk, dir: sd }, empty: 'Нет данных за период',
      onSort: (s) => { st.sort = s; load(); },
      onDouble: (r) => detail(r),
      columns: [
        { title: 'Клиент', key: 'name', render: (r) => r.clientName },
        { title: 'Сегмент', cls: 'c', render: (r) => segTag(r.segment) },
        { title: 'Выручка', key: 'revenue', cls: 'r', render: (r) => money(r.revenue) },
        { title: 'Себестоимость', cls: 'r', render: (r) => money(r.cogs) },
        { title: 'Доставка', cls: 'r', render: (r) => money(r.delivery) },
        { title: 'Валовая маржа', key: 'grossMargin', cls: 'r', render: (r) => money0(r.grossMargin) },
        { title: 'Затраты ABC', key: 'abcCost', cls: 'r', render: (r) => money(r.abcCost) },
        { title: 'Дебиторка', cls: 'r', render: (r) => money(r.receivablesCost) },
        { title: 'Чистая прибыль', key: 'netProfit', cls: 'r', render: (r) => money0(r.netProfit) },
        { title: 'Рентаб., %', key: 'profitabilityPct', cls: 'r', render: (r) => h('span', { class: negCls(r.profitabilityPct) }, pct(r.profitabilityPct)) },
        { title: 'Класс', cls: 'c', render: (r) => segTag(r.abcClass) }
      ],
      actions: (r) => [{ label: 'Подробно', onClick: () => detail(r) }]
    });
    const bar = filterBar([
      { name: 'from', label: 'Период с (месяц)', type: 'month', placeholder: 'гггг-мм' },
      { name: 'to', label: 'Период по (месяц)', type: 'month', placeholder: 'гггг-мм' },
      { name: 'rate', label: 'Годовая ставка', type: 'number', min: 0, max: 1, step: 0.01, placeholder: '0.18' },
      { name: 'q', label: 'Клиент', placeholder: 'Название' },
      { name: 'abcClass', label: 'Класс', type: 'select', options: [{ value: '', label: 'Все' }, { value: 'A', label: 'A' }, { value: 'B', label: 'B' }, { value: 'C', label: 'C' }] },
      { name: 'onlyLoss', label: 'Клиенты', type: 'select', options: [{ value: '', label: 'Все' }, { value: 'true', label: 'Только убыточные' }] }
    ], st.filters, (v) => { if (!checkRate(v)) return; st.filters = v; load(); });
    const sub = h('span', { class: 'sub' }, 'Расчёт по заказам, платежам и распределённым затратам');
    ctx.root.append(h('div', { class: 'ph' }, h('h1', null, 'Рентабельность клиентов'), sub), bar.el, table.el);

    const period = () => ({ from: st.filters.from, to: st.filters.to, rate: st.filters.rate });

    async function load() {
      const my = ++seq;
      try {
        const rows = await api.get('/api/profitability/clients', { ...st.filters, sort: st.sort });
        if (my !== seq) return;
        const sum = (k) => round2(rows.reduce((a, r) => a + Number(r[k] || 0), 0));
        const rev = sum('revenue'), net = sum('netProfit');
        table.set(rows, ['Итого', '', money(rev), money(sum('cogs')), money(sum('delivery')), money(sum('grossMargin')),
          money(sum('abcCost')), money(sum('receivablesCost')), money(net), rev > 0 ? pct(round2(net / rev * 100)) : '', '']);
        ctx.setInfo(rows.length);
      } catch (e) { if (my === seq) toast('Не удалось загрузить рентабельность: ' + e.message, true); }
    }

    async function detail(r) {
      let d;
      try { d = await api.get('/api/profitability/clients/' + r.clientId, period()); } catch (e) { toast(e.message, true); return; }
      const t = d.total;
      const months = dataTable({
        empty: 'Нет данных по месяцам',
        columns: [
          { title: 'Месяц', render: (m) => m.month },
          { title: 'Выручка, BYN', cls: 'r', render: (m) => money(m.revenue) },
          { title: 'Чистая прибыль, BYN', cls: 'r', render: (m) => money0(m.netProfit) }
        ]
      });
      months.set(d.monthly || []);
      openModal({
        title: 'Рентабельность: ' + t.clientName, wide: true,
        body: h('div', { class: 'stack' },
          section('Расчёт чистой прибыли', h('div', { class: 'pad' }, kv([
            ['Класс по Парето', segTag(t.abcClass)],
            ['Выручка, BYN', money(t.revenue)],
            ['Себестоимость, BYN', money(t.cogs)],
            ['Доставка, BYN', money(t.delivery)],
            ['Валовая маржа, BYN', money0(t.grossMargin)],
            ['Затраты ABC, BYN', money(t.abcCost)],
            ['Стоимость дебиторки, BYN', money(t.receivablesCost)],
            ['Чистая прибыль, BYN', h('b', { class: negCls(t.netProfit) }, money(t.netProfit))],
            ['Рентабельность', pct(t.profitabilityPct)]
          ]))),
          section('Динамика по месяцам', months.el)),
        buttons: [{ label: 'Закрыть', onClick: (b, m) => m.close() }]
      });
    }

    ctx.setToolbar([{ label: 'Экспорт CSV', onClick: async () => {
      try { await api.download('/api/reports/profitability.csv', period(), 'profitability.csv'); }
      catch (e) { toast(e.message, true); }
    } }]);
    await load();
    return { reload: load };
  }
};
