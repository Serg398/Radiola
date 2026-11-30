const messages = document.getElementById('messages');
const status = document.getElementById('status');
radiola.onState(state => {
  for (const [name, color] of Object.entries(state.theme)) document.documentElement.style.setProperty('--' + name, color);
  status.textContent = state.error || (state.playing ? 'Collecting audio' : state.available ? 'Ready' : 'Start the receiver');
});
radiola.onData(data => {
  if (data.type === 'receiverResult') return;
  if (data.error) { status.textContent = data.error; return; }
  const utc = new Date(data.slot).toISOString().slice(11, 19);
  const group = document.createDocumentFragment();
  for (const row of data.rows) {
    const item = document.createElement('li');
    for (const field of [utc, Math.round(row.freq) + ' Hz', Math.round(row.snr) + ' dB', row.msg]) {
      const cell = document.createElement('span'); cell.textContent = field; item.append(cell);
    }
    group.append(item);
  }
  const pinned = messages.scrollTop < 8, height = messages.scrollHeight;
  messages.prepend(group);
  if (!pinned) messages.scrollTop += messages.scrollHeight - height;
  while (messages.children.length > 120) messages.lastElementChild.remove();
  status.textContent = data.rows.length + ' decodes / ' + Math.round(data.ms) + ' ms';
});
