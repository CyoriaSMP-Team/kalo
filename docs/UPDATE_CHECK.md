# Update notifications

Kalo tells you when a newer release exists. It never downloads or installs anything.

## What it does

- At startup, then every `interval-hours` (default 12), from a background thread, it reads GitHub's public release list for
  `CyoriaSMP-Team/kalo` and compares each release tag with the running version.
- A newer release is announced once per version in the console, with a link to its release notes.
- Players with the `kalo.update` permission (operators by default) get the same message when they join,
  with a clickable link, and straight away if they are already online when the update is found.

## What it sends

One HTTPS `GET` to `api.github.com` with the User-Agent `Kalo-UpdateCheck`. Nothing about your server,
players, content or version is in the request; GitHub sees your server's IP address as it would for any
request. If the network is blocked it says so once and keeps retrying quietly.

## Settings (`plugins/Kalo/config.yml`)

```yaml
update-check:
  enabled: true        # false switches it off entirely
  channel: auto        # auto | stable | all
  interval-hours: 12   # at least 1
  notify-players: true # tell kalo.update holders when they join
```

| Channel | Offers |
|---|---|
| `auto` | pre-releases if you run a pre-release build, otherwise stable only |
| `stable` | stable releases only |
| `all` | stable and pre-releases |

A pre-release build is always offered the stable release of the same number (`0.2.5-prealpha.2` sees `0.2.5`).
Draft releases and tags that are not versions are ignored.
