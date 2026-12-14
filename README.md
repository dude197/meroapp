# Mero Android

Нативное Android-приложение Mero на Kotlin + Jetpack Compose. Отдельно от Flutter и backend.

## Технологии

- Kotlin 2.2.20;
- Jetpack Compose / Material 3;
- Ktor Client + OkHttp;
- OSMDroid с тёмными тайлами CartoDB/OpenStreetMap;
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
- список событий и фильтры;
- карта с маркерами координат;
- карточка события;
- запись и отмена участия;
- профиль и выход;
- обработка ошибок и состояний загрузки.

## Дизайн

Используются токены UX/UI-пакета «Ночная Москва»: `colors.xml`, `dimens.xml` и `assets/design-tokens.json`. Основной акцент — янтарный `#E9B457`, навигация — голубая `#8FB6E8`, фон — `#111111`.
