# NOVA для Unraid® на Android

Управляйте контейнерами и виртуальными машинами, следите за дисками и проверяйте состояние домашнего сервера с телефона или планшета. В этом форке [NOVA](https://github.com/hellwand/nova) обзор можно собрать из **девяти встроенных расширений** и собственных JSON-карточек. Для каждого сервера сохраняется свой набор.

**[Скачать APK · NOVA 0.1.49 с расширениями · 3,4 МБ](https://github.com/AceAsket/nova/releases/download/ru-0.1.49-extensions/NOVA-0.1.49-extensions.apk)** · [Описание выпуска](https://github.com/AceAsket/nova/releases/tag/ru-0.1.49-extensions) · [SHA-256](https://github.com/AceAsket/nova/releases/download/ru-0.1.49-extensions/NOVA-0.1.49-extensions.apk.sha256)

Android 8.0 и новее · Русский, английский и немецкий · Предварительная сборка форка

## Расширения на планшете

На Lenovo TB321FU с Android 16 в книжной ориентации помещаются две колонки, в альбомной — три. Снимки сделаны в деморежиме. Нажмите на изображение, чтобы открыть его в полном размере.

| Каталог расширений | Docker и диски | Графики, ИБП и JSON |
|:---:|:---:|:---:|
| [<img src="docs/screenshots/extensions/catalog.png" width="290" alt="Каталог с переключателями и кнопками импорта">](docs/screenshots/extensions/catalog.png) | [<img src="docs/screenshots/extensions/overview.png" width="290" alt="Две колонки с проектами Compose, дисками, загрузками и избранным">](docs/screenshots/extensions/overview.png) | [<img src="docs/screenshots/extensions/metrics.png" width="290" alt="История нагрузки, заряд ИБП и импортированная карточка «Быстрая проверка»">](docs/screenshots/extensions/metrics.png) |

### Попробовать без сервера

1. При первом запуске нажмите **«Попробовать деморежим»**. Ключ API не нужен.
2. Откройте **Настройки → Расширения** и включите интересующие модули. Для пробы собственной карточки нажмите **Пример → Установить** и включите **«Быстрая проверка»**.
3. Вернитесь в **Обзор** и прокрутите вниз. Нажмите **«Настроить обзор»**, чтобы переместить или скрыть карточки.

| Расширение | Что можно сделать |
| --- | --- |
| Избранное Docker | Отметить контейнеры звёздочкой и открывать их прямо из обзора |
| Docker Compose | Посмотреть состав проекта и подтвердить групповой запуск или остановку контейнеров |
| Мониторинг дисков | Увидеть самые горячие диски, ошибки и число спящих дисков |
| Мониторинг ИБП | Проверить заряд, нагрузку и расчётное время автономной работы |
| История нагрузки | Сравнить загрузку ЦП, расход памяти и сетевой трафик за 1, 5 или 15 минут |
| Системный журнал | Найти нужную запись среди последних 200 строк syslog и отфильтровать предупреждения |
| Мониторинг серверов | Проверить доступность сохранённых серверов по HTTPS и состояние их массивов |
| Менеджер загрузок | Просмотреть очереди qBittorrent и SABnzbd |
| Медиацентр | Посмотреть очереди Sonarr и Radarr, недавние поступления в Jellyfin и Plex |

**Свои карточки.** Импортируйте [пример каталога](https://github.com/AceAsket/nova/blob/ru-0.1.49-extensions/examples/extensions/repository.json) из файла или вставьте [прямую ссылку](https://raw.githubusercontent.com/AceAsket/nova/ru-0.1.49-extensions/examples/extensions/repository.json) в поле **«По ссылке»** на обычном профиле. До установки NOVA показывает источник и поля. JSON-карточки выводят числовые показатели, шкалы и графики. Они не выполняют скрипты и не получают ключи API. Адрес для внешних показателей пользователь задаёт отдельно. В деморежиме сетевые запросы расширений выключены.

[Руководство на русском](https://github.com/AceAsket/nova/blob/ru-0.1.49-extensions/docs/extensions-ru.md) · [Формат JSON и создание расширений](https://github.com/AceAsket/nova/blob/ru-0.1.49-extensions/docs/extensions.md) · [Настройка сервисов](https://github.com/AceAsket/nova/blob/ru-0.1.49-extensions/docs/extensions-services.md)

<details>
<summary>Ещё снимки с планшета из предыдущей русской сборки</summary>

| Обзор сервера | Массив и диски |
|:---:|:---:|
| [<img src="docs/screenshots/tablet-ru/overview.png" width="420" alt="Сводка по серверу Tower, предупреждения и свободное место">](docs/screenshots/tablet-ru/overview.png) | [<img src="docs/screenshots/tablet-ru/array.png" width="420" alt="Состояние массива, проверка чётности и температуры дисков">](docs/screenshots/tablet-ru/array.png) |
| **Контейнеры Docker** | **Виртуальные машины** |
| [<img src="docs/screenshots/tablet-ru/docker.png" width="420" alt="Поиск контейнеров, доступные обновления и нагрузка на процессор">](docs/screenshots/tablet-ru/docker.png) | [<img src="docs/screenshots/tablet-ru/vms.png" width="420" alt="Запущенные, приостановленные и выключенные виртуальные машины">](docs/screenshots/tablet-ru/vms.png) |

Снимки в книжной ориентации с локального тестового сервера — [обзор](docs/screenshots/tablet-ru/overview-portrait.png) и [массив на 256 ГБ](docs/screenshots/tablet-ru/array-portrait.png).

</details>

## Установка и обновление

1. Скачайте APK по ссылке в начале страницы и откройте его на устройстве. Если Android запросит разрешение на установку из этого источника, предоставьте его браузеру или файловому менеджеру, которым вы открыли файл.
2. NOVA использует язык системы. На Android 13 и новее язык можно выбрать отдельно в **Приложения → NOVA → Язык**.
3. Следите за [выпусками форка](https://github.com/AceAsket/nova/releases). Обновления устанавливаются вручную.

Сборка устанавливается рядом с оригинальной NOVA и хранит серверы и ключи отдельно. Имя пакета — `io.github.nofuturekid.nova.localized`. APK подписан локальным отладочным ключом форка. Предыдущую русскую сборку с той же подписью можно обновить без удаления данных.

## Подключение к Unraid

Нужен Unraid 7.x с включённым API / Connect. Минимальная версия Unraid API — **4.30.0**, для скорости сети — **4.35.0**.

1. В веб-интерфейсе Unraid откройте **Settings → Management Access → API** и создайте отдельный ключ для NOVA. Для просмотра данных начните с роли `VIEWER`.
2. В NOVA нажмите **«Добавить сервер»**, укажите имя и хотя бы один адрес. Для домашней сети заполните поле **«Локальный адрес»**, для Unraid Connect — **«Удалённый адрес»**.
3. Вставьте ключ, проверьте каждый адрес и сохраните профиль. Если настроены оба адреса, можно включить автоматический выбор. Для Wake-on-LAN откройте список серверов и укажите MAC-адрес сетевой карты.

<details>
<summary>Права API, оповещения и хранение данных</summary>

Для управления добавьте к роли `VIEWER` только нужные разрешения. Полный доступ `ADMIN` для NOVA не требуется.

| Действия | Разрешение |
| --- | --- |
| Запуск, остановка, перезапуск и обновление контейнеров | `DOCKER:UPDATE_ANY` |
| Управление виртуальными машинами | `VMS:UPDATE_ANY` |
| Запуск и остановка массива, управление проверкой чётности | `ARRAY:UPDATE_ANY` |
| Архивация уведомлений и возврат в непрочитанные | `NOTIFICATIONS:UPDATE_ANY` |
| Удаление уведомлений | `NOTIFICATIONS:DELETE_ANY` |
| Просмотр данных ИБП | `CONFIG:READ_ANY` |
| Чтение системного журнала | `LOGS:READ_ANY` |

В версиях Unraid API до 4.37.4 сервер мог разрешать архивацию и удаление уведомлений даже ключу с ролью `VIEWER`. [Права и совместимость](https://github.com/hellwand/nova/blob/b830decc625d39306f3270297c5f59ce81dab83c/README.md#api-key-permissions).

Фоновые проверки по умолчанию выключены. Чтобы получать предупреждения, включите **Настройки → Уведомления → Оповещения от серверов**. Нужен HTTPS. Первая проверка запоминает текущее состояние. По умолчанию интервал — 30 минут. Android может откладывать проверки.

Ключи API и подключения расширений хранятся на устройстве в зашифрованном виде. Сервисы загрузок и медиатеки используют отдельные учётные данные. Значки контейнеров могут загружаться с адресов из шаблонов Docker. [Обработка данных](https://github.com/AceAsket/nova/blob/ru-0.1.49-extensions/docs/privacy/POLICY.md).

</details>

## Сборка и перевод

[Ветка с расширениями](https://github.com/AceAsket/nova/tree/nova-extensions) · [Исходники выпуска](https://github.com/AceAsket/nova/tree/ru-0.1.49-extensions) · [Изменения](https://github.com/AceAsket/nova/blob/ru-0.1.49-extensions/CHANGELOG.md)

Для сборки версии с отдельным именем пакета используйте тег выпуска и сценарий Gradle из этого тега.

```sh
git clone --branch ru-0.1.49-extensions --depth 1 https://github.com/AceAsket/nova.git nova-extensions
cd nova-extensions
./gradlew -I gradle/standalone.init.gradle :app:assembleStoreRelease
```

В Windows вместо `./gradlew` используйте `.\gradlew.bat`. Готовый файл появится в `app/build/outputs/apk/store/release/`. Без собственного хранилища ключей Gradle подпишет APK отладочным ключом вашего компьютера.

[Как добавить язык](https://github.com/AceAsket/nova/blob/ru-0.1.49-extensions/docs/translations.md) · [Локальные проверки](https://github.com/AceAsket/nova/blob/ru-0.1.49-extensions/docs/local-build.md) · [Участие в разработке](https://github.com/AceAsket/nova/blob/ru-0.1.49-extensions/CONTRIBUTING.md) · [Архитектура](https://github.com/AceAsket/nova/tree/ru-0.1.49-extensions/docs/adr)

## Авторы и лицензия

Оригинальный проект — [hellwand/nova](https://github.com/hellwand/nova). © 2026 nofuturekid. Код распространяется по лицензии [GNU GPL v3.0](LICENSE).

Unraid® — зарегистрированный товарный знак Lime Technology, Inc. NOVA — независимый клиент сообщества. Проект не связан с Lime Technology и не имеет официальной поддержки или одобрения компании.
