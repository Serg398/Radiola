# Плагины Радиолы — API 2

[English](PLUGINS.en.md) · [Примеры и пакеты](../plugins/README.md)

## Статус

Плагины экспериментальные и **отключены в публичной сборке**: импорт, выбор и запуск недоступны.
Для разработки измените `pluginsEnabled` на `true` в [app/build.gradle.kts](../app/build.gradle.kts)
и пересоберите приложение. Изменение документации или импорт файла не включает поддержку автоматически.

API 2 использует только **Web Worker**. Rhino, `process.js` и отдельная Android-служба скриптов удалены.
Пакеты API 1 несовместимы: обновите их исходники и повторно импортируйте пакет.

## Архитектура

- Радиола управляет источником сигнала, импортом, жизненным циклом Worker и аудиовыводом.
- Радиола рисует шапку карточки: START/STOP, название, версию и крестик закрытия.
- Плагин полностью рисует содержимое карточки через HTML/CSS/JavaScript в WebView.
- `worker.js` обрабатывает сигнал. DOM из Worker недоступен; результаты передаются в `view.js`.
- Хост предоставляет `radiola.js` и `radiola-worker.js`. Эти файлы не включают в пакет и не переопределяют.
- Одновременно выбран один плагин. Выбор другого плагина, закрытие карточки и остановка завершают текущую сессию.

`output: "CARD"` означает анализ: обычный звук приёмника сохраняется.
`output: "PCM"` означает замену звука: обычный выход приглушается, а Радиола воспроизводит PCM плагина.
Если такой плагин не выдаёт PCM, будет тишина. После STOP или ошибки обычный звук возвращается.
Это отдельный аудиовыход: NR и SQL приёмника не применяются к PCM плагина.

## Пакет и манифест

`.radiolaplugin` — ZIP с файлами **в корне**, без вложенной папки:

```text
manifest.json
index.html
common.css          # необязательно
view.js             # необязательно
worker.js
LICENSE             # необязательно
```

Пример анализатора PCM:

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

| Поле | Допустимые значения |
|---|---|
| `id` | 1–80 символов; `[a-z0-9][a-z0-9._-]{0,79}`. Повторный импорт заменяет пакет с тем же ID |
| `name`, `version` | Непустые строки до 80 и 24 символов соответственно |
| `apiVersion`, `runtime` | Обязательные `2` и `"web-worker"` |
| `input` | `PCM` или `CHANNEL_IQ` |
| `output` | `CARD` или `PCM`. В обоих случаях плагин имеет карточку |
| `sources` | Непустой список уникальных `rtl-sdr`, `rtl-tcp`, `websdr`, `openwebrx`; для IQ — `rtl-sdr` и `rtl-tcp` |
| `initialSize` | `COMPACT` (по умолчанию), `EXPANDED`, `FULL` |
| `startMode` | Необязательный режим, который хост запрашивает при нажатии START, например `USB` |

Без `sources` PCM-плагин доступен всем четырём источникам, IQ-плагин — USB и RTL-TCP.
Плагин не выбирает источник и не подключается к серверу: это делает пользователь.
Выбор в списке сам по себе не меняет модуляцию. `startMode` применяется только кнопкой START в шапке.

## Интерфейс карточки

Загрузите хостовый API до собственного скрипта:

