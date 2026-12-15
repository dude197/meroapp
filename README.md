# Mero Android

Нативное Android-приложение Mero на Kotlin + Jetpack Compose. Отдельно от Flutter и backend.

## Технологии

- Kotlin 2.2.20;
- Jetpack Compose / Material 3;
- Ktor Client + OkHttp;
- OSMDroid с CartoDB Dark, дисковым кэшем и тёмным OpenStreetMap fallback при требовании API key;
- FusedLocationProviderClient для геопозиции;
- Material BottomSheetDialogFragment и Coil для карточек событий;
- EncryptedSharedPreferences для JWT;
- JUnit, MockWebServer и coroutines-test.

## Backend

Сначала запустите `C:\Users\Egor\Desktop\mero_backend`.

По умолчанию приложение обращается к Android-эмулятору:

```text
http://10.0.2.2:8080/api/v1
```

Изменить адрес можно параметром Gradle:

```powershell
.\gradlew.bat assembleDebug -PAPI_BASE_URL="http://192.168.0.100:8080/api/v1"
```

Для production нужен HTTPS.

## Запуск

Откройте проект в Android Studio, выберите устройство и нажмите Run, либо:

```powershell
$env:JAVA_HOME="C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat installDebug
```

Нужен подключённый эмулятор или Android-устройство.

Сборка APK:

```powershell
.\gradlew.bat assembleDebug
```

Результат: `app/build/outputs/apk/debug/app-debug.apk`.

## Тесты

```powershell
.\gradlew.bat test
```

## Реализовано

- вход и регистрация через Kotlin backend;
- безопасное сохранение JWT на устройстве;
- список событий, поиск, мультивыбор категорий, даты, бесплатные события и радиус при доступной геолокации;
- локальные события Mero и события Timepad через backend;
- карта с лимитом 60 событий и центроидной кластеризацией по зуму;
- обычные, live, hot, мульти- и кластерные метки;
- двухшаговое превью и выдвижная карточка события 32%/92%;
- реальная геопозиция с обновлениями и follow-режимом, без подмены координат fallback-точкой;
- расстояния только при доступной геопозиции;
- избранное, запись и отмена участия;
- чаты событий с отправкой сообщений;
- профиль, уведомления, настройки и выход;
- обработка ошибок, загрузки, пустых состояний и отсутствия сети.

## Адаптивность

- учитываются status/navigation bars и клавиатура;
- контролы растут вместе с системным шрифтом, строки событий перестраиваются на узких экранах;
- поиск, формы, черновик чата, фильтры и камера сохраняются при повороте;
- категории находятся в фильтрах, а список рядом по умолчанию свёрнут и раскрывается по нажатию;
- геолокация и MapView останавливаются при переходе приложения в фон;
- проверены portrait, landscape, экран 720×1600 и fontScale 1.0/1.3/2.0.

## Дизайн

Используются токены UX/UI-пакета «Ночная Москва»: `colors.xml`, `dimens.xml` и `assets/design-tokens.json`. Основной акцент — янтарный `#E9B457`, навигация — голубая `#8FB6E8`, фон — `#111111`.
