# Alf TV Pro sur Google Play (Android TV / Google TV)

Fichier à envoyer : `AlfTVPro-play.aab` de la release « latest » (CI). Identifiant : `com.alftv.pro`.

## Ce que fait l'appli (variante `play`)

- Essai gratuit compté par l'appli (durée réglée dans la console, 30 jours au départ), puis écran de l'offre (comme sur Amazon) ; codes cadeaux acceptés.
- Google Play Billing 8 : abonnement `com.alftv.pro.yearly` et produit intégré `com.alftv.pro.unlock`,
  achats acquittés automatiquement, « Restaurer mes achats ».
- Pas d'auto-mise à jour par APK ; cible API 35 ; manifeste TV (`leanback`/`touchscreen` non requis,
  bannière, `LEANBACK_LAUNCHER`).

## À faire dans la Play Console (rien n'est encore créé)

1. Compte développeur Google Play (25 $ une fois, vérification d'identité) et profil de paiement (marchand).
2. Créer l'appli « Alf TV Pro IPTV », catégorie Divertissement, gratuite avec achats intégrés.
3. Signature : Play App Signing ; la clé de la CI (secrets `KEYSTORE_*`) devient la clé d'importation.
4. Produits :
   - Abonnement `com.alftv.pro.yearly`, forfait de base annuel renouvelable, 4,99 € (sans essai Google :
     l'essai est dans l'appli) ;
   - Produit intégré `com.alftv.pro.unlock`, 19,99 €.
5. Fiche : description (reprendre `docs/amazon-listing.md`), icône 512 × 512, **bannière TV 1280 × 720**
   (`store-assets/firetv-banner-1280x720.png`), captures TV 1920 × 1080, règles de confidentialité
   (`docs/privacy-policy.md`), classification du contenu, public cible, sécurité des données.
6. Android TV : cocher « Android TV » dans *Configuration avancée → Formats* ; l'examen TV de Google est
   séparé (navigation à la télécommande, bannière, pas de dépendance au tactile).
7. Test interne → ajouter des **testeurs de licence** (Paramètres → Test des licences) pour acheter sans débit,
   puis test fermé (pour un compte personnel récent : 12 testeurs pendant 14 jours avant la production).
