# Changelog / История изменений

## 2.2 — Android v2.2 / Windows v1.0 / Linux v1.1

| English | Русский |
| --- | --- |
| Added Battery optimization to Settings / Logs and licenses. Offer battery optimization exemption is enabled by default.<br>The app offers to exempt Igareck AntiDPI from Android battery optimization on first launch after a fresh installation and when you manually activate Regular or Root mode.<br>The Request exemption manually button is in the same section.<br>The exemption helps prevent the network module from losing activation due to Android battery optimization. | Добавлен раздел «Оптимизация батареи» в меню «Настройки Логи и лицензии». Опция «Предлагать исключение из оптимизации батареи» активирована по умолчанию.<br>По умолчанию приложение предлагает системное исключение Igareck AntiDPI из оптимизации батареи Android (отключает режим энергосбережения Android для приложения Igareck AntiDPI) при первом запуске после чистой установки и при ручной активации Обычного режима или Root.<br>Кнопка «Запросить исключение вручную» доступна в том же разделе.<br>Данная опция, когда активирована, позволяет избежать потери активации сетевого модуля, возникающей из-за работающего режима энергосбережения Android. |
| Added Choose apps to Root mode settings. When enabled, traffic processing is limited to the selected apps. System-wide processing remains the default. | В настройки Root-режима добавлено меню «Выбрать приложения». При включении обрабатывается трафик выбранных приложений. По умолчанию действует системная обработка. |
| Fixed APK signature verification for in-app updates on older Android versions. The app asks Android to read the downloaded APK’s signing certificate and checks it against the installed app’s certificate. | Исправлена проверка подписи APK при обновлении из приложения на старых версиях Android. Приложение запрашивает у системы сертификат загруженного APK и сверяет его с сертификатом установленной версии. |
| This release includes unchanged Windows v1.0 and Linux v1.1 files from `v1.3`. | В релиз входят неизмененные файлы Windows v1.0 и Linux v1.1 из `v1.3`. |

## 2.1 — Android v2.1 / Windows v1.0 / Linux v1.1

| English | Русский |
| --- | --- |
| Fixed Regular mode activation over Wi-Fi when ADB requires pairing again. The app explains how to enter a new code and pauses background connection attempts. Successful pairing or a verified manual connection resumes automatic restoration. | Исправлена активация Обычного режима по Wi-Fi, когда ADB требует повторного сопряжения. Приложение подсказывает, как ввести новый код, и приостанавливает фоновые попытки подключения. Успешное сопряжение или подтверждённое ручное подключение возобновляет автовосстановление. |
| Fixed a `Handler/Looper` error during Regular mode strategy startup on Android 8–10. The network module obtains `EthernetManager` on the worker's main thread and checks for the required Ethernet/TAP APIs before creating a TAP interface. | Устранена ошибка `Handler/Looper` при запуске стратегии в Обычном режиме на Android 8–10. Сетевой модуль получает `EthernetManager` в главном потоке worker и проверяет наличие необходимых API Ethernet/TAP до создания TAP. |
| Fixed cleanup of records left by a v2.0 startup failure on Android 8–10 firmware without `EthernetManager.setIncludeTestInterfaces`. The app clears the record after verifying that the previous network module has exited and its TAP and engine resources have been released. | Исправлена очистка записей, оставшихся после сбоя запуска в v2.0 на Android 8–10 без метода `EthernetManager.setIncludeTestInterfaces`. Запись удаляется после проверки, что старый сетевой модуль завершился, а TAP и движок освобождены. |
| Fixed the strategy startup message in Regular mode. If the local SOCKS5 port is in use, the app shows the address and asks you to choose a different port. | Исправлена диагностика запуска стратегии в Обычном режиме. Если локальный порт SOCKS5 занят, приложение показывает адрес и предлагает выбрать другой порт. |
| This release includes unchanged Windows v1.0 and Linux v1.1 files from `v1.3`. | В релиз входят неизмененные файлы Windows v1.0 и Linux v1.1 из `v1.3`. |

## 2.0 — Android v2.0 / Windows v1.0 / Linux v1.1

