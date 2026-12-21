# Guide d'utilisation et de compilation — IRA TUNNEL

## 1. Présentation
**IRA TUNNEL** (`com.iratunnel.app`) est un client VPN Android indépendant basé sur **Kotlin**, **Jetpack Compose**, **Android VpnService** et le moteur natif **sing-box / libbox** (licence GPL-3.0).
- Aucun VPS propriétaire, aucun compte et aucun code d'activation ne sont nécessaires.
- Vous importez vos propres configurations VPN (provenant de vos fournisseurs ou serveurs personnels).

## 2. Protocoles et formats pris en charge
- **Protocoles réseau** : `VLESS` (TLS, Reality, XTLS Vision, WebSocket, gRPC, HTTPUpgrade), `VMess`, `Trojan`, `Shadowsocks`, `Hysteria2`, `TUIC`, ainsi que les configurations JSON complètes `sing-box`.
- **Méthodes d'importation** :
  1. Lien URI direct (`vless://`, `vmess://`, `trojan://`, `ss://`, `hysteria2://`, `tuic://`).
  2. Presse-papiers (importation multi-lignes en une seule fois).
  3. Fichier local (`.json`, `.txt`) et extensions personnalisées documentées : `.BASS`, `.VIVA`, `.PROPUL`, `.IRA VIP`, `.IRA VIP ++`, `.PINHOU`, `.OK`, `.BOSS`.
  4. Scanner QR code intégré via la caméra.

### Format interne des extensions personnalisées
Un fichier `.BASS`, `.VIVA`, `.PROPUL`, `.IRA VIP`, `.IRA VIP ++`, `.PINHOU`, `.OK` ou `.BOSS` doit contenir :
- Soit une enveloppe JSON `IRATUNNEL-V1` (en clair ou encodée en Base64) :
  ```json
  {
    "format": "IRATUNNEL-V1",
    "extensionTag": "IRA VIP ++",
    "version": 1,
    "name": "Mon Serveur",
    "payload": "vless://..."
  }
  ```
- Soit directement une ou plusieurs URI VPN valides, ou un fichier JSON `sing-box` valide.
Les fichiers vides ou ne contenant pas de configuration VPN réelle sont systématiquement rejetés.

## 3. Obtenir `libbox.aar` et compiler l'APK installable
Comme **SagerNet/sing-box** distribue le moteur natif Android via compilation Go + Android NDK (et non sur Maven Central), deux solutions simples sont fournies :

### Option A — Compilation automatique dans le cloud (recommandée pour débutants)
1. Créez un dépôt privé ou public sur GitHub et envoyez-y le contenu du dossier `android-project/`.
2. Ouvrez l'onglet **Actions** sur GitHub et lancez le workflow **Build IRA TUNNEL APK**.
3. GitHub compile automatiquement `libbox.aar` (pour `arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`) depuis `SagerNet/sing-box v1.14.8`, exécute les tests unitaires Kotlin et produit l'APK prêt à installer dans les artefacts (`IRA-TUNNEL-APK`).

### Option B — Compilation locale avec Android Studio
1. Installez **Go 1.24+**, **Android Studio**, et **Android NDK r28** (via SDK Manager).
2. Définissez `ANDROID_NDK_HOME` puis exécutez :
   ```bash
   ./scripts/build-libbox.sh
   ```
   Cela génère `app/libs/libbox.aar`.
3. Ouvrez le dossier `android-project/` dans **Android Studio** et cliquez sur **Build > Build Bundle(s) / APK(s) > Build APK(s)**.

## 4. Utilisation sur téléphone Android
1. Ouvrez **IRA TUNNEL**, allez dans l'onglet **Serveurs** et importez au moins une configuration valide.
2. Appuyez sur **Tester** pour mesurer la latence TCP réelle vers le serveur, puis **Sélectionner**.
3. Revenez sur **Accueil** et appuyez sur le grand bouton circulaire **CONNECTER**.
4. Acceptez l'autorisation système VPN Android lors de la première connexion.
5. L'application passe à l'état **CONNECTÉ** uniquement lorsque `libbox` et le descripteur TUN Android sont réellement actifs.
