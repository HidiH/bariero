# Changelog

## 1.4.7

- When a network blocks your DNS server, as some hotels and companies do, you can use the one from the
  network with one tap. Only for this connection, and only until your server answers again. Your
  blocklists stay in effect, but the requests are unencrypted and the app says so
- Tells you when a network wants you to sign in first
- Uses your DNS server from the very first request after a start
- Tries IPv4 and IPv6 when the network names DNS servers of both kinds

## 1.4.6 (first public release)

Bariero is a rewrite of Blokada 5 with a new interface, tunnel and filter core.

- Default blocklists HaGeZi Pro, HaGeZi Threat Intelligence and AdGuard DNS filter
- Activity list with one-tap block and allow, the list that blocks an address and the app that asked for it
- Own rules with subdomains, `*.` allows, and a tidy-up for rules that change nothing
- Own blocklists from any web address (hosts, domain lists, Adblock syntax)
- 20 DNS servers from 14 providers, DNS over HTTPS, home network names via the router
- Pause, quick settings tile, app shortcuts, control by other apps
- Backup and restore to a file
- Turns the filter back on by itself if Android stopped the app, within seconds after a crash
- Says so when Android blocks all traffic outside the VPN, or when the DNS server does not answer
- Checks for autostart, always-on VPN, battery optimization, background restriction and app hibernation
- Saves power: fewer wakeups and writes while the screen is off
- English and German
