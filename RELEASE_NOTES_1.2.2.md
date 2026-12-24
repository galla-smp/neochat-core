# ChatCore 1.2.2

## Highlights

- Added ChatCore formatting support to chat:
  - Minecraft legacy codes such as `&a`, `&l`, `&k`, and `&r`
  - Hex colors such as `&#RRGGBB`
  - MiniMessage gradients such as `<gradient:#FF5555:#5555FF>text</gradient>`
  - Compact gradients such as `<#FF5555text#5555FF>`
- Added permission-gated formatting for players' sent chat messages.
- Extended the tab formatter to support the same formatting families used in chat.
- LuckPerms prefixes and suffixes can be formatted through `chat.format`, including gradients.

## Configuration

The chat formatting permission defaults to:

```yaml
chat:
  color-permission: chatcore.chat.color
```

The corresponding plugin permission is `chatcore.chat.color` and defaults to `false`/nobody.

Example chat format with a gradient prefix:

```yaml
chat:
  format: "&7[<gradient:#FF5555:#5555FF>{prefix}</gradient>&7] {player} &8> &f{message}"
```

Example tab gradient:

```yaml
tab:
  name-format: "&7[<gradient:#FF5555:#5555FF>{prefix}{player}{suffix}</gradient>&7]"
  header:
    - "<gradient:#FF5555:#5555FF>play.galla-smp.fun</gradient>"
```

## Upgrade notes

- Existing configurations remain compatible.
- Assign `chatcore.chat.color` only to trusted groups or players that should be allowed to apply formatting to their sent messages.
- Rebuild or replace the plugin JAR, then restart or reload the plugin as appropriate.

## Verification

- The project compiled successfully.
- The automated test suite passed.
- Packaged artifact: `chat-core-1.2.2.jar`
