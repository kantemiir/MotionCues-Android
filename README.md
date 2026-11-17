# MotionCues

Личное Android-приложение против укачивания в машине: набор отключаемых методов
(подсказки движения, упреждающая вибрация и др.) и режим экспериментов, чтобы по
данным понять, что работает на конкретном человеке. Не медицинское изделие.

Текущий этап: **0 — окружение**. Приложение показывает один экран
«Этап 0: приложение установлено и работает».

## Стек

| | |
|---|---|
| Язык / UI | Kotlin, Jetpack Compose, Material 3 |
| Сборка | Gradle 9.9.1 (wrapper), Android Gradle Plugin 9.5.1, Kotlin 2.4.21 |
| JDK | 17 или новее (Android Studio приносит свой JDK 21) |
| minSdk / targetSdk | 31 (Android 12) / 36 (Android 16) |
| compileSdk | 37 — этого требуют текущие AndroidX; поведение приложения задаёт targetSdk |

## Сборка и установка на телефон (Windows)

1. Установите [Android Studio](https://developer.android.com/studio) и откройте папку
   проекта. Studio сама скачает SDK; если попросит SDK Platform 37 — согласитесь.
2. Включите отладку по USB на Xiaomi (HyperOS):
   - Настройки → Об устройстве → 7 раз нажмите на «Версия ОС» (HyperOS).
   - Настройки → Расширенные настройки → Для разработчиков:
     включите «Отладка по USB» и «Установка через USB»
     (для последнего нужен вход в Mi-аккаунт и иногда SIM-карта).
   - Подключите телефон кабелем и на телефоне разрешите отладку для этого ПК.
3. Проверьте, что телефон виден (PowerShell, в папке проекта):

```bash
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" devices
```

4. Соберите и установите:

```bash
.\gradlew.bat installDebug
```

   Или вручную готовый APK:

```bash
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\debug\app-debug.apk
```

## Сборка в Linux / облаке

```bash
./gradlew assembleDebug testDebugUnitTest
```

Нужен Android SDK с `platforms;android-37.0` и путь к нему в `ANDROID_HOME`
или `local.properties` (`sdk.dir=...`).
