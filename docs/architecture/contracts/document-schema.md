# Контракт 1. Схема документа (ProseMirror JSON), MVP

Статус: 2026-11-03, контракт принят (все 10 решений ниже). Основа: `../text-storage.md`, `../frontend.md`, `../import-export.md`, `../anchoring.md`, `../../model/entities.md` (`TextVersion.document`, `Article.workingDraft`). Схема общая для фронта (TipTap), ядра (Java: валидация, `plainText`, проверки) и импорта/экспорта.

## Принципы
- Документ — дерево ProseMirror JSON (`{"type":"doc","attrs":{...},"content":[...]}`), хранится в `jsonb` у `TextVersion.document` и `Article.workingDraft`.
- Документ чистый: находки, комментарии, подсветка — не в документе, а рядом (якоря, `anchor.md`).
- У каждого **блока** — `attrs.blockId`. Блок = любой узел уровня блока, кроме `doc`, `text` и `hardBreak`.
- Неизвестные узлы и марки ядро отвергает (422); схема — закрытый список.

## Узлы (nodes)
| Узел | Содержимое | attrs | Текстовый блок¹ | TipTap |
|---|---|---|---|---|
| `doc` | `block+` | `schemaVersion` (int, сейчас 1) | — | `Document` (+ attr) |
| `paragraph` | `inline*` | `blockId` | да | `Paragraph` |
| `heading` | `inline*` | `blockId`, `level` 1–4 | да | `Heading` (`levels: [1,2,3,4]`) |
| `bulletList` / `orderedList` | `listItem+` | `blockId`; `start` у `orderedList` | нет | `BulletList`, `OrderedList` |
| `listItem` | `paragraph (paragraph \| bulletList \| orderedList)*` | `blockId` | нет | `ListItem` |
| `blockquote` | `(paragraph \| bulletList \| orderedList)+` | `blockId` | нет | `Blockquote` |
| `codeBlock` | `text*` (без марок) | `blockId`, `language` (опц.) | да | `CodeBlockLowlight` или `CodeBlock` |
| `figure` | `image figcaption?` | `blockId` | нет | своё расширение |
| `image` | атом | `mediaId` (UUID `Media`), `alt` | нет (атом, без blockId — адресуется через `figure`) | `Image` (переопределить attrs) |
| `figcaption` | `inline*` | `blockId` | да | своё расширение |
| `table` | `tableRow+` | `blockId` | нет | `Table` |
| `tableRow` | `(tableCell \| tableHeader)+` | `blockId` | нет | `TableRow` |
| `tableCell` / `tableHeader` | `paragraph+` | `blockId`, `colspan`, `rowspan` | нет | `TableCell`, `TableHeader` |
| `horizontalRule` | атом | `blockId` | нет | `HorizontalRule` |
| `footnotes` | `paragraph+` | `blockId` | нет | своё расширение: сноски из docx — обычным блоком в конце (`../import-export.md`) |
| `hardBreak` | инлайн | — | — | `HardBreak` |
| `text` | — | — | — | — |

¹ **Текстовый блок** — узел, у которого есть свой текст: `paragraph`, `heading`, `codeBlock`, `figcaption`. Только к ним привязываются якоря (`anchor.md`). Находка «на ячейку таблицы» = якорь на `paragraph` внутри ячейки; «на подпись картинки» = якорь на `figcaption` (как в `../text-storage.md`).

## Марки (marks)
| Марка | attrs | TipTap |
|---|---|---|
| `bold` | — | `Bold` |
| `italic` | — | `Italic` |
| `code` | — | `Code` |
| `link` | `href` (http/https/mailto), `title` (опц.) | `Link` (`openOnClick: false`, `autolink: true`) |
| `strike` | — | `Strike` |
| `subscript` / `superscript` | — | `Subscript`, `Superscript` (формулы и единицы в ИТ-текстах) |

Не берём в MVP: подчёркивание, цвет, шрифты, выравнивание, `highlight` (подсветка находок — декорации, не марка), задачи-чеклисты, математика, встраивания (видео, iframe). Импорт их выкидывает (`../import-export.md`).

## blockId
- **Формат:** строка `b_` + 10 символов nanoid (алфавит `0-9a-z`), например `b_k3x9q0m2ta`. Уникален в пределах документа; между документами не обязан.
- **Кто ставит:** фронт — расширение `UniqueBlockId` (своё, по образцу `@tiptap/extension-unique-id`, на `appendTransaction`); ядро при сохранении (`BlockIdNormalizer`, модуль 2) проверяет и чинит: пустой → выдать новый, дубликат → новый получает **второй** по порядку документа.
- **Стабильность:** id живёт, пока жив блок; правка текста внутри блока id не меняет.
- **Разбиение (Enter в середине):** левая часть сохраняет id, правая получает новый.
- **Слияние (Backspace в начале):** выживает id **верхнего** (первого) блока; id нижнего исчезает (его якоря — перепривязка по цитате, `anchor.md`).
- **Смена типа** (абзац → заголовок, обёртка в список/цитату): id сохраняется у текстового блока; контейнер получает новый.
- **Вставка из буфера:** внутри того же документа (вырезать → вставить = перенос) — id сохраняется, если такого id больше нет в документе; копия (id уже есть) — новый id. Вставка извне (другой документ, Word, веб) — всегда новые id.
- **Отмена (undo)** возвращает прежние id вместе с узлами.
- **Агент (писатель)** присылает правки как ProseMirror-шаги / замену фрагмента; id ставит ядро по тем же правилам.

