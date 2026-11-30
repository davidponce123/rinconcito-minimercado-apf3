function addRow(className) {
  const template = document.querySelector('.' + className);
  if (!template) return;
  const copy = template.cloneNode(true);
  copy.querySelectorAll('input').forEach(input => {if (input.type === 'number') input.value = ['cost', 'price'].includes(input.name) ? '' : '1'; else input.value = '';});
  copy.querySelectorAll('select').forEach(select => select.selectedIndex = 0);
  const picker = copy.querySelector('.product-picker');
  if (picker) {
    initializePicker(picker);
    picker.querySelector('.search-status').textContent = 'Busca y selecciona un producto.';
  }
  document.querySelector('#lines').appendChild(copy);
  updateOrderTotal();
}

// Un único campo por producto; el ID solo se fija al elegir una sugerencia.
const productSearches = new WeakMap();
let pickerSequence = 0;
function initializePicker(picker) {
  const input = picker.querySelector('.product-search');
  const list = picker.querySelector('.product-results');
  list.id = 'product-results-' + (++pickerSequence);
  list.replaceChildren();
  list.hidden = true;
  input.setAttribute('aria-controls', list.id);
  input.setAttribute('aria-expanded', 'false');
  input.removeAttribute('aria-activedescendant');
  input.setCustomValidity('Busca y selecciona un producto de la lista.');
}
function closePicker(picker) {
  picker.querySelector('.product-results').hidden = true;
  const input = picker.querySelector('.product-search');
  input.setAttribute('aria-expanded', 'false');
  input.removeAttribute('aria-activedescendant');
}
document.querySelectorAll('.product-picker').forEach(initializePicker);
document.addEventListener('input', event => {
  if (!event.target.matches('.product-search')) return;
  const input = event.target;
  const picker = input.closest('.product-picker');
  const list = picker.querySelector('.product-results');
  const status = picker.querySelector('.search-status');
  const previous = productSearches.get(input);
  if (previous) { clearTimeout(previous.timer); previous.controller.abort(); }
  const state = { controller: new AbortController() };
  productSearches.set(input, state);
  picker.querySelector('[name="productId"]').value = '';
  input.setCustomValidity('Selecciona un producto de los resultados.');
  list.replaceChildren();
  closePicker(picker);
  const q = input.value.trim();
  status.textContent = q.length < 2 ? 'Escribe al menos 2 letras.' : 'Buscando…';
  if (q.length < 2) return;
  state.timer = setTimeout(async () => {
    try {
      const url = new URL(picker.dataset.searchUrl, location.origin);
      url.searchParams.set('q', q);
      const response = await fetch(url, {signal:state.controller.signal, cache:'no-store', headers:{Accept:'application/json'}});
      if (!response.ok || !response.headers.get('content-type')?.includes('application/json')) throw new Error('search');
      const products = await response.json();
      if (productSearches.get(input) !== state || !input.isConnected) return;
      products.forEach((p, index) => {
        const option = document.createElement('button');
        option.type = 'button';
        option.className = 'product-option';
        option.id = list.id + '-' + index;
        option.setAttribute('role', 'option');
        option.setAttribute('aria-selected', 'false');
        option.setAttribute('aria-disabled', String(p.stock <= 0));
        option.tabIndex = -1;
        option.textContent = `${p.name} · S/ ${Number(p.price).toFixed(2)} · ${p.stock > 0 ? 'Stock ' + p.stock : 'Sin stock'}`;
        option.addEventListener('click', () => {
          if (p.stock <= 0) return;
          picker.querySelector('[name="productId"]').value = p.id;
          input.value = p.name;
          input.setCustomValidity('');
          status.textContent = `S/ ${Number(p.price).toFixed(2)} · Stock ${p.stock} · ${p.category}`;
          closePicker(picker);
          input.focus();
        });
        list.append(option);
      });
      list.hidden = products.length === 0;
      input.setAttribute('aria-expanded', String(products.length > 0));
      status.textContent = products.length ? `${products.length} coincidencias. Elige un producto${products.length === 20 ? ' o precisa el nombre' : ''}.` : 'No se encontraron productos activos con ese nombre.';
    } catch (error) {
      if (error.name !== 'AbortError' && productSearches.get(input) === state) status.textContent = 'No se pudo buscar. Reintenta o vuelve a iniciar sesión.';
    }
  }, 240);
});
document.addEventListener('keydown', event => {
  if (!event.target.matches('.product-search')) return;
  const input = event.target;
  const picker = input.closest('.product-picker');
  const list = picker.querySelector('.product-results');
  if (event.key === 'Escape') { closePicker(picker); return; }
  if (list.hidden) return;
  const options = [...list.querySelectorAll('[aria-disabled="false"]')];
  let index = options.findIndex(o => o.id === input.getAttribute('aria-activedescendant'));
  if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
    event.preventDefault();
    if (!options.length) return;
    index = event.key === 'ArrowDown' ? (index + 1) % options.length : (index <= 0 ? options.length - 1 : index - 1);
    options.forEach((o, i) => o.setAttribute('aria-selected', String(i === index)));
    input.setAttribute('aria-activedescendant', options[index].id);
    options[index].scrollIntoView({block:'nearest'});
  } else if (event.key === 'Enter') {
    event.preventDefault();
    if (index >= 0) options[index].click();
  } else if (event.key === 'Tab') closePicker(picker);
});
document.addEventListener('click', event => {
  document.querySelectorAll('.product-picker').forEach(picker => {
    if (!picker.contains(event.target)) closePicker(picker);
  });
});
function removeRow(button) {
  const group = button.closest('.line');
  if (!group || group.parentElement.children.length === 1) return;
  group.querySelectorAll('.product-search').forEach(input => {
    const state = productSearches.get(input);
    if (state) { clearTimeout(state.timer); state.controller.abort(); }
  });
  group.remove();
  updateOrderTotal();
}

