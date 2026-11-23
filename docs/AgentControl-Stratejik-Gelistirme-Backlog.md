# AgentControl — Stratejik Geliştirme Backlog'u

**Tarih:** 22 Kasım 2026  
**Amaç:** AgentControl'ü Jira–GitHub otomasyon prototipinden satılabilir bir AI Software Delivery & Governance Platform ürününe dönüştürmek.

## 1. Ürün vizyonu

AgentControl, şirketlerin Jira görevlerini kendi tercih ettikleri AI ajanlarıyla **güvenli, doğrulanabilir, denetlenebilir ve ölçülebilir** biçimde yazılım değişikliklerine dönüştürmesini sağlar. Bir coding agent alternatifi değil; farklı agent'ların ortak kontrol, orkestrasyon ve kalite katmanıdır.

İlk hedef müşteri: Jira ve GitHub kullanan, yaklaşık 10–100 geliştiricili yazılım ekipleri. Mikroservis mimarisi olan fintech ve e-ticaret şirketleri öncelikli pilot adaylarıdır.

### Mevcut temel (korunacak)

- [x] `ai-ready` etiketli Jira görevlerinin alınması, kaydedilmesi ve repository eşleştirme.
- [x] Şirket/workspace yönetimi, rol bazlı kullanıcı yetkileri, agent izinleri ve agent rolleri.
- [x] Mock agent atama, test, onay ve dashboard takip akışı.
- [x] İzinli geçici yerel Git repository'sinde commit oluşturma.
- [x] README değişikliği için taslak GitHub PR ve Jira yorum entegrasyonu kodlanmış; canlı E2E doğrulama henüz yapılmamış.
- [ ] Gerçek AI coding agent yürütme ve canlı Jira–GitHub E2E doğrulama.

> Bu belgede mevcut olduğu doğrulanmamış özellikler yeni iş kalemi olarak listelenmiştir. Kod tabanı incelenmeden aynı işlev yeniden geliştirilmemeli; önce mevcut modüllerle fark analizi yapılmalıdır.

## 2. Önceliklendirme

| Öncelik | Anlamı |
|---|---|
| P0 | Canlı pilot için gerekli; güvenlik veya temel iş akışı bağımlılığı. |
| P1 | Ürünün farklılaşmasını ve ticari değerini artıran özellik. |
| P2 | İlk müşteri doğrulamasından sonra genişleme. |

| ID | Özellik | Öncelik | Ticari gerekçe |
|---|---|---|---|
| AC-01 | Gerçek Agent Execution ve canlı E2E | P0 | Ürünün gerçekten iş yapması |
| AC-02 | Agent Security Firewall | P0 | Kurumsal güven, çalışma sınırları |
| AC-03 | Task Readiness & Risk Analyzer | P0 | Hatalı/eksik görevlerin otomasyonunu önleme |
| AC-04 | Acceptance Criteria Verification & Quality Gate | P0 | Kodun değil, iş sonucunun doğrulanması |
| AC-05 | Dayanıklı workflow ve hata kurtarma | P0 | Kesintisiz ve kontrollü operasyon |
| AC-06 | Maliyet ve sonuç telemetrisi | P0 | Pilotun ROI değerlendirmesi |
| AC-07 | Repository Discovery & Impact Analysis | P1 | Teknik repo seçimi yükünü azaltma |
| AC-08 | Coordinated Multi-Repository Delivery | P1 | Mikroservisler arası koordineli teslimat |
| AC-09 | Dynamic Multi-Agent Workflow | P1 | Şirkete göre değişen kontrol süreçleri |
| AC-10 | Engineering Knowledge Base | P1 | Şirket standartlarını koruma |
| AC-11 | Private Runner & Model Routing | P1 | Veri egemenliği ve model bağımsızlığı |
| AC-12 | Fintech Verification Pack | P1 | Sektöre özgü iş kurallarında derinlik |
| AC-13 | Production Incident to Fix | P2 | Operasyon ve geliştirmeyi birleştirme |

---

## 3. Geliştirme iş kalemleri

### AC-01 — Gerçek Agent Execution ve canlı E2E [P0]

**Amaç:** Mock akışı gerçek kaynak kod üzerinde çalışan, tekrar edilebilir bir teslimat akışına dönüştürmek.

**Kısmi uygulama:** GitHub App ile bağlanan Jira görevi için yönetici tarafından yapılandırılan tek bir kaynak dosyası okunabilir. İçerik, depo kimliği, commit ağacı ve blob hash’i doğrulandıktan sonra commit ve blob kimliğiyle döner. V53 kaynak içeriğini, commit’i ve alan kullanıcıyı görevle birlikte kalıcı kaydeder. Canlı sağlayıcı doğrulaması ve ajan yürütmesine bağlama açık.

**Yerel kanıt:** PostgreSQL ve Docker etkin 55 test geçti. GitHub sözleşme testleri sentetik sağlayıcı yanıtıyla iç içe kaynak yolunu, tek depoya kapsamlı salt okunur kimlik bilgisini ve sembolik bağlantı ile üst dizin geçişinin reddini doğruladı.

V53 PostgreSQL testi, aynı commit ve dosyanın aynı görev için tek kayda dönüştüğünü, farklı organizasyon veya görev deposu bağlamının reddedildiğini ve aynı commit için çelişen blob içeriğinin kabul edilmediğini doğruladı.

Elle başlatılan Claude önerisi, kayıtlı GitHub kaynak dosyasını ve Jira açıklamasını sağlayıcıya gönderir. Organizasyon politikası, kaynak okuma ve teklif yetkisi birlikte aranır. V54 önerilen dosya metnini, değişiklik hash’ini, modeli ve isteği yapan kişiyi kaynak kaydına bağlı saklar. Otomatik tetikleme ve izole test yürütmesi açık.

