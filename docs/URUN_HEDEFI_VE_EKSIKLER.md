# Jira’dan gerçek kod değişikliğine

## Ürün hedefi

Jira’da bir geliştirme görevi açıldığında AgentControl görevin başlığını, açıklamasını ve varsa kabul kriterlerini okur. Jira projesine bağlı Git deposunu bulur ve şirketin önceden yapılandırdığı geliştirici ajanına görevi verir. Ajan kodu değiştirir, testleri çalıştırır ve değişikliği incelemeye sunar. AgentControl, depo politikasına göre yerel commit oluşturur, değişikliği uzak bir dala gönderir veya PR açar. İnsan müdahalesi, politikanın gerektirdiği onay ve istisna durumlarında devreye girer.

Şirket, geliştirme, QA, kod incelemesi ve güvenlik incelemesi için farklı ajanlar seçebilir. Örneğin geliştirme için Anthropic Claude, kod incelemesi için Google Gemini, QA için bir OpenAI modeli ve başka bir rol için DeepSeek ya da şirket içi bir ajan kullanılabilir. Ajan seçimi, Jira projesi, depo ve rol için tanımlanan kurallardan gelir. Varsayılan akışta her Jira görevi için elle ajan seçmek gerekmez.

## Bugünkü durum

| Alan | Mevcut davranış |
| --- | --- |
| Jira ve depo | İmzalı webhook, `ai-ready` etiketi, proje-depo eşlemesi ve otomatik atama var. V45, teslimatta gelen Jira açıklamasını görev kaydına taşıyor. Gerçek kod geliştirme akışı bu kaydı henüz kullanmıyor. |
| Agents ekranı | Developer, QA, Code review ve Security rolleri var. Ekrandaki sağlayıcı `MOCK`. |
| Yürütme | Sabit örnek değişiklik ve fixture kontrolleri çalışıyor. Ayrı bir yerel model akışı yalnızca README özeti önerebiliyor. |
| Git ve yayın | Mock akış yerel commit ve onaylı PR simülasyonu üretiyor. README akışında gerçek GitHub taslak PR ve Jira yorum kodu var. Canlı servislerle uçtan uca doğrulama yapılmadı. |

## Eksik parçalar

1. **Görev içeriği ve hedef depo.** Jira açıklamasını ve kabul kriterlerini yetkili Jira bağlantısından alıp görev sürümüne bağla. Mevcut proje-depo eşlemesini kullan. Yürütmenin hangi depoda, dalda ve başlangıç commit’inde çalışacağını kaydet.
2. **Şirketin kendi AI bağlantıları.** Sağlayıcı veya şirket içi ajan bağlantısını, modelini ve gizli kimlik bilgisi referansını organizasyon bazında yönet. Önce bir gerçek sağlayıcı ile ortak çalıştırma sözleşmesini doğrula. Ardından Claude, Gemini, OpenAI, DeepSeek ve şirket içi bağlantılar için doğrulanan seçenekleri ekle.
3. **Ajan ve rol yönetimi.** Ajan profiline sağlayıcı bağlantısı, model ve rol bağla. Depo ve rol bazında otomatik seçim yap. Aynı rol için birden fazla ajan varsa öncelik ve kapasite kurallarını uygula. Dashboard’da seçilen ajanı ve seçimin sonucunu göster.
4. **Gerçek kod yürütme.** Yetkili depoyu sabit bir başlangıç commit’inden izole çalışma alanına al. Geliştirici ajanına Jira görevini ve depo bağlamını ver. Değişiklik farkını, test sonuçlarını ve yürütme durumunu kaydet. Yayın kimlik bilgilerini Git yayın katmanında tut.
5. **İnceleme ve revizyon.** QA, kod incelemesi ve güvenlik incelemesini üretilen gerçek değişiklik üzerinde çalıştır. İncelemeleri değişiklik hash’ine bağla. Başarısız kontrol veya revizyon talebi dashboard’da görünmeli ve yeni değişiklik yeniden değerlendirilmelidir.
6. **Politika kontrollü Git işlemleri.** Yerel commit, uzak dala gönderim ve PR açma izinlerini ayrı değerlendir. Gereken insan onayını tam olarak incelenen değişikliğe bağla. Tekrar denemede ikinci PR oluşturmadan sonucu kaydet ve Jira’ya durum ile PR bağlantısını ilet. İlk gerçek yayın hedefi GitHub test deposudur.

## Kaldığımız yer ve bir sonraki adım

İlk sağlayıcı olarak Claude Messages API istemcisi eklendi. İstemci Jira açıklaması, dosya yolu ve mevcut kaynak metninden tek dosyalık bir değişiklik önerisi istiyor. Kodun değiştirilmesi ve testlerin çalıştırılması yürütme katmanına ait. Yerel sözleşme testlerinde sağlayıcı yanıtı sentetikti. İstemci henüz Jira worker veya dashboard üzerinden çağrılmıyor. Sonraki adım, organizasyonun yetkili sağlayıcı ve depo ayarlarıyla bu çağrıyı bir Jira görevine bağlamak, sabit başlangıç commit’indeki izinli dosyayı kullanmak ve öneriyi izole ortamda test etmek.

Mock MVP doğrulandı. Gerçek yürütme için ilk veri adımı V45 ile eklendi. İmzalı teslimatta bulunan düz metin veya ADF açıklamasının metin içeriği, en fazla 8.000 UTF-16 birimiyle ilk görev kaydında saklanır. Aynı Jira olayının tekrarında ve görev yeniden denendiğinde ilk açıklama korunur. Eski kayıtlarda veya açıklama taşımayan teslimatlarda alan boş olabilir. V45 bir Jira API çağrısı yapmaz. **Bir sonraki geliştirme işi, görev kaydını tek bir gerçek sağlayıcıyla yetkili test deposunda Jira içeriğine bağlı kod değişikliği ve test sonucu üretmek için kullanmak.** İlk çalıştırma dashboard’da değişiklik farkı ve test kanıtıyla izlenebilir olmalı. Ardından aynı çıktıyı mevcut onay ve Git yayın kurallarına bağla.

Uçtan uca ürün kabulünde test Jira projesine açık kabul kriterleri olan bir görev girilir. AgentControl doğru depoyu ve ajanı otomatik seçer, göreve karşılık gelen gerçek bir kod değişikliği üretir, test sonucunu gösterir ve politika izin verdiğinde commit veya PR oluşturur. Onay gereken bir yayın, onay verilene kadar bekler. Jira ve dashboard aynı sonucu gösterir.
