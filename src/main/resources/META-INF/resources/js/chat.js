// The little the chat page needs beyond htmx: keyboard shortcuts, copy buttons, scrolling,
// local times and the live status of the message stream.
(() => {
  const body = document.body;
  const timeFormat = new Intl.DateTimeFormat(document.documentElement.lang || undefined, {
    hour: '2-digit',
    minute: '2-digit',
  });

  // Message times come in UTC; show them in the browser's time zone.
  function localizeTimes(root) {
    root.querySelectorAll('time[datetime]').forEach((time) => {
      const date = new Date(time.getAttribute('datetime'));
      if (!Number.isNaN(date.getTime())) {
        time.textContent = timeFormat.format(date);
      }
    });
  }

  // Enviar and Conectar only work with something typed in their field.
  const requiredFields = { draft: '#composer', multiaddr: '#connect-form' };

  function updateButtons() {
    for (const [field, form] of Object.entries(requiredFields)) {
      const input = document.getElementById(field);
      const button = document.querySelector(`${form} button[type="submit"]`);
      // htmx disables the button while its form is on the way.
      if (input && button && !button.closest('.htmx-request')) {
        button.disabled = input.value.trim() === '';
      }
    }
  }

  function scrollToLatest() {
    const list = document.getElementById('messages');
    if (list) {
      list.scrollTop = list.scrollHeight;
    }
  }

  document.addEventListener('input', (event) => {
    if (event.target.id in requiredFields) {
      updateButtons();
    }
  });

  // Enter sends, Shift+Enter breaks the line.
  document.addEventListener('keydown', (event) => {
    if (event.target.id === 'draft' && event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
      event.preventDefault();
      if (event.target.value.trim() !== '') {
        event.target.form.requestSubmit();
      }
    }
  });

  document.addEventListener('click', (event) => {
    const button = event.target.closest('[data-copy]');
    if (!button || !navigator.clipboard) {
      return;
    }
    navigator.clipboard.writeText(button.dataset.copy).then(() => {
      const hint = button.querySelector('.copy-hint');
      hint.textContent = 'Copiado';
      setTimeout(() => (hint.textContent = 'Copiar'), 1500);
    });
  });

  // A new composer replaces the old one after each send: keep focus and anything typed meanwhile.
  body.addEventListener('htmx:beforeRequest', (event) => {
    if (event.detail.elt.id === 'composer') {
      event.detail.elt.dataset.sent = document.getElementById('draft').value;
    }
  });

  body.addEventListener('htmx:beforeSwap', (event) => {
    const composer = event.detail.target;
    if (composer.id === 'composer') {
      composer.dataset.hadFocus = String(document.activeElement?.id === 'draft');
      composer.dataset.current = document.getElementById('draft').value;
    }
  });

  body.addEventListener('htmx:load', (event) => {
    const element = event.detail.elt;
    localizeTimes(element);
    updateButtons();
  });

  body.addEventListener('htmx:afterSwap', (event) => {
    const old = event.detail.target;
    if (old.id !== 'composer') {
      return;
    }
    const draft = document.getElementById('draft');
    if (old.dataset.current !== old.dataset.sent) {
      draft.value = old.dataset.current;
      updateButtons();
    }
    if (old.dataset.hadFocus === 'true') {
      draft.focus();
    }
  });

  body.addEventListener('htmx:afterSettle', (event) => {
    if (event.detail.target.id === 'messages') {
      scrollToLatest();
    }
  });

  body.addEventListener('htmx:sseOpen', () => body.classList.add('live'));
  body.addEventListener('htmx:sseError', () => body.classList.remove('live'));
  body.addEventListener('htmx:sseClose', () => body.classList.remove('live'));

  // The status refresh doubles as a check that the local node is still there.
  body.addEventListener('htmx:afterRequest', (event) => {
    if (event.detail.elt.id === 'room-status') {
      body.classList.toggle('node-error', !event.detail.successful);
    }
  });

  localizeTimes(document);
  updateButtons();
})();
