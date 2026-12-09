# Kara Controller

**Eski bir Android tablet veya telefonu CarPlay tarzı bir Spotify kumandasına dönüştürün.**

Kara Controller, Spotify'da çalanı gösterir. Müzik telefonunuzda, bilgisayarınızda, hoparlörde veya
arabada çalıyor olabilir; Kara Controller ona büyük, koyu ve bir bakışta okunan bir ekrandan kumanda eder.
Kara Controller'ın çalıştığı cihazdan ses çıkmaz; o bir kumanda ve "şimdi çalıyor" ekranıdır. Uygulama
2019 model, 1 GB RAM'li, Android 6 bir tablet için yapıldı; bu yüzden eski cihazlarda da hızlı çalışır.

[English README](README.md)

<!-- Ekran görüntüleri: docs/ klasörüne ekleyip buraya bağlayın, ör. ![Çalıyor](docs/now-playing.png) -->

## Özellikler

- **Çalıyor:** büyük kapak ve arkada ekranı dolduran bulanık kopyası (şarkı değişince ikisi de yumuşakça geçer), ilerleme çubuğu, oynat/duraklat, önceki/sonraki, karıştır, tekrarla ve ses.
  Cihazın ses tuşları Spotify'ın sesini ayarlar. Beğenme ve kapak üzerinde kaydırma hareketleri de var.
- **Ekran modu:** tam ekran kapak ve arkada albüm renklerinde yavaşça hareket eden bir arka plan.
  Ekran sadece şarjdayken açık kalır.
