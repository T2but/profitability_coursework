import { api } from '../api.js';
import { h, clear, filterBar, money, num } from '../ui.js';
import { kpi, kpis, section, dataTable, barChart, pct, negCls, segTag, note, checkRate } from '../widgets.js';

const topColumns = [
  { title: 'Клиент', render: (r) => r.clientName },
  { title: 'Сегмент', cls: 'c', render: (r) => segTag(r.segment) },
  { title: 'Выручка, BYN', cls: 'r', render: (r) => money(r.revenue) },
  { title: 'Чистая прибыль, BYN', cls: 'r', render: (r) => h('span', { class: negCls(r.netProfit) }, money(r.netProfit)) },
  { title: 'Рентабельность', cls: 'r', render: (r) => h('span', { class: negCls(r.profitabilityPct) }, pct(r.profitabilityPct)) },
  { title: 'Класс', cls: 'c', render: (r) => segTag(r.abcClass) }
];

export default {
  id: 'dashboard', title: 'Панель', module: 'analysis', roles: ['ADMIN', 'ANALYST', 'SALES'],

  async render(ctx) {
    const st = ctx.state;
    st.filters = st.filters || { from: '', to: '', rate: '' };
    const sub = h('span', { class: 'sub' }, 'Сводка по портфелю');
    const out = h('div', { class: 'stack' });
    let seq = 0;

    const bar = filterBar([
      { name: 'from', label: 'Период с (месяц)', type: 'month', placeholder: 'гггг-мм' },
      { name: 'to', label: 'Период по (месяц)', type: 'month', placeholder: 'гггг-мм' },
      { name: 'rate', label: 'Годовая ставка', type: 'number', min: 0, max: 1, step: 0.01, placeholder: '0.18', hint: 'От 0 до 1; пусто — по умолчанию' }
    ], st.filters, (v) => { if (!checkRate(v)) return; st.filters = v; load(); });
    ctx.root.append(h('div', { class: 'ph' }, h('h1', null, 'Панель'), sub), bar.el, out);

    async function load() {
      const my = ++seq;
      clear(out).append(h('div', { class: 'banner info' }, 'Загрузка...'));
      try {
        const s = await api.get('/api/profitability/summary', st.filters);
        if (my !== seq) return;
        draw(s);
      } catch (e) {
        if (my !== seq) return;
        clear(out).append(h('div', { class: 'banner err' }, 'Не удалось получить сводку: ' + e.message));
        ctx.setInfo(null);
      }
    }

    function draw(s) {
      sub.textContent = `Период: ${s.from} — ${s.to}, ставка ${num(Number(s.annualRate) * 100, 2)} %`;
      ctx.setInfo(s.clientsCount);
      const counts = s.classCounts || {};
      const top = dataTable({ columns: topColumns, empty: 'Нет клиентов с выручкой за период' });
      const loss = dataTable({ columns: topColumns, empty: 'Убыточных клиентов нет' });
      top.set(s.topProfitable || []);
      loss.set(s.topLoss || []);
      clear(out).append(
        kpis(
          kpi('Выручка', money(s.revenue), 'BYN'),
          kpi('Валовая маржа', money(s.grossMargin), 'выручка − себестоимость − доставка'),
          kpi('Затраты ABC', money(s.abcCost), 'косвенные затраты по клиентам'),
          kpi('Стоимость дебиторки', money(s.receivablesCost), 'цена отсрочки платежей'),
          kpi('Чистая прибыль', money(s.netProfit), 'рентабельность ' + pct(s.profitabilityPct), negCls(s.netProfit) || 'pos'),
          kpi('Убыточные клиенты', String(s.lossClientsCount), 'из ' + s.clientsCount, s.lossClientsCount > 0 ? 'neg' : '')),
        h('div', { class: 'two' },
          section('Выручка и чистая прибыль по месяцам',
            barChart((s.monthly || []).map((m) => ({ label: m.month, a: Number(m.revenue), b: Number(m.netProfit) })))),
          section('Классы клиентов (Парето)',
            h('div', { class: 'cls' },
              ...['A', 'B', 'C'].map((c) => h('div', null, segTag(c), h('b', null, String(counts[c] ?? 0)), 'клиентов'))),
            h('div', { class: 'pad' }, note('A — клиенты, дающие первые 80 % положительной прибыли; B — следующие 15 %; C — остальные и убыточные.')))),
        section('Самые прибыльные клиенты', top.el),
        section('Убыточные клиенты', loss.el));
    }

    ctx.setToolbar([]);
    await load();
    return { reload: load };
  }
};