| English | Русский |
| --- | --- |
| Added Root Mode with IPv4 traffic processing via nfqws2 and NFQUEUE, as in the Linux version. Normal Mode (Regular Mode) uses the network module and a local SOCKS5 proxy. | Добавлен Root режим с обработкой IPv4-трафика через nfqws2 и NFQUEUE, как в Linux-версии. Обычный режим использует сетевой модуль и локальный SOCKS5. |
| Root Mode: requires Android 8 and later. | Root режим: активация доступна с Android 8. |
| Regular Mode: USB activation supports Android 8 and later. Wi-Fi activation requires Android 11 or later. | Обычный режим: USB-активация доступна с Android 8, а активация по Wi-Fi — с Android 11. |
| Configure the local SOCKS5 port on the network module menu. | Порт локального SOCKS5 настраивается в меню сетевого модуля. |
| Website checks support 1–5 parallel TCP strategy checks in Regular and Root modes. | В Обычном и Root режимах проверка сайтов поддерживает от одной до пяти параллельных проверок TCP-стратегий. |
| Added a manual check for updates from GitHub in Settings. Android asks you to confirm installation of the downloaded APK. | Добавлена ручная проверка обновлений из GitHub в настройках. Установку загруженного APK нужно подтвердить в Android. |
| Fixed an issue causing intermittent activation loss in the network module (Regular Mode), most commonly after switching from Wi-Fi to mobile data: a new option, “Change system USB mode on activation”, has been added to the network module menu. It is enabled by default. On activation, the network module saves the current USB configuration and selects a mode without file transfer. Stopping the module restores the saved configuration. The module must be restarted after enabling or disabling this option. | Исправлена проблема периодической потери активации сетевого модуля (обычный режим), чаще всего возникавшая после перехода с Wi-Fi на мобильную сеть: в меню сетевого модуля добавлена новая опция «Менять системный режим USB при активации». Опция включена по умолчанию. При активации сетевой модуль сохраняет текущую конфигурацию USB и выбирает режим без передачи файлов. При остановке модуль возвращает сохранённую USB-конфигурацию. После включения/отключения опции требуется перезапуск модуля. |
| Fixed an issue that could incorrectly block strategy startup in Regular mode. Improved Ethernet interface detection and resource checks during network module startup and shutdown. The cleanup check could mistakenly identify the device's Ethernet interface `eth0` as an Igareck AntiDPI interface left over from a previous run, causing startup to fail with an `IOException`. | Исправлена ложная блокировка запуска стратегии в обычном режиме. Уточнено обнаружение интерфейсов Ethernet и проверка ресурсов при запуске и остановке сетевого модуля. При проверке ресурсов предыдущего запуска приложение могло принять штатный Ethernet-интерфейс `eth0` за остаточный интерфейс Igareck AntiDPI и прервать запуск с `IOException`. |
| Fixed main screen recovery after the Android System WebView renderer exits. If it exits in the background, Igareck AntiDPI recreates the WebView when you return to the app. | Исправлено восстановление главного меню после завершения процесса отрисовки Android System WebView. Если это произошло в фоне, Igareck AntiDPI пересоздаёт WebView при возвращении в приложение. |
| In-app screens now follow the main menu's responsive layout. In portrait, they fill the available width. In landscape, the container is centered and capped at 760 dp. With 16 dp of padding on each side, up to 728 dp is available for content. | Внутренние экраны приведены к схеме вёрстки главного меню. В портретной ориентации они занимают всю доступную ширину. В альбомной ориентации контейнер центрируется и ограничивается шириной 760 dp. С учётом боковых отступов по 16 dp для содержимого остаётся до 728 dp. |
| Adapted the main menu for older Android System WebView versions, including on Android 8. Restored rounded corners on mode buttons and drop-down menus, along with text sizes and spacing. | Адаптирована вёрстка главного меню для старых версий Android System WebView, в том числе на Android 8. Восстановлены скругления кнопок режимов и выпадающих списков, размеры текста и отступы. |
| This release includes unchanged Windows v1.0 and Linux v1.1 files from `v1.3`. | В релиз входят неизмененные файлы Windows v1.0 и Linux v1.1 из `v1.3`. |

## 1.3 — Android v1.1 / Windows v1.0 / Linux v1.1

| English | Русский |
| --- | --- |
| A network change preserves the requested strategy. If Android stops the network module, the app waits for activation and resumes the strategy after confirming cleanup of the previous run. | При смене сети приложение сохраняет запрос на запуск стратегии. Если Android завершил сетевой модуль, приложение ждёт доступной активации и возобновляет стратегию после освобождения ресурсов прежнего запуска. |
| Fixed restarting after Stop, switching strategies, and website checks on devices that temporarily report the name of a stale TAP interface. | Исправлены повторный запуск после «Стоп», смена стратегии и проверка сайтов на устройствах, где Android временно сообщает имя прежнего TAP-интерфейса. |
| Missed app heartbeats are logged. An ordinary strategy keeps running while the network module is alive. Reopening the app reconnects to that strategy. | Пропуск сигнала активности от приложения записывается в журнал. Обычная стратегия продолжает работать, пока запущен сетевой модуль. При повторном открытии приложение подключается к действующей стратегии. |
| The activation screen shows separate Wi-Fi and USB debugging states. It warns about a possible loss of activation on network changes when USB debugging is off. | Экран активации показывает состояния отладки по Wi-Fi и USB. При выключенной USB-отладке показано предупреждение о возможной потере активации при смене сети. |
| The app searches for the wireless debugging port sooner after a USB debugging change. With automatic recovery enabled, it can restart wireless debugging once and retain pairing. The reactivation screen advises waiting 15 seconds. | После изменения USB-отладки приложение быстрее ищет доступный порт беспроводной отладки. При включённом автовосстановлении может один раз перезапустить беспроводную отладку, сохраняя сопряжение. Под статусом повторной активации показана подсказка подождать 15 секунд. |
| The release reuses the Windows v1.0 and Linux v1.1 installers from tag `v1.2`. | В релиз вошли установщики Windows v1.0 и Linux v1.1 из тега `v1.2`. |