V54 ile PostgreSQL ve Docker etkin 55 test geçti. Aynı kaynak, model ve içeriğin tek öneri kaydına dönüştüğü, önerinin tekrar okunabildiği ve başka organizasyon veya depo bağlamından erişilemediği doğrulandı.

Kaydedilmiş Java önerileri için JDK 21 ayrıştırıcısı sözdizimi ön kontrolü sağlar. V55 sonucu, hata konumlarını ve kontrol zamanını öneri kaydında tutar. Sonuç, öneri kimliği ve değişiklik hash’iyle döner. İzole build ve proje testi açık.

V56, kaynak okuma ve inceleme yetkisine sahip farklı bir kullanıcının kaydedilen kod önerisini onaylamasını veya reddetmesini sağlar. Karar teklif içeriğinin SHA-256 değerine bağlıdır ve denetim günlüğüne yazılır. Kararın gerçek yayın kapısında kullanılması açık.

Öneri ayrıntısında doğrulanmış kaynak ile öneri içeriği arasındaki tek dosyalık Git patch gösterilir. Önizleme değişiklikleri tek bir hunk olarak üretir ve dosya sonu satır sonunu korur.

Jira görevinin kod önerisi panelindeki **Verify proposal applies**, yerel Git aynasından bağımsız bir geçici kopya oluşturur ve kayıtlı commit’i açar. HEAD değerini ve dosyanın kaynak baytlarını doğruladıktan sonra öneriyi uygular, sonuç hash’ini doğrular ve kopyayı siler. Eylem için organizasyonda öneri yetkisi ve `READ_GITHUB_CODE_SOURCE` izni gerekir.

Bu eylemi etkinleştirmek için backend ortamında `GITHUB_APP_CODE_MIRROR_PATH` değerini ilgili GitHub deposunun yerel aynasına ayarlayın. Compose kullanırken backend servisinin ortamına bu değeri ekleyin ve aynayı belirtilen konteyner yoluna salt okunur bağlayın. Ayna, görevde sabitlenen commit’i içermelidir. V59 başarılı uygulama kontrolünü önerinin hash’iyle birlikte saklar. Kontrolü yapan kişi ve tarih öneri ayrıntısında görünür. Aynanın GitHub’dan otomatik edinilmesi ve proje testlerinin izole çalıştırılması açık.

Maven projeleri için kod önerisi ayrıntısındaki **Run Maven tests**, `POST .../proposal/{proposalId}/maven-tests` çağrısını yapar. Çağrı onaylı bir değişiklik, öneri yetkisi, `RUN_CODE_PROPOSAL_TESTS=ALLOW`, yerel ayna ve `GITHUB_APP_PROPOSAL_TESTS_ENABLED=true` gerektirir. Runner, backend’in erişebildiği Docker ve tar komutlarını ve önceden hazırlanmış `agentcontrol-proposal-maven:local` imajını kullanır. İmaj Maven’i ve proje bağımlılıklarını `/opt/maven-cache` altında içermelidir. Test ağ erişimi olmadan ve 120 saniye sınırıyla çalışır. V60 son test durumunu öneri hash’i, çalıştıran kişi ve tarih ile saklar. Öneri ayrıntısında durum ve sabit commit görünür.

AgentControl backend’i için referans runner imajı `docker build -f backend/Dockerfile.proposal-tests -t agentcontrol-proposal-maven:local backend` komutuyla hazırlanır. Başka bir proje için aynı düzeni o projenin güvenilen kaynak sürümünden hazırlayın. `AGENTCONTROL_TEST_PROPOSAL_DOCKER=true` etkin olduğunda entegrasyon testi gerçek bir Git commit’inden geçici kopya oluşturur, öneriyi uygular ve ağsız runner’da Maven sonucunu doğrular. Canlı Jira doğrulaması ve runner’ın dağıtıma eklenmesi açık.

Maven testinden önce, GitHub App salt okunur erişimle kayıtlı commit’teki dosyayı tekrar okur. Depo, blob hash’i ve dosya içeriği görev kaydıyla karşılaştırılır. Canlı GitHub erişimi ve doğru yerel ayna birlikte gerekir.

GitHub yayın istemcisi tek dosyalık kod önerileri için hedef dalın güncelliğini ve kaynak blob’u kontrol eder. Yeni Git ağacındaki öneri içeriğini doğruladıktan sonra ayrı dal ve taslak PR oluşturabilir. Jira görevinin öneri ayrıntısındaki **Create draft pull request**, `POST .../proposal/{proposalId}/publication` çağrısını yapar. GitHub yayını etkin olmalı, kullanıcı yayın yetkisine sahip olmalı ve organizasyonda `PUBLISH_GITHUB_CODE_PROPOSAL=ALLOW` bulunmalıdır. V61, aynı içerik hash’ine bağlı inceleme onayı ve başarılı Maven testi olan değiştirilmiş öneri için tek yayın girişimi ayırır. Commit ve PR kimliği kaydedilir ve öneri ayrıntısında görülür. Belirsiz girişimlerin GitHub ile uzlaştırılması açık.

- [ ] Jira ve GitHub bağlantılarını gerçek test organizasyonu/repository'sinde doğrula; GitHub App kullan ve yalnızca gerekli izinleri talep et.
- [ ] Agent adapter arayüzü oluştur: görev başlatma, durum, log/event, iptal, devam ve sonuç alma.
- [ ] Gerçek coding agent adaptörünü ekle. Claude, OpenAI, Gemini ve DeepSeek için şirket anahtarıyla tek dosyalık öneri üreten model API bağlantıları mevcut. Bunlar elle tetiklenir. Canlı sağlayıcı hesaplarıyla doğrulama ve otonom geliştirme oturumu açık.

