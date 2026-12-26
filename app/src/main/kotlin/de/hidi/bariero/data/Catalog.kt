/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.data

import androidx.annotation.StringRes
import de.hidi.bariero.R
import de.hidi.bariero.core.Settings

enum class Category(@param:StringRes val title: Int) {
    RECOMMENDED(R.string.category_recommended),
    GENERAL(R.string.category_general),
    SECURITY(R.string.category_security),
    CONTENT(R.string.category_content),
    SPECIAL(R.string.category_special),
    DORMANT(R.string.category_dormant),
}

data class BlocklistSource(
    val id: String,
    val name: String,
    val category: Category,
    @param:StringRes val description: Int,
    val url: String,
    val homepage: String,
)

/**
 * Die angebotenen Listen, am 15.12.2026 alle einzeln abgerufen. Jede kommt direkt vom Anbieter:
 * die Spiegel des Originals standen zum Teil seit 2023 still.
 */
object Catalog {

    private const val HAGEZI = "https://github.com/hagezi/dns-blocklists"
    private const val HAGEZI_RAW = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock"
    private const val BLACK = "https://github.com/StevenBlack/hosts"
    private const val BLACK_RAW = "https://raw.githubusercontent.com/StevenBlack/hosts/master"
    private const val GOODBYE = "https://github.com/jerryn70/GoodbyeAds"
    private const val GOODBYE_RAW = "https://raw.githubusercontent.com/jerryn70/GoodbyeAds/master"
    private const val DAN = "https://www.github.developerdan.com/hosts/"
    private const val PROJECT = "https://github.com/blocklistproject/Lists"
    private const val PROJECT_RAW = "https://blocklistproject.github.io/Lists"
    private const val CPBL = "https://github.com/bongochong/CombinedPrivacyBlockLists"
    private const val CPBL_RAW = "https://raw.githubusercontent.com/bongochong/CombinedPrivacyBlockLists/master"

