import { h } from '../ui.js';

// Раздел, который будет реализован на следующем этапе.
export function stub(id, title, module, roles) {
  return {
    id, title, module, roles,
    render(ctx) {
      ctx.root.append(
        h('div', { class: 'ph' }, h('h1', null, title)),
        h('div', { class: 'box' }, h('div', { class: 'stub' }, 'Раздел будет добавлен на следующем этапе разработки.')));
    }
  };
}