V68, otomatik kod önerisi için görev kuyruğunu ekler. `GITHUB_APP_AUTO_PROPOSALS_ENABLED=true` ve `GITHUB_APP_AUTO_PROPOSAL_PROVIDER` ayarlarıyla, GitHub App’e bağlı organizasyon ve deponun uygun bekleyen Jira görevleri taranır. Başlık, açıklama ve kabul kriterleri hazır olan görevler, otomatik üretim, kaynak okuma ve ilgili sağlayıcı izinleri varsa bir kez kuyruğa alınır. V69 ile işleyici görevi atomik olarak üstlenir, kaynak dosyasını GitHub’dan sabitler, sağlayıcı kotasından hak ayırır ve öneri ile iş sonucunu tek işlemde kaydeder. UI iş durumunu ve öneri bağlantısını gösterir. V70, başarısız işler için üç toplam deneme sınırı getirir. V71, uygunluğunu kaybeden bekleyen görevleri iptal eder. Worker model yanıtını kaydederken işin ve izinlerin hâlâ geçerli olduğunu tekrar denetler. İnceleme, test ve yayın elle başlatılır. V73 ile worker, on dakikayı aşan işleri uzlaştırır. Tek bir kayıtlı öneri varsa işe bağlanır. Model isteği rezerve edilmeden kesildiği bilinen iş, deneme sınırı içinde 30 saniye beklemeyle otomatik olarak tekrar kuyruğa alınır. Diğer sonuçsuz işler kesinti nedeniyle başarısız olarak kaydedilir. Rezervasyon varsa veya eski kayıtta rezervasyon bilgisi yoksa panel elle öneri üretme seçeneğini korur. Önceki deneme yeni denemenin rezervasyonunu veya sonuç kaydını değiştiremez. Jira görevi elle iptal edildiğinde bekleyen veya çalışan öneri işi aynı veritabanı işleminde iptal edilir. Sağlayıcıya gönderilmiş çağrı dönebilir, ancak öneri kaydedilmez. Aynı organizasyon ve depo için otomatik kuyruk aynı anda en fazla bir iş başlatır. V76 ile her yeni denemede model isteği için en fazla bir rezervasyon, kota güncellemesiyle aynı işlemde kaydedilir. Panel, rezervasyon yapılmadan kesilen işleri model isteğinin sonucu belirsiz olan işlerden ayırır. Canlı dış servislerle zincirin doğrulanması ve kesilen model oturumunun devam ettirilmesi açık.
- [ ] Her çalıştırmada izole, geçici workspace oluştur; hedef branch ve commit SHA'yı kaydet.
- [ ] Agent'ın kodu incelemesine, sınırlı dosya düzenlemesine ve izinli test komutlarını çalıştırmasına olanak sağla.
- [ ] Gerçek diff, commit, draft PR ve Jira geri bildirimi oluştur; PR ve Jira durumlarını webhook'larla eşitle.
- [ ] GitHub Actions check run veya mevcut CI sonuçlarını göreve bağla.

V75 ile GitHub App Checks: Read izni ve READ_GITHUB_PUBLICATION politikası etkin olduğunda panel, yayınlanan commit için GitHub check run özetini yeniler. Yenileme en fazla beş sayfa ve 100 sonuç okur. Sonuçlar eksikse panel başarı göstermez. Kod önerisinin Jira geri bildirimi PR bağlantısıyla birlikte yayınlanan commit SHA değerini ve varsa son CI durumunu kontrol zamanıyla paylaşır. Canlı pilot doğrulaması açık.

V74 ile kod önerisinin taslak PR durumu yenilendiğinde GitHub üzerinde gözlenen head SHA, durum ve kontrol zamanı birlikte saklanır. Panel, PR ayrıştığında yayınlanan commit ile gözlenen head SHA değerlerini gösterir.

**Kabul kriterleri:**

- Test Jira görevi gerçek kod değişikliği, test çıktısı ve draft PR üretir; PR Jira'da izlenebilir.
- Aynı webhook tekrar gelirse yeni agent çalıştırması veya mükerrer PR oluşmaz.
- Yetkisiz repo/branch erişimi reddedilir. Agent main branch'e doğrudan yazamaz.
- Demo yalnızca README değişikliğiyle sınırlı kalmaz; en az bir gerçek bug fix ve bir test ekleme görevi doğrulanır.

### AC-02 — Agent Security Firewall [P0]

**Amaç:** AgentControl'ün mevcut izin modelini çalışma zamanı güvenlik sınırlarına dönüştürmek.

**Kısmi uygulama:** `PAUSE_JIRA_EXECUTION=ALLOW` ilgili organizasyonda yeni Jira atamalarını ve worker yürütme başlangıcını durdurur. Kuyruktaki ve atanmış görevler politika kaldırılınca devam eder. Yürütmesi başlamış işler için kesme mekanizması açık.

**Yerel kanıt:** PostgreSQL ve Docker etkin 53 test geçti. Entegrasyon testi manuel atamanın reddedildiğini, mevcut atamanın bekletildiğini, başka organizasyonun görevinin tamamlandığını ve politika kaldırılınca bekleyen iki görevin ilerlediğini doğruladı.

