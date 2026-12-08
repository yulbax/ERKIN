# Yük dengeleyici (tüm grup)

Bir grupta veya abonelikte birden çok sunucu varsa hepsini birden çalıştırabilirsiniz: grubun sayfasını açın ve en üstteki Tüm grup’u seçin. ERKIN grubun sunucularını dakikada bir denetler ve trafiği yalnızca yanıt verenlerden geçirir; ana ekrandaki kartın altında kaçının yanıt verdiği görünür. Yanıt vermeyi bırakan sunucu, ana sunucu değiştirilmeden ve yeniden bağlanılmadan atlanır.

Trafiğin sunucular arasında nasıl paylaşılacağı Ayarlar → Ağ → Yük dengeleyici (tüm grup) bölümünden seçilir:

- **Siteye göre** (varsayılan) — her site hep aynı sunucudan, farklı siteler farklı sunuculardan geçer. Site tek bir IP görür, bu yüzden oturumlar, captcha’lar ve bot korumaları bozulmaz. Neredeyse her durum için uygundur.
- **Sırayla dönüşümlü** — her yeni bağlantı bir sonraki sunucuya gider. Yük en dengeli biçimde dağılır, ancak aynı site tek bir sayfa içinde bile farklı IP’ler görür. Bankalar, Google, yayın servisleri ve bot korumalı hizmetler yeniden giriş isteyebilir veya captcha gösterebilir.
- **En hızlı** — tüm trafik son denetimde gecikmesi en düşük olan sunucudan geçer. ERKIN, mevcut sunucu yanıt vermeyi bıraktığında ya da başka biri 50 ms’den fazla daha hızlı olduğunda diğer sunucuya geçer.
- **Liste sırasıyla** — tüm trafik grubun listesinde yanıt veren ilk sunucudan geçer, diğerleri yedekte bekler. Bir ana sunucu ve yedekleriniz olduğunda kullanışlıdır: sıra, Elle sıralamada sürükleyerek belirlenir.

Mod, VPN bağlıyken de değiştirilebilir: bağlantı kendiliğinden yeniden kurulur.

Kendi sunucusu seçilmiş uygulamalar ve kurallar grup üzerinden değil, o sunucu üzerinden gider.
