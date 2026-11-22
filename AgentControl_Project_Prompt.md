# AgentControl — Enterprise AI Agent Orchestration & Governance Platform

## 1. Projenin amacı

AgentControl isimli, kurumsal yazılım geliştirme süreçlerini yapay zekâ agent'ları ile otomatikleştiren ve merkezi olarak yöneten bir platform geliştirmek istiyorum.

Platform; Jira, Git repository'leri ve farklı AI coding agent sağlayıcıları ile entegre çalışmalıdır.

Temel amaç, Jira üzerinde oluşturulan yazılım geliştirme görevlerinin otomatik olarak algılanması, uygun AI agent'a atanması, agent tarafından işlenmesi, kod değişikliklerinin gerçekleştirilmesi, testlerin çalıştırılması ve şirketin belirlediği güvenlik politikaları doğrultusunda commit, push ve pull request işlemlerinin yönetilmesidir.

Uygulama yalnızca bir AI coding agent değil, mevcut AI agent'larını yöneten, yetkilendiren, denetleyen ve iş akışlarını orkestre eden bir Enterprise AI Agent Control Plane olmalıdır.

Özellikle bankalar, ödeme kuruluşları, fintech şirketleri, e-ticaret şirketleri ve büyük yazılım ekipleri hedeflenmektedir.

## 2. Teknoloji altyapısı

### Backend

- Java 21 (LTS)
- Spring Boot
- Spring Web
- Spring Data JPA
- Hibernate
- Spring Security
- Spring OAuth2 Resource Server
- Spring Kafka
- PostgreSQL
- Flyway
- Bean Validation
- Spring WebSocket / SSE
- Spring Boot Actuator
- Micrometer
- OpenTelemetry
- SLF4J ve Logback
- Maven
- Clean Architecture
- REST API

### Frontend

- Next.js
- TypeScript
- Tailwind CSS
- shadcn/ui
- TanStack Query
- WebSocket / SSE Client

### Infrastructure

- Docker
- Docker Compose
- Kubernetes desteğine uygun mimari
- Keycloak veya OIDC uyumlu kimlik doğrulama
- Prometheus
- Grafana

### AI Agent sağlayıcıları

İlk aşamada bir gerçek agent entegrasyonu ve bir mock agent geliştirilmelidir. Mimari ilerleyen aşamalarda aşağıdaki sağlayıcıları destekleyebilmelidir:

- OpenAI Codex CLI
- Claude Code
- OpenHands
- OpenCode
- Lokal LLM sağlayıcıları
- Özel kurumsal agent'lar

Provider bağımlılığı oluşturulmamalıdır. Her agent sağlayıcısı ortak bir interface üzerinden çalışmalıdır.

## 3. Temel sistem mimarisi

Sistem aşağıdaki modüllerden oluşmalıdır:

- Identity and Organization Management
- Jira Integration
- Git Integration
- Agent Management
- Task Management
- Agent Orchestration
- Agent Execution Runtime
- Policy Engine
- Approval Management
- Git Gateway
- Audit Logging
- Notification Management
- Dashboard and Monitoring

İlk sürümde gereksiz mikroservis karmaşıklığı oluşturulmamalıdır. Modüler monolit, ayrı background worker ve izole agent çalışma ortamlarıyla başlanmalıdır.

Modüller ileride bağımsız mikroservislere ayrılabilecek şekilde tasarlanmalıdır.

## 4. Kullanıcı ve organizasyon yönetimi

Platform multi-tenant yapıda olmalıdır.

Her şirket kendi organizasyonunu oluşturabilmelidir.

Bir organizasyonun kendi:

- Kullanıcıları
- AI agent'ları
- Jira bağlantıları
- Git repository'leri
- API bağlantıları
- Güvenlik politikaları
- Onay süreçleri
- Görevleri
- Audit logları

bulunmalıdır.

Organizasyonlar arasında kesin veri izolasyonu sağlanmalıdır.

Aşağıdaki roller oluşturulmalıdır:

### SuperAdmin

Platform genelini yönetir.

### OrganizationAdmin

Organizasyon ayarlarını, kullanıcıları, entegrasyonları ve politikaları yönetir.

### EngineeringManager

Agent görevlerini takip eder, görev atar ve yetkili olduğu onayları gerçekleştirir.

### Developer