- **Boşta ekranı:** bir süre müzik çalmazsa yavaşça hareket eden bir arka plan üzerinde büyük saat ve tarih,
  en fazla iki şehrin hava durumu ([Open-Meteo](https://open-meteo.com), hesap veya anahtar gerekmez; şehirleri
  Ayarlar → Hava durumu'ndan seçin) ve duraklatılan şarkı ile oynat düğmesi. Müzik başlayınca kendiliğinden
  kaybolur, dokununca kapanır. Ayarlar → Boşta ekranı'ndan kapatılabilir; ne zaman açılacağı (müzik yokken
  15 sn–5 dk, duraklatınca 1–10 dk veya hiç), şarjdayken ekranın ne kadar açık kalacağı (sürekli, 2 sa, 1 sa, 30 dk
  veya hiç), arka plan (hareketli renkler veya bulanık kapak) ve gece karartma (22:00–07:00) seçilebilir.
- **Soluk ekran düzeltme** (Ayarlar): her şeyi soluk ve beyazımsı gösteren ucuz TN ekranlar için daha fazla kontrast ve renk.
- **Ara:** şarkı, sanatçı, albüm ve çalma listesi; sanatçı ve albüm sayfaları. Yazmadan önce son aramalar ve
  son çalınanların kapakları görünür (dokununca çalar).
- **Kitaplık:** çalma listeleriniz, Beğenilen Şarkılar ve Son Çalınanlar.
- **Sözler:** [LRCLIB](https://lrclib.net)'den (ücretsiz, açık söz veritabanı) zamanlı sözler.
  Bir satıra dokununca şarkı o ana atlar.
- **Sıradaki** ve **Cihazlar:** sırayı görün, çalmayı başka bir Spotify cihazına aktarın.
- **Uyku zamanlayıcısı:** 15–90 dakika sonra Spotify'ı duraklatır.
- Yatayda dock solda, dikeyde altta. Vurgu rengi albüm kapağına uyar.
- Türkçe ve İngilizce arayüz; cihazın diline göre seçilir.

## Gereksinimler

- Android **5.0 veya üstü** (Android 6'da denendi).
- **Spotify Premium:** Spotify sadece Premium hesapların uzaktan kontrol edilmesine izin veriyor.
- Size ait ücretsiz bir **Spotify geliştirici uygulaması** (iki dakika sürer, aşağıda anlatılıyor).
  Kara Controller'da ortak bir Client ID yok; herkes kendi Client ID'sini kullanır. Böylece kullanıcı sınırı
  olmaz ve paylaşılması gereken bir gizli anahtar da olmaz.

## 1. Spotify uygulamanızı oluşturun

1. <https://developer.spotify.com/dashboard> adresine gidin ve Spotify hesabınızla giriş yapın.
2. **Create app**'e tıklayıp şunları doldurun:
   - **App name / description:** herhangi bir şey, ör. "Kara Controller'ım".
   - **Redirect URI:** `http://127.0.0.1:8890/callback` yazın (birebir aynısı), sonra **Add**'e tıklayın.
   - **Which API/SDKs are you planning to use?** sorusunda **Web API**'yi işaretleyin.
3. Koşulları kabul edip **Save**'e tıklayın.
4. Uygulamanın **Settings** sayfasından **Client ID**'yi (32 karakter) kopyalayın.
   **Client secret gerekmez.** Kara Controller PKCE kullanır ve onu asla istemez.

Uygulama *development mode*'da kalabilir, sorun değil; kendi hesabınız her zaman kullanabilir. Başka biri
*sizin* uygulamanızla giriş yapacaksa, onun Spotify e-postasını **User Management**'a ekleyin. Development mode
yalnızca birkaç kullanıcıya izin veriyor; herkesin kendi uygulamasını oluşturması daha kolay.

## 2. Kurulum

[Releases](../../releases) sayfasından `KaraController.apk` dosyasını indirin ve cihazda açın.
Android sorarsa bilinmeyen kaynaklardan yüklemeye izin verin. Ya da kendiniz derleyin (aşağıda) ve
`adb install -r KaraController.apk` ile yükleyin.

## 3. Giriş

Kara Controller'ı açın, Client ID'nizi girin ve giriş yollarından birini seçin:

| Yol | Ne zaman kullanılır |
|---|---|
| **Bu cihazda giriş yap** | Cihazın tarayıcısında Spotify girişi açılır, bitince uygulamaya kendiliğinden dönülür. Tarayıcısı güncel olan çoğu cihazda çalışır. |
| **Telefon veya bilgisayardan giriş yap** | Tarayıcısı Spotify girişini açamayan eski cihazlar için. Uygulama tek kullanımlık kod içeren bir adres gösterir, ör. `http://192.168.1.20:8890/K7QM2P`. Bu adresi **aynı Wi-Fi'daki** bir telefon veya bilgisayarda açın. O sayfada Client ID'yi girebilir (tablette yazmanıza gerek kalmaz), Spotify'ın kendi sayfasında giriş yapabilir ve son adresi geri yapıştırabilirsiniz. Onaydan sonra Spotify sekmesinin 127.0.0.1 için *"Bu siteye ulaşılamıyor"* demesi normaldir; yapıştıracağınız tek kullanımlık kod o adresin içindedir. Tarayıcı sayfayı "Güvenli değil" diye işaretler, çünkü ev ağındaki cihazlar https kullanamaz; sayfa şifrenizi asla istemez. |
| **USB (adb), kopyala-yapıştır yok** | Cihazı bilgisayara bağlayın ve `adb forward tcp:8890 tcp:8890` komutunu çalıştırın. Cihazda *Telefon veya bilgisayardan giriş yap*'a dokunun, sonra cihazda gösterilen adresi IP yerine `127.0.0.1` ile **bilgisayarda** açın (ör. `http://127.0.0.1:8890/K7QM2P`). Giriş kendiliğinden tamamlanır. Bitince `adb forward --remove tcp:8890` komutunu çalıştırın. |

Giriş yaptıktan sonra herhangi bir Spotify cihazında bir şey çalmaya başlayın ya da **Cihazlar**'dan birini
seçin. Ayarlar'da (dock'taki dişli) **Çıkış yap** var; çıkış yapınca Client ID'yi de değiştirebilirsiniz.

## Gizlilik

- Spotify erişim anahtarlarınız sadece cihazda, uygulamanın özel depolamasında tutulur.
- Uygulama yalnızca şu adreslerle konuşur:
  - Spotify: `accounts.spotify.com`, `api.spotify.com` ve kapak resimleri için Spotify'ın görsel sunucuları.
  - LRCLIB: `lrclib.net`. Sözleri bulmak için şarkı ve sanatçı adı gönderilir.
  - Open-Meteo (sadece hava durumu için şehir seçerseniz): `api.open-meteo.com` (şehrin koordinatları) ve
    `geocoding-api.open-meteo.com` (aradığınız şehir adı).
- Analiz, reklam veya başka bir sunucu yok.
- Giriş sırasında 8890 portunda küçük bir yerel web sunucusu çalışır:
  - Normalde sadece `127.0.0.1`'de, yani yalnızca cihazın kendisinden erişilebilir.
  - *Telefon veya bilgisayardan giriş yap* seçilirse en fazla 10 dakika boyunca Wi-Fi adresinde de dinler.
    Bu durumda:
    - Yardımcı sayfa sadece cihazda gösterilen rastgele, tek kullanımlık kodla açılır; ağdaki diğer cihazlar
      hiçbir şey göremez. 20 hatalı istekten sonra sunucu kendini kapatır.
    - Sayfa Spotify şifrenizi asla istemez (şifreyi yalnızca `accounts.spotify.com`'da girersiniz),
      internetten hiçbir şey yüklemez ve sıkı güvenlik başlıklarıyla gönderilir (CSP, çerçeve yok, referrer yok).
    - Giriş başarılı olunca hemen kapanır ve cihaz hangi hesapla giriş yapıldığını gösterir.
- Giriş kodu, cihazdan hiç çıkmayan bir gizli değer (PKCE doğrulayıcısı) olmadan işe yaramaz.
  Kara Controller'ın Client secret'a hiç ihtiyacı yoktur ve onu asla istemez.
- Telefon/bilgisayar seçeneğini yalnızca güvendiğiniz bir ağda (ev Wi-Fi'ınız) kullanın, ortak Wi-Fi'da değil.

## Kaynaktan derleme

Gradle yok; tek bir betik Android derleme araçlarını doğrudan çağırır.

Gerekenler:
- JDK 17
- Android SDK'da `build-tools;34.0.0` ve `platforms;android-23` paketleri
- bash kabuğu (Windows'ta Git Bash)

```bash
sdkmanager "build-tools;34.0.0" "platforms;android-23"
bash build.sh                 # → KaraController.apk
adb install -r KaraController.apk
```

**SDK'nın bulunması:** `build.sh` SDK'yı `ANDROID_SDK` veya `ANDROID_HOME` değişkeninden, yoksa varsayılan
konumdan bulur.

**İmzalama:**
- Varsayılan olarak `debug.keystore` ile imzalar; bu anahtarı ilk çalıştırmada kendisi oluşturur.
- Kendi anahtarınızla imzalamak için: `KEYSTORE=benim.keystore KS_PASS=… KS_ALIAS=… bash build.sh`.
- Anahtar dosyaları git'e eklenmez, kendi anahtarınızı güvenli bir yerde saklayın. Güncellemeler aynı
  anahtarla imzalanmak zorunda; anahtar değişirse cihaz güncellemeyi kurmaz.

## Lisans

[MIT](LICENSE).

Kara Controller'ın Spotify ile bir bağlantısı yoktur; Spotify tarafından onaylanmamış veya
desteklenmemiştir. Spotify, Spotify AB'nin ticari markasıdır. Sözler [LRCLIB](https://lrclib.net)
tarafından sağlanır.
