# Локальный релиз Safe Plus Plus

Скрипт запускается на Mac. Gradle собирает Android APK, Cargo и Xcode собирают две версии macOS. Локальный Docker Desktop собирает Linux x64 и Windows x64 через MinGW в контейнере linux/amd64. GitHub Actions не используется. При первой сборке нужен интернет для загрузки зависимостей.

## Подготовка

1. Установите Python 3.12+, Xcode Command Line Tools, Rust через rustup, JDK 25 с keytool, Android SDK Platform 37.0 и Build Tools 37.0.0. Скрипт ищет SDK через ANDROID_HOME, ANDROID_SDK_ROOT, local.properties или ~/Library/Android/sdk.
2. Запустите Docker Desktop с поддержкой linux/amd64. На Mac с Apple Silicon выполните

   ```sh
   source "$HOME/.cargo/env"
   rustup target add x86_64-apple-darwin
   ```

3. В корневом файле `.env` задайте `GHCR_USERNAME` (логин владельца токена) и `GHCR_TOKEN`. Пример есть в [.env.example](.env.example). Для [создания релиза](https://docs.github.com/en/rest/releases/releases#create-a-release) и [тега](https://docs.github.com/en/rest/git/refs#create-a-reference) нужен токен GitHub с доступом к репозиторию origin и правами Contents на чтение и запись. Одних прав на Packages недостаточно. Ограничьте доступ командой `chmod 600 .env`.
4. Для обновлений уже выпущенного APK укажите путь к прежнему ключу в `ANDROID_KEYSTORE` и его имя в `ANDROID_KEY_ALIAS`. Только для первого выпуска без существующего ключа выполните `./release.py --init-key`. По умолчанию ключ создаётся в `~/.config/safepp/release.p12` с именем `safepp`. Сохраните резервную копию ключа и пароля. Скрипт спросит пароль при сборке. Если пароль ключа отличается, задайте `ANDROID_KEY_PASSWORD` в .env.
5. Проверьте инструменты и параметры без публикации

   ```sh
   ./release.py --check
   ./release.py v1.0.1 --dry-run
   ```

## Выпуск

Сначала закоммитьте изменения, включая файлы сборки. Если ветки release ещё нет, из нужного коммита выполните

```sh
git switch -c release
git push -u origin release
```

Для следующих выпусков обновите ветку release и отправьте её в origin. Скрипт берёт архив локальной ветки release, а при её отсутствии использует origin/release после `git fetch origin`. Незакоммиченные файлы в сборку не входят. Для публикации коммит должен совпадать с release на GitHub.

Для сборки и публикации одной командой укажите новую версию

```sh
./release.py v1.0.1
```

Для проверки пакетов перед публикацией можно разделить этапы

```sh
./release.py v1.0.1 --build-only
# Проверьте пакеты в dist/v1.0.1/
./release.py v1.0.1 --publish-only
```

Версия задаётся во временной копии. Android versionCode равен major × 1 000 000 + minor × 1 000 + patch. Minor и patch ограничены 999. Для обновления увеличивайте версию.

В релиз попадут подписанный APK, два ZIP с macOS .app, ZIP с Windows EXE, Linux tar.gz и SHA256SUMS.txt. Файл commit.txt остаётся локально. macOS использует подпись ad hoc без нотариального заверения Apple. Windows EXE без подписи издателя. Linux собирается на Debian Bookworm и требует графической среды.

Перед загрузкой скрипт проверяет коммит и контрольные суммы. После загрузки в черновик он повторно сверяет ветку, создаёт тег на собранном коммите и публикует релиз. При сбое проверьте черновик и тег в GitHub. Они могут сохраниться. Существующий тег скрипт не перемещает. Для повторной загрузки после устранения конфликта используйте --publish-only. Для пересборки предварительно переместите старый каталог версии из dist.
