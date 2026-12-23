# TudyAuction

Paper 26.4.1 için asenkron SQLite depolamalı, hızlı alış/satış, Shulker önizleme ve satın alma geçmişi destekli modern ihale pazarı eklentisi.

## Öne Çıkan Özellikler

- 54 slotluk sayfalama, sıralama (En Yeni / En Ucuz / En Pahalı) ve arama destekli ihale menüsü
- Paper Dialog API ile güvenli satın alma ve satış onay pencereleri (ESC ile güvenli iptal)
- İçi dolu Shulker kutularına sağ tıklayarak 27 slotluk salt-okunur önizleme
- Tıklanabilir sohbet ilan duyuruları ve satın alma geçmişi kaydı
- TudySettings ile Hızlı Alış (Quick Buy), Hızlı Satış (Quick Sell) ve duyuru bildirimi entegrasyonu
- Yetki bazlı ilan limiti (`tudyauction.limit.<sayı>`) ve asenkron SQLite veri tabanı

## Komutlar

| Komut | Türkçe Alias | Açıklama |
| :--- | :--- | :--- |
| `/ah` | `/ihale, /auction` | İhale pazarını açar |
| `/ah sat <fiyat>` | `/ihale sat <fiyat>` | Elindeki eşyayı belirtilen fiyata (10k, 1m vb.) satışa koyar |
| `/ah <arama>` | `/ihale <arama>` | Eşya adı veya satıcı adına göre ilan arar |
| `/tudyauction reload` | `—` | Yapılandırma ve mesaj dosyalarını yeniler |

## Yetkiler (Permissions)

| Yetki | Varsayılan | Açıklama |
| :--- | :---: | :--- |
| `tudyauction.admin` | `op` | Eklenti yapılandırmasını yenileme yetkisi |
| `tudyauction.limit.<sayı>` | `—` | Oyuncunun açabileceği maksimum ilan sayısını belirler |
| `tudyauction.limit.unlimited` | `op` | Sınırsız ihale ilanı hakkı verir |

## Kurulum

### Gereksinimler
- Paper 26.4.1+ & Java 25
- Vault (ekonomi işlemleri için)

### Adımlar
1. En güncel `TudyAuction-1.0.jar` dosyasını [Releases](https://github.com/TudyProjects/TudyAuction/releases/latest) sayfasından indirin.
2. İndirdiğiniz `.jar` dosyasını sunucunuzun `plugins/` klasörüne atın.
3. Sunucuyu başlatın; `plugins/TudyAuction/` altında yapılandırma ve veri dosyaları otomatik oluşturulur.
4. `config.yml` üzerinden ayarları ve isteğe bağlı `auto-update: true` otomatik güncelleme seçeneğini düzenleyin.

---
**Geliştirici:** `tudy314` · **Seri:** [TudyProjects](https://github.com/TudyProjects)
