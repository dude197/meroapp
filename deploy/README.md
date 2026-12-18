# Сервер Mero в России

Нужен Linux-сервер в РФ с Docker Engine и Compose v2. Направьте DNS-запись домена API на сервер. Откройте TCP 80 и 443 для Caddy. Ограничьте SSH доверенными адресами. Порты базы и Ktor публиковать не нужно.

Распакуйте архив на сервер или скачайте репозиторий. Сохраните соседние каталоги backend и deploy.

```sh
cd deploy
umask 077
cp -n .env.example .env
chmod 600 .env
```

Заполните .env на сервере до первого запуска.

- MERO_DOMAIN — имя хоста без https и пути, например api.example.ru.
- PG_ADMIN_PASSWORD, DATABASE_PASSWORD и JWT_SECRET — три разных случайных значения. Для каждого отдельно выполните `openssl rand -hex 32`.
- TIMEPAD_TOKEN — токен для загрузки событий Timepad. Без него проверьте работу приложения на собственных событиях.

Не добавляйте .env в Git и не пересылайте секреты в чат.

```sh
docker compose config --quiet
docker compose up -d --build
docker compose ps
docker compose logs --tail 60 api proxy
curl -fsS https://api.example.ru/health
```

Подставьте свой домен. Дождитесь выдачи сертификата и ответа со значениями status и database равными ok. Затем проверьте с телефона регистрацию, вход, события, аватары и чат двух тестовых аккаунтов.

При первом запуске PostgreSQL создаст роль mero без прав суперпользователя. Миграции выполнит API. Демопользователи отключены. Локальные учётные записи и переписки автоматически не переносятся. Изменение пароля в .env после создания базы само по себе не меняет пароль роли в PostgreSQL.

До запуска настройте регулярное резервное копирование базы и файлов в отдельное защищённое хранилище в РФ. Проверьте восстановление на отдельном экземпляре. Пример ручной копии при остановленной записи в API из каталога deploy на Linux

```sh
set -e
umask 077
backup=$(mktemp -d "$HOME/mero-backup.XXXXXXXX")
docker compose stop api
trap 'docker compose start api' EXIT
docker compose exec -T db pg_dump -U postgres -Fc mero > "$backup/mero.dump"
docker compose cp api:/app/data/uploads "$backup/uploads"
docker compose start api
trap - EXIT
```

Перед обновлением сделайте копию и сохраните предыдущую версию. Обновите исходники и повторите сборку и проверку /health. Не используйте `docker compose down -v`, иначе удалятся постоянные данные.

[Подготовка Android и карточка RuStore](RUSTORE.md)
