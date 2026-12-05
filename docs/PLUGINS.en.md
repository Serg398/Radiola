# Radiola plugins — API 2

[Русский](PLUGINS.ru.md) · [Examples and packages](../plugins/README.md)

## Status

Plugins are experimental and **disabled in public builds**. Import, selection and execution are unavailable.
To develop plugins, set `pluginsEnabled` to `true` in [app/build.gradle.kts](../app/build.gradle.kts)
and rebuild. Documentation or importing a file does not enable the feature.

API 2 has one runtime: **Web Worker**. Rhino, `process.js` and the Android script service have been removed.
API 1 packages are incompatible: migrate their source and import an updated package.

## Architecture

- Radiola owns receiver sources, import, Worker lifetime and audio playback.
- Radiola renders the card header: START/STOP, plugin name, version and close button.
- The plugin renders the entire card body using HTML/CSS/JavaScript in a WebView.
- `worker.js` processes the signal without DOM access. Results are sent to `view.js`.
- The host supplies `radiola.js` and `radiola-worker.js`; do not package or override them.
- One plugin is selected at a time. Switching plugins, closing the card or stopping ends the current session.

`output: "CARD"` observes a copy of the signal and preserves receiver audio.
`output: "PCM"` replaces audio: receiver playback is muted while Radiola plays the plugin's PCM.
If an audio plugin emits nothing, the result is silence. STOP or failure restores receiver audio.
Plugin PCM has its own audio output; receiver NR and SQL are not applied to it.

## Package and manifest

A `.radiolaplugin` file is a ZIP with files **at its root**, without a wrapping directory:

```text
manifest.json
index.html
common.css          # optional
view.js             # optional
worker.js
LICENSE             # optional
```

Example PCM analyzer:

```json
{
  "id": "example.level",
  "name": "Audio Level",
  "version": "1.0",
  "apiVersion": 2,
  "runtime": "web-worker",
  "input": "PCM",
  "output": "CARD",
  "sources": ["rtl-sdr", "rtl-tcp", "websdr", "openwebrx"],
  "initialSize": "EXPANDED"
}
```

| Field | Accepted values |
|---|---|
| `id` | 1–80 characters matching `[a-z0-9][a-z0-9._-]{0,79}`. Reimport replaces the same ID |
| `name`, `version` | Nonempty strings, at most 80 and 24 characters respectively |
| `apiVersion`, `runtime` | Required: `2` and `"web-worker"` |
| `input` | `PCM` or `CHANNEL_IQ` |
| `output` | `CARD` or `PCM`; both have a card UI |
| `sources` | Nonempty list of unique `rtl-sdr`, `rtl-tcp`, `websdr`, `openwebrx`; IQ supports `rtl-sdr` and `rtl-tcp` |
| `initialSize` | `COMPACT` (default), `EXPANDED`, `FULL` |
| `startMode` | Optional mode requested by the host's START button, e.g. `USB` |

If `sources` is omitted, PCM supports all four sources and IQ supports USB and RTL-TCP.
The user chooses and connects the source. Selecting a plugin does not change modulation.
`startMode` is applied by the card header's START button.

## Card UI

Load the host bridge before your view code:

```html
<!doctype html>
<html lang="en">
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<link rel="stylesheet" href="common.css">
<script defer src="/radiola.js"></script>
<script defer src="view.js"></script>
<output id="level">—</output>
</html>
```

`view.js`:

```js
radiola.onState(state => {
  for (const [name, color] of Object.entries(state.theme)) {
    document.documentElement.style.setProperty('--' + name, color);
  }
});
radiola.onData(data => {
  if (data.peak !== undefined) document.getElementById('level').textContent = data.peak.toFixed(3);
});
```

`common.css`:

```css
body { margin: 8px; background: var(--surface); color: var(--text); font: 14px system-ui; }
output { color: var(--accent); }
```

| UI method | Purpose |
|---|---|
| `radiola.onState(callback)` | One host-state handler; registration replaces the previous handler |
| `radiola.onData(callback)` | One handler for Worker results and `receiverResult` replies |
| `radiola.send(type, value, extra?)` | Send a host command; commands sent before connection are not queued |

State fields: `name`, `version`, `session`, `playing`, `ready`, `available`, `error`, `layout`,
`gain`, `processedBlocks`, `fallbackBlocks`, `theme`.
Theme CSS colors: `surface`, `text`, `muted`, `border`, `accent`, `tint`, `grid`.
`processedBlocks` counts accepted output PCM packets. `fallbackBlocks` counts evicted input PCM packets,
not every possible stream drop.

