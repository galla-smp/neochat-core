# ChatCore

A configurable chat and tab-list plugin for Paper 26.x, starting with 26.1 (including 26.2, 26.3, and later 26.x releases). LuckPerms is optional; when it is installed, its contextual prefix and suffix are used in chat and in the tab list.

## Features

- Per-player chat cooldown with a configurable bypass permission.
- Configurable chat format using LuckPerms `{prefix}` and `{suffix}` metadata.
- Configurable tab-list name, header, and footer.
- English messages by default, with French messages included.
- `/chatcore reload` reloads the configuration and messages.

## Build

Requires JDK 25. The Gradle Wrapper downloads and uses the project's Gradle version automatically; no separate Gradle installation is needed.

```shell
# Windows PowerShell
.\gradlew.bat build

# macOS / Linux
./gradlew build
```

The plugin JAR is created in `build/libs/`.

The project compiles against a stable Paper 26.1 API build and declares `26.1` as its minimum API version. This allows later 26.x releases to load it without tying server compatibility to a specific 26.1 patch release.

## Configuration

After the first server start, edit `plugins/ChatCore/config.yml`. Set `language` to `en` or `fr`; the corresponding `messages_en.yml` or `messages_fr.yml` file can be edited to customize messages. Use `&` color codes in configuration strings.

The chat format supports `{prefix}`, `{player}`, `{suffix}`, and `{message}`. The tab name and header/footer support `{prefix}`, `{player}`, and `{suffix}`. Prefixes and suffixes come from LuckPerms when available, otherwise `chat.fallback-prefix` and `chat.fallback-suffix` are used.

Permission nodes:

| Permission | Default | Description |
| --- | --- | --- |
| `chatcore.admin` | Operators | Reload ChatCore |
| `chatcore.cooldown.bypass` | Operators | Bypass the chat cooldown |

## Versioning

The default tab-list header and footer show `play.galla-smp.fun` and `discord.galla-smp.fun`, with the player's LuckPerms prefix and suffix beside their name. These values can be customized in `config.yml`.

The current version is `1.0.4`. Versions follow semantic versioning: patch for fixes, minor for backward-compatible features, and major for incompatible changes.
