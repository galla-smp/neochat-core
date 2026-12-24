# ChatCore

A configurable chat, tab-list, and moderation plugin for Paper 26.x, starting with 26.1. LuckPerms is optional; when installed, its contextual prefix and suffix are used in chat and in the tab list.

## Features

- Per-player chat cooldown and configurable bypass permission.
- Configurable chat format and tab-list name, header, and footer.
- Optional player chat colors and gradients through `chatcore.chat.color`.
- Configurable public join, leave, and first-join messages, plus private welcome messages for returning and first-time players.
- English by default, with French messages included.
- Repeated-message and message-burst spam detection with a persistent spam score from 0 to 10.
- Automatic and moderator-issued mutes.
- Case-insensitive blocked words and phrases loaded from `plugins/ChatCore/blocked_words.txt`, one per line.
- Player reports stored locally and delivered to online report receivers, with an optional HTTPS webhook.
- Daily moderation analytics, summarized over the last 30 days by `/chatcore stats`.

## Build

Requires JDK 25. The Gradle Wrapper downloads and uses the project's Gradle version automatically; no separate Gradle installation is needed.

```powershell
.\gradlew.bat build
```

The plugin JAR is created in `build/libs/`.

The project compiles against a stable Paper 26.1 API build and declares `26.1` as its minimum API version.

## Installation and storage

Copy the JAR into the server's `plugins` folder and start Paper. ChatCore creates `config.yml`, `blocked_words.txt`, and the selected storage on first start. JSON storage is the default and is saved to `plugins/ChatCore/moderation.json`.

To use MariaDB, set `storage.type` to `mariadb` in `config.yml`, configure the connection under `storage.mariadb`, and restart the server. ChatCore creates the configured tables if they do not exist. The database account needs permission to create tables and add the player-score columns, as well as read and write access. Use a dedicated account, set a strong password, and enable TLS when supported by the server.

The table names are configurable under `storage.tables`. The default player-score table is `players`. Its UUID column (default `uuid`) must exist and uniquely identify a player. The configured name, spam-score, and updated-at columns are added if missing; their names can be changed under `storage.columns`. Mutes, reports, and daily analytics are kept in separate tables. Storage connection, table, and column changes require a server restart.

## Moderation

- `/mute <player> [duration] [reason]` mutes an online player. Durations use `30s`, `10m`, `2h`, `1d`, or `permanent`; the default duration is configured by `moderation.manual-mute-duration`.
- `/unmute <player>` removes an online player's active mute.
- `/report <player> <reason>` reports an online player. Reports are recorded in the selected storage and server log.
- `/chatcore stats` shows report, spam, blocked-message, and mute totals for the last 30 days.
- `/chatcore reload` reloads messages, chat configuration, and `blocked_words.txt`. Changes to storage settings still require a restart.

The anti-spam detector counts message bursts and repeated messages. Each detection increases the player's score, capped at 10; reaching `moderation.antispam.auto-mute-score` applies an automatic mute. Detection windows, thresholds, score increments, and mute duration are configurable in `config.yml`. Set `moderation.report.webhook.enabled` to `true` and provide an HTTPS URL to forward reports. Webhook URLs are secrets and should not be shared.

## Join and leave messages

Configure these formats under `join-leave` in `config.yml`: `join`, `leave`, `first-join`, `private-join`, and `first-join-private`. Public messages replace Minecraft's default join/quit messages; the two private messages are sent only to the connecting player. A blank value disables that individual message. Formats support `&` color codes and the `{player}`, `{prefix}`, and `{suffix}` placeholders; prefix and suffix are read from LuckPerms when available. `/chatcore reload` reloads the messages.

## Permissions

| Permission | Default | Description |
| --- | --- | --- |
| `chatcore.admin` | Operators | Reload the plugin and view analytics |
| `chatcore.moderate` | Operators | Mute and unmute players |
| `chatcore.report` | Everyone | Submit reports |
| `chatcore.report.receive` | Operators | Receive report notifications |
| `chatcore.cooldown.bypass` | Operators | Bypass the chat cooldown |
| `chatcore.chat.color` | Nobody | Use Minecraft color codes, hex colors, MiniMessage, and gradients in chat |
| `chatcore.moderation.bypass` | Operators | Bypass moderation checks and mutes |

## Versioning

The current version is `1.2.2`. Versions follow semantic versioning: patch for fixes, minor for backward-compatible features, and major for incompatible changes.
