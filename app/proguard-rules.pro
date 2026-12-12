# Règles R8 d'Alf TV Pro.

# Code de l'application : conservé tel quel (classes appelées depuis le manifeste,
# objets de traduction, etc.). Les bibliothèques, elles, sont réduites.
-keep class com.lexia.player.** { *; }

# Amazon Appstore SDK (achats intégrés) : utilise la réflexion et un récepteur
# déclaré dans le manifeste.
-keep class com.amazon.** { *; }
-dontwarn com.amazon.**

-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable

# Dépendances optionnelles référencées par OkHttp et des annotations de compilation.
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.jetbrains.annotations.**
