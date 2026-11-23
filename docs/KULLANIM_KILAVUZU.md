# AgentControl kullanım kılavuzu

Bu kılavuzla tarayıcıdan bir test organizasyonu oluşturacak, örnek görev çalıştıracak, sonucu inceleyecek ve insan onayından sonra yayın simülasyonunu göreceksiniz. İlk deneme için Jira veya GitHub hesabı gerekmez.

## 1. Giriş yapın

1. Tarayıcıda [AgentControl dashboard’unu](http://localhost:3000) açın.
2. **Username** alanına `operator` yazın.
3. **Password** alanına proje klasöründeki `.env` dosyasının `AGENTCONTROL_PASSWORD` değerini girin.
4. **Sign in** düğmesine basın. Sol menü göründüğünde giriş tamamlanmıştır.

Sayfa açılmıyorsa Docker Desktop’ın çalıştığını kontrol edin. Uygulama kapalıysa proje klasöründeki terminalden `docker compose up --build -d --wait` komutuyla başlatabilirsiniz.

## 2. Bir test organizasyonu oluşturun

Sol menüde **Organizations** sayfasını açın. **Organization name** alanına `İlk Denemem` yazın ve **Create organization** düğmesine basın. Organizasyon, ajanların, kuralların ve görevlerin tutulduğu çalışma alanıdır. Daha sonra sol menüdeki **Workspace** listesinden başka bir organizasyona geçebilirsiniz. **Dashboard**, seçili organizasyondaki tüm Jira görev denemelerinin durum sayılarını, yeniden denemeleri, iptalleri ve kaydedilen yürütme süresini gösterir. Son görevler ayrı bir tabloda görünür.

## 3. Örnek görevi çalıştıracak ajanı ekleyin

1. Sol menüden **Agents** sayfasını açın.
2. **Name** alanına `Demo Ajanı` yazın.
3. **Provider** alanında `MOCK`, **Role** alanında `Developer` seçin.
4. **Accept new tasks** işaretli kalsın. **Maximum active Jira tasks** alanındaki `0`, Jira görevleri için kapasite sınırı olmadığını belirtir.
5. **Add configuration** düğmesine basın. Ajan listede göründüğünde kayıt tamamlanmıştır.

`MOCK` sağlayıcısı uygulamaya gömülü örneği çalıştırır. Bunun için bir model anahtarı girmeniz gerekmez.

## 4. Çalıştırma izni verin

Sol menüden **Policies** sayfasını açın. Politika, uygulamanın belirli bir işleme izin verip vermediğini belirleyen kuraldır.

| Alan | Değer |
| --- | --- |
| **Action** | `RUN_MOCK` |
| **Decision** | `ALLOW` |

**Add configuration** düğmesine basın. Bu kural listede zaten varsa yanındaki **Edit** düğmesine basıp kararı seçin ve **Save changes** ile kaydedin.

## 5. Görevi çalıştırın ve sonucu okuyun

1. Sol menüden **Task history** sayfasını açın ve **Run mock task** düğmesine basın. Filtre açıksa **All statuses** ve **All modes** değerlerini seçip **Apply filters** düğmesine basın.
2. Listede `DEMO-1` görevini bulun. Başarılı görevde **COMPLETED** ve **Fixture check passed** görünür. Fixture, uygulamanın kullandığı sabit test örneğidir.
3. Görev kartında metin değişikliğini inceleyin. Satır başındaki `-` önceki içeriği, `+` eklenen içeriği gösterir.
4. **Execution evidence** düğmesini açın. Burada çalışma biçimi, süre ve kontrol sonuçları yer alır. Standart yerel kurulumda **In process** görünür.

Politika etkisini görmek için `RUN_MOCK` kararını **DENY** yapıp yeni bir görev çalıştırabilirsiniz. Yeni görev **BLOCKED** olur. Devam etmeden önce kararı yeniden **ALLOW** yapın ve yayın denemesinde **COMPLETED** olan kartı kullanın.

## 6. Yerel commit oluşturun, onaylayın ve yayını simüle edin

**Policies** sayfasında aşağıdaki iki kuralı ayrı ayrı kaydedin. **Action** alanındaki varsayılan metni ilgili kuralın adıyla değiştirin. Ardından **Task history** sayfasına dönün.

| Action | Decision | Etkisi |
| --- | --- | --- |
| `CREATE_MOCK_COMMIT` | `ALLOW` | Örnek değişiklik için geçici yerel depoda Git commit’i oluşturmaya izin verir. |
| `PUBLISH_MOCK_RESULT` | `REQUIRE_APPROVAL` | Yayın simülasyonundan önce insan onayı gerektirir. |

1. Tamamlanan görev kartında **Artifact reviews** düğmesine basın. Buradaki artefakt, ajanın ürettiği değişikliktir.
2. **Create mock commit preview** düğmesine basın. **Local fixture commit** satırında commit kimliği görünür. **Download Git patch** ile değişikliği dosya olarak indirebilirsiniz.
3. **Request review** düğmesine basın. İnceleme **PENDING** durumunda görünür.
4. Değişikliği kontrol edin ve **Approve** düğmesine basın. Durum **APPROVED** olur. `SELF_APPROVE_MOCK_RESULT=DENY` kuralı etkinse onayı inceleme yetkisi olan farklı bir hesap vermelidir.
5. **Simulate branch, PR and Jira result** düğmesine basın. **Mock publication completed** altında simüle dal ve PR kimliği görünür. Jira üzerinden gelen test görevlerinde **Jira update simulated** satırı da görünür.

Bu akışta commit yerelde oluşturulur. Dal, PR ve Jira güncellemesi simülasyon sonuçlarıdır. Canlı GitHub ve Jira işlemleri için servis kurulumları ayrıca yapılandırılır.

Jira’dan gelen tamamlanmış bir mock görevde **Acceptance criteria** bölümünü açabilirsiniz. İnceleme yetkisi olan kişi her kriter için sonucu ve neyi kontrol ettiğini yazıp **Save evidence** ile kaydeder. `REQUIRE_JIRA_ACCEPTANCE_EVIDENCE=ALLOW` etkinse simülasyon için tüm kriterlerde **PASS** ve **Artifact reviews** bölümünde yayın onayı gerekir.

## 7. Jira’dan gelen görevleri takip edin

Bu bölüm, imzalı Jira webhook’u veya yerel Jira test göndericisi hazırlanmış bir ortam içindir. Otomatik atama ve çalıştırma için mock worker açık olmalıdır.

1. Sol menüdeki **Repositories** sayfasında depo adını ve **Repository HTTPS URL** değerini girin. **Add configuration** ile kaydedin.
2. **Jira settings** bölümünü açın. **Jira project key** alanına gelen olayın proje anahtarını yazın, **Repository** alanından depoyu seçin ve **Save mapping** düğmesine basın.
3. **Repository grants** altında geliştirici ajanı ve depoyu seçip **Grant access** düğmesine basın. Oluşan kayıtta **Read source** ve **Run fixture** işaretli olmalıdır.
4. Test ortamından `ai-ready` etiketli bir Jira olayı gönderildiğinde **Task history** sayfasına geçip **Refresh tasks** düğmesine basın. Gerekirse **Jira key or title** alanına anahtarı yazıp **Apply filters** düğmesini kullanın.
5. Görevde **Task timeline** düğmesini açın. **QUEUED** sırada beklediğini, **ASSIGNED** ajan seçildiğini, **COMPLETED** çalıştırmanın başarılı olduğunu gösterir. **Choose agent → Assign agent** ile sıradaki göreve uygun ajanı elle de seçebilirsiniz.
6. `RUN_MOCK_HANDOFF=ALLOW` etkinse worker ayrıca depoya yetkili, aktif QA, Code review ve Security ajanları arar. Eksik roller görev kartında gösterilir. Ajanları ekleyip izinlerini düzelttikten sonra kartta varsa **Retry task** düğmesine basın. Eski görev geçmişte kalır ve ayrı bir deneme kaydı oluşur.

Görev kartındaki **Jira readiness** bölümünde ilk Jira teslimatından alınan başlık, açıklama ve kabul kriteri için ön kontrolü görebilirsiniz. Örneğin açıklamaya `Acceptance criteria: The setup example passes.` satırını ekleyebilirsiniz. **Needs clarification** eksik alanları listeler. **Human review suggested** hassas bir alanın anıldığını belirtir. **Policies** sayfasında `REQUIRE_READY_JIRA_TASK` eylemini `ALLOW` olarak eklerseniz mock worker bu iki durumda çalıştırmayı engeller. Görev kartında kullanılan politika sürümü görünür.

Jira görevlerini geçici olarak bekletmek için **Policies** sayfasında `PAUSE_JIRA_EXECUTION` eylemini `ALLOW` olarak kaydedin. Yeni atamalar ve yürütme başlangıçları durur. Kuyruğu sürdürmek için bu politikayı kaldırın veya kararını `DENY` yapın.

Kaynak okuma yetkiniz varsa Jira görev kartında **Repository candidates** düğmesini açabilirsiniz. **Task repository** göreve bağlı depoyu, **Jira project mapping** güncel proje eşlemesini, **Name appears in Jira task** ise görev metninde adı geçen diğer depoları gösterir. Görev **QUEUED** durumundayken ve atama yetkiniz varsa **Use this repository** düğmesiyle bir aday seçebilir veya proje eşlemesindeki depoya dönebilirsiniz.

## 8. GitHub kod önerilerini inceleyin

Yöneticiniz GitHub ve Claude bağlantılarını etkinleştirdiyse Jira görev kartında **GitHub workflow → GitHub code proposals** bölümünü açın. **Capture configured source file** düğmesi yapılandırılan dosyayı commit’e bağlı olarak kaydeder. Dosya kaydını seçip **Request Claude proposal** ile öneri isteyebilirsiniz. Listeden bir öneriye tıkladığınızda önerilen dosya içeriği, kaynak commit ve değişiklik hash’i açılır.

Kaydedilmiş bir Java önerisinde **Check Java 21 syntax** düğmesiyle sözdizimini kontrol edebilirsiniz. Hata varsa satır ve sütun numarası görünür. Öneriyi tekrar açtığınızda son kontrolün zamanı ve sonucu gösterilir. Bu sonuç yalnızca sözdizimi kontrolünü kapsar.

Öneriyi isteyen kişiden farklı bir inceleyici, **Approve code proposal** veya **Reject code proposal** ile karar verebilir. Karar önerinin mevcut içeriğine bağlanır ve aynı kayıtta görünür.

Karar vermeden önce **Git patch** önizlemesindeki değişen satırları inceleyin. **Download proposal patch** değişikliği bir `.patch` dosyası olarak indirir. Dosyanın tamamını görmek için **Proposed file content** bölümünü açın.

Claude önerisi düğmesinin yanında Jira kaydının kalan çağrı hakkı görünür. Yeniden denemeler aynı hakkı paylaşır. Sağlayıcı hatasıyla sonuçlanan bir çağrı da ayrılan hakkı kullanır.

OpenAI ile çalışmak için backend’de `AGENTCONTROL_OPENAI_CODE_ENABLED=true`, `AGENTCONTROL_OPENAI_CODE_MODEL` ve `AGENTCONTROL_OPENAI_CODE_API_KEY_FILE` ayarlanır. Compose kullanıyorsanız GitHub yapılandırmasına `compose.openai.yaml` ekleyin ve model kimliğiyle anahtar dosyasının yolunu belirtin. Organizasyonda `GENERATE_OPENAI_CODE_PROPOSAL=ALLOW` etkinse kaynak kaydında **Request OpenAI proposal** görünür. Jira kaydı başına üç OpenAI isteği ayrılır. Kaydedilen öneriyi aynı inceleme, test ve yayın adımlarından geçirebilirsiniz.

DeepSeek için `compose.deepseek.yaml` ile model kimliğini ve API anahtar dosyasını yapılandırın. Organizasyonda `GENERATE_DEEPSEEK_CODE_PROPOSAL=ALLOW` etkinse **Request DeepSeek proposal** görünür. Jira kaydı başına üç DeepSeek isteği ayrılır.

Gemini için `compose.gemini.yaml` ile model kimliğini ve Gemini API anahtar dosyasını yapılandırın. Organizasyonda `GENERATE_GEMINI_CODE_PROPOSAL=ALLOW` etkinse **Request Gemini proposal** görünür. Jira kaydı başına üç Gemini isteği ayrılır.

Organizasyon otomatik öneriyi etkinleştirdiyse **Automatic proposal** satırında seçilen sağlayıcı ve iş durumu görünür. İş sürerken **Refresh automatic proposal status** ile yeniden sorgulayın. İş tamamlandığında **Open automatic proposal** öneriyi doğrudan açar. On dakikadan uzun süre çalışıyor görünen iş ekranda **INTERRUPTED** olarak işaretlenir. İşleyici tek bir eşleşen otomatik öneri kaydı bulursa işi tamamlandı olarak günceller.

İşleyici, model isteği rezerve edilmeden kesilen işi deneme sınırı içinde 30 saniye gecikmeyle otomatik olarak tekrar kuyruğa alır. Panel, işin en erken ne zaman çalışabileceğini gösterir. İstek rezerve edildiyse veya rezervasyon durumu bilinmiyorsa kesilen iş **FAILED** olarak kaydedilir. Diğer başarısız işlerde **Retry automatic proposal** görünüyorsa tekrar deneyebilirsiniz. Yeni denemede Jira kaydı kotası yeniden kontrol edilir.

Yapılandırılan kaynak yolu değişirse eski öneriler geçmişte görüntülenebilir. Yeni test ve yayın işlemleri için güncel kaynak yolundan öneri oluşturun.

Yerel Git aynası ayarlandıysa **Verify proposal applies** ile önerinin kayıtlı commit’e uygulanabildiğini kontrol edin. AgentControl değişikliği geçici kopyaya uygular ve sonucu öneri ayrıntısına kaydeder.

Maven test ortamı ve organizasyon izni etkinse, başka bir inceleyenin onayladığı öneride **Run Maven tests** görünür. Düğmeye tıkladığınızda AgentControl öneriyi geçici kopyaya uygular ve projenin Maven testlerini çalıştırır. Son durum, test edilen kaynak commit, kullanıcı ve çalışma zamanı öneri ayrıntısında gösterilir. Kaynak commit bilgisi olmayan eski test kayıtları için yeni yayın öncesinde testi yeniden çalıştırın.

**Check publication readiness** öneride değişiklik olup olmadığını, inceleme onayını, son Maven testinin sonucunu ve GitHub hedef dalının hâlâ kayıtlı commit’te olup olmadığını gösterir. GitHub’daki dal güncellendiyse bu kontrolü yeniden çalıştırın.

GitHub yayını ve organizasyon izni etkinse, yayın yetkisine sahip kullanıcı onaylı ve testi geçen öneride **Create draft pull request** düğmesini görür. AgentControl ayrı bir dalda commit oluşturur ve taslak PR açar. **Refresh publication status** ile son durumu, **Open GitHub PR** ile oluşturulan PR’ı açabilirsiniz.

Sadece commit yayımlamak için **Create commit on a new branch** seçeneğini kullanın. Commit ayrı bir dala yazılır ve hash’i öneri ayrıntısında görünür. Organizasyonda bu işlem için `COMMIT_GITHUB_CODE_PROPOSAL=ALLOW`, taslak PR açmak için `PUBLISH_GITHUB_CODE_PROPOSAL=ALLOW` gerekir.

Yayın sonucu belirsizse ve commit kaydedildiyse, yayın yetkisine sahip kullanıcı **Check GitHub for the pull request** ile GitHub’daki PR’ı doğrulayabilir. Bu kontrol için organizasyonda `READ_GITHUB_PUBLICATION=ALLOW` gerekir. Yayın başlangıcından iki dakika sonra işlem hâlâ commit veya dal kaydı aşamasındaysa panel doğrulama seçeneğini gösterir. GitHub üzerinde aynı commit ve dalla eşleşen PR bulunduğunda bağlantısı kaydedilir.

Yayın sonucu belirsizse ve işlem commit kaydetme aşamasına ulaşmadıysa, **Retry draft pull request** ile yeniden deneyebilirsiniz. GitHub’da dal oluşturmadan önce commit kimliği kaydedilir.

`READ_GITHUB_PUBLICATION=ALLOW` etkinse, yayınlanan öneride **Refresh GitHub PR state** GitHub’daki durumu ve kontrol zamanını kaydeder. PR’ın taslak, açık, kapalı, birleştirilmiş veya kayıtlı commit ve dallardan ayrılmış olduğunu görebilirsiniz.

Jira yorum gönderme ayarları etkinse ve yazma yetkiniz varsa, yayınlanan öneride **Check Jira comment status** ile gönderim durumunu kontrol edin. **Post pull request link to Jira**, PR bağlantısını, yayınlanan commit SHA değerini ve varsa son CI gözlemini kontrol zamanıyla birlikte Jira kaydına yorum olarak ekler. AgentControl aynı yayın için ikinci gönderim isteğini reddeder.

### Otomatik model işleyicisini çalıştırın

Otomatik öneri işleyicisi backend sürecinde başlar. GitHub katmanını ve seçtiğiniz model sağlayıcısının Compose katmanını birlikte kullanın. Örneğin OpenAI ile `GITHUB_APP_AUTO_PROPOSALS_ENABLED=true` ve `GITHUB_APP_AUTO_PROPOSAL_PROVIDER=OPENAI` ayarlandıktan sonra şu komut backend ve paneli başlatır.

```sh
docker compose -f compose.yaml -f compose.github.yaml -f compose.openai.yaml up --build --wait
```

Aynı organizasyonda `AUTO_GENERATE_JIRA_CODE_PROPOSAL=ALLOW`, `READ_GITHUB_CODE_SOURCE=ALLOW` ve seçili sağlayıcının `GENERATE_<SAĞLAYICI>_CODE_PROPOSAL=ALLOW` politikasını açın. Pilot için `mock-worker` profilini açmayın. Bu profil aynı Jira kuyruğundan fixture görevleri alır.

Maven testiyle yayına kadar ilerleyecekseniz backend JVM’ini Docker ve tar erişimi olan bir host üzerinde çalıştırın. Standart Compose backend imajı GitHub ve model çağrılarını yapabilir. Maven test çağrısı için Docker istemcisi ve runner imajı hostta hazır olmalıdır.

### Aşama 1 canlı pilot kabulü

Test Jira projesini ve GitHub deposunu aynı AgentControl organizasyonuna bağlayın. GitHub App kurulumunu test deposuyla sınırlandırın. Taslak PR için Contents ve Pull requests yazma izinlerini, CI okuma için Checks okuma iznini açın. Jira webhook ile yorum gönderiminin aynı Cloud site kimliğini kullandığını doğrulayın. Model sağlayıcısını, kaynak dosya yolunu ve Maven runner için aynı commit’i içeren Git aynasını yapılandırın.

Backend JVM için kullanılacak ortam değişkenlerini denetlemek üzere `node --env-file=.env scripts/check-pilot-config.mjs` çalıştırın. Komut ayar adlarını ve yerel dosya erişimini denetler. Dış servislere bağlanmaz.

1. Test Jira projesinde `ai-ready` etiketi olan ve açık kabul kriterleri içeren gerçek bir görev oluşturun. AgentControl’de eşleşen Jira anahtarını, doğru depoyu ve modelin hazırladığı öneriyi kontrol edin.
2. Kaynak commit’i ve öneri değişikliğini inceleyin. Ayrı bir hesapla öneriyi onaylayın. **Run Maven tests** sonucunda onaylı önerinin kayıtlı commit üzerinde geçtiğini doğrulayın.
3. **Create draft pull request** ile yayınlayın. **Refresh GitHub PR state** sonucunda PR’ın taslak durumda olduğunu doğrulayın. Panelde gözlenen head SHA değerini yayın SHA değeriyle karşılaştırın.
4. **Refresh CI for the published commit** ile GitHub check run sonucunu alın. Başarıyı kaydetmeden önce GitHub’daki beklenen kontrollerin tamamlandığını doğrulayın. Eksik sonuç varsa GitHub’daki kontrol listesini de inceleyin.
5. Jira yorumunu gönderin. Jira’daki yorumun aynı PR bağlantısını ve yayınlanan SHA’yı içerdiğini doğrulayın. Paneldeki Jira yorum kimliğini kaydedin. Aynı yayın için ikinci gönderim isteğinin reddedildiğini kontrol edin.

Yerel Compose üzerinde kayıtlı kanıtları okumak için operator parolası ortamda tanımlıyken `node scripts/verify-live-pilot.mjs <organization> <task> <snapshot> <proposal>` çalıştırın. Komut yalnızca AgentControl kayıtlarını okur. GitHub ve Jira bilgilerini güncellemek için paneldeki yenileme adımlarını tamamlayın.

Pilot kaydında Jira görev anahtarını, öneri kimliğini, kaynak ve yayın SHA’larını, PR numarasını, CI sonucunu ve Jira yorum kimliğini birlikte saklayın.

## 9. Ekip standartlarını yönetin

Sol menüde **Engineering standards** sayfasını açın. Yöneticiyseniz **Title** ve **Guidance** alanlarını doldurup **Approve standard** ile ilk sürümü kaydedebilirsiniz. **Edit standard → Approve new revision** yeni bir sürüm oluşturur. **Revision history** bölümünde önceki metinleri, onaylayan kişiyi ve zamanı görebilirsiniz.

Atama yetkiniz varsa kuyruktaki Jira görevinde **Linked engineering standards** bölümünü açın. Listeden bir standart seçin ve **Link standard** düğmesine basın. Görev seçtiğiniz sürümü gösterir. Sonraki standart güncellemeleri görevdeki metni değiştirmez. Yeniden deneme aynı sürümü devralır.

Standart oluştururken **Scope** alanından tüm organizasyonu veya tek bir depoyu seçebilirsiniz. Depo kapsamlı standart yalnızca o depoya bağlı görevlere eklenebilir. Kuyruktaki görevi başka bir depoya taşımak için önce uyumsuz standartları **Unlink standard** ile kaldırın.

## Bir adımda takılırsanız

| Ekranda gördüğünüz | Kontrol edin |
| --- | --- |
| Giriş reddediliyor | Kullanıcı adı `operator` ve parola `AGENTCONTROL_PASSWORD` olmalı. PostgreSQL parolası farklıdır. |
| Demo görevi başlamıyor | Seçili organizasyonda aktif bir `MOCK` ajanı ve `Developer` rolü olmalı. |
| Görev **BLOCKED** | `RUN_MOCK` kararını ve varsa kartta gösterilen eksik inceleyici rollerini kontrol edin. |
| Jira görevi **QUEUED** kalıyor | Depo izinlerini, ajanın kapasitesini ve otomatik yürütme için mock worker durumunu kontrol edin. |
| Yayın simülasyonu düğmesi görünmüyor | Commit önizlemesi oluşturulmuş ve inceleme geçerli bir onay almış olmalı. |

Teknik kurulum ve canlı entegrasyon ayrıntıları için [proje README’sine](../README.md) bakın.
