/* Radiola API 2: UI bridge. The host owns worker lifetime and bounded delivery. */
(() => {
  let port, worker, state, onState, onData, inFlight = 0, sequence = 0;
  let token = -1, heartbeat, audioSequence = 0;
  const audioPending = new Set(), audioQueue = [];
  function sendAudio(packet) {
    if (audioPending.size >= 4) {
      if (audioQueue.length === 4) audioQueue.shift();
      audioQueue.push(packet);
      return;
    }
    const audioId = ++audioSequence;
    audioPending.add(audioId);
    send('audio', null, {...packet, session: token, audioId});
  }
  const pending = new Set();
  const send = (type, value, extra = {}) => port?.postMessage(JSON.stringify({type, value, ...extra}));
  const stop = () => {
    clearInterval(heartbeat); worker?.terminate(); worker = undefined;
    pending.clear(); inFlight = 0;
    audioPending.clear(); audioQueue.length = 0;
  };
  function failure(message) { stop(); send('workerError', String(message).slice(0, 240), {session: token}); }
  function start() {
    stop();
    const current = token;
    const next = worker = new Worker('radiola-worker.js');
    next.onerror = event => { if (worker === next) failure(event.message || 'Worker failed'); };
    next.onmessage = ({data}) => {
      if (worker !== next || current !== token) return;
      if (data.type === 'ready') send('workerReady', null, {session: current});
      else if (data.type === 'heartbeat') send('heartbeat', null, {session: current});
      else if (data.type === 'consumed') { if (pending.delete(data.id)) inFlight--; }
      else if (data.type === 'error') failure(data.message);
      else if (data.type === 'data') onData?.(data.value);
      else if (data.type === 'audio') {
        const bytes = new Uint8Array(data.bytes);
        let raw = '';
        for (let i = 0; i < bytes.length; i += 8192) raw += String.fromCharCode(...bytes.subarray(i, i + 8192));
        sendAudio({...data, type: 'audio', samples: btoa(raw), bytes: undefined});
      }
    };
    next.postMessage({type: 'state', state});
    heartbeat = setInterval(() => { if (inFlight < 4) next.postMessage({type: 'ping'}); }, 1000);
  }
  window.addEventListener('message', event => {
    if (port || event.data !== 'radiola-plugin' || event.ports.length !== 1) return;
    port = event.ports[0];
    port.onmessage = ({data}) => {
      const message = JSON.parse(data);
      if (message.type === 'audioAck') {
        if (message.session === token && audioPending.delete(message.audioId) && audioQueue.length) sendAudio(audioQueue.shift());
        return;
      }
      if (message.type === 'receiverResult') { onData?.(message); return; }
      if (message.type === 'pcm' || message.type === 'channelIq') {
        if (!worker || message.session !== token || inFlight >= 4) return;
        const bytes = Uint8Array.from(atob(message.samples), c => c.charCodeAt(0));
        const id = ++sequence;
        pending.add(id); inFlight++;
        worker.postMessage({...message, samples: undefined, bytes, id}, [bytes.buffer]);
        return;
      }
      state = message;
      if (!state.playing) { stop(); token = state.session; }
      else if (!worker || token !== state.session) { token = state.session; start(); }
      else worker.postMessage({type: 'state', state});
      onState?.(state);
    };
  });
  window.radiola = {
    onState(callback) { onState = callback; if (state) callback(state); },
    onData(callback) { onData = callback; },
    send,
  };
})();