## Плоский текст блока (для проверок и якорей)
`blockText(block)` — канонический текст текстового блока, по которому считаются смещения:
- конкатенация `text` узлов по порядку, марки игнорируются;
- `hardBreak` → `\n` (1 символ);
- `codeBlock` — текст как есть, с `\n`;
- без нормализации пробелов, кавычек и Unicode (NFC обеспечивает импорт и редактор при вводе).
Смещения — в **UTF-16 code units** (так считают и JS, и Java `String`; суррогатные пары эмодзи — 2 единицы).
`TextVersion.plainText` = текстовые блоки в порядке документа, разделённые `\n\n` (для поиска и проверок «на весь текст»); маппинг «блок → диапазон в plainText» ядро строит на лету.

## Пример
```json
{
  "type": "doc",
  "attrs": { "schemaVersion": 1 },
  "content": [
    { "type": "heading", "attrs": { "blockId": "b_h1a0000001", "level": 1 },
      "content": [ { "type": "text", "text": "Почему Kafka не очередь" } ] },
    { "type": "paragraph", "attrs": { "blockId": "b_p1a0000002" },
      "content": [
        { "type": "text", "text": "В версии " },
        { "type": "text", "marks": [ { "type": "code" } ], "text": "3.7" },
        { "type": "text", "text": " появился " },
        { "type": "text", "marks": [ { "type": "link", "attrs": { "href": "https://kafka.apache.org/" } } ], "text": "KRaft" },
        { "type": "text", "text": "." }
      ] },
    { "type": "bulletList", "attrs": { "blockId": "b_l1a0000003" },
      "content": [
        { "type": "listItem", "attrs": { "blockId": "b_i1a0000004" },
          "content": [ { "type": "paragraph", "attrs": { "blockId": "b_p1a0000005" },
            "content": [ { "type": "text", "text": "без ZooKeeper" } ] } ] }
      ] },
    { "type": "figure", "attrs": { "blockId": "b_f1a0000006" },
      "content": [
        { "type": "image", "attrs": { "mediaId": "6f1c…", "alt": "Схема кластера" } },
        { "type": "figcaption", "attrs": { "blockId": "b_c1a0000007" },
          "content": [ { "type": "text", "text": "Рис. 1. Кластер на KRaft" } ] }
      ] }
  ]
}
```

## Версионирование схемы
- `doc.attrs.schemaVersion` — целое, сейчас `1`. Меняется только при несовместимом изменении (удалили/переименовали узел или attr, поменяли смысл смещений).
- Добавление нового необязательного узла, марки или attr — без смены версии; старые клиенты такой документ не открывают на запись (фронт сверяет список известных типов).
- При смене версии — миграция в ядре (Java, по одной функции на шаг `n → n+1`) лениво при чтении и пакетно фоном; `TextVersion` неизменяема — мигрированная копия не перезаписывает исходник, а кэшируется. Якоря старых версий остаются на старой схеме.
- Источник истины схемы — один JSON Schema файл в репозитории ([`api/document.schema.json`](../../../api/document.schema.json)), из него: валидатор ядра, типы фронта, тесты TipTap-расширений.

## Импорт и экспорт
| Источник | Во что |
|---|---|
| docx заголовок 1–4 (5–6) | `heading` 1–4 (5–6 → 4) |
| docx абзац | `paragraph` |
| списки (маркированный / нумерованный, вложенные) | `bulletList` / `orderedList` / `listItem` |
| таблица (с объединениями) | `table` / `tableRow` / `tableCell` (`colspan`, `rowspan`); первая строка с признаком заголовка → `tableHeader` |
| картинка + подпись (стиль «Caption», абзац сразу после «Рис.» или абзац курсивом сразу после картинки) | `figure` (`image` → `Media` + `figcaption`) |
| ссылки, жирный, курсив, моноширинный, зачёркнутый, sub/sup | марки |
| цитата (стиль Quote) | `blockquote` |
| код (моноширинный блок / стиль Code) | `codeBlock` |
| сноски | `footnotes` в конце |
| разрыв строки | `hardBreak` |
| шрифты, цвета, отступы, комментарии и правки Word | выкидываем; правки — принятыми (`../import-export.md`) |

Markdown (импорт вставкой и экспорт `md`): CommonMark + таблицы GFM; `figure` → `![alt](url)` + курсивная строка подписи; `footnotes` → обычный раздел. Импорт идёт через промежуточный формат (Pandoc AST или docx4j) → JSON по этой схеме → `BlockIdNormalizer` выдаёт id. Экспорт — обратным путём; `blockId` в docx/md не попадает.

## Решения (2026-11-03, рекомендации приняты)
1. Таблицы в MVP → **решено:** да (решено в `../text-storage.md`), ячейки только с абзацами, без вложенных таблиц и списков в ячейках.
2. Глубина заголовков → **решено:** 1–4; 5–6 из docx сводить в 4.
3. Подпись картинки — отдельный узел `figcaption` или attr `caption` у `image` → **решено:** узел: на подпись нужны якоря (`../text-storage.md`).
4. Формат blockId → **решено:** `b_` + nanoid(10); UUID избыточен и раздувает JSON.
5. Кто разрешает дубликаты id → **решено:** и фронт, и ядро; ядро — окончательно, по порядку документа.
6. Слияние блоков → **решено:** выживает id верхнего.
7. Единица смещений → **решено:** UTF-16 code units (как JS и Java), без нормализации.
8. Сноски → **решено:** блок `footnotes` в конце, без связей «ссылка → сноска» в MVP.
9. Неизвестные узлы от клиента → **решено:** 422, не молча вырезать.
10. Источник истины схемы → **решено:** `document.schema.json` в репозитории ядра, генерация типов для фронта.