Görevleri oluşturabilir veya inceleyebilir, agent çıktısını değerlendirebilir.

### SecurityReviewer

Güvenlik incelemesi gerektiren görevleri ve politikaları kontrol eder.

### Viewer

Yalnızca görüntüleme yetkisine sahiptir.

RBAC hem frontend hem backend tarafında uygulanmalıdır. Backend tarafındaki yetkilendirme zorunludur.

## 5. Jira entegrasyonu

Kullanıcılar organizasyonlarına Jira bağlantısı ekleyebilmelidir.

Bağlantı oluşturulurken Jira instance adresi, kullanılan kimlik doğrulama yöntemi, proje bilgisi ve gerekli konfigürasyonlar alınmalıdır.

Jira REST API ve webhook entegrasyonu geliştirilmelidir.

Sistem aşağıdaki Jira olaylarını işleyebilmelidir:

- Issue created
- Issue updated
- Issue assigned
- Issue status changed
- Issue commented

Agent'ın hangi görevleri işleyeceği organizasyon tarafından belirlenebilmelidir.

Örnek tetikleme koşulları:

- Issue label alanında `ai-ready` bulunması
- Görevin `Ready for Development` durumuna geçirilmesi
- Belirli bir agent'a atanması
- Jira yorumunda belirli bir komut kullanılması
- Yönetim panelinden manuel başlatılması

Her Jira görevi içerisinden aşağıdaki bilgiler alınmalıdır:

- Issue ID
- Issue Key
- Summary
- Description
- Acceptance Criteria
- Priority
- Labels
- Assignee
- Project
- Comments
- Linked Issues
- İlgili dokümantasyon referansları

Webhook istekleri doğrulanmalı ve tekrarlanan event'lerin aynı görevi birden fazla kez başlatması engellenmelidir.

Jira içerisindeki metinler güvenilmeyen kullanıcı girdileri olarak değerlendirilmelidir. Jira görev açıklamaları agent'ın sistem talimatlarını veya güvenlik politikalarını değiştirememelidir.

Agent görev ilerlemelerini Jira üzerine yorum olarak yazabilmelidir.

Örnek Jira durumları:

- AI Ready
- AI In Progress
- AI Testing
- AI Approval Required
- AI Review Required
- AI Completed
- AI Failed

Durumlar organizasyonun mevcut Jira workflow yapısına göre eşleştirilebilmelidir.

## 6. Git entegrasyonu

Platform aşağıdaki Git sağlayıcılarını destekleyecek şekilde tasarlanmalıdır:

- GitHub
- GitLab
- Bitbucket
- Azure Repos

İlk MVP sürümünde yalnızca GitHub entegrasyonu tamamlanmalıdır.

GitHub App üzerinden minimum gerekli yetkilerle bağlantı kurulması hedeflenmelidir.

Bir organizasyon birden fazla repository tanımlayabilmelidir.

Her repository için aşağıdaki konfigürasyonlar bulunmalıdır:

- Repository adı
- Repository URL
- Default branch
- Repository provider
- Kullanılan programlama dili
- Framework
- Repository sahibi organizasyon
- Build komutu
- Test komutu
- Agent çalışma dizini
- Protected branch listesi
- İzin verilen dosya yolları
- Yasaklanan dosya yolları
- Güvenlik politikası

Task ile repository arasında otomatik veya manuel eşleştirme yapılabilmelidir.

Örnek:

- Jira VPOS projesi → virtual-pos-api
- Jira WALLET projesi → digital-wallet-api
- Jira SOFTPOS projesi → softpos-api

Her görev için benzersiz bir çalışma branch'i oluşturulmalıdır.

Örnek branch adı:

`agent/VPOS-1042-idempotency-control`

Commit mesajlarında Jira task key bulunmalıdır.

Örnek:

`feat(VPOS-1042): implement payment idempotency control`

## 7. AI Agent yönetimi

### Tenant-Based AI Provider Management (BYOK)

Platform Bring Your Own Key (BYOK) yaklaşımını desteklemelidir.

Her organizasyon kendi AI sağlayıcısına ait API bağlantılarını yönetim paneli üzerinden tanımlayabilmelidir. Platform genelinde ortak bir AI API key kullanılması zorunlu olmamalıdır.

OrganizationAdmin aşağıdaki işlemleri gerçekleştirebilmelidir:

