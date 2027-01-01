package com.lexia.player.i18n

import java.util.Locale

/**
 * Textes de l'application. La langue suit celle de la Fire TV (français par défaut).
 * Chaque langue implémente toute l'interface : une traduction manquante empêche la compilation.
 */
interface Strings {
    val htmlLang: String

    // Général
    val appSubtitle: String
    val loading: String
    val errorTitle: String
    val retry: String
    val errUnknownHost: String
    val errTimeout: String
    val errBadResponse: String
    val errInvalidAddress: String
    fun errHttp(code: Int): String
    val errEmptyResponse: String
    val errInvalidServer: String
    val errBadCredentials: String
    val errEmptyPlaylist: String
    val m3uPlaylist: String
    fun m3uEntries(count: Int): String
    val noCategory: String
    val untitled: String
    val noName: String
    val episodeDefault: String

    // Connexion
    val fillAllFields: String
    val qrDescription: String
    val quickLogin: String
    val qrInstructions: String
    val qrVpn: String
    val qrUnavailable: String
    val playerOnly: String
    val m3uLink: String
    val fieldAccountName: String
    val fieldServer: String
    val fieldUsername: String
    val fieldPassword: String
    val fieldM3uUrl: String
    val connecting: String
    val connect: String

    // Accueil
    fun accountLabel(name: String): String
    fun trialDaysLeft(days: Int): String
    fun yearlyButton(price: String): String
    fun lifetimeButton(price: String): String
    val liveTv: String
    val movies: String
    val series: String
    fun liveFormat(label: String): String
    val refreshLists: String
    val accounts: String
    fun expiresOn(date: String): String
    fun connections(active: String, max: String): String

    // Navigation
    fun loadingTitle(title: String): String
    val recentChannels: String
    val recentlyWatched: String
    val all: String
    val favorites: String
    fun touchHint(preview: Boolean): String
    val touchMosaic: String
    val touchRetry: String
    fun itemsHint(count: Int): String
    val noFavorites: String
    val nothingRecent: String
    val noContent: String
    val search: String
    val sortAlpha: String
    val sortServer: String
    val pinHint: String
    val guideListed: String
    val guideNone: String
    val guideOkPreview: String
    val guideOkFull: String
    val copyAddress: String
    val addressCopied: String
    val addressScan: String
    val addressPrivate: String
    val planHint: String
    val planRemind: String
    val planTune: String
    val planCancel: String
    val planWatchNow: String
    val planMine: String
    val planNone: String
    val planOpenOnly: String
    val planNow: String
    val planKeys: String
    fun planSoon(time: String): String
    fun planTuneAt(time: String): String
    val organize: String
    val listOptions: String
    val streamInfo: String
    val infoPicture: String
    val infoFps: String
    val infoVideo: String
    val infoAudio: String
    val infoStereo: String
    val infoRate: String
    val infoBuffer: String
    val infoLost: String
    val infoSource: String
    val infoClose: String
    val myLists: String
    val myListsEmpty: String
    val organizeOrderHint: String
    val organizeMoving: String
    val allLists: String
    val organizePickHint: String
    val organizeDone: String
    val previewHint: String
    val guideXtreamOnly: String
    val loadingGuide: String
    val noGuide: String
    val now: String
    val next: String
    val preview: String

    // Séries
    val loadingSeries: String
    fun season(number: Int, count: Int): String
    val noEpisodes: String
    fun episode(number: Int, title: String): String

    // Comptes
    val allAccounts: String
    val allAccountsHelp: String
    fun otherAccount(name: String): String
    fun accountSilent(names: String): String
    val accountsIntro: String
    val currentAccount: String
    val confirmDelete: String
    val delete: String
    val addAccount: String

    // Offres
    fun trialEnded(days: Int): String
    val chooseOffer: String
    val parentalTitle: String
    val parentalIntro: String
    val parentalEnter: String
    val parentalNew: String
    val parentalRepeat: String
    val parentalMismatch: String
    val parentalWrong: String
    val parentalForgot: String
    val parentalShown: String
    val parentalContinue: String
    val parentalHideNow: String
    val parentalChange: String
    val parentalRemove: String
    val parentalCategories: String
    fun parentalWait(time: String): String
    val charlieHint: String
    val charlieBall: String
    val charlieLost: String
    val charlieBallGone: String
    val settingsTitle: String
    val settingsClose: String
    fun rewindSubtitles(on: Boolean): String
    val rewindSubtitlesShown: String
    val rewindLive: String
    fun rewindLiveSetting(on: Boolean): String
    val rewindUnavailable: String
    val rewindStart: String
    val shareApp: String
    val shareScan: String
    fun charlieWalks(on: Boolean): String
    val charlieRule: String
    val charlieTitle: String
    val charliePoints: String
    fun charlieScore(n: Int): String
    fun charlieWon(n: Int): String
    val mosaic: String
    val mosaicIntro: String
    fun mosaicImages(n: Int): String
    val mosaicHint: String
    val mosaicPick: String
    val mosaicChoose: String
    val mosaicClear: String
    val mosaicLimit: String
    val mosaicLimitAction: String
    val mosaicDevice: String
    val mosaicDeviceAction: String
    val mosaicRetry: String
    val subtitles: String
    val subtitlesOff: String
    val subtitlesForced: String
    val subtitlesSdh: String
    val premiumTitle: String
    val tvGuide: String
    val otherCountries: String
    val goPremium: String
    val freeVersion: String
    val continueFree: String
    fun premiumOnly(feature: String): String
    fun favoritesLimit(max: Int): String