## 1.2 — Android v1.0 / Windows v1.0 / Linux v1.1

| English | Русский |
| --- | --- |
| First public release for Android. | Первый публичный выпуск для Android. |
| The v1.2 release also includes Windows v1.0 and Linux v1.1. The installers for both platforms are carried over from the v1.1 release. | В релиз v1.2 также входят Windows v1.0 и Linux v1.1. Установочные файлы обеих платформ совпадают с опубликованными в релизе v1.1. |
| Activate the network module over Wi-Fi or over USB from a computer. | Активация сетевого модуля по Wi-Fi или через USB с компьютера. |
| The USB screen shows the connection status and commands for Windows, Linux, and macOS. | Отдельный экран USB с текущим статусом и командами для Windows, Linux и macOS. |
| Local SOCKS5 for VPN and Tor clients at `127.0.0.1:1080` by default. | Локальный SOCKS5 для VPN/Tor-клиентов. Адрес по умолчанию — `127.0.0.1:1080`. |
| Select, start, apply, and stop TCP, QUIC, and Discord/STUN strategies. | Выбор/запуск/применение/остановка TCP/UDP/Discord стратегий. |
| 484 TCP strategies (45 Golden and 439 Silver), QUIC Q1–Q5, and Discord/STUN D1–D8. | 484 TCP-стратегии (45 Golden и 439 Silver), QUIC Q1–Q5 и Discord/STUN D1–D8. |
| TCP strategy checks for YouTube, Discord, LinkedIn, Facebook, X, and Threads with (pass) and (unstable) results. | Проверки TCP-стратегий для YouTube, Discord, LinkedIn, Facebook, X и Threads с метками (pass) и (unstable). |
| Russian and English interfaces, VPN and Tor client guides, connection diagnostics, and log export. | Русский и английский интерфейсы, инструкции для VPN/Tor-клиентов, диагностика соединений и экспорт журналов. |
| Light and dark themes, with a switch in Logs and licenses. | Светлая и тёмная темы с переключателем в «Логах и лицензиях». |
| One signed APK for Android 11 and later on arm64-v8a, armeabi-v7a, and x86\_64. | Один подписанный APK для Android 11+ с arm64-v8a, armeabi-v7a и x86\_64. |

## 1.1 — Linux

| English | Русский |
| --- | --- |
| Linux is updated to v1.1. Windows remains at v1.0. | Linux обновлён до v1.1. Windows остаётся на v1.0. |
| Run from an existing terminal without requiring GNOME Terminal, including KDE and SSH sessions. | Запуск из текущего терминала без обязательного GNOME Terminal, в том числе в KDE и через SSH. |
| Desktop launchers can use Konsole, Xfce Terminal, MATE Terminal, XTerm, or the system terminal alternative. | Ярлыки могут использовать Konsole, Xfce Terminal, MATE Terminal, XTerm или системную альтернативу терминала. |
| Fall back to the current terminal if the GNOME artwork window cannot be prepared. Application failures never trigger a second launch. | При ошибке подготовки окна GNOME используется текущий терминал. Ошибки самой программы не вызывают повторный запуск. |
| Detect ready dependencies automatically on other distributions; retain the --skip-deps option. | Автоматическое определение готовых зависимостей в других дистрибутивах; параметр --skip-deps сохранён. |
| Select a mapped non-root UID/GID in containers and report missing privileges before strategy validation. | Выбор доступного непривилегированного UID/GID в контейнерах и диагностика недостающих прав до проверки стратегий. |
| Print tracebacks and save private error logs. | Вывод traceback и сохранение подробных журналов ошибок с ограниченными правами доступа. |
| Keep all 484 strategies and the pinned compatible Zapret2 commit unchanged. | Все 484 стратегии и закреплённый совместимый коммит Zapret2 сохранены. |
| Include the changes contributed by @egorguslyan in PR #2. | Включены изменения @egorguslyan из PR #2. |

## 1.0

| English | Русский |
| --- | --- |
| First public release of Igareck AntiDPI CLI. | Первый публичный выпуск Igareck AntiDPI CLI. |
| Support for Windows 10/11 x64 and Ubuntu/Debian Linux x64. | Поддержка Windows 10/11 x64 и Linux Ubuntu/Debian x64. |
| 484 strategies: 45 Golden and 439 Silver. | 484 стратегии: 45 Golden и 439 Silver. |
| Switch and restart strategies, and change the network adapter. | Переключение и перезапуск стратегий, смена сетевого адаптера. |
| Built-in YouTube availability check. | Встроенная проверка доступности YouTube. |
| Program installation and uninstallation. | Установка и удаление программы. |
