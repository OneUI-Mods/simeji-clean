# Simeji Clean

[日本語](../README.md) | [English](../README.en.md) | [한국어](README.ko.md) | [简体中文](README.zh-CN.md) | [繁體中文](README.zh-TW.md) | [Русский](README.ru.md) | [Português (Brasil)](README.pt-BR.md) | [Bahasa Indonesia](README.id.md) | **Türkçe** | [Español](README.es.md)

Simeji Clean, klavye açıldığında otomatik olarak çıkan kampanya pencerelerini (dönüştürme testi gibi) ve Simeji’nin Google Play Store arama çubuğunda gösterdiği reklam panelini gizleyen bir Xposed modülüdür.

Normal tuşlar, temalar, dönüştürme önerileri ve elle açılan emoji, çıkartma ve kaomoji panelleri normal şekilde çalışmaya devam eder.

Android 12 veya üzeri (`minSdk 31`) · Hedef Android 16 (`targetSdk 36`) · `arm64-v8a`

## Özellikler

- Filtrelemeyi açıp kapatmak için **Tanıtımları gizle** anahtarını kullanın. Ayar Vector tarafından saklanır ve Simeji Clean kapalıyken bile Simeji’ye otomatik olarak uygulanır.
- **Gizli girişlerde ve diğer kullanıcılarda öğrenmeyi duraklat** — Varsayılan olarak açıktır ve reklam filtresinden bağımsızdır. Öğrenmeyi kapatmayı isteyen alanlarda ve Güvenli Klasör ile iş profili dahil 0 numaralı kullanıcı dışındaki profillerde öğrenme, geçmiş kaydı ve bulutta dönüştürme durdurulur. Cihazda dönüştürme kullanılabilir.
- Durum kartı; modülün hazır olduğunu, bir reklamın engellendiğini, kancanın doğrulanmadığını, Simeji sürümünün desteklenmediğini veya çökme korumasının etkin olduğunu simge ve mesajla gösterir.
- **Simeji’yi yeniden yükle** düğmesi yalnızca Simeji’yi yeniden başlatır. Etkin klavye Simeji ise yeniden başlatma sonrası yeniden etkinleşir; başka bir klavye seçiliyse seçim değişmez.
- Tüm ekranlar sistemin açık/koyu modunu izleyen ortak bir Material 3 renk şeması kullanır. Desteklenen cihazlarda uygulama içinde **Material You** açıldığında duvar kağıdına göre dinamik renkler uygulanır; kapalıyken veya desteklenmeyen cihazlarda standart mavi tema kullanılır.
- Tam ekran **Açık kaynak lisansları** ekranı (`LicensesActivity`), uygulamanın MIT License metnini ve paketlenen/referans verilen kütüphanelerin lisanslarını bir araya getirir; ad, lisans veya kimliğe göre arama yapıp metin ve atıf bildirimlerini kopyalayabilirsiniz.

## Desteklenen diller

Hem uygulama arayüzü hem de README **10 dili** destekler:

- Japonca, İngilizce, Korece, Basitleştirilmiş Çince, Geleneksel Çince, Rusça, Portekizce (Brezilya), Endonezce, Türkçe ve İspanyolca

Uygulama varsayılan olarak sistem dilini kullanır. Android 13 veya üzeri sürümlerde işletim sisteminin **Uygulama dilleri** ayarını (`localeConfig`) destekler ve dil ayarlarını doğrudan uygulama içinden açabilirsiniz.

## Gereksinimler

- Android 12 veya üzeri (`minSdk 31`; hedef Android 16 / `targetSdk 36`) çalıştıran 64-bit Arm cihaz (`arm64-v8a`).
- modern libxposed API 102 destekleyen Vector gibi bir çerçeve. Eski API 82 desteklenmez.
- Simeji (`com.adamrocker.android.input.simeji`). Cihaz içi analiz 23.7 (`versionCode 968`) sürümüyle yapılmıştır; [ilk cihaz test notları](testing.md) 23.6.1 (`versionCode 966`) sürümünü kapsar.

Root yetkisi olmayan standart bir cihazda yalnızca APK yüklemek yeterli değildir. Başlangıçta istenen root erişimi (`su`) yalnızca yeniden yükleme düğmesi içindir; reddederseniz ayarlar ve kancalar çalışmaya devam eder.

## Kurulum