- [ ] Agent execution policy: workspace, repo, branch, dosya/desen, komut, tool, network ve işlem türü bazında `allow / deny / require_approval`.
- [ ] Varsayılan olarak en az yetki; süresi kısa, göreve özgü Git erişimi ve merkezi secret yönetimi.
- [ ] Worker izolasyonu: kısıtlı kullanıcı, kaynak limitleri, host erişimi yok, default-deny egress ve izinli endpoint listesi.
- [ ] Agent prompt'larını, Jira içeriğini ve repo metinlerini güvenilmeyen veri olarak işle; bunlar sistem yetkilerini değiştiremesin.
- [ ] Secret/PAN benzeri hassas veri redaksiyonu, log maskeleme ve veri sızıntısı kontrolleri.
- [ ] Politika değişiklikleri, agent kimliği, tool çağrıları, izin kararları, onaylar ve değişiklik hash'leri için audit trail.
- [ ] Policy Editor ve acil durdurma (kill switch).

**Kabul kriterleri:**

- Yasak ağ, dosya, Git ve komut işlemleri agent bunları istese bile teknik olarak engellenir.
- Hassas işlem onaya yönlendirilir; onaylayan kişi ve onay kapsamı kaydedilir.
- Başka şirketin verisine erişim API, database ve worker katmanlarında izole edilir.
- Yapay zekâ çıktısı veya PR içeriği hiçbir zaman güvenlik politikasını geçersiz kılamaz.

### AC-03 — Intelligent Task Readiness & Risk Analyzer [P0]

**Amaç:** Eksik veya yüksek riskli Jira görevlerinin düşünülmeden agent'a verilmesini önlemek.

**Kısmi uygulama:** Görev API’si ve dashboard, başlık veya açıklama eksikliğini, açıklamadaki kabul kriteri bölümünü ve hassas anahtar kelimeleri gerekçeleriyle gösterir. `REQUIRE_READY_JIRA_TASK=ALLOW` etkinse mock worker eksik veya hassas görevlerde yürütmeye başlamaz. V46 engelleme nedenini ve politika sürümünü saklar. Jira’ya soru yazma, sürümlü plan ve görev bazlı insan onayı açık.

**Yerel kanıt:** Maven hazırlık testleri ve Next.js üretim derlemesi geçti. İmzalı Jira smoke testi hazır, kabul kriteri eksik ve hassas görevlerin API sonuçlarını doğruladı. Chrome’da görev kartındaki hazırlık özeti görüntülendi.

- [ ] Başlık, açıklama, acceptance criteria, yorumlar ve erişilebilir bağlantılı iş kurallarını değerlendir.
- [ ] Açıklanabilir readiness skoru, risk kategorisi, AI uygunluğu, etkilenen bileşen adayları ve eksik bilgiler üret.
- [ ] Belirsizlik varsa Jira'da netleştirme soruları oluştur; görev `NeedsClarification` durumuna alınsın.
- [ ] Risk kurallarıyla düşük riskli görevleri otomatik, hassas görevleri insan onaylı çalıştır.
- [ ] Plan onaylandığında Jira görev revizyonunu ve plan sürümünü sabitle; görev değişirse eski onayı yeniden değerlendir.

**Kabul kriterleri:**

- Eksik acceptance criteria'lı bir görev açıklama talep eder ve politikanın gerektirdiği durumda kodlama başlatmaz.
- Örneğin ödeme iadesi gibi hassas bir görev otomatik olarak insan onayına yönlendirilir.
- Skorun dayanakları görünürdür; kalibrasyon yapılmadan başarı olasılığı gibi sunulmaz.

### AC-04 — Acceptance Criteria Verification & Quality Gate [P0]

**Amaç:** Agent'ın ürettiği kodun Jira'daki gerçek iş ihtiyacını karşılayıp karşılamadığını kanıtlamak. **Bu, önerilen ana satış özelliklerinden biridir.**

**Kısmi uygulama:** Jira görev açıklamasındaki açık kabul kriterleri görev kartında `AC-1`, `AC-2` gibi görev içi kimliklerle listelenir. V48 inceleyenin metin kanıtı ve `PASS` veya `FAIL` kararını mock değişikliğin SHA-256 değerine bağlar. `REQUIRE_JIRA_ACCEPTANCE_EVIDENCE=ALLOW` etkinse mock Jira yayını her kriter için `PASS` ve mevcut yayın onayı gerektirir. V80 ile aynı politika gerçek GitHub kod önerisinin yayını için de her kriterde PASS gerektirir. İnceleyici, öneri panelinde sonucu ve dayanağı kaydeder. Kanıt öneri kimliğine bağlanır ve yayın başladıktan sonra değiştirilmez. Kabul kriterine otomatik CI kanıtı bağlama ve GitHub birleştirme kapısı açık.

**Yerel kanıt:** Kabul kriteri ayıklama testleri, Java ve Next.js üretim derlemeleri ve V48 ile imzalı Jira HTTP smoke testi geçti. Test, eksik ve başarısız kanıtın yayını durdurduğunu, yanlış hash’in reddedildiğini, geçerli onay ve başarılı kanıtla yayının simüle edildiğini ve yayın sonrası kanıtın değiştirilemediğini doğruladı.

V49, simülasyon sırasında uygulanan kabul kanıtı politikasının kimliğini ve sürümünü yayın kaydına bağlar. Dashboard kullanılan sürümü gösterir. Yerel Jira smoke testi, politika güncellendiğinde eski yayın kaydında ilk sürümün korunduğunu doğruladı.