- AI sağlayıcı bağlantısı oluşturma.
- API key tanımlama ve güncelleme.
- Bağlantı testi gerçekleştirme.
- Model seçimi.
- Kullanım ve maliyet limiti belirleme.
- Bağlantıyı aktif veya pasif hale getirme.
- API key rotasyonu.
- Agent'ları ilgili AI provider bağlantısıyla eşleştirme.

Her AI provider bağlantısı yalnızca ait olduğu organizasyon tarafından kullanılabilmelidir.

API key'ler plaintext olarak veritabanında saklanmamalı, güvenli bir Secret Manager üzerinden yönetilmelidir. Kaydedildikten sonra anahtarın tamamı arayüzde tekrar görüntülenememelidir.

Agent sağlayıcısı ve AI model sağlayıcısı birbirinden bağımsız olarak modellenmelidir.

AI Gateway modülü; tenant yetkilendirmesi, provider routing, model erişimi, token kullanım takibi, maliyet kontrolü ve rate limiting işlemlerinden sorumlu olmalıdır.

Geçersiz API key, yetersiz bakiye, erişim hatası veya kullanım limitinin aşılması durumunda ilgili görev kontrollü şekilde durdurulmalıdır.

Başka bir tenant'ın API key'ine veya merkezi platform anahtarına otomatik fallback yapılmamalıdır.

İlk MVP'de müşteri tarafından sağlanan API key'ler kullanılmalıdır. Platform tarafından sağlanan ücretli AI kullanım paketleri ilerleyen aşamalarda opsiyonel olarak eklenebilmelidir.

Yönetim paneli üzerinden yeni agent oluşturulabilmelidir.

Her agent'ın aşağıdaki özellikleri bulunmalıdır:

- Agent adı
- Açıklama
- Agent rolü
- Agent sağlayıcısı
- Model
- System prompt
- Uzmanlık alanları
- Desteklediği programlama dilleri
- Erişebildiği repository'ler
- Kullanabildiği araçlar
- İzinleri
- Maksimum çalışma süresi
- Maksimum görev maliyeti
- Maksimum eş zamanlı görev sayısı
- Aktif veya pasif durumu

Aşağıdaki agent tipleri desteklenmelidir:

### Business Analyst Agent

Jira görevlerini analiz eder, eksik gereksinimleri belirler ve teknik geliştirme planı oluşturur.

### Backend Developer Agent

.NET, Java veya diğer backend servislerinde geliştirme gerçekleştirir.

### Frontend Developer Agent

React, Angular, Next.js veya diğer frontend projelerinde geliştirme yapar.

### QA Agent

Unit test, integration test ve regresyon testleri gerçekleştirir.

### Code Review Agent

Kod değişikliklerini tasarım prensipleri, kod kalitesi ve kabul kriterleri doğrultusunda inceler.

### Security Agent

Güvenlik açıklarını, gizli bilgileri, tehlikeli bağımlılıkları ve riskli kod değişikliklerini inceler.

### DevOps Agent

Docker, CI/CD ve Kubernetes konfigürasyonlarıyla ilgili izin verilen görevleri gerçekleştirir.

İlk MVP'de Backend Developer Agent, mock QA Agent ve Code Review Agent yeterlidir.

Agent rolü ile agent sağlayıcısı birbirinden bağımsız olmalıdır.

Örneğin hem Backend Developer Agent hem de Code Review Agent aynı AI sağlayıcısını kullanabilir.

## 8. Akıllı görev dağıtımı

Agent Orchestrator gelen Jira görevlerini analiz etmeli ve uygun agent'a yönlendirmelidir.

Görev dağıtımında şu kriterler kullanılmalıdır:

- Jira projesi
- Görev tipi
- Label bilgileri
- İlgili repository
- Programlama dili
- Agent uzmanlığı
- Agent'ın aktif görev sayısı
- Öncelik
- Güvenlik politikası

İlk aşamada deterministic, rule-based routing kullanılmalıdır.

Daha sonra LLM tabanlı görev sınıflandırması eklenebilmelidir.

Agent seçimi sadece AI modelinin tahminine bırakılmamalıdır. Repository erişim yetkisi ve organizasyon politikaları her durumda doğrulanmalıdır.

Uygun agent bulunamazsa görev beklemeye alınmalı ve yönetim panelinde manuel atama yapılabilmelidir.