## Worker code

The host bridge starts and terminates the Worker. Do not create another Worker or replace `self.onmessage`.
Register synchronous callbacks: returning a Promise is an error.

```js
// worker.js: peak level analyzer
radiola.onPcm(block => {
  const pcm = new DataView(block.bytes.buffer, block.bytes.byteOffset, block.bytes.byteLength);
  let peak = 0;
  for (let i = 0; i < pcm.byteLength; i += 2) peak = Math.max(peak, Math.abs(pcm.getInt16(i, true)) / 32768);
  radiola.emit({peak});
});
```

| Worker method | Purpose |
|---|---|
| `radiola.onState(callback)` | Host state, including `gain`, inside the Worker |
| `radiola.onPcm(callback)` | Demodulated mono PCM blocks |
| `radiola.onIq(callback)` | USB channel IQ blocks |
| `radiola.emit(value)` | Structured-clone result sent to the UI's `radiola.onData` |
| `radiola.writePcm(samples, rate, channels = 1)` | Send an `Int16Array` to host playback; requires `output: "PCM"` |
| `radiola.resetAudio()` | Start a new output sequence; the next PCM packet flushes the previous queued sequence |

Receiver commands are sent by the UI using `radiola.send`, not by the Worker API.
Run computation in the Worker and DOM/Canvas rendering in the UI. Throttle `emit` yourself.

## PCM input

Block fields: `bytes: Uint8Array`, `format: "s16le"`, `channels: 1`, `rate`, `epoch`, `index`,
`startMs`, `session`, `type: "pcm"`.
Read `rate` from each block; receiver stereo is downmixed to mono. At most 8192 samples per packet.
`index` is the first sample index. `startMs` estimates UTC at sample index zero, not RF arrival time;
server and audio buffering affect the estimate.

Reset decoder windows and filters whenever `epoch` or `rate` changes or `index` differs from the expected
next index. Sample count is `block.bytes.byteLength / 2`.

## IQ input

Use `"input": "CHANNEL_IQ"`, `"sources": ["rtl-sdr", "rtl-tcp"]`, and `radiola.onIq`.
This is a copy of the tuned channel IQ **before the modulation filter**, not the complete wideband input stream.
The current path supplies 240000 complex samples/s; always read `rate`.

Fields: `bytes`, `format: "s16le"`, `rate`, `frequencyHz`, `bandwidthHz`, `passbandOffsetHz`,
`epoch`, `index`, `timestampNs`, `session`, `type: "channelIq"`.
Each packet has 4096 interleaved signed 16-bit little-endian I/Q pairs.
Normalize each component by dividing by 32768. `rate` and `index` use complex samples.
`frequencyHz` maps to 0 Hz; `passbandOffsetHz` is the selected filter's center offset.
`timestampNs` approximates the USB callback's monotonic timestamp, not UTC.
Reset accumulated state on discontinuities and tuning/filter changes.
Receiver audio remains audible with `output: "CARD"`.

## Audio output

Declare `"output": "PCM"`. Example PCM effect:

```js
let gain = 1;
radiola.onState(state => { gain = state.gain; });
radiola.onPcm(block => {
  const view = new DataView(block.bytes.buffer, block.bytes.byteOffset, block.bytes.byteLength);
  const output = new Int16Array(view.byteLength / 2);
  for (let i = 0; i < output.length; i++) {
    output[i] = Math.max(-32768, Math.min(32767, Math.round(view.getInt16(i * 2, true) * gain)));
  }
  radiola.writePcm(output, block.rate, 1);
});
```

Supported output: 8000–96000 Hz, 1 or 2 channels; stereo samples are interleaved.
The host splits output into packets of at most 100 ms and creates an AudioTrack for the specified format.
An IQ demodulator must filter and resample its output to a supported audio rate itself.
There is no automatic level adjustment or clipping protection.
Format changes, input epoch changes and `resetAudio` flush the old output sequence.
Output belonging to a stopped session cannot enter the next session.

## Receiver and layout commands

| UI command | Value |
|---|---|
| `layout` | `both`, `tall`, `spectrum`, `waterfall`, `card` |
| `gain` | Finite number clamped to 0.25–2.0; does not itself change DSP |
| `setFrequency` | Positive integer Hz within the selected receiver's range |
| `setMode` | Receiver modulation or OpenWebRX server mode ID |
| `start`, `stop` | Start/stop processing; normally use the host header |