- [ ] Her acceptance criterion için benzersiz ID, doğrulama yöntemi, test/kanıt bağlantısı ve sonuç (`PASS / FAIL / NOT_VERIFIED`).
- [ ] Agent'ın değişikliğinden bağımsız regresyon testlerini ve müşterinin mevcut CI testlerini çalıştır.
- [ ] Build, unit/integration test, lint, dependency/security scan ve repo politikasına göre API breaking-change kontrolleri.
- [ ] Korunan testlerin, workflow'ların ve kalite kurallarının agent tarafından zayıflatılmasını engelle.
- [ ] PR'a hangi kriterlerin hangi kanıtlarla karşılandığını, kalan riskleri ve test loglarını ekle.
- [ ] Quality Gate başarısızsa merge yetkisi verme; mümkünse GitHub required checks ile sunucu tarafında uygula.

**Kabul kriterleri:**

- Başarısız veya doğrulanmamış zorunlu kriter ile PR otomatik kabul edilemez.
- Yalnızca build başarısı veya agent'ın kendi beyanı görevin tamamlandığı anlamına gelmez.
- UI'da her kriterin sonucu ve kaynağı gösterilir; insan override gerekiyorsa neden ve onay kaydedilir.
- Kod değiştiğinde doğrulama eski commit SHA'ya bağlı kalmaz; yeniden çalıştırılır.

### AC-05 — Durable Execution & Autonomous Recovery [P0]

**Amaç:** Yarım kalan veya başarısız görevleri kontrolsüz döngü olmadan yönetmek.

V57, Jira issue başına üç Claude çağrı hakkı ayırır. Hak sağlayıcı çağrısından önce tüketilir ve aynı issue’nun yeniden denemeleri ortak sayacı kullanır. Geçersiz kaynak veya açıklama, hak ayrılmadan önce reddedilir.

**Kısmi uygulama:** V47 Jira görev zincirini geriye dönük numaralandırır. Worker akışındaki başarısız veya engellenmiş görevler ilk çalıştırma dahil en fazla üç defa denenebilir. Aynı yeniden deneme isteği mevcut alt görevi döndürür. Dashboard deneme numarasını ve sınırın dolduğunu gösterir. Otomatik düzeltme, heartbeat ve bütçe sınırları açık.

**Yerel kanıt:** Gerçek PostgreSQL ve Docker fixture etkin Maven doğrulamasında 53 test geçti. PostgreSQL testi V46 hazırlık engelini, engellenen görev metriğinin artışını, mükerrer isteğin mevcut denemeyi döndürmesini ve dördüncü denemenin reddedilmesini doğruladı. Mevcut veritabanındaki V47 öncesi dört yeniden denemenin tamamı doğru numaralandırıldı. Next.js üretim derlemesi ve imzalı Jira worker smoke testi geçti.

- [ ] Kalıcı job state, idempotency key, queue ve checkpoint yapısı.
- [ ] Önerilen durumlar: `Received → Analyzing → AwaitingApproval → Queued → Running → Verifying → AwaitingReview → Completed`; ayrıca `NeedsClarification`, `Failed`, `Cancelled`.
- [ ] Test/build başarısızlığı için kısıtlı repair loop ve aynı değişiklik üzerinde devam etme.
- [ ] Maksimum deneme, süre, token ve bütçe limitleri; retry/backoff ve dead-letter yönetimi.
- [ ] Agent başarısızlığında insan müdahalesi, gerekirse onaylı model/agent fallback.
- [ ] Runner heartbeat, iptal ve worker yeniden başlatıldığında güvenli resume.

**Kabul kriterleri:**

- Worker kapanıp açıldığında görev kaybolmaz veya iki kez çalışmaz.
- Tekrar/bütçe limiti aşılınca otomatik çalışma durur ve neden dashboard'dan gösterilir.
- İnsan geri bildirimi veya CI hatası geldiğinde aynı PR üzerinde kontrollü düzeltme yapılabilir.

### AC-06 — Cost, Observability & ROI [P0]

**Amaç:** AgentControl'ün faydasını CTO ve engineering manager için sayısallaştırmak.

**Kısmi uygulama:** Prometheus'taki `agentcontrol_jira_task_outcomes` metriği PostgreSQL'de saklanan tamamlanmış, engellenmiş, başarısız ve iptal edilmiş Jira görev denemelerini durum bazında sayar. Yeniden denemeler ayrı kayıtlardır. Model kullanımı, maliyet ve bütçe uygulaması açık.

Dashboard, seçili organizasyonun tüm Jira denemelerinin durum sayılarını, iptalleri, yeniden denemeleri ve kaydedilen yürütme süresini gösterir. Yürütme süresi kuyruk ve insan inceleme sürelerini içermez.

Kod önerisi paneli Jira kaydının kalan Claude çağrı hakkını gösterir. `agentcontrol_jira_claude_requests_reserved` metriği saklanan Jira kayıtlarında ayrılmış çağrı haklarını toplar. Bu metrik tamamlanan API çağrısı veya token sayısı değildir.

V58, Claude’un raporladığı giriş ve çıkış token’larını çağrı rezervasyonu, model ve görevle kaydeder. Geçerli token sayıları, yanıt yarıda kesilse veya öneri reddedilse de kaydedilir. Jira kaydı ve yeniden denemeleri için toplam kullanım dashboard’da görünür. Token bilgisi alınamayan çağrılar kota sayacında görünmeye devam eder. Maliyet hesabı ve token bütçesi açık.

**Yerel kanıt:** Java ve Next.js üretim derlemeleri ile imzalı Jira smoke testi geçti. Test, görev işlemlerinin organizasyon özetine yansıdığını ve erişilemeyen organizasyon için 404 döndüğünü doğruladı.