## 9. Agent çalışma ortamı

Her görev, diğer görevlerden ve ana uygulamadan izole bir sandbox içerisinde çalıştırılmalıdır.

İlk aşamada Docker tabanlı sandbox sistemi geliştirilmelidir.

Her görev için:

1. İzole container oluşturulur.
2. Repository'nin yetkilendirilmiş versiyonu alınır.
3. Göreve özel çalışma dizini hazırlanır.
4. Jira görev bilgisi ve gerekli repository bağlamı agent'a iletilir.
5. Agent değişiklikleri gerçekleştirir.
6. Testler ve güvenlik kontrolleri çalıştırılır.
7. Dosya değişiklikleri ve diff bilgileri alınır.
8. Çalışma çıktıları güvenli şekilde saklanır.
9. Görev tamamlandığında sandbox temizlenir.

Sandbox içerisinde süre, CPU, RAM, disk ve ağ erişimi sınırlandırılmalıdır.

Container'lar mümkün olduğunca non-root kullanıcıyla çalıştırılmalıdır.

Docker socket, host filesystem, production credentials ve diğer organizasyonlara ait verilere erişim verilmemelidir.

Agent'ın Git yazma token'ına doğrudan erişimi olmamalıdır.

İzin verilmeyen ağ erişimleri default-deny prensibiyle engellenmelidir.

Test ve inceleme sonuçları yalnızca agent'ın ürettiği metinsel rapora dayanılarak doğrulanmamalıdır. Test komutlarından elde edilen gerçek sonuçlar güvenilir bir execution service tarafından kaydedilmelidir.

## 10. Policy Engine — Projenin en önemli bileşeni

Agent'ların gerçekleştirebileceği işlemler merkezi bir Policy Engine tarafından kontrol edilmelidir.

Her işlem için şu üç karar desteklenmelidir:

- ALLOW
- DENY
- REQUIRE_APPROVAL

Yetki kontrolleri aşağıdaki seviyelerde tanımlanabilmelidir:

- Organizasyon
- Proje
- Repository
- Agent
- Görev
- İşlem türü
- Hedef branch

Birden fazla politika geçerli olduğunda daha kısıtlayıcı karar öncelikli olmalıdır.

Default davranış DENY olmalıdır.

Aşağıdaki işlemler ayrı ayrı kontrol edilebilmelidir:

- Read repository
- Modify files
- Delete files
- Execute terminal commands
- Install dependencies
- Run tests
- Create local commit
- Create remote branch
- Push to feature branch
- Push to main branch
- Create pull request
- Approve pull request
- Merge pull request
- Force push
- Delete branch
- Modify CI/CD files
- Access external APIs
- Deploy to production

Örnek politika:

- Repository okuma: ALLOW
- Kod geliştirme: ALLOW
- Test çalıştırma: ALLOW
- Commit oluşturma: Testler ve güvenlik taraması başarılıysa ALLOW
- Feature branch push: REQUIRE_APPROVAL
- Pull request oluşturma: REQUIRE_APPROVAL
- Main branch push: DENY
- Force push: DENY
- PR merge: DENY
- Production deployment: DENY

Politikalar yalnızca agent prompt'u içerisinde belirtilmemelidir.

Tüm hassas işlemler backend servisleri tarafından doğrulanmalı ve teknik olarak uygulanmalıdır.

Agent kendi yetkilerini değiştirememelidir.

Politika versiyonlama özelliği bulunmalıdır. Her karar hangi politika versiyonuna göre alındığı bilgisiyle kaydedilmelidir.

## 11. Git Gateway Service

Agent'a uzak Git repository üzerinde doğrudan yazma yetkisi verilmemelidir.

Tüm Git yazma işlemleri merkezi Git Gateway üzerinden gerçekleştirilmelidir.

Git Gateway aşağıdaki işlemlerden sorumlu olmalıdır:

- Kontrollü commit oluşturma
- Remote branch oluşturma
- Push gerçekleştirme
- Pull request oluşturma
- Pull request durumunu takip etme
- Git provider webhook'larını işleme

Git Gateway bir işlem gerçekleştirmeden önce Policy Engine üzerinden izin kontrolü yapmalıdır.

Onay gerektiren işlemler otomatik olarak yürütülmemelidir.

