/* Host worker harness. Plugin worker.js registers synchronous processing callbacks. */
(() => {
  let stateHandler, pcmHandler, iqHandler, state;
  let audioEpoch = 0, audioIndex = 0, audioRate = 0, audioChannels = 0, inputEpoch, inputNext, outputPackets = 0;
  const resetAudio = () => { audioEpoch++; audioIndex = 0; };
  self.radiola = {
    onState(callback) { stateHandler = callback; },
    onPcm(callback) { pcmHandler = callback; },
    onIq(callback) { iqHandler = callback; },
    emit(value) { self.postMessage({type: 'data', value}); },
    resetAudio,
    writePcm(samples, rate, channels = 1) {
      if (!(samples instanceof Int16Array) || !Number.isInteger(rate) || rate < 8000 || rate > 96000 ||
          ![1, 2].includes(channels) || samples.length % channels) throw Error('Invalid PCM format');
      if (audioRate !== rate || audioChannels !== channels) { resetAudio(); audioRate = rate; audioChannels = channels; }
      const maximum = Math.min(8192, Math.floor(rate / 10)) * channels;
      for (let offset = 0; offset < samples.length; offset += maximum) {
        if (++outputPackets > 16) throw Error('Too many output PCM packets in one callback');
        const count = Math.min(maximum, samples.length - offset);
        const bytes = new ArrayBuffer(count * 2), view = new DataView(bytes);
        for (let i = 0; i < count; i++) view.setInt16(2 * i, samples[offset + i], true);
        self.postMessage({type: 'audio', format: 's16le', rate, channels, epoch: audioEpoch, index: audioIndex, bytes}, [bytes]);
        audioIndex += count / channels;
      }
    },
  };
  function invoke(callback, value) {
    const result = callback?.(value);
    if (result && typeof result.then === 'function') throw Error('Processing callbacks must be synchronous');
  }
  self.onmessage = ({data}) => {
    try {
      outputPackets = 0;
      if (data.type === 'state') { state = data.state; invoke(stateHandler, state); }
      else if (data.type === 'ping') self.postMessage({type: 'heartbeat'});
      else if (data.type === 'pcm' || data.type === 'channelIq') {
        if (!state?.playing || data.session !== state.session) return;
        if (inputEpoch !== data.epoch || inputNext !== data.index) { inputEpoch = data.epoch; resetAudio(); }
        inputNext = data.index + data.bytes.byteLength / (data.type === 'pcm' ? 2 : 4);
        invoke(data.type === 'pcm' ? pcmHandler : iqHandler, data);
      }
    } catch (error) { self.postMessage({type: 'error', message: String(error)}); }
    finally { if (data.id !== undefined) self.postMessage({type: 'consumed', id: data.id}); }
  };
  try { importScripts('worker.js'); self.postMessage({type: 'ready'}); }
  catch (error) { self.postMessage({type: 'error', message: String(error)}); }
})();
