# ERD (без атрибутов, по `entities.md`, 2026-10-16)

Атрибуты, типы и перечисления — в `entities.md`. Картинка `erd-1.png` устарела (до `entities.md`), актуальна диаграмма ниже. Пунктиром отмечено «позже» в словаре.

```mermaid
erDiagram
    USER ||--o{ MEMBERSHIP : has
    EDITORIAL_OFFICE ||--o{ MEMBERSHIP : has
    EDITORIAL_OFFICE ||--|| OFFICE_SETTINGS : configures
    EDITORIAL_OFFICE ||--o{ DICTIONARY : maintains
    DICTIONARY ||--o{ DICTIONARY_ENTRY : contains
    EDITORIAL_OFFICE ||--o{ MATERIAL_PROFILE : defines
    MATERIAL_PROFILE ||--o{ CHECK_SET_ITEM : includes
    EDITORIAL_OFFICE ||--o{ EDITORIAL_MEMORY : accumulates
    EDITORIAL_OFFICE ||--o{ INVITATION : sends

    MEMBERSHIP ||--o{ BRIEF : authors
    EDITORIAL_OFFICE ||--o{ ORDER : issues
    BRIEF |o--o{ MATERIAL : spawns
    ORDER |o--o{ MATERIAL : spawns

    EDITORIAL_OFFICE ||--o{ MATERIAL : owns
    MATERIAL }o--|| MATERIAL_PROFILE : has
    MATERIAL }o--o| MEMBERSHIP : "current assignee"
    MATERIAL ||--|{ TEXT_VERSION : has
    MATERIAL ||--o{ MEDIA : has
    MATERIAL }o--|| MEMBERSHIP : author
    MATERIAL ||--o{ ROLE_ASSIGNMENT : has
    MEMBERSHIP ||--o{ ROLE_ASSIGNMENT : holds
    MATERIAL ||--o{ SOURCE_DOCUMENT : "written from"
    MATERIAL ||--o{ CHAT_MESSAGE : "chat of"
    SOURCE ||--o| SOURCE_DOCUMENT : cites
    MATERIAL ||--o{ IMPORT : "imported by"
    TEXT_VERSION ||--o{ EXPORT : "exported as"

    MATERIAL ||--o{ CHECK_RUN : "passport of"
    CHECK_RUN }o--|| TEXT_VERSION : "runs on"
    CHECK_RUN ||--o| CHECK_JOB : "queued as"
    CHECK_RUN ||--o{ FINDING : produces
    MATERIAL ||--o{ FINDING : has
    FINDING ||--o{ ANCHOR : "located by (0 = whole document)"
    ANCHOR }o--|| TEXT_VERSION : in
    FINDING ||--o{ SOURCE : "supported by"
    FINDING }o--o{ DICTIONARY_ENTRY : references
    FINDING ||--o{ DISCUSSION : "discussed in"
    MATERIAL ||--o{ DISCUSSION : has
    FINDING }o--o| EDITORIAL_MEMORY : feeds

    MATERIAL ||--o{ WORK_ACTION : "projected as"
    MEMBERSHIP ||--o{ WORK_ACTION : performs
    MATERIAL ||--o| RELEASE_DECISION : has
    MATERIAL ||--o{ APPROVAL : requires
    APPROVAL ||--o| EXTERNAL_ACCESS : via
    MATERIAL ||--o{ POST_RELEASE_FIX : has

    EDITORIAL_OFFICE ||--o{ EVENT : logs
    MATERIAL ||--o{ EVENT : "history of"
    MEMBERSHIP ||--o{ EVENT : "acted by"
    USER ||--o{ NOTIFICATION : receives

    EDITORIAL_OFFICE ||--o{ MODEL_CONNECTION : "brings (BYOK)"
    CHECK_RUN }o--o| MODEL_CONNECTION : uses
    EDITORIAL_OFFICE ||--o{ USAGE_RECORD : "is charged"
    CHECK_RUN ||--o{ USAGE_RECORD : consumes
    USAGE_RECORD }o--|| MODEL_CONNECTION : via
    EDITORIAL_OFFICE ||--o{ AUDIT_QUOTA : tracks
    USAGE_RECORD }o--o| PROMPT_VERSION : "prompt used"
    USAGE_RECORD ||--o| LLM_TRACE : "traced as"
    EDITORIAL_OFFICE ||--o{ LLM_TRACE : "debug log"

    PROMPT ||--|{ PROMPT_VERSION : has
    EDITORIAL_OFFICE |o--o{ PROMPT : "own prompts"
    CHECK_RUN }o--o{ PROMPT_VERSION : "ran with"
    CHAT_MESSAGE }o--o| PROMPT_VERSION : "agent used"
    TEXT_VERSION }o--o| PROMPT_VERSION : "agent used"
```

Словарь. **MVP:** EDITORIAL_OFFICE — Редакция, USER — Пользователь, MEMBERSHIP — Членство, OFFICE_SETTINGS — Настройки редакции, DICTIONARY / DICTIONARY_ENTRY — Справочник и запись, MATERIAL_PROFILE — Профиль материала, EDITORIAL_MEMORY — Память редакции, MATERIAL — Материал (требования — текстовый атрибут), TEXT_VERSION — Версия текста, MEDIA — Медиа, IMPORT / EXPORT — Импорт и экспорт, CHECK_RUN — Прогон, CHECK_JOB — Задание очереди, FINDING — Находка, ANCHOR — Якорь в версии, SOURCE — Источник, DISCUSSION — Обсуждение, WORK_ACTION — Действие в списке, RELEASE_DECISION — Решение о выпуске, EVENT — Событие (лог), MODEL_CONNECTION — Подключение к модели (общее или BYOK), USAGE_RECORD — Запись расхода, AUDIT_QUOTA — Квота, SOURCE_DOCUMENT — Документ-источник, CHAT_MESSAGE — Сообщение чата, PROMPT / PROMPT_VERSION — Промпт и его версия с ревью (2026-11-03), LLM_TRACE — отладочный журнал LLM, 14 дней, по включению админом (2026-11-03).
**Позже:** ROLE_ASSIGNMENT (2026-11-03), INVITATION, BRIEF, ORDER, CHECK_SET_ITEM, APPROVAL, EXTERNAL_ACCESS, POST_RELEASE_FIX, NOTIFICATION.
