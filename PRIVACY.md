# Privacy

Bariero has no account, no ads and no analytics, and the project runs no server.

## What leaves the device

- **DNS requests that are not blocked** go to the DNS server you chose in the settings (by default
  Cloudflare, encrypted). Names from your home network go to your router. The DNS provider can see
  which addresses you look up; that is how DNS works. Pick a provider you trust.
- **Blocklists** are downloaded directly from their authors (for example GitHub, oisd.nl,
  adguardteam.github.io). These servers see your IP address and the app version in the User-Agent.
- **Links** you open in the app (websites of list authors, dontkillmyapp.com) open in your browser.

Nothing else is sent anywhere. Blocked requests never leave the device.

## What stays on the device

The activity list and statistics (which addresses were requested, how often, and by which app),
your own rules and your settings. You can delete the statistics at any time under *Settings*.

## Backups

Bariero takes no part in Android's cloud backup, so nothing from the app ends up in your Google
account. (Android also stops an app to back it up, which would turn the filter off.) On Android 12 and
later, a direct transfer to a new device can include your own rules and settings, never the statistics.
A backup file you create yourself contains your rules and settings in plain text; keep it private.

## Logs

The log you can share from the settings contains no addresses you looked up, no app names and no
network names. Error messages in it may name your DNS server or a blocklist.
