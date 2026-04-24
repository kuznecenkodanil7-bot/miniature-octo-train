# AFK Timer — Fabric 1.21.11

Серверный/универсальный Fabric-мод для Minecraft **1.21.11**, который отмечает игрока AFK после бездействия и показывает таймер.

## Что умеет

- Помечает игрока AFK после заданного времени без движения и поворота камеры.
- Пишет в чат, когда игрок отошёл и когда вернулся.
- Показывает AFK-таймер в actionbar.
- Команды:
  - `/afktimer status` — личный статус и время бездействия.
  - `/afktimer list` — список AFK-игроков.
  - `/afktimer reload` — перезагрузка конфига, нужен OP 2+.
  - `/afktimer set <seconds>` — изменить AFK-порог и сохранить конфиг, нужен OP 2+.

## Требования

- Minecraft Java Edition 1.21.11
- Java 21
- Fabric Loader 0.18.4 или совместимый 0.18.x
- Fabric API 0.141.3+1.21.11
- Gradle 9.x для сборки, если в проекте нет wrapper-файлов

## Сборка

В папке проекта:

```bash
gradle build
```

Готовый `.jar` будет здесь:

```text
build/libs/afk-timer-1.0.0.jar
```

Положи этот файл в папку `mods` сервера или клиента. Для сервера также положи Fabric API в `mods`.

## Конфиг

После первого запуска появится файл:

```text
config/afk-timer.json
```

Пример:

```json
{
  "afkAfterSeconds": 300,
  "broadcastWhenAfk": true,
  "broadcastWhenBack": true,
  "showActionbarWhenAfk": true,
  "showActionbarWhileActive": false,
  "actionbarEverySeconds": 5,
  "movementEpsilon": 0.01,
  "rotationEpsilonDegrees": 1.0
}
```

## Важно

Этот мод считает активностью движение игрока и поворот камеры. Чат/инвентарь без движения камеры не сбрасывают таймер — это сделано без mixin-хуков, чтобы мод был проще и стабильнее на 1.21.11.
