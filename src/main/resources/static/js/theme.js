// Antes de pintar la página: evita destellos al navegar. No almacena datos de sesión.
try {
  document.documentElement.dataset.theme = localStorage.getItem('rinconcito.theme') === 'dark' ? 'dark' : 'light';
} catch (_) {
  document.documentElement.dataset.theme = 'light';
}
