import { api } from '../api.js';
import { h, createGrid, filterBar, formModal, confirmDialog, toast, date, dateTime, loadManagers, opts } from '../ui.js';

const SEGMENTS = [{ value: '', label: 'Все' }, { value: 'A', label: 'A' }, { value: 'B', label: 'B' }, { value: 'C', label: 'C' }];

export default {
  id: 'clients', title: 'Клиенты', module: 'accounting', roles: ['ADMIN', 'ANALYST', 'SALES'],

  async render(ctx) {
    const canEdit = ctx.can('ADMIN', 'SALES'), isAdmin = ctx.can('ADMIN');
    const st = ctx.state;
    st.filters = st.filters || { q: '', segment: '', active: '', managerId: '' };

    let managers = [];
    if (ctx.can('ADMIN', 'ANALYST')) {
      try { managers = await loadManagers(); } catch (e) { toast('Не удалось загрузить менеджеров: ' + e.message, true); }
    }
    const filterFields = [
      { name: 'q', label: 'Название или УНП', placeholder: 'Поиск' },
      { name: 'segment', label: 'Сегмент', type: 'select', options: SEGMENTS },
      { name: 'active', label: 'Статус', type: 'select', options: [{ value: '', label: 'Все' }, { value: 'true', label: 'Активные' }, { value: 'false', label: 'Отключённые' }] }
    ];
    if (managers.length) filterFields.push({ name: 'managerId', label: 'Менеджер', type: 'select', options: opts(managers, 'id', (m) => m.fullName, { value: '', label: 'Все' }) });

    const grid = createGrid({
      sort: 'name,asc',
      empty: 'Клиенты не найдены',
      columns: [
        { title: 'Название', key: 'name', render: (r) => r.name },
        { title: 'УНП', key: 'unp', render: (r) => r.unp },
        { title: 'Сегмент', key: 'segment', cls: 'c', render: (r) => h('span', { class: 'tag ' + r.segment }, r.segment) },
        { title: 'Отсрочка, дн.', cls: 'r', render: (r) => r.paymentTermsDays },
        { title: 'Менеджер', render: (r) => r.managerName },
        { title: 'Статус', render: (r) => h('span', { class: 'tag ' + (r.active ? 'ok' : 'off') }, r.active ? 'Активен' : 'Отключён') },
        { title: 'Создан', key: 'createdAt', render: (r) => dateTime(r.createdAt) }
      ],
      actions: (r) => [
        canEdit && { label: 'Изменить', onClick: () => edit(r) },
        isAdmin && { label: 'Удалить', danger: true, onClick: () => remove(r) }
      ].filter(Boolean),
      onDouble: canEdit ? (r) => edit(r) : undefined,
      onLoaded: (d) => ctx.setInfo(d.totalElements),
      load: (p) => api.get('/api/clients', { ...p, ...st.filters })
    });

    const bar = filterBar(filterFields, st.filters, (v) => { st.filters = v; grid.resetPage(); grid.reload(); });
    ctx.root.append(
      h('div', { class: 'ph' }, h('h1', null, 'Клиенты'), h('span', { class: 'sub' }, ctx.can('SALES') ? 'Показаны только ваши клиенты' : 'Справочник клиентов')),
      bar.el, grid.el);

    const fields = (isEdit) => {
      const f = [
        { name: 'name', label: 'Название', required: true, maxlength: 200, full: true },
        { name: 'unp', label: 'УНП', required: true, pattern: '\\d{9}', patternMessage: 'УНП состоит из 9 цифр', hint: '9 цифр', maxlength: 9, inputmode: 'numeric' },
        { name: 'segment', label: 'Сегмент', type: 'select', required: true, options: SEGMENTS.slice(1) },
        { name: 'paymentTermsDays', label: 'Отсрочка платежа, дней', type: 'number', required: true, min: 0, max: 365, step: 1 }
      ];
      if (isAdmin) f.push({ name: 'managerId', label: 'Менеджер', type: 'select', required: !isEdit, options: opts(managers, 'id', (m) => m.fullName, { value: '', label: 'Выберите' }) });
      if (isEdit) f.push({ name: 'active', label: 'Клиент активен', type: 'checkbox', full: true });
      return f;
    };
    const toBody = (d) => ({
      name: d.name, unp: d.unp, segment: d.segment, paymentTermsDays: d.paymentTermsDays,
      managerId: d.managerId ? Number(d.managerId) : null, active: d.active
    });
    async function add() {
      if (isAdmin && !managers.length) { try { managers = await loadManagers(); } catch (e) { toast(e.message, true); return; } }
      const ok = await formModal({
        title: 'Новый клиент', fields: fields(false), values: { segment: 'C', paymentTermsDays: 14 }, submitLabel: 'Создать',
        onSubmit: (d) => { const b = toBody(d); delete b.active; return api.post('/api/clients', b); }
      });
      if (ok) { toast('Клиент создан'); grid.reload(); }
    }
    async function edit(r) {
      const ok = await formModal({
        title: 'Клиент: ' + r.name, fields: fields(true), values: { ...r, managerId: r.managerId },
        onSubmit: (d) => api.put('/api/clients/' + r.id, toBody(d))
      });
      if (ok) { toast('Изменения сохранены'); grid.reload(); }
    }
    async function remove(r) {
      if (!await confirmDialog(`Удалить клиента «${r.name}»? Операция необратима.`, { title: 'Удаление клиента', okLabel: 'Удалить', danger: true })) return;
      try { await api.del('/api/clients/' + r.id); toast('Клиент удалён'); grid.reload(); } catch (e) { toast(e.message, true); }
    }

    ctx.setToolbar(canEdit ? [{ label: 'Добавить клиента', primary: true, onClick: add }] : []);
    await grid.reload();
    return { reload: () => grid.reload() };
  }
};