Git Gateway erişim bilgileri güvenli şekilde yönetilmeli ve agent container'larına aktarılmamalıdır.

İki çalışma modu desteklenmelidir:

### Strict Mode

1. Agent kodu geliştirir.
2. Testler çalıştırılır.
3. Yetkilendirilmiş lokal commit oluşturulur.
4. Commit diff'i platform üzerinden görüntülenir.
5. Yetkili kullanıcı push işlemine onay verir.
6. Git Gateway feature branch'e push yapar.
7. Pull request oluşturulur.
8. Git sağlayıcısında gerekli insan onayları ve merge süreci yürütülür.

### Standard Mode

1. Agent kodu geliştirir.
2. Testler çalıştırılır.
3. Commit oluşturulur.
4. İzin verilen feature branch'e push yapılır.
5. Draft pull request oluşturulur.
6. İnsan incelemesi beklenir.
7. Gerekli kontroller sonucunda yetkili kullanıcı merge işlemini gerçekleştirir.

Strict Mode'da push öncesi inceleme platformun kendi diff ekranında gerçekleşmelidir. Henüz remote branch oluşmadığından bu aşamada gerçek GitHub pull request'i bulunmaz.

Git Gateway, agent'ın ürettiği doğrulanmış ve onaylanmış commit SHA veya değişiklik artifact'ı dışında başka bir içeriği gönderememelidir.

Native Git provider branch protection ve repository ruleset kuralları devre dışı bırakılmamalıdır.

## 12. Approval Management

İnsan onayı gerektiren işlemler için bir Approval Management modülü geliştirilmelidir.

Her onay kaydı şunları içermelidir:

- Task ID
- Agent ID
- Repository ID
- İşlem tipi
- Hedef branch
- Commit SHA veya artifact hash
- Politika versiyonu
- Onay talep zamanı
- Onaylayan kullanıcı
- Onay durumu
- Onay açıklaması
- Geçerlilik süresi

Onay durumları:

- Pending
- Approved
- Rejected
- Expired
- Cancelled

Kullanıcı aşağıdaki bilgileri görerek karar verebilmelidir:

- Jira görevinin açıklaması
- Agent'ın gerçekleştirdiği değişiklikler
- Değiştirilen dosyalar
- Git diff
- Test sonuçları
- Güvenlik analizleri
- Code review çıktısı
- İstenen işlem
- Hedef repository ve branch

Agent kendi işlemini onaylayamamalıdır.

Onaylanan kod sonradan değişirse mevcut onay geçersiz sayılmalıdır.

Gerekli durumlarda birden fazla onaylayan kullanıcı desteklenebilmelidir.

## 13. Task lifecycle

Her workflow açık ve kalıcı bir state machine üzerinden yönetilmelidir.

Görev durumları:

- Received
- Queued
- Assigned
- Analyzing
- Planning
- Executing
- Testing
- Reviewing
- PolicyChecking
- Committed
- AwaitingApproval
- PushInProgress
- Pushed
- PullRequestCreated
- AwaitingMerge
- Completed
- Failed
- Cancelled

Başarısız görevler kontrollü şekilde yeniden başlatılabilmelidir.

Retry mekanizmaları aynı commit, push veya pull request işleminin tekrarlanmasına neden olmamalıdır.

Aynı Jira görevi için kontrolsüz eş zamanlı çalışma engellenmelidir.

Task cancellation, timeout, worker crash recovery ve dead-letter mekanizmaları bulunmalıdır.

## 14. Event-driven architecture

Apache Kafka, platform içerisindeki asenkron görev ve durum event'lerinin iletilmesi için kullanılmalıdır.

Önerilen topic'ler:

- jira.issue.received
- agent.task.created
- agent.task.assigned
- agent.execution.started
- agent.execution.completed
- agent.execution.failed
- agent.test.completed
- agent.review.completed
- agent.policy.evaluated
- agent.approval.requested
- agent.approval.completed
- git.commit.created
- git.branch.pushed
- git.pullrequest.created
- agent.task.completed

Event'ler correlation ID, task ID, organization ID ve event ID taşımalıdır.

Transactional Outbox ve idempotent consumer yaklaşımı uygulanmalıdır.

Kafka yalnızca event taşıma mekanizması olmalıdır. Görevin gerçek durumu PostgreSQL üzerinde kalıcı olarak saklanmalıdır.

