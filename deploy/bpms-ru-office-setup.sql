-- bpms.ru editorial office setup for Editorial Lab (PostgreSQL)
-- Idempotent. Creates office slug 'bpms-ru' only when missing; never renames another office.
-- Synthetic standards only; glossary entries are imported via admin (real BPM glossary v0.2 when available).
-- No passwords, agent users, or WordPress credentials are written by this script.

BEGIN;

INSERT INTO editlab_editorial_office (id, version, name, slug, status, created_by, created_date, last_modified_date)
SELECT gen_random_uuid(), 1, 'BPMS.RU', 'bpms-ru', 10, 'bpms-ru-setup', now(), now()
WHERE NOT EXISTS (SELECT 1 FROM editlab_editorial_office WHERE slug = 'bpms-ru');

CREATE TEMP TABLE _bpms_office ON COMMIT DROP AS
SELECT id FROM editlab_editorial_office WHERE slug = 'bpms-ru' LIMIT 1;

-- Glossary dictionary shell (entries via admin import)
INSERT INTO editlab_dictionary (id, version, office_id, kind, name, is_default, created_by, created_date, last_modified_date)
SELECT gen_random_uuid(), 1, o.id, 'glossary', 'bpms.ru: глоссарий (импорт)', true, 'bpms-ru-setup', now(), now()
FROM _bpms_office o
WHERE NOT EXISTS (
    SELECT 1 FROM editlab_dictionary d WHERE d.office_id = o.id AND d.kind = 'glossary' AND d.is_default = true);

-- Optional styleguide dictionary (structural hints); markdown styleguide is primary for checks
INSERT INTO editlab_dictionary (id, version, office_id, kind, name, is_default, created_by, created_date, last_modified_date)
SELECT gen_random_uuid(), 1, o.id, 'styleguide', 'bpms.ru: справочник стиля (синтетика)', false, 'bpms-ru-setup', now(), now()
FROM _bpms_office o
WHERE NOT EXISTS (SELECT 1 FROM editlab_dictionary d WHERE d.office_id = o.id AND d.kind = 'styleguide');

INSERT INTO editlab_office_settings (id, version, office_id, llm_trace_enabled, created_by, created_date, last_modified_date)
SELECT gen_random_uuid(), 1, o.id, false, 'bpms-ru-setup', now(), now()
FROM _bpms_office o
WHERE NOT EXISTS (SELECT 1 FROM editlab_office_settings s WHERE s.office_id = o.id);

UPDATE editlab_office_settings s SET
  typography_rules = COALESCE(NULLIF(s.typography_rules, ''), '{"quotes":"ru","dash":true,"nbsp":true}'),
  enabled_checks   = COALESCE(NULLIF(s.enabled_checks, ''), 'typography,style,glossary,requirements'),
  glossary_id      = COALESCE(s.glossary_id, (
      SELECT d.id FROM editlab_dictionary d
      WHERE d.office_id = s.office_id AND d.kind = 'glossary' AND d.is_default = true
      ORDER BY d.created_date LIMIT 1)),
  styleguide_id    = COALESCE(s.styleguide_id, (
      SELECT d.id FROM editlab_dictionary d
      WHERE d.office_id = s.office_id AND d.kind = 'styleguide'
      ORDER BY d.created_date LIMIT 1)),
  last_modified_by = 'bpms-ru-setup', last_modified_date = now(), version = s.version + 1
WHERE s.office_id = (SELECT id FROM _bpms_office)
  AND (COALESCE(s.typography_rules, '') = '' OR COALESCE(s.enabled_checks, '') = '' OR s.glossary_id IS NULL);

-- Markdown styleguide attached via join table (OfficeStyleguideService)
INSERT INTO editlab_styleguide (id, version, office_id, name, content, active, created_by, created_date, last_modified_date)
SELECT gen_random_uuid(), 1, o.id,
  'bpms.ru: стандарты публикации (синтетика)',
  '## Атрибуция и ИИ\nУказывать источник перевода. Раскрывать использование ИИ.\n## Дата оригинала\nФиксировать дату первой публикации оригинала при переводе.\n',
  true, 'bpms-ru-setup', now(), now()
FROM _bpms_office o
WHERE NOT EXISTS (
    SELECT 1 FROM editlab_styleguide sg WHERE sg.office_id = o.id AND sg.name = 'bpms.ru: стандарты публикации (синтетика)');

INSERT INTO editlab_office_styleguide (office_settings_id, styleguide_id)
SELECT s.id, sg.id
FROM editlab_office_settings s
JOIN _bpms_office o ON o.id = s.office_id
JOIN editlab_styleguide sg ON sg.office_id = o.id AND sg.name = 'bpms.ru: стандарты публикации (синтетика)'
WHERE NOT EXISTS (
    SELECT 1 FROM editlab_office_styleguide j
    WHERE j.office_settings_id = s.id AND j.styleguide_id = sg.id);

