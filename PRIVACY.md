# Privacy

Bariero has no account, no ads and no analytics, and the project runs no server.

## What leaves the device

- **DNS requests that are not blocked** go to the DNS server you chose in the settings (by default
  Cloudflare, encrypted). Names from your home network go to the DNS server of the network you are in,
  usually your router. The DNS provider can see which addresses you look up; that is how DNS works.
  Pick a provider you trust.
- **If that server does not answer**, Bariero offers to use the DNS server of the network you are in. It
  never does so without your tap. Until you leave that network or your server answers again, these
  requests are unencrypted: whoever runs the network can see which addresses you look up and decides
  which answers you get. Now and then one request also goes to your chosen server to see whether it is
  back.
- **Blocklists** are downloaded directly from their authors (for example GitHub, oisd.nl,
  adguardteam.github.io). These servers see your IP address and the app version in the User-Agent.
  To find them, and your own `https://` DNS server if you entered one, Bariero asks the DNS server of the
  network you are in, like any other app.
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
