# Плагины Радиолы

Документация API 2: **[Русский](../docs/PLUGINS.ru.md)** · **[English](../docs/PLUGINS.en.md)**.

[План развития платформы плагинов для сообщества](../docs/PLUGIN_PLATFORM_PLAN.md).

Плагины экспериментальные и отключены в публичной сборке. Для разработки включите
`pluginsEnabled` в `app/build.gradle.kts` и пересоберите приложение.

Все примеры используют один runtime — Web Worker. UI рисуется самим плагином,
шапку и аудиовывод предоставляет Радиола. Пакеты API 1 нужно обновить и импортировать заново.

| Плагин | Исходники | Пакет | Назначение |
|---|---|---|---|
| JS Gain | [gain/src](gain/src/) | [gain.radiolaplugin](gain/gain.radiolaplugin) | PCM → PCM, замена звука |
| Audio Spectrum | [audio-spectrum/src](audio-spectrum/src/) | [audio-spectrum.radiolaplugin](audio-spectrum/audio-spectrum.radiolaplugin) | Анализ PCM, обычный звук сохраняется |
| FT8 JS | [ft8/src](ft8/src/) | [ft8.radiolaplugin](ft8/ft8.radiolaplugin) | Анализ PCM, декодирование FT8 |

Сборка Gain и Audio Spectrum из корня проекта:

```sh
python plugins/build.py
python plugins/build.py gain
```

Для FT8 используется [отдельная процедура](ft8/README.md).
У каждого плагина своя папка; ZIP содержит файлы из `src/` в корне.
После включения поддержки: Plugins → Import plugin, выбрать совместимый источник и плагин,
запустить приём и нажать START в шапке карточки. Повторный импорт заменяет пакет с тем же ID.