- [ ] Görev, workspace, model, agent, repository ve workflow adımı bazında token, süre, compute ve maliyet kaydı.
- [ ] Görev başına/aylık bütçe ve concurrency limitleri; limit aşımı öncesinde durdurma veya onay.
- [ ] Execution timeline: model çağrıları, testler, policy kararları, reviewer ve PR bağlantıları.
- [ ] Ölçümler: PR kabul oranı, ilk denemede CI başarısı, review süresi, insan müdahalesi, yeniden çalışma oranı, kabul edilen görev başına maliyet.
- [ ] Gerçek baseline sonrasında mühendislik zamanı tasarrufu ve ROI raporu.

Temel Prometheus telemetrisi otomatik öneri işlerini duruma göre sayar. Süresi dolmuş çalışan işler ve kesinti nedeniyle başarısız kalan işler ayrı ölçülür. Claude, OpenAI, DeepSeek ve Gemini için ayrılan istek kotası sağlayıcı etiketiyle izlenir.

**Kabul kriterleri:** Maliyet ve başarı metrikleri başarısız denemeleri de kapsar. İnsan incelemesi ve altyapı maliyeti hariç bırakıldığında bunun ayrımı raporda açıkça gösterilir. Maliyet limiti gerçek yürütme sırasında uygulanır, yalnızca dashboard'da gösterilmez.

### AC-07 — Repository Discovery & Impact Analysis [P1]

**Amaç:** Proje yöneticisinin teknik repo ve servis detaylarını bilmek zorunda kalmaması.

**Kısmi uygulama:** Kaynak okuma yetkisi olan kullanıcılar Jira görev kartında **Repository candidates** bölümünü açabilir. Mevcut görev deposu ve görev metninde adı açıkça geçen organizasyon depoları gerekçeleriyle gösterilir. Atama yetkisi olan kullanıcı, görev kuyruktayken metinde adı geçen adayı seçebilir. Seçim görev kaydına ve denetim günlüğüne işlenir. Manifest indeksleme ve bağımlılık analizi açık.

**Yerel kanıt:** İmzalı Jira smoke testi eşlenen depoyu, Jira açıklamasında adı geçen ikinci depoyu, eksik görev için 404 ve kaynak okuma yetkisi olmayan kullanıcı için 403 yanıtını doğruladı. Java ve Next.js üretim imajları derlendi.

Depo seçimi için smoke testi görev kaydının güncellendiğini, tekrarlanan isteğin tek audit olayı ürettiğini, aday olmayan deponun ve görev iptal edildikten sonra gelen seçimin reddedildiğini doğruladı.

Kuyruktaki görev için güncel Jira proje eşlemesine geri dönüş de doğrulandı. Aday listesinde seçili depo ve proje eşlemesi ayrı gerekçelerle gösterilir. Smoke testi geri dönüşün görev kaydına işlendiğini ve yinelenen isteğin ikinci denetim olayı oluşturmadığını doğruladı.

- [ ] Erişim izinlerine göre repository indeksleme ve servis kataloğu.
- [ ] Manifest, OpenAPI/AsyncAPI, proje bağımlılıkları, Kafka topic producer/consumer ilişkileri, CODEOWNERS ve geçmiş Jira–PR bağlantılarını çıkar.
- [ ] Anahtar kelime, semantik arama ve bağımlılık grafiğiyle ilgili repository adaylarını bul.
- [ ] Her öneri için kod/manifest/commit referansı, etki gerekçesi ve belirsizlik göster.
- [ ] Düşük güvenli eşleştirmeleri kullanıcıya onaylat; seçimi öğrenme sinyali olarak kaydet.

**Kabul kriterleri:** Birden fazla servis içeren örnek görev ilgili repoları gerekçeli önerir. İndeks eskiyse bunu belirtir ve yetkisiz repository içeriğini kullanıcıya/agent'a sızdırmaz. Önerilerin doğruluğu bilinen örnek görevlerle ölçülür.

### AC-08 — Coordinated Multi-Repository Delivery [P1]

**Amaç:** Tek Jira görevinden birden fazla repository'de uyumlu değişiklik ve PR grubu üretmek. **Bu, mikroservis şirketleri için ana farklılaşma hipotezidir.**

- [ ] Ana görevi bağımlılıkları olan alt görevlere ayır; ortak API/event sözleşmesi ve plan sürümü oluştur.
- [ ] Her repo için ayrı çalışma ve izin kapsamı; bağımsız işleri sınırlı paralellikle yürüt.
- [ ] API/contract testleri, consumer uyumluluğu ve ortak integration test ortamı.
- [ ] PR Group: ilgili tüm PR'lar, bağımlılık sırası, cross-repo CI ve onay görünümü.
- [ ] Çakışan görevler için repository/branch düzeyinde koordinasyon; yeniden planlama.
- [ ] Kısmi başarısızlıkta güvenli durdurma, kalan işler ve uygulanabilir geri alma planı.

**Kabul kriterleri:** Tek Jira görevi örneğin order, stock ve payment servislerinde birbirine uyumlu PR'lar açar. Contract testlerden biri başarısız olduğunda ilgili teslimat grubu tamamlanmış sayılmaz. Çoklu repo merge'ünün atomik olduğu varsayılmaz; sıralama ve kısmi başarısızlık açıkça ele alınır.

### AC-09 — Dynamic Multi-Agent Workflow [P1]

**Amaç:** Mevcut Developer, QA, Reviewer ve Security rollerini şirketin kendi iş akışına göre birleştirmek.

- [ ] Sürümlü, doğrulanabilir workflow tanımı; koşullu dallar ve bağımlılık grafiği (DAG).
- [ ] Agent role/profile, model seçimi, izin, çıktı şeması ve kalite şartı tanımlama.
- [ ] Developer → QA → Security/Review gibi hazır şablonlar.
- [ ] Koşullu insan onayı, retry ve eskalasyon; agent'ın kendi işini tek başına onaylayamaması.
- [ ] Workflow run geçmişi ve aşama bazlı sonuçlar. Sürükle-bırak editorü, çekirdek engine doğrulandıktan sonra ekle.

