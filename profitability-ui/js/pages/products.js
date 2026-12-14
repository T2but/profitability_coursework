import { api } from '../api.js';
import { h, createGrid, filterBar, formModal, confirmDialog, toast, money } from '../ui.js';

export default {
  id: 'products', title: 'Товары', module: 'accounting', roles: ['ADMIN', 'ANALYST', 'SALES'],

  async render(ctx) {
    const canEdit = ctx.can('ADMIN', 'ANALYST');
    const st = ctx.state;
    st.filters = st.filters || { q: '' };

    const grid = createGrid({
      sort: 'name,asc', empty: 'Товары не найдены',
      columns: [
        { title: 'Артикул', key: 'sku', render: (r) => r.sku },
        { title: 'Наименование', key: 'name', render: (r) => r.name },
        { title: 'Ед.', render: (r) => r.unit },
        { title: 'Себестоимость, BYN', key: 'unitCost', cls: 'r', render: (r) => money(r.unitCost) }
      ],
      actions: canEdit ? (r) => [
        { label: 'Изменить', onClick: () => edit(r) },
        { label: 'Удалить', danger: true, onClick: () => remove(r) }
      ] : undefined,
      onDouble: canEdit ? (r) => edit(r) : undefined,
      onLoaded: (d) => ctx.setInfo(d.totalElements),
      load: (p) => api.get('/api/products', { ...p, ...st.filters })
    });
    const bar = filterBar([{ name: 'q', label: 'Артикул или название', placeholder: 'Поиск' }], st.filters,
      (v) => { st.filters = v; grid.resetPage(); grid.reload(); });
    ctx.root.append(h('div', { class: 'ph' }, h('h1', null, 'Товары'), h('span', { class: 'sub' }, 'Справочник товаров и себестоимость')), bar.el, grid.el);

    const fields = [
      { name: 'sku', label: 'Артикул', required: true, maxlength: 40 },
      { name: 'unit', label: 'Единица измерения', maxlength: 20, placeholder: 'шт' },
      { name: 'name', label: 'Наименование', required: true, maxlength: 200, full: true },
      { name: 'unitCost', label: 'Себестоимость единицы, BYN', type: 'number', required: true, min: 0, step: 'any' }
    ];
    const body = (d) => ({ sku: d.sku, name: d.name, unit: d.unit, unitCost: d.unitCost });
    async function add() {
      const ok = await formModal({ title: 'Новый товар', fields, values: { unit: 'шт' }, submitLabel: 'Создать', onSubmit: (d) => api.post('/api/products', body(d)) });
      if (ok) { toast('Товар создан'); grid.reload(); }
    }
    async function edit(r) {
      const ok = await formModal({ title: 'Товар: ' + r.sku, fields, values: r, onSubmit: (d) => api.put('/api/products/' + r.id, body(d)) });
      if (ok) { toast('Изменения сохранены'); grid.reload(); }
    }
    async function remove(r) {
      if (!await confirmDialog(`Удалить товар «${r.name}»?`, { title: 'Удаление товара', okLabel: 'Удалить', danger: true })) return;
      try { await api.del('/api/products/' + r.id); toast('Товар удалён'); grid.reload(); } catch (e) { toast(e.message, true); }
    }
    ctx.setToolbar(canEdit ? [{ label: 'Добавить товар', primary: true, onClick: add }] : []);
    await grid.reload();
    return { reload: () => grid.reload() };
  }
};
