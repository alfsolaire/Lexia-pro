# Alf TV Pro IPTV : lecteur IPTV pour Fire TV

Application Android TV / Fire TV (Kotlin, Jetpack Compose, Media3 ExoPlayer) dans l'esprit de *IPTV Smarters*.

> **Important :** Alf TV Pro IPTV est **uniquement un lecteur**. Elle ne contient et ne fournit aucune chaîne, aucun film ni aucune série.
> L'utilisateur saisit les identifiants de l'abonnement fourni par son propre fournisseur, qui doit disposer des droits de diffusion.

## Fonctionnalités

- **Connexion Xtream Codes** (serveur, utilisateur, mot de passe) ou **playlist M3U / M3U8**.
- **TV en direct** : catégories, liste des chaînes avec logos, recherche, favoris. Recherche (1.13.3) : le clavier ne s'ouvre qu'en appuyant sur OK ; elle trouve les chaînes **et** les catégories, sans tenir compte des accents.
- **Films** (VOD) : grille d'affiches par catégorie.
- **Séries** : saisons et épisodes, enchaînement automatique de l'épisode suivant.
- **Lecteur** : MPEG-TS, HLS, MP4, MKV… avec changement de chaîne par ▲/▼ ou CH+/CH−.
- **Favoris** : touche **☰ (Menu)** de la télécommande sur une chaîne ou une affiche.
- **Guide des programmes (EPG)** : émission en cours (avec avancement) et suivante, dans la liste des chaînes et à chaque changement de chaîne (comptes Xtream).
- **Reprise de lecture** : films et épisodes reprennent là où ils ont été arrêtés (barre d'avancement sur les affiches).
- **Dernières chaînes regardées** / **Récemment vus** : catégorie dédiée en haut de la liste.
- **Plusieurs comptes** : bouton *Comptes* sur l'accueil ; favoris et historique propres à chaque compte.
- **Classement des catégories** : tri A → Z ou ordre du serveur, et ☰ sur une catégorie pour l'épingler en haut.
- **Connexion par QR code** : l'écran de connexion affiche un QR code ; le téléphone (même Wi-Fi) ouvre une page servie par la Fire TV et y envoie l'abonnement.
- **Films et séries** : ◀ / ⏪ recule de 10 s, ▶ / ⏩ avance de 10 s.
- **Sous-titres après un petit retour en arrière** (1.17.3) : reculer de 10 à 30 s dans un film ou un épisode affiche les sous-titres du flux dans la langue écoutée pendant 3 minutes, puis revient à l'état d'avant ; réglable dans ⚙ Réglages, rien ne change si des sous-titres sont déjà affichés.
- **Tous mes comptes** (1.19.2, option « comptes ») : à partir de deux abonnements, chaînes, films et séries réunis ; si un compte refuse au démarrage, l'autre prend le relais ; dans la mosaïque, chaque image prend le compte le moins occupé. Favoris repris une fois, choix 18+ de chaque compte respectés. Mêmes règles que l'appli iPhone (`data/Reunion.kt` ↔ `Reunion.swift`).
- **2 ou 4 images à l'écran** (1.19.0, gratuit, jamais verrouillé) : bouton 🔲 de l'accueil ; le son suit l'image sélectionnée, OK pour le plein écran, OK long ou ☰ pour changer de chaîne. Depuis la 1.19.2, aucun avertissement à l'avance : seule une image réellement refusée l'explique.
- **Choix des sous-titres** (1.19.0) : bouton 💬 du lecteur (ou touche sous-titres de la télécommande), seulement quand la vidéo en propose ; le choix l'emporte sur l'affichage automatique et la langue est gardée d'un épisode à l'autre.
- **Guide TV plus rapide** (1.19.0) : fichier lu sans l'analyseur XML d'Android, et dernier guide gardé 24 h sur l'appareil (ni adresse ni identifiant dedans), montré tout de suite puis renouvelé derrière s'il a plus de 3 h. « Actualiser les listes » l'efface.
- **Envoyer à un proche** (1.17.3) : dans ⚙ Réglages, QR code vers la page de l'appli (versions Amazon et Google Play).
- **Pause du direct** (touche ⏯) : la chaîne est enregistrée sur l'appareil pendant la pause (jusqu'à 2 Go) puis relue en différé ; ⏩ ou ▲/▼ pour revenir au direct.
- **Retour en arrière du direct** (1.20) : ◀ ou ⏪ recule de 10 s, ▶ avance, ⏩ revient au direct. Les dernières minutes de la chaîne sont gardées sur l'appareil (jusqu'à 1,5 Go, 700 Mo toujours laissés libres), sans deuxième connexion ; en HLS, selon ce que la chaîne garde. Réglages → « Retour en arrière du direct » pour l'arrêter.
- **8 langues** : français, anglais, espagnol, italien, allemand, portugais, polonais et arabe (affichage de droite à gauche), selon la langue de la Fire TV. Textes centralisés dans `app/src/main/java/com/lexia/player/i18n/`.
- **Mises à jour automatiques** (version Downloader uniquement) : l'appli lit `version.json` dans la release « latest » et propose « Mettre à jour » ; Android demande une confirmation. Nécessite une clé de signature fixe (secrets GitHub).
- **Podcasts** (1.9) : tendances et catégories de l'annuaire public Apple Podcasts, recherche, ajout d'un flux RSS, abonnements ; lecteur avec reprise, ±30 s, vitesse (▲/▼), épisodes écoutés marqués. Plan : `docs/podcasts-plan.md`.
- **Codes cadeaux** (1.10) : « 🎁 J'ai un code » sur l'écran de l'offre et sur l'accueil ; 1 mois, 3 mois, 1 an ou à vie, renouvelables ou non (voir plus bas).
- **Codes courts** (1.11) : `ALF-7K3Q-9XMP`, 8 caractères à taper à la télécommande, vérifiés en ligne et gérés dans la console Loyer Malin ; l'accès reste valable hors ligne jusqu'à sa fin.
- **Gratuit / Premium** (1.12) : chaînes, films, séries, recherche, guide et connexion par QR code toujours gratuits, 3 favoris ; pause du direct, plusieurs comptes, favoris illimités, catégories épinglées, podcasts, reprise et derniers vus en Premium. Partage et jours offerts lus sur `https://gestion.loyermalin.fr/api/alftv/reglages`.
- **Guide pour les liens M3U** (1.12) : fichier XMLTV annoncé par la playlist (`url-tvg`), compressé ou non.
- **Charlie** (1.13) : la patte sur l'accueil, et Charlie qui passe dans les menus de temps en temps, jamais pendant une vidéo ; ⏯ attrape l'os avant lui. Pattes gagnées près du titre, et OK sur la patte explique le jeu ; pause dans ⚙ Réglages (1.13.1), avec le format du direct.
- **Code 18+** (1.12.1, gratuit ; depuis la 1.19.1, rien n'est masqué tant qu'aucun code n'est créé, et le code peut être retiré) : contenus pour adultes masqués partout (nom, catégorie ou indication du fournisseur) tant que le code à 4 chiffres n'est pas saisi ; de nouveau masqués à la sortie ; choix catégorie par catégorie ; attente après 5 erreurs.
- **Chaîne en panne** (1.12.1) : la raison est affichée (lecteur et aperçu) : disparue, accès refusé, pas une vidéo, format illisible, cryptée, ne démarre pas.
- **Guide TV** (1.12, Premium) : grille de toutes les chaînes sur trois heures, filtre par pays puis par catégorie ; pays déduit de `tvg-country`, du nom de la catégorie ou de la chaîne, ou de l'identifiant du guide.
- **Fiche des films** (1.12) : année, durée, genre, note, résumé et acteurs du film sélectionné (comptes Xtream).
- **Échec d'achat expliqué** (1.10) : annulé, offre pas encore publiée, achats indisponibles sur l'appareil, pas de réseau…
- **Version Google Play** (1.10) : variante `play` (Android TV / Google TV) avec Google Play Billing.
- Infos du compte : date d'expiration, nombre de connexions.
- Format du direct au choix (MPEG-TS ou HLS) si un serveur pose problème.
- Interface entièrement pilotable à la télécommande.

## Récupérer l'APK

Chaque push déclenche le workflow GitHub Actions **Build APK**, qui publie l'APK dans la release « latest » :

https://github.com/alfsolaire/Lexia-pro/releases/latest/download/LexiaPlayer.apk

Ce lien peut être saisi directement dans l'appli **Downloader** de la Fire TV.

Deux versions sont compilées :

| Fichier | Identifiant | Usage |
|---|---|---|
| `LexiaPlayer.apk` | `com.lexia.player` | Installation directe (Downloader), sans achat |
| `AlfTVPro-amazon.apk` | `com.alftv.pro` | Amazon Appstore : gratuit sans limite de temps, Premium offert au départ (durée et options réglées dans la console), puis abonnement annuel (4,99 €) ou accès à vie (19,99 €) |
| `AlfTVPro-play.aab` | `com.alftv.pro` | Google Play (Android TV / Google TV) : mêmes offres, Google Play Billing ; à envoyer sur la Play Console |
| `AlfTVPro-play.apk` | `com.alftv.pro` | La version Play en APK, pour un essai par ADB (achats inactifs hors Play Store) |

Publication sur l'Appstore : voir [docs/amazon-listing.md](docs/amazon-listing.md) et
[docs/privacy-policy.md](docs/privacy-policy.md). Visuels dans `store-assets/`.

Signature définitive (facultative) : ajouter dans *Settings → Secrets and variables → Actions*
les secrets `KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` et `SIGNING_KEY_PASSWORD`.

Compilation locale (Android Studio ou SDK Android installé) :

```bash
./gradlew assembleRelease
# APK : app/build/outputs/apk/release/app-release.apk
```

## Codes cadeaux (1.10)

Un code cadeau débloque les versions **amazon** et **play** sans achat (bouton **🎁 J'ai un code** sur l'écran de
l'offre et sur l'accueil pendant l'essai ; l'accueil affiche ensuite « Code cadeau : actif jusqu'au … »).

- Codes signés **Ed25519** (BouncyCastle), vérifiés hors ligne : seule la clé publique est dans l'appli
  (`billing/GiftCodes.kt`). Saisie à la télécommande (tirets, espaces et minuscules acceptés) ou depuis le
  téléphone : QR code affiché à côté du champ, page servie par la box sur le Wi-Fi, on y colle le code.
- Types : `M` 1 mois, `T` 3 mois, `A` 1 an, `V` à vie. Un code **non renouvelable** compte sa durée à partir de
  l'activation ; un code **renouvelable** repart seul de période en période.
- Arrêt : l'appli lit au plus une fois par jour `codes-arretes.json` dans la release
  [`codes`](https://github.com/alfsolaire/Lexia-pro/releases/tag/codes). Un code renouvelable qui y figure
  s'arrête à la fin de sa période en cours (un code « à vie » tout de suite). Sans réseau, le code reste valable.
- Générateur sur le Mac (Node) :
  ```bash
  node outils/code-cadeau.mjs --type A --renouvelable --note "Julie"   # imprime le code
  node outils/code-cadeau.mjs --type T --note "cadeau 3 mois"          # 3 mois, une seule fois
  node outils/code-cadeau.mjs --liste                                    # codes émis
  node outils/code-cadeau.mjs --arreter ABCDE                            # arrête un code (identifiant)
  ```
  Clé privée : `~/.alftv/cle-codes.pem` (droits 600), **jamais dans le dépôt** (le script vérifie) ;
  registre des codes : `~/.alftv/codes.json`. Perdre la clé = ne plus pouvoir créer de codes (nouvelle clé = nouvelle version de l'appli).

### Codes courts (1.11)

`ALF-7K3Q-9XMP` : 8 caractères sans 0/O, 1/I/L (le préfixe `ALF-` est déjà affiché dans le champ ; tirets,
espaces et minuscules acceptés). Créés, suivis et arrêtés dans la **console de gestion Loyer Malin**.

- L'appli envoie `{"code","appareil"}` à `POST https://gestion.loyermalin.fr/api/alftv/code` (identifiant
  d'appareil aléatoire, créé une fois). Le serveur répond par un jeton `charge.signature` (Ed25519) ; l'appli
  vérifie la signature et l'appareil, puis garde le jeton (`billing/ShortCodes.kt`).
- Revérification une fois par jour, en silence : nouvelle fin pour un code renouvelable ; « arrete », « expire »
  ou « inconnu » avec le bon code HTTP (410/410/404) arrêtent l'accès cadeau. Sans réseau ou serveur en panne,
  rien ne change : l'accès reste valable jusqu'à sa fin (à vie : toujours).
- Messages clairs : code inconnu, arrêté, expiré, trop d'appareils, trop d'essais, pas d'Internet, serveur en panne.
- Clé publique du serveur (`GET /api/alftv/cle`) : constante `SERVER_PUBLIC_KEY` de `ShortCodes.kt`, jamais lue
  au démarrage. Tant qu'elle est vide, aucun code court n'est accepté.
- Les codes longs restent valables (saisie et QR code). Un achat et l'essai gratuit ne sont jamais touchés.

## Google Play (1.10)

Variante `play` : identifiant `com.alftv.pro`, cible API 35, Android 6 minimum (Google Play Billing 8),
essai gratuit dans l'appli (durée réglée dans la console), abonnement `com.alftv.pro.yearly` (forfait de base annuel) et produit intégré
`com.alftv.pro.unlock` (à vie), achats acquittés, « Restaurer mes achats ». Pas de mise à jour par APK (Play s'en charge).
Manifeste TV : `leanback` et `touchscreen` non requis, bannière 320 × 180, `LEANBACK_LAUNCHER`.

## Installer sur Fire TV

1. Fire TV → *Paramètres* → *Ma Fire TV* → *Options pour les développeurs* :
   activez **Débogage ADB** et **Applications de sources inconnues** (pour l'appli Downloader).
2. Au choix :
   - **Downloader** (Appstore) : saisissez l'URL de l'APK ;
   - **ADB** depuis un ordinateur du même réseau :
     ```bash
     adb connect <IP-de-la-Fire-TV>:5555
     adb install -r app-release.apk
     ```
3. **Alf TV Pro IPTV** apparaît dans *Vos applications et chaînes*.

## Structure

```
app/src/main/java/com/lexia/player/
├── MainActivity.kt          navigation entre écrans
├── data/                    API Xtream, lecteur M3U, préférences, modèles
├── ui/                      écrans Compose (connexion, accueil, navigation, séries)
└── player/PlayerActivity.kt lecture vidéo (Media3 ExoPlayer)
```