**Kabul kriterleri:** Düşük riskli bug fix ve yüksek riskli finansal değişiklik farklı workflow kullanabilir. Çalışmakta olan görev eski workflow sürümünden etkilenmez; yetki ve onay politikaları çalışma zamanında uygulanır.

### AC-10 — Engineering Knowledge Base [P1]

**Amaç:** Agent'ların her görevde şirketin mimarisini ve kod standartlarını yeniden keşfetmesini önlemek.

**Kısmi uygulama:** V50 organizasyonun onaylı mühendislik standartlarını sürümlü saklar. Yönetici **Engineering standards** ekranından metni onaylar veya yeni sürüm oluşturur. Önceki sürümler, kimlik ve zaman bilgisi görünür. V51, kuyruktaki Jira görevine belirli bir standart sürümünü bağlar ve yeniden denemeye aynı sürümü aktarır. V52 tek depo kapsamı ve kuyruktaki görevden standart kaldırma işlemlerini ekler. Harici kaynaklar ve gerçek ajan istemine bağlam aktarımı açık.

**Yerel kanıt:** Java ve Next.js üretim derlemeleri ile dashboard API smoke testi geçti. Test ilk sürüm ve revizyonu, geçmiş içeriğin korunmasını, eski sürümle güncellemenin reddini, salt okunur rolü ve başka organizasyondan erişim engelini doğruladı.

V51 için imzalı Jira worker smoke testi geçti. Aynı bağlantının tek denetim olayı ürettiği, standart güncellendiğinde görevin önceki sürümü koruduğu, iptalin ardından bağlantının değiştirilemediği ve yeniden denemenin bağlı sürümü devraldığı doğrulandı.

V52 yerel smoke testi, yanlış depo kapsamındaki standardın bağlanamadığını ve bağlı kapsamla çelişen depo değişikliğinin engellendiğini doğruladı. Standart kaldırıldıktan sonra depo değişti ve yinelenen kaldırma isteği tek denetim olayı üretti.

- [ ] Onaylı mimari kararlar, repository talimatları, Confluence ve geçmiş PR'lar için kaynak bazlı bağlam yönetimi.
- [ ] Kuralı kim onayladı, hangi projede geçerli, güncellik ve sürüm bilgisi.
- [ ] İlgili bilgiye erişimi agent yetkileriyle sınırla; görev bazında gerekli bağlamı getir.
- [ ] Geçmiş review hatalarını öneri olarak sakla; otomatik ve denetimsiz kural öğrenmesi yapma.

**Kabul kriterleri:** Agent yeni görevi onaylı şirket standardına göre uygular; hangi kaynağı kullandığını raporlar. Güncel olmayan veya çelişen kurallar insan onayına yönlendirilir.

### AC-11 — Private Runner & Model Routing [P1]

**Amaç:** Mevcut agent'ların ve AI sağlayıcılarının müşteri tercihine göre kullanılabilmesi; kaynak kodun işlendiği ortamın kontrolü.

- [ ] Model/provider ve coding agent adapter'ları arasında standart execution sözleşmesi.
- [ ] Şirket bazlı BYOK, güvenli secret yönetimi, model allowlist ve görev/bütçe bazlı routing.
- [ ] Docker tabanlı private runner; customer-hosted runner kayıt, heartbeat, sürüm ve iptal yönetimi.
- [ ] Model endpoint'lerine erişim ve veri gönderim kuralı; kapalı ağda onaylı yerel model seçeneği.
- [ ] Provider hatası veya model yetersizliğinde yalnızca önceden izin verilmiş fallback.

**Kabul kriterleri:** Müşteri kendi ortamında bir görevi çalıştırabilir; platform görev durumlarını güvenli şekilde takip eder. Kaynak kodun hangi bileşene/model endpoint'ine gönderildiği şeffaftır. Private runner bulunması tek başına dış veri aktarımı olmadığının kanıtı değildir.

### AC-12 — Fintech Verification Pack [P1]

**Amaç:** Genel amaçlı coding agent'lardan farklı olarak ödeme sistemlerine özgü doğrulama paketleri sunmak.

- [ ] İade, ödeme ve transfer işlemleri için idempotency, duplicate transaction, authorization ve concurrency test şablonları.
- [ ] Cüzdan/ledger için bakiye tutarlılığı, precision/rounding ve debit-credit eşleşme kontrolleri.
- [ ] Kafka/RabbitMQ event ve outbox iş akışları için duplicate delivery ve retry senaryoları.
- [ ] Maskelenmiş logging, secret sızıntısı ve audit trail kontrolleri.
- [ ] Şirkete özel parametreler; sentetik test verisi ve bağımsız test kütüphanesi.

**Kabul kriterleri:** Örnek ödeme servisindeki kasıtlı mükerrer iade, yetkisiz işlem ve concurrency hataları ilgili testlerle tespit edilir. Paket genel bir regülasyon uyumluluğu sertifikası olarak pazarlanmaz; doğrulanabilen teknik kontroller açıkça belirtilir.

### AC-13 — Production Incident to Fix [P2]

**Amaç:** Sentry, Grafana, OpenTelemetry veya diğer gözlemleme kaynaklarından gelen hatayı inceleme ve PR sürecine bağlamak.

- [ ] Olay alımı, fingerprint/duplicate kontrolü, ilgili servis ve commit keşfi.
- [ ] Hassas verileri temizleyerek stack trace ve hata bağlamını Jira görevine bağla.
- [ ] Root-cause hipotezi, regresyon testi ve izole ortamda düzeltme.
- [ ] Taslak PR, CI doğrulaması ve insan onayı.