```html
<!doctype html>
<html lang="ru">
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

| Метод UI | Назначение |
|---|---|
| `radiola.onState(callback)` | Один обработчик состояния хоста; повторная регистрация заменяет предыдущую |
| `radiola.onData(callback)` | Один обработчик результатов Worker и ответов `receiverResult` |
| `radiola.send(type, value, extra?)` | Отправка команды хосту; до установления соединения команда не сохраняется |

Состояние содержит `name`, `version`, `session`, `playing`, `ready`, `available`, `error`, `layout`,
`gain`, `processedBlocks`, `fallbackBlocks`, `theme`.
`theme` содержит CSS-цвета `surface`, `text`, `muted`, `border`, `accent`, `tint`, `grid`.
`processedBlocks` считает принятые пакеты выходного PCM, `fallbackBlocks` — вытесненные из входной PCM-очереди блоки;
это не общая метрика всех пропусков.

## Код Worker

Worker загружается и останавливается хостовым мостом. Не создавайте второй Worker и не заменяйте `self.onmessage`.
Регистрируйте синхронные обработчики; возвращаемый Promise считается ошибкой.

```js
// worker.js: пример анализатора уровня
radiola.onPcm(block => {
  const pcm = new DataView(block.bytes.buffer, block.bytes.byteOffset, block.bytes.byteLength);
  let peak = 0;
  for (let i = 0; i < pcm.byteLength; i += 2) peak = Math.max(peak, Math.abs(pcm.getInt16(i, true)) / 32768);
  radiola.emit({peak});
});
```

| Метод Worker | Назначение |
|---|---|
| `radiola.onState(callback)` | Состояние хоста, включая `gain`; доступно только внутри Worker |
| `radiola.onPcm(callback)` | Блок демодулированного моно PCM |
| `radiola.onIq(callback)` | Блок комплексного сигнала канала USB |
| `radiola.emit(value)` | Передать результат в `radiola.onData` интерфейса через structured clone |
| `radiola.writePcm(samples, rate, channels = 1)` | Передать `Int16Array` в аудиовывод Радиолы; только для `output: "PCM"` |
| `radiola.resetAudio()` | Начать новую непрерывную последовательность выходного звука и очистить старую очередь при следующем пакете |

Хостовый Worker не предоставляет команды управления частотой: их отправляет UI через `radiola.send`.
Тяжёлые вычисления выполняйте в Worker, обновления DOM/Canvas — в UI. Ограничивайте частоту `emit` самостоятельно.

## Вход PCM

`block` содержит `bytes: Uint8Array`, `format: "s16le"`, `channels: 1`, `rate`, `epoch`, `index`, `startMs`, `session`, `type: "pcm"`.
Частоту `rate` читайте из блока; стерео приёмника сводится в моно. До 8192 отсчётов в пакете.
`index` — номер первого отсчёта; `startMs` — оценка UTC отсчёта с индексом 0, не точная метка эфира.
Сетевая буферизация влияет на эту оценку.

Если изменился `epoch`, `rate` или `index` не совпадает с ожидаемым следующим индексом,
сбросьте окна декодера и фильтры. Для подсчёта отсчётов используйте `block.bytes.byteLength / 2`.

## Вход IQ

Манифест: `"input": "CHANNEL_IQ"`, `"sources": ["rtl-sdr", "rtl-tcp"]`. Регистрируйте `radiola.onIq`.
Это копия IQ настроенного канала **до фильтра модуляции**, а не весь широкополосный входной поток.
Текущий тракт выдаёт 240000 комплексных отсчётов/с; всегда проверяйте `rate`.

Поля: `bytes`, `format: "s16le"`, `rate`, `frequencyHz`, `bandwidthHz`, `passbandOffsetHz`,
`epoch`, `index`, `timestampNs`, `session`, `type: "channelIq"`.
Один пакет — 4096 пар I/Q, чередующихся знаковых 16-битных компонентов little-endian.
Нормализация компоненты: `/ 32768`. `rate` и `index` измеряются в комплексных отсчётах.
`frequencyHz` соответствует 0 Гц; `passbandOffsetHz` — смещение центра выбранного фильтра.
`timestampNs` — приблизительная монотонная метка USB-колбэка, не UTC.
Разрывы, смена настройки и фильтра требуют сброса накопленного состояния.
Обычный звук сохраняется, пока `output` равен `CARD`.

## Возврат звука

Укажите `"output": "PCM"`. Например, обработка входного PCM:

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

Поддерживаются 8000–96000 Гц, 1 или 2 канала, стерео — interleaved.
Хост разбивает результат на пакеты до 100 мс и создаёт AudioTrack нужного формата.
Для IQ-демодулятора фильтрация и передискретизация в поддерживаемую частоту — задача плагина.
Нет автоматической регулировки громкости или защиты от клиппинга.
При смене формата, входной эпохи или вызове `resetAudio` старая очередь сбрасывается.
Остановленная сессия не может дописать звук в новую.

## Команды управления

| Команда UI | Значение |
|---|---|
| `layout` | `both`, `tall`, `spectrum`, `waterfall`, `card` |
| `gain` | Конечное число; ограничивается диапазоном 0.25–2.0, само по себе не меняет DSP |
| `setFrequency` | Положительная целая частота в Гц внутри диапазона выбранного источника |
| `setMode` | Модуляция приёмника или ID режима OpenWebRX |
| `start`, `stop` | Запуск/остановка обработки; обычно используйте кнопку шапки |

```js
radiola.send('setFrequency', 7074000, {requestId: 'tune-1'});
radiola.send('setMode', 'USB', {requestId: 'mode-1'});
```

`requestId` — строка 1–64 символа. Ответ в `onData`:
`{type: "receiverResult", requestId: "tune-1", ok: true}` или `ok: false` с `error`.
Успех означает принятие команды хостом; сервер применяет её асинхронно.
Для онлайн-источника сначала подключитесь. WebSDR проверяет доступные диапазоны,
OpenWebRX — текущий диапазон. `FM` принимается как `NFM`; WFM через эту команду недоступна для WebSDR.
Прямая команда `start` не применяет `startMode`, это делает кнопка START в шапке.
Команды закрытия, переключения источника, изменения BW, записи файла и доступа к USB API отсутствуют.

## Размер карточки

| `layout` | Спектр / водопад | Карточка |
|---|---|---|
| `both` | Оба | 80 dp |
| `tall` | Оба | Высота стандартной карточки декодера, как FT8 |
| `spectrum` | Только спектр | 116 dp |
| `waterfall` | Только водопад | 116 dp |
| `card` | Скрыты оба | Вся оставшаяся область под верхними органами управления |

`COMPACT`, `EXPANDED`, `FULL` выбирают начальные `both`, `tall`, `card` соответственно.
Плагин не управляет абсолютными координатами карточки и не перекрывает верхнюю панель или меню.
Шапка и закрытие остаются у Радиолы. Произвольная высота в пикселях не поддерживается.

## Ограничения и отказоустойчивость

- Архив до 1 МиБ. Лимиты распакованных файлов: манифест 4 КиБ, HTML 128 КиБ,
  `view.js` 256 КиБ, CSS 128 КиБ, `api.js` 32 КиБ (необязательный пользовательский помощник),
  `worker.js` 512 КиБ, `LICENSE` 64 КиБ. Другие имена, директории и дубликаты отклоняются.
- Разрешены локальные скрипты/стили пакета и встроенные API хоста. Внешние URL, файловый доступ,
  переходы, content URI и DOM storage закрыты. Inline-скрипты и inline-CSS блокируются CSP.
  Отдельные `.wasm` пока нельзя упаковать: наличие WebAssembly в движке не означает готовый API загрузки WASM.
- Очередь входного PCM ограничена по длительности (ориентир 250 мс, один блок может быть больше)
  и числу блоков. Перед Worker одновременно не более четырёх блоков; лишние пропускаются.
  Выходная очередь PCM — до 200 мс. Это поток реального времени, не гарантированная запись без потерь.
- Выходной мост ожидает подтверждения хоста: до четырёх отправленных и четырёх ожидающих пакетов.
  При переполнении ожидающей очереди старые пакеты отбрасываются. Worker может выдать не более
  16 пакетов PCM за один вызов обработчика; превышение считается ошибкой.
- Готовность и ответ Worker контролируются таймаутом 5 с. Зависший Worker завершается мостом при остановке;
  обычный звук возвращается. Само наличие таймаута не гарантирует стабильную задержку JavaScript.
- Для анализатора и аудиоплагина требуется работающий источник с аудиоданными; серверные data-only режимы
  сейчас не запускают плагины. Постоянная фоновая работа WebView/Worker при уничтожении карточки не обещается.
- Никаких Java/Kotlin-объектов, NDK-указателей, Android-разрешений или NPU API плагину не передаётся.

## Сборка и проверка

У каждого примера своя папка в [plugins](../plugins/README.md). Выполните:

```sh
python plugins/build.py
python plugins/build.py gain
```

Для FT8 используйте [инструкцию отдельной сборки](../plugins/ft8/README.md).
После включения поддержки импортируйте пакет через Plugins → Import plugin, выберите источник,
подключите приёмник, выберите совместимый плагин и нажмите START в шапке.
Проверьте STOP, закрытие, смену источника, разрывы потока, смену частоты и обновление пакета.
Повторный импорт активного пакета закрывает его, а не подменяет код работающего Worker.

Тесты протокола и аудиопоследовательности: `PluginAudioSequenceTest` и `PluginAudioTest`.
Тест Worker создаёт отдельный WebView без навигации по интерфейсу приёмника.

## Перенос с API 1

1. Установите `apiVersion: 2` и `runtime: "web-worker"`; добавьте `worker.js`.
2. Замените `processPcm` на `radiola.onPcm` с `writePcm`, `analyzePcm` — на `onPcm` с `emit`.
3. Удалите `process.js`, старый мост `api.js` и ручное создание Worker из UI.
4. Подключите `/radiola.js`; результаты принимайте через `onData`, состояние — через `onState`.
5. Сохраните `id`, увеличьте `version`, пересоберите и импортируйте обновлённый пакет.

Основные реализации: [контракт](../app/src/main/java/com/example/sdr/plugins/PluginContract.kt),
[импорт](../app/src/main/java/com/example/sdr/plugins/PluginStore.kt),
[менеджер](../app/src/main/java/com/example/sdr/plugins/PluginManager.kt),
[UI-мост](../app/src/main/assets/plugins/radiola.js),
[Worker API](../app/src/main/assets/plugins/radiola-worker.js),
[аудиовывод](../app/src/main/java/com/example/sdr/plugins/PluginAudioOutput.kt).
