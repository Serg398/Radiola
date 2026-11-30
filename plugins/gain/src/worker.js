let gain = 1;
radiola.onState(state => { gain = state.gain; });
radiola.onPcm(block => {
  const view = new DataView(block.bytes.buffer, block.bytes.byteOffset, block.bytes.byteLength);
  const samples = new Int16Array(view.byteLength / 2);
  for (let i = 0; i < samples.length; i++) {
    samples[i] = Math.max(-32768, Math.min(32767, Math.round(view.getInt16(i * 2, true) * gain)));
  }
  radiola.writePcm(samples, block.rate, 1);
});
