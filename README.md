# BigBullApp

BigBullApp, CloudStream tabanlı Android uygulamasının BigBullApp repositorisi önceden eklenmiş sürümüdür.

- **Built-in repository:** `https://raw.githubusercontent.com/F0Rextasy/bigbullapp-cs/master/repo.json`
- **Plugins list:** `https://raw.githubusercontent.com/F0Rextasy/bigbullapp-cs/builds/plugins.json`
- **Build:** `./gradlew :app:assembleStableDebug`
- **APK output:** `app/build/outputs/apk/stable/debug/app-stable-debug.apk`
- **Release:** https://github.com/ailantus/BigBullApp/releases/tag/v4.9.8
- **Details:** [BIGBULLAPP.md](BIGBULLAPP.md)

Only use extensions and sources that comply with copyright and applicable law.

## Özellikler

### Kurulum ve açılış
- İlk açılışta kurulum sihirbazı atlanır; uygulama Türkçe ve Türkiye varsayılanlarıyla açılır.
- Birinci açılışta şu eklentiler otomatik kurulur: **FullHDFilmizlesene, FilmModu, Diziyou, DiziPal, Dizilla** (sonrasında Ayarlar > Eklentiler'den kaldırılabilirler; bir kez silinen zorla geri yüklenmez).
- Hızlı soğuk açılış: tek hesaplı hızlı yol ve debuggable olmayan derleme sayesinde TV box'larda saniyeler içinde açılır.
- Uygulama içi güncelleme kanalı: açılışta GitHub Releases kontrol edilir. Sürüm asset'i uygulama sürümüyle aynı adlandırılır (örn. `4.9.8.apk`); yeni sürüm yayınlandığında açılışta güncelleme penceresi çıkar.

### Ana ekran
- Üstte tam ekran hero (afiş) alanı; afişin altında **Filmi Oynat** düğmesi.
- Sol üstte **sabit** menü: ⚙️ düğmesi Ana sayfa / Ara / Kütüphane / İndirilenler / Ayarlar ve Bağlı cihazlar'ı içeren menüyü açar; sayfa kaydırılsa da üstte kalır.
- Sol üstte **kaynak (sağlayıcı) seçimi** de sabittir: site adına dokununca site listesi açılır, uzun basınca sitenin kendi ayarları açılır (varsa).
- Alt sekmeler yerine tüm yönlendirme sol üst menüden yapılır.
- Sağlayıcı değişimi anında yansır; eski sağlayıcının geç gelen yüklemesi yeni seçimi ezemez.

### Sonuç sayfası
- **Filmi Oynat** ve **TV'ye Gönder** düğmeleri yan yana durur.
- Filmi Oynat'a basınca film hemen başlamaz; önce seçenekler çıkar: **Bu cihazda oynat / TV'de oynat**.
- Dizi sayfalarında da devam düğmesinin yanında TV'ye Gönder bulunur.

### Aynı ağdaki cihazlar (telefon ↔ Android TV Box)
- İki cihaz aynı ağda birbirini bulup bağlanır: sol üst menü → **Bağlı cihazlar → Cihazı Bul → Bağlan** (ya da IP yazarak).
- Bağlantı bir arka plan servisiyle kalıcıdır; uygulama kapalıyken bile diğer cihaz bağlanabilir.
- **Kütüphane senkronu:** yer imleri, izlemeye devam edilenler, kaldığın konumlar ve **kurulu eklentiler** iki cihaz arasında senkronize olur; karşıda eksik eklenti otomatik kurulur.
- **TV'ye Gönder:** Telefonda bir başlığı seçip TV'ye gönderirsin; başlık box'ta açılır.
- **Uzaktan kumanda:** Gönderimden sonra (veya Bağlı cihazlar ekranından) başlat/duraklat, önceki/sonraki bölüm ve **tam genişlikte zaman çubuğu** (kaydırarak konum atlama, canlı konum göstergesi) karşı cihazı kontrol eder.
- Ana ekranda sağ alttaki 📺 kumanda simgesi, alttaki kumanda çubuğunu açıp kapatır (sabit değildir).

---


---

# CloudStream

**⚠️ Warning: By default, this app doesn't provide any video sources; you have to install extensions to add functionality to the app.**
<p align="left"><a href="https://github.com/recloudstream/cloudstream/releases/download/pre-release/app-prerelease-release.apk"><img src=".github/images/download-cloudstream-pre.png" alt="Download Cloudstream Pre-Release" width=430/></a></p>

[![Discord](https://invidget.switchblade.xyz/5Hus6fM)](https://discord.gg/5Hus6fM)


## Table of Contents: 
+ [About Us:](#about_us)
+ [Installation Steps:](#install_rules)
+ [Contributing:](#contributing)
+ [Issues:](#issues)
  + [Bugs Reports:](#bug_report)
  + [Enhancement:](#enhancment)
+ [Extension Development:](#extensions)
+ [Language Support:](#languages)
+ [Further Sources](#contact_and_sources)


<a id="about_us"></a>

## About us: 

**CloudStream is a media center that prioritizes and emphasizes complete freedom and flexibility for users and developers.** 

CloudStream is an extension-based multimedia player with tracking support. There are extensions to view videos from: 

+ [Librevox (audio-books)](https://librivox.org/) 
+ [Youtube](https://www.youtube.com/)
+ [Twitch](https://www.twitch.tv/)
+ [iptv-org (A collection of publicly available IPTV (Internet Protocol television) channels from all over the world.)](https://github.com/iptv-org/iptv) 
+ [nginx](https://nginx.org/)
+ And more... 


**Please don't create illegal extensions or use any that host any copyrighted media.** For more details about our stance on the DMCA and EUCD, you can read about it on our organization: [reCloudStream](https://github.com/recloudstream)

#### Important Copyright Note: 

Our documentation is unmaintained and open to contributions; therefore, apps and sources, extensions in recommended sources, and recommended apps are not officially moderated or endorsed by CloudStream; if you or another copyright owner identify an extension that breaches your copyright, please let us know. 


#### Features:
+ **AdFree**, No ads whatsoever
+ No tracking/analytics
+ Bookmarks
+ Phone and TV support
+ Chromecast
+ Extension system for personal customization


<a id="install_rules"></a>

## Installation: 

Our documentation provides the steps to install and configure CloudStream for your streaming needs.

[Getting Started With CloudStream:](https://recloudstream.github.io/csdocs/)

<a id="contributing"></a>

## Contributing:
We **happily** accept any contributions to our project. To find out where you can start contributing towards the project, please look [at our issues tab](/cloudstream/issues)



<a id="issues"></a> 
 
### Issues: 
While we **actively** accept issues and pull requests, we do require you fill out an [template](https://github.com/recloudstream/cloudstream/issues/new/choose) for issues. These include the following:

<a id="bug_report"></a>

- [Bug Report Template: ](https://github.com/recloudstream/cloudstream/issues/new?assignees=&labels=bug&projects=&template=application-bug.yml)
  - For bug reports, we want as much info as possible, including your downloaded version of CloudeStream, device and updated version (if possible, current API),
    expected behavior of the program, and the actual behavior that the program did, most importantly we require clear, reproducible steps of the bug. If your bug can't be       reproduced, it is unlikely we'll work on your issue.
    
<a id="enhancment"></a>
  
- [Feature Request Template: ](https://github.com/recloudstream/cloudstream/issues/new?assignees=&labels=enhancement&projects=&template=feature-request.yml)
  - Before adding a feature request, please check to see if a feature request already has been requested.  


### Extensions:
 
**Further details on creating extensions for CloudStream are found in our documentation.**

[Guide: For Extension Developers](https://recloudstream.github.io/csdocs/devs/gettingstarted/) 

<a id="contact_and_sources"></a>

## Further Sources: 

As well as providing clear install steps, our [website](https://dweb.link/ipns/cloudstream.on.fleek.co/) includes a wide variety of other tools, such as: 
- [Troubleshooting](https://recloudstream.github.io/csdocs/troubleshooting/)
- [Further CloudStream Repositories](https://recloudstream.github.io/csdocs/repositories/) 
- Set-Up for other devices, such as:
  - [Android TV](https://recloudstream.github.io/csdocs/other-devices/tv/)
  - [Windows](https://recloudstream.github.io/csdocs/other-devices/windows/)
  - [Linux](https://recloudstream.github.io/csdocs/other-devices/linux/)
- And more...

<a id="languages"> </a>  

### Supported languages:

Even if you can't contribute to the code or documentation, we always look for those who can contribute to translation and language support. Your contribution is exceptionally appreciated; you can check our translation from the figure below. 

<a href="https://hosted.weblate.org/engage/cloudstream/">
  <img src="https://hosted.weblate.org/widgets/cloudstream/-/app/multi-auto.svg" alt="Translation status" />
</a>