**Kabul kriterleri:** Örnek production hatasından tekilleştirilmiş Jira görevi ve kanıtlı düzeltme PR'ı oluşur. Agent'a production sistemlerine yazma yetkisi veya otomatik deploy izni verilmez.

---

## 4. Uygulama sırası ve çıkış kriterleri

| Aşama | İş kalemleri | Çıkış kriteri |
|---|---|---|
| 1 — Gerçek teslimat çekirdeği | AC-01, AC-02, AC-05, AC-06 temel telemetri | Gerçek Jira → kod → CI → draft PR → Jira akışı; gerekli güvenlik sınırları, mükerrer çalışma ve bütçe kontrolleri doğrulanmış. |
| 2 — Güvenilir pilot | AC-03, AC-04 | Hazır olmayan görevi durdurma, acceptance criteria kanıtı ve başarısız kalite kontrolünde merge engeli. |
| 3 — Mikroservis farklılaşması | AC-07, AC-08, AC-09 | Bir Jira görevinden bağımlılıkları doğrulanmış en az iki repo PR'ı; kısmi başarısızlık yönetimi. |
| 4 — Kurumsal satış | AC-10, AC-11, AC-12, AC-06 gelişmiş ROI | Şirket standardı, private runner, sektör doğrulama paketi ve maliyet raporu. |
| 5 — Genişleme | AC-13, ek SCM/issue sistemleri, SSO, audit export, lisanslama | Pilot müşteri geri bildirimine göre ürünleştirme. |

> SSO, audit export ve ek entegrasyonlar enterprise müşterinin satın alma koşuluysa daha erken alınmalıdır. İlk pilot için kapsam genişletmek yerine ilk iki aşamayı güvenilir tamamla.

## 5. İlk ücretli pilot: ölçülebilir ürün başarısı

1. Bir Jira/GitHub kullanıcısı olan pilot şirketle başlangıç görev türlerini ve izinleri belirle.
2. 20–30 temsili gerçek görevi seç: küçük bug fix, test ekleme, dokümantasyon, API değişikliği. Hassas/yüksek riskli görevlerde ek onay uygula.
3. Önceden başarı kriterleri ve manuel geliştirme baseline'ı belirle. Benzer görevleri mevcut süreçle karşılaştır.
4. Tüm sonuçları kaydet: kabul edilen, reddedilen, insan müdahalesi gereken, başarısız ve iptal edilen görevler.
5. Raporla: kabul edilen görev başına maliyet, toplam insan çalışma süresi, CI başarısı, rework, güvenlik ihlalleri ve kalite sorunları.
6. Pilot kapsamını genişletme kararı ancak bu sonuçlar olumluysa alınır.

### Pilot gösterim senaryosu

`PAY-142`: Aynı refund isteği tekrar geldiğinde müşteri ikinci kez ödeme iadesi almamalı.

- Task Analyzer eksik iş kurallarını sorar, finansal risk nedeniyle onay ister.
- Impact Analyzer ilgili payment/ledger servislerini önerir.
- AgentControl izinli repolarda izole geliştirme yapar, testleri çalıştırır.
- Quality Gate duplicate ve concurrency senaryolarını doğrular.
- Security Firewall production erişimini ve yasak branch işlemlerini engeller.
- AgentControl PR grubu, doğrulama raporu, maliyet ve insan onayı ile Jira'yı günceller.

## 6. Rekabet ve ürün sınırları

- Jira → PR, model seçimi, agent rolleri, governance ve private runner tek başına benzersiz özellikler değildir; bu alanda GitHub, Atlassian ve Factory gibi rakipler vardır.
- Farklılaşma iddiası; **bağımsız doğrulama + koordineli çoklu repo teslimatı + çalışma zamanında politika uygulaması + sektör kontrolleri** birleşiminin gerçek görevlerde ölçülmesine dayanmalıdır.
- İlk etapta yeni bir temel AI modeli eğitme, IDE geliştirme, otomatik production deploy, devasa görsel workflow editorü veya tüm sağlayıcıları aynı anda destekleme kapsam dışıdır.
- İlk satılabilir değer: çalışan ve güvenli tek repo akışı, kanıtlı görev doğrulama ve ölçülebilir pilot sonuçları.

### Önceki rakip incelemesinden referanslar

- [GitHub Copilot for Jira — genel kullanım duyurusu](https://github.blog/changelog/2026-06-25-github-copilot-for-jira-is-now-generally-available/)
- [GitHub Copilot cloud agent — çalışma sınırları](https://docs.github.com/en/enterprise-cloud@latest/copilot/concepts/copilot-surfaces/copilot-on-github)
- [Atlassian — Governed Agent Loops](https://www.atlassian.com/blog/jira/governed-agent-loops)
- [Atlassian — Factory Jira entegrasyonu](https://www.atlassian.com/blog/jira/factory-in-jira)
- [Factory — Financial Services](https://factory.ai/industries/financial-services)

## 7. Sonuç

AgentControl kod yazan modelleri tek başına satmaya çalışmamalı. Şirketlerin seçtikleri AI agent'larla güvenli ve doğrulanmış yazılım teslimatı yapabilmesini sağlayan bağımsız bir ürün olmalı. İlk geliştirme önceliği gerçek uçtan uca çalışma; ilk satış farklılığı ise acceptance criteria'ya dayalı teslimat kanıtı ve teknik olarak uygulanan agent güvenlik politikalarıdır. Çoklu repo koordinasyonu ve fintech doğrulama paketleri bundan sonra pazarda odaklanılacak asıl ürün avantajlarıdır.
