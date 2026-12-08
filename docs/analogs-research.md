# Аналоги: что взяли (2026-10-16)

## Что взяли
1. **Статусы утверждений в фактчеке** (ProofWrite) — ClaimStatus: подтверждено по источнику / в вебе / не удалось / скорее неверно, со ссылкой. `model/entities.md`, `model/states-and-checks.md`, `architecture/check-orchestration.md`, `service/screens.md`.
2. **Проход «снять ИИ-штампы»** у писателя (Sourcebase) — перед выдачей, затем сигнал ИИ-генерации. `service/agent-writer.md`, `architecture/admin-ui.md`.
3. **Сравнение версий по автору** (Redacto Flow) — рядом, агент / человек, по `authorKind`. `service/screens.md`, `service/agent-writer.md`, `model/entities.md`.
4. **Квитанция проверок** (ProofWrite) — по версии, из паспорта, позже. `model/states-and-checks.md`, `service/screens.md`, `mvp-scope.md`.
5. **Интеграции:**
   - ИноМаркер — основной путь проверки иноагентов, веб-поиск — запасной. REST API: https://inomarker.ru/documentation/api. Тариф — проверить: https://inomarker.ru/pricing. `architecture/processes.md`.
   - Главред (https://glvrd.ru/api/) — HTTP и JS API, доступ и документация по запросу, тарифы в отдельном документе; бесплатные режимы урезаны. Тургенев (https://turgenev.ashmanov.com/?a=apikey) — HTTP API, 30 коп. за проверку, ориентирован на SEO-риски. Оба — опциональный внешний сигнал стиля, не MVP. Открыто: условия лицензии для встраивания в сервис, передача текстов третьей стороне.
   - Типографика: Типограф Лебедева (https://www.artlebedev.ru/typograf/webservice/) — SOAP, бесплатно до 1000 запросов в сутки, до 65 536 символов, HTTP без TLS — для сервиса не основа. typograf (https://github.com/typograf/typograf) — JS/TS, MIT, много правил для русского; из Java напрямую не вызвать. Рекомендация: автоправки типографики — свои правила на Java в движке проверок, правила и тесты брать из typograf; запасной вариант — typograf в отдельном Node-процессе.