-- Office processes (digest weekly Wed 10:00 Europe/Moscow; translation manual; glossary BPMN optional but enabled here)
INSERT INTO editlab_office_process (
  id, version, office_id, process_key, subject_type, trigger_type, cron, time_zone, is_default, active,
  created_by, created_date, last_modified_date)
SELECT gen_random_uuid(), 1, o.id, 'digestCycle', 'DIGEST', 'SCHEDULED', '0 10 * * 3', 'Europe/Moscow', false, true,
  'bpms-ru-setup', now(), now()
FROM _bpms_office o
WHERE NOT EXISTS (
    SELECT 1 FROM editlab_office_process p WHERE p.office_id = o.id AND p.process_key = 'digestCycle');

INSERT INTO editlab_office_process (
  id, version, office_id, process_key, subject_type, trigger_type, is_default, active,
  created_by, created_date, last_modified_date)
SELECT gen_random_uuid(), 1, o.id, 'translationCycle', 'ARTICLE', 'MANUAL', true, true,
  'bpms-ru-setup', now(), now()
FROM _bpms_office o
WHERE NOT EXISTS (
    SELECT 1 FROM editlab_office_process p WHERE p.office_id = o.id AND p.process_key = 'translationCycle');

INSERT INTO editlab_office_process (
  id, version, office_id, process_key, subject_type, trigger_type, is_default, active,
  created_by, created_date, last_modified_date)
SELECT gen_random_uuid(), 1, o.id, 'glossaryTermApproval', 'GLOSSARY_ENTRY', 'MANUAL', false, true,
  'bpms-ru-setup', now(), now()
FROM _bpms_office o
WHERE NOT EXISTS (
    SELECT 1 FROM editlab_office_process p WHERE p.office_id = o.id AND p.process_key = 'glossaryTermApproval');

-- Placeholder feed sources (replace URLs in admin; not fetched until editors configure real feeds)
INSERT INTO editlab_office_feed_source (
  id, version, office_id, title, url, kind, active, created_by, created_date, last_modified_date)
SELECT gen_random_uuid(), 1, o.id, 'Пример RSS (заглушка)', 'https://example.com/feeds/bpms-placeholder.rss', 'RSS', false,
  'bpms-ru-setup', now(), now()
FROM _bpms_office o
WHERE NOT EXISTS (
    SELECT 1 FROM editlab_office_feed_source f
    WHERE f.office_id = o.id AND f.url LIKE 'https://example.com/feeds/bpms-placeholder%');

INSERT INTO editlab_office_feed_source (
  id, version, office_id, title, url, kind, active, created_by, created_date, last_modified_date)
SELECT gen_random_uuid(), 1, o.id, 'Пример Atom (заглушка)', 'https://example.org/feeds/bpms-placeholder.atom', 'ATOM', false,
  'bpms-ru-setup', now(), now()
FROM _bpms_office o
WHERE NOT EXISTS (
    SELECT 1 FROM editlab_office_feed_source f
    WHERE f.office_id = o.id AND f.url LIKE 'https://example.org/feeds/bpms-placeholder%');

-- Publication target without credentials (configure Application Password in admin)
INSERT INTO editlab_publication_target (
  id, version, office_id, adapter_type, target_key, endpoint, active, created_by, created_date, last_modified_date)
SELECT gen_random_uuid(), 1, o.id, 'wordpress', 'main', 'https://bpms.ru', true,
  'bpms-ru-setup', now(), now()
FROM _bpms_office o
WHERE NOT EXISTS (
    SELECT 1 FROM editlab_publication_target t WHERE t.office_id = o.id AND t.target_key = 'main');

UPDATE editlab_publication_target t SET
  adapter_type = COALESCE(NULLIF(t.adapter_type, ''), 'wordpress'),
  endpoint = COALESCE(NULLIF(t.endpoint, ''), 'https://bpms.ru'),
  active = COALESCE(t.active, true),
  last_modified_by = 'bpms-ru-setup', last_modified_date = now(), version = t.version + 1
WHERE t.office_id = (SELECT id FROM _bpms_office) AND t.target_key = 'main'
  AND t.credentials_encrypted IS NULL
  AND (COALESCE(t.adapter_type, '') = '' OR COALESCE(t.endpoint, '') = '' OR t.active IS NULL);

-- Verification
SELECT o.name, o.slug, o.status FROM editlab_editorial_office o JOIN _bpms_office b ON b.id = o.id;
SELECT s.enabled_checks, g.name AS glossary FROM editlab_office_settings s
JOIN _bpms_office b ON b.id = s.office_id
LEFT JOIN editlab_dictionary g ON g.id = s.glossary_id;
SELECT process_key, trigger_type, cron, time_zone, active FROM editlab_office_process p
JOIN _bpms_office b ON b.id = p.office_id ORDER BY process_key;

COMMIT;