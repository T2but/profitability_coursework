import { api } from '../api.js';
import { h, createGrid, filterBar, formModal, toast, money, date, today, loadClientOptions, opts, PAY_STATUS } from '../ui.js';

const STATUS_CLASS = { PAID: 'ok', UNPAID: 'off', OVERDUE: 'bad' };

export default {
  id: 'payments', title: 'Платежи', module: 'accounting', roles: ['ADMIN', 'ANALYST', 'SALES'],

  async render(ctx) {
    const canPay = ctx.can('ADMIN', 'ANALYST');
    const st = ctx.state;
    st.filters = st.filters || { clientId: '', status: '', orderId: '' };

    let clients = [];
    try { clients = await loadClientOptions(); } catch (e) { toast('Не удалось загрузить клиентов: ' + e.message, true); }

    const grid = createGrid({
      sort: 'dueDate,asc', empty: 'Платежи не найдены',
      columns: [
        { title: '№', key: 'id', cls: 'r', render: (r) => r.id },
        { title: 'Заказ', cls: 'r', render: (r) => r.orderId },
        { title: 'Клиент', render: (r) => r.clientName },
        { title: 'Сумма, BYN', key: 'amount', cls: 'r', render: (r) => money(r.amount) },
        { title: 'Срок оплаты', key: 'dueDate', render: (r) => date(r.dueDate) },
        { title: 'Дата оплаты', key: 'paidDate', render: (r) => date(r.paidDate) },
        { title: 'Статус', render: (r) => h('span', { class: 'tag ' + STATUS_CLASS[r.status] }, PAY_STATUS[r.status] || r.status) },
        { title: 'Просрочка, дн.', cls: 'r', render: (r) => (r.overdueDays > 0 ? h('span', { class: r.status === 'OVERDUE' ? 'neg' : '' }, r.overdueDays) : '') }
      ],
      actions: (r) => (canPay && r.status !== 'PAID' ? [{ label: 'Отметить оплату', onClick: () => pay(r) }] : []),
      onLoaded: (d) => ctx.setInfo(d.totalElements),
      load: (p) => api.get('/api/payments', { ...p, ...st.filters })
    });
    const bar = filterBar([
      { name: 'clientId', label: 'Клиент', type: 'select', options: opts(clients, 'id', (c) => c.name, { value: '', label: 'Все' }) },
      { name: 'status', label: 'Статус', type: 'select', options: [{ value: '', label: 'Все' }, ...Object.entries(PAY_STATUS).map(([value, label]) => ({ value, label }))] },
      { name: 'orderId', label: 'Номер заказа', type: 'number', min: 1, step: 1 }
    ], st.filters, (v) => { st.filters = v; grid.resetPage(); grid.reload(); });
    ctx.root.append(h('div', { class: 'ph' }, h('h1', null, 'Платежи'), h('span', { class: 'sub' }, 'Платежи по отгруженным заказам')), bar.el, grid.el);

    async function pay(r) {
      const info = h('div', { class: 'banner info' }, `Заказ № ${r.orderId}, ${r.clientName}. Сумма ${money(r.amount)} BYN, срок оплаты ${date(r.dueDate)}.`);
      const ok = await formModal({
        title: 'Регистрация оплаты', submitLabel: 'Зарегистрировать', extra: info,
        fields: [{ name: 'paidDate', label: 'Дата поступления', type: 'date', required: true }],
        values: { paidDate: today() },
        onSubmit: (d) => api.post('/api/payments/' + r.id + '/pay', { paidDate: d.paidDate })
      });
      if (ok) { toast('Оплата зарегистрирована'); grid.reload(); }
    }
    ctx.setToolbar([]);
    await grid.reload();
    return { reload: () => grid.reload() };
  }
};