    val sources = listOf(
        BlocklistSource("oisd.small", "OISD Small", Category.GENERAL, R.string.list_oisd_small, "https://small.oisd.nl", "https://oisd.nl"),
        BlocklistSource("oisd.big", "OISD Big", Category.GENERAL, R.string.list_oisd_big, "https://big.oisd.nl", "https://oisd.nl"),
        BlocklistSource("hagezi.light", "HaGeZi Light", Category.GENERAL, R.string.list_hagezi_light, "$HAGEZI_RAW/light.txt", HAGEZI),
        BlocklistSource("hagezi.pro", "HaGeZi Pro", Category.RECOMMENDED, R.string.list_hagezi_pro, "$HAGEZI_RAW/pro.txt", HAGEZI),
        BlocklistSource("hagezi.tif", "HaGeZi Threat Intelligence", Category.RECOMMENDED, R.string.list_hagezi_tif, "$HAGEZI_RAW/tif.medium.txt", HAGEZI),

        BlocklistSource("hagezi.normal", "HaGeZi Normal", Category.GENERAL, R.string.list_hagezi_normal, "$HAGEZI_RAW/multi.txt", HAGEZI),
        BlocklistSource("hagezi.proplus", "HaGeZi Pro++", Category.GENERAL, R.string.list_hagezi_proplus, "$HAGEZI_RAW/pro.plus.txt", HAGEZI),
        BlocklistSource("adguard", "AdGuard DNS", Category.RECOMMENDED, R.string.list_adguard, "https://adguardteam.github.io/HostlistsRegistry/assets/filter_1.txt", "https://github.com/AdguardTeam/AdGuardSDNSFilter"),
        BlocklistSource("stevenblack", "Steven Black", Category.GENERAL, R.string.list_stevenblack, "$BLACK_RAW/hosts", BLACK),
        BlocklistSource("1hosts.lite", "1Hosts Lite", Category.GENERAL, R.string.list_1hosts_lite, "https://raw.githubusercontent.com/badmojr/1Hosts/master/Lite/adblock.txt", "https://github.com/badmojr/1Hosts"),
        BlocklistSource("1hosts.xtra", "1Hosts Xtra", Category.GENERAL, R.string.list_1hosts_xtra, "https://raw.githubusercontent.com/badmojr/1Hosts/master/Xtra/adblock.txt", "https://github.com/badmojr/1Hosts"),
        BlocklistSource("hblock", "hBlock", Category.GENERAL, R.string.list_hblock, "https://hblock.molinero.dev/hosts_domains.txt", "https://github.com/hectorm/hblock"),
        BlocklistSource("developerdan", "Developer Dan", Category.GENERAL, R.string.list_developerdan, "${DAN}lists/ads-and-tracking-extended.txt", DAN),
        BlocklistSource("cpbl", "Combined Privacy", Category.GENERAL, R.string.list_cpbl, "$CPBL_RAW/newhosts-final.hosts", CPBL),
        BlocklistSource("cpbl.mini", "Combined Privacy Mini", Category.GENERAL, R.string.list_cpbl_mini, "$CPBL_RAW/MiniLists/mini-newhosts.hosts", CPBL),
        BlocklistSource("danpollock", "Dan Pollock", Category.GENERAL, R.string.list_danpollock, "https://someonewhocares.org/hosts/hosts", "https://someonewhocares.org/hosts/"),
        BlocklistSource("adaway", "AdAway", Category.GENERAL, R.string.list_adaway, "https://adaway.org/hosts.txt", "https://adaway.org"),
        BlocklistSource("anudeep", "anudeepND", Category.GENERAL, R.string.list_anudeep, "https://raw.githubusercontent.com/anudeepND/blacklist/master/adservers.txt", "https://github.com/anudeepND/blacklist"),
        BlocklistSource("blocklistproject.ads", "Block List Project: Ads", Category.GENERAL, R.string.list_project_ads, "$PROJECT_RAW/ads.txt", PROJECT),
        BlocklistSource("blocklistproject.tracking", "Block List Project: Tracking", Category.GENERAL, R.string.list_project_tracking, "$PROJECT_RAW/tracking.txt", PROJECT),

        BlocklistSource("phishingarmy", "Phishing Army", Category.SECURITY, R.string.list_phishingarmy, "https://phishing.army/download/phishing_army_blocklist_extended.txt", "https://phishing.army"),
        BlocklistSource("urlhaus", "URLhaus", Category.SECURITY, R.string.list_urlhaus, "https://malware-filter.gitlab.io/malware-filter/urlhaus-filter-hosts.txt", "https://gitlab.com/malware-filter/urlhaus-filter"),
        BlocklistSource("spam404", "Spam404", Category.SECURITY, R.string.list_spam404, "https://raw.githubusercontent.com/Spam404/lists/master/main-blacklist.txt", "https://github.com/Spam404/lists"),
        BlocklistSource("blocklistproject.phishing", "Block List Project: Phishing", Category.SECURITY, R.string.list_project_phishing, "$PROJECT_RAW/phishing.txt", PROJECT),
        BlocklistSource("hagezi.doh", "HaGeZi DoH", Category.SECURITY, R.string.list_hagezi_doh, "$HAGEZI_RAW/doh.txt", HAGEZI),

        BlocklistSource("hagezi.popup", "HaGeZi Pop-Up Ads", Category.CONTENT, R.string.list_hagezi_popup, "$HAGEZI_RAW/popupads.txt", HAGEZI),
        BlocklistSource("hagezi.gambling", "HaGeZi Gambling", Category.CONTENT, R.string.list_hagezi_gambling, "$HAGEZI_RAW/gambling.txt", HAGEZI),
        BlocklistSource("stevenblack.gambling", "Steven Black: Gambling", Category.CONTENT, R.string.list_black_gambling, "$BLACK_RAW/alternates/gambling-only/hosts", BLACK),
        BlocklistSource("stevenblack.porn", "Steven Black: Porn", Category.CONTENT, R.string.list_black_porn, "$BLACK_RAW/alternates/porn-only/hosts", BLACK),
        BlocklistSource("stevenblack.social", "Steven Black: Social", Category.CONTENT, R.string.list_black_social, "$BLACK_RAW/alternates/social-only/hosts", BLACK),
        BlocklistSource("stevenblack.fakenews", "Steven Black: Fake news", Category.CONTENT, R.string.list_black_fakenews, "$BLACK_RAW/alternates/fakenews-only/hosts", BLACK),
        BlocklistSource("developerdan.junk", "Developer Dan: Hate & Junk", Category.CONTENT, R.string.list_dan_junk, "${DAN}lists/hate-and-junk-extended.txt", DAN),

        BlocklistSource("hagezi.samsung", "HaGeZi Samsung", Category.SPECIAL, R.string.list_hagezi_samsung, "$HAGEZI_RAW/native.samsung.txt", HAGEZI),
        BlocklistSource("hagezi.xiaomi", "HaGeZi Xiaomi", Category.SPECIAL, R.string.list_hagezi_xiaomi, "$HAGEZI_RAW/native.xiaomi.txt", HAGEZI),
        BlocklistSource("developerdan.facebook", "Developer Dan: Facebook", Category.SPECIAL, R.string.list_dan_facebook, "${DAN}lists/facebook-extended.txt", DAN),
        BlocklistSource("developerdan.amp", "Developer Dan: AMP", Category.SPECIAL, R.string.list_dan_amp, "${DAN}lists/amp-hosts-extended.txt", DAN),

        BlocklistSource("goodbyeads", "Goodbye Ads", Category.DORMANT, R.string.list_goodbye, "$GOODBYE_RAW/Hosts/GoodbyeAds.txt", GOODBYE),
        BlocklistSource("goodbyeads.samsung", "Goodbye Ads: Samsung", Category.DORMANT, R.string.list_goodbye_samsung, "$GOODBYE_RAW/Extension/GoodbyeAds-Samsung-AdBlock.txt", GOODBYE),
        BlocklistSource("goodbyeads.xiaomi", "Goodbye Ads: Xiaomi", Category.DORMANT, R.string.list_goodbye_xiaomi, "$GOODBYE_RAW/Extension/GoodbyeAds-Xiaomi-Extension.txt", GOODBYE),
        BlocklistSource("goodbyeads.spotify", "Goodbye Ads: Spotify", Category.DORMANT, R.string.list_goodbye_spotify, "$GOODBYE_RAW/Extension/GoodbyeAds-Spotify-AdBlock.txt", GOODBYE),
        BlocklistSource("d3host", "d3Host", Category.DORMANT, R.string.list_d3host, "https://raw.githubusercontent.com/d3ward/toolz/master/src/d3host.txt", "https://github.com/d3ward/toolz"),
    )