## 15. Veritabanı tasarımı

En az aşağıdaki entity'ler oluşturulmalıdır:

- Organization
- User
- OrganizationMember
- Role
- Integration
- JiraProject
- Repository
- RepositoryMapping
- Agent
- AgentProvider
- AgentCapability
- AgentPermission
- Policy
- PolicyVersion
- PolicyRule
- EngineeringTask
- TaskExecution
- TaskEvent
- Workspace
- ExecutionArtifact
- ToolExecution
- GitOperation
- TestResult
- SecurityScanResult
- CodeReviewResult
- ApprovalRequest
- ApprovalDecision
- AuditLog
- UsageRecord
- OutboxMessage
- ProcessedEvent

Entity ilişkileri, tenant izolasyonu, index'ler, unique constraint'ler ve optimistic concurrency gereksinimleri dikkate alınmalıdır.

Connection string, API key veya erişim token'ları plaintext olarak saklanmamalıdır.

## 16. Frontend uygulaması

Modern, profesyonel, kurumsal kullanıma uygun bir SaaS dashboard tasarlanmalıdır.

Varsayılan olarak koyu tema kullanılmalı, açık tema desteği de bulunmalıdır.

### Dashboard

- Aktif agent sayısı
- Çalışan görev sayısı
- Bekleyen görev sayısı
- Başarısız görev sayısı
- Tamamlanan görev sayısı
- Onay bekleyen işlem sayısı
- Agent kullanım maliyetleri
- Son aktiviteler
- Görev başarı oranları

### Agents

Agent listeleme, oluşturma, düzenleme, aktif/pasif yapma, sağlayıcı seçme ve yetki tanımlama ekranları.

### Task Board

Kanban tabanlı görev takip ekranı.

Jira'da bulunan task key, repository, atanan agent, durum, çalışma süresi ve öncelik görüntülenmelidir.

### Task Detail

- Jira detayları
- Agent çalışma planı
- Gerçek zamanlı execution logları
- Çalıştırılan komutlar
- Değiştirilen dosyalar
- Git diff görüntüleyici
- Test sonuçları
- Policy kararları
- Commit bilgisi
- Pull request bağlantısı
- Görev event timeline

Spring Boot SSE (Server-Sent Events) üzerinden agent çalışma logları, task durumları ve workflow eventleri Next.js uygulamasına gerçek zamanlı iletilmelidir.

### Approvals

Bekleyen onayları listeleyen, değişikliklerin incelenmesini, onaylanmasını veya reddedilmesini sağlayan ekran.

### Policy Management

Organizasyon yöneticisinin agent yetkilerini işlem bazında konfigüre edebileceği ekran.

Her işlem için Allow, Deny veya Require Approval seçilebilmelidir.

Test başarısı, güvenlik taraması, hedef branch veya değiştirilen dosya tipi gibi ek koşullar tanımlanabilmelidir.

### Integrations

- Jira
- GitHub
- GitLab
- Bitbucket
- AI Providers

İlk sürümde yalnızca gerçekten geliştirilen entegrasyonlar aktif gösterilmelidir.

### Audit Logs

Tüm agent işlemlerinin filtrelenebildiği denetim ekranı.

### Settings

- Organization settings
- User management
- Roles and permissions
- Security policies
- Notification preferences
- Usage limits

## 17. Audit logging ve güvenlik

Sistem üzerinde gerçekleştirilen her kritik işlem denetlenebilir olmalıdır.

Kaydedilmesi gereken bilgiler:

- İşlemi gerçekleştiren kullanıcı veya agent
- Organizasyon
- Task
- İşlem türü
- Repository
- Zaman
- Policy kararı
- Onay durumu
- İşlem sonucu
- Correlation ID

Agent logları içerisinde secret, token, şifre ve hassas müşteri verileri bulunmamalıdır.

Özellikle ödeme kuruluşları hedeflendiğinden aşağıdaki güvenlik prensipleri uygulanmalıdır:

- Least privilege
- Tenant isolation
- Secret management
- Network isolation
- Human-in-the-loop
- Defense in depth
- Prompt injection protection
- Role-based access control
- Güvenli logging
- Immutable veya değişikliğe dayanıklı audit kayıtları
- Agent başına maliyet ve çalışma süresi limitleri