1. [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) veya [GitHub Releases](https://github.com/OneUI-Mods/simeji-clean/releases) üzerinden imzalı sürüm APK’sını yükleyin ve **Simeji Clean’i bir kez açın**.
2. Vector’da Simeji Clean’i etkinleştirin ve kapsama **yalnızca Simeji’yi** ekleyin. Play Store, SystemUI, Android Sistemi veya metin girişi alan diğer uygulamaları eklemeye gerek yoktur.
3. Simeji’yi yeniden yükleyin ve Play Store aramasını açın. Cihazı yeniden başlatma veya yazılım yeniden başlatması gerekmez.
4. Simeji Clean’deki durum kartını kontrol edin ve klavyenin üzerinde beyaz reklam panelinin artık görünmediğini doğrulayın.

Kurulumdan veya güncellemeden sonra Simeji Clean’i açtığınızda uygulama, Simeji’de çalışan modülden güncel durumu ister. Durumu kontrol etmek için klavyeyi açmanız gerekmez.

## v0.2.0 sürümünden geçiş

v0.2.1 itibarıyla uygulama kimliği, v0.1.x serisindekiyle aynı şekilde `net.ryuya_dev.simejiclean` olmuştur. Yeni sürüm v0.2.0’dan ayrı bir uygulama olarak yüklendiğinden yeniden yapılandırmanız gerekir:

1. Vector’da v0.2.0 (`dev.ryuya.simejiclean`) sürümünü devre dışı bırakın.
2. Yeni APK’yı yükleyip açın, ardından Vector’da yeni sürümü etkinleştirip kapsamına yalnızca Simeji’yi ekleyin.
3. Simeji’yi yeniden yükleyin ve yeni sürümün çalıştığını doğruladıktan sonra eski sürümü kaldırın.

## Devre dışı bırakma ve kurtarma

İki özelliği de durdurmak için her iki anahtarı kapatın. İsterseniz Vector’da modülü devre dışı bırakıp Simeji’yi yeniden yükleyin. Modül sistem bölümlerini, Simeji APK’sını veya mevcut reklam ayarlarını değiştirmez.

Çökme koruması (`StartupGuard`), kanca başlatma veya çalışma sırasındaki Java/yerel çökmeleri tespit etmek için önceki süreci, zamanlamayı, çıkış nedenini ve önem düzeyini kontrol eder. Kısa sürede arka arkaya 3 uygun çökme gerçekleşirse bir sonraki başlatmada kancalar duraklatılır. Olağan zorla durdurmalar ve desteklenmeyen sürümlerdeki yakalanmış analiz başarısızlıkları sayılmaz. Bu koruma sistem genelindeki tüm önyükleme döngülerini önlemeyi garanti edemez.

Simeji Clean veya Simeji güncellendiğinde çökme koruması otomatik olarak sıfırlanır. Elle devam ettirmek için uygulamada **Çökme korumasını sıfırla** seçeneğine dokunun ve Simeji’yi yeniden yükleyin.

## Uyumluluk, sınırlamalar ve gizlilik

- **Dinamik analiz** — `PopupDiscovery`, Simeji APK’sındaki kanca hedeflerini yerleşim referansları, türler, kod kalıpları ve çağrı ilişkilerinden belirlemek için dexlib2 (`org.smali:dexlib2:2.5.2`) kullanır. Aynı APK için önbelleği yeniden kullanır ve güncelleme sonrası yeniden analiz eder.
- **Uyumluluk** — Koruma, ayarlar yüklendikten ve kancalar kurulduktan sonra başlar. Simeji güncellemesi simge geçmişi veya bulutta dönüştürme gibi isteğe bağlı bir hedefi değiştirirse ilgili işlev normal şekilde devam edebilir.
- **Başlangıç** — Cihaz şifrelemeli (DE) depolama, yeniden başlatma sonrası ilk kilit açılmadan önce (Direct Boot) `ConfigStorage` ayar ve durumunu, `PopupDiscovery` önbelleğini ve `StartupGuard` koruma durumunu erişilebilir tutar.
- **Süreç kapsamı** — Kancalar yalnızca Simeji’nin klavye (IME) ana sürecinde çalışır; IME dışı yardımcı süreçlerden ve ilgisiz paketlerden anında ayrılır.
- **Gizlilik** — Modül Play Store’u paket adına, gizli girişi ise IME bayraklarına ve kullanıcı bilgilerine göre tanır. Metin ve öneriler kaydedilmez. Desteklenen bulut dönüştürme istekleri atlanır. Tüm ağ trafiği filtrelenmez ve ağ izni istenmez.

## Geliştirme ve lisans

**0.2.19** (`versionCode 27`) — Klavye açılana kadar hook durumunun onaylanmamış olarak görünmesine neden olan sorun giderildi.

Yayın APK’sı yalnızca `arm64-v8a` ABI’sini hedefler ve kod ile kaynakları küçültmek için R8 kullanır. Derleme, `localeFilters` ile yalnızca desteklenen 10 dili (`en`, `ja`, `ko`, `b+zh+Hans`, `b+zh+Hant`, `ru`, `pt-rBR`, `in`, `tr`, `es`) tutar ve gereksiz meta verileri dışarıda bırakarak APK boyutunu ve Simeji sürecindeki DEX bellek kullanımını azaltır.

Simeji Clean, [MIT License](../LICENSE) altında yayımlanmıştır. İmzalama anahtarları ve üçüncü taraf APK’lar depoda yer almaz.

[Geliştirme ve analiz](development.md) · [Derleme ortamı](build-environment.md) · [İmzalı sürüm paketleme](releasing.md)

## Geliştirmeye destek olun

Bu projeyi yararlı bulduysanız çalışmalarıma [GitHub Sponsors](https://github.com/sponsors/ryuya0124) üzerinden destek olabilirsiniz.

[![Geliştirmeye destek olun](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
