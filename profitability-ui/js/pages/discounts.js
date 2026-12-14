import { api } from '../api.js';
import { h, clear, buildForm, createGrid, filterBar, formModal, toast, money, dateTime, loadClientOptions, loadProductOptions, opts } from '../ui.js';
import { section, dataTable, kv, tag, pct, negCls } from '../widgets.js';

const STATUS = { PENDING: 'На рассмотрении', APPROVED: 'Одобрена', REJECTED: 'Отклонена' };
const STATUS_CLASS = { PENDING: 'warn', APPROVED: 'ok', REJECTED: 'bad' };
const REC = { APPROVE: 'Одобрить', REJECT: 'Отклонить' };
const REC_CLASS = { APPROVE: 'ok', REJECT: 'bad' };

export default {
  id: 'discounts', title: 'Скидки', module: 'analysis', roles: ['ADMIN', 'ANALYST', 'SALES'],

  async render(ctx) {
    const canCreate = ctx.can('ADMIN', 'SALES'), canDecide = ctx.can('ADMIN', 'ANALYST');
    const st = ctx.state;
    st.filters = st.filters || { status: '', clientId: '' };

    let clients = [], products = [];
    try { [clients, products] = await Promise.all([loadClientOptions({ activeOnly: true }), loadProductOptions()]); }
    catch (e) { toast('Не удалось загрузить справочники: ' + e.message, true); }

    // ----- симулятор -----
    const form = buildForm([
      { name: 'clientId', label: 'Клиент', type: 'select', required: true, options: opts(clients, 'id', (c) => c.name, { value: '', label: 'Выберите' }) },
      { name: 'productId', label: 'Товар', type: 'select', required: true, options: opts(products, 'id', (p) => `${p.sku} — ${p.name}`, { value: '', label: 'Выберите' }) },
      { name: 'discountPct', label: 'Скидка, %', type: 'number', required: true, min: 0, max: 100, step: 'any' },
      { name: 'basePrice', label: 'Цена до скидки, BYN', type: 'number', min: 0.01, step: 'any', hint: 'Пусто — цена последней продажи' }
    ], {}, { onEnter: () => simulate() });
    const simOut = h('div', { class: 'stack' });
    const payload = () => {
      const d = form.get();
      return { clientId: Number(d.clientId), productId: Number(d.productId), discountPct: d.discountPct, basePrice: d.basePrice };
    };
    async function simulate() {
      if (!form.validate()) return;
      try {
        const s = await api.post('/api/discounts/simulate', payload());
        draw(s);
      } catch (e) { clear(simOut); form.showServerError(e); }
    }
    function draw(s) {
      const curve = dataTable({
        empty: 'Нет данных',
        columns: [
          { title: 'Скидка, %', cls: 'r', render: (p) => pct(p.discountPct) },
          { title: 'Цена со скидкой, BYN', cls: 'r', render: (p) => money(p.priceAfterDiscount) },
          { title: 'Маржа, %', cls: 'r', render: (p) => h('span', { class: Number(p.marginPct) < Number(s.thresholdPct) ? 'neg' : 'pos' }, pct(p.marginPct)) }
        ]
      });
      curve.set(s.curve || []);
      form.banner.hidden = true;
      clear(simOut).append(h('div', { class: 'two' },
        section('Результат для ' + pct(s.discountPct), h('div', { class: 'pad' }, kv([
          ['Товар', s.productName],
          ['Цена до скидки, BYN', money(s.basePrice)],
          ['Себестоимость, BYN', money(s.unitCost)],
          ['Цена со скидкой, BYN', money(s.priceAfterDiscount)],
          ['Прогнозная маржа', h('b', { class: negCls(s.marginPct) }, pct(s.marginPct))],
          ['Порог маржи', pct(s.thresholdPct)],
          ['Рекомендация', tag(REC[s.recommendation] || s.recommendation, REC_CLASS[s.recommendation])],
          ['Максимальная скидка', h('b', null, pct(s.maxDiscountPct))]
        ]))),
        section('Кривая «скидка — маржа» (красным — ниже порога)', curve.el)));
    }
    async function submitRequest() {
      if (!form.validate()) return;
      try {
        await api.post('/api/discounts', payload());
        toast('Заявка подана');
        grid.reload();
      } catch (e) { form.showServerError(e); }
    }
    const simBtns = h('div', { class: 'rowflex' },
      h('button', { class: 'btn primary', type: 'button', onclick: simulate }, 'Рассчитать'),
      canCreate ? h('button', { class: 'btn', type: 'button', onclick: submitRequest }, 'Подать заявку на эту скидку') : null);

    // ----- заявки -----
    const grid = createGrid({
      sort: 'createdAt,desc', empty: 'Заявок нет',
      columns: [
        { title: '№', key: 'id', cls: 'r', render: (r) => r.id },
        { title: 'Клиент', render: (r) => r.clientName },
        { title: 'Товар', render: (r) => `${r.productSku} ${r.productName}` },
        { title: 'Скидка', key: 'discount', cls: 'r', render: (r) => pct(r.discountPct) },
        { title: 'Прогноз. маржа', key: 'margin', cls: 'r', render: (r) => h('span', { class: negCls(r.projectedMarginPct) }, pct(r.projectedMarginPct)) },
        { title: 'Порог', cls: 'r', render: (r) => pct(r.thresholdPct) },
        { title: 'Рекомендация', render: (r) => tag(REC[r.recommendation] || r.recommendation, REC_CLASS[r.recommendation]) },
        { title: 'Статус', key: 'status', render: (r) => tag(STATUS[r.status] || r.status, STATUS_CLASS[r.status]) },
        { title: 'Автор', render: (r) => r.requestedByName },
        { title: 'Решил', render: (r) => r.decidedByName },
        { title: 'Создана', key: 'createdAt', render: (r) => dateTime(r.createdAt) },
        { title: 'Комментарий', render: (r) => r.comment }
      ],
      actions: (r) => (canDecide && r.status === 'PENDING'
        ? [{ label: 'Одобрить', onClick: () => decide(r, true) }, { label: 'Отклонить', danger: true, onClick: () => decide(r, false) }] : []),
      onLoaded: (d) => ctx.setInfo(d.totalElements),
      load: (p) => api.get('/api/discounts', { ...p, ...st.filters })
    });
    const bar = filterBar([
      { name: 'status', label: 'Статус', type: 'select', options: [{ value: '', label: 'Все' }, ...Object.entries(STATUS).map(([value, label]) => ({ value, label }))] },
      { name: 'clientId', label: 'Клиент', type: 'select', options: opts(clients, 'id', (c) => c.name, { value: '', label: 'Все' }) }
    ], st.filters, (v) => { st.filters = v; grid.resetPage(); grid.reload(); });

    async function decide(r, approve) {
      const low = Number(r.projectedMarginPct) < Number(r.thresholdPct);
      const required = !approve || low;
      const info = h('div', { class: 'banner info' },
        `${r.clientName}, ${r.productName}: скидка ${pct(r.discountPct)}, прогнозная маржа ${pct(r.projectedMarginPct)} при пороге ${pct(r.thresholdPct)}.`
        + (approve && low ? ' Маржа ниже порога — комментарий обязателен.' : '')
        + (approve && Number(r.projectedMarginPct) < 0 ? ' При отрицательной марже одобрить может только администратор.' : ''));
      const ok = await formModal({
        title: (approve ? 'Одобрение' : 'Отклонение') + ' заявки № ' + r.id, submitLabel: approve ? 'Одобрить' : 'Отклонить', extra: info,
        fields: [{ name: 'comment', label: 'Комментарий', required, maxlength: 1000, full: true }],
        onSubmit: (d) => api.post(`/api/discounts/${r.id}/${approve ? 'approve' : 'reject'}`, { comment: d.comment })
      });
      if (ok) { toast(approve ? 'Заявка одобрена' : 'Заявка отклонена'); grid.reload(); }
    }

    ctx.root.append(
      h('div', { class: 'ph' }, h('h1', null, 'Скидки'), h('span', { class: 'sub' }, 'Контроль маржи при согласовании скидок')),
      section('Симулятор скидки', h('div', { class: 'pad' }, form.banner, form.el, simBtns, simOut)),
      h('h1', null, 'Заявки на скидку'), bar.el, grid.el);

    ctx.setToolbar([]);
    await grid.reload();
    return { reload: () => grid.reload() };
  }
};
