import { api } from '../api.js';
import { h, clear, createGrid, filterBar, openModal, confirmDialog, toast, money, num, date, today, round2,
  loadClientOptions, loadProductOptions, opts, ORDER_STATUS } from '../ui.js';

const STATUS_CLASS = { NEW: 'off', SHIPPED: 'warn', PAID: 'ok', CANCELLED: 'bad' };
const statusTag = (s) => h('span', { class: 'tag ' + STATUS_CLASS[s] }, ORDER_STATUS[s] || s);

export default {
  id: 'orders', title: 'Заказы', module: 'accounting', roles: ['ADMIN', 'ANALYST', 'SALES'],

  async render(ctx) {
    const canEdit = ctx.can('ADMIN', 'SALES');
    const st = ctx.state;
    st.filters = st.filters || { clientId: '', status: '', from: '', to: '' };

    let clients = [];
    try { clients = await loadClientOptions(); } catch (e) { toast('Не удалось загрузить клиентов: ' + e.message, true); }

    const grid = createGrid({
      sort: 'date,desc', empty: 'Заказы не найдены',
      columns: [
        { title: '№', key: 'id', cls: 'r', render: (r) => r.id },
        { title: 'Дата', key: 'date', render: (r) => date(r.orderDate) },
        { title: 'Клиент', key: 'client', render: (r) => r.clientName },
        { title: 'Статус', key: 'status', render: (r) => statusTag(r.status) },
        { title: 'Сумма, BYN', cls: 'r', render: (r) => money(r.total) },
        { title: 'Доставка, BYN', cls: 'r', render: (r) => money(r.deliveryCost) },
        { title: 'Номер в ERP', render: (r) => r.externalId || '' }
      ],
      actions: (r) => [{ label: 'Открыть', onClick: () => view(r.id) }],
      onDouble: (r) => view(r.id),
      onLoaded: (d) => ctx.setInfo(d.totalElements),
      load: (p) => api.get('/api/orders', { ...p, ...st.filters })
    });
    const bar = filterBar([
      { name: 'clientId', label: 'Клиент', type: 'select', options: opts(clients, 'id', (c) => c.name, { value: '', label: 'Все' }) },
      { name: 'status', label: 'Статус', type: 'select', options: [{ value: '', label: 'Все' }, ...Object.entries(ORDER_STATUS).map(([value, label]) => ({ value, label }))] },
      { name: 'from', label: 'Дата с', type: 'date' },
      { name: 'to', label: 'Дата по', type: 'date' }
    ], st.filters, (v) => { st.filters = v; grid.resetPage(); grid.reload(); });
    ctx.root.append(h('div', { class: 'ph' }, h('h1', null, 'Заказы'), h('span', { class: 'sub' }, 'Отгрузка создаёт платёж по условиям отсрочки клиента')), bar.el, grid.el);

    // ---------- просмотр заказа ----------
    async function view(id) {
      let o;
      try { o = await api.get('/api/orders/' + id); } catch (e) { toast(e.message, true); return; }
      const items = h('table', null,
        h('thead', null, h('tr', null, ...['Артикул', 'Товар', 'Кол-во', 'Цена', 'Скидка, %', 'Сумма'].map((t, i) => h('th', { class: i >= 2 ? 'r' : '' }, t)))),
        h('tbody', null, ...o.items.map((i) => h('tr', null,
          h('td', null, i.productSku), h('td', null, i.productName), h('td', { class: 'r' }, num(i.quantity)),
          h('td', { class: 'r' }, money(i.price)), h('td', { class: 'r' }, num(i.discountPct, 2)), h('td', { class: 'r' }, money(i.lineTotal))))));
      const body = h('div', { style: 'display:flex;flex-direction:column;gap:12px' },
        h('dl', { class: 'kv' },
          h('dt', null, 'Клиент'), h('dd', null, o.clientName),
          h('dt', null, 'Дата заказа'), h('dd', null, date(o.orderDate)),
          h('dt', null, 'Статус'), h('dd', null, statusTag(o.status)),
          h('dt', null, 'Доставка, BYN'), h('dd', null, money(o.deliveryCost)),
          o.externalId ? [h('dt', null, 'Номер в ERP'), h('dd', null, o.externalId)] : null),
        h('div', { class: 'box' }, h('div', { class: 'tbl-wrap' }, items)),
        h('div', { class: 'total' }, h('span', null, 'Итого по строкам:'), h('span', null, money(o.total) + ' BYN')));
      const btns = [{ label: 'Закрыть', onClick: (b, m) => m.close() }];
      if (canEdit && o.status === 'NEW') {
        btns.push({ label: 'Изменить', onClick: (b, m) => { m.close(); edit(o); } });
        btns.push({ label: 'Отгрузить', primary: true, onClick: (b, m) => act(m, 'ship', o, `Отгрузить заказ № ${o.id}? Будет создан платёж на сумму ${money(o.total)} BYN.`, 'Заказ отгружен, платёж создан') });
      }
      if (canEdit && (o.status === 'NEW' || o.status === 'SHIPPED')) {
        btns.push({ label: 'Отменить заказ', danger: true, onClick: (b, m) => act(m, 'cancel', o, `Отменить заказ № ${o.id}?`, 'Заказ отменён') });
      }
      openModal({ title: 'Заказ № ' + o.id, body, wide: true, buttons: btns });
    }
    async function act(modal, action, o, question, done) {
      if (!await confirmDialog(question, { okLabel: 'Да' })) return;
      try {
        await api.post(`/api/orders/${o.id}/${action}`);
        modal.close(); toast(done); grid.reload();
      } catch (e) { toast(e.message, true); }
    }

    // ---------- форма заказа ----------
    async function openForm(existing) {
      let cl, pr;
      try { [cl, pr] = await Promise.all([loadClientOptions({ activeOnly: true }), loadProductOptions()]); } catch (e) { toast(e.message, true); return; }
      if (!cl.length) { toast('Нет активных клиентов для оформления заказа', true); return; }
      if (!pr.length) { toast('Справочник товаров пуст', true); return; }
      const prodById = new Map(pr.map((p) => [String(p.id), p]));

      const banner = h('div', { class: 'banner err', role: 'alert', hidden: true });
      const clientSel = h('select', null, h('option', { value: '' }, 'Выберите клиента'), ...cl.map((c) => h('option', { value: c.id }, c.name)));
      const dateIn = h('input', { type: 'date', value: existing ? existing.orderDate : today() });
      const delivIn = h('input', { type: 'number', min: 0, step: 'any', value: existing ? existing.deliveryCost : 0 });
      if (existing) clientSel.value = String(existing.clientId);
      const tbody = h('tbody');
      const totalEl = h('span', null, '0,00 BYN');
      const rows = [];

      function recalc() {
        let sum = 0;
        for (const r of rows) {
          const q = Number(r.qty.value), p = Number(r.price.value), d = Number(r.disc.value || 0);
          const line = r.qty.value === '' || r.price.value === '' ? 0 : round2(q * p * (1 - d / 100));
          r.line.textContent = money(line); sum += line;
          const pr0 = prodById.get(r.prod.value);
          r.cost.textContent = pr0 ? money(pr0.unitCost) : '';
        }
        totalEl.textContent = money(round2(sum)) + ' BYN';
      }
      function addRow(it) {
        const prod = h('select', null, h('option', { value: '' }, 'Выберите товар'), ...pr.map((p) => h('option', { value: p.id }, `${p.sku} - ${p.name}`)));
        const qty = h('input', { class: 'num', type: 'number', min: 0.001, step: 'any' });
        const price = h('input', { class: 'num', type: 'number', min: 0, step: 'any' });
        const disc = h('input', { class: 'num', type: 'number', min: 0, max: 100, step: 'any', placeholder: '0' });
        const cost = h('td', { class: 'r mute' }), line = h('td', { class: 'r' });
        if (it) { prod.value = String(it.productId); qty.value = it.quantity; price.value = it.price; disc.value = it.discountPct || ''; }
        const row = { prod, qty, price, disc, cost, line };
        const tr = h('tr', null, h('td', null, prod), h('td', null, qty), h('td', null, price), h('td', null, disc), cost, line,
          h('td', { class: 'del' }, h('button', { class: 'btn sm', type: 'button', 'aria-label': 'Удалить строку', onclick: () => { rows.splice(rows.indexOf(row), 1); tr.remove(); recalc(); } }, 'Удалить')));
        for (const e of [prod, qty, price, disc]) e.addEventListener('input', recalc);
        rows.push(row); tbody.append(tr); recalc();
      }
      if (existing) existing.items.forEach(addRow); else addRow();

      const items = h('table', { class: 'items' },
        h('thead', null, h('tr', null, h('th', null, 'Товар'), h('th', null, 'Количество'), h('th', null, 'Цена, BYN'), h('th', null, 'Скидка, %'),
          h('th', { class: 'r' }, 'Себест.'), h('th', { class: 'r' }, 'Сумма'), h('th'))), tbody);
      const body = h('div', { style: 'display:flex;flex-direction:column;gap:12px' }, banner,
        h('div', { class: 'fgrid' },
          h('label', { class: 'fld full' }, 'Клиент *', clientSel),
          h('label', { class: 'fld' }, 'Дата заказа *', dateIn),
          h('label', { class: 'fld' }, 'Стоимость доставки, BYN', delivIn)),
        h('div', { class: 'box' }, h('div', { class: 'tbl-wrap' }, items)),
        h('div', null, h('button', { class: 'btn', type: 'button', onclick: () => addRow() }, 'Добавить строку')),
        h('div', { class: 'total' }, h('span', null, 'Итого по строкам:'), totalEl));

      function collect() {
        const errs = [];
        if (!clientSel.value) errs.push('Выберите клиента.');
        if (!dateIn.value) errs.push('Укажите дату заказа.');
        const dv = delivIn.value === '' ? 0 : Number(delivIn.value);
        if (dv < 0) errs.push('Стоимость доставки не может быть отрицательной.');
        if (!rows.length) errs.push('Добавьте хотя бы одну строку.');
        const lines = rows.map((r, i) => {
          const n = i + 1;
          if (!r.prod.value) errs.push(`Строка ${n}: выберите товар.`);
          if (r.qty.value === '' || Number(r.qty.value) < 0.001) errs.push(`Строка ${n}: количество должно быть не меньше 0,001.`);
          if (r.price.value === '' || Number(r.price.value) < 0) errs.push(`Строка ${n}: укажите цену (не меньше 0).`);
          const d = r.disc.value === '' ? 0 : Number(r.disc.value);
          if (d < 0 || d > 100) errs.push(`Строка ${n}: скидка от 0 до 100 %.`);
          return { productId: Number(r.prod.value), quantity: Number(r.qty.value), price: Number(r.price.value), discountPct: d };
        });
        const dup = new Set(); lines.forEach((l) => { if (l.productId) { if (dup.has(l.productId)) errs.push('Один и тот же товар указан в нескольких строках.'); dup.add(l.productId); } });
        return { errs: [...new Set(errs)], body: { clientId: Number(clientSel.value), orderDate: dateIn.value, deliveryCost: dv, items: lines } };
      }
      let busy = false;
      const m = openModal({
        title: existing ? 'Изменение заказа № ' + existing.id : 'Новый заказ', body, wide: true,
        buttons: [
          { label: 'Отмена', onClick: (b, mm) => mm.close() },
          { label: existing ? 'Сохранить' : 'Создать', primary: true, onClick: async (btn, mm) => {
            if (busy) return;
            const { errs, body: req } = collect();
            if (errs.length) { banner.hidden = false; clear(banner).append(...errs.flatMap((e) => [e, h('br')]).slice(0, -1)); return; }
            banner.hidden = true; busy = true; btn.disabled = true;
            try {
              if (existing) await api.put('/api/orders/' + existing.id, req); else await api.post('/api/orders', req);
              mm.close(); toast(existing ? 'Заказ изменён' : 'Заказ создан'); grid.reload();
            } catch (e) {
              const extra = Object.entries(e.fieldErrors || {}).map(([k, v]) => `${k}: ${v}`);
              banner.hidden = false; banner.textContent = [e.message, ...extra].join('. ');
            } finally { busy = false; btn.disabled = false; }
          } }
        ]
      });
      return m;
    }
    const edit = (o) => openForm(o);

    ctx.setToolbar(canEdit ? [{ label: 'Создать заказ', primary: true, onClick: () => openForm(null) }] : []);
    await grid.reload();
    return { reload: () => grid.reload() };
  }
};
