import { api } from '../api.js';
import { h, formModal, toast, dateTime, ROLE_NAMES } from '../ui.js';
import { dataTable, tag } from '../widgets.js';

const roleOptions = Object.entries(ROLE_NAMES).map(([value, label]) => ({ value, label }));

export default {
  id: 'users', title: 'Пользователи', module: 'admin', roles: ['ADMIN'],

  async render(ctx) {
    let seq = 0;
    const table = dataTable({
      empty: 'Пользователей нет',
      columns: [
        { title: 'Логин', render: (u) => u.login },
        { title: 'ФИО', render: (u) => u.fullName },
        { title: 'Роль', render: (u) => ROLE_NAMES[u.role] || u.role },
        { title: 'Статус', render: (u) => tag(u.active ? 'Активен' : 'Отключён', u.active ? 'ok' : 'off') },
        { title: 'Создан', render: (u) => dateTime(u.createdAt) }
      ],
      actions: (u) => [{ label: 'Изменить', onClick: () => edit(u) }],
      onDouble: (u) => edit(u)
    });
    ctx.root.append(h('div', { class: 'ph' }, h('h1', null, 'Пользователи'),
      h('span', { class: 'sub' }, 'Учётные записи и роли. Удаления нет: пользователя можно только отключить')), table.el);

    async function load() {
      const my = ++seq;
      try {
        const rows = await api.get('/api/users');
        if (my !== seq) return;
        table.set(rows);
        ctx.setInfo(rows.length);
      } catch (e) { if (my === seq) toast('Не удалось загрузить пользователей: ' + e.message, true); }
    }

    async function add() {
      const ok = await formModal({
        title: 'Новый пользователь', submitLabel: 'Создать', values: { role: 'SALES' },
        fields: [
          { name: 'login', label: 'Логин', required: true, minlength: 3, maxlength: 50, hint: '3–50 символов' },
          { name: 'password', label: 'Пароль', type: 'password', required: true, minlength: 8, maxlength: 72, hint: '8–72 символа' },
          { name: 'fullName', label: 'ФИО', required: true, maxlength: 150, full: true },
          { name: 'role', label: 'Роль', type: 'select', required: true, options: roleOptions, full: true }
        ],
        onSubmit: (d) => api.post('/api/users', { login: d.login, password: d.password, fullName: d.fullName, role: d.role })
      });
      if (ok) { toast('Пользователь создан'); load(); }
    }
    async function edit(u) {
      const self = u.login === ctx.session.login;
      const ok = await formModal({
        title: 'Пользователь: ' + u.login, values: u,
        fields: [
          { name: 'fullName', label: 'ФИО', required: true, maxlength: 150, full: true },
          { name: 'role', label: 'Роль', type: 'select', required: true, options: roleOptions },
          { name: 'newPassword', label: 'Новый пароль', type: 'password', minlength: 8, maxlength: 72, hint: 'Пусто — не менять' },
          { name: 'active', label: 'Пользователь активен', type: 'checkbox', full: true }
        ],
        onSubmit: async (d) => {
          if (self && (!d.active || d.role !== u.role)) throw new Error('Нельзя отключить себя или сменить свою роль: можно потерять доступ.');
          return api.put('/api/users/' + u.id, { fullName: d.fullName, role: d.role, active: d.active, newPassword: d.newPassword });
        }
      });
      if (ok) { toast('Изменения сохранены'); load(); }
    }

    ctx.setToolbar([{ label: 'Добавить пользователя', primary: true, onClick: add }]);
    await load();
    return { reload: load };
  }
};