    /** Nom d'une option payante ([com.lexia.player.billing.Feature.id]). */
    fun featureName(id: String): String
    val yearly: String
    fun perYear(price: String): String
    val yearlyDetail: String
    val lifetimeBest: String
    val lifetimeDetail: String
    val restorePurchases: String
    val checkingPurchases: String
    val purchaseRestored: String
    val purchaseCheckFailed: String
    val thanksUnlocked: String
    val alreadyPurchased: String
    val purchaseFailed: String
    fun noPurchaseFound(store: String): String
    fun iapUnavailable(store: String): String
    fun purchaseOpenFailed(store: String): String
    fun purchasePending(store: String): String
    fun storeUnavailable(store: String): String
    fun purchaseCancelled(store: String): String
    fun purchaseProductUnavailable(store: String): String
    fun purchaseNetwork(store: String): String
    fun purchaseStoreError(store: String, code: Int): String
    val giftHaveCode: String
    val giftTitle: String
    val giftPrompt: String
    val giftField: String
    val giftValidate: String
    val giftCancel: String
    val giftContinue: String
    val giftChecking: String
    val giftPhoneHint: String
    fun giftWrongLength(count: Int, expected: Int): String
    fun giftBadChar(char: Char): String
    val giftTypo: String
    val giftForged: String
    val giftStopped: String
    fun giftExpired(date: String): String
    fun giftOfferedUntil(date: String): String
    val giftOfferedLifetime: String
    val giftRenews: String
    fun giftStatus(date: String): String
    val giftStatusLifetime: String
    val giftUnknown: String
    val giftExpiredShort: String
    val giftTooManyDevices: String
    val giftTooManyTries: String
    val giftNoInternet: String
    val giftServerDown: String
    val giftBadResponse: String
    fun giftBadCharShort(char: Char): String
    val phoneGiftIntro: String
    val phoneGiftSentDetail: String

    // Problèmes de source IPTV
    val sourceProblem: String
    fun problemExpired(date: String?): String
    val actionExpired: String
    val problemDenied: String
    val actionDenied: String
    val problemDisabled: String
    val actionDisabled: String
    val problemUnreachable: String
    val actionUnreachable: String
    val problemHostNotFound: String
    val actionHostNotFound: String
    val problemNotFound: String
    val actionNotFound: String
    val problemTooMany: String
    val actionTooMany: String
    val problemNotPlaylist: String
    val actionNotPlaylist: String
    val problemEmpty: String
    val actionEmpty: String
    val problemCertificate: String
    val actionCertificate: String
    val problemServerError: String
    val actionServerError: String
    val problemGone: String
    val actionGone: String
    val problemBlocked: String
    val actionBlocked: String
    val problemNotVideo: String
    val actionNotVideo: String
    val problemFormat: String
    val actionFormat: String
    val problemProtected: String
    val actionProtected: String
    val problemSlow: String
    val actionSlow: String
    val problemChannel: String
    val actionChannel: String
    val epgUnavailable: String
    fun technicalCode(code: String): String
    val editSource: String
    val playerRetryHint: String

    // Mises à jour automatiques
    fun updateAvailable(version: String): String
    val updateNow: String
    fun versionLabel(version: String): String

    // Podcasts
    val podcasts: String
    val myPodcasts: String
    val podcastTrending: String
    /** Noms des catégories, dans l'ordre de PodcastDirectory.categoryIds. */
    val podcastCategories: List<String>
    val podcastSearch: String
    val addRssFeed: String
    val rssUrl: String
    val addButton: String
    val subscribe: String
    val unsubscribe: String
    val noSubscriptions: String
    val noPodcastResults: String
    fun podcastEpisodes(count: Int): String
    val listenedMark: String
    fun podcastSpeed(label: String): String
    val loadingPodcasts: String
    fun updateDownloading(percent: Int): String
    val updateFailed: String
    val updateAllowInstall: String

    // Lecteur
    val reconnecting: String
    fun playbackError(code: String): String
    val timeshiftEnded: String
    fun nowOverlay(title: String, range: String): String
    fun nextOverlay(title: String, range: String): String
    fun resumeAt(time: String): String
    val backToLive: String
    val paused: String
    fun timeshiftDelay(time: String): String
    val resumed: String

    // Page web du téléphone
    val phoneIntro: String
    val phoneNamePlaceholder: String
    val phoneSend: String
    val phoneSent: String
    val phoneSentDetail: String
    val phoneExpired: String
    val phoneRescan: String
    val phoneMissing: String
    val phoneMissingDetail: String
    val phoneInvalid: String
}

/** Langue courante (celle de l'appareil). */
val S: Strings
    get() = when (Locale.getDefault().language) {
        "en" -> En
        "es" -> Es
        "it" -> It
        "de" -> De
        "pt" -> Pt
        "ar" -> Ar
        "pl" -> Pl
        else -> Fr
    }