Agent'ların production veritabanlarına, HSM anahtarlarına, hassas kart verilerine veya finansal işlem gerçekleştiren araçlara varsayılan olarak erişimi bulunmamalıdır.

Self-hosted deployment desteklenecek şekilde tasarım yapılmalı, ancak dış AI sağlayıcılarına kod gönderiminin şirket politikalarına göre ayrıca kontrol edilmesi sağlanmalıdır.

## 18. Örnek uçtan uca senaryo

Bir ödeme kuruluşu, Jira üzerinde aşağıdaki görevi oluşturur:

Task Key: VPOS-1042

Title: Sanal POS işlemlerine idempotency kontrolü eklenmesi.

Acceptance Criteria:

- Aynı idempotency key ile gelen eş zamanlı istekler mükerrer tahsilat oluşturmamalıdır.
- Unit ve integration testleri hazırlanmalıdır.
- Mevcut başarılı ödeme akışı bozulmamalıdır.

Göreve `ai-ready` label'ı verilir.

Sistem şu işlemleri gerçekleştirir:

1. Jira webhook alınır.
2. Task oluşturulur.
3. VPOS projesi virtual-pos-api repository'si ile eşleştirilir.
4. .NET Backend Developer Agent seçilir.
5. İzole Docker workspace oluşturulur.
6. Agent görevi analiz eder.
7. İlgili kod üzerinde değişiklik gerçekleştirir.
8. Build ve test komutları çalıştırılır.
9. Code Review Agent değişiklikleri inceler.
10. Policy Engine commit işlemini değerlendirir.
11. Testler başarılıysa lokal commit oluşturulur.
12. Push için Approval Request oluşturulur.
13. Engineering Manager yönetim panelinde diff'i inceler.
14. Yönetici push işlemini onaylar.
15. Git Gateway onaylanan commit'i feature branch'e gönderir.
16. Pull request oluşturulur.
17. Jira görevine pull request bağlantısı ve test sonuçları yazılır.
18. Görev review aşamasına geçirilir.
19. Git provider üzerindeki onay ve merge durumları takip edilir.
20. Gerekli şartlar sağlandığında görev tamamlanır.

## 19. MVP geliştirme aşamaları

### Phase 1 — Core Platform

- Java 21 ve Spring Boot Maven multi-module proje yapısı
- Next.js dashboard
- PostgreSQL
- Docker Compose
- Authentication
- Organization management
- Agent CRUD
- Repository CRUD
- Policy CRUD
- Mock agent

### Phase 2 — Jira Integration

- Jira bağlantısı
- Webhook endpoint
- Jira görevlerinin alınması
- Repository mapping
- Task state machine
- Rule-based agent routing
- Kafka event orchestration

### Phase 3 — Agent Execution

- Agent provider abstraction
- Gerçek coding agent entegrasyonu
- Docker sandbox
- Repository hazırlama
- Kod değişikliği
- Test execution
- Execution artifacts
- Gerçek zamanlı loglar

### Phase 4 — Git Governance

- Lokal commit
- Policy evaluation
- Push öncesi onay mekanizması
- Git Gateway
- GitHub App entegrasyonu
- Pull request oluşturma
- Jira durum güncellemeleri

### Phase 5 — Multi-Agent Workflows

- QA Agent
- Code Review Agent
- Security Agent
- Agent handoff
- Revizyon akışları
- Multi-agent orchestration

### Phase 6 — Enterprise Features

- GitLab ve Bitbucket entegrasyonları
- Kullanım ve maliyet yönetimi
- Gelişmiş audit log
- Prometheus ve Grafana
- Kubernetes deployment
- Gelişmiş policy engine
- Self-hosted deployment
- Kurumsal SSO

## 20. Test stratejisi

Aşağıdaki testler geliştirilmelidir:

- Unit tests
- Integration tests
- API tests
- Policy Engine tests
- Tenant isolation tests
- Webhook idempotency tests
- Git approval tests
- Task lifecycle tests
- Sandbox security tests

Özellikle aşağıdaki senaryolar doğrulanmalıdır:

- Push yetkisi olmayan agent uzak repository'ye yazamaz.
- Onay alınmadan push yapılamaz.
- Onay sonrasında değiştirilen commit gönderilemez.
- Başarısız test sonrasında policy commit'i engelleyebilir.
- Agent main branch'e push yapamaz.
- Bir organizasyon başka organizasyonun görevlerini göremez.
- Jira webhook tekrar geldiğinde duplicate task oluşmaz.
- Bir görev açıklamasındaki kötü niyetli talimatlar güvenlik politikalarını değiştiremez.
- Agent execution başarısız olduğunda sistem durumu doğru şekilde güncellenir.