```js
radiola.send('setFrequency', 7074000, {requestId: 'tune-1'});
radiola.send('setMode', 'USB', {requestId: 'mode-1'});
```

`requestId` must be a string of 1–64 characters. The reply reaches `onData`:
`{type: "receiverResult", requestId: "tune-1", ok: true}`, or `ok: false` with `error`.
Success means the host accepted the command; server execution is asynchronous.
Online sources must be connected. WebSDR checks its available bands; OpenWebRX checks its current band.
`FM` aliases `NFM`; this command does not expose WFM on WebSDR.
The direct `start` command does not apply `startMode`; the header START button does.
There are no commands for closing the card, selecting a source, changing BW, writing files or accessing USB.

## Card size

| `layout` | Spectrum / waterfall | Card |
|---|---|---|
| `both` | Both visible | 80 dp |
| `tall` | Both visible | Standard decoder card height, as used by FT8 |
| `spectrum` | Spectrum only | 116 dp |
| `waterfall` | Waterfall only | 116 dp |
| `card` | Both hidden | Remaining area below the top receiver controls |

`COMPACT`, `EXPANDED`, `FULL` select initial layouts `both`, `tall`, `card` respectively.
Plugins cannot set absolute card coordinates, overlap the top controls/sidebar or request arbitrary pixel heights.
Radiola retains ownership of the header and close button.

## Limits and failure handling

- Archive limit: 1 MiB. Uncompressed file limits: manifest 4 KiB, HTML 128 KiB, `view.js` 256 KiB,
  CSS 128 KiB, optional custom helper `api.js` 32 KiB, `worker.js` 512 KiB, `LICENSE` 64 KiB.
  Unknown filenames, directory entries and duplicates are rejected.
- Only local package scripts/styles and host API files are served. External URLs, file access,
  navigation, content URIs and DOM storage are blocked. CSP blocks inline scripts and inline CSS.
  Separate `.wasm` files cannot currently be packaged; engine WebAssembly support alone does not provide a WASM loading API.
- Input PCM queues target 250 ms with a block-count limit; a single block may exceed that duration.
  At most four blocks may be in flight to the Worker; excess blocks are skipped.
  Output PCM is queued for at most 200 ms. This is a live stream, not a lossless recording interface.
- Output delivery uses host acknowledgements: at most four sent and four waiting packets.
  Overflow evicts old waiting packets. A Worker callback may produce at most 16 PCM packets;
  exceeding that limit is an error.
- Worker startup and responsiveness have a 5 s timeout. Stopping terminates a stalled Worker and restores receiver audio.
  These checks do not provide real-time JavaScript scheduling guarantees.
- Plugins require a running source with audio availability; server data-only modes do not currently start plugins.
  Continued background Worker execution after destruction of the card is not guaranteed.
- No Java/Kotlin objects, NDK pointers, Android permissions or NPU APIs are exposed.

## Build and test

Each example has its own directory under [plugins](../plugins/README.md):

```sh
python plugins/build.py
python plugins/build.py gain
```

FT8 has [separate build instructions](../plugins/ft8/README.md).
After enabling plugin support, use Plugins → Import plugin, select and connect a source,
select a compatible plugin and press START in its header.
Test STOP, close, source changes, discontinuities, tuning and package updates.
Reimporting an active package closes it rather than replacing a running Worker's code.

Protocol/audio tests: `PluginAudioSequenceTest` and `PluginAudioTest`.
The Worker test creates a separate WebView without navigating the receiver UI.

## Migrating from API 1

1. Set `apiVersion: 2` and `runtime: "web-worker"`; add `worker.js`.
2. Replace `processPcm` with `radiola.onPcm` plus `writePcm`; replace `analyzePcm` with `onPcm` plus `emit`.
3. Remove `process.js`, the old `api.js` bridge and manually created UI Workers.
4. Load `/radiola.js`; receive results with `onData` and host state with `onState`.
5. Keep the plugin ID, increment its version, rebuild and reimport.

Implementation: [contract](../app/src/main/java/com/example/sdr/plugins/PluginContract.kt),
[import](../app/src/main/java/com/example/sdr/plugins/PluginStore.kt),
[manager](../app/src/main/java/com/example/sdr/plugins/PluginManager.kt),
[UI bridge](../app/src/main/assets/plugins/radiola.js),
[Worker API](../app/src/main/assets/plugins/radiola-worker.js),
[audio output](../app/src/main/java/com/example/sdr/plugins/PluginAudioOutput.kt).