// La confirmación no sustituye los controles ADMIN y CSRF del servidor.
document.addEventListener('submit', event => {
  const message = event.submitter?.dataset.confirm || event.target.dataset.confirm;
  if (message && !window.confirm(message)) event.preventDefault();
});

// El servidor vuelve a calcular importes; aquí se usan centavos enteros para la vista inmediata.
function updateOrderTotal() {
  let cents = 0;
  document.querySelectorAll('.order-line').forEach(row => {
    const value = row.querySelector('[name="price"]').value || '0';
    const parts = value.split('.');
    const unit = Number(parts[0]) * 100 + Number((parts[1] || '').padEnd(2, '0').slice(0, 2));
    const total = unit * Number(row.querySelector('[name="quantity"]').value || 0);
    row.querySelector('.subtotal').textContent = (total / 100).toFixed(2);
    cents += total;
  });
  const output = document.getElementById('order-total');
  if (output) output.textContent = (cents / 100).toFixed(2);
}
document.addEventListener('input', updateOrderTotal);
document.querySelectorAll('aside nav a').forEach(link => {
  const path = new URL(link.href).pathname;
  if (location.pathname === path || location.pathname.startsWith(path + '/')) {
    link.classList.add('active'); link.setAttribute('aria-current', 'page');
  }
});

// Iconos SVG propios, sin dependencias. Los botones nunca envían formularios.
const icon = paths => `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${paths}</svg>`;
const sun = icon('<circle cx="12" cy="12" r="4"/><path d="M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5m11 11L19 19M5 19l1.5-1.5m11-11L19 5"/>');
const moon = icon('<path d="M21 13a9 9 0 0 1-10-10 9 9 0 1 0 10 10Z"/>');
const themeButton = document.createElement('button');
themeButton.type = 'button';
themeButton.className = 'icon-button theme-toggle';
function updateThemeButton() {
  const dark = document.documentElement.dataset.theme === 'dark';
  themeButton.innerHTML = dark ? sun : moon;
  themeButton.setAttribute('aria-label', dark ? 'Activar modo claro' : 'Activar modo oscuro');
  themeButton.title = themeButton.getAttribute('aria-label');
  themeButton.setAttribute('aria-pressed', String(dark));
}
themeButton.addEventListener('click', () => {
  const theme = document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark';
  document.documentElement.dataset.theme = theme;
  try { localStorage.setItem('rinconcito.theme', theme); } catch (_) { /* Preferencia solo en esta página si el almacenamiento está bloqueado. */ }
  updateThemeButton();
});
const themeHost = document.querySelector('.topbar .user') || document.querySelector('.login-card') || document.body;
themeHost.prepend(themeButton);
updateThemeButton();
window.addEventListener('storage', event => {
  if (event.key === 'rinconcito.theme') {
    document.documentElement.dataset.theme = event.newValue === 'dark' ? 'dark' : 'light';
    updateThemeButton();
  }
});

const passwordButton = document.querySelector('.password-toggle');
if (passwordButton) {
  const password = document.getElementById(passwordButton.getAttribute('aria-controls'));
  const eye = '<path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12Z"/><circle cx="12" cy="12" r="3"/>';
  passwordButton.innerHTML = icon(eye);
  passwordButton.addEventListener('click', () => {
    const show = password.type === 'password';
    password.type = show ? 'text' : 'password';
    passwordButton.innerHTML = icon(eye + (show ? '<path d="m3 3 18 18"/>' : ''));
    passwordButton.setAttribute('aria-label', show ? 'Ocultar contraseña' : 'Mostrar contraseña');
    passwordButton.setAttribute('aria-pressed', String(show));
  });
}

// Todas las tablas mantienen el desplazamiento horizontal en pantallas pequeñas.
document.querySelectorAll('main table').forEach(table => {
  if (table.parentElement.classList.contains('table-scroll')) return;
  const wrapper = document.createElement('div');
  wrapper.className = 'table-scroll';
  wrapper.tabIndex = 0;
  wrapper.setAttribute('role', 'region');
  wrapper.setAttribute('aria-label', 'Tabla de datos; desplaza para ver todas las columnas');
  table.before(wrapper);
  wrapper.appendChild(table);
});

// Centro de reportes: al cambiar el tipo de reporte se limpian los filtros propios de otro tipo.
document.addEventListener('change', event => {
  const select = event.target;
  if (!select.matches || !select.matches('#report-filters select[name="type"]')) return;
  select.form.querySelectorAll('[name="movement"],[name="status"]').forEach(field => field.value = '');
  select.form.requestSubmit();
});
