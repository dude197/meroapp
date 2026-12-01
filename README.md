# Mero Backend

Серверная часть Mero на Kotlin + Ktor: пользователи, события, участие, личные и групповые чаты, уведомления, иерархия ролей, Timepad и геокодирование.

## Требования

- JDK 21;
- PostgreSQL для production, либо встроенная H2 для локальной разработки;
- Timepad API token для внешних событий.

## Локальный запуск

```powershell
$env:JAVA_HOME="C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat run
```

По умолчанию создаётся файловая БД `data/mero`. Менять схему вручную не требуется.

- API: `http://localhost:8080/api/v1`
- Swagger UI: `http://localhost:8080/docs`
- OpenAPI: `http://localhost:8080/openapi.yaml`
- Health: `http://localhost:8080/health`

Демо-аккаунт только для разработки: `+79000000001` / `admin123`, роль `superAdmin`. В production его создание запрещено конфигурацией.

## Timepad

Создайте локальный файл `local.properties`, который исключён из Git:

```properties
TIMEPAD_TOKEN=ваш_токен
```

Также можно использовать переменную окружения `TIMEPAD_TOKEN`. Она имеет приоритет над файлом. Не помещайте токен в исходный код или Git.

Backend самостоятельно загружает события Москвы и Московской области за 7 дней, обрабатывает пагинацию, даты и координаты. Геокодирование выполняется через Nominatim; результаты сохраняются в таблице `geocoding_cache`.

## PostgreSQL

Запуск БД:

```powershell
docker compose up -d postgres
```

Настройка backend:

```powershell
$env:DATABASE_URL="jdbc:postgresql://localhost:5432/mero"
$env:DATABASE_USER="mero"
$env:DATABASE_PASSWORD="mero"
.\gradlew.bat run
```

Для production дополнительно задайте:

```text
APP_ENV=production
JWT_SECRET=случайная строка не короче 32 символов
DATABASE_URL=jdbc:postgresql://...
DATABASE_USER=...
DATABASE_PASSWORD=...
TIMEPAD_TOKEN=...
SEED_DEMO_ADMIN=false
```

## Роли

- `user` — обычный пользователь;
- `moderator` — создание/редактирование событий и модерация чатов событий;
- `admin` — дополнительно удаление событий и управление профилями;
- `superAdmin` — дополнительно назначение ролей через `PATCH /api/v1/admin/users/{id}/role`.

## Авторизация и ошибки

После входа или регистрации передайте JWT:

```text
Authorization: Bearer <token>
```

Ошибки возвращаются в едином формате:

```json
{
  "error": "Описание ошибки",
  "message": "Описание ошибки"
}
```

## Проверка

```powershell
.\gradlew.bat clean build
```

Тесты используют отдельные in-memory БД H2 и не изменяют локальные данные.
>>>>>>> d0a3002 (Добавить роли, Timepad, уведомления и API-документацию)
