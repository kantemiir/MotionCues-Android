# MotionCues

**[Download 1.0.3 for Android 12+](https://github.com/kantemiir/MotionCues-Android/raw/refs/heads/main/downloads/MotionCues-1.0.3.apk)** · [SHA-256](downloads/MotionCues-1.0.3.apk.sha256) · [Русский](#русский)

MotionCues puts moving dots along the edges of your screen while you read, watch videos or message friends in a car. They respond to turns, acceleration and braking. These cues may help some passengers feel less motion sickness. The effect varies.

Free and ad-free. No account or internet permission. [MIT license](LICENSE).

| Main screen | Getting started | Turning | Night reading | Horizon |
|---|---|---|---|---|
| ![Main screen](docs/screenshots/home.png) | ![Passenger tips](docs/screenshots/welcome.png) | ![Dots during a turn](docs/screenshots/turn.png) | ![Dots on a dark page](docs/screenshots/night.png) | ![Horizon markers](docs/screenshots/horizon.png) |

Rendered with the Android UI tests in Russian using sample text and simulated motion. The app also supports English.

## Getting started

1. Download the APK above. Allow your browser or file manager to install this APK if Android asks.
2. Open MotionCues and grant **Display over other apps**. Start manually or use the Quick Settings tile.
3. Ride facing forward. Keep the road in view. Stop if you feel worse. **Passengers only.** This is not a medical device.

When facing forward, the dots move up during braking, down during acceleration and toward the outside of a turn. Protected screens may hide the overlay.

## Controls and privacy

- Choose Dots, Horizon or Marking. Adjust motion strength, size, brightness, depth and trails.
- Manual mode works offline. Optional automatic ride detection needs Google Play services and physical activity permission. Detection can be delayed or mistaken.
- Location is optional for the experimental GPS feature. Settings and diagnostic events stay on the device. The release build excludes the raw ride recorder.
- Helpers and Lab features are optional. Their benefit in this app has not been established.

[Privacy and permissions](PRIVACY.md) · [Changes](CHANGELOG.md) · [Tests and limitations (Russian)](AUDIT.md) · [Report an issue](https://github.com/kantemiir/MotionCues-Android/issues)

## Русский

**[Скачать APK 1.0.3 для Android 12+](https://github.com/kantemiir/MotionCues-Android/raw/refs/heads/main/downloads/MotionCues-1.0.3.apk)** · [Контрольная сумма](downloads/MotionCues-1.0.3.apk.sha256)

Пока вы читаете, смотрите видео или переписываетесь в машине, по краям экрана двигаются точки. Они реагируют на повороты, разгон и торможение. Некоторым пассажирам это может помочь легче перенести поездку. Эффект индивидуален.

Бесплатно, без рекламы и регистрации. Приложение не запрашивает доступ к интернету. [Лицензия MIT](LICENSE).

### Как начать

1. Скачайте APK и при необходимости разрешите установку из браузера или файлового менеджера.
2. Разрешите показ поверх других приложений. Включите подсказки вручную или через плитку быстрых настроек.
3. **Только для пассажиров.** Сядьте лицом вперёд и держите дорогу в поле зрения. Если стало хуже, отложите телефон. Приложение не является медицинским изделием.

При торможении точки смещаются вверх, при разгоне вниз, в поворотах наружу. Защищённые экраны могут скрывать подсказки. На снимках выше показаны экраны из тестов интерфейса с примером текста и имитацией движения.

### Настройки

- Выберите «Точки», «Горизонт» или «Разметка». Можно менять силу движения, размер, яркость, глубину и шлейф.
- Ручной режим работает офлайн. Для автостарта нужны сервисы Google Play и разрешение на распознавание физической активности. Возможны ошибки и задержки.
- Геолокация нужна только для экспериментальной функции GPS. Настройки и журнал событий остаются на телефоне. В релизе нет записи исходных данных поездки.
- Помощники и лаборатория включаются по желанию. Их эффективность в приложении пока не проверена.

[Приватность](PRIVACY.md) · [Проверки и ограничения](AUDIT.md) · [Обратная связь](https://github.com/kantemiir/MotionCues-Android/issues)

## Build / Сборка

JDK 21 · Android SDK 37 · Gradle Wrapper

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
./gradlew :app:assembleRelease
```

Release builds are unsigned without your own signing key. Для подписи релизной сборки нужен собственный ключ.

## Credits / Благодарности

Developed with AI assistance. При разработке использовался ИИ.

[MIT](LICENSE) covers the project code. Third-party components retain their own licenses, including [Sofia Sans](app/src/main/assets/licenses/SofiaSans-OFL.txt) and [Sofia Sans Condensed](app/src/main/assets/licenses/SofiaSansCondensed-OFL.txt).
