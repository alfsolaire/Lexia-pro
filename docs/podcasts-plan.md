# Podcasts dans Alf TV Pro — plan (version 1.9)

Demande de Frédéric : « mettre des podcasts dans l'application Fire TV », avec « un lecteur de podcast et un
sélecteur de podcasts ». La 1.8.7 en revue chez Amazon n'est pas modifiée.

## Principe
Les podcasts sont des flux RSS publiés librement par leurs auteurs : l'appli reste un lecteur, sans contenu fourni.
Aucune clé d'API, aucun compte, aucun serveur à nous.

## 1. Sélecteur (nouvelle tuile « Podcasts » sur l'accueil)
Écran en deux colonnes, comme les autres listes :
- **Mes abonnements** (enregistrés sur l'appareil, par compte n'est pas nécessaire : liste commune) ;
- **Tendances** du pays de la télé : classement public Apple Podcasts
  (`rss.applemarketingtools.com/api/v2/{pays}/podcasts/top/50/podcasts.json`) ;
- **Catégories** (Actualités, Humour, Société, Économie, Histoire, Faits divers, Sport, Santé, Éducation,
  Technologie, Enfants, Arts) : classement Apple par catégorie, avec repli sur la recherche si indisponible ;
- **Rechercher** : API publique de recherche Apple (`itunes.apple.com/search?media=podcast`) ;
- **Ajouter un flux RSS** à la main (saisie à la télécommande ou via le QR code du téléphone : étape ultérieure).
Les résultats Apple donnent l'adresse du flux RSS ; tout le reste est lu directement dans le flux.

## 2. Fiche d'un podcast
Pochette, titre, auteur, description, bouton **S'abonner / Se désabonner**, liste des épisodes (le plus récent en
haut) : titre, date, durée, barre d'avancement, ✓ pour les épisodes écoutés.

## 3. Lecteur (le lecteur existant, adapté)
- Audio (pochette du podcast en grand à l'écran) et vidéo si l'épisode en a ;
- ◀ / ▶ et ⏪ / ⏩ : recul / avance de **30 s** ;
- ▲ / ▼ : **vitesse** 0,75× · 1× · 1,25× · 1,5× · 2× ;
- **reprise** là où on s'était arrêté (mécanisme déjà utilisé pour les films) ;
- épisode **marqué écouté** à 95 % ou à la fin, épisode suivant enchaîné.

## 4. Technique
- Lecture du RSS avec l'analyseur XML d'Android (`XmlPullParser`) : `channel` (titre, auteur, image
  `itunes:image`), `item` (titre, `enclosure` url/type, `pubDate`, `itunes:duration`, description).
- Stockage local : abonnements (JSON dans les préférences), épisodes écoutés, positions de reprise.
- Messages clairs en cas d'échec (flux introuvable, pas un flux RSS, serveur injoignable), comme pour l'IPTV.
- 8 langues ; fiche Amazon (`docs/amazon-listing.md`) complétée.
- Même clé de signature ; la version Amazon et la version perso reçoivent la fonction.

## Hors périmètre de la 1.9
Téléchargement d'épisodes pour écoute hors ligne, notifications de nouveaux épisodes, synchronisation entre télés.