    private val byId = sources.associateBy { it.id }

    fun find(id: String) = byId[id]
}

data class DnsServer(
    val id: String,
    val name: String,
    @param:StringRes val description: Int,
    val addresses: List<String>,
    /** Adresse fuer verschluesselte Anfragen (DNS over HTTPS) */
    val https: String? = null,
    /** Antwortet auf unverschluesselte Anfragen */
    val plain: Boolean = true,
    /** Sperrt selbst etwas, das fehlt, wenn ein anderer Server einspringt */
    val filters: Boolean = false,
)

/** Am 15.12.2026 einzeln angefragt, verschluesselt und unverschluesselt. */
object DnsServers {

    val all = listOf(
        DnsServer("cloudflare", "Cloudflare", R.string.dns_fast, listOf("1.1.1.1", "1.0.0.1"), "https://cloudflare-dns.com/dns-query"),
        DnsServer("quad9", "Quad9", R.string.dns_quad9, listOf("9.9.9.9", "149.112.112.112"), "https://dns.quad9.net/dns-query", filters = true),
        DnsServer("dns4eu", "DNS4EU", R.string.dns_dns4eu, listOf("86.54.11.100", "86.54.11.200"), "https://unfiltered.joindns4.eu/dns-query"),
        DnsServer("dns4eu.protective", "DNS4EU Protective", R.string.dns_dns4eu_protective, listOf("86.54.11.1", "86.54.11.201"), "https://protective.joindns4.eu/dns-query", filters = true),
        DnsServer("dnsforge", "dnsforge.de", R.string.dns_dnsforge, listOf("176.9.93.198", "176.9.1.117"), "https://dnsforge.de/dns-query", filters = true),
        DnsServer("digitalcourage", "Digitalcourage", R.string.dns_digitalcourage, listOf("46.182.19.48")),
        DnsServer("digitalegesellschaft", "Digitale Gesellschaft", R.string.dns_digigesell, listOf("185.95.218.42", "185.95.218.43"), "https://dns.digitale-gesellschaft.ch/dns-query", plain = false),
        DnsServer("adguard.unfiltered", "AdGuard", R.string.dns_adguard_plain, listOf("94.140.14.140", "94.140.14.141"), "https://unfiltered.adguard-dns.com/dns-query"),
        DnsServer("adguard", "AdGuard Default", R.string.dns_adguard, listOf("94.140.14.14", "94.140.15.15"), "https://dns.adguard-dns.com/dns-query", filters = true),
        DnsServer("adguard_family", "AdGuard Family", R.string.dns_family, listOf("94.140.14.15", "94.140.15.16"), "https://family.adguard-dns.com/dns-query", filters = true),
        DnsServer("cloudflare.malware", "Cloudflare Security", R.string.dns_security, listOf("1.1.1.2", "1.0.0.2"), "https://security.cloudflare-dns.com/dns-query", filters = true),
        DnsServer("cloudflare.adult", "Cloudflare Family", R.string.dns_family, listOf("1.1.1.3", "1.0.0.3"), "https://family.cloudflare-dns.com/dns-query", filters = true),
        DnsServer("google", "Google", R.string.dns_google, listOf("8.8.8.8", "8.8.4.4"), "https://dns.google/dns-query"),
        DnsServer("controld", "Control D", R.string.dns_controld, listOf("76.76.2.0", "76.76.10.0"), "https://freedns.controld.com/p0"),
        DnsServer("opendns", "OpenDNS", R.string.dns_opendns, listOf("208.67.222.222", "208.67.220.220"), "https://doh.opendns.com/dns-query", filters = true),
        DnsServer("opendns_family", "OpenDNS FamilyShield", R.string.dns_family, listOf("208.67.222.123", "208.67.220.123"), "https://doh.familyshield.opendns.com/dns-query", filters = true),
        DnsServer("fdn", "French Data Network", R.string.dns_fdn, listOf("80.67.169.12", "80.67.169.40"), "https://ns0.fdn.fr/dns-query"),
        DnsServer("uncensored", "UncensoredDNS", R.string.dns_uncensored, listOf("91.239.100.100"), "https://anycast.uncensoreddns.org/dns-query"),
        DnsServer("dismail", "dismail.de", R.string.dns_dismail, listOf("116.203.32.217", "159.69.114.157"), filters = true),
        DnsServer("dnswatch", "DNS.WATCH", R.string.dns_dnswatch, listOf("84.200.69.80", "84.200.70.40")),
    )

    private val byId = all.associateBy { it.id }
    val default = byId.getValue(Settings.DEFAULT_DNS)

    fun find(id: String) = byId[id]

    /** Eigene Server koennen alles Moegliche sperren, ein Pi-hole zum Beispiel */
    fun filters(settings: Settings) = settings.dns == Settings.CUSTOM_DNS || find(settings.dns)?.filters == true
}
