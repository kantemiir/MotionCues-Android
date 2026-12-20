# Privacy Policy

Effective date: 2026-12-20

English | [Русский](#политика-конфиденциальности)

## Summary

The release app has no internet permission, accounts, analytics or ads. Opening feedback launches GitHub in your browser without pre-filling phone information.

## What stays on your phone

- Your settings, the last activity event time, boot counter, and start/stop flags to reject outdated events.
- A local diagnostic event log (for example, when the cues were turned on or off, and errors, device model, Android version, session duration and an aggregate motion estimate). It never leaves the phone by itself. It is shared only if you explicitly export it, and that screen exists only in debug builds. Release builds do not show it.

## Sensors and location

- Motion sensors are read live to move the dots. The release app does not save the raw stream. Debug builds have an optional local recorder and can include GPS coordinates when permitted.
- In release builds, location is used only if you turn on the Lab "speed flow". It is used live and is not stored.
- Activity recognition (car ride, walking) is done with Google Play services on the device. MotionCues receives only the result.

## Permissions

Display over other apps, Notifications, Physical activity (optional), Location (only for speed flow), Foreground service, Vibrate, Run at startup. Each is used only for the feature described in the README.

## Third parties

No ads, no analytics, no tracking. Google Play services provide activity recognition. The optional letter task requests a local voice from the system speech engine.

## Changes

If this policy changes, the new text and date will appear in this file.

## Contact

Open an issue on GitHub Issues: https://github.com/kantemiir/MotionCues-Android/issues

---

## Политика конфиденциальности

Дата вступления в силу: 2026-12-20

### Кратко

У релизной версии нет разрешения на интернет, аккаунтов, аналитики и рекламы. Кнопка обратной связи открывает GitHub в браузере без автозаполнения сведений о телефоне.

### Что остаётся на телефоне

- Ваши настройки, время последнего события активности, счётчик загрузок и отметки включения и остановки для отсеивания устаревших событий.
- Локальный журнал событий для диагностики (например, когда подсказки включались и выключались, и ошибки, модель устройства, версия Android, длительность сеанса и суммарная оценка движения). Сам он телефон не покидает. Им можно поделиться, только если вы сами его выгрузите, а этот экран есть лишь в отладочных сборках. В релизных сборках его нет.

### Датчики и местоположение

- Датчики движения читаются на лету, чтобы двигать точки. Релизная версия не сохраняет поток показаний. В отладочной сборке можно отдельно включить локальную запись, включая координаты GPS при наличии разрешения.
- В релизной сборке местоположение используется, только если вы включили в лаборатории «поток по скорости». Оно используется сразу и не сохраняется.
- Распознавание активности (поездка, ходьба) выполняют сервисы Google Play на самом телефоне. MotionCues получает только результат.

### Разрешения

Поверх других приложений, уведомления, физическая активность (необязательно), местоположение (только для потока по скорости), служба переднего плана, вибрация, запуск при загрузке. Каждое используется только для функции, описанной в README.

### Третьи стороны

Нет рекламы, аналитики и слежки. Сервисы Google Play распознают активность. Аудиозадачка запрашивает у системного синтезатора локальный голос для чтения букв.

### Изменения

Если политика изменится, новый текст и дата появятся в этом файле.

### Связь

Откройте заявку в GitHub Issues: https://github.com/kantemiir/MotionCues-Android/issues