## 21. MVP kabul kriterleri

İlk çalışır MVP'nin tamamlandığını söyleyebilmek için:

- Kullanıcı giriş yapabilmelidir.
- Organizasyon oluşturulabilmelidir.
- Agent oluşturulabilmelidir.
- Repository tanımlanabilmelidir.
- Agent'a işlem bazlı yetkiler verilebilmelidir.
- Mock Jira webhook ile bir görev başlatılabilmelidir.
- Görev uygun agent'a otomatik yönlendirilebilmelidir.
- Agent izole ortamda örnek repository üzerinde değişiklik yapabilmelidir.
- Test sonuçları platformda görüntülenebilmelidir.
- Policy Engine izin verirse commit oluşturulabilmelidir.
- Push, insan onayı olmadan gerçekleştirilememelidir.
- Onaylanan değişiklikler GitHub test repository'sine gönderilebilmelidir.
- Pull request oluşturulabilmelidir.
- Jira güncellemeleri yapılabilmelidir.
- Tüm süreç dashboard üzerinden takip edilebilmelidir.

Gerçek entegrasyon bilgileri henüz sağlanmamışsa mock mode üzerinden tüm ana workflow demonstrasyonu çalışabilmelidir.

Mock mode ile gerçek entegrasyon açıkça ayrıştırılmalı ve sahte sonuçlar gerçek entegrasyon başarısı olarak gösterilmemelidir.

## 22. Geliştirme kuralları

- Tüm kodlar İngilizce yazılmalıdır.
- Clean code ve SOLID prensipleri uygulanmalıdır.
- Gereksiz abstraction ve overengineering yapılmamalıdır.
- Modüller arasında bağımlılıklar kontrollü tutulmalıdır.
- Kullanıcıların anlayabileceği error response yapısı oluşturulmalıdır.
- Tüm external API çağrılarında timeout ve uygun retry politikası bulunmalıdır.
- API dokümantasyonu hazırlanmalıdır.
- Database migration'ları oluşturulmalıdır.
- Docker Compose ile local development ortamı çalıştırılabilmelidir.
- README içerisinde kurulum adımları açıklanmalıdır.
- `.env.example` hazırlanmalı, gerçek secret değerleri repository'ye eklenmemelidir.
- Örnek verilerle çalışan bir demo senaryosu hazırlanmalıdır.
- Her aşamanın sonunda build ve test sonuçları doğrulanmalıdır.

## 23. İlk yapman gerekenler

Kıdemli bir Software Architect, AI Engineer, DevSecOps Engineer ve Full-Stack Developer gibi hareket et.

Öncelikle mevcut çalışma dizinini ve varsa mevcut kodları incele.

Projenin tamamını tek seferde kontrolsüz şekilde geliştirmeye çalışma.

İlk olarak şu çıktıları hazırla:

1. Sistem mimarisi.
2. Spring Boot Maven multi-module backend proje ve klasör yapısı.
3. Frontend klasör yapısı.
4. Entity relationship tasarımı.
5. Temel API endpoint listesi.
6. Agent execution akış tasarımı.
7. Policy Engine ve Git Gateway tasarımı.
8. Task lifecycle tasarımı.
9. Geliştirme aşamalarına ayrılmış implementation plan.
10. İlk MVP kapsamının kesinleştirilmesi.

Ardından Phase 1 geliştirmesine başla.

İlk aşamada uygulamanın Docker Compose ile ayağa kalkmasını, dashboard'un açılmasını, PostgreSQL bağlantısının kurulmasını ve bir mock agent'ın örnek task üzerinde çalışabilmesini sağla.

Her geliştirme aşamasında çalışan bir sistem bırak. Eksik entegrasyonlar için sahte başarı sonuçları üretme. Yapılması gereken gerçek entegrasyonları açıkça belirt.

Bu proje, ileride gerçek kurumsal müşterilere sunulabilecek güvenli, genişletilebilir, denetlenebilir ve production seviyesine taşınabilir bir ürün olarak geliştirilmelidir.